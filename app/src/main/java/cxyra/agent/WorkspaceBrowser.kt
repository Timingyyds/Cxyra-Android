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

import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcCheckL
import cxyra.agent.ui.IcChevronRight
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.IcFilePen
import cxyra.agent.ui.IcUndo
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 工作区文件浏览器面板（右上角三点菜单进入）。
 *
 * 版式对齐 chatcn Resizable：上下两个面板 + 中间一条可拖动细线。
 *  - 上：当前工作区的目录树（真实目录，可展开/折叠）
 *  - 下：选中文件的内容预览，按类型自动选择渲染方式：
 *      图片 → BitmapFactory 解码；视频/音频 → VideoView/MediaPlayer；
 *      HTML/SVG/JSX → 独立 WebView；代码/文本 → 行号 + 横向滚动；
 *      Office/PDF → 交给系统已安装应用打开。
 */
@Composable
fun WorkspaceBrowserOverlay(state: AppState) {
    if (!state.browsePanelOpen) return
    val appear = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        appear.animateTo(1f, androidx.compose.animation.core.tween(200))
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.26f * appear.value))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null
            ) { state.browsePanelOpen = false },
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            /* 顶部留出 30% 的高度（露出后面的对话），左右铺满，底部小边距 */
            val topGap = maxHeight * 0.30f
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = 2.dp, end = 2.dp, top = topGap, bottom = 4.dp)
                    .graphicsLayer {
                        alpha = appear.value
                        translationY = (1f - appear.value) * 22f
                    }
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) { }
            ) {
                WorkspaceBrowserPanel(state) { state.browsePanelOpen = false }
            }
        }
    }
}

