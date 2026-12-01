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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import cxyra.agent.agent.SessionStore
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val DAY = 24L * 60 * 60 * 1000
private val EaseOutQuart = CubicBezierEasing(0.165f, 0.84f, 0.44f, 1f)
private val DotSpring = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

/**
 * 新对话欢迎面板 —— 1:1 复刻 21st.dev「DotGraphCard」：
 * 大号细体数值 + 今天/本周/全部切换 + 点阵柱状图 + 悬浮提示 + 三项汇总。
 * 数据全部来自真实 API usage（meter.jsonl / usage 事件），无演示值。
 */
@Composable
fun DashboardWelcome(state: AppState, modifier: Modifier = Modifier) {
    val p = Tok
    val dark = p.isDark
    val line = if (dark) Color(0xFF2A2A2A) else Color(0xFFEAEAEA)
    val dotLight = if (dark) Color(0xFF3E3E3E) else Color(0xFFC4C4C4)
    val dotDark = if (dark) Color(0xFFE2E2E2) else Color(0xFF555555)
    val tipBg = if (dark) Color(0xFFF5F5F5) else Color(0xFF111111)
    val tipFg = if (dark) Color(0xFF111111) else Color(0xFFFFFFFF)
    val tipMuted = if (dark) Color(0xFF6B6B6B) else Color(0xFFA0A0A0)

    var tab by remember { mutableIntStateOf(2) }
    var snapshot by remember { mutableStateOf<UsageSnapshot?>(null) }

    LaunchedEffect(state.sessions.size, state.sessionTokens) {
        snapshot = withContext(Dispatchers.IO) {
            state.agent?.let { UsageSnapshot(it.store.usageTicks()) }
        }
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
        ) {
            Column(Modifier.fillMaxWidth()) {
                /* ---- 头部：标题 + 大号计数 + 范围切换 ---- */
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 20.dp, top = 22.dp, bottom = 18.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    HeaderValue(
                        snapshot = snapshot,
                        tab = tab,
                        ink = p.textPrimary,
                        muted = p.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        listOf("今天", "本周", "全部").forEachIndexed { i, label ->
                            Text(
                                appText(label),
                                style = txt(10.5f, 14f, FontWeight.Medium, letterSpacing = 1f),
                                color = if (tab == i) p.textPrimary else p.textTertiary,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { tab = i },
                            )
                        }
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(line))

                /* ---- 正文：点阵图 + 区间图例 + 三项汇总 ---- */
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 18.dp),
                ) {
                    val graph = remember(tab, snapshot) { snapshot?.graph(tab) }
                    DotGraph(
                        graph = graph,
                        tab = tab,
                        dotLight = dotLight,
                        dotDark = dotDark,
                        tipBg = tipBg,
                        tipFg = tipFg,
                        tipMuted = tipMuted,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            "${appText(graph?.prevCaption ?: "")} ${compact(graph?.prevTotal ?: 0)}",
                            style = txt(12f, 16f, FontWeight.Medium, mono = true),
                            color = p.textTertiary,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${appText(graph?.curCaption ?: "")} ${compact(graph?.curTotal ?: 0)}",
                            style = txt(12f, 16f, FontWeight.Medium, mono = true),
                            color = p.textPrimary,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(line))
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        StatCell(appText("总用量"), compact(snapshot?.total ?: 0), p.textPrimary, p.textTertiary, Modifier.weight(1f))
                        VDivider(line)
                        StatCell(appText("本周"), compact(snapshot?.week ?: 0), p.textPrimary, p.textTertiary, Modifier.weight(1f))
                        VDivider(line)
                        StatCell(appText("今天"), compact(snapshot?.today ?: 0), p.textPrimary, p.textTertiary, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderValue(
    snapshot: UsageSnapshot?,
    tab: Int,
    ink: Color,
    muted: Color,
    modifier: Modifier = Modifier,
) {
    val target = when (tab) {
        0 -> snapshot?.today ?: 0L
        1 -> snapshot?.week ?: 0L
        else -> snapshot?.total ?: 0L
    }
    val counter = remember { Animatable(0f) }
    LaunchedEffect(tab, snapshot) {
        counter.animateTo(target.toFloat(), tween(900, easing = EaseOutQuart))
    }
    Column(modifier) {
        Text(
            appText("TOKEN 用量"),
            style = txt(10.5f, 14f, FontWeight.Medium, letterSpacing = 1.2f),
            color = muted,
            maxLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                bigNumber(counter.value.roundToLong()),
                style = txt(42f, 44f, FontWeight.Light, letterSpacing = -1.2f),
                color = ink,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                "tokens",
                style = txt(15f, 20f, FontWeight.Light, letterSpacing = -0.2f),
                color = muted,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 5.dp),
            )
        }
    }
}

@Composable
private fun DotGraph(
    graph: Graph?,
    tab: Int,
    dotLight: Color,
    dotDark: Color,
    tipBg: Color,
    tipFg: Color,
    tipMuted: Color,
) {
    var selected by remember(graph) { mutableStateOf<Int?>(null) }
    var bodyW by remember { mutableIntStateOf(0) }
    var tipW by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    LaunchedEffect(selected) {
        if (selected != null) {
            delay(2400)
            selected = null
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .height(120.dp)
            .onSizeChanged { bodyW = it.width },
    ) {
        Row(
            Modifier.fillMaxSize(),
            verticalAlignment = Alignment.Bottom,
        ) {
            graph?.columns?.forEachIndexed { i, col ->
                DotColumn(
                    index = i,
                    col = col,
                    tab = tab,
                    dim = selected != null && selected != i,
                    dotLight = dotLight,
                    dotDark = dotDark,
                    modifier = Modifier.weight(1f),
                ) { selected = if (selected == i) null else i }
            }
        }

        val sel = selected
        if (sel != null && graph != null && sel in graph.columns.indices) {
            val col = graph.columns[sel]
            val center = bodyW * (sel + 0.5f) / graph.columns.size
            val x = (center - tipW / 2f).coerceIn(0f, (bodyW - tipW).coerceAtLeast(0).toFloat())
            Row(
                Modifier
                    .offset { IntOffset(x.roundToInt(), with(density) { (-13).dp.roundToPx() }) }
                    .onSizeChanged { tipW = it.width }
                    .shadow(6.dp, RoundedCornerShape(6.dp))
                    .background(tipBg, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(col.label, style = txt(11f, 15f, FontWeight.Medium), color = tipFg, maxLines = 1)
                Spacer(Modifier.width(4.dp))
                Text("${compact(col.amount)} tok", style = txt(11f, 15f, FontWeight.Medium), color = tipMuted, maxLines = 1)
            }
        }
    }
}

@Composable
private fun DotColumn(
    index: Int,
    col: DotColumn,
    tab: Int,
    dim: Boolean,
    dotLight: Color,
    dotDark: Color,
    modifier: Modifier = Modifier,
    onPick: () -> Unit,
) {
    Box(
        modifier
            .fillMaxHeight()
            .graphicsLayer { alpha = if (dim) 0.25f else 1f }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onPick,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.Bottom),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            repeat(col.dots) { d ->
                Dot(
                    colIndex = index,
                    dotIndex = d,
                    tabKey = tab,
                    color = if (col.dark) dotDark else dotLight,
                )
            }
        }
    }
}

@Composable
private fun Dot(
    colIndex: Int,
    dotIndex: Int,
    tabKey: Int,
    color: Color,
) {
    val anim = remember { Animatable(0f) }
    val density = LocalDensity.current
    LaunchedEffect(tabKey, colIndex, dotIndex) {
        anim.snapTo(0f)
        delay(colIndex * 20L + dotIndex * 40L)
        anim.animateTo(
            targetValue = 1f,
            animationSpec = tween(420, easing = DotSpring),
        )
    }
    val progress by anim.asState()
    Box(
        Modifier
            .size(4.dp)
            .graphicsLayer {
                scaleX = progress
                scaleY = progress
                alpha = progress.coerceIn(0f, 1f)
                translationY = (1f - progress) * with(density) { 10.dp.toPx() }
            }
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    ink: Color,
    muted: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = txt(10f, 14f, FontWeight.Medium, letterSpacing = 1.2f),
            color = muted,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            style = txt(16f, 20f, FontWeight.Medium, letterSpacing = -0.2f, mono = true),
            color = ink,
            maxLines = 1,
        )
    }
}

