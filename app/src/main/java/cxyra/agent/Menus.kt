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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import java.io.File
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.font.FontWeight
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcChevronDown
import cxyra.agent.ui.IcFolderOpen
import cxyra.agent.ui.IcPlus
import cxyra.agent.ui.IcCheckL
import cxyra.agent.ui.IcGlobe2
import cxyra.agent.ui.IcXL
import cxyra.agent.ui.txt
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Body2Medium
import cxyra.agent.ui.BodyMedium
import cxyra.agent.ui.IcFolder2
import cxyra.agent.ui.Tok
import cxyra.agent.ui.liquid.lens
import cxyra.agent.ui.liquid.vibrancy
import top.yukonga.miuix.kmp.blur.blur as miuixBlur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import kotlin.math.roundToInt

private val MenuShape = RoundedCornerShape(14.dp)

/** 面板液态玻璃背景：与聊天框同源 backdrop（列表内容折射），文字面板提高不透明度保证可读 */
@Composable
internal fun menuGlassBackground(state: AppState, shape: Shape = MenuShape): Modifier {
    val p = Tok
    val backdrop = state.glassBackdrop
    return if (backdrop != null && android.os.Build.VERSION.SDK_INT >= 33) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                miuixBlur(4.dp.toPx(), 4.dp.toPx())
                lens(refractionHeight = 16.dp.toPx(), refractionAmount = 16.dp.toPx())
            },
            onDrawSurface = {
                drawRect(if (p.isDark) p.bgPrimary.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.72f))
            },
        )
    } else {
        /* backdrop 未就绪时用半透明磨砂兜底，避免玻璃感"闪没" */
        Modifier.background(
            if (p.isDark) Color(0xCC1C1C1E) else Color(0xCCFFFFFF),
            shape
        )
    }
}


/* ============================== add menu ================================ */

private data class AddRow(
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    val imageRes: Int? = null,
    val label: String,
    val description: String? = null,
)

private val ADD_ROWS = listOf(
    AddRow(icon = cxyra.agent.ui.IcFocus, label = "目标", description = "设定目标以获得更快的结果"),
    AddRow(icon = cxyra.agent.ui.IcAttachment, label = "文件和文件夹", description = "任意文件"),
    AddRow(icon = cxyra.agent.ui.IcImage, label = "图片", description = "从相册选择"),
)


@Composable
fun AddMenuOverlay(state: AppState, onPickFile: () -> Unit = {}, onPickImage: () -> Unit = {}) {
    if (!state.addMenuOpen) return
    val p = Tok
    val density = LocalDensity.current
    val anchor = state.addAnchor
    var menuHeight by remember { mutableStateOf(0) }

    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(150, easing = EaseOut)) }
    val e = enter.value

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val menuW = 276.dp
        val menuPx = with(density) { menuW.toPx() }
        val maxW = with(density) { maxWidth.toPx() }
        val gap = with(density) { 8.dp.toPx() }

        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { state.addMenuOpen = false }
        )

        val x = anchor.left.coerceIn(gap, (maxW - menuPx - gap).coerceAtLeast(gap))
        val y = anchor.top - menuHeight - gap
        val visible = if (menuHeight > 0) e else 0f

        Column(
            Modifier
                .width(menuW)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .onSizeChanged { menuHeight = it.height }
                .animateContentSize(tween(180))
                .graphicsLayer {
                    alpha = visible
                    scaleX = 0.95f + 0.05f * visible
                    scaleY = 0.95f + 0.05f * visible
                    transformOrigin = TransformOrigin(0f, 1f)
                }
                .shadow(8.dp, MenuShape, clip = false, ambientColor = Color(0x1A000000), spotColor = Color(0x14000000))
                .then(menuGlassBackground(state))
                .border(1.dp, p.border, MenuShape)
                .padding(4.dp)
        ) {
            MenuGroup("添加", ADD_ROWS) { row ->
                state.addMenuOpen = false
                when (row.label) {
                    "图片" -> onPickImage()
                    "文件和文件夹" -> onPickFile()
                    else -> {}
                }
            }
        }
    }
}

private val UPLOAD_ROWS = listOf(
    AddRow(icon = cxyra.agent.ui.IcAttachment, label = "文件和文件夹", description = "任意文件"),
    AddRow(icon = cxyra.agent.ui.IcImage, label = "图片", description = "从相册选择"),
)

