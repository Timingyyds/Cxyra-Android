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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcChevronRight
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

/** 文件被 Agent 处理的方式。 */
enum class RepoTouch { ADDED, MODIFIED, DELETED, RENAMED, READ }

data class RepoFile(
    val path: String,
    val size: Int = 0,      // 行数
    val churn: Int = 0,     // 窗口内提交数
    val touch: RepoTouch? = null,
)

/** squarified treemap 的一块。 */
private data class Tile(
    val file: RepoFile,
    val x: Float, val y: Float, val w: Float, val h: Float,
)

/**
 * 仓库地图（按 chatcn repo-map 规格）：
 * squarified treemap，按行数或 churn 定面积；改动文件描边并标注 A/M/D/R，
 * 仅被读取的文件用虚线；点击文件夹下钻。
 */
/** 顶层若只有一个目录（如全部文件都在 src/ 下），自动下钻到有内容可铺的那一层。 */
private fun autoStartPath(files: List<RepoFile>): List<String> {
    var cur = emptyList<String>()
    var guard = 0
    while (guard++ < 2) {
        val prefix = if (cur.isEmpty()) "" else cur.joinToString("/") + "/"
        val scoped = files.filter { it.path.startsWith(prefix) }
        if (scoped.isEmpty()) break
        val tops = scoped.map { it.path.drop(prefix.length).substringBefore('/') }.distinct()
        val hasDirectFile = scoped.any { it.path.drop(prefix.length).contains('/').not() }
        if (tops.size == 1 && !hasDirectFile) {
            cur = cur + tops.first()
        } else break
    }
    // 下钻后仍需有多个节点，否则退回（保证首屏能看到多个方块）
    while (cur.isNotEmpty()) {
        val prefix = cur.joinToString("/") + "/"
        val scoped = files.filter { it.path.startsWith(prefix) }
        val tops = scoped.map { it.path.drop(prefix.length).substringBefore('/') }.distinct()
        val filesHere = scoped.count { !it.path.drop(prefix.length).contains('/') }
        if (tops.size + filesHere > 1) break
        cur = cur.dropLast(1)
    }
    return cur
}

