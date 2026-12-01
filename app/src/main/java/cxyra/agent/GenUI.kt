/*
 * Cxyra —— Android 上的 AI Agent 客户端
 * Copyright (C) 2026 Timingyyds
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版
 * （或由你选择的任何更新版本）重新发布和/或修改它。
 *
 * 本程序按「希望它有用」的方式发布，但不提供任何担保，
 * 甚至不包含适销性或特定用途适用性的隐含担保。
 * 详见 GNU 通用公共许可证。
 *
 * 你应当已随本程序收到一份 GNU 通用公共许可证副本；
 * 如果没有，请见 <https://www.gnu.org/licenses/>。
 *
 * 重要：本程序的修改版本一旦对外发布（分发 APK、上架应用商店、
 * 提供下载、预装进设备等），必须同样以 GPLv3 公开其完整对应源码。
 * 详见 LICENSE 与 NOTICE.md。
 */

package cxyra.agent

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/* ═══════════════════════════════════════════════════════════════════════
   Generative UI —— AI 直接把结论画成界面

   设计取向（对齐 chatcn 的观感）：
     · 不用重边框把每块都框起来，靠留白、字重和细分隔线分层；
     · 图表必须带坐标轴 + 网格线，柱体渐变色、数值标在柱顶；
     · 折线带面积渐变，多序列有图例；
     · 分析和流程场景交给 pie/donut/scatter/radar/stacked/flow 这些专用图。

   spec：单个 {type,props}，或 {type:"stack",props:{direction,gap,columns},children:[…]}
   ═══════════════════════════════════════════════════════════════════════ */

/* ───────────────────────── 宽容 JSON 解析 ───────────────────────── */

internal object GuiJson {

    private fun stripFence(s: String): String {
        var t = s.trim()
        if (t.startsWith("```")) {
            t = t.substringAfter('\n', t).trimEnd()
            if (t.endsWith("```")) t = t.dropLast(3)
        }
        return t.trim()
    }

    /** 「字符串外」的安全切点：逗号 / 左括号之后。 */
    private fun cutPoints(s: String): List<Int> {
        val out = ArrayList<Int>()
        var inStr = false
        var esc = false
        for (i in s.indices) {
            val c = s[i]
            if (inStr) {
                when {
                    esc -> esc = false
                    c == '\\' -> esc = true
                    c == '"' -> inStr = false
                }
                continue
            }
            when (c) {
                '"' -> inStr = true
                ',', '{', '[' -> out.add(i + 1)
            }
        }
        return out
    }

    /** 补齐未闭合的括号，去掉结尾悬空的逗号/冒号。 */
    private fun closeOpen(prefixIn: String): String {
        var s = prefixIn.trimEnd()
        while (s.endsWith(",") || s.endsWith(":")) s = s.dropLast(1).trimEnd()
        val stack = ArrayList<Char>()
        var inStr = false
        var esc = false
        for (c in s) {
            if (inStr) {
                when {
                    esc -> esc = false
                    c == '\\' -> esc = true
                    c == '"' -> inStr = false
                }
                continue
            }
            when (c) {
                '"' -> inStr = true
                '{' -> stack.add('}')
                '[' -> stack.add(']')
                '}', ']' -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
            }
        }
        val sb = StringBuilder(s)
        for (i in stack.indices.reversed()) sb.append(stack[i])
        return sb.toString()
    }

    /** 返回 (对象, 是否被截断)。截断说明模型还在写。 */
    fun parse(raw: String): Pair<JSONObject?, Boolean> {
        val text = stripFence(raw)
        if (text.isEmpty()) return null to false
        runCatching { JSONObject(text) }.getOrNull()?.let { return it to false }
        for (cut in cutPoints(text).asReversed()) {
            val candidate = closeOpen(text.substring(0, cut))
            runCatching { JSONObject(candidate) }.getOrNull()?.let { return it to true }
        }
        return null to true
    }
}

/* ───────────────────────── 规格模型 ───────────────────────── */

internal data class GuiNode(
    val type: String,
    val props: JSONObject,
    val children: List<GuiNode>,
)

internal object GuiResolver {

    fun resolve(raw: String): Pair<GuiNode?, String?> {
        val obj: JSONObject = GuiJson.parse(raw).first
            ?: return null to "无法解析这份 UI 规格：JSON 未闭合或不是对象"
        val root: JSONObject = obj.optJSONObject("spec") ?: obj
        val node = runCatching { fromJson(root) }.getOrNull()
            ?: return null to "UI 规格结构不正确：缺少 type"
        if (node.type.isBlank()) return null to "UI 规格缺少 type"
        return node to null
    }

    private fun fromJson(o: JSONObject): GuiNode? {
        val type = o.optString("type").trim()
        if (type.isEmpty()) return null
        val props = o.optJSONObject("props") ?: JSONObject()
        val kidsRaw = o.optJSONArray("children") ?: props.optJSONArray("children")
        val kids = ArrayList<GuiNode>()
        if (kidsRaw != null) {
            for (i in 0 until kidsRaw.length()) {
                kidsRaw.optJSONObject(i)?.let { fromJson(it)?.let(kids::add) }
            }
        }
        return GuiNode(type.lowercase(), props, kids)
    }

    /** 流式时藏掉每个数组最后一项（可能只写了一半）。 */
    fun holdBackLast(arr: JSONArray, streaming: Boolean): List<JSONObject> {
        val n = arr.length()
        val limit = if (streaming && n > 1) n - 1 else n
        val out = ArrayList<JSONObject>(limit)
        for (i in 0 until limit) arr.optJSONObject(i)?.let(out::add)
        return out
    }
}

/* ───────────────────────── 视觉常量 ───────────────────────── */

private val GUIGreen = Color(0xFF059669)
private val GUIRed = Color(0xFFE11D48)
private val GUIAmber = Color(0xFFD97706)

/** 多序列调色板：够区分，又不刺眼。 */
private val SERIES = listOf(
    Accent500,
    Color(0xFF10B981),
    Color(0xFFF59E0B),
    Color(0xFF8B5CF6),
    Color(0xFFEC4899),
    Color(0xFF06B6D4),
    Color(0xFFEF4444),
    Color(0xFF84CC16),
)

private fun seriesColor(i: Int): Color = SERIES[abs(i) % SERIES.size]

/** 数字格式化：去掉多余小数尾巴。 */
private fun num(v: Double): String {
    if (v.isNaN() || v.isInfinite()) return "-"
    val r = Math.round(v * 100.0) / 100.0
    return if (abs(r - Math.floor(r)) < 1e-9) r.toLong().toString() else r.toString()
}