@Composable
private fun MenuGroup(title: String, rows: List<AddRow>, onPick: (AddRow) -> Unit) {
    val p = Tok
    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Text(
            appText(title),
            style = BodyMedium,
            color = p.textSecondary,
            modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 4.dp)
        )
        rows.forEach { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onPick(row) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    row.imageRes != null -> androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(row.imageRes),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    row.icon != null -> Icon(row.icon, 20.dp, p.iconSecondary)
                }
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(appText(row.label), style = BodyMedium, color = p.textPrimary, maxLines = 1)
                    if (row.description != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            appText(row.description),
                            style = Body2Medium,
                            color = p.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/* ============================== mode menu =============================== */

private data class ModeItem(
    val id: String,
    val label: String,
    val description: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val accent: Color,
)

private fun modeIcon(mode: cxyra.agent.agent.AgentMode) = when (mode) {
    cxyra.agent.agent.AgentMode.PLAN -> cxyra.agent.ui.IcListChecks
    cxyra.agent.agent.AgentMode.WORK -> cxyra.agent.ui.IcTools
    cxyra.agent.agent.AgentMode.FULL -> cxyra.agent.ui.IcBot
}

private val AGENT_MODES: List<ModeItem> = cxyra.agent.agent.AgentMode.entries.map { mode ->
    ModeItem(
        id = mode.id,
        label = mode.label,
        description = mode.description,
        icon = modeIcon(mode),
        accent = Color(mode.accentArgb),
    )
}

@Composable
fun ModeMenuOverlay(state: AppState) {
    if (!state.modeMenuOpen) return
    val p = Tok
    val density = LocalDensity.current
    val anchor = state.modeAnchor
    var menuHeight by remember { mutableStateOf(0) }

    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(150, easing = EaseOut)) }
    val e = enter.value

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val menuW = 266.dp
        val menuPx = with(density) { menuW.toPx() }
        val maxW = with(density) { maxWidth.toPx() }
        val gap = with(density) { 8.dp.toPx() }

        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { state.modeMenuOpen = false }
        )

        val x = anchor.left.coerceIn(gap, (maxW - menuPx - gap).coerceAtLeast(gap))
        val y = anchor.top - menuHeight - gap
        val visible = if (menuHeight > 0) e else 0f

        Column(
            Modifier
                .width(menuW)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .onSizeChanged { menuHeight = it.height }
                .animateContentSize(tween(180))
                .graphicsLayer {
                    alpha = visible
                    scaleX = 0.95f + 0.05f * visible
                    scaleY = 0.95f + 0.05f * visible
                    transformOrigin = TransformOrigin(0f, 1f)
                }
                .shadow(8.dp, MenuShape, clip = false, ambientColor = Color(0x1A000000), spotColor = Color(0x14000000))
                .then(menuGlassBackground(state))
                .border(1.dp, p.border, MenuShape)
                .padding(4.dp)
        ) {
            Text(
                appText("智能体模式"),
                style = BodyMedium,
                color = p.textSecondary,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp)
            )
            AGENT_MODES.forEach { mode ->
                val selected = mode.id == state.agentMode
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) mode.accent.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable {
                            state.agentMode = mode.id
                            cxyra.agent.agent.AgentConfig.agentMode = mode.id
                            cxyra.agent.agent.AgentConfig.save()
                            state.modeMenuOpen = false
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(mode.icon, 20.dp, if (selected) mode.accent else p.iconSecondary)
                    Column(Modifier.weight(1f)) {
                        Text(
                            appText(mode.label), style = BodyMedium,
                            color = if (selected) mode.accent else p.textPrimary,
                            maxLines = 1
                        )
                        Text(
                            appText(mode.description),
                            style = Body2Medium,
                            color = p.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (selected) Icon(cxyra.agent.ui.IcCheckL, 14.dp, p.textPrimary)
                }
            }
        }
    }
}