@Composable
fun WorkspaceBrowserPanel(state: AppState, onClose: () -> Unit) {
    val p = Tok
    val ctx = LocalContext.current
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"

    val rootPath = remember(state.currentWorkspacePath) {
        cxyra.agent.agent.WorkspaceStore.current()?.path
            ?: cxyra.agent.agent.AgentConfig.workspace
    }
    val rootLabel = remember(rootPath) {
        cxyra.agent.agent.WorkspaceStore.displayPath(ctx, rootPath).ifBlank { "world" }
    }

    val expanded = remember(rootPath) { mutableStateListOf<String>(rootPath) }
    var selected by remember(rootPath) { mutableStateOf<File?>(null) }
    /** 正在浏览的压缩包（非 null 时下半区显示包内目录树）。 */
    var archiveView by remember(rootPath) { mutableStateOf<File?>(null) }
    /*
     * 展开状态版本号：展开/收起时 +1，用它作为重建列表的 key。
     *
     * 之前用 `expanded.toList()` 当 remember key——那是每次重组都要
     * 复制一遍整个展开列表（深比较 List），滚动时每秒重组几十次，
     * 白白做几十次 O(n) 拷贝与相等性比较，正是滚动手感发涩的主因。
     * 换成 Int 版本号后，remember 的重建条件变成一次整数比较。
     */
    var expandVersion by remember(rootPath) { androidx.compose.runtime.mutableIntStateOf(0) }

    /** 目录列表缓存：同一目录只读一次盘，展开/收起不清缓存。 */
    val dirCache = remember(rootPath) { HashMap<String, List<File>>() }

    fun childrenOf(dir: File): List<File> = dirCache.getOrPut(dir.absolutePath) {
        runCatching {
            dir.listFiles()?.filter { !it.isHidden }?.sortedWith(
                compareBy({ !it.isDirectory }, { it.name.lowercase() })
            )
        }.getOrNull() ?: emptyList()
    }

    fun buildRows(): List<TreeRow> {
        val out = ArrayList<TreeRow>()
        fun walk(dir: File, depth: Int) {
            childrenOf(dir).forEach { f ->
                out.add(TreeRow(f, depth))
                if (f.isDirectory && expanded.contains(f.absolutePath)) walk(f, depth + 1)
            }
        }
        walk(File(rootPath), 0)
        return out
    }

    val rows = remember(rootPath, expandVersion, state.fsTick) {
        dirCache.clear()          // fsTick 变化（新建文件夹等）时丢掉缓存重新读
        buildRows()
    }

    /* 文件树列表状态：选中后要用它做平滑滚动 */
    val treeState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(14.dp))
            .then(menuGlassBackground(state, RoundedCornerShape(14.dp)))
            .border(1.dp, p.border, RoundedCornerShape(14.dp))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (en) "Workspace" else "工作区文件",
                style = txt(14f, 20f, FontWeight.SemiBold),
                color = p.textPrimary
            )
            Spacer(Modifier.width(8.dp))
            Text(
                rootLabel,
                style = txt(10.5f, 14f, mono = true),
                color = p.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                Modifier.size(26.dp).clip(CircleShape).clickable { onClose() },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    rememberVectorPainter(IcCloseX), null, Modifier.size(13.dp),
                    colorFilter = ColorFilter.tint(p.iconTertiary)
                )
            }
        }

        ResizableVerticalSplit(
            modifier = Modifier.weight(1f),
            defaultTopPercent = 42f,
            topMinDp = 100.dp,
            bottomMinDp = 120.dp,
            top = {
                LazyColumn(state = treeState, modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
                    items(
                        items = rows,
                        key = { it.file.absolutePath },
                        // contentType 让 LazyColumn 复用同类型行的测量结果，
                        // 滚动时不再反复测量，明显更跟手
                        contentType = { if (it.file.isDirectory) "dir" else "file" },
                    ) { row ->
                        TreeItemRow(
                            row = row,
                            selected = selected?.absolutePath == row.file.absolutePath,
                            expanded = expanded.contains(row.file.absolutePath),
                            onClick = {
                                if (row.file.isDirectory) {
                                    if (expanded.contains(row.file.absolutePath))
                                        expanded.remove(row.file.absolutePath)
                                    else expanded.add(row.file.absolutePath)
                                    expandVersion++      // 触发列表重建
                                } else {
                                    selected = row.file
                                    // 压缩包：点开直接浏览包内内容
                                    archiveView = if (isZipLike(row.file)) row.file else null
                                    /*
                                     * 选中后把该行平滑滚入视口：
                                     * 用 animateScrollToItem 而不是直接跳，滚动轨迹
                                     * 会按行高逐帧推进，视觉上是「向上/向下滑动」
                                     * 到目标行，选中框也跟着移动过去。
                                     */
                                    val idx = rows.indexOfFirst {
                                        it.file.absolutePath == row.file.absolutePath
                                    }
                                    if (idx >= 0) {
                                        scope.launch {
                                            // 先把选中态渲染出来，再滚（避免闪一下再动）
                                            kotlinx.coroutines.yield()
                                            runCatching {
                                                treeState.animateScrollToItem(
                                                    index = idx,
                                                    scrollOffset = -60,
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                            onDeleted = {
                                dirCache.clear()
                                expandVersion++
                                if (selected?.absolutePath == row.file.absolutePath) selected = null
                            },
                            onChanged = {
                                dirCache.clear()
                                expandVersion++
                            },
                            onOpenArchive = { zf -> archiveView = zf },
                            // 展开/折叠时，子项从该行下方平滑撑开、其余行平滑让位，
                            // 不再是瞬间插入造成的跳变
                            modifier = Modifier.animateItem(
                                fadeInSpec = androidx.compose.animation.core.tween(180),
                                placementSpec = androidx.compose.animation.core.tween(220),
                                fadeOutSpec = androidx.compose.animation.core.tween(120),
                            )
                        )
                    }
                    if (rows.isEmpty()) {
                        item {
                            Text(
                                if (en) "Empty folder" else "这个目录是空的",
                                style = txt(11.5f, 16f), color = p.textTertiary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp)
                            )
                        }
                    }
                }
            },
            bottom = {
                val av = archiveView
                if (av != null) ArchiveBrowser(av) { archiveView = null }
                else FilePreview(file = selected)
            }
        )
    }
}

private data class TreeRow(val file: File, val depth: Int)

/** 树行：图标与工作区面板同一套（20dp、线性、iconPrimary 着色）。 */
@Composable
private fun TreeItemRow(
    row: TreeRow,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    onDeleted: () -> Unit,
    onChanged: () -> Unit,
    onOpenArchive: (File) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = Tok
    val isDir = row.file.isDirectory
    val kind = FileTypeIcons.kindOf(row.file.name, isDir)
    val tint = FileTypeIcons.tintFor(kind, p.iconPrimary, p.iconSecondary)
    var menuOpen by remember(row.file.absolutePath) { mutableStateOf(false) }
    /* 文件名起点的大致 x：缩进 + 箭头16 + 间距6 + 图标20 + 间距6 */
    val nameX = (4 + row.depth * 12 + 16 + 6 + 20 + 6).dp
    /* 行高约 28dp（上下各 4dp padding + 20dp 图标），菜单落在这行下方 */
    val rowBottomY = 28.dp
    Box {
        Row(
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(7.dp))
                .background(if (selected) Accent500.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent)
                .combinedClickable(
                    onClick = { onClick() },
                    onLongClick = { menuOpen = true },
                )
                .padding(start = (4 + row.depth * 12).dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isDir) {
                /* 三角箭头：比原来的 chevron 更大更清晰，展开时旋转 90° */
                val arrow by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (expanded) 90f else 0f,
                    animationSpec = androidx.compose.animation.core.tween(200),
                    label = "folder-arrow",
                )
                Image(
                    rememberVectorPainter(IcTriangleRight), null,
                    Modifier.size(16.dp).graphicsLayer { rotationZ = arrow },
                    colorFilter = ColorFilter.tint(p.iconSecondary)
                )
            } else {
                Spacer(Modifier.width(16.dp))
            }
            Image(
                rememberVectorPainter(FileTypeIcons.iconFor(kind)), null,
                Modifier.size(20.dp),
                colorFilter = ColorFilter.tint(tint)
            )
            Text(
                row.file.name,
                style = txt(11.5f, 15f, mono = !isDir),
                color = if (isDir) p.textPrimary else if (selected) Accent500 else p.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        if (menuOpen) {
            FileActionMenu(
                file = row.file,
                isDir = isDir,
                anchorX = nameX,
                anchorY = rowBottomY,
                onDismiss = { menuOpen = false },
                onDeleted = { menuOpen = false; onDeleted() },
                onChanged = { menuOpen = false; onChanged() },
                onOpenArchive = { menuOpen = false; onOpenArchive(row.file) },
            )
        }
    }
}

/* ═══════════════════ 预览区域：按类型分发 ═══════════════════ */

@Composable
private fun FilePreview(file: File?) {
    val p = Tok
    val ctx = LocalContext.current
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"

    if (file == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                if (en) "Select a file to preview" else "选择一个文件查看内容",
                style = txt(11.5f, 16f), color = p.textTertiary
            )
        }
        return
    }

    val kind = FileTypeIcons.kindOf(file.name, false)
    val tint = FileTypeIcons.tintFor(kind, p.iconPrimary, p.iconSecondary)

    /* 编辑态与草稿由外层统一持有，这样文件名的位置不会重复出现两次 */
    var editing by remember(file.absolutePath) { mutableStateOf(false) }
    var draft by remember(file.absolutePath) { mutableStateOf("") }

    /*
     * 执行态放在全局单例 ScriptRunner 里，**不能**放在 Composable 的 remember 中：
     * 切到别的文件预览时 Composable 会被销毁，remember 全丢，但 su 子进程还在跑，
     * 于是「切回来执行界面就没了、任务仍在后台」。
     *
     * 这里只读取状态；running/output 由单例持有，切回来原样还在。
     */
    val run = ScriptRunner.state(file.absolutePath)
    val running = run.running
    val output = run.output
    // 只要这个文件跑过（有输出或正在跑），就显示执行面板
    val showRunPanel = running || output.isNotBlank()


    Column(Modifier.fillMaxSize()) {
        /* 唯一的一行头部：图标 + 名称 …… 编辑按钮 + 大小 */
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 8.dp, top = 4.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                rememberVectorPainter(FileTypeIcons.iconFor(kind)), null,
                Modifier.size(14.dp), colorFilter = ColorFilter.tint(tint)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                file.name,
                style = txt(10.5f, 14f, mono = true),
                color = p.textSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            /* 仅文本类显示编辑/保存：无按钮背景，黑色，位于大小左侧 */
            val editable = kind != FileTypeIcons.Kind.IMAGE &&
                kind != FileTypeIcons.Kind.VIDEO &&
                kind != FileTypeIcons.Kind.AUDIO &&
                kind != FileTypeIcons.Kind.PDF &&
                kind != FileTypeIcons.Kind.DOC &&
                kind != FileTypeIcons.Kind.SHEET &&
                kind != FileTypeIcons.Kind.SLIDES
            if (editable) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable {
                            if (!editing) {
                                draft = runCatching { file.readText() }.getOrNull() ?: ""
                                editing = true
                            } else {
                                runCatching { file.writeText(draft) }
                                editing = false
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Image(
                        rememberVectorPainter(if (editing) IcCheckL else IcFilePen), null,
                        Modifier.size(12.dp),
                        colorFilter = ColorFilter.tint(p.textPrimary)
                    )
                    Text(
                        if (editing) (if (en) "Save" else "保存") else (if (en) "Edit" else "编辑"),
                        style = txt(10f, 14f, FontWeight.Medium),
                        color = p.textPrimary
                    )
                }

                /* 可执行文件：编辑右侧多一个「执行」按钮（无背景、黑色） */
                if (ExecutableSupport.isExecutable(file)) {
                    Spacer(Modifier.width(4.dp))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                if (running) {
                                    // 真停：杀整个进程组，不只是取消协程
                                    ScriptRunner.stop(file.absolutePath)
                                } else {
                                    ScriptRunner.start(ctx, file)
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Image(
                            rememberVectorPainter(if (running) IcPause else IcPlay), null,
                            Modifier.size(12.dp),
                            colorFilter = ColorFilter.tint(if (running) Accent500 else p.textPrimary)
                        )
                        Text(
                            if (running) (if (en) "Stop" else "停止") else (if (en) "Run" else "执行"),
                            style = txt(10f, 14f, FontWeight.Medium),
                            color = if (running) Accent500 else p.textPrimary
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
            }

            Text(
                AttachmentIO.humanSize(file.length()),
                style = txt(9.5f, 13f), color = p.textTertiary
            )
        }

        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                kind == FileTypeIcons.Kind.IMAGE -> ImagePreview(file)
                kind == FileTypeIcons.Kind.VIDEO -> VideoPreview(file)
                kind == FileTypeIcons.Kind.AUDIO -> AudioPreview(file)
                FileTypeIcons.isWebRenderable(file.name) -> WebPreview(file)
                kind == FileTypeIcons.Kind.DOC ||
                    kind == FileTypeIcons.Kind.SHEET ||
                    kind == FileTypeIcons.Kind.SLIDES ||
                    kind == FileTypeIcons.Kind.PDF ||
                    kind == FileTypeIcons.Kind.ARCHIVE -> ExternalPreview(file, kind)
                editing -> CodeEditor(file, draft = draft, onDraftChange = { draft = it })
                else -> CodeViewer(file)
            }

            /* 执行输出浮层：覆盖在预览区上方，实时显示过程与结果 */
            if (showRunPanel) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(p.bgPrimary.copy(alpha = 0.96f))
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (running) "执行中…" else "执行结果",
                            style = txt(10.5f, 14f, FontWeight.Medium),
                            color = if (running) Accent500 else p.textSecondary
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "清空",
                            style = txt(10f, 14f),
                            color = p.textTertiary,
                            modifier = Modifier
                                .clickable { ScriptRunner.clearOutput(file.absolutePath) }
                                .padding(4.dp)
                        )
                    }
                    /*
                     * 自动滚到底：输出每追加一块就把滚动位置推到末尾，
                     * 这样长任务刷屏时始终看到最新一行，不用手滑。
                     */
                    val scroll = rememberScrollState()
                    androidx.compose.runtime.LaunchedEffect(output.length, running) {
                        if (output.isNotEmpty()) {
                            runCatching { scroll.scrollTo(scroll.maxValue) }
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            if (output.isBlank()) "（等待输出…）" else output,
                            style = txt(10.5f, 15f, mono = true),
                            color = p.textPrimary
                        )
                    }
                }
            }
        }
    }
}