/** 轴刻度：把最大值取整到好看的档位，返回 (上界, 步长)。 */
private fun niceScale(maxV: Double): Pair<Double, Double> {
    val m = if (maxV <= 0.0) 1.0 else maxV
    val exp = Math.floor(Math.log10(m))
    val base = Math.pow(10.0, exp)
    val n = m / base
    val step = when {
        n <= 1.0 -> 0.25
        n <= 2.0 -> 0.5
        n <= 5.0 -> 1.0
        else -> 2.0
    } * base
    val top = Math.ceil(m / step) * step
    return top to (top / 4.0)
}

/* ───────────────────────── 公共外观 ───────────────────────── */

/**
 * 卡片容器。
 *
 * 以前所有组件都套一模一样的灰框看着很闷，这里改成：无边框、极淡的底色 +
 * 大圆角，靠留白分层。只在需要强调时才用 [GuiFrame]。
 */
@Composable
private fun GuiCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val p = Tok
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.bgSecondary.copy(alpha = if (p.isDark) 0.55f else 0.42f))
            .padding(horizontal = 13.dp, vertical = 12.dp),
        content = content,
    )
}

/** 只有标题时用：细竖条 + 标题，比纯文字更有层次。 */
@Composable
private fun GuiTitle(text: String, sub: String? = null, accent: Color? = null) {
    val p = Tok
    if (text.isBlank() && sub.isNullOrBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (accent != null) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(13.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent)
            )
            Spacer(Modifier.width(6.dp))
        }
        Column(Modifier.weight(1f)) {
            if (text.isNotBlank()) {
                Text(
                    text,
                    style = txt(12.5f, 17f, FontWeight.SemiBold),
                    color = p.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!sub.isNullOrBlank()) {
                Text(sub, style = txt(10.5f, 14f), color = p.textTertiary, maxLines = 2)
            }
        }
    }
}

@Composable
private fun GuiDivider() {
    val p = Tok
    Spacer(Modifier.height(9.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.7f)))
    Spacer(Modifier.height(9.dp))
}

/** 校验失败/未知类型：可见、但不喧宾夺主。 */
@Composable
private fun GuiNote(msg: String) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x12E11D48))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.size(13.dp).clip(CircleShape).background(Color(0x33E11D48)),
            contentAlignment = Alignment.Center,
        ) {
            Text("!", style = txt(9f, 11f, FontWeight.Bold), color = GUIRed)
        }
        Spacer(Modifier.width(6.dp))
        Text(msg, style = txt(10.5f, 15f), color = p.textSecondary)
    }
}

@Composable
private fun GuiPill(text: String, fg: Color, bg: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(text, style = txt(9.5f, 12f, FontWeight.Medium), color = fg, maxLines = 1)
    }
}

@Composable
private fun GuiButton(
    label: String,
    primary: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = Tok
    val bg = when {
        !enabled -> p.bgTertiary
        primary -> Accent500
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> p.textTertiary
        primary -> Color.White
        else -> p.textSecondary
    }
    Box(
        Modifier
            .height(31.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .then(if (primary || !enabled) Modifier else Modifier.border(1.dp, p.border, RoundedCornerShape(8.dp)))
            .then(if (enabled) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = txt(11.5f, 15f, FontWeight.Medium), color = fg, maxLines = 1)
    }
}

/** 图例：色点 + 名称 + 数值。既是图表的可读替代，也比表格好看。 */
@Composable
private fun GuiLegend(
    items: List<Triple<String, String, Color>>,
    modifier: Modifier = Modifier,
) {
    val p = Tok
    if (items.isEmpty()) return
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items.forEach { (name, value, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(4.dp))
                Text(
                    name,
                    style = txt(10f, 14f),
                    color = p.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (value.isNotBlank()) {
                    Spacer(Modifier.width(3.dp))
                    Text(value, style = txt(10f, 14f, FontWeight.Medium), color = p.textSecondary, maxLines = 1)
                }
            }
        }
    }
}

/* ───────────────────────── 入口 ───────────────────────── */

@Composable
fun GenUIPanel(
    specText: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    onAction: (String) -> Unit = {},
) {
    val (node, err) = remember(specText) { GuiResolver.resolve(specText) }
    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (err != null) {
            GuiNote(err)
            return@Column
        }
        if (node == null) {
            GuiNote("UI 规格为空")
            return@Column
        }
        GuiNodeView(node, streaming = streaming, onAction = onAction)
        if (streaming) {
            Text("正在生成…", style = txt(10f, 13f), color = Tok.textTertiary)
        }
    }
}

@Composable
private fun GuiNodeView(node: GuiNode, streaming: Boolean, onAction: (String) -> Unit) {
    when (node.type) {
        "stack" -> StackView(node, streaming, onAction)
        "chart" -> ChartView(node, streaming)
        "pie", "donut" -> PieView(node, streaming, donut = node.type == "donut")
        "scatter" -> ScatterView(node, streaming)
        "radar" -> RadarView(node, streaming)
        "stacked" -> StackedView(node, streaming)
        "flow" -> FlowView(node, streaming)
        "stat" -> StatView(node)
        "stats" -> StatsView(node, streaming)
        "comparison" -> ComparisonView(node, streaming, onAction)
        "form" -> FormView(node, streaming, onAction)
        "calculator" -> CalculatorView(node, streaming, onAction)
        "carousel" -> CarouselView(node, streaming, onAction)
        "map" -> MapView(node, streaming)
        "weather" -> WeatherView(node, streaming)
        "timeline" -> TimelineView(node, streaming)
        "confirmation" -> ConfirmationView(node, onAction)
        "text" -> TextView(node)
        "button" -> ButtonView(node, onAction)
        else -> GuiNote(
            "不支持的类型「${node.type}」。可用：stack / chart(bar|line) / pie / donut / scatter / " +
                "radar / stacked / flow / stat / stats / comparison / form / calculator / " +
                "carousel / map / weather / timeline / confirmation / text / button"
        )
    }
}

/* ───────────────────────── stack ───────────────────────── */

@Composable
private fun StackView(node: GuiNode, streaming: Boolean, onAction: (String) -> Unit) {
    if (node.children.isEmpty()) {
        GuiNote("stack 里没有子组件")
        return
    }
    val dir = node.props.optString("direction", "vertical")
    val gap = node.props.optInt("gap", 10).coerceIn(0, 40)
    val columns = node.props.optInt("columns", 0)
    val title = node.props.optString("title", "")

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title.isNotBlank()) GuiTitle(title)
        when {
            dir == "horizontal" -> Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(gap.dp),
            ) {
                node.children.forEach { c ->
                    Box(Modifier.width(250.dp)) { GuiNodeView(c, streaming, onAction) }
                }
            }

            columns in 2..4 -> Column(verticalArrangement = Arrangement.spacedBy(gap.dp)) {
                node.children.chunked(columns).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap.dp)) {
                        rowItems.forEach { c ->
                            Box(Modifier.weight(1f)) { GuiNodeView(c, streaming, onAction) }
                        }
                        repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            else -> Column(verticalArrangement = Arrangement.spacedBy(gap.dp)) {
                node.children.forEach { GuiNodeView(it, streaming, onAction) }
            }
        }
    }
}