@Composable
fun FolderMenuOverlay(state: AppState) {
    if (!state.folderMenuOpen) return
    val p = Tok
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val density = LocalDensity.current
    val anchor = state.folderAnchor
    var menuHeight by remember { mutableStateOf(0) }

    val enter = remember { Animatable(0f) }
    LaunchedEffect(state.folderMenuOpen) {
        enter.animateTo(
            if (state.folderMenuOpen) 1f else 0f,
            tween(if (state.folderMenuOpen) 160 else 130, easing = if (state.folderMenuOpen) EaseOut else EaseIn)
        )
    }
    val e = enter.value
    if (!state.folderMenuOpen && e < 0.01f) return

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val menuW = 280.dp
        val menuPx = with(density) { menuW.toPx() }
        val maxW = with(density) { maxWidth.toPx() }
        val gap = with(density) { 8.dp.toPx() }

        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { state.folderMenuOpen = false }
        )

        val x = anchor.left.coerceIn(gap, (maxW - menuPx - gap).coerceAtLeast(gap))
        val y = anchor.top - menuHeight - gap

        /* 空路径兜底：fsPath 未同步时退到当前工作区，避免 File("") 变相对路径 */
        val browsePath = state.fsPath.ifBlank {
            cxyra.agent.agent.WorkspaceStore.current()?.path
                ?: cxyra.agent.agent.AgentConfig.workspace
        }
        val dir = remember(browsePath) { java.io.File(browsePath) }
        val dirs = remember(browsePath) {
            runCatching {
                dir.listFiles()?.filter { it.isDirectory && !it.isHidden }?.sortedBy { it.name.lowercase() }
            }.getOrNull() ?: emptyList()
        }

        Column(
            Modifier
                .width(menuW)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .onSizeChanged { menuHeight = it.height }
                .animateContentSize(tween(180))
                .graphicsLayer {
                    alpha = e
                    scaleX = 0.96f + 0.04f * e
                    scaleY = 0.96f + 0.04f * e
                    transformOrigin = TransformOrigin(0f, 1f)
                }
                .shadow(8.dp, MenuShape, clip = false, ambientColor = Color(0x1A000000), spotColor = Color(0x14000000))
                .then(menuGlassBackground(state))
                .border(1.dp, p.border, MenuShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { }
                .padding(4.dp)
        ) {
            /* title + black 选择 button — same chrome as the mode menu */
            Text(
                appText("工作区"),
                style = BodyMedium,
                color = p.textPrimary,
                modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp)
            )

            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 252.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                val inPrivate = cxyra.agent.agent.WorkspaceStore.isPrivate(ctx)
                val canExternal = cxyra.agent.agent.WorkspaceStore.storageGranted()
                val wsRoot = cxyra.agent.agent.WorkspaceStore.privateRoot(ctx).absolutePath
                val wsHome = cxyra.agent.agent.WorkspaceStore.privateHome(ctx).absolutePath

                /* 顶部工具条：新建文件夹 + 切换存储空间（切换时面板不关闭） */
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MenuPill(
                        icon = IcPlus,
                        label = appText("新建文件夹"),
                        enabled = true,
                    ) { state.newFolderDialog = true }

                    Spacer(Modifier.weight(1f))

                    if (canExternal) {
                        MenuPill(
                            icon = IcFolderOpen,
                            // 按实际浏览路径判方向：browsePath 是空路径的兜底值
                            label = if (cxyra.agent.agent.WorkspaceStore.isPrivatePath(ctx, browsePath))
                                appText("切到手机存储") else appText("切到私有目录"),
                            enabled = true,
                        ) {
                            val ws = cxyra.agent.agent.WorkspaceStore.toggleExternalPrivate(ctx, browsePath)
                            state.fsPath = ws.path
                            state.folder = "fs:${ws.path}"
                            state.workspaces = cxyra.agent.agent.WorkspaceStore.all()
                            state.currentWorkspacePath = ws.id
                            // 故意不关面板：用户可以继续在里面浏览
                            state.notify(
                                appText("工作区已切换"),
                                cxyra.agent.agent.WorkspaceStore.displayPath(ctx, ws.path),
                                "success"
                            )
                        }
                    } else {
                        // 无存储权限：只显示私有空间，并给出取证入口
                        MenuPill(
                            icon = IcFolderOpen,
                            label = appText("去授权存储"),
                            enabled = true,
                        ) { PermActions.openStorage(ctx) }
                    }
                }

                /* 文件夹列表：切换目录时横向滑入 + 淡入 */
                AnimatedContent(
                    targetState = browsePath to state.fsTick,
                    transitionSpec = {
                        (fadeIn(tween(180)) + slideInHorizontally(tween(200)) { it / 4 })
                            .togetherWith(fadeOut(tween(140)) + slideOutHorizontally(tween(160)) { -it / 4 })
                    },
                    label = "folder-list",
                ) { target ->
                    val shownPath = target.first
                    val curDir = remember(shownPath, target.second) { java.io.File(shownPath) }
                    val curDirs = remember(shownPath, target.second) {
                        runCatching {
                            curDir.listFiles()?.filter { it.isDirectory && !it.isHidden }
                                ?.sortedBy { it.name.lowercase() }
                        }.getOrNull() ?: emptyList()
                    }
                    Column(Modifier.fillMaxWidth()) {
                        /* 父级导航：world 根 / 上级目录 */
                        val isWorldRoot = shownPath.trimEnd('/') == wsRoot.trimEnd('/')
                        val parentDir = curDir.parentFile
                        if (parentDir != null && shownPath.trimEnd('/') != cxyra.agent.agent.WorkspaceStore.EXTERNAL_ROOT) {
                            FolderRow(appText("返回上一级"), up = true) {
                                state.fsPath = parentDir.absolutePath
                            }
                        } else if (isWorldRoot) {
                            FolderRow(appText("返回上一级"), up = true) {
                                state.fsPath = cxyra.agent.agent.WorkspaceStore.EXTERNAL_ROOT
                            }
                        }

                        if (curDirs.isEmpty()) {
                            Text(
                                appText(if (curDir.canRead()) "没有子文件夹" else "没有存储权限"),
                                style = txt(11.5f, 16f),
                                color = p.textTertiary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                            )
                        }
                        curDirs.forEach { f ->
                            FolderRow(f.name) {
                                state.fsPath = f.absolutePath   // 点进子文件夹
                            }
                        }
                    }
                }
            }

            /* 新建文件夹输入区：点「新建文件夹」药丸后出现在列表下方 */
            AnimatedVisibility(visible = state.newFolderDialog) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.bgPrimary)
                            .border(1.dp, p.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        if (state.newFolderName.isEmpty()) {
                            Text(
                                appText("文件夹名称"),
                                style = txt(11f, 15f),
                                color = p.textPlaceholder
                            )
                        }
                        androidx.compose.foundation.text.BasicTextField(
                            value = state.newFolderName,
                            onValueChange = { state.newFolderName = it },
                            singleLine = true,
                            textStyle = txt(11f, 15f).copy(color = p.textPrimary),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(p.textPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    MenuPill(
                        icon = IcCheckL,
                        label = appText("创建"),
                        enabled = state.newFolderName.isNotBlank(),
                    ) {
                        val name = state.newFolderName.trim()
                        val ok = runCatching {
                            val target = java.io.File(browsePath, name)
                            !target.exists() && target.mkdirs()
                        }.getOrDefault(false)
                        if (ok) {
                            state.notify(appText("已创建"), name, "success")
                            state.newFolderName = ""
                            state.newFolderDialog = false
                            state.fsTick++   // 触发列表重建
                        } else {
                            state.notify(appText("创建失败"), appText("已存在同名文件夹或无权限"), "warn")
                        }
                    }
                    MenuPill(
                        icon = IcXL,
                        label = appText("取消"),
                        enabled = true,
                    ) {
                        state.newFolderName = ""
                        state.newFolderDialog = false
                    }
                }
            }

            /* path + black confirm */
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    // 只显示 world / 0，不暴露任何真实路径
                    cxyra.agent.agent.WorkspaceStore.displayPath(ctx, browsePath).ifBlank { "world" },
                    style = txt(9.5f, 13f, mono = true),
                    color = p.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0A0A0A))
                        .clickable {
                            /* 切换工作区 = 新建/复用独立条目，不覆盖旧工作区名称 */
                            val ws = cxyra.agent.agent.WorkspaceStore.switchTo(ctx, browsePath)
                            state.folder = "fs:${ws.path}"
                            state.workspaces = cxyra.agent.agent.WorkspaceStore.all()
                            state.currentWorkspacePath = ws.id
                            state.folderMenuOpen = false
                            state.notify(
                                appText("工作区已切换"),
                                "${ws.name} · ${cxyra.agent.agent.WorkspaceStore.displayPath(ctx, ws.path)}",
                                "success"
                            )
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(appText("选择"), style = txt(11.5f, 15f, FontWeight.Medium), color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun FolderRow(
    name: String,
    up: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onEnter: () -> Unit = {},
) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Transparent)
            .clickable { onEnter() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            if (up) IcChevronDown else IcFolderOpen,
            20.dp,
            if (up) p.iconSecondary else p.iconPrimary,
            modifier = if (!up) Modifier else Modifier.graphicsLayer { rotationZ = 90f }
        )
        Column(Modifier.weight(1f)) {
            Text(name, style = BodyMedium, color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!up) {
                Text(appText("文件夹"), style = txt(10.5f, 14f), color = p.textTertiary)
            }
        }
        if (trailing != null) {
            trailing()
        } else if (!up) {
            Icon(IcChevronDown, 20.dp, p.iconSecondary, modifier = Modifier.graphicsLayer { rotationZ = -90f })
        }
    }
}