@Composable
private fun VDivider(line: Color) {
    Box(Modifier.width(1.dp).height(26.dp).background(line))
}

/* ───────────────────────── 数据模型 ───────────────────────── */

private data class DotColumn(
    val dots: Int,
    val dark: Boolean,
    val label: String,
    val amount: Long,
)

private data class Graph(
    val columns: List<DotColumn>,
    val prevTotal: Long,
    val curTotal: Long,
    val prevCaption: String,
    val curCaption: String,
)

/** 全部会话的真实请求用量快照；图按「上一周期 vs 本周期」两段着色。 */
private class UsageSnapshot(private val ticks: List<SessionStore.UsageTick>) {
    private val startToday: Long
    private val startWeek: Long

    init {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        startToday = c.timeInMillis
        c.firstDayOfWeek = Calendar.MONDAY
        val delta = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
        c.add(Calendar.DAY_OF_YEAR, -delta)
        startWeek = c.timeInMillis
    }

    val today: Long = ticks.filter { it.time >= startToday }.sumOf { it.tokens }
    val week: Long = ticks.filter { it.time >= startWeek }.sumOf { it.tokens }
    val total: Long = ticks.sumOf { it.tokens }

    fun graph(tab: Int): Graph = when (tab) {
        0 -> buildGraph(
            prevStart = startToday - DAY, prevEnd = startToday,
            curStart = startToday, curEnd = startToday + DAY,
            n = 12, prevCaption = "昨日", curCaption = "今日", mode = 0,
        )
        1 -> buildGraph(
            prevStart = startWeek - 7 * DAY, prevEnd = startWeek,
            curStart = startWeek, curEnd = startWeek + 7 * DAY,
            n = 14, prevCaption = "上周", curCaption = "本周", mode = 1,
        )
        else -> buildGraph(
            prevStart = startToday - 59 * DAY, prevEnd = startToday - 29 * DAY,
            curStart = startToday - 29 * DAY, curEnd = startToday + DAY,
            n = 15, prevCaption = "前30天", curCaption = "近30天", mode = 2,
        )
    }