/* ───────────────────────── chart（柱 / 折线） ───────────────────────── */

@Composable
private fun ChartView(node: GuiNode, streaming: Boolean) {
    val p = Tok
    val arr = node.props.optJSONArray("data")
    if (arr == null) {
        GuiNote("props.data 缺失：图表至少要一组 {label, value}")
        return
    }
    val items = GuiResolver.holdBackLast(arr, streaming)
    if (items.isEmpty()) {
        GuiNote("props.data 里还没有完整的数据项")
        return
    }
    val kind = node.props.optString("type", "bar").lowercase()
    val title = node.props.optString("title", "")
    val unit = node.props.optString("unit", "")
    val missing = items.count { !it.has("value") }
    val labels = items.map { it.optString("label", "") }
    val values = items.map { it.optDouble("value", 0.0) }
    val isLine = kind == "line" || kind == "area"

    GuiCard {
        GuiTitle(title, accent = Accent500)
        if (missing > 0) {
            Spacer(Modifier.height(6.dp))
            GuiNote("有 $missing 项缺少 value，按 0 绘制")
        }
        Spacer(Modifier.height(12.dp))

        val (top, step) = niceScale(values.maxOrNull() ?: 0.0)
        val plotH = 118.dp
        val axisW = 34.dp
        val gridColor = p.border.copy(alpha = if (p.isDark) 0.8f else 0.9f)
        val labelStyle = txt(9f, 12f)
        val tickColor = p.textTertiary

        Row(Modifier.fillMaxWidth()) {
            /* Y 轴刻度：4 档，最高在上 */
            Column(
                Modifier.width(axisW).height(plotH),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                for (i in 0..4) {
                    Text(
                        num(top - step * i),
                        style = labelStyle,
                        color = tickColor,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(plotH)) {
                    /* 网格线 */
                    Canvas(Modifier.fillMaxSize()) {
                        for (i in 0..4) {
                            val y = size.height * i / 4f
                            drawLine(
                                gridColor,
                                Offset(0f, y),
                                Offset(size.width, y),
                                strokeWidth = if (i == 4) 1.6f else 1f,
                            )
                        }
                    }
                    if (isLine) {
                        LinePlot(values, top, plotH, Modifier.fillMaxSize())
                    } else {
                        BarPlot(items, values, top, plotH, Modifier.fillMaxSize())
                    }
                }
                Spacer(Modifier.height(5.dp))
                Row(Modifier.fillMaxWidth()) {
                    labels.forEach { lb ->
                        Text(
                            lb,
                            style = labelStyle,
                            color = tickColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        GuiDivider()
        GuiLegend(
            items.mapIndexed { i, it ->
                Triple(
                    labels[i].ifBlank { "第${i + 1}项" },
                    num(values[i]) + unit,
                    if (it.optBoolean("highlight", false)) GUIAmber else seriesColor(0),
                )
            }
        )
    }
}

@Composable
private fun BarPlot(
    items: List<JSONObject>,
    values: List<Double>,
    top: Double,
    plotH: androidx.compose.ui.unit.Dp,
    modifier: Modifier,
) {
    val n = values.size.coerceAtLeast(1)
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        items.forEachIndexed { i, it ->
            val frac = if (top <= 0) 0f else (values[i] / top).coerceIn(0.0, 1.0).toFloat()
            val hi = it.optBoolean("highlight", false)
            val c = if (hi) GUIAmber else Accent500
            Column(
                Modifier.weight(1f).padding(horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    num(values[i]),
                    style = txt(8.5f, 11f, FontWeight.Medium),
                    color = if (hi) GUIAmber else Tok.textSecondary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    Modifier
                        .fillMaxWidth(0.62f)
                        .height((plotH.value * frac).dp.coerceAtLeast(2.dp))
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(c, c.copy(alpha = 0.45f))
                            )
                        )
                )
            }
        }
    }
}

@Composable
private fun LinePlot(
    values: List<Double>,
    top: Double,
    plotH: androidx.compose.ui.unit.Dp,
    modifier: Modifier,
) {
    val line = Accent500
    Canvas(modifier) {
        if (values.size < 2 || top <= 0) return@Canvas
        val n = values.size
        val dx = size.width / (n - 1)
        fun yAt(v: Double) = (size.height - (v / top).coerceIn(0.0, 1.0) * (size.height - 6f) - 3f).toFloat()

        val linePath = Path()
        values.forEachIndexed { i, v ->
            val x = dx * i
            val y = yAt(v)
            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
        }
        /* 面积：把折线闭合到底边，用竖向渐变填充 */
        val area = Path().apply {
            addPath(linePath)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(
            area,
            Brush.verticalGradient(
                listOf(line.copy(alpha = 0.26f), line.copy(alpha = 0.02f)),
                startY = 0f,
                endY = size.height,
            )
        )
        drawPath(linePath, line, style = Stroke(width = 2.2f))
        values.forEachIndexed { i, v ->
            val x = dx * i
            val y = yAt(v)
            drawCircle(Color.White, radius = 3.6f, center = Offset(x, y))
            drawCircle(line, radius = 2.4f, center = Offset(x, y))
        }
    }
}

/* ───────────────────────── pie / donut ───────────────────────── */

@Composable
private fun PieView(node: GuiNode, streaming: Boolean, donut: Boolean) {
    val p = Tok
    val arr = node.props.optJSONArray("data")
        ?: node.props.optJSONArray("items")
    if (arr == null) {
        GuiNote("props.data 缺失：占比图需要 [{label, value}]")
        return
    }
    val items = GuiResolver.holdBackLast(arr, streaming)
    if (items.isEmpty()) {
        GuiNote("props.data 里还没有完整数据项")
        return
    }
    val labels = items.map { it.optString("label", "") }
    val values = items.map { max(it.optDouble("value", 0.0), 0.0) }
    val total = values.sum()
    if (total <= 0.0) {
        GuiNote("所有 value 都是 0，画不出占比")
        return
    }
    val unit = node.props.optString("unit", "")
    GuiCard {
        GuiTitle(node.props.optString("title", ""), accent = Accent500)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(104.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = if (donut) 15.dp.toPx() else 0f
                    val inset = stroke / 2f
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    var start = -90f
                    values.forEachIndexed { i, v ->
                        val sweep = (v / total * 360.0).toFloat()
                        drawArc(
                            color = seriesColor(i),
                            startAngle = start,
                            sweepAngle = (sweep - 1.2f).coerceAtLeast(0.6f),
                            useCenter = !donut,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = if (donut) Stroke(width = stroke) else androidx.compose.ui.graphics.drawscope.Fill,
                        )
                        start += sweep
                    }
                }
                if (donut) {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            num(total) + unit,
                            style = txt(13f, 17f, FontWeight.SemiBold),
                            color = p.textPrimary,
                            maxLines = 1,
                        )
                        Text("合计", style = txt(9f, 12f), color = p.textTertiary, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                items.forEachIndexed { i, _ ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(seriesColor(i)))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            labels[i].ifBlank { "第${i + 1}项" },
                            style = txt(10.5f, 14f),
                            color = p.textSecondary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${Math.round(values[i] / total * 100)}%",
                            style = txt(10.5f, 14f, FontWeight.Medium),
                            color = p.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/* ───────────────────────── scatter ───────────────────────── */

@Composable
private fun ScatterView(node: GuiNode, streaming: Boolean) {
    val p = Tok
    val arr = node.props.optJSONArray("points") ?: node.props.optJSONArray("data")
    if (arr == null) {
        GuiNote("props.points 缺失：散点图需要 [{x, y}]")
        return
    }
    val items = GuiResolver.holdBackLast(arr, streaming)
    if (items.isEmpty()) {
        GuiNote("props.points 里还没有完整点")
        return
    }
    val xs = items.map { it.optDouble("x", 0.0) }
    val ys = items.map { it.optDouble("y", 0.0) }
    val maxX = max(xs.maxOrNull() ?: 1.0, 1e-6)
    val maxY = max(ys.maxOrNull() ?: 1.0, 1e-6)

    GuiCard {
        GuiTitle(node.props.optString("title", ""), accent = Accent500)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.width(30.dp).height(116.dp), verticalArrangement = Arrangement.SpaceBetween) {
                for (i in 0..3) {
                    Text(
                        num(maxY - maxY / 3.0 * i),
                        style = txt(9f, 12f),
                        color = p.textTertiary,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Canvas(Modifier.fillMaxWidth().height(116.dp)) {
                    val gc = p.border
                    for (i in 0..3) {
                        val y = size.height * i / 3f
                        drawLine(gc, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    }
                    items.forEachIndexed { i, it ->
                        val x = (xs[i] / maxX).toFloat() * (size.width - 8f) + 4f
                        val y = size.height - (ys[i] / maxY).toFloat() * (size.height - 8f) - 4f
                        val c = seriesColor(it.optInt("series", 0))
                        drawCircle(c.copy(alpha = 0.22f), radius = 7f, center = Offset(x, y))
                        drawCircle(c, radius = 3.4f, center = Offset(x, y))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("0", style = txt(9f, 12f), color = p.textTertiary)
                    Text(
                        node.props.optString("xLabel", "X"),
                        style = txt(9f, 12f),
                        color = p.textTertiary,
                    )
                    Text(num(maxX), style = txt(9f, 12f), color = p.textTertiary)
                }
            }
        }
        if (items.any { it.has("label") }) {
            Spacer(Modifier.height(9.dp))
            GuiDivider()
            GuiLegend(
                items.filter { it.has("label") }.map {
                    Triple(it.optString("label"), "", seriesColor(it.optInt("series", 0)))
                }
            )
        }
    }
}

/* ───────────────────────── radar ───────────────────────── */

@Composable
private fun RadarView(node: GuiNode, streaming: Boolean) {
    val p = Tok
    val arr = node.props.optJSONArray("axes") ?: node.props.optJSONArray("data")
    if (arr == null) {
        GuiNote("props.axes 缺失：雷达图需要 [{label, value}]")
        return
    }
    val items = GuiResolver.holdBackLast(arr, streaming)
    if (items.size < 3) {
        GuiNote("雷达图至少需要 3 个维度")
        return
    }
    val labels = items.map { it.optString("label", "") }
    val values = items.map { max(it.optDouble("value", 0.0), 0.0) }
    val top = max(values.maxOrNull() ?: 1.0, 1e-6)
    val n = values.size

    GuiCard {
        GuiTitle(node.props.optString("title", ""), accent = Accent500)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(190.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val radius = minOf(cx, cy) - 26f
                if (radius <= 0f) return@Canvas

                /* 同心多边形网格 */
                for (ring in 1..4) {
                    val r = radius * ring / 4f
                    val path = Path()
                    for (i in 0 until n) {
                        val a = -Math.PI / 2 + 2 * Math.PI * i / n
                        val x = cx + (cos(a) * r).toFloat()
                        val y = cy + (sin(a) * r).toFloat()
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    drawPath(path, p.border, style = Stroke(width = 1f))
                }
                /* 轴线 */
                for (i in 0 until n) {
                    val a = -Math.PI / 2 + 2 * Math.PI * i / n
                    drawLine(
                        p.border,
                        Offset(cx, cy),
                        Offset(cx + (cos(a) * radius).toFloat(), cy + (sin(a) * radius).toFloat()),
                        strokeWidth = 1f,
                    )
                }
                /* 数据多边形 */
                val data = Path()
                values.forEachIndexed { i, v ->
                    val a = -Math.PI / 2 + 2 * Math.PI * i / n
                    val r = radius * (v / top).toFloat()
                    val x = cx + (cos(a) * r).toFloat()
                    val y = cy + (sin(a) * r).toFloat()
                    if (i == 0) data.moveTo(x, y) else data.lineTo(x, y)
                }
                data.close()
                drawPath(data, Accent500.copy(alpha = 0.20f))
                drawPath(data, Accent500, style = Stroke(width = 2f))
                values.forEachIndexed { i, v ->
                    val a = -Math.PI / 2 + 2 * Math.PI * i / n
                    val r = radius * (v / top).toFloat()
                    drawCircle(Accent500, radius = 3f, center = Offset(cx + (cos(a) * r).toFloat(), cy + (sin(a) * r).toFloat()))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        GuiLegend(items.mapIndexed { i, _ -> Triple(labels[i].ifBlank { "维度${i + 1}" }, num(values[i]), Accent500) })
    }
}

/* ───────────────────────── stacked（堆叠柱） ───────────────────────── */

@Composable
private fun StackedView(node: GuiNode, streaming: Boolean) {
    val p = Tok
    val arr = node.props.optJSONArray("data") ?: node.props.optJSONArray("items")
    if (arr == null) {
        GuiNote("props.data 缺失：堆叠柱需要 [{label, segments:[{name,value}]}]")
        return
    }
    val items = GuiResolver.holdBackLast(arr, streaming)
    if (items.isEmpty()) {
        GuiNote("props.data 里还没有完整数据项")
        return
    }
    val totals = items.map { o ->
        val seg = o.optJSONArray("segments")
        var s = 0.0
        if (seg != null) for (i in 0 until seg.length()) s += seg.optJSONObject(i)?.optDouble("value", 0.0) ?: 0.0
        s
    }
    val top = max(totals.maxOrNull() ?: 1.0, 1e-6)

    /* 段名集合决定图例 */
    val segNames = LinkedHashSet<String>()
    items.forEach { o ->
        val seg = o.optJSONArray("segments")
        if (seg != null) for (i in 0 until seg.length()) {
            seg.optJSONObject(i)?.optString("name", "")?.takeIf { it.isNotBlank() }?.let(segNames::add)
        }
    }

    GuiCard {
        GuiTitle(node.props.optString("title", ""), accent = Accent500)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(124.dp), verticalAlignment = Alignment.Bottom) {
            items.forEachIndexed { idx, o ->
                val total = totals[idx]
                Column(
                    Modifier.weight(1f).padding(horizontal = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text(
                        num(total),
                        style = txt(8.5f, 11f, FontWeight.Medium),
                        color = p.textSecondary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Column(
                        Modifier
                            .fillMaxWidth(0.66f)
                            .height((104.0 * (total / top)).dp.coerceAtLeast(2.dp))
                            .clip(RoundedCornerShape(3.dp))
                    ) {
                        /* 从下往上堆：段顺序反转，底部段在最下面 */
                        val seg = o.optJSONArray("segments")
                        val segs = ArrayList<Pair<String, Double>>()
                        if (seg != null) for (i in 0 until seg.length()) {
                            val so = seg.optJSONObject(i) ?: continue
                            segs.add(so.optString("name", "") to max(so.optDouble("value", 0.0), 0.0))
                        }
                        val segTotal = segs.sumOf { it.second }.coerceAtLeast(1e-6)
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
                            segs.reversed().forEach { (name, v) ->
                                val ci = segNames.indexOf(name).coerceAtLeast(0)
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(((104.0 * (total / top)) * (v / segTotal)).dp.coerceAtLeast(1.dp))
                                        .background(seriesColor(ci))
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        o.optString("label", ""),
                        style = txt(9f, 12f),
                        color = p.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        GuiDivider()
        GuiLegend(segNames.mapIndexed { i, n -> Triple(n, "", seriesColor(i)) })
    }
}

/* ───────────────────────── flow（流程图） ───────────────────────── */

@Composable
private fun FlowView(node: GuiNode, streaming: Boolean) {
    val p = Tok
    val arr = node.props.optJSONArray("nodes")
    if (arr == null) {
        GuiNote("props.nodes 缺失：流程图需要 [{id,label,type}]；edges 可省略（默认顺序连）")
        return
    }
    val nodes = GuiResolver.holdBackLast(arr, streaming)
    if (nodes.isEmpty()) {
        GuiNote("props.nodes 里还没有完整节点")
        return
    }
    val ids = nodes.map { it.optString("id", "") }
    /* 边：给了 edges 就用，没给就按顺序串起来 */
    val edgesArr = node.props.optJSONArray("edges")
    data class Edge(val from: Int, val to: Int, val label: String)
    val edges = ArrayList<Edge>()
    if (edgesArr != null) {
        for (i in 0 until edgesArr.length()) {
            val e = edgesArr.optJSONObject(i) ?: continue
            val f = ids.indexOf(e.optString("from", ""))
            val t = ids.indexOf(e.optString("to", ""))
            if (f >= 0 && t >= 0) edges.add(Edge(f, t, e.optString("label", "")))
        }
    } else {
        for (i in 0 until nodes.size - 1) edges.add(Edge(i, i + 1, ""))
    }
    /* 每个节点在它后面要画的出边 */
    val out = HashMap<Int, MutableList<Edge>>()
    edges.forEach { e -> out.getOrPut(e.from) { ArrayList() }.add(e) }

    GuiCard {
        GuiTitle(node.props.optString("title", ""), accent = Accent500)
        Spacer(Modifier.height(10.dp))
        nodes.forEachIndexed { i, n ->
            FlowNodeBox(n)
            val outs = out[i]
            if (!outs.isNullOrEmpty()) {
                outs.forEach { e ->
                    Row(Modifier.padding(start = 14.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(1.dp).height(14.dp).background(p.border))
                        Spacer(Modifier.width(7.dp))
                        if (e.label.isNotBlank()) {
                            GuiPill(e.label, p.textSecondary, p.bgTertiary)
                            Spacer(Modifier.width(5.dp))
                        }
                        val target = nodes.getOrNull(e.to)
                        if (target != null) {
                            Text(
                                "→ " + target.optString("label", ""),
                                style = txt(9.5f, 13f),
                                color = p.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text("→ 结束", style = txt(9.5f, 13f), color = p.textTertiary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlowNodeBox(n: JSONObject) {
    val p = Tok
    val type = n.optString("type", "process").lowercase()
    val status = n.optString("status", "").lowercase()
    val label = n.optString("label", "")
    val note = n.optString("note", "")

    val accent = when (status) {
        "done" -> GUIGreen
        "active", "running" -> Accent500
        "error", "failed" -> GUIRed
        else -> p.iconQuaternary
    }
    val shape = when (type) {
        "start", "end" -> RoundedCornerShape(16.dp)
        "decision" -> RoundedCornerShape(8.dp)
        else -> RoundedCornerShape(9.dp)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (status == "active" || status == "running") Color(0x100083FF) else p.bgPrimary)
            .border(1.dp, if (status.isBlank()) p.border else accent.copy(alpha = 0.55f), shape)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(7.dp))
            Text(
                label.ifBlank { "步骤" },
                style = txt(11.5f, 16f, FontWeight.Medium),
                color = p.textPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (type == "decision") GuiPill("判断", GUIAmber, Color(0x1AD97706))
            if (type == "start") GuiPill("开始", GUIGreen, Color(0x1A10B981))
            if (type == "end") GuiPill("结束", p.textTertiary, p.bgTertiary)
            if (status == "done") GuiPill("完成", GUIGreen, Color(0x1A10B981))
            if (status == "error" || status == "failed") GuiPill("失败", GUIRed, Color(0x1AE11D48))
        }
        if (note.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(note, style = txt(10f, 14f), color = p.textSecondary, modifier = Modifier.padding(start = 14.dp))
        }
    }
}

/* ───────────────────────── stat / stats ───────────────────────── */

@Composable
private fun StatView(node: GuiNode) {
    val p = Tok
    val label = node.props.optString("label", "")
    val value = node.props.optString("value", "")
    val unit = node.props.optString("unit", "")
    val delta = node.props.optString("delta", "")
    val hint = node.props.optString("hint", "")
    GuiCard {
        if (label.isNotBlank()) {
            Text(label, style = txt(10.5f, 14f), color = p.textTertiary, maxLines = 1)
            Spacer(Modifier.height(3.dp))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = txt(23f, 29f, FontWeight.SemiBold),
                color = p.textPrimary,
                maxLines = 1,
            )
            if (unit.isNotBlank()) {
                Spacer(Modifier.width(3.dp))
                Text(unit, style = txt(11f, 16f), color = p.textTertiary)
                Spacer(Modifier.width(2.dp))
            }
            if (delta.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                val up = !delta.startsWith("-")
                GuiPill(
                    delta,
                    if (up) GUIGreen else GUIRed,
                    if (up) Color(0x1410B981) else Color(0x14E11D48),
                )
            }
        }
        if (hint.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(hint, style = txt(10f, 14f), color = p.textTertiary)
        }
    }
}

@Composable
private fun StatsView(node: GuiNode, streaming: Boolean) {
    val p = Tok
    val arr = node.props.optJSONArray("items")
    if (arr == null) {
        GuiNote("props.items 缺失：统计卡需要 [{label, value, delta}]")
        return
    }
    val items = GuiResolver.holdBackLast(arr, streaming)
    if (items.isEmpty()) {
        GuiNote("props.items 里还没有完整项")
        return
    }
    GuiCard {
        GuiTitle(node.props.optString("title", ""))
        Spacer(Modifier.height(9.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items.forEach { o ->
                Column {
                    Text(
                        o.optString("label", ""),
                        style = txt(10f, 14f),
                        color = p.textTertiary,
                        maxLines = 1,
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            o.optString("value", ""),
                            style = txt(17f, 22f, FontWeight.SemiBold),
                            color = p.textPrimary,
                            maxLines = 1,
                        )
                        val d = o.optString("delta", "")
                        if (d.isNotBlank()) {
                            Spacer(Modifier.width(4.dp))
                            val up = !d.startsWith("-")
                            Text(
                                d,
                                style = txt(9.5f, 13f, FontWeight.Medium),
                                color = if (up) GUIGreen else GUIRed,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ───────────────────────── comparison ───────────────────────── */

@Composable
private fun ComparisonView(node: GuiNode, streaming: Boolean, onAction: (String) -> Unit) {
    val p = Tok
    val arr = node.props.optJSONArray("options")
    if (arr == null) {
        GuiNote("props.options 缺失：对比卡需要 [{title, price, details}]")
        return
    }
    val opts = GuiResolver.holdBackLast(arr, streaming)
    if (opts.isEmpty()) {
        GuiNote("props.options 里还没有完整方案")
        return
    }
    val selectable = node.props.optBoolean("selectable", true)
    var chosen by remember(node.props.toString()) { mutableStateOf(-1) }

    GuiCard {
        GuiTitle(node.props.optString("title", ""), accent = Accent500)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            opts.forEachIndexed { idx, o ->
                val rec = o.optBoolean("recommended", false)
                val on = idx == chosen
                Column(
                    Modifier
                        .width(186.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (on) Color(0x0F0083FF) else p.bgPrimary)
                        .border(
                            if (on) 1.5.dp else 1.dp,
                            when {
                                on -> Accent500
                                rec -> Accent500.copy(alpha = 0.35f)
                                else -> p.border
                            },
                            RoundedCornerShape(10.dp),
                        )
                        .then(
                            if (selectable) Modifier.clickable {
                                chosen = idx
                                onAction("【界面交互】用户在方案对比里选择了「${o.optString("title", "方案${idx + 1}")}」")
                            } else Modifier
                        )
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            o.optString("title", "方案${idx + 1}"),
                            style = txt(11.5f, 16f, FontWeight.Medium),
                            color = p.textPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (rec) GuiPill("推荐", Accent500, Color(0x140083FF))
                    }
                    val price = o.optString("price", "")
                    if (price.isNotBlank()) {
                        Text(price, style = txt(15f, 20f, FontWeight.SemiBold), color = p.textPrimary, maxLines = 1)
                    }
                    val badge = o.optString("badge", "")
                    if (badge.isNotBlank()) GuiPill(badge, GUIAmber, Color(0x14D97706))
                    val details = o.optJSONArray("details")
                    if (details != null) {
                        for (i in 0 until details.length()) {
                            val d = details.optString(i, "")
                            if (d.isNotBlank()) {
                                Row(verticalAlignment = Alignment.Top) {
                                    Text("·", style = txt(10f, 15f), color = p.textTertiary)
                                    Spacer(Modifier.width(3.dp))
                                    Text(d, style = txt(10f, 15f), color = p.textSecondary, maxLines = 2)
                                }
                            }
                        }
                    }
                    val desc = o.optString("description", "")
                    if (desc.isNotBlank()) {
                        Text(desc, style = txt(10f, 15f), color = p.textTertiary, maxLines = 3)
                    }
                }
            }
        }
    }
}

/* ───────────────────────── form ───────────────────────── */

@Composable
private fun FormView(node: GuiNode, streaming: Boolean, onAction: (String) -> Unit) {
    val p = Tok
    val arr = node.props.optJSONArray("fields")
    if (arr == null) {
        GuiNote("props.fields 缺失：表单需要 [{name, label, type}]")
        return
    }
    val fields = GuiResolver.holdBackLast(arr, streaming)
    if (fields.isEmpty()) {
        GuiNote("props.fields 里还没有完整字段")
        return
    }
    val key = node.props.toString()
    val values = remember(key) { mutableStateMapOf<String, String>() }
    var err by remember(key) { mutableStateOf("") }
    var done by remember(key) { mutableStateOf(false) }

    GuiCard {
        GuiTitle(node.props.optString("title", ""), node.props.optString("description", ""), accent = Accent500)
        Spacer(Modifier.height(10.dp))
        fields.forEach { f ->
            val name = f.optString("name", "")
            if (name.isBlank()) return@forEach
            val label = f.optString("label", name)
            val type = f.optString("type", "text").lowercase()
            Text(label, style = txt(10f, 14f), color = p.textTertiary)
            Spacer(Modifier.height(3.dp))
            if (type == "select") {
                val optsArr = f.optJSONArray("options")
                val opts = ArrayList<String>()
                if (optsArr != null) for (i in 0 until optsArr.length()) {
                    optsArr.optString(i, "").takeIf { it.isNotBlank() }?.let(opts::add)
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    opts.forEach { o ->
                        val on = values[name] == o
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (on) Accent500 else p.bgPrimary)
                                .border(1.dp, if (on) Accent500 else p.border, RoundedCornerShape(7.dp))
                                .clickable { values[name] = o }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                o,
                                style = txt(10.5f, 14f),
                                color = if (on) Color.White else p.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.bgPrimary)
                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 8.dp)
                ) {
                    if (values[name].isNullOrEmpty()) {
                        Text(f.optString("placeholder", ""), style = txt(11f, 16f), color = p.textPlaceholder)
                    }
                    BasicTextField(
                        value = values[name] ?: "",
                        onValueChange = { values[name] = it },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = txt(11f, 16f).copy(color = p.textPrimary),
                        cursorBrush = SolidColor(Accent500),
                        singleLine = true,
                    )
                }
            }
            Spacer(Modifier.height(9.dp))
        }
        if (err.isNotBlank()) {
            GuiNote(err)
            Spacer(Modifier.height(7.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GuiButton(node.props.optString("submitLabel", "提交"), enabled = !done) {
                val missing = fields.firstOrNull {
                    it.optBoolean("required", false) && values[it.optString("name", "")].isNullOrBlank()
                }
                if (missing != null) {
                    err = "字段「${missing.optString("label", missing.optString("name", ""))}」必填"
                } else {
                    err = ""
                    done = true
                    val payload = JSONObject()
                    values.forEach { (k, v) -> payload.put(k, v) }
                    onAction("【界面交互】用户提交了表单「${node.props.optString("title", "表单")}」，内容：$payload")
                }
            }
            GuiButton(node.props.optString("cancelLabel", "取消"), primary = false) {
                onAction("【界面交互】用户关闭了表单「${node.props.optString("title", "表单")}」")
            }
            if (done) {
                Text("已提交", style = txt(10f, 14f, FontWeight.Medium), color = GUIGreen)
            }
        }
    }
}

/* ───────────────────────── calculator ───────────────────────── */

@Composable
private fun CalculatorView(node: GuiNode, streaming: Boolean, onAction: (String) -> Unit) {
    val p = Tok
    val arr = node.props.optJSONArray("fields")
    val fields = if (arr != null) GuiResolver.holdBackLast(arr, streaming) else emptyList()
    val key = node.props.toString()
    val values = remember(key) { mutableStateMapOf<String, String>() }

    val rate = node.props.optDouble("rate", 0.0)
    val mode = node.props.optString("mode", if (rate > 0) "rate" else "sum").lowercase()
    var submitted by remember(key) { mutableStateOf(false) }

    val numbers = fields.associate { f ->
        val n = f.optString("name", "")
        n to (values[n]?.toDoubleOrNull() ?: f.optDouble("default", 0.0))
    }
    val result = when (mode) {
        "rate" -> numbers.values.sum() * rate
        "product" -> numbers.values.fold(1.0) { a, b -> a * b }
        else -> numbers.values.sum()
    }
    val unit = node.props.optString("unit", "")

    GuiCard {
        GuiTitle(node.props.optString("title", "计算器"), accent = Accent500)
        Spacer(Modifier.height(9.dp))
        fields.forEach { f ->
            val name = f.optString("name", "")
            val label = f.optString("label", name)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = txt(10.5f, 14f), color = p.textTertiary, modifier = Modifier.weight(1f), maxLines = 1)
                Box(
                    Modifier
                        .width(98.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(p.bgPrimary)
                        .border(1.dp, p.border, RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    if (values[name].isNullOrEmpty()) {
                        Text(
                            num(f.optDouble("default", 0.0)),
                            style = txt(11f, 15f),
                            color = p.textPlaceholder,
                        )
                    }
                    BasicTextField(
                        value = values[name] ?: "",
                        onValueChange = { s -> values[name] = s.filter { it.isDigit() || it == '.' || it == '-' } },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = txt(11f, 15f).copy(color = p.textPrimary),
                        cursorBrush = SolidColor(Accent500),
                        singleLine = true,
                    )
                }
                val u = f.optString("unit", "")
                if (u.isNotBlank()) {
                    Spacer(Modifier.width(4.dp))
                    Text(u, style = txt(9.5f, 13f), color = p.textTertiary)
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        GuiDivider()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("结果", style = txt(10.5f, 14f), color = p.textTertiary)
            Spacer(Modifier.weight(1f))
            Text(
                num(result) + unit,
                style = txt(17f, 22f, FontWeight.SemiBold),
                color = Accent500,
            )
        }
        Spacer(Modifier.height(10.dp))
        GuiButton(node.props.optString("submitLabel", "用这个结果"), enabled = !submitted) {
            submitted = true
            onAction(
                "【界面交互】用户用计算器算出了结果 ${num(result)}$unit，" +
                    "输入：${JSONObject(numbers.mapValues { num(it.value) })}"
            )
        }
    }
}

/* ───────────────────────── carousel ───────────────────────── */

@Composable
private fun CarouselView(node: GuiNode, streaming: Boolean, onAction: (String) -> Unit) {
    val p = Tok
    val arr = node.props.optJSONArray("items")
    if (arr == null) {
        GuiNote("props.items 缺失：卡片列表需要 [{title, description}]")
        return
    }
    val items = GuiResolver.holdBackLast(arr, streaming)
    if (items.isEmpty()) {
        GuiNote("props.items 里还没有完整卡片")
        return
    }
    GuiCard {
        GuiTitle(node.props.optString("title", ""), accent = Accent500)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEachIndexed { i, o ->
                Column(
                    Modifier
                        .width(176.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.bgPrimary)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .clickable {
                            onAction("【界面交互】用户在卡片列表里点开了「${o.optString("title", "第${i + 1}项")}」")
                        }
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val badge = o.optString("badge", "")
                    if (badge.isNotBlank()) GuiPill(badge, Accent500, Color(0x140083FF))
                    Text(
                        o.optString("title", "第${i + 1}项"),
                        style = txt(11.5f, 16f, FontWeight.Medium),
                        color = p.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val desc = o.optString("description", "")
                    if (desc.isNotBlank()) {
                        Text(desc, style = txt(10f, 15f), color = p.textSecondary, maxLines = 4)
                    }
                }
            }
        }
    }
}

/* ───────────────────────── map ───────────────────────── */

@Composable
private fun MapView(node: GuiNode, streaming: Boolean) {
    val p = Tok
    val arr = node.props.optJSONArray("points")
    if (arr == null) {
        GuiNote("props.points 缺失：地图需要 [{label, x, y}]（x/y 为 0..1）")
        return
    }
    val pts = GuiResolver.holdBackLast(arr, streaming)
    if (pts.isEmpty()) {
        GuiNote("props.points 里还没有完整点位")
        return
    }
    GuiCard {
        GuiTitle(node.props.optString("title", ""), accent = Accent500)
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(p.bgPrimary)
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val grid = p.border
                for (i in 1..4) {
                    val x = size.width * i / 5f
                    drawLine(grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    val y = size.height * i / 5f
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                pts.forEach { o ->
                    val x = o.optDouble("x", 0.5).coerceIn(0.0, 1.0).toFloat() * size.width
                    val y = o.optDouble("y", 0.5).coerceIn(0.0, 1.0).toFloat() * size.height
                    drawCircle(Accent500.copy(alpha = 0.18f), radius = 12f, center = Offset(x, y))
                    drawCircle(Accent500, radius = 4.5f, center = Offset(x, y))
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        pts.forEachIndexed { i, o ->
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${i + 1}",
                    style = txt(9.5f, 13f, FontWeight.Medium),
                    color = Accent500,
                    modifier = Modifier.width(15.dp),
                )
                Text(
                    o.optString("label", "点位${i + 1}"),
                    style = txt(10f, 14f),
                    color = p.textSecondary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val note = o.optString("note", "")
                if (note.isNotBlank()) {
                    Text(note, style = txt(9.5f, 13f), color = p.textTertiary, maxLines = 1)
                }
            }
        }
    }
}

/* ───────────────────────── weather ───────────────────────── */

@Composable
private fun WeatherView(node: GuiNode, streaming: Boolean) {
    val p = Tok
    val loc = node.props.optString("location", "")
    val temp = node.props.optString("temperature", "")
    val cond = node.props.optString("condition", "")
    GuiCard {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                if (loc.isNotBlank()) {
                    Text(loc, style = txt(11.5f, 16f, FontWeight.Medium), color = p.textPrimary, maxLines = 1)
                }
                if (cond.isNotBlank()) {
                    Text(cond, style = txt(10f, 14f), color = p.textTertiary, maxLines = 1)
                }
            }
            Text(
                if (temp.contains("°")) temp else "$temp°",
                style = txt(26f, 32f, FontWeight.SemiBold),
                color = p.textPrimary,
            )
        }
        val fc = node.props.optJSONArray("forecast")
        if (fc != null) {
            val days = GuiResolver.holdBackLast(fc, streaming)
            if (days.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                GuiDivider()
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    days.forEach { d ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(d.optString("day", ""), style = txt(9.5f, 13f), color = p.textTertiary, maxLines = 1)
                            Text(
                                d.optString("condition", ""),
                                style = txt(9.5f, 13f),
                                color = p.textSecondary,
                                maxLines = 1,
                            )
                            Row {
                                Text(
                                    d.optString("high", "-"),
                                    style = txt(10.5f, 14f, FontWeight.Medium),
                                    color = p.textPrimary,
                                )
                                Text(
                                    " / ${d.optString("low", "-")}",
                                    style = txt(10.5f, 14f),
                                    color = p.textTertiary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ───────────────────────── timeline ───────────────────────── */

@Composable
private fun TimelineView(node: GuiNode, streaming: Boolean) {
    val p = Tok
    val arr = node.props.optJSONArray("events")
    if (arr == null) {
        GuiNote("props.events 缺失：时间线需要 [{title, time}]")
        return
    }
    val evs = GuiResolver.holdBackLast(arr, streaming)
    if (evs.isEmpty()) {
        GuiNote("props.events 里还没有完整事件")
        return
    }
    GuiCard {
        GuiTitle(node.props.optString("title", ""), accent = Accent500)
        Spacer(Modifier.height(10.dp))
        evs.forEachIndexed { i, e ->
            Row(Modifier.fillMaxWidth()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(12.dp)) {
                    val st = e.optString("status", "").lowercase()
                    val dot = when (st) {
                        "done" -> GUIGreen
                        "error", "failed" -> GUIRed
                        "active", "running" -> Accent500
                        else -> p.iconQuaternary
                    }
                    Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                    if (i != evs.size - 1) {
                        Box(Modifier.width(1.dp).height(28.dp).background(p.border))
                    }
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f).padding(bottom = 7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            e.optString("title", ""),
                            style = txt(11f, 16f, FontWeight.Medium),
                            color = p.textPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val time = e.optString("time", "")
                        if (time.isNotBlank()) {
                            Text(time, style = txt(9.5f, 13f), color = p.textTertiary, maxLines = 1)
                        }
                    }
                    val desc = e.optString("description", "")
                    if (desc.isNotBlank()) {
                        Text(desc, style = txt(10f, 14f), color = p.textSecondary, maxLines = 2)
                    }
                }
            }
        }
    }
}

/* ───────────────────────── confirmation ───────────────────────── */

@Composable
private fun ConfirmationView(node: GuiNode, onAction: (String) -> Unit) {
    val p = Tok
    var state by remember(node.props.toString()) { mutableStateOf("") }
    val title = node.props.optString("title", "确认")
    GuiCard {
        Text(title, style = txt(12.5f, 17f, FontWeight.SemiBold), color = p.textPrimary)
        val desc = node.props.optString("description", "")
        if (desc.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            Text(desc, style = txt(11f, 16f), color = p.textSecondary)
        }
        val rows = node.props.optJSONArray("details")
        if (rows != null) {
            Spacer(Modifier.height(8.dp))
            for (i in 0 until rows.length()) {
                val r = rows.optJSONObject(i) ?: continue
                Row(Modifier.fillMaxWidth().padding(vertical = 1.5.dp)) {
                    Text(
                        r.optString("label", ""),
                        style = txt(10f, 14f),
                        color = p.textTertiary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    Text(
                        r.optString("value", ""),
                        style = txt(10f, 14f, FontWeight.Medium),
                        color = p.textPrimary,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when (state) {
                "ok" -> Text("已确认", style = txt(10.5f, 14f, FontWeight.Medium), color = GUIGreen)
                "no" -> Text("已取消", style = txt(10.5f, 14f, FontWeight.Medium), color = p.textTertiary)
                else -> {
                    GuiButton(node.props.optString("confirmLabel", "确认")) {
                        state = "ok"
                        onAction("【界面交互】用户确认了「$title」")
                    }
                    GuiButton(node.props.optString("cancelLabel", "取消"), primary = false) {
                        state = "no"
                        onAction("【界面交互】用户取消了「$title」")
                    }
                }
            }
        }
    }
}

/* ───────────────────────── text / button ───────────────────────── */

@Composable
private fun TextView(node: GuiNode) {
    val p = Tok
    val content = node.props.optString("content", node.props.optString("text", ""))
    if (content.isBlank()) {
        GuiNote("props.content 为空")
        return
    }
    val hint = node.props.optString("usageHint", "body").lowercase()
    val style = when (hint) {
        "h1" -> txt(18f, 25f, FontWeight.SemiBold)
        "h2" -> txt(15f, 21f, FontWeight.SemiBold)
        "h3" -> txt(13f, 19f, FontWeight.Medium)
        "caption" -> txt(10f, 14f)
        else -> txt(12f, 19f)
    }
    val color = when (hint) {
        "caption" -> p.textTertiary
        "h1", "h2", "h3" -> p.textPrimary
        else -> p.textSecondary
    }
    Text(content, style = style, color = color)
}

@Composable
private fun ButtonView(node: GuiNode, onAction: (String) -> Unit) {
    val label = node.props.optString("label", "按钮")
    val action = node.props.optString("action", label)
    var clicked by remember(node.props.toString()) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        GuiButton(label, enabled = !clicked) {
            clicked = true
            val payload = node.props.optJSONObject("payload")
            onAction(
                "【界面交互】用户点击了按钮「$label」（action=$action）" +
                    if (payload != null) "，附带数据：$payload" else ""
            )
        }
        if (clicked) {
            Spacer(Modifier.width(8.dp))
            Text("已点击", style = txt(10f, 14f), color = GUIGreen)
        }
    }
}