/** 图片：解码后按宽度等比缩放，可点击用系统查看器打开。 */
@Composable
private fun ImagePreview(file: File) {
    val ctx = LocalContext.current
    val p = Tok
    val bmp = remember(file.absolutePath, file.lastModified()) {
        runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1400 || bounds.outHeight / sample > 1400) sample *= 2
            android.graphics.BitmapFactory.decodeFile(
                file.absolutePath,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            )
        }.getOrNull()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(p.bgSecondary.copy(alpha = 0.5f))
            .clickable { FileOpener.openWithSystem(ctx, file) },
        contentAlignment = Alignment.Center
    ) {
        if (bmp == null) {
            Text("无法解码这张图片", style = txt(11f, 15f), color = p.textTertiary)
        } else {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = file.name,
                modifier = Modifier.fillMaxSize().padding(4.dp),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/**
 * 视频预览：自绘控件（不使用 VideoView 自带的 MediaController）。
 *
 * 用 `key(file.absolutePath)` 包住，换文件时**整个 VideoView 重建**——
 * 之前 AndroidView 的 factory 只在首次组合时执行一次，update 又是空实现，
 * 所以切到另一个视频仍然是上一个文件在播。
 */
@Composable
private fun VideoPreview(file: File) {
    val p = Tok
    var vv by remember(file.absolutePath) { mutableStateOf<VideoView?>(null) }
    var playing by remember(file.absolutePath) { mutableStateOf(false) }
    var progress by remember(file.absolutePath) { mutableStateOf(0f) }
    var duration by remember(file.absolutePath) { mutableStateOf(0) }
    var position by remember(file.absolutePath) { mutableStateOf(0) }

    androidx.compose.runtime.DisposableEffect(file.absolutePath) {
        onDispose {
            runCatching { vv?.stopPlayback() }
            vv = null
        }
    }
    androidx.compose.runtime.LaunchedEffect(playing, file.absolutePath) {
        while (playing) {
            runCatching {
                val v = vv
                if (v != null && v.duration > 0) {
                    duration = v.duration
                    position = v.currentPosition
                    progress = position.toFloat() / duration
                }
            }
            kotlinx.coroutines.delay(200)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.90f))
    ) {
        /* 视频画面：key 保证换文件重建 */
        androidx.compose.runtime.key(file.absolutePath) {
            AndroidView(
                factory = { c ->
                    VideoView(c).apply {
                        setOnPreparedListener { mp ->
                            mp.isLooping = false
                            duration = mp.duration
                            start()
                            playing = true
                        }
                        setOnCompletionListener { playing = false; progress = 1f }
                        setOnErrorListener { _, _, _ -> true }
                        setVideoURI(android.net.Uri.fromFile(file))
                        vv = this
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }

        /* 自绘播放条 */
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            /* 进度条：点击/拖动跳转 */
            var barWidth by remember { mutableStateOf(1f) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .pointerInput(duration) {
                        detectTapGestures { offset ->
                            if (duration > 0 && barWidth > 0f) {
                                val ratio = (offset.x / barWidth).coerceIn(0f, 1f)
                                runCatching { vv?.seekTo((duration * ratio).toInt()) }
                                progress = ratio
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.18f))
                        .onSizeChanged { barWidth = it.width.toFloat() }
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(Accent500)
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                /* 播放 / 暂停：与文件树同一套线性图标风格 */
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f))
                        .clickable {
                            val v = vv ?: return@clickable
                            if (v.isPlaying) { v.pause(); playing = false }
                            else { v.start(); playing = true }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        rememberVectorPainter(if (playing) IcPause else IcPlay), null,
                        Modifier.size(15.dp),
                        colorFilter = ColorFilter.tint(androidx.compose.ui.graphics.Color.White)
                    )
                }
                Text(
                    "${fmtTime(position)} / ${fmtTime(duration)}",
                    style = txt(10.5f, 14f, mono = true),
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    file.name,
                    style = txt(10f, 14f, mono = true),
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1.2f, fill = false)
                )
            }
        }
    }
}