/* ============================ menu pill ========================= */

/**
 * 工作区菜单里的小药丸按钮（新建文件夹 / 切换存储空间共用）。
 * 与「更改的文件」卡里的动作药丸同一套视觉：7dp 圆角、细描边、9.5sp。
 */
@Composable
private fun MenuPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = Tok
    val shape = RoundedCornerShape(7.dp)
    Row(
        Modifier
            .clip(shape)
            .background(if (enabled) p.bgPrimary else p.bgTertiary)
            .border(1.dp, p.border, shape)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, 11.dp, if (enabled) p.iconSecondary else p.iconTertiary)
        Text(
            label,
            style = txt(9.5f, 13f, FontWeight.Medium),
            color = if (enabled) p.textPrimary else p.textTertiary,
            maxLines = 1
        )
    }
}

/* ============================ browse full view ========================= */

@Composable
fun BrowseFullOverlay(state: AppState) {
    if (!state.browseFullOpen) return
    val p = Tok
    val enter = remember { Animatable(0f) }
    LaunchedEffect(state.browseFullOpen) {
        enter.animateTo(1f, tween(180, easing = EaseOut))
    }
    val e = enter.value

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = e }
            .background(Color(0x8C000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { state.browseFullOpen = false },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 28.dp)
                .graphicsLayer {
                    scaleX = 0.94f + 0.06f * e
                    scaleY = 0.94f + 0.06f * e
                }
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .border(1.dp, Color(0xFFECECEC), RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { }
                .padding(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(IcGlobe2, 14.dp, p.iconSecondary)
                Text(
                    state.browseFullUrl.removePrefix("https://").removePrefix("http://"),
                    style = txt(11.5f, 16f, mono = true),
                    color = p.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable { state.browseFullOpen = false },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(IcXL, 12.dp, p.iconTertiary)
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, p.border, RoundedCornerShape(10.dp))
            ) {
                cxyra.agent.BrowseFullSite(state.browseFullUrl, Modifier.fillMaxSize())
            }
        }
    }
}