@Composable
fun RepoMapPanel(state: AppState) {
    if (!state.repoMapOpen) return
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    fun t(cn: String, english: String) = if (en) english else cn

    // 没有真实记录时展示示例仓库（folia-android 的真实文件树）
    val useSample = state.repoFiles.isEmpty()
    val files = if (useSample) RepoSample.files else state.repoFiles
    var metricChurn by remember { mutableStateOf(false) }
    // 初始视图自动下钻：避免顶层只有一个 src/ 时整屏只有一个方块
    var path by remember(useSample) {
        mutableStateOf(autoStartPath(files))
    }

    // 当前目录下的文件
    val scoped = files.filter { f -> path.isEmpty() || f.path.startsWith(path.joinToString("/") + "/") }
    val prefixLen = if (path.isEmpty()) 0 else path.joinToString("/").length + 1
    val current = scoped.map { f ->
        val rel = f.path.drop(prefixLen)
        val first = rel.substringBefore('/')
        val isDir = rel.contains('/')
        if (isDir) RepoFile("$first/", 0, 0, null) else f
    }.groupBy { it.path }.map { (k, v) ->
        val isDir = k.endsWith("/")
        val key = if (isDir) k.removeSuffix("/") else k
        val agg = v.sumOf { it.size }
        val churn = v.sumOf { it.churn }
        RepoFile(key + if (isDir) "/" else "", agg, churn, if (isDir) null else v.first().touch)
    }.let { list ->
        list.groupBy { it.path }.map { (_, g) ->
            val f = g.first()
            if (f.path.endsWith("/")) {
                val dirPath = (if (path.isEmpty()) "" else path.joinToString("/") + "/") + f.path
                val sub = files.filter { it.path.startsWith(dirPath) }
                f.copy(
                    size = sub.sumOf { it.size },
                    churn = sub.sumOf { it.churn },
                )
            } else f
        }
    }.sortedByDescending { if (metricChurn) it.churn else it.size }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .padding(start = 12.dp, end = 12.dp, top = 88.dp)
                .heightIn(max = 620.dp)
                .then(menuGlassBackground(state, RoundedCornerShape(16.dp)))
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .padding(12.dp)
        ) {
            /* 标题 + 指标切换 + 关闭 */
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("仓库地图", "Repo map"), style = txt(14f, 20f, FontWeight.SemiBold), color = p.textPrimary)
                    Text(
                        if (useSample) "${RepoSample.REPO_NAME} · " +
                            (if (en) "sample" else "示例") else
                            (if (en) "by ${if (metricChurn) "churn" else "lines of code"}"
                            else "按${if (metricChurn) "改动次数" else "代码行数"}"),
                        style = txt(10.5f, 14f), color = p.textTertiary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.bgTertiary)
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    listOf(t("行数", "Lines") to false, t("改动", "Churn") to true).forEach { (label, isChurn) ->
                        val selected = metricChurn == isChurn
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) p.bgPrimary else Color.Transparent)
                                .clickable { metricChurn = isChurn }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                label, style = txt(10f, 13f, FontWeight.Medium),
                                color = if (selected) p.textPrimary else p.textTertiary
                            )
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable { state.repoMapOpen = false },
                    contentAlignment = Alignment.Center
                ) { Icon(IcCloseX, 13.dp, p.iconSecondary) }
            }

            /* 面包屑 */
            if (path.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        "/",
                        style = txt(10f, 13f, mono = true), color = p.textTertiary,
                        modifier = Modifier.clickable { path = emptyList() }
                    )
                    path.forEachIndexed { i, seg ->
                        Text(
                            seg,
                            style = txt(10f, 13f, mono = true), color = Accent500,
                            modifier = Modifier.clickable { path = path.take(i + 1) }
                        )
                        if (i < path.lastIndex) Icon(IcChevronRight, 9.dp, p.textTertiary)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            /* treemap */
            if (current.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.bgSecondary),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        t("还没有文件记录。AI 读写文件后会出现在这里。", "No files yet. Files the agent touches appear here."),
                        style = txt(10.5f, 14f), color = p.textTertiary
                    )
                }
            } else {
                val total = current.sumOf { (if (metricChurn) it.churn else it.size).coerceAtLeast(1) }
                RepoTreemap(
                    files = files,
                    basePath = path,
                    metricChurn = metricChurn,
                ) { fullPath ->
                    path = fullPath.split('/').filter { it.isNotBlank() }
                }
            }

            Spacer(Modifier.height(6.dp))

            /* 图例 */
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(
                    "A" to (if (en) "added" else "新增"),
                    "M" to (if (en) "modified" else "修改"),
                    "D" to (if (en) "deleted" else "删除"),
                    "R" to (if (en) "renamed" else "重命名"),
                ).forEach { (letter, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(letter, style = txt(9.5f, 12f, FontWeight.SemiBold, mono = true), color = Accent500)
                        Text(label, style = txt(9.5f, 12f), color = p.textTertiary)
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    t("虚线＝仅读取", "dashed = read only"),
                    style = txt(9.5f, 12f), color = p.textTertiary
                )
            }
        }
    }
}