private fun fmtTime(ms: Int): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** 音频：MediaPlayer + 简易播放条。 */
@Composable
private fun AudioPreview(file: File) {
    val p = Tok
    var player by remember(file.absolutePath) { mutableStateOf<android.media.MediaPlayer?>(null) }
    var playing by remember(file.absolutePath) { mutableStateOf(false) }
    var progress by remember(file.absolutePath) { mutableStateOf(0f) }

    androidx.compose.runtime.DisposableEffect(file.absolutePath) {
        onDispose {
            runCatching { player?.stop(); player?.release() }
            player = null
        }
    }
    androidx.compose.runtime.LaunchedEffect(playing) {
        while (playing) {
            runCatching {
                val mp = player
                val dur = mp?.duration ?: 0
                if (mp != null && dur > 0) progress = mp.currentPosition.toFloat() / dur
            }
            kotlinx.coroutines.delay(300)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            rememberVectorPainter(FileTypeIcons.iconFor(FileTypeIcons.Kind.AUDIO)), null,
            Modifier.size(46.dp),
            colorFilter = ColorFilter.tint(FileTypeIcons.tintFor(FileTypeIcons.Kind.AUDIO, p.iconPrimary, p.iconSecondary))
        )
        Spacer(Modifier.height(10.dp))
        Text(file.name, style = txt(12f, 17f), color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                .background(p.bgTertiary)
        ) {
            Box(
                Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp)
                    .clip(CircleShape).background(Accent500)
            )
        }
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Accent500.copy(alpha = 0.14f))
                .clickable {
                    if (playing) {
                        runCatching { player?.pause() }
                        playing = false
                    } else {
                        runCatching {
                            if (player == null) {
                                player = android.media.MediaPlayer().apply {
                                    setDataSource(file.absolutePath)
                                    prepare()
                                    setOnCompletionListener { playing = false; progress = 1f }
                                }
                            }
                            player?.start()
                            playing = true
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            /* 与视频控件、文件树同一套线性图标 */
            Image(
                rememberVectorPainter(if (playing) IcPause else IcPlay), null,
                Modifier.size(18.dp),
                colorFilter = ColorFilter.tint(Accent500)
            )
        }
    }
}