    private fun buildGraph(
        prevStart: Long,
        prevEnd: Long,
        curStart: Long,
        curEnd: Long,
        n: Int,
        prevCaption: String,
        curCaption: String,
        mode: Int,
    ): Graph {
        val prev = LongArray(n)
        val cur = LongArray(n)
        val prevSpan = (prevEnd - prevStart).coerceAtLeast(1L)
        val curSpan = (curEnd - curStart).coerceAtLeast(1L)
        for (t in ticks) {
            if (t.time in prevStart until prevEnd) {
                val i = (((t.time - prevStart) * n) / prevSpan).toInt().coerceIn(0, n - 1)
                prev[i] += t.tokens
            } else if (t.time in curStart until curEnd) {
                val i = (((t.time - curStart) * n) / curSpan).toInt().coerceIn(0, n - 1)
                cur[i] += t.tokens
            }
        }
        val peak = prev.maxOrNull()!!.coerceAtLeast(cur.maxOrNull()!!)
        val cols = ArrayList<DotColumn>(n * 2)
        for (i in 0 until n) {
            val a = prevStart + prevSpan * i / n
            val b = prevStart + prevSpan * (i + 1) / n
            cols += DotColumn(dots(prev[i], peak), false, bucketLabel(a, b, mode, false), prev[i])
        }
        for (i in 0 until n) {
            val a = curStart + curSpan * i / n
            val b = curStart + curSpan * (i + 1) / n
            cols += DotColumn(dots(cur[i], peak), true, bucketLabel(a, b, mode, true), cur[i])
        }
        return Graph(cols, prev.sum(), cur.sum(), prevCaption, curCaption)
    }
}

private fun dots(value: Long, peak: Long): Int {
    if (value <= 0L || peak <= 0L) return 0
    return ((value * 12 + peak - 1) / peak).toInt().coerceIn(1, 12)
}

private fun bucketLabel(a: Long, b: Long, mode: Int, current: Boolean): String {
    val zone = java.util.TimeZone.getTimeZone(cxyra.agent.agent.AgentConfig.timeZoneId)
    val ca = Calendar.getInstance(zone).apply { timeInMillis = a }
    val cb = Calendar.getInstance(zone).apply { timeInMillis = b }
    val day = SimpleDateFormat("M/d", Locale.getDefault()).apply { timeZone = zone }
    return when (mode) {
        0 -> {
            val end = if (ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)) {
                cb.get(Calendar.HOUR_OF_DAY)
            } else {
                24
            }
            val prefix = if (current) "今" else "昨"
            "$prefix ${ca.get(Calendar.HOUR_OF_DAY)}–${end}时"
        }
        1 -> "${day.format(ca.time)} ${ca.get(Calendar.HOUR_OF_DAY)}时"
        else -> {
            // 近30天每列 2 个自然日：跨天的列标出区间，避免把今天的数据标成昨天
            val end = Calendar.getInstance().apply { timeInMillis = b - 1 }
            val sameDay = ca.get(Calendar.YEAR) == end.get(Calendar.YEAR) &&
                ca.get(Calendar.DAY_OF_YEAR) == end.get(Calendar.DAY_OF_YEAR)
            if (sameDay) day.format(ca.time) else "${day.format(ca.time)}–${day.format(end.time)}"
        }
    }
}

private fun bigNumber(v: Long): String =
    if (v >= 1_000_000L) compact(v) else String.format(Locale.US, "%,d", v)

private fun compact(v: Long): String = when {
    v >= 1_000_000L -> String.format(Locale.US, "%.1fM", v / 1_000_000.0)
    v >= 10_000L -> String.format(Locale.US, "%.0fK", v / 1_000.0)
    v >= 1_000L -> String.format(Locale.US, "%.1fK", v / 1_000.0)
    else -> v.toString()
}