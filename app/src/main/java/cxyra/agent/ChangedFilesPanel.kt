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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcCheckL
import cxyra.agent.ui.IcChevronDown
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

/** 主线程 Handler：把 IO 线程的变更通知搬到组合线程。 */
private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

/* ════════════════════ 更改文件面板 ════════════════════ */

enum class FileStatus { ADDED, MODIFIED, RENAMED, DELETED }

data class ChangedFile(
    val path: String,
    val oldPath: String? = null,
    val status: FileStatus = FileStatus.MODIFIED,
    val additions: Int = 0,
    val deletions: Int = 0,
    val reviewed: Boolean = false,
)

/**
 * 更改文件（按 chatcn changed-files 规格）：状态字母、变暗的目录、+/− 计数、五格变化条。
 *
 * 审批（用户要求）：
 * - 每次 AI 写入/编辑都会留一份前后内容，行尾出现「允许 / 撤回」；
 * - 允许：保留修改，不再提供撤回，计数重新按已允许计算；
 * - 撤回：文件立即还原到修改前（新建文件则删除）；
 * - 卡片可随时关闭；只要又出现新的修改，卡片自动重新出现。
 */
@Composable
fun ChangedFilesCard(state: AppState, files: List<ChangedFile>) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"

    /*
     * FileChanges 的写入发生在工具执行的 IO 线程，而这里在组合线程读。
     * 直接在组合里读它的 Compose state 会抛「Reading a state that was created
     * after the snapshot was taken」——所以改成：FileChanges 只在写线程自增一个
     * 普通 volatile 计数器，由这里订阅后搬到主线程的 Compose state。
     */
    var rev by remember { mutableLongStateOf(FileChanges.version) }
    DisposableEffect(Unit) {
        FileChanges.listener = { v -> mainHandler.post { rev = v } }
        // 挂上监听前可能已经有过写入：先对齐一次
        rev = FileChanges.version
        onDispose { FileChanges.listener = null }
    }
    // 待审条目按路径去重（同一文件只留最新一笔）；已允许的条目不再展示
    val entries = androidx.compose.runtime.remember(rev, files.size) { FileChanges.visibleEntries() }
    val pending = androidx.compose.runtime.remember(rev) { FileChanges.pendingEntries().size }
    val approved = 0
    val latestMark = (androidx.compose.runtime.remember(rev) {
        FileChanges.entries.maxOfOrNull { it.id } ?: 0L
    }) * 1000 + files.size

    // 没有待审、也没有可展示的变更：整卡不出现
    if (files.isEmpty() && entries.isEmpty()) return

    var collapsed by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(false) }
    var seenMark by remember { mutableLongStateOf(latestMark) }
    // 出现新修改 → 卡片自动重新出现（用户手动关掉也不会一直藏着）
    androidx.compose.runtime.LaunchedEffect(latestMark) {
        if (latestMark > seenMark) {
            seenMark = latestMark
            hidden = false
        }
    }
    if (hidden) return

    // 汇总：允许后不再计入“待确认”，计数按当前实际文件重算
    val addSum = files.sumOf { it.additions }
    val delSum = files.sumOf { it.deletions }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(menuGlassBackground(state, RoundedCornerShape(12.dp)))
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .padding(vertical = 6.dp)
    ) {
        /* 头部：标题 + 计数 + 待审角标 + 折叠 + 关闭 */
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier.weight(1f).clickable { collapsed = !collapsed },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (en) "Changed files" else "更改的文件",
                    style = txt(11.5f, 16f, FontWeight.Medium), color = p.textPrimary
                )
                Spacer(Modifier.width(6.dp))
                Text("${files.size}", style = txt(10.5f, 14f, mono = true), color = p.textTertiary)
                if (addSum > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text("+$addSum", style = txt(10f, 13f, mono = true), color = Color(0xFF16A34A))
                }
                if (delSum > 0) {
                    Spacer(Modifier.width(4.dp))
                    Text("−$delSum", style = txt(10f, 13f, mono = true), color = Color(0xFFDC2626))
                }
                if (pending > 0) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFFD97706).copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            if (en) "$pending to review" else "$pending 待确认",
                            style = txt(9.5f, 13f, FontWeight.Medium), color = Color(0xFFD97706)
                        )
                    }
                }
                if (pending == 0 && entries.isEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Icon(IcCheckL, 11.dp, Color(0xFF16A34A))
                }
                Icon(
                    IcChevronDown, 12.dp, p.textTertiary,
                    modifier = Modifier.padding(start = 4.dp).graphicsLayer {
                        rotationZ = if (collapsed) -90f else 0f
                    }
                )
            }
            if (pending > 1) {
                Text(
                    if (en) "Approve all" else "全部允许",
                    style = txt(9.5f, 13f, FontWeight.Medium), color = Color(0xFF16A34A),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { FileChanges.approveAll() }
                        .padding(horizontal = 5.dp, vertical = 3.dp)
                )
            }
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable { hidden = true },
                contentAlignment = Alignment.Center
            ) { Icon(IcCloseX, 11.dp, p.iconTertiary) }
        }

        AnimatedVisibility(!collapsed) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 210.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                /* 审批条目：按路径去重，同一文件只出现一次 */
                entries.forEach { e ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val (letter, tint) = if (e.isNew) "A" to Color(0xFF16A34A)
                        else "M" to Color(0xFFD97706)
                        Box(
                            Modifier
                                .size(15.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(tint.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(letter, style = txt(9f, 12f, FontWeight.Bold, mono = true), color = tint)
                        }
                        Spacer(Modifier.width(7.dp))
                        Text(
                            e.path,
                            style = txt(10.5f, 15f, mono = true),
                            color = p.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            if (en) "Allow" else "允许",
                            style = txt(9.5f, 13f, FontWeight.Medium), color = Color(0xFF16A34A),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF16A34A).copy(alpha = 0.10f))
                                .clickable { FileChanges.approve(e) }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (en) "Revert" else "撤回",
                            style = txt(9.5f, 13f, FontWeight.Medium), color = Color(0xFFDC2626),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFDC2626).copy(alpha = 0.10f))
                                .clickable { FileChanges.revert(e) }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                /* 统计视图：本轮改动过的文件。按路径去重，且跳过上方已列出的条目，避免同一个文件出现两次。 */
                val shownPaths = entries.map { it.path }.toSet()
                val statFiles = files
                    .asReversed()
                    .distinctBy { it.path }
                    .filter { it.path !in shownPaths }
                if (statFiles.isNotEmpty()) {
                    if (entries.isNotEmpty()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 3.dp)
                                .height(1.dp)
                                .background(p.border)
                        )
                    }
                    statFiles.forEach { f ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val (letter, tint) = when (f.status) {
                                FileStatus.ADDED -> "A" to Color(0xFF16A34A)
                                FileStatus.MODIFIED -> "M" to Color(0xFFD97706)
                                FileStatus.RENAMED -> "R" to Color(0xFF2563EB)
                                FileStatus.DELETED -> "D" to Color(0xFFDC2626)
                            }
                            Box(
                                Modifier
                                    .size(15.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(tint.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(letter, style = txt(9f, 12f, FontWeight.Bold, mono = true), color = tint)
                            }
                            Spacer(Modifier.width(7.dp))
                            Text(
                                f.path,
                                style = txt(10.5f, 15f, mono = true),
                                color = if (f.status == FileStatus.DELETED) p.textTertiary else p.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (f.additions > 0) {
                                Text(
                                    "+${f.additions}",
                                    style = txt(9.5f, 13f, mono = true), color = Color(0xFF16A34A)
                                )
                            }
                            if (f.deletions > 0) {
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "−${f.deletions}",
                                    style = txt(9.5f, 13f, mono = true), color = Color(0xFFDC2626)
                                )
                            }
                            Spacer(Modifier.width(7.dp))
                            val total = (f.additions + f.deletions).coerceAtLeast(1)
                            val filled = ((total / 20).coerceIn(1, 5))
                            Row(horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
                                repeat(5) { i ->
                                    Box(
                                        Modifier
                                            .size(width = 3.dp, height = 10.dp)
                                            .clip(RoundedCornerShape(1.dp))
                                            .background(
                                                if (i < filled) Accent500.copy(alpha = 0.75f) else p.border
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}
