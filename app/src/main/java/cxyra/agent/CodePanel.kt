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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.BodyMedium
import cxyra.agent.ui.BodyRegular
import cxyra.agent.ui.Caption1Medium
import cxyra.agent.ui.Caption2Medium
import cxyra.agent.ui.DiffMinus
import cxyra.agent.ui.DiffPlus
import cxyra.agent.ui.IcFileText
import cxyra.agent.ui.IcExpand
import cxyra.agent.ui.IcGlobe
import cxyra.agent.ui.IcInfinity
import cxyra.agent.ui.IcSidebar
import cxyra.agent.ui.IcTerminal
import cxyra.agent.ui.IcUndo
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

@Composable
fun CodePanel(state: AppState, onClose: () -> Unit) {
    val p = Tok


    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(p.bgFull)
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 0.dp)
    ) {
        /* tabs */
        Row(
            Modifier.fillMaxWidth().height(30.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                PillTab(IcInfinity, "变化", state.codeTab == 0) { state.codeTab = 0 }
                PillTab(IcGlobe, "浏览器", state.codeTab == 1) { state.codeTab = 1 }
            }
        }

        if (state.codeTab == 0) {
            ChangesContent(state)
        } else {
            BrowserContent(state)
        }
    }
}

@Composable
private fun PanelAction(icon: ImageVector) {
    val p = Tok
    Box(Modifier.size(20.dp).clickable { }, contentAlignment = Alignment.Center) {
        Icon(icon, 16.dp, p.iconSecondary)
    }
}

@Composable
private fun PillTab(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val p = Tok
    Row(
        Modifier
            .clip(CircleShape)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, 20.dp, if (selected) Accent500 else p.iconSecondary)
        Text(
            label,
            style = BodyMedium,
            color = if (selected) p.textPrimary else p.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun ChangesContent(state: AppState) {
    val p = Tok
    val changes = state.traceNodes
        .filter { (it.kind == ToolKind.Write || it.kind == ToolKind.Edit) && it.file != null }
        .let { list -> list.distinctBy { it.file }.flatMap { n -> list.filter { it.file == n.file } } }
        .groupBy { it.file!! }
        .map { (file, nodes) -> file to nodes }
    var selected by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val activeFile = selected ?: changes.firstOrNull()?.first
    val activeNodes = changes.firstOrNull { it.first == activeFile }?.second ?: emptyList()

    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        /* 汇总头 */
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                .border(1.dp, p.bgSecondary, RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("${changes.size} 个文件变更", style = Caption1Medium, color = p.textSecondary, maxLines = 1)
                val addSum = changes.sumOf { it.second.maxOfOrNull { n -> n.add ?: 0 } ?: 0 }
                val delSum = changes.sumOf { it.second.maxOfOrNull { n -> n.del ?: 0 } ?: 0 }
                if (addSum > 0) Text("+$addSum", style = BodyRegular, color = DiffPlus, maxLines = 1)
                if (delSum > 0) Text("-$delSum", style = BodyRegular, color = DiffMinus, maxLines = 1)
                Box(Modifier.weight(1f))
            }
        }

        if (changes.isEmpty()) {
            Box(
                Modifier.fillMaxWidth().weight(1f).padding(top = 24.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Text(
                    "本轮还没有文件变更\n让 AI 读写文件后，这里会实时更新",
                    style = BodyMedium, color = p.textTertiary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            return@Column
        }

        /* 文件行列表 */
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 200.dp).fillMaxWidth().padding(start = 6.dp)) {
            changes.forEach { (file, nodes) ->
                item(key = file) {
                    val isSel = file == activeFile
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSel) p.bgSecondary else Color.Transparent)
                            .clickable { selected = file }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(IcFileText, 14.dp, p.iconSecondary)
                        Text(
                            file, style = txt(12f, 16f, mono = true), color = p.textPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val add = nodes.maxOfOrNull { it.add ?: 0 } ?: 0
                        val del = nodes.maxOfOrNull { it.del ?: 0 } ?: 0
                        if (add > 0) Text("+$add", style = txt(11f, 15f, mono = true), color = DiffPlus)
                        if (del > 0) Text("-$del", style = txt(11f, 15f, mono = true), color = DiffMinus)
                    }
                }
            }
        }

        /* 明细：diff 或代码摘录 */
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(p.bgSecondary)
        ) {
            val latest = activeNodes.lastOrNull()
            /* 横向滚动：长代码行不再被 Ellipsis 截断，可以左右拖动看全 */
            val hScroll = rememberScrollState()
            if (latest != null && latest.diff.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(hScroll)
                        .padding(vertical = 4.dp)
                ) {
                    latest.diff.forEach { row ->
                        val bg = when (row.type) {
                            RowType.Add -> Color(0x1410B981)
                            RowType.Del -> Color(0x14E11D48)
                            else -> Color.Transparent
                        }
                        Row(
                            Modifier.background(bg).height(22.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                (if (row.type == RowType.Add) "+" else if (row.type == RowType.Del) "-" else " ") + row.text,
                                style = txt(11.5f, 15f, mono = true),
                                color = when (row.type) {
                                    RowType.Add -> Color(0xFF059669)
                                    RowType.Del -> Color(0xFFE11D48)
                                    else -> p.textSecondary
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                }
            } else if (latest != null && !latest.code.isNullOrBlank()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(hScroll)
                        .padding(vertical = 4.dp)
                ) {
                    latest.code!!.lines().forEachIndexed { i, line ->
                        Row(Modifier.height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                (i + 1).toString(), style = txt(10.5f, 14f, mono = true), color = p.textTertiary,
                                modifier = Modifier.width(30.dp).padding(end = 6.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End
                            )
                            Text(
                                // 不再 take(120) 截断：完整一行交给横向滚动看
                                line, style = txt(11.5f, 15f, mono = true), color = p.textSecondary,
                                maxLines = 1, softWrap = false,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactGlyph() {
    Canvas(Modifier.size(16.dp, 15.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val stroke = Stroke(width = 1.dp.toPx())
        val col = Color(0xFF149ECA)
        drawOval(
            color = col,
            topLeft = Offset(c.x - size.width * 0.45f, c.y - size.height * 0.18f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.9f, size.height * 0.36f),
            style = stroke
        )
        repeat(2) { i ->
            rotate(60f * (i + 1), pivot = c) {
                drawOval(
                    color = col,
                    topLeft = Offset(c.x - size.width * 0.45f, c.y - size.height * 0.18f),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.9f, size.height * 0.36f),
                    style = stroke
                )
            }
        }
        drawCircle(color = col, radius = 1.4.dp.toPx(), center = c)
    }
}