/**
 * HTML / SVG / JSX：独立 WebView 渲染。
 *
 * 不复用 agent 的共享 WebView —— 那是给浏览器面板与截图用的单例，
 * 这里挂可见内容会互相覆盖。
 */
@Composable
private fun WebPreview(file: File) {
    val p = Tok
    AndroidView(
        factory = { c ->
            android.webkit.WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = true
                settings.allowContentAccess = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                webViewClient = android.webkit.WebViewClient()
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        },
        update = { wv ->
            val uri = android.net.Uri.fromFile(file).toString()
            if (wv.tag != uri) {
                wv.tag = uri
                /* JSX/TSX/Vue 不是浏览器能直接执行的语言：包一层说明页，把源文原样呈现 */
                val ext = file.name.substringAfterLast('.', "").lowercase()
                if (ext in setOf("jsx", "tsx", "vue", "svelte")) {
                    val code = runCatching { file.readText().take(200_000) }.getOrDefault("")
                    val escaped = code.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    wv.loadDataWithBaseURL(
                        null,
                        """<html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                        <style>body{margin:0;padding:10px;background:#111;color:#ddd;
                        font:12px/1.5 ui-monospace,Menlo,monospace}
                        pre{white-space:pre;overflow:auto}</style></head>
                        <body><pre>$escaped</pre></body></html>""",
                        "text/html", "utf-8", null
                    )
                } else {
                    wv.loadUrl(uri)
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * Office / PDF / 压缩包：内置渲染不现实（需要 LibreOffice 级别的排版引擎）。
 * 交给系统里已安装的应用打开。
 */
@Composable
private fun ExternalPreview(file: File, kind: FileTypeIcons.Kind) {
    val p = Tok
    val ctx = LocalContext.current
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    Column(
        Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            rememberVectorPainter(FileTypeIcons.iconFor(kind)), null,
            Modifier.size(52.dp),
            colorFilter = ColorFilter.tint(FileTypeIcons.tintFor(kind, p.iconPrimary, p.iconSecondary))
        )
        Spacer(Modifier.height(12.dp))
        Text(
            file.name, style = txt(12.5f, 18f, FontWeight.Medium),
            color = p.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (en) "This format needs an external app to render"
            else "这类格式需要系统里已安装的应用来打开",
            style = txt(10.5f, 15f), color = p.textTertiary
        )
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(Accent500.copy(alpha = 0.14f))
                .clickable { FileOpener.openWithSystem(ctx, file) }
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                if (en) "Open with…" else "用其他应用打开",
                style = txt(11.5f, 16f, FontWeight.Medium), color = Accent500
            )
        }
    }
}

/** 纯文本 / 代码：行号 + 等宽 + 横向滚动。 */
@Composable
private fun TextPreview(file: File) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"

    val content = remember(file.absolutePath, file.lastModified()) {
        runCatching {
            if (file.length() > 1_500_000L) null
            else file.readText().takeIf { t -> !t.contains('\u0000') }
        }.getOrNull()
    }

    if (content == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                if (en) "Cannot preview (binary or too large)" else "无法预览（二进制或文件过大）",
                style = txt(11f, 15f), color = p.textTertiary
            )
        }
        return
    }

    val hScroll = rememberScrollState()
    val palette = SyntaxHighlight.paletteFor(p.isDark)
    /* 逐行高亮缓存：只有内容变化才重算，滚动时零开销 */
    val highlighted = remember(content, palette) {
        content.lineSequence().map { SyntaxHighlight.highlight(it, palette) }.toList()
    }

    Box(Modifier.fillMaxSize().background(p.bgSecondary.copy(alpha = 0.5f))) {
        /* SelectionContainer：长按即可选中文本并复制（原来 Text 不可选中，预览里的代码抄不出来） */
        androidx.compose.foundation.text.selection.SelectionContainer {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .horizontalScroll(hScroll)
                .padding(vertical = 4.dp)
        ) {
            highlighted.forEachIndexed { i, annotated ->
                Row(Modifier.height(19.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${i + 1}",
                        style = txt(10f, 14f, mono = true),
                        color = p.textTertiary,
                        modifier = Modifier.width(34.dp).padding(end = 8.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End
                    )
                    Text(
                        annotated,
                        style = txt(11f, 15f, mono = true),
                        color = p.textSecondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(end = 10.dp)
                    )
                }
            }
        }
        }
    }
}