/* ============================ context window ============================ */

@Composable
fun ContextPanelOverlay(state: AppState) {
    val p = Tok
    val density = LocalDensity.current
    val anchor = state.contextAnchor
    var panelHeight by remember { mutableStateOf(0) }

    val enter = remember { Animatable(0f) }
    val open = state.contextMenuOpen
    LaunchedEffect(open) {
        enter.animateTo(
            if (open) 1f else 0f,
            tween(if (open) 170 else 140, easing = if (open) EaseOut else EaseIn)
        )
    }
    val e = enter.value
    if (!open && e < 0.01f) return

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelW = 286.dp
        val panelPx = with(density) { panelW.toPx() }
        val maxW = with(density) { maxWidth.toPx() }
        val gap = with(density) { 8.dp.toPx() }

        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { state.contextMenuOpen = false }
        )

        val x = (anchor.right - panelPx).coerceIn(gap, (maxW - panelPx - gap).coerceAtLeast(gap))
        val y = anchor.top - panelHeight - gap
        /* Harness 口径：占用 = provider prompt + surface 增量；构成是独立启发式估价 */
        // 空对话：显示 0，而不是把系统提示词/工具定义算成“已用上下文”
        val isEmptyConversation = state.turns.isEmpty()
        val used = if (isEmptyConversation) 0 else state.usedTokens.coerceAtLeast(0)
        val capacity = state.contextWindow.coerceAtLeast(1)
        val fill = (used.toFloat() / capacity).coerceIn(0f, 1f)
        val model = cxyra.agent.agent.AgentConfig.model
        val autoWindow = cxyra.agent.agent.Vendors.windowFor(
            cxyra.agent.agent.AgentConfig.vendor(), model)
        val sampleText = if (state.hasProviderSample) appText("provider 实测 ${state.pressureTokens} + 增量估算")
        else appText("尚无 provider 用量，纯启发式估算")

        Column(
            Modifier
                .width(panelW)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .onSizeChanged { panelHeight = it.height }
                .graphicsLayer {
                    alpha = e
                    scaleX = 0.96f + 0.04f * e
                    scaleY = 0.96f + 0.04f * e
                    transformOrigin = TransformOrigin(1f, 1f)
                }
                .shadow(10.dp, RoundedCornerShape(14.dp), clip = false, ambientColor = Color(0x1F000000), spotColor = Color(0x14000000))
                .clip(RoundedCornerShape(14.dp))
                .then(menuGlassBackground(state, RoundedCornerShape(14.dp)))
                .border(1.dp, p.border, RoundedCornerShape(14.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { }
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    appText("当前上下文"),
                    style = txt(14.5f, 20f, androidx.compose.ui.text.font.FontWeight.SemiBold),
                    color = p.textPrimary,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    String.format("%.1f", used / 1000f) + "K / " + (capacity / 1000) + "K",
                    style = txt(10.5f, 14f, mono = true),
                    color = p.textSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .then(menuGlassBackground(state, RoundedCornerShape(6.dp)))
            ) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (fill > 0f) Box(
                        Modifier.weight(fill).fillMaxHeight()
                            .background(Color(0xFF7EA6FF))
                    )
                    if (fill < 1f) Box(
                        Modifier.weight((1f - fill).coerceAtLeast(0.001f)).fillMaxHeight()
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF7EA6FF)))
                    Spacer(Modifier.width(6.dp))
                    Text(appText("上下文占用（预计下次请求）"), style = txt(11f, 16f), color = p.textSecondary, maxLines = 1, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    Text("$used", style = txt(11f, 15f, mono = true), color = p.textTertiary, maxLines = 1)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(p.bgTertiary))
                    Spacer(Modifier.width(6.dp))
                    Text(appText("剩余可用"), style = txt(11.5f, 16f), color = p.textSecondary)
                    Spacer(Modifier.weight(1f))
                    Text("${(capacity - used).coerceAtLeast(0)}", style = txt(11f, 15f, mono = true), color = p.textTertiary)
                }
                Text(sampleText, style = txt(10f, 14f), color = p.textTertiary)
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(appText("窗口"), style = txt(10f, 15f), color = p.textTertiary, maxLines = 1)
                val options = listOf(8_000, 32_000, 64_000, 128_000, 256_000, 1_000_000)
                options.forEach { size ->
                    val selected = size == capacity
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) p.bgPrimary else Color.Transparent)
                            .border(1.dp, if (selected) p.bgQuaternary else Color.Transparent, RoundedCornerShape(6.dp))
                            .clickable {
                                state.contextWindow = size
                                cxyra.agent.agent.AgentConfig.setContextWindowManually(size)
                                cxyra.agent.agent.AgentConfig.save()
                            }
                            .padding(horizontal = 4.dp, vertical = 3.dp)
                    ) {
                        Text(
                            if (size >= 1_000_000) "1M" else "${size / 1000}K",
                            style = txt(10f, 14f, if (selected) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal),
                            color = if (selected) p.textPrimary else p.textTertiary,
                            maxLines = 1, softWrap = false
                        )
                    }
                }
                Spacer(Modifier.width(2.dp))
                /* 手动压缩：立即按当前阈值压缩一次历史 */
                val busy = state.compacting
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Accent500.copy(alpha = if (busy) 0.06f else 0.14f))
                        .border(
                            1.dp,
                            Accent500.copy(alpha = if (busy) 0.18f else 0.4f),
                            RoundedCornerShape(6.dp)
                        )
                        .clickable(enabled = !busy) { state.requestManualCompact() }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        when {
                            busy -> if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Compacting…" else "压缩中…"
                            else -> if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Compact" else "压缩"
                        },
                        style = txt(10f, 14f, androidx.compose.ui.text.font.FontWeight.Medium),
                        color = if (busy) Accent500.copy(alpha = 0.45f) else Accent500,
                        maxLines = 1, softWrap = false
                    )
                }
            }

            Text(
                if (cxyra.agent.agent.AgentConfig.profileLanguage == "en")
                    "Compaction line ${cxyra.agent.agent.AgentConfig.thresholdTokens()} tokens (tail ~${cxyra.agent.agent.AgentConfig.retainTokens()} kept). Tap Compact to fold earlier history now."
                else
                    "压缩线 ${cxyra.agent.agent.AgentConfig.thresholdTokens()} tokens（保留尾部约 ${cxyra.agent.agent.AgentConfig.retainTokens()}）。点「压缩」立即折叠较早的历史。",
                style = txt(10.5f, 15f), color = p.textTertiary
            )
        }
    }
}

