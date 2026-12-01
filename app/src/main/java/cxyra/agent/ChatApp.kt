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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Ease
import cxyra.agent.ui.Tok
import kotlinx.coroutines.delay

@Composable
fun ChatApp(state: AppState) {
    val p = Tok
    // 计划卡需要宿主状态（玻璃背景等）
    PlanCardHost.state = state
    val glyph = remember { GlyphState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { state.attachments.add(AttachmentIO.load(context, it, false)) }
    }
    val imagePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { state.attachments.add(AttachmentIO.load(context, it, true)) }
    }

    LaunchedEffect(Unit) { VoiceTts.loadSettings(context) }

    val drawer = remember { Animatable(0f) }
    val panel = remember { Animatable(0f) }
    val callAnim = remember { Animatable(0f) }

    LaunchedEffect(state.drawerOpen) {
        drawer.animateTo(
            if (state.drawerOpen) 1f else 0f,
            tween(325, easing = Ease.Drawer)
        )
    }
    LaunchedEffect(state.callOpen) {
        callAnim.animateTo(
            if (state.callOpen) 1f else 0f,
            tween(330, easing = Ease.Drawer)
        )
    }
    LaunchedEffect(state.panelOpen) {
        panel.animateTo(
            if (state.panelOpen) 1f else 0f,
            tween(300, easing = FastOutSlowInEasing)
        )
    }

    /*
     * 思考计时器（驱动思考行上的实时秒数）。
     *
     * 只在**一轮开始**时归零：以前把它挂在「每个步骤」与 runId 上，一轮里进入
     * 新步骤就重新从 0 数，界面于是出现「数到 1 秒又跳回 0.1 秒」。
     */
    LaunchedEffect(state.working) {
        if (state.working) {
            state.thinkingSeconds = 0
            while (state.working) {
                kotlinx.coroutines.delay(100)
                if (!state.streaming && !state.thoughtDone) state.thinkingSeconds += 1
            }
        }
    }

/* 虚拟屏只在 AI 执行中轮询截图；停止执行即停止采集（画面保留、虚拟屏不销毁） */
    LaunchedEffect(state.working, VirtualDisplayController.displayId) {
        VirtualDisplayController.setCaptureActive(
            state.working && VirtualDisplayController.displayId > 0
        )
    }

    
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(p.bgFull)
            .onGloballyPositioned { state.rootPos = it.positionInWindow() }
            // 只观察指针（Initial pass，不消费），让 Glyph 背景跟手/跟点击
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull() ?: continue
                        glyph.push(
                            change.position.x,
                            change.position.y,
                            change.pressed,
                            change.pressed && !change.previousPressed,
                        )
                    }
                }
            }
    ) {
        GlyphBackground(glyph, Modifier.fillMaxSize())

        val panelWidth = minOf(410.dp, maxWidth - 12.dp)
        val drawerShift = 272.dp
        val d = drawer.value
        val pa = panel.value

        /*
         * ---- drawer (sits underneath, revealed by the sliding main panel) ----
         *
         * 只在「打开或正在播放关闭动画」时才加入组合。
         *
         * 踩过的坑（用户报「关掉侧栏后点同一位置还会触发设置」）：
         * 原来这里无条件渲染，关闭只是把 alpha 动画到 0 —— 组件仍在树上、
         * 仍参与命中测试。主界面滑回原位后盖在上面，但左侧 272dp 区域里
         * 凡是主界面「不吃触摸」的空白处，点击就会穿透到下面那条透明的侧栏，
         * 于是「设置 / 支持 / 会话行」照样被点到。
         *
         * 现在用 d > 0.001f 作为门槛：完全关闭后整棵子树从组合中移除，
         * 点击根本无处可落。动画期间（d 还没到 0）仍然保留，滑动观感不变。
         */
        if (d > 0.001f) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(272.dp)
                    .graphicsLayer {
                        val s = 0.94f + 0.06f * d
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        alpha = d
                    }
            ) {
                Box(Modifier.fillMaxSize().padding(top = 12.dp, bottom = 12.dp).padding(start = 6.dp)) {
                    Sidebar(state) { state.drawerOpen = false }
                }
            }
        }

        /* ---- main surface ---- */
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = d * drawerShift.toPx() - callAnim.value * (maxWidth.toPx() * 0.18f)
                }
                .clip(RoundedCornerShape((32f * d).dp))
                .background(p.bgFull.copy(alpha = 0.62f))
        ) {
            ChatScreen(
                state = state,
                onMenu = { state.drawerOpen = true },
                onCall = { state.callOpen = true }
            )

            /* 浏览器面板属于对话层：跟随对话一起右移，随对话切换内容 */
            CrawlProgressPanel(state)
            GitGraphPanel(state)
            /* 工作区文件浏览面板：上文件树 / 下源码，中间可拖动分栏 */
            WorkspaceBrowserOverlay(state)

            /* 10% black veil over the chat while the drawer is open */
            if (d > 0.001f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.10f * d))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { state.drawerOpen = false }
                )
            }
        }

        /* ---- 虚拟屏浮窗（仅 AI 执行中且有画面时显示；隐藏不销毁） ---- */
        VirtualScreenOverlay(state)


        /* ---- code panel overlay ---- */
        if (pa > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.40f * pa))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { state.panelOpen = false }
            )
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxHeight()
                    .width(panelWidth)
                    .graphicsLayer {
                        translationX = (1f - pa) * (panelWidth.toPx() * 1.1f)
                    }
            ) {
                CodePanel(state) { state.panelOpen = false }
            }
        }

        /* ---- popovers ---- */
        ModelPickerOverlay(state)
        FolderMenuOverlay(state)
        ModeMenuOverlay(state)
        ContextPanelOverlay(state)
        StatsPopupOverlay(state)
        BrowseFullOverlay(state)

        NotificationHost(state)
        AddMenuOverlay(
            state,
            onPickFile = {
                state.addMenuOpen = false
                filePicker.launch("*/*")
            },
            onPickImage = {
                state.addMenuOpen = false
                imagePicker.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
                    )
                )
            }
        )

        /* ---- settings dialog ---- */
        SettingsModal(state)

        /* ---- 无线调试 ---- */
        if (state.wirelessDebugOpen) WirelessDebugPanel(state)

        /* ---- 通话界面（全屏，从右侧滑入；关闭时对话从左侧滑回） ---- */
        androidx.compose.animation.AnimatedVisibility(
            visible = state.callOpen,
            enter = androidx.compose.animation.slideInHorizontally(initialOffsetX = { it }) +
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)),
            exit = androidx.compose.animation.slideOutHorizontally(targetOffsetX = { it }) +
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)),
        ) {
            CallScreen(onClose = { state.callOpen = false }, state = state)
        }
    }
}