/** 只读代码视图：语法高亮 + 行号 + 横向滚动。 */
@Composable
private fun CodeViewer(file: File) {
    val p = Tok
    val content = remember(file.absolutePath, file.lastModified()) {
        runCatching {
            if (file.length() > 1_500_000L) null
            else file.readText().takeIf { t -> !t.contains('\u0000') }
        }.getOrNull()
    }
    if (content == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("无法预览（二进制或过大）", style = txt(11f, 15f), color = p.textTertiary)
        }
        return
    }
    val palette = SyntaxHighlight.paletteFor(p.isDark)
    val lines = remember(content, palette) {
        content.lineSequence().map { SyntaxHighlight.highlight(it, palette) }.toList()
    }
    /*
     * 用 LazyColumn 而不是 Column+forEach：
     * 大文件一行一个 Text 全量组合会让滚动每帧都要测量上千个节点，
     * LazyColumn 只组合可见行，滚动顺畅得多。
     * 横向滚动统一由每行内部的 Row 承担（单一 ScrollState），
     * 避免横向/纵向滚动嵌套抢手势。
     */
    val hScroll = rememberScrollState()
    /* SelectionContainer：长按选中即可复制代码（与 TextPreview 一致） */
    androidx.compose.foundation.text.selection.SelectionContainer {
    LazyColumn(
        Modifier.fillMaxSize().background(p.bgSecondary.copy(alpha = 0.5f)),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp),
    ) {
        itemsIndexed(lines) { i, a ->
            Row(
                Modifier.height(19.dp).horizontalScroll(hScroll),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${i + 1}", style = txt(10f, 14f, mono = true), color = p.textTertiary,
                    modifier = Modifier.width(34.dp).padding(end = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End
                )
                Text(
                    a, style = txt(11f, 15f, mono = true), color = p.textSecondary,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }
        }
    }
    }
}