@Composable
private fun RepoTreemap(
    files: List<RepoFile>,
    basePath: List<String>,
    metricChurn: Boolean,
    onOpen: (String) -> Unit,
) {
    val p = Tok
    val density = androidx.compose.ui.platform.LocalDensity.current

    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(360.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(p.bgSecondary)
    ) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val tiles = remember(files, basePath, metricChurn, wPx, hPx) {
            buildTiles(files, basePath, metricChurn, wPx - 6f, hPx - 6f)
        }
        tiles.forEach { t ->
            val tw = with(density) { (t.w - 1.5f).toDp() }
            val th = with(density) { (t.h - 1.5f).toDp() }
            val tx = with(density) { (t.x + 3f).toDp() }
            val ty = with(density) { (t.y + 3f).toDp() }
            val isDir = t.isDir
            val accent = touchColor(t.touch)
            Box(
                Modifier
                    .offset(x = tx, y = ty)
                    .size(tw, th)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accent.copy(alpha = if (isDir) 0.10f else 0.26f))
                    .then(
                        if (t.touch == RepoTouch.READ)
                            Modifier.border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                        else if (t.touch != null)
                            Modifier.border(1.4.dp, accent, RoundedCornerShape(3.dp))
                        else Modifier
                    )
                    .then(if (isDir) Modifier.clickable { onOpen(t.fullPath) } else Modifier)
                    .padding(2.dp)
            ) {
                if (tw > 40.dp && th > 15.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        badgeOf(t.touch)?.let { letter ->
                            Text(letter, style = txt(7.5f, 9f, FontWeight.Bold, mono = true),
                                color = accent, maxLines = 1)
                            Spacer(Modifier.width(2.dp))
                        }
                        Text(
                            t.name,
                            style = txt(if (th > 26.dp) 9f else 8f, 10f),
                            color = p.textSecondary,
                            maxLines = if (th > 44.dp) 3 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private class MapTile(
    val name: String,
    val fullPath: String,
    val x: Float, val y: Float, val w: Float, val h: Float,
    val touch: RepoTouch?,
    val isDir: Boolean,
)

/**
 * 递归就地展开：文件夹块内部继续铺它的子块，直到块小到放不下名字为止。
 * 这样首屏就能看到整棵树的大致形状（与示例的“大文件夹就地展开”一致）。
 */
private fun buildTiles(
    files: List<RepoFile>,
    basePath: List<String>,
    churn: Boolean,
    width: Float,
    height: Float,
): List<MapTile> {
    val out = mutableListOf<MapTile>()
    val prefix = if (basePath.isEmpty()) "" else basePath.joinToString("/") + "/"
    val scoped = files.filter { it.path.startsWith(prefix) }

    // 当前层节点（文件夹聚合 + 直属文件）
    data class Node(val name: String, val isDir: Boolean, val size: Int, val churn: Int, val touch: RepoTouch?, val full: String)
    val nodes = mutableListOf<Node>()
    val byTop = scoped.groupBy { it.path.drop(prefix.length).substringBefore('/') }
    byTop.forEach { (top, group) ->
        val direct = group.firstOrNull { it.path.drop(prefix.length) == top }
        if (direct != null) {
            nodes += Node(top, false, direct.size, direct.churn, direct.touch, direct.path)
        } else {
            nodes += Node(
                top, true,
                group.sumOf { it.size }, group.sumOf { it.churn }, null,
                prefix + top,
            )
        }
    }
    if (nodes.isEmpty()) return out
    val metric = { n: Node -> (if (churn) n.churn else n.size).coerceAtLeast(1).toFloat() }
    val total = nodes.sumOf { metric(it).toDouble() }.toFloat().coerceAtLeast(1f)
    val rects = squarifyNodes(nodes.map { it to metric(it) }, total, width, height)

    rects.forEach { (node, r) ->
        out += MapTile(node.name, node.full, r.x, r.y, r.w, r.h, node.touch, node.isDir)
        // 文件夹且有空间：在内部继续铺一层（多级递归）
        if (node.isDir && r.w > 70f && r.h > 46f) {
            val inner = buildTiles(
                files, node.full.split('/'),
                churn, r.w - 6f, r.h - 6f,
            )
            inner.forEach { t ->
                out += MapTile(
                    t.name, t.fullPath,
                    r.x + 3f + t.x, r.y + 3f + t.y, t.w, t.h, t.touch, t.isDir,
                )
            }
        }
    }
    return out
}

/** squarified：把给定面积比例的节点铺成接近正方形的行。 */
private fun <T> squarifyNodes(
    items: List<Pair<T, Float>>,
    total: Float,
    width: Float,
    height: Float,
): List<Pair<T, Rect>> {
    val out = mutableListOf<Pair<T, Rect>>()
    var x = 0f; var y = 0f; var w = width; var h = height
    var rest = items
    while (rest.isNotEmpty() && w > 1f && h > 1f) {
        val restSum = rest.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(1f)
        val target = if (w >= h) h * h else w * w
        var sum = 0f
        val row = mutableListOf<Pair<T, Float>>()
        for (it in rest) {
            val area = it.second / total * (width * height)
            if (sum + area > target && row.isNotEmpty()) break
            row += it; sum += area
        }
        if (row.isEmpty()) { row += rest.first(); sum = 1f }
        if (w >= h) {
            val rowH = (sum / restSum * h).coerceIn(1f, h)
            var cx = x
            row.forEachIndexed { i, (n, _) ->
                val a = it2(row, i)
                val tw = if (i == row.lastIndex) (x + w) - cx else w * a
                out += n to Rect(cx, y, tw.coerceAtLeast(1f), rowH)
                cx += tw
            }
            y += rowH; h -= rowH
        } else {
            val colW = (sum / restSum * w).coerceIn(1f, w)
            var cy = y
            row.forEachIndexed { i, (n, _) ->
                val a = it2(row, i)
                val th = if (i == row.lastIndex) (y + h) - cy else h * a
                out += n to Rect(x, cy, colW, th.coerceAtLeast(1f))
                cy += th
            }
            x += colW; w -= colW
        }
        rest = rest.drop(row.size)
    }
    return out
}

private fun <T> it2(row: List<Pair<T, Float>>, i: Int): Float {
    val s = row.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(1f)
    return (row[i].second / s).coerceAtLeast(0.01f)
}

private data class Rect(val x: Float, val y: Float, val w: Float, val h: Float)

private fun badgeOf(t: RepoTouch?): String? = when (t) {
    RepoTouch.ADDED -> "A"
    RepoTouch.MODIFIED -> "M"
    RepoTouch.DELETED -> "D"
    RepoTouch.RENAMED -> "R"
    else -> null
}

private fun touchColor(t: RepoTouch?): Color = when (t) {
    RepoTouch.ADDED -> Color(0xFF16A34A)
    RepoTouch.MODIFIED -> Color(0xFF2563EB)
    RepoTouch.DELETED -> Color(0xFFDC2626)
    RepoTouch.RENAMED -> Color(0xFF7C3AED)
    RepoTouch.READ -> Color(0xFF6B7280)
    null -> Color(0xFF9CA3AF)
}

/** squarified treemap：尽量让方块接近正方形，名字放得下。 */
private fun squarify(
    items: List<RepoFile>,
    metricChurn: Boolean,
    total: Int,
    width: Float,
    height: Float,
): List<Tile> {
    if (items.isEmpty() || width <= 0f || height <= 0f) return emptyList()
    val out = mutableListOf<Tile>()
    var x = 0f
    var y = 0f
    var w = width
    var h = height
    val sum = total.coerceAtLeast(1)

    // 逐行铺：每行高度按剩余面积比例，行内按面积均分 —— 近似 squarified，稳定且简单
    var rest = items.toMutableList()
    while (rest.isNotEmpty() && w > 0.5f && h > 0.5f) {
        val restArea = rest.sumOf { (if (metricChurn) it.churn else it.size).coerceAtLeast(1) }.toFloat()
        if (restArea <= 0f) break
        // 这一行尽量接近正方形：取面积占比对应的一行
        var rowSum = 0f
        val row = mutableListOf<RepoFile>()
        val targetRowArea = if (w >= h) h * h else w * w
        for (f in rest) {
            val a = (if (metricChurn) f.churn else f.size).coerceAtLeast(1).toFloat() /
                sum.toFloat() * (width * height)
            if (rowSum + a > targetRowArea && row.isNotEmpty()) break
            row += f
            rowSum += a
        }
        if (row.isEmpty()) { row += rest.first(); rowSum = 1f }

        val horizontal = w >= h
        if (horizontal) {
            val rowH = (rowSum / restArea * h).coerceIn(1f, h)
            var cx = x
            row.forEachIndexed { i, f ->
                val a = (if (metricChurn) f.churn else f.size).coerceAtLeast(1).toFloat() / rowSum
                val tw = if (i == row.lastIndex) (x + w) - cx else w * a
                out += Tile(f, cx, y, tw.coerceAtLeast(1f), rowH)
                cx += tw
            }
            y += rowH
            h -= rowH
        } else {
            val colW = (rowSum / restArea * w).coerceIn(1f, w)
            var cy = y
            row.forEachIndexed { i, f ->
                val a = (if (metricChurn) f.churn else f.size).coerceAtLeast(1).toFloat() / rowSum
                val th = if (i == row.lastIndex) (y + h) - cy else h * a
                out += Tile(f, x, cy, colW, th.coerceAtLeast(1f))
                cy += th
            }
            x += colW
            w -= colW
        }
        rest = rest.drop(row.size).toMutableList()
    }
    return out
}
