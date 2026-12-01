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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.IcGitMerge
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

/** 一条提交记录。authorKind = "agent" 时画成方块并标注 Agent。 */
data class GitCommit(
    val sha: String,
    val parents: List<String> = emptyList(),
    val subject: String = "",
    val body: String = "",
    val author: String = "",
    val authorKind: String = "person",   // person | agent
    val date: String = "",
    val refs: List<String> = emptyList(),
    val files: List<String> = emptyList(),
    val lane: Int = 0,
)

/** 分支泳道配色（色盲友好）。 */
private val laneColors = listOf(
    Color(0xFF2563EB), Color(0xFF16A34A), Color(0xFFD97706),
    Color(0xFF7C3AED), Color(0xFF0EA5E9), Color(0xFFDC2626),
)

/**
 * Git graph（按 chatcn git-graph 规格）：
 * 每条分支固定一条泳道与颜色；第一父提交走直线，合并曲线汇入；
 * 当前检出提交加圆环；Agent 提交画方块并带 Agent 标签；点开可看正文与文件。
 */
@Composable
fun GitGraphPanel(state: AppState) {
    if (!state.repoMapOpen) return
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    fun t(cn: String, english: String) = if (en) english else cn

    // 打开面板时读取工作区真实 git 历史；没有仓库才退回示例
    androidx.compose.runtime.LaunchedEffect(state.gitLoaded, state.gitLastRepo) {
        if (!state.gitLoaded) state.loadGitHistory()
    }
    val commits = remember(state.gitCommits.size) { layoutLanes(state.gitCommits.toList()) }
    var agentOnly by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }

    val shown = if (agentOnly) commits.filter { it.authorKind == "agent" } else commits
    val laneCount = (shown.maxOfOrNull { it.lane } ?: 0) + 1

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .padding(start = 12.dp, end = 12.dp, top = 88.dp)
                .heightIn(max = 620.dp)
                .then(menuGlassBackground(state, RoundedCornerShape(16.dp)))
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .padding(12.dp)
        ) {
            /* 头部：标题 + Agent only + 关闭 */
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(IcGitMerge, 14.dp, p.iconSecondary)
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        state.gitRepoName.ifBlank { t("提交历史", "Commit history") },
                        style = txt(13.5f, 19f, FontWeight.SemiBold),
                        color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (en) "${commits.size} commits" else "${commits.size} 次提交",
                        style = txt(10f, 13f), color = p.textTertiary
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (agentOnly) Accent500.copy(alpha = 0.14f) else p.bgTertiary)
                        .border(
                            1.dp,
                            if (agentOnly) Accent500.copy(alpha = 0.5f) else p.border,
                            RoundedCornerShape(999.dp)
                        )
                        .clickable { agentOnly = !agentOnly }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        if (en) "Agent only" else "只看 Agent",
                        style = txt(9.5f, 13f, FontWeight.Medium),
                        color = if (agentOnly) Accent500 else p.textTertiary
                    )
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

            Spacer(Modifier.height(8.dp))

            /* 提交列表 */
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (shown.isEmpty()) {
                    Text(
                        state.gitError.ifBlank { t("还没有提交记录。", "No commits yet.") },
                        style = txt(10.5f, 14f), color = p.textTertiary,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                }
                shown.forEachIndexed { i, c ->
                    GitRow(
                        commit = c,
                        isFirst = i == 0,
                        isLast = i == shown.lastIndex,
                        laneCount = laneCount,
                        expanded = expanded.contains(c.sha),
                        onClick = {
                            expanded = if (expanded.contains(c.sha)) expanded - c.sha
                            else expanded + c.sha
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun GitRow(
    commit: GitCommit,
    isFirst: Boolean,
    isLast: Boolean,
    laneCount: Int,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    val isAgent = commit.authorKind == "agent"
    val laneW = 16.dp
    val rowH = 46.dp

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        /* 泳道图：本行主干 + 合并曲线 */
        Box(
            Modifier
                .width(laneW * laneCount.coerceAtLeast(1))
                .height(rowH)
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val step = laneW.toPx()
                fun cx(lane: Int) = step * lane + step / 2f
                val midY = size.height / 2f
                val color = laneColors[commit.lane % laneColors.size]

                // 上行主干（从上一行到本节点）
                val parentLane = commit.lane
                if (!isFirst) {
                    drawLine(
                        color = laneColors[parentLane % laneColors.size],
                        start = Offset(cx(parentLane), 0f),
                        end = Offset(cx(parentLane), midY),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                // 下行主干（本节点到下一行）
                if (!isLast) {
                    drawLine(
                        color = color,
                        start = Offset(cx(parentLane), midY),
                        end = Offset(cx(parentLane), size.height),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                // 合并：额外的父提交画曲线汇入右侧泳道
                commit.parents.drop(1).forEachIndexed { idx, _ ->
                    val toLane = (parentLane + idx + 1) % laneCount.coerceAtLeast(2)
                    val path = Path().apply {
                        moveTo(cx(parentLane), midY)
                        cubicTo(
                            cx(parentLane), midY + size.height * 0.25f,
                            cx(toLane), midY + size.height * 0.25f,
                            cx(toLane), size.height
                        )
                    }
                    drawPath(
                        path,
                        laneColors[toLane % laneColors.size].copy(alpha = 0.85f),
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                }

                // 节点：Agent = 方块；当前检出 = 外圈
                val c = Offset(cx(parentLane), midY)
                if (isAgent) {
                    drawRect(
                        color = color,
                        topLeft = Offset(c.x - 3.2.dp.toPx(), c.y - 3.2.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(6.4.dp.toPx(), 6.4.dp.toPx())
                    )
                } else {
                    drawCircle(color = color, radius = 3.4.dp.toPx(), center = c)
                }
                if (commit.refs.isNotEmpty()) {
                    drawCircle(
                        color = color,
                        radius = 7.dp.toPx(), center = c,
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }
            }
        }

        Spacer(Modifier.width(6.dp))

        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    commit.subject.ifBlank { commit.sha.take(7) },
                    style = txt(11.5f, 16f, FontWeight.Medium),
                    color = p.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isAgent) {
                    Spacer(Modifier.width(5.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Accent500.copy(alpha = 0.14f))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            if (en) "Agent" else "Agent",
                            style = txt(8.5f, 11f, FontWeight.Medium),
                            color = Accent500
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                commit.refs.take(2).forEach { ref ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Accent500.copy(alpha = 0.10f))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(ref, style = txt(8.5f, 11f, mono = true), color = Accent500, maxLines = 1)
                    }
                }
                Text(
                    "${commit.sha.take(7)} · ${commit.author.ifBlank { "—" }} · ${commit.date}",
                    style = txt(9.5f, 13f), color = p.textTertiary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (expanded) {
                Spacer(Modifier.height(4.dp))
                if (commit.body.isNotBlank()) {
                    Text(
                        commit.body,
                        style = txt(10.5f, 15f), color = p.textSecondary,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
                if (commit.files.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        commit.files.take(10).forEach { f ->
                            Text(
                                f, style = txt(9.5f, 13f, mono = true),
                                color = p.textTertiary, maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.5f)))
}

/**
 * 泳道分配：按拓扑顺序（新→旧）给每条提交分配泳道。
 * 第一父提交沿用当前泳道，其余父提交分配新泳道（合并）。
 */
private fun layoutLanes(commits: List<GitCommit>): List<GitCommit> {
    if (commits.isEmpty()) return commits
    val laneOf = mutableMapOf<String, Int>()
    val used = mutableSetOf<Int>()
    val out = mutableListOf<GitCommit>()

    commits.forEachIndexed { i, c ->
        val lane = laneOf[c.sha] ?: run {
            var free = 0
            while (used.contains(free)) free++
            free
        }
        used += lane
        laneOf[c.sha] = lane
        out += c.copy(lane = lane)

        // 第一父提交继承泳道；其余父提交（合并）分配到新泳道
        c.parents.forEachIndexed { idx, parent ->
            if (idx == 0) {
                if (!laneOf.containsKey(parent)) laneOf[parent] = lane
            } else if (!laneOf.containsKey(parent)) {
                var free = 0
                while (used.contains(free) && free != lane) free++
                laneOf[parent] = free
                used += free
            }
        }
        // 该泳道在本行之后若无人继承则释放
        val stillUsed = commits.drop(i + 1).any { laneOf[it.sha] == lane }
        if (!stillUsed && c.parents.isEmpty()) used -= lane
    }
    return out
}