/**
 * 编辑态代码框。
 *
 * 带撤回/重做栈：每次文本变化压栈（同一秒内的连续输入合并成一步），
 * 撤回/重做按钮在右下角，与整体风格一致（无背景、黑色图标）。
 */
@Composable
private fun CodeEditor(
    file: File,
    draft: String,
    onDraftChange: (String) -> Unit,
) {
    val p = Tok
    /* 历史栈：只存文本快照，撤回时整体替换 */
    val undoStack = remember(file.absolutePath) { androidx.compose.runtime.mutableStateListOf<String>() }
    val redoStack = remember(file.absolutePath) { androidx.compose.runtime.mutableStateListOf<String>() }
    var lastPush by remember(file.absolutePath) { mutableStateOf(0L) }

    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.text.BasicTextField(
            value = draft,
            onValueChange = { new ->
                val now = System.currentTimeMillis()
                /* 500ms 内的连续输入合并为一步，避免每敲一个字都占一格历史 */
                if (now - lastPush > 500) {
                    undoStack.add(draft)
                    if (undoStack.size > 200) undoStack.removeAt(0)
                    redoStack.clear()
                    lastPush = now
                }
                onDraftChange(new)
            },
            textStyle = txt(11f, 15f, mono = true).copy(color = p.textPrimary),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent500),
            modifier = Modifier.fillMaxSize()
                .background(p.bgSecondary.copy(alpha = 0.5f))
                .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 34.dp)
                .verticalScroll(rememberScrollState()),
        )

        /* 右下角：撤回 / 重做（无背景，黑色） */
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(enabled = undoStack.isNotEmpty()) {
                        if (undoStack.isNotEmpty()) {
                            redoStack.add(draft)
                            val prev = undoStack.removeAt(undoStack.lastIndex)
                            onDraftChange(prev)
                            lastPush = 0L
                        }
                    }
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    rememberVectorPainter(IcUndo), null,
                    Modifier.size(15.dp),
                    colorFilter = ColorFilter.tint(
                        if (undoStack.isNotEmpty()) p.textPrimary else p.textTertiary
                    )
                )
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(enabled = redoStack.isNotEmpty()) {
                        if (redoStack.isNotEmpty()) {
                            undoStack.add(draft)
                            val next = redoStack.removeAt(redoStack.lastIndex)
                            onDraftChange(next)
                            lastPush = 0L
                        }
                    }
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    rememberVectorPainter(IcRedo), null,
                    Modifier.size(15.dp).graphicsLayer { scaleX = -1f },
                    colorFilter = ColorFilter.tint(
                        if (redoStack.isNotEmpty()) p.textPrimary else p.textTertiary
                    )
                )
            }
        }
    }
}

/**
 * 压缩包内浏览：把 zip 条目名拍平成虚拟目录树，点文本条目可看内容。
 *
 * 不解压到磁盘——直接流式读取条目，避免在存储里留一堆临时文件。
 */
