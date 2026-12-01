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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.IcGlobe2
import androidx.compose.ui.graphics.asImageBitmap
import cxyra.agent.ui.Tok
import cxyra.agent.agent.BrowserRuntime
import cxyra.agent.ui.txt
import kotlin.math.cos
import kotlin.math.sin

/** 爬虫页面状态：排队 / 抓取中 / 已抓取 / 跳过 / 失败。 */
enum class CrawlState { QUEUED, FETCHING, FETCHED, SKIPPED, FAILED }

data class CrawlPage(
    val url: String,
    val depth: Int,
    val parent: String? = null,
    val state: CrawlState = CrawlState.QUEUED,
    val reason: String? = null,
)

/** 浏览器的一次具体动作（打开/读取/点击/输入/截图…），显示在爬虫面板里。 */
data class BrowserAction(
    val kind: String,      // open | read | click | type | scroll | key | shot | net
    val target: String,
    val ok: Boolean = true,
    val note: String? = null,
)

/**
 * 浏览器爬虫进度面板（按 chatcn crawl-progress 规格）：
 * 起始页在圆心，每一层链接落在一圈上；已抓取实心、排队空心、
 * 跳过琥珀菱形、失败红方块；下方按层统计与日志（含跳过原因）。
 */
@Composable
fun CrawlProgressPanel(state: AppState) {
    if (!state.crawlOpen) return
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    fun t(cn: String, english: String) = if (en) english else cn

    val pages = state.crawlPages
    val root = state.crawlRoot
    val status = state.crawlStatus

    // 只有右上角「×」能关闭；点面板外空白不再关闭
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 面板高度跟着内容走，最多占满可用空间：上下不再留大块空白
        val avail = maxHeight
        val webH = (avail * 0.40f).coerceIn(180.dp, 420.dp)
        Column(
            Modifier
                .padding(start = 8.dp, end = 8.dp, top = 6.dp)
                .fillMaxWidth()
                .heightIn(max = avail - 8.dp)
                .then(menuGlassBackground(state, RoundedCornerShape(16.dp)))
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            /* 标题 + 状态 + 关闭 */
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("浏览器", "Browser"), style = txt(14f, 20f, FontWeight.SemiBold), color = p.textPrimary)
                    Text(
                        root.ifBlank { t("尚未打开页面", "No page opened yet") },
                        style = txt(10.5f, 14f), color = p.textTertiary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(status)
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable { state.crawlOpen = false; state.crawlUserClosed = true },
                    contentAlignment = Alignment.Center
                ) { Icon(IcCloseX, 13.dp, p.iconSecondary) }
            }

            Spacer(Modifier.height(4.dp))

            /* 浏览器画面：直接把真实 WebView 嵌进面板 —— 与浏览器同源，帧级实时，不是截图。
               尺寸按面板剩余高度的一半，画面本身不缩放。 */
            val ctx = androidx.compose.ui.platform.LocalContext.current
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(webH)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (p.isDark) Color(0xFF0B0B0C) else Color(0xFFFFFFFF))
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
            ) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { c ->
                        BrowserRuntime.webView(c).also { wv ->
                            // 只读预览：面板里不接管手势，滚动交给面板
                            wv.isFocusable = false
                            wv.isFocusableInTouchMode = false
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    update = { wv ->
                        // 挂载后强制刷新一次，确保 WebView 以真实尺寸重新绘制（不是缓存截图）
                        wv.requestLayout()
                        wv.invalidate()
                    }
                )
            }

            // 当前页面地址
            Text(
                BrowserRuntime.snapshot().url.takeIf { it.isNotBlank() && it != "about:blank" }
                    ?: t("about:blank", "about:blank"),
                style = txt(9.5f, 13f, mono = true), color = p.textTertiary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )

            Spacer(Modifier.height(4.dp))

            /* 按层统计（按面板高度比例分配，随面板一起变） */
            val byDepth = pages.groupBy { it.depth }.toSortedMap()
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 62.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                byDepth.forEach { (depth, list) ->
                    val fetched = list.count { it.state == CrawlState.FETCHED }
                    val skipped = list.count { it.state == CrawlState.SKIPPED }
                    val failed = list.count { it.state == CrawlState.FAILED }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            t("第 $depth 层", "Depth $depth"),
                            style = txt(10.5f, 14f), color = p.textTertiary,
                            modifier = Modifier.width(58.dp)
                        )
                        Box(
                            Modifier
                                .height(5.dp)
                                .weight(fetched.toFloat().coerceAtLeast(0.06f))
                                .clip(RoundedCornerShape(3.dp))
                                .background(Accent500.copy(alpha = 0.55f))
                        )
                        if (skipped > 0) Box(
                            Modifier
                                .padding(start = 3.dp)
                                .height(5.dp)
                                .weight(skipped.toFloat())
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(0xFFD97706).copy(alpha = 0.5f))
                        )
                        if (failed > 0) Box(
                            Modifier
                                .padding(start = 3.dp)
                                .height(5.dp)
                                .weight(failed.toFloat())
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(0xFFDC2626).copy(alpha = 0.5f))
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "$fetched/${list.size}",
                            style = txt(10f, 13f, mono = true), color = p.textTertiary
                        )
                    }
                }
            }

            Spacer(Modifier.height(3.dp))

            /* 浏览器操作流水：打开/读取/点击/输入，逐步实时显示 */
            Text(t("浏览器操作", "Browser actions"), style = txt(10.5f, 14f, FontWeight.Medium), color = p.textTertiary)
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 74.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (state.browserActions.isEmpty()) {
                    Text(
                        t("等待浏览器的第一步动作…", "Waiting for the first browser action…"),
                        style = txt(10.5f, 14f), color = p.textTertiary
                    )
                }
                state.browserActions.asReversed().take(30).forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            actionLabel(a.kind, en),
                            style = txt(9.5f, 13f), color = if (a.ok) p.textTertiary else Color(0xFFDC2626),
                            modifier = Modifier.width(if (en) 46.dp else 34.dp)
                        )
                        Text(
                            a.target,
                            style = txt(10f, 13f, mono = true), color = p.textSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        a.note?.let {
                            Text(" · $it", style = txt(9.5f, 13f), color = p.textTertiary, maxLines = 1)
                        }
                    }
                }
            }

            Spacer(Modifier.height(3.dp))

            /* 日志：每条说明状态与原因 */
            Text(t("日志", "Log"), style = txt(10.5f, 14f, FontWeight.Medium), color = p.textTertiary)
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 96.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (pages.isEmpty()) {
                    Text(
                        t("还没有抓取记录。让 AI 打开或点击网页后，这里会实时出现。", "No pages yet. Browser actions will appear here."),
                        style = txt(10.5f, 14f), color = p.textTertiary
                    )
                }
                pages.asReversed().take(40).forEach { page ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(stateColor(page.state))
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stateText(page.state, en),
                            style = txt(10f, 13f), color = p.textTertiary,
                            modifier = Modifier.width(if (en) 62.dp else 42.dp)
                        )
                        Text(
                            page.url,
                            style = txt(10f, 13f, mono = true), color = p.textSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        page.reason?.let {
                            Text(
                                " · $it",
                                style = txt(9.5f, 13f), color = Color(0xFFD97706),
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun actionLabel(kind: String, en: Boolean): String = when (kind) {
    "open" -> if (en) "open" else "打开"
    "read" -> if (en) "read" else "读取"
    "click" -> if (en) "click" else "点击"
    "type" -> if (en) "type" else "输入"
    "scroll" -> if (en) "scroll" else "滚动"
    "key" -> if (en) "key" else "按键"
    "shot" -> if (en) "shot" else "截图"
    "net" -> if (en) "net" else "请求"
    else -> kind
}

private fun stateColor(s: CrawlState): Color = when (s) {
    CrawlState.FETCHED -> Accent500
    CrawlState.FETCHING -> Color(0xFF7EA6FF)
    CrawlState.QUEUED -> Color(0xFF9CA3AF)
    CrawlState.SKIPPED -> Color(0xFFD97706)
    CrawlState.FAILED -> Color(0xFFDC2626)
}

private fun stateText(s: CrawlState, en: Boolean): String = when (s) {
    CrawlState.FETCHED -> if (en) "fetched" else "已抓取"
    CrawlState.FETCHING -> if (en) "loading" else "加载中"
    CrawlState.QUEUED -> if (en) "queued" else "排队"
    CrawlState.SKIPPED -> if (en) "skipped" else "跳过"
    CrawlState.FAILED -> if (en) "failed" else "失败"
}

@Composable
private fun StatusPill(status: String) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    val label = when (status) {
        "crawling" -> if (en) "Active" else "进行中"
        "paused" -> if (en) "Paused" else "已暂停"
        "done" -> if (en) "Done" else "已完成"
        "error" -> if (en) "Error" else "出错"
        else -> if (en) "Idle" else "空闲"
    }
    val color = when (status) {
        "crawling" -> Accent500
        "paused" -> Color(0xFFD97706)
        "error" -> Color(0xFFDC2626)
        else -> p.textTertiary
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(label, style = txt(9.5f, 13f, FontWeight.Medium), color = color)
    }
}

/**
 * 环形树：起始页在圆心；每一层链接落在一圈上，并落在“链接它的父页面”的弧段内，
 * 因此某一区扇出或断头一眼可见。已抓取实心、排队空心、跳过琥珀菱形、失败红方块。
 */
@Composable
private fun CrawlRings(pages: List<CrawlPage>, pulse: Int) {
    val p = Tok
    Canvas(Modifier.fillMaxSize().padding(8.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val byDepth = pages.groupBy { it.depth }
        val maxDepth = (pages.maxOfOrNull { it.depth } ?: 0).coerceAtLeast(1)
        val step = (size.minDimension / 2f - 16f) / (maxDepth + 0.35f)

        // 层环（虚线感的细圈，越外层越淡）
        for (d in 1..maxDepth) {
            drawCircle(
                color = p.border.copy(alpha = 0.55f - d * 0.06f),
                radius = step * d,
                center = Offset(cx, cy),
                style = Stroke(width = 1f)
            )
        }

        // 起点：实心圆 + 外圈
        drawCircle(color = Accent500.copy(alpha = 0.95f), radius = 5f, center = Offset(cx, cy))
        drawCircle(
            color = Accent500.copy(alpha = 0.35f), radius = 9f,
            center = Offset(cx, cy), style = Stroke(width = 1f)
        )

        // 每层按父页分组，兄弟节点共享父页面弧段
        val arcs = mutableMapOf<String, Pair<Float, Float>>()
        for (depth in 1..maxDepth) {
            val list = byDepth[depth] ?: continue
            list.groupBy { it.parent ?: "" }.forEach { (parentKey, siblings) ->
                val arc = arcs[parentKey]
                val startAngle = arc?.first ?: (-Math.PI / 2).toFloat()
                val sweep = arc?.second ?: (2 * Math.PI).toFloat()
                val spread = sweep / siblings.size
                siblings.forEachIndexed { i, page ->
                    val angle = startAngle + spread * (i + 0.5f)
                    arcs[page.url] = (angle - spread / 2f) to spread
                    val r = step * depth
                    val x = cx + (cos(angle) * r).toFloat()
                    val y = cy + (sin(angle) * r).toFloat()
                    // 父连接线：父页面角度位置 → 自身
                    val parentAngle = arcs[page.parent]?.let { (a, s) -> a + s / 2f } ?: angle
                    val pr = step * (depth - 1)
                    val px = if (depth == 1) cx else cx + (cos(parentAngle) * pr).toFloat()
                    val py = if (depth == 1) cy else cy + (sin(parentAngle) * pr).toFloat()
                    drawLine(
                        color = p.border.copy(alpha = 0.40f),
                        start = Offset(px, py),
                        end = Offset(x, y),
                        strokeWidth = 0.8f
                    )
                    val c = stateColor(page.state)
                    when (page.state) {
                        CrawlState.SKIPPED -> {
                            val sz = 3.0f
                            val diamond = Path().apply {
                                moveTo(x, y - sz); lineTo(x + sz, y)
                                lineTo(x, y + sz); lineTo(x - sz, y); close()
                            }
                            drawPath(diamond, c)
                        }
                        CrawlState.FAILED -> drawRect(
                            color = c,
                            topLeft = Offset(x - 2.5f, y - 2.5f),
                            size = androidx.compose.ui.geometry.Size(5f, 5f)
                        )
                        CrawlState.FETCHED -> drawCircle(color = c, radius = 2.8f, center = Offset(x, y))
                        CrawlState.FETCHING -> drawCircle(
                            color = c, radius = 3.0f, center = Offset(x, y), style = Stroke(width = 1.6f)
                        )
                        CrawlState.QUEUED -> drawCircle(
                            color = c, radius = 2.4f, center = Offset(x, y), style = Stroke(width = 1.1f)
                        )
                    }
                }
            }
        }
    }
}