/* ========================== generation stats popup ====================== */

@Composable
fun StatsPopupOverlay(state: AppState) {
    val p = Tok
    val density = LocalDensity.current
    val anchor = state.contextAnchor
    var cardHeight by remember { mutableStateOf(0) }

    val enter = remember { Animatable(0f) }
    val open = state.statsPopupFor != -2
    LaunchedEffect(open) {
        enter.animateTo(
            if (open) 1f else 0f,
            tween(if (open) 200 else 180, easing = if (open) EaseOut else EaseIn)
        )
    }
    /* 点「用量」只闪现一次，自动收起，不做常驻开关 */
    LaunchedEffect(open) {
        if (open) {
            kotlinx.coroutines.delay(3200)
            if (state.statsPopupFor != -2) state.statsPopupFor = -2
        }
    }
    val e = enter.value
    if (!open && e < 0.01f) return

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardW = 286.dp
        val cardPx = with(density) { cardW.toPx() }
        val maxW = with(density) { maxWidth.toPx() }
        val gap = with(density) { 8.dp.toPx() }

        /* taps fall through: the popup is informational only */
        val x = (anchor.right - cardPx).coerceIn(gap, (maxW - cardPx - gap).coerceAtLeast(gap))
        val y = anchor.top - cardHeight - gap

        Column(
            Modifier
                .width(cardW)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .onSizeChanged { cardHeight = it.height }
                .graphicsLayer {
                    alpha = e
                    scaleX = 0.94f + 0.06f * e
                    scaleY = 0.94f + 0.06f * e
                    translationY = (1f - e) * 10f
                    transformOrigin = TransformOrigin(1f, 1f)
                }
                .shadow(12.dp, RoundedCornerShape(14.dp), clip = false, ambientColor = Color(0x1F000000), spotColor = Color(0x14000000))
                .clip(RoundedCornerShape(14.dp))
                .then(menuGlassBackground(state, RoundedCornerShape(14.dp)))
                .border(1.dp, p.border, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            /* 历史轮次显示它自己的用量；进行中的轮次显示实时值 */
            val idx = state.statsPopupFor
            val snap = state.turns.getOrNull(idx)?.usage
            StatRow(appText("本次统计"), null, header = true)
            StatRow(
                appText("Token 速度"),
                when {
                    snap != null -> if (snap.tokensPerSec > 0) String.format("%.0f tok/s", snap.tokensPerSec) else "-"
                    state.tokensPerSec > 0 -> String.format("%.0f tok/s", state.tokensPerSec)
                    else -> "-"
                },
                sub = run {
                    val ttft = snap?.ttftMs ?: state.ttftMs
                    if (ttft > 0) (if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "First token $ttft ms" else "首字 $ttft ms") else null
                }
            )
            StatRow(
                appText("缓存命中"),
                "${snap?.cacheHit ?: state.cacheHitText}%",
                sub = run {
                    val sess = state.sessionCacheHitText
                    if (sess.isBlank() || sess == "-") null
                    else if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "session $sess%"
                    else "会话累计 $sess%"
                }
            )
            StatRow(appText("Token 消耗"), "${snap?.usedTokens ?: state.usedTokens}", sub = appText("当前上下文"))
            StatRow(
                appText("Token 总消耗"), "${snap?.sessionTokens ?: state.sessionTokens}",
                sub = run {
                    val req = snap?.requests ?: state.sessionRequests
                    if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "$req requests total" else "$req 次请求累计"
                }
            )
        }
    }
}


@Composable
private fun StatRow(
    label: String,
    value: String?,
    sub: String? = null,
    header: Boolean = false,
) {
    val p = Tok
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = txt(if (header) 13.5f else 11.5f, if (header) 19f else 16f,
                if (header) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal),
            color = if (header) p.textPrimary else p.textTertiary,
            modifier = Modifier.weight(1f), maxLines = 1, softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        if (value != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    value,
                    style = txt(11.5f, 16f, androidx.compose.ui.text.font.FontWeight.Medium, mono = true),
                    color = p.textPrimary, maxLines = 1, softWrap = false
                )
                if (sub != null) {
                    Text(sub, style = txt(10f, 13f), color = p.textTertiary, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