@Composable
private fun ArchiveBrowser(zip: File, onClose: () -> Unit) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"

    val entries = remember(zip.absolutePath, zip.lastModified()) {
        FileArchiver.listEntries(zip)
    }
    /* 展开的虚拟目录路径（不带结尾斜杠） */
    val openDirs = remember(zip.absolutePath) { androidx.compose.runtime.mutableStateListOf<String>() }
    var openedEntry by remember(zip.absolutePath) { mutableStateOf<String?>(null) }
    var entryText by remember(zip.absolutePath) { mutableStateOf<String?>(null) }

    /** 当前应显示的条目：按已展开目录过滤。 */
    val visible = remember(entries, openDirs.toList()) {
        entries.filter { name ->
            val trimmed = name.trimEnd('/')
            val parts = trimmed.split('/')
            if (parts.size <= 1) return@filter true          // 顶层
            // 父目录必须全部展开
            val parent = parts.dropLast(1).joinToString("/")
            var acc = ""
            parts.dropLast(1).all { seg ->
                acc = if (acc.isEmpty()) seg else "$acc/$seg"
                openDirs.contains(acc)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        /* 头部：包名 + 条目数 + 关闭 */
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                rememberVectorPainter(cxyra.agent.ui.IcArchive), null,
                Modifier.size(14.dp),
                colorFilter = ColorFilter.tint(Color(0xFFA855F7))
            )
            Spacer(Modifier.width(6.dp))
            Text(
                zip.name, style = txt(10.5f, 14f, mono = true),
                color = p.textSecondary, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${entries.size} 项",
                style = txt(9.5f, 13f), color = p.textTertiary
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(24.dp).clip(CircleShape).clickable { onClose() },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    rememberVectorPainter(cxyra.agent.ui.IcXL), null, Modifier.size(12.dp),
                    colorFilter = ColorFilter.tint(p.iconTertiary)
                )
            }
        }

        if (openedEntry != null && entryText != null) {
            /* 条目内容预览 */
            val palette = SyntaxHighlight.paletteFor(p.isDark)
            val lines = remember(entryText, palette) {
                entryText!!.lineSequence().map { SyntaxHighlight.highlight(it, palette) }.toList()
            }
            Box(Modifier.fillMaxWidth().weight(1f).background(p.bgSecondary.copy(alpha = 0.5f))) {
                Column(
                    Modifier.fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp)
                ) {
                    lines.forEachIndexed { i, a ->
                        Row(Modifier.height(19.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${i + 1}", style = txt(10f, 14f, mono = true), color = p.textTertiary,
                                modifier = Modifier.width(34.dp).padding(end = 8.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End
                            )
                            Text(
                                a, style = txt(11f, 15f, mono = true), color = p.textSecondary,
                                maxLines = 1, softWrap = false,
                                modifier = Modifier.padding(end = 10.dp)
                            )
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().clickable { openedEntry = null; entryText = null }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                Text(if (en) "Back to list" else "返回列表", style = txt(10f, 14f), color = Accent500)
            }
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 4.dp)) {
                items(visible) { name ->
                    val isDirEntry = name.endsWith("/")
                    val trimmed = name.trimEnd('/')
                    val depth = trimmed.count { it == '/' }
                    val label = trimmed.substringAfterLast('/')
                    val open = openDirs.contains(trimmed)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .clickable {
                                if (isDirEntry) {
                                    if (open) openDirs.remove(trimmed) else openDirs.add(trimmed)
                                } else {
                                    val t = FileArchiver.readEntry(zip, name)
                                    if (t != null) { openedEntry = name; entryText = t }
                                }
                            }
                            .padding(start = (4 + depth * 12).dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isDirEntry) {
                            val arrow by androidx.compose.animation.core.animateFloatAsState(
                                targetValue = if (open) 90f else 0f,
                                androidx.compose.animation.core.tween(200),
                                label = "zip-arrow",
                            )
                            Image(
                                rememberVectorPainter(IcTriangleRight), null,
                                Modifier.size(16.dp).graphicsLayer { rotationZ = arrow },
                                colorFilter = ColorFilter.tint(p.iconSecondary)
                            )
                        } else Spacer(Modifier.width(16.dp))
                        Image(
                            rememberVectorPainter(
                                FileTypeIcons.iconFor(FileTypeIcons.kindOf(label, isDirEntry))
                            ), null,
                            Modifier.size(20.dp),
                            colorFilter = ColorFilter.tint(
                                FileTypeIcons.tintFor(
                                    FileTypeIcons.kindOf(label, isDirEntry),
                                    p.iconPrimary, p.iconSecondary
                                )
                            )
                        )
                        Text(
                            label, style = txt(11.5f, 15f, mono = !isDirEntry),
                            color = if (isDirEntry) p.textPrimary else p.textSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

/** 用系统 Intent 打开文件（Office / PDF / 任意二进制）。 */
object FileOpener {
    fun openWithSystem(ctx: android.content.Context, file: File) {
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                ctx, "${ctx.packageName}.fileprovider", file
            )
            val mime = android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            ctx.startActivity(intent)
        }
    }
}