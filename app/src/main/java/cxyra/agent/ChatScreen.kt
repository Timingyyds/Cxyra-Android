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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.annotation.RequiresApi
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur as miuixBlur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.highlight.BloomStroke
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.highlight.LightPosition
import top.yukonga.miuix.kmp.blur.highlight.LightSource
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import cxyra.agent.ui.liquid.lens
import cxyra.agent.ui.liquid.vibrancy
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.SpanStyle
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.Build
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Accent600
import cxyra.agent.ui.Body2Medium
import cxyra.agent.ui.BodyMedium
import cxyra.agent.ui.BodyRegular
import cxyra.agent.ui.Caption1Medium
import cxyra.agent.ui.Caption2Medium
import cxyra.agent.ui.CodeBlue
import cxyra.agent.ui.DiffMinus
import cxyra.agent.ui.DiffPlus
import cxyra.agent.ui.Ease
import cxyra.agent.ui.GreenCheck
import cxyra.agent.ui.HeadlineMedium
import cxyra.agent.ui.IcArrowUp
import cxyra.agent.ui.IcBranch
import cxyra.agent.ui.IcListChecks
import cxyra.agent.ui.IcCheck
import cxyra.agent.ui.IcChevronDown
import cxyra.agent.ui.IcClock
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.IcChevronDownL
import cxyra.agent.ui.IcChevronRight
import cxyra.agent.ui.IcPhone
import cxyra.agent.ui.IcCopy
import cxyra.agent.ui.IcRefresh
import cxyra.agent.ui.IcUndo
import cxyra.agent.ui.IcPenLine
import cxyra.agent.ui.IcFolder
import cxyra.agent.ui.IcFolderOpen
import cxyra.agent.ui.IcInfinity
import cxyra.agent.ui.IcMenu
import cxyra.agent.ui.IcMic
import cxyra.agent.ui.IcMore
import cxyra.agent.ui.IcPlus
import cxyra.agent.ui.IcShare
import cxyra.agent.ui.LimeKeyword
import cxyra.agent.ui.MonoFamily
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/* ============================== glass material =========================== */

/**
 * 液态玻璃材质（照搬 CurrentMusicX musicGlassMaterial 逻辑机制）：
 * miuix-blur 的 drawBackdrop 捕获背景 → vibrancy 提饱和 → blur(4dp) 磨砂
 * → lens(SDF 圆角矩形折射透镜, refractionHeight/Amount 24dp) → BloomStroke 边缘高光
 * → 白色 40% surface 收尾。来源内容用 layerBackdrop 标记。
 */
private val composerGlassHighlight = Highlight(
    width = 1.dp,
    alpha = 1f,
    style = BloomStroke(
        color = Color.White.copy(alpha = 0.12f),
        innerBlurRadius = 2.0.dp,
        primaryLight = LightSource(
            position = LightPosition(0.5f, -0.3f, -0.05f),
            color = Color.White,
            intensity = 1f,
        ),
        secondaryLight = LightSource(
            position = LightPosition(0.5f, 0.8f, -0.5f),
            color = Color.White,
            intensity = 0.4f,
        ),
        dualPeak = true,
    ),
)

@Composable
@RequiresApi(33)
internal fun composerGlassMaterial(backdrop: Backdrop, glassShape: Shape = CircleShape): Modifier {
    val p = Tok
    /* 暗色主题：深色 surface 收尾 + 更弱高光，避免黑底上泛白 */
    val surfaceTint = if (p.isDark) p.bgPrimary.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.55f)
    val highlightAlpha = if (p.isDark) 0.35f else 0.75f
    return Modifier.drawBackdrop(
        backdrop = backdrop,
        shape = { glassShape },
        effects = {
            vibrancy()
            miuixBlur(4.dp.toPx(), 4.dp.toPx())
            lens(refractionHeight = 24.dp.toPx(), refractionAmount = 24.dp.toPx())
        },
        highlight = { composerGlassHighlight.copy(alpha = highlightAlpha) },
        onDrawSurface = { drawRect(surfaceTint) },
    )
}

/** 聊天框内小按钮的轻量玻璃：更小折射 + 更高不透明度，玻璃上叠玻璃 */
@Composable
@RequiresApi(33)
private fun composerButtonGlass(backdrop: Backdrop): Modifier {
    val p = Tok
    val surfaceTint = if (p.isDark) p.bgPrimary.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.45f)
    return Modifier.drawBackdrop(
        backdrop = backdrop,
        shape = { CircleShape },
        effects = {
            vibrancy()
            miuixBlur(3.dp.toPx(), 3.dp.toPx())
            lens(refractionHeight = 8.dp.toPx(), refractionAmount = 8.dp.toPx())
        },
        onDrawSurface = { drawRect(surfaceTint) },
    )
}

/** 用户气泡的玻璃表面：和输入框同样的白色观感，不采样字形动画背景 */
@Composable
private fun userBubbleGlass(shape: Shape): Modifier {
    val p = Tok
    val surface = if (p.isDark) p.bgPrimary.copy(alpha = 0.68f) else Color.White.copy(alpha = 0.82f)
    return Modifier.background(surface, shape)
}

/* ============================== screen ================================== */

@Composable
@kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun ChatScreen(state: AppState, onMenu: () -> Unit, onCall: () -> Unit) {
    val p = Tok
    val listState = rememberLazyListState()
    /* 「跳到最新」药丸：离开底部一屏或下面有新内容时浮出 */
    var awayFromBottom by remember { mutableStateOf(false) }
    /*
     * 手指是否正按在列表上拖动。
     *
     * 这里只用 DragInteraction（真实手指拖动）判断，不能用 isScrollInProgress：
     * 程序自己的 scrollBy 也会把 isScrollInProgress 置为 true，用了它就会
     * 「自己把自己锁住」。而反过来，若在自动滚动的间隙去做点击，滚动中的列表
     * 会把手势当成「停止滚动」，点击就被吞掉 —— 这正是「到底后命令卡片点不开」。
     */
    var dragging by remember { mutableStateOf(false) }
    /*
     * 自动跟随：生成过程中列表自己贴着最新内容走。
     *
     * 和以前被删掉的「无脑自动下滑」的区别是**用户永远优先**：
     *   · 手指一拖就交出控制权（松手时若没回到最底，说明用户在看历史 → 关闭跟随）
     *   · 用户自己滑回底部，或点「最新」药丸 → 立刻恢复跟随
     * 因此不会再出现「想看上面却被一直拽到底」的情况。
     */
    var autoFollow by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { i ->
            when (i) {
                is androidx.compose.foundation.interaction.DragInteraction.Start -> dragging = true
                is androidx.compose.foundation.interaction.DragInteraction.Stop -> {
                    dragging = false
                    /*
                     * 松手时是否还能往前滚 = 用户是否停在了历史里。
                     * 停在历史 → 关闭跟随；已经滑到最底 → 恢复跟随（等价于点「最新」）。
                     */
                    autoFollow = !listState.canScrollForward
                }
                is androidx.compose.foundation.interaction.DragInteraction.Cancel -> dragging = false
                else -> Unit
            }
        }
    }
    var unreadWhileAway by remember { mutableIntStateOf(0) }
    var lastKnownCount by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    /* liquid glass（miuix-blur 机制）：内容侧 layerBackdrop 标记，composer 侧 drawBackdrop 消费 */
    val composerBackdrop = rememberLayerBackdrop()
    state.glassBackdrop = composerBackdrop

    val density = androidx.compose.ui.platform.LocalDensity.current
    /* 底部浮层（待办卡 / 更改文件卡 / 排队消息 / 输入框）的真实高度：
       文字必须压在这些卡片的上面，不能被盖住 */
    var bottomStackPx by remember { mutableIntStateOf(0) }
    /*
     * 最新内容与输入框之间留的额外空隙（用户要求：往上抬约 3cm）。
     *
     * ⚠️ 这个空隙通过 contentPadding.bottom 实现，**绝不能用 Modifier.padding**。
     * 这里踩过一次坑，结论已经反转，别再改回去：
     *
     *   · Modifier.padding(bottom = X) 会把 LazyColumn 本身量矮 X 个像素。
     *     那一条区域从此不属于列表 —— 手指落在里面既点不到任何东西，
     *     也拖不动列表。用户的实际感受是「点『最新』到底时一切正常，
     *     但到底后再往下滑一点点就完全点不动」：因为滑到极限后，
     *     手指正好停在列表下方那条不属于列表的死区里。
     *   · contentPadding.bottom 属于**内容**：列表铺满整个可视区，
     *     任何位置的按下与拖拽都能滚动；留白只决定「滚到底时最后一条停在哪」。
     *     滚到底后会露出空白，但那是列表自己的可滚动区域，手指在那儿照样能拖，
     *     不会出现按不动的死区。
     *
     * 所以：留白 -> contentPadding；死区 -> Modifier.padding。二者不可互换。
     */
    val latestExtraGapPx = with(density) { 10.dp.toPx() }

    /** 列表下边界距离屏幕底的总高度：底部浮层 + 额外 3cm 空隙 */
    val listBottomInsetPx = (if (bottomStackPx <= 0) with(density) { 108.dp.toPx() }
    else bottomStackPx.toFloat()) + latestExtraGapPx

    /**
     * 滚到「真正的最新位置」：贴到最后一项，并把它的底部对齐到视口底。
     *
     * 两个调用方：用户点「最新」药丸；以及自动跟随（[autoFollow] 为真时内容增长）。
     * 手指按在列表上（dragging）时一律不滚 —— 用户永远优先，绝不和手指抢。
     *
     * ⚠️ 目标下标必须取 `totalItemsCount - 1`，**不能**用 `state.turns.lastIndex`。
     * 列表里的条目不只有轮次：超过 5 轮时最前面还有一条「历史记录折叠」行。
     * 拿轮次下标当条目下标去 scrollToItem，正好差一位 —— 表现就是
     * 「点最新只弹到倒数第二个」，最后一轮的结论被留在屏幕外。
     */
    suspend fun scrollToLatest(animate: Boolean = false) {
        if (state.turns.isEmpty() || dragging) return
        val target = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
        if (animate) listState.animateScrollToItem(target)
        else listState.scrollToItem(target)
        /*
         * 贴到最后一项只保证它的**顶部**进入视口，长结论的底部可能仍在视口外，
         * 所以再补一段。LazyColumn 已被 Modifier.padding 收缩，
         * viewportEndOffset 就是真实可视底，不需要再减底部浮层高度。
         *
         * 补三轮而不是一轮：贴底后最后一项会展开成完整高度（懒加载测量），
         * 一次 scrollBy 往往只够推到「刚量出来」的那个高度，还剩一截在视口外。
         */
        repeat(3) {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull() ?: return
            val overflow = (last.offset + last.size) - info.viewportEndOffset
            if (overflow <= 0) return
            if (animate) listState.animateScrollBy(overflow.toFloat(), tween(180))
            else listState.scrollBy(overflow.toFloat())
        }
    }

    /*
     * 只负责「是否离开底部」这个状态（决定要不要显示「最新」药丸），
     * 绝不在这里滚动列表。
     *
     * canScrollForward == false 是 Compose 给出的权威「已到末尾」信号，
     * 已经把视口收缩计算在内 —— 所以到底之后不会再误判成"还能滚"。
     */
    androidx.compose.runtime.LaunchedEffect(listState) {
        snapshotFlow {
            !listState.canScrollForward to listState.layoutInfo.totalItemsCount
        }.collect { (atBottom, total) ->
            awayFromBottom = state.turns.isNotEmpty() && !atBottom
            if (atBottom) {
                unreadWhileAway = 0
                lastKnownCount = total
                /*
                 * 用户自己滑回底部 = 重新开始跟随。
                 * 这条同时覆盖「手指拖回去」和「点最新药丸」两种恢复方式，
                 * 不必再单独维护一个开关状态。
                 */
                autoFollow = true
            } else {
                val grew = total - lastKnownCount
                if (grew > 0) {
                    unreadWhileAway += grew
                    lastKnownCount = total
                }
            }
        }
    }

    /**
     * 跟随最新内容：只把最后一项的**底部**贴住视口底，不做整段跳转。
     *
     * 流式回答时每次只补一点点（overflow），所以视觉上是内容自己「长上来」，
     * 不会出现 animateScrollToItem 那种一卡一卡的整屏弹跳；
     * 已经在底部时 overflow ≤ 0，什么都不做，也就不会和手指抢。
     */
    suspend fun followLatest() {
        if (state.turns.isEmpty() || dragging) return
        val lastIndex = state.turns.lastIndex
        val before = listState.layoutInfo
        val lastVisible = before.visibleItemsInfo.lastOrNull()
        // 新的一条刚加进来（用户提问 / 新的插话气泡）：先把它拉进视口
        if (lastVisible == null || lastVisible.index < lastIndex) {
            listState.scrollToItem(lastIndex)
        }
        val info = listState.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return
        val overflow = (last.offset + last.size) - info.viewportEndOffset
        if (overflow > 0) listState.scrollBy(overflow.toFloat())
    }

    /*
     * 自动跟随的驱动（只在 autoFollow 打开时生效）。
     *
     * 监测量取「条目数 + 流式文本长度 + 最后一项的下缘位置」：
     *   · 条目数变 → 新消息进来
     *   · 文本变长 / 最后一项下缘变远 → 正在生成的结论在长高
     * collectLatest + delay(50) 做节流：token 每秒几十个，不合并的话
     * 每个 token 都会触发一次布局级滚动，白烧电还容易抖。
     */
    androidx.compose.runtime.LaunchedEffect(listState, autoFollow) {
        if (!autoFollow) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            Triple(
                info.totalItemsCount,
                state.streamedText.length,
                info.visibleItemsInfo.lastOrNull()?.let { it.offset + it.size },
            )
        }.collectLatest {
            if (dragging || !autoFollow) return@collectLatest
            kotlinx.coroutines.delay(50)
            if (!dragging && autoFollow) followLatest()
        }
    }

    /*
     * 发新消息时重新交给自动跟随：用户刚按了发送，视线就在最新一条上。
     * 只监听条目数增长，所以「翻历史时内容在长」不会把用户拽回底部。
     */
    LaunchedEffect(state.turns.size) {
        if (state.turns.isNotEmpty()) {
            autoFollow = true
            followLatest()
        }
    }

    /* 新一轮开始：重置未读计数 */
    LaunchedEffect(state.working) {
        if (state.working) unreadWhileAway = 0
    }

    /*
     * 「历史记录」是否已展开。
     * 按会话 id 记忆：切到别的对话再回来，不会把用户手动展开的历史又收回去。
     */
    /*
     * 「历史记录」默认**展开**，全部轮次直接铺开。
     *
     * 用户明确要求过：不想每次打开旧对话都要先点一下才能看到前面的内容，
     * 顶部的历史就应该直接展开。
     *
     * 注意这跟侧栏那个「刷新 · 还有 N 条」是两回事：
     * 侧栏控制的是「会话条目」分批列出（怕一次铺几百个会话卡），
     * 这里控制的是「当前这段对话里的轮次」，两者互不影响。
     *
     * 仍保留折叠能力（点那一行可收起），只是初始状态反过来。
     */
    var historyExpanded by remember(state.selectedSessionId) { mutableStateOf(true) }

    Column(
        Modifier
            .fillMaxSize()
            .background(p.bgSecondary.copy(alpha = 0.58f), RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
    ) {
        MobileHeader(state, onMenu = onMenu, onCall = onCall)

        /* breadcrumb */
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(IcFolder, 16.dp, p.iconTertiary)
                Text(
                    // 只显示 world / 0，绝不暴露真实路径
                    cxyra.agent.agent.WorkspaceStore.displayPath(
                        androidx.compose.ui.platform.LocalContext.current,
                        cxyra.agent.agent.AgentConfig.workspace,
                    ),
                    style = Caption1Medium, color = p.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            /*
             * 常用面板直接摆出来：浏览器 / 提交历史 / 工作区文件。
             * 这三个以前藏在右上角「三点」里，点开还要再选一次；现在放在路径条右侧、
             * 工作区文件按钮的左边，一步直达。
             */
            Box(
                Modifier
                    .size(26.dp)
                    .clickable { state.crawlOpen = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(cxyra.agent.ui.IcGlobe2, 16.dp, p.iconSecondary)
            }
            Box(
                Modifier
                    .size(26.dp)
                    .clickable { state.repoMapOpen = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(cxyra.agent.ui.IcGitMerge, 16.dp, p.iconSecondary)
            }
            /* 文件树入口：直接开面板，不必先进菜单 */
            Box(
                Modifier
                    .size(26.dp)
                    .clickable { state.browsePanelOpen = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(cxyra.agent.ui.IcFolderOpen, 16.dp, p.iconSecondary)
            }
            // 更多：展开为图标列表（当前仅「浏览器爬虫进度」）
            Box {
                Box(
                    Modifier
                        .size(26.dp)
                        .clickable { state.extraMenuOpen = !state.extraMenuOpen },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(IcMore, 16.dp, p.iconSecondary)
                }
            }
        }

        /* 「更多」菜单：Popup 浮层，不参与布局 */
        ExtraMenu(state)

        /* messages + floating glass composer: 对话从玻璃后面滚过 */
        Box(Modifier.weight(1f).fillMaxWidth()) {
            /*
             * 关掉这块列表的过度滚动回弹（overscroll stretch）。
             *
             * 这是「点最新到底后再往下滑一点点，就什么都点不动」的另一半原因：
             * 手指在已经到底的列表上再往下拖，会触发系统 overscroll 拉伸，
             * 回弹动画期间表示列表仍处于「滚动进行中」，那一下点击会先被
             * 当成「停止滚动」消费掉 —— 表现为整个对话区短暂点不动、也拖不动。
             *
             * 置为 null 即恢复滚动无回弹：到底就是到底，不会有多余的
             * 拉伸/回弹动画，也就不会吞掉紧接着的点击与拖拽。
             */
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.foundation.LocalOverscrollConfiguration provides null
            ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    /* 背景必须在 layerBackdrop 之后：捕获记录的是链中
                       layerBackdrop 以内的绘制，背景画在后面才能进层，
                       否则层内空白在 premultiplied 模糊里变黑 → 玻璃发灰 */
                    .layerBackdrop(composerBackdrop)
                    .background(p.bgSecondary.copy(alpha = 0.30f))
                    /* 用 padding 收缩视口：列表铺到哪里就能点到哪里，底部不留夹心空白 */
                    .padding(bottom = with(density) { listBottomInsetPx.toDp() }),
                /*
                 * 底部留白用 Modifier.padding 收缩视口，**不要用 contentPadding**。
                 *
                 * 这里踩过两次坑，最终结论：
                 *   · contentPadding.bottom = 浮层高 + 190dp 时，滚到底后最后一条
                 *     离视口底还有约 190dp 的**空白内容区**。那块空白属于列表，
                 *     手指能拖、但底下没有任何控件 → 点不动。
                 *     用户感受就是「点『最新』到底正常，再往下滑一点点就点不动」。
                 *   · Modifier.padding 把列表视口直接抬到输入框上沿：列表铺到哪里
                 *     就点到哪里，最后一条紧贴输入框，中间没有夹心空白。
                 *
                 * 因此：留白交给 Modifier.padding，且额外空隙只留 10dp
                 * （原先是 190dp，那 190dp 正是死区本体）。
                 */
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 10.dp, top = 16.dp,
                    bottom = 0.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom)
            ) {
                /*
                 * 历史记录折叠：一轮 = 一次提问。
                 * 超过 5 轮的对话，只有最近 5 轮直接展示，更早的整体收进「历史记录」，
                 * 必须点一下刷新按钮才铺开——长对话不再一路滚不到底。
                 * 按会话 id 记忆展开状态，切走再回来不会把用户的展开动作重置。
                 */
                val keepRecent = 5
                val foldedCount = (state.turns.size - keepRecent).coerceAtLeast(0)
                val firstShown = if (historyExpanded) 0 else foldedCount
                if (foldedCount > 0) {
                    item(key = "history-fold-$foldedCount") {
                        HistoryFoldRow(
                            count = foldedCount,
                            expanded = historyExpanded,
                            total = state.turns.size,
                        ) { historyExpanded = !historyExpanded }
                    }
                }
                items(
                    count = state.turns.size - firstShown,
                    key = { i -> state.turns[firstShown + i].id },
                ) { offset ->
                    val index = firstShown + offset
                    val turn = state.turns[index]
                    /* 日期分隔器：跨天时在两条消息之间插入 Today / 昨天 / 星期+日期 */
                    val prevAt = state.turns.getOrNull(index - 1)?.at
                    if (prevAt == null || !sameDay(prevAt, turn.at)) {
                        ConversationDivider(
                            variant = DividerVariant.DATE,
                            label = formatDividerDate(turn.at)
                        )
                    }
                    UserBubble(
                        text = turn.prompt,
                        attachments = turn.attachments,
                        pasteBlocks = turn.pasteBlocks,
                        state = state,
                        onResend = { state.resend(index) },
                        onRewind = { state.rewindTo(index) },
                        onEdit = { state.rewindTo(index, edit = true) },
                    )
                    /*
                     * 插队消息**不再在这里统一渲染**。
                     *
                     * 旧代码把所有 steerPrompts 循环铺在提问气泡正下方，完全没用
                     * steerAnchors —— 于是不管用户在执行到哪一步插的话，全都堆在
                     * 回合开头，看起来像「一开口就被顶到最上面」，位置与实际时机脱节。
                     *
                     * 现在按锚点交给过程流：气泡落在「插话发生时已经产生的节点数」
                     * 那个位置之前，与真实发生时机一致。
                     */
                    /*
                     * 压缩分隔：在这一轮内发生过上下文压缩时插一条可展开的标记。
                     *
                     * 位置规则按「这轮是否还在跑」分两种：
                     *   · 正在跑的轮次（isLiveTrace）：压缩发生在请求之前，之后新长出来的
                     *     思考与结论都属于压缩后的内容，所以分隔条必须画在实时区**上方**。
                     *     以前统一画在整块下方，而下面这块是随输出不断长高的，
                     *     分隔条就被越推越低 —— 观感正是「新消息一直在提示上方」。
                     *   · 已经冻结的历史轮次：内容固定不再长高，压在轮末是正确的
                     *     （它表示「这一轮结束时，历史已被压缩」），保持原样。
                     */
                    val isLiveTrace = index == state.turns.lastIndex && state.showSteps
                    if (isLiveTrace) {
                        turn.compactions.forEach { mark -> CompactionDivider(mark) }
                    }
                    if (isLiveTrace) {
                        AssistantBlock(state)
                    } else if (turn.trace.isNotEmpty()) {
                        FrozenTrace(turn)
                        val answer = turn.answerText?.takeIf { it.isNotBlank() }
                        if (answer != null) {
                            AnswerContent(
                                state = null, text = answer, streaming = false,
                                trace = turn.trace, presentedFiles = turn.presentedFiles,
                                genui = turn.genui,
                            )
                        } else {
                            /* 中途被终止（停止/后台被杀/任务被删）：没有结论也要给出说明和底部操作 */
                            Text(
                                appText("本轮已中断，没有生成结论"),
                                style = cxyra.agent.ui.Body2Medium,
                                color = Tok.textTertiary,
                                modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                            )
                        }
                        TurnActions(
                            state = state,
                            text = answer ?: turnSpeechText(turn),
                            turnIndex = index,
                            thought = turn.trace.filter { it.kind == ToolKind.Thought },
                            // 历史轮次早已结束，绝不是「正在思考」
                            thinking = false,
                        )
                    } else if (turn.answerText != null) {
                        AnswerContent(
                            state = null, text = turn.answerText!!, streaming = false,
                            trace = turn.trace, presentedFiles = turn.presentedFiles,
                            genui = turn.genui,
                        )
                        TurnActions(
                            state = state,
                            text = turn.answerText!!,
                            turnIndex = index,
                            thought = turn.trace.filter { it.kind == ToolKind.Thought },
                            thinking = false,
                        )
                    } else {
                        /* 连轨迹都没有的中断轮次：仍然保留底部复制/朗读/分享 */
                        TurnActions(
                            state = state,
                            text = turnSpeechText(turn),
                            turnIndex = index,
                            thought = turn.trace.filter { it.kind == ToolKind.Thought },
                            thinking = false,
                        )
                    }
                    /* 历史轮次：内容不再增长，压缩标记压在轮末（实时轮已在上面画过，这里跳过） */
                    if (!isLiveTrace) {
                        turn.compactions.forEach { mark ->
                            CompactionDivider(mark)
                        }
                    }
                }
            }
            }

            /*
             * ⚠️「思考中」的位置：**聊天框（输入框）左上角**，不是对话区左上角。
             *
             * 这里踩过一次：先前把 ThinkingPill 挂在对话区的 Alignment.TopStart，
             * 结果是贴在整块对话内容的左上角（最上面），离底部输入框很远。
             * 用户要的是紧贴底部那个输入框的左上角，所以那块渲染已经删掉，
             * 现在改在下面的 Column 里把 Composer 包一层 Box，用 overlay 方式
             * 让标签正好压在输入框上沿的左端（见 Composer 外层）。
             */

            /* 「跳到最新」药丸：离开底部时浮在输入框与底部卡片上方 */
            JumpToLatest(
                state = state,
                visible = awayFromBottom && state.turns.isNotEmpty(),
                unread = unreadWhileAway,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        bottom = with(density) { bottomStackPx.toDp() }.let {
                            if (it.value <= 0f) 128.dp else it + 20.dp
                        }
                    )
            ) {
                scope.launch {
                    // 滚到真正的最新位置（本轮结论的底部），而不是停在提问上
                    scrollToLatest()
                    unreadWhileAway = 0
                    lastKnownCount = listState.layoutInfo.totalItemsCount
                }
            }

            /* 新对话空状态：Serf Dashboard 欢迎面板（对话区内部，跟随主面板滑动） */
            if (state.turns.isEmpty() && !state.working) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(560.dp)
                        .padding(top = 8.dp, start = 6.dp, end = 6.dp)
                ) {
                    DashboardWelcome(state, Modifier.fillMaxSize())
                }
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    /* 实测底部浮层总高（含输入框）：列表据此留出底部空间 */
                    .onGloballyPositioned { coords -> bottomStackPx = coords.size.height }
                    .padding(start = 10.dp, end = 10.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                /* 待办进度卡：AI 执行到哪一步哪一步加载，执行完打勾 */
                if (state.todos.isNotEmpty()) {
                    TodoCard(state, state.todos.toList(), working = state.working)
                }
                /* 更改的文件：每条写入/编辑可允许或撤回；可随时关闭，有新改动自动重现 */
                ChangedFilesCard(state, changedFilesOf(state))

                /* 排队消息：运行中输入的可见队列 */
                QueuedMessages(state)
                PendingAttachments(state)

                /*
                 * 「思考中」贴在**输入框自身的左上角**。
                 *
                 * 用户的要求很明确：紧贴聊天框左上角，不是对话区左上角。
                 * 做法：把 Composer 放进一个 Box，标签用 align(TopStart) 压在同一
                 * 坐标系里，再用负 offsetY 把整行往上顶，让它正好骑在输入框上沿、
                 * 左端与输入框内边距对齐 —— 视觉上就是「从输入框左上角长出来」。
                 * 不额外占高度，输入框不会因此下移。
                 */
                val thinkingAtComposer =
                    state.traceNodes.any { it.kind == ToolKind.Thought && it.running } ||
                        (state.working && !state.showAnswer)
                Box(Modifier.fillMaxWidth()) {
                    Composer(state, composerBackdrop)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = thinkingAtComposer,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            /* 顶到输入框上沿外侧：吃掉整行高度再让出一半，骑在边线上 */
                            .offset(y = (-20).dp)
                            .padding(start = 18.dp),
                        enter = androidx.compose.animation.fadeIn(
                            androidx.compose.animation.core.tween(180)
                        ) + androidx.compose.animation.slideInVertically(
                            animationSpec = androidx.compose.animation.core.tween(180),
                            initialOffsetY = { it / 3 },
                        ),
                        exit = androidx.compose.animation.fadeOut(
                            androidx.compose.animation.core.tween(140)
                        ),
                    ) {
                        ThinkingPill(thinking = true)
                    }
                }
                ComposerFooter(state)
            }
        }
    }
}

/**
 * 排队消息队列（版式移植自 deepseek-harness 的 QueueDock）。
 *
 * 与旧版的差别，全部来自参考实现：
 *  · 头部**只报数量**，不再有标题/红角标/关闭按钮；只有一条时连头部都不显示，
 *    行首直接顶一个队列图标；
 *  · 行内是「单行省略正文 + 3 个 28dp 圆形图标按钮（插队/编辑/删除）」，
 *    而不是一排文字药丸；
 *  · 编辑态是内联编辑器 + 保存/取消两个图标按钮；
 *  · 去掉上移/下移/撤销条 —— 参考实现没有排序，队列就是 FIFO。
 */

@Composable
private fun QueuedMessages(state: AppState) {
    val p = Tok
    val items = state.queuedMessages
    if (items.isEmpty()) return

    /* 默认折叠（参考实现 collapsed 初值 true）；多行时才给头部 */
    var collapsed by remember { mutableStateOf(true) }
    var editingId by remember { mutableStateOf<Long?>(null) }
    var editingText by remember { mutableStateOf("") }
    /* 编辑中的行被删掉后要退出编辑态，否则会挂在空气上 */
    LaunchedEffect(items.size, editingId) {
        val id = editingId ?: return@LaunchedEffect
        if (items.none { it.id == id }) {
            editingId = null
            editingText = ""
        }
    }

    val busy = items.any { it.isSending }
    val interactionActive = editingId != null || busy
    val expanded = !collapsed || interactionActive
    val listVisible = items.size == 1 || expanded

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(menuGlassBackground(state, RoundedCornerShape(14.dp)))
            .border(1.dp, p.border, RoundedCornerShape(14.dp))
    ) {
        /* 头部：仅多行时出现 */
        if (items.size > 1) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clickable(enabled = !interactionActive) { collapsed = !collapsed }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(cxyra.agent.ui.IcListCheck, 13.dp, p.iconTertiary)
                Spacer(Modifier.width(10.dp))
                Text(
                    "${items.size} 条排队消息",
                    style = txt(12.5f, 18f, FontWeight.Medium),
                    color = p.textPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                if (!listVisible && busy) {
                    Text("发送中", style = txt(10.5f, 14f), color = p.textTertiary)
                    Spacer(Modifier.width(8.dp))
                }
                Icon(
                    cxyra.agent.ui.IcChevronDown,
                    14.dp,
                    p.iconTertiary,
                    modifier = Modifier.graphicsLayer {
                        rotationZ = if (expanded) 0f else 180f
                    }
                )
            }
        }

        if (listVisible) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                items.forEachIndexed { index, msg ->
                    if (index > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .height(1.dp)
                                .background(p.border.copy(alpha = 0.6f))
                        )
                    }
                    QueueRow(
                        state = state,
                        msg = msg,
                        single = items.size == 1,
                        editing = editingId == msg.id,
                        editingText = editingText,
                        busy = busy,
                        onEditingText = { editingText = it },
                        onStartEdit = {
                            editingId = msg.id
                            editingText = msg.text
                        },
                        onSaveEdit = {
                            state.updateQueuedText(msg.id, editingText)
                            editingId = null
                            editingText = ""
                        },
                        onCancelEdit = {
                            editingId = null
                            editingText = ""
                        },
                    )
                }
            }
        }
    }
}

/**
 * 队列里的一行。
 *
 * 布局照参考实现：`[队列图标?] [正文/编辑器] [动作按钮…]`，
 * 动作按钮是 28dp 圆形、无背景，只有 hover/press 时才显底色。
 */
@Composable
private fun QueueRow(
    state: AppState,
    msg: AppState.QueuedMsg,
    single: Boolean,
    editing: Boolean,
    editingText: String,
    busy: Boolean,
    onEditingText: (String) -> Unit,
    onStartEdit: () -> Unit,
    onSaveEdit: () -> Unit,
    onCancelEdit: () -> Unit,
) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .padding(start = 12.dp, end = 5.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        /* 单行时没有头部，行首自己带一个队列图标 */
        if (single) {
            Icon(cxyra.agent.ui.IcListCheck, 13.dp, p.iconTertiary)
            Spacer(Modifier.width(10.dp))
        }

        if (editing) {
            BasicTextField(
                value = editingText,
                onValueChange = onEditingText,
                textStyle = txt(11.5f, 16f).copy(color = p.textPrimary),
                cursorBrush = SolidColor(Accent500),
                modifier = Modifier.weight(1f),
                maxLines = 3,
            )
            Spacer(Modifier.width(6.dp))
            QueueIconButton(
                icon = cxyra.agent.ui.IcCheckL,
                tint = Accent500,
                enabled = !busy && editingText.isNotBlank(),
                onClick = onSaveEdit,
            )
            QueueIconButton(
                icon = cxyra.agent.ui.IcCloseX,
                tint = p.iconTertiary,
                enabled = !busy,
                onClick = onCancelEdit,
            )
        } else {
            Text(
                msg.text,
                style = txt(11.5f, 16f),
                color = if (msg.isFailed) p.textTertiary else p.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))

            if (msg.isSending) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.4.dp,
                    color = Accent500,
                )
                Spacer(Modifier.width(6.dp))
            }

            /* 插队：只有 AI 正在跑的时候才有意义（参考实现 disabled={!running}） */
            QueueIconButton(
                icon = cxyra.agent.ui.IcArrowUp,
                tint = if (state.working) Accent500 else p.iconQuaternary,
                enabled = !busy && state.working,
                onClick = { state.injectQueued(msg.id) },
            )
            QueueIconButton(
                icon = cxyra.agent.ui.IcPenLine,
                tint = p.iconTertiary,
                enabled = !busy && !msg.isSending,
                onClick = onStartEdit,
            )
            QueueIconButton(
                icon = cxyra.agent.ui.IcTrash,
                tint = p.iconTertiary,
                enabled = !busy,
                onClick = { state.removeQueued(msg.id) },
            )
        }
    }
}

/** 28dp 圆形图标按钮：无边框无底色，参考实现的 `.action`。 */
@Composable
private fun QueueIconButton(
    icon: ImageVector,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .then(if (enabled) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, 14.dp, if (enabled) tint else tint.copy(alpha = 0.45f))
    }
}

/**
 * 「跳到最新」药丸（按 chatcn scroll-to-bottom 规格）：
 * 离开底部时出现；有未读内容时显示数量；点击回到最新并恢复自动跟随。
 */
@Composable
private fun JumpToLatest(
    state: AppState,
    visible: Boolean,
    unread: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(150)) + androidx.compose.animation.slideInVertically(
            initialOffsetY = { 4 }, animationSpec = tween(150)
        ),
        exit = fadeOut(tween(110)),
    ) {
        Row(
            Modifier
                .height(30.dp)
                .clip(RoundedCornerShape(999.dp))
                .then(menuGlassBackground(state, RoundedCornerShape(999.dp)))
                .border(1.dp, p.border, RoundedCornerShape(999.dp))
                .clickable { onClick() }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(IcChevronDown, 13.dp, p.iconSecondary)
            Text(
                if (unread > 0)
                    (if (en) "$unread new" else "$unread 条新消息")
                else (if (en) "Latest" else "最新"),
                style = txt(11f, 15f, FontWeight.Medium),
                color = p.textSecondary,
                maxLines = 1
            )
        }
    }
}

/** 上下文压缩分隔条：中性细线 + 可展开的摘要说明（与日期分隔器同族样式）。 */
@Composable
private fun CompactionDivider(mark: CompactionMark) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    var open by remember(mark) { mutableStateOf(false) }
    val saved = (mark.before - mark.after).coerceAtLeast(0)
    val label = when {
        mark.running -> if (en) "Compacting context…" else "正在压缩上下文…"
        else -> buildString {
            append(if (en) "Context compacted" else "上下文已压缩")
            if (saved > 0) append(if (en) " · $saved tokens saved" else " · 约节省 $saved token")
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { open = !open }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f).height(1.dp).background(p.border))
            Row(
                Modifier.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (mark.running) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(10.dp),
                        strokeWidth = 1.4.dp,
                        color = p.textTertiary
                    )
                } else {
                    Icon(cxyra.agent.ui.IcArchive, 11.dp, p.textTertiary)
                }
                Text(
                    label,
                    style = txt(10f, 14f, FontWeight.Medium),
                    color = p.textTertiary,
                    maxLines = 1
                )
                if (!mark.running) {
                    Icon(
                        IcChevronDown, 11.dp, p.textTertiary,
                        modifier = Modifier.rotate(if (open) 180f else 0f)
                    )
                }
            }
            Box(Modifier.weight(1f).height(1.dp).background(p.border))
        }
        if (open) {
            Text(
                if (en)
                    "Earlier messages were folded into a checkpoint. Before ${mark.before} tokens, after ${mark.after} tokens."
                else
                    "较早的消息已折叠为 checkpoint：压缩前 ${mark.before} token，压缩后 ${mark.after} token。",
                style = txt(10f, 14f),
                color = p.textTertiary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp)
            )
        }
    }
}

/** 从当前轮 trace 汇总出「更改的文件」列表（写/编辑节点，含 +/− 计数）。 */
private fun changedFilesOf(state: AppState): List<ChangedFile> {
    val out = LinkedHashMap<String, ChangedFile>()
    state.traceNodes.forEach { n ->
        val f = n.file ?: return@forEach
        if (n.kind != ToolKind.Write && n.kind != ToolKind.Edit) return@forEach
        // 用户已撤回该文件：不再算作本轮变更
        if (f in FileChanges.revertedPaths) return@forEach
        val add = n.add ?: 0
        val del = n.del ?: 0
        val existing = out[f]
        val status = when {
            n.kind == ToolKind.Write && existing == null && del == 0 && add > 0 -> FileStatus.MODIFIED
            else -> FileStatus.MODIFIED
        }
        out[f] = ChangedFile(
            path = f,
            status = status,
            additions = (existing?.additions ?: 0) + add,
            deletions = (existing?.deletions ?: 0) + del,
        )
    }
    return out.values.toList()
}

private fun sameDay(a: Long, b: Long): Boolean {
    val zone = java.util.TimeZone.getTimeZone(cxyra.agent.agent.AgentConfig.timeZoneId)
    val ca = java.util.Calendar.getInstance(zone).apply { timeInMillis = a }
    val cb = java.util.Calendar.getInstance(zone).apply { timeInMillis = b }
    return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR) &&
        ca.get(java.util.Calendar.DAY_OF_YEAR) == cb.get(java.util.Calendar.DAY_OF_YEAR)
}

/* ============================== header ================================== */

@Composable
private fun MobileHeader(state: AppState, onMenu: () -> Unit, onCall: () -> Unit) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(start = 12.dp, end = 12.dp, top = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        /*
         * 这个 Row 必须带 weight(1f)。
         *
         * 踩过的坑：原来它没有权重，标题 Text 用的是 weight(1f, fill = false) ——
         * 那只是让标题自己不占满剩余空间，**管不住整行**。
         * 标题一长，这行就被撑到超出父宽，右边的通话按钮直接被挤出屏幕外，
         * 用户看到的就是「标题长了之后右上角按钮没了」。
         *
         * 给整行 weight(1f)：它的可用宽度被固定为「父宽 − 通话按钮宽」，
         * 标题再长也只会在行内被 Ellipsis 截断，绝不会挤走按钮。
         */
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircleIconButton(IcMenu, "打开导航", onMenu)
            Text(
                state.sessionTitle.ifBlank { appText("新对话") },
                style = HeadlineMedium,
                color = p.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                /* fill = true：标题吃掉行内剩余宽度，超长即省略号 */
                modifier = Modifier.padding(horizontal = 4.dp).weight(1f)
            )
        }
        /*
         * 通话按钮固定尺寸、不参与权重分配。
         * 加 spacing 与左侧留一点距离，标题省略号不会贴到按钮上。
         */
        Spacer(Modifier.width(4.dp))
        CircleIconButton(IcPhone, "通话", onCall)
    }
}

@Composable
fun CircleIconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val p = Tok
    var pressed by remember { mutableStateOf(false) }
    /* 静态玻璃表面：不采样字形动画背景，避免按钮里透出数字/暗块 */
    val surface = if (p.isDark) p.bgPrimary.copy(alpha = if (pressed) 0.66f else 0.55f)
    else Color.White.copy(alpha = if (pressed) 0.66f else 0.58f)
    Box(
        Modifier
            .size(36.dp)
            .shadow(
                1.dp, CircleShape, clip = false,
                ambientColor = Color(0x14000000), spotColor = Color(0x14000000)
            )
            .clip(CircleShape)
            .background(surface)
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (p.isDark) 0.10f else 0.35f),
                    0.55f to Color.Transparent
                )
            )
            .border(1.dp, if (pressed) p.bgQuaternary else p.border, CircleShape)
            .clickable(
                interactionSource = null,
                indication = null
            ) { pressed = false; onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, 20.dp, p.iconPrimary)
    }
}

/** 「更多」图标列表：逐项动画展开；当前只有浏览器爬虫进度一项。 */
@Composable
private fun ExtraMenu(state: AppState) {
    val p = Tok
    if (!state.extraMenuOpen) return
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    val scope = rememberCoroutineScope()

    // Popup 浮层：不参与聊天页布局；液态玻璃背景
    androidx.compose.ui.window.Popup(
        alignment = Alignment.TopEnd,
        offset = androidx.compose.ui.unit.IntOffset(0, 0),
        onDismissRequest = { state.extraMenuOpen = false },
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val appear = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            appear.animateTo(1f, tween(180, easing = Ease.Out))
        }
        Column(
            Modifier
                // 紧贴三点按钮下方（sideOffset 6dp + 按钮高度）
                .padding(top = 34.dp, end = 8.dp)
                .width(214.dp)
                .graphicsLayer {
                    // 从触发器方向放大 0.96 → 1，并向上 4dp 位移
                    alpha = appear.value
                    scaleX = 0.96f + 0.04f * appear.value
                    scaleY = 0.96f + 0.04f * appear.value
                    translationY = -(4f * (1f - appear.value)) * density.density
                    transformOrigin = TransformOrigin(1f, 0f)
                }
                .shadow(
                    14.dp, RoundedCornerShape(12.dp), clip = false,
                    ambientColor = Color(0x1A000000), spotColor = Color(0x12000000)
                )
                .clip(RoundedCornerShape(12.dp))
                .then(menuGlassBackground(state, RoundedCornerShape(12.dp)))
                .border(1.dp, p.border, RoundedCornerShape(12.dp))
                .padding(vertical = 4.dp)
        ) {
            /*
             * 只剩「导出对话」：浏览器 / 提交历史已经移到路径条右侧直接点，
             * 新对话用左上角/侧栏入口即可，这里不再重复列。
             */
            Text(
                if (en) "Session" else "当前会话",
                style = txt(10f, 14f),
                color = p.textTertiary,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 3.dp)
            )
            MenuRow(
                icon = cxyra.agent.ui.IcDownload,
                label = if (en) "Export chat" else "导出对话",
                shortcut = "E",
                hint = if (en) "Markdown for any AI" else "Markdown，供任意 AI 读取",
            ) {
                state.extraMenuOpen = false
                state.exportConversation()
            }
        }
    }
}

/** 菜单项：图标在首、快捷键在尾，两端对齐；禁用项变灰不可点。 */
@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    shortcut: String?,
    hint: String?,
    disabled: Boolean = false,
    onClick: () -> Unit,
) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = !disabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, 15.dp, if (disabled) p.textTertiary else p.iconSecondary)
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = txt(12f, 17f, FontWeight.Medium),
                color = if (disabled) p.textTertiary else p.textPrimary,
                maxLines = 1
            )
            if (hint != null) {
                Text(
                    hint,
                    style = txt(9.5f, 13f),
                    color = p.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (shortcut != null) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(p.bgTertiary)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    shortcut,
                    style = txt(9f, 12f, mono = true),
                    color = p.textTertiary
                )
            }
        }
    }
}

/** 全宽发丝分隔线。 */
@Composable
private fun MenuSeparatorLine() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Tok.border.copy(alpha = 0.7f))
    )
}

@Composable
private fun UserBubble(
    text: String,
    attachments: List<Attachment> = emptyList(),
    pasteBlocks: List<String> = emptyList(),
    /** 本轮的实时状态：撤回/重发结束后用它复位确认行（见下方 rewindSignal）。 */
    state: AppState? = null,
    onResend: () -> Unit = {},
    onRewind: () -> Unit = {},
    onEdit: () -> Unit = {},
    /** 本轮执行中插队注入的提问：角上标一下，和普通提问区分开。 */
    steer: Boolean = false,
) {
    val p = Tok
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(500, easing = Ease.Message)) }
    val v = a.value
    val shape = RoundedCornerShape(16.dp)

    /*
     * 二次确认：null = 未展开操作菜单；非 null = 已点了某个图标，等用户确认。
     * 撤回/重发会真的回滚工作区文件，误触代价极大，所以一律先确认。
     */
    var pendingAction by remember { mutableStateOf<ConfirmAction?>(null) }
    var busy by remember { mutableStateOf(false) }
    val confirming = pendingAction != null

    /*
     * 回滚结束后把确认行收回。
     *
     * 撤回会让整轮从列表里消失（本组件随之销毁），但重发/修改会**保留**这一轮：
     * 气泡还留在原地，busy/confirming 是本地 remember 状态，不会自己复位 ——
     * 用户看到的就是三个确认键一直转圈，直到 12 秒超时才收。
     * 现在监听 rewindTick（rewindCore 真正跑完才自增），一到就把确认行收掉。
     */
    val rewindTick = state?.rewindTick ?: 0
    LaunchedEffect(rewindTick) {
        if (busy || pendingAction != null) {
            busy = false
            pendingAction = null
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxBubble = maxWidth * 0.5f + 6.dp
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .widthIn(max = maxBubble)
                        .graphicsAlpha(v)
                        .graphicsBlur((1f - v) * 6f)
                        .offset(y = ((1f - v) * 6f).dp)
                        .shadow(
                            1.dp, shape, clip = false,
                            ambientColor = Color(0x0D000000), spotColor = Color(0x0D000000)
                        )
                        .clip(shape)
                        .then(userBubbleGlass(shape))
                        .border(
                            1.dp,
                            if (p.isDark) Color.White.copy(alpha = 0.14f)
                            else Color.White.copy(alpha = 0.55f),
                            shape
                        )
                        .padding(horizontal = 12.dp, vertical = 11.dp)
                ) {
                    /* 顶部镜面高光：贴在玻璃表面，文字在其上 */
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = if (p.isDark) 0.10f else 0.32f),
                                    0.6f to Color.Transparent
                                ),
                                shape
                            )
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (steer) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Accent500.copy(alpha = 0.14f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        "插队",
                                        style = txt(9f, 12f, FontWeight.Medium),
                                        color = Accent500,
                                    )
                                }
                            }
                        }
                        BubbleAttachments(attachments)
                        when {
                            text.isEmpty() -> Unit
                            // 有粘贴块：按块切分，只折叠粘贴段，自己的话照常显示
                            pasteBlocks.isNotEmpty() -> BubbleSegments(
                                PastedText.segments(text, pasteBlocks)
                            )
                            else -> Text(text, style = BodyRegular, color = p.textPrimary)
                        }
                    }
                }
            }
            // 消息操作：纯图标，无底色/边框；顺序 = 重新发送 · 撤回 · 修改
            // 点击后**不立刻执行**：先原位弹出「确定 / 取消」，避免误触把整轮对话和
            // 工作区文件一起回滚（撤回是不可撤销的破坏性操作）。
            Row(
                Modifier.padding(top = 4.dp, end = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BubbleActionIcon(IcRefresh, enabled = !confirming) {
                    pendingAction = ConfirmAction.RESEND
                }
                BubbleActionIcon(IcUndo, enabled = !confirming) {
                    pendingAction = ConfirmAction.REWIND
                }
                BubbleActionIcon(IcPenLine, enabled = !confirming) {
                    pendingAction = ConfirmAction.EDIT
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = confirming,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(120)),
            ) {
                ConfirmActionsRow(
                    running = busy,
                    onConfirm = {
                        val act = pendingAction ?: return@ConfirmActionsRow
                        // 先进入「处理中」：图标转圈，行留在原地，等回滚真正跑完
                        busy = true
                        when (act) {
                            ConfirmAction.RESEND -> onResend()
                            ConfirmAction.REWIND -> onRewind()
                            ConfirmAction.EDIT -> onEdit()
                        }
                    },
                    onCancel = { pendingAction = null },
                )
            }
        }
    }
}

/** 待确认的操作类型。 */
private enum class ConfirmAction { RESEND, REWIND, EDIT }

/**
 * 「历史记录」折叠条。
 *
 * 一个对话超过 5 个提问后，更早的轮次整体收进这里，默认不渲染。
 * 点击刷新图标才真正铺开（不是一开始就全部加载再隐藏），
 * 长对话因此不会一打开就把几十轮的消息全部实例化。
 */
@Composable
private fun HistoryFoldRow(
    count: Int,
    expanded: Boolean,
    total: Int,
    onToggle: () -> Unit,
) {
    val p = Tok
    val detail = if (expanded) "点刷新收起，只看最近 5 条" else "点刷新展开最早的 $count 条"
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.bgPrimary.copy(alpha = 0.35f))
            .border(1.dp, p.border.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .clickable { onToggle() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(IcClock, 14.dp, p.iconSecondary)
        Column(Modifier.weight(1f)) {
            Text(
                if (expanded) "历史记录已展开" else "历史记录（$count）",
                style = Caption1Medium,
                color = p.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "$detail · 共 $total 轮",
                style = cxyra.agent.ui.Caption2Medium,
                color = p.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        /* 刷新图标：点击才加载历史；展开后旋转 180° 提示「再点收起」 */
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable { onToggle() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                IcRefresh, 14.dp, p.iconSecondary,
                modifier = Modifier.rotate(if (expanded) 180f else 0f),
            )
        }
    }
}

/**
 * 原位展开的「确定 / 取消」图标行。
 *
 * 样式与左边的重发/撤回/编辑图标**完全一致**：20dp 命中区、13dp 图标、无底色无边框，
 * 只是确定用红色（撤回/重发/修改都会回滚对话与工作区文件，属于破坏性操作），
 * 取消用中性的 iconTertiary。确认之后确定图标原地转圈，直到回滚结束。
 */
@Composable
private fun ConfirmActionsRow(
    running: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val p = Tok
    Row(
        Modifier.padding(top = 2.dp, end = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        /* 确定：红色。处理中变成转圈的刷新图标（与右侧重发图标同款）。 */
        Box(
            Modifier
                .size(20.dp)
                .clickable(enabled = !running) { onConfirm() },
            contentAlignment = Alignment.Center,
        ) {
            if (running) {
                val spin = rememberInfiniteTransition(label = "confirmSpin")
                val ang by spin.animateFloat(
                    initialValue = 0f, targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
                    label = "confirmSpinAngle",
                )
                Icon(IcRefresh, 13.dp, Color(0xFFE5484D), modifier = Modifier.rotate(ang))
            } else {
                Icon(IcCheck, 13.dp, Color(0xFFE5484D))
            }
        }
        /* 取消：中性色，同样是纯图标 */
        Box(
            Modifier
                .size(20.dp)
                .clickable(enabled = !running) { onCancel() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(IcCloseX, 13.dp, p.iconTertiary)
        }
    }
}

@Composable
private fun BubbleActionIcon(icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .size(20.dp)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, 13.dp, if (enabled) p.iconTertiary else p.iconTertiary.copy(alpha = 0.35f))
    }
}

@Composable
/** 历史轮次：冻结的思考展开（仅展示）+ 结论。 */
private fun FrozenTrace(turn: ChatTurn) {
    val answersMap = androidx.compose.runtime.remember(turn.id) {
        androidx.compose.runtime.mutableStateMapOf<Int, String>()
    }
    val rowOpen = androidx.compose.runtime.remember(turn.id) {
        androidx.compose.runtime.mutableStateMapOf<Int, Boolean>()
    }
    /* 外层折叠门：本地状态驱动，点击头部即可展开/收起 */
    var expanded by androidx.compose.runtime.remember(turn.id) {
        androidx.compose.runtime.mutableStateOf(turn.traceExpanded)
    }
    /*
     * 插话按锚点归位：anchor = 插话发生时已产生的节点数，值是该位置上的插话文本。
     * 文本与锚点两个列表一一对应；锚点缺失（老会话）时退回 0，至少不丢气泡。
     */
    val steerMap = androidx.compose.runtime.remember(turn.id, turn.steerPrompts.size) {
        val m = LinkedHashMap<Int, MutableList<String>>()
        turn.steerPrompts.forEachIndexed { i, s ->
            val a = turn.steerAnchors.getOrNull(i) ?: 0
            m.getOrPut(a) { mutableListOf() }.add(s)
        }
        m
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AgentTrace(
            nodes = turn.trace,
            revealed = turn.trace.size,
            working = false,
            seconds = 0,
            expanded = expanded,
            onToggle = { expanded = !expanded; turn.traceExpanded = expanded },
            imageDone = false,
            answers = answersMap,
            rowOpen = rowOpen,
            progress = androidx.compose.runtime.remember(turn.id) {
                androidx.compose.runtime.mutableStateMapOf<Int, Int>()
            },
            onBrowseExpand = {},
            onRowToggle = { index, open -> rowOpen[index] = open },
            onInteract = {},
            onChoose = { index, value ->
                if (value == "__clear__") answersMap.remove(index)
                else answersMap[index] = value
            },
            /* 插队气泡落回它真实发生的步骤位置 */
            steerBubbles = steerMap,
            steerBubble = { txt -> UserBubble(text = txt, steer = true) },
        )
    }
}

@Composable
private fun AssistantBlock(state: AppState) {
    val p = Tok
    /* 本轮实时插话：锚点同样按「已产生节点数」归位 */
    val liveTurn = state.turns.lastOrNull()
    val liveSteer = androidx.compose.runtime.remember(
        liveTurn?.id, liveTurn?.steerPrompts?.size
    ) {
        val m = LinkedHashMap<Int, MutableList<String>>()
        liveTurn?.steerPrompts?.forEachIndexed { i, s ->
            val a = liveTurn.steerAnchors.getOrNull(i) ?: 0
            m.getOrPut(a) { mutableListOf() }.add(s)
        }
        m
    }
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.showSteps) {
            AgentTrace(
                nodes = state.traceNodes,
                revealed = state.traceRevealed,
                working = state.working && !state.showAnswer,
                seconds = state.thinkingSeconds,
                expanded = state.traceExpanded,
                onToggle = { state.traceExpanded = !state.traceExpanded },
                imageDone = state.imageDone,
                answers = state.answers,
                rowOpen = state.rowOpen,
                progress = state.nodeProgress,
                onBrowseExpand = { },   // 浏览器细节改由「爬虫进度」面板展示
                onRowToggle = { index, open -> state.rowOpen[index] = open },
                onInteract = { state.traceTick++ },
                steerBubbles = liveSteer,
                steerBubble = { txt -> UserBubble(text = txt, steer = true) },
                onChoose = { index, value ->
                    if (value == "__clear__") {
                        state.answers.remove(index)
                    } else if (value.startsWith("【界面交互】")) {
                        /*
                         * Generative UI 的交互要真正回到模型手里，才能继续下一步。
                         * 只塞进 answers 的话界面能显示出「已提交」，但 AI 那边什么
                         * 都不知道，等于白点。这里直接作为一话发出去。
                         */
                        state.answers[index] = value
                        state.send(value)
                    } else {
                        state.answers[index] = value
                        if (value == "Allow") state.notify(appText("已批准"), appText("继续执行写入与构建"), "success")
                        if (value == "Deny") state.notify(appText("已拒绝"), appText("本轮任务已停止"), "warn")
                    }
                },
                /* 插队提问由对话层渲染成用户气泡，不再混进过程流 */
            )
        }
        state.lastError?.let { kind ->
            MessageErrorBlock(
                kind = kind,
                details = state.lastErrorDetails,
                retryAt = state.lastErrorRetryAt,
                onRetry = {
                    state.lastError = null
                    state.resend(state.turns.lastIndex.coerceAtLeast(0))
                },
                onSwitchModel = {
                    state.lastError = null
                    state.modelMenuOpen = true
                },
                onNewChat = {
                    state.lastError = null
                    state.agent?.newChat()
                },
                onEdit = {
                    state.lastError = null
                    state.rewindTo(state.turns.lastIndex.coerceAtLeast(0), edit = true)
                },
            )
        }
        if (state.cancelled) {
            Text(
                appText("已取消 · 审批未通过，后续任务没有执行"),
                style = BodyRegular,
                color = p.textTertiary
            )
        } else if (state.showAnswer) {
            AnswerContent(
                state = state,
                text = state.streamedText,
                streaming = state.streaming,
                /* 实时轮次的分析图同样走结论区：图和正文一起长出来 */
                genui = state.turnGenUi.map { it.second },
            )
        } else if (state.retryAttempt > 0) {
            /*
             * 重试退避中：请求马上会重发，这绝不是「已中断」。
             * 以前这里只看 working，退避那几秒 working 已被 onTurnEnd 之外
             * 的路径置 false，于是底部先闪一条「本轮已中断」，随后又长出正文。
             */
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    appText("连接中断，正在重试（第 ${state.retryAttempt} 次）…"),
                    style = cxyra.agent.ui.Body2Medium,
                    color = p.textTertiary,
                    modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                )
            }
        } else if (!state.working && !state.turnInFlight && !state.streaming &&
            state.streamedText.isBlank() && state.traceNodes.none { it.running }
        ) {
            /*
             * 只有「确实什么都不在跑」才说中断。
             *
             * 踩过的坑：原来只判 !working && !turnInFlight。但 working 由引擎的
             * onTurnEnd 提前置 false，而紧接着 onTextDelta 还在往界面上推正文 ——
             * 那几百毫秒里界面就在正常出字，底部却先闪一条「本轮已中断」。
             * 用户看到的就是「AI 明明在回复，却说已停止运行」。
             *
             * 现在把「正在流式出字 / 已有正文 / 还有节点在跑」也算作运行中，
             * 只要有一项成立就不显示中断提示。
             */
            Text(
                appText("本轮已中断，没有生成结论"),
                style = cxyra.agent.ui.Body2Medium,
                color = p.textTertiary,
                modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
            )
            TurnActions(state, text = state.streamedText)
        }
    }
}

/** 中断的轮次没有结论：复制/朗读回退到最后一个「小结」，都没有就留空（按钮仍可见）。 */
private fun turnSpeechText(turn: ChatTurn): String =
    turn.answerText?.takeIf { it.isNotBlank() }
        ?: turn.trace.lastOrNull { it.kind == ToolKind.Say && it.sentences.isNotEmpty() }
            ?.sentences?.joinToString("\n").orEmpty()

@Composable
private fun ImageScenario(state: AppState) {
    val p = Tok
    val enter = androidx.compose.animation.core.Animatable(0f)
    androidx.compose.runtime.LaunchedEffect(Unit) {
        enter.animateTo(1f, tween(380, easing = Ease.Out))
    }
    val e = enter.value
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsAlpha(e)
            .graphicsBlur((1f - e) * 7f)
            .offset(y = (8f * (1f - e)).dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ImageGenCard(
            prompt = state.imagePrompt,
            done = state.imageDone
        )
        if (state.imageDone) {
            Text(
                appText("已按 1024 × 1024 生成，可以继续修改描述或让我换一种风格。"),
                style = BodyRegular,
                color = p.textPrimary
            )
            CitationsBlock(
                text = "",
                sources = emptyList(),
                artifacts = listOf(
                    Artifact("preview-1024.png", ArtifactKind.Image, "PNG · 1024 × 1024"),
                ),
                showInline = false
            )
            TurnActions(state, text = state.streamedText)
        }
    }
}


/* ============================== steps =================================== */

@Composable
private fun StepList(state: AppState) {
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(420, easing = Ease.Out)) }
    val e = enter.value

    Column(
        Modifier
            .fillMaxWidth()
            .graphicsAlpha(e)
            .graphicsBlur((1f - e) * 8f)
            .offset(y = (-12f * (1f - e)).dp)
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Demo.steps.forEachIndexed { index, label ->
            val complete = index < state.stepIndex
            val active = index == state.stepIndex
            StepRow(
                label = label,
                complete = complete,
                active = active,
                index = index
            )
        }
    }
}

@Composable
private fun StepRow(label: String, complete: Boolean, active: Boolean, index: Int) {
    val p = Tok

    // entrance: opacity 0→1, y -4→0, blur 6→0, 450ms with .65 + .16*i delay
    var started by remember { mutableStateOf(false) }
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay((650 + 160 * index).toLong())
        started = true
        anim.animateTo(1f, tween(450, easing = Ease.Out))
    }
    val a = anim.value

    Box(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .graphicsAlpha(a)
            .graphicsBlur((1f - a) * 6f)
            .offset(y = (-4f * (1f - a)).dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .then(
                    if (active) Modifier
                        .border(1.dp, p.border, CircleShape)
                        .padding(start = 9.dp, end = 13.dp)
                    else Modifier.padding(horizontal = 4.dp)
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
                when {
                    complete -> Icon(IcCheck, 14.dp, GreenCheck)
                    active -> SpinnerArc()
                    else -> Box(
                        Modifier
                            .size(10.dp)
                            .border(1.5.dp, p.bgQuaternary, CircleShape)
                    )
                }
            }
            if (active) {
                ShimmerText(
                    text = label,
                    style = BodyMedium,
                    baseColor = p.textPrimary,
                    modifier = Modifier.weight(1f, fill = false)
                )
            } else {
                Text(
                    label,
                    style = BodyMedium,
                    color = if (complete) p.textSecondary else p.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SpinnerArc() {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "angle"
    )
    androidx.compose.foundation.Canvas(Modifier.size(14.dp)) {
        val sw = 1.6.dp.toPx()
        drawArc(
            color = Accent500.copy(alpha = 0.25f),
            startAngle = 0f, sweepAngle = 360f, useCenter = false,
            style = Stroke(width = sw)
        )
        drawArc(
            color = Accent500,
            startAngle = angle, sweepAngle = 100f, useCenter = false,
            style = Stroke(width = sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        )
    }
}

@Composable
private fun ShimmerText(text: String, style: TextStyle, baseColor: Color, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "x"
    )
    val brush = Brush.linearGradient(
        colors = listOf(baseColor.copy(alpha = 0.45f), baseColor, baseColor.copy(alpha = 0.45f)),
        start = Offset(x * 900f - 300f, 0f),
        end = Offset(x * 900f, 0f)
    )
    Text(
        text = text,
        style = style.copy(brush = brush),
        color = baseColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/* ============================== answer ================================== */

@Composable
private fun AnswerContent(
    state: AppState?, text: String, streaming: Boolean,
    trace: List<TraceNode> = state?.traceNodes ?: emptyList(),
    presentedFiles: List<String> = state?.presentedFiles ?: emptyList(),
    /** 本轮结论里的分析图/流程图规格（render_ui 产出）。图在结论里，不在过程流里。 */
    genui: List<String> = emptyList(),
) {
    val p = Tok
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(380, easing = Ease.Out)) }
    val e = enter.value

    Column(
        Modifier
            .fillMaxWidth()
            .graphicsAlpha(e)
            .graphicsBlur((1f - e) * 7f)
            .offset(y = (8f * (1f - e)).dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        /* 分析图/流程图放在结论最前面：先看图，再读文字 */
        genui.forEach { spec ->
            GenUIPanel(
                specText = spec,
                streaming = false,
                onAction = { msg -> state?.send(msg) },
            )
        }
        if (streaming) {
            FormattedAnswer(
                text + "\u258D",
                base = BodyRegular,
                color = if (p.isDark) p.textSecondary else p.textPrimary
            )
        } else {
            /* 来源/产物按需显示：只有引擎真的产生了搜索来源或文件产物才渲染 */
            val liveSources = trace
                .flatMap { n -> n.sources }
                .filter { (_, url) -> url.startsWith("http") }
                .distinctBy { (_, url) -> url }
                .take(8)
                .map { (title, url) ->
                    val domain = url.substringAfter("//").substringBefore('/').ifBlank { title }
                    Source(title.take(1).uppercase().ifBlank { domain.take(1) }, domain, title, url)
                }
            val liveArtifacts = buildList<Artifact> {
                trace.forEach { n ->
                    val shot = n.imagePath ?: return@forEach
                    val name = shot.substringAfterLast('/').ifBlank { shot }
                    if (none { it.name == name }) {
                        add(Artifact(name, ArtifactKind.Image, n.imageMeta ?: appText("PNG · 网页截图"), path = shot))
                    }
                }
                trace
                    .filter { it.file != null && (it.kind == ToolKind.Write || it.kind == ToolKind.Edit) }
                    ?.forEach { n ->
                        val ext = n.file!!.substringAfterLast('.', "").lowercase()
                        val kind = when (ext) {
                            "css", "scss", "less" -> ArtifactKind.Styles
                            "png", "jpg", "jpeg", "webp", "gif" -> ArtifactKind.Image
                            "zip", "tar", "gz" -> ArtifactKind.Archive
                            else -> ArtifactKind.Code
                        }
                        val meta = if (n.add != null || n.del != null)
                            "${ext.uppercase().ifBlank { "FILE" }} · +${n.add ?: 0} −${n.del ?: 0}"
                        else "${ext.uppercase().ifBlank { "FILE" }} · ${appText("已更新")}"
                        add(Artifact(n.file!!, kind, meta, n.add, n.del, n.file))
                    }
                presentedFiles.forEach { path ->
                    val name = path.substringAfterLast('/').ifBlank { path }
                    if (none { it.name == name }) {
                        val ext = name.substringAfterLast('.', "").lowercase()
                        val kind = when (ext) {
                            "css", "scss", "less" -> ArtifactKind.Styles
                            "png", "jpg", "jpeg", "webp", "gif" -> ArtifactKind.Image
                            "zip", "tar", "gz" -> ArtifactKind.Archive
                            else -> ArtifactKind.Code
                        }
                        add(Artifact(name, kind, "${ext.uppercase().ifBlank { "FILE" }} · ${appText("交付物")}", path = path))
                    }
                }
                trace.forEach { n ->
                    n.deliverable?.let { path ->
                        val name = path.substringAfterLast('/')
                        if (name.isNotBlank() && none { it.name == name }) {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            val kind = when (ext) {
                                "css", "scss", "less" -> ArtifactKind.Styles
                                "png", "jpg", "jpeg", "webp", "gif" -> ArtifactKind.Image
                                "zip", "tar", "gz" -> ArtifactKind.Archive
                                else -> ArtifactKind.Code
                            }
                            add(Artifact(name, kind, "${ext.uppercase().ifBlank { "FILE" }} · ${appText("交付物")}", path = path))
                        }
                    }
                }
            }
            if (liveSources.isEmpty() && liveArtifacts.isEmpty()) {
                FormattedAnswer(
                    text,
                    base = cxyra.agent.ui.BodyRegular,
                    color = if (p.isDark) p.textSecondary else p.textPrimary
                )
            } else {
                CitationsBlock(text = text, sources = liveSources, artifacts = liveArtifacts)
            }
            if (state != null) TurnActions(
                    state = state,
                    /*
                     * 左下角「思考」的数据来源：这一轮所有 Thought 节点。
                     *
                     * 传 trace 里的真实节点而不是额外状态，是为了历史轮次和
                     * 实时轮次共用同一套判定 —— 重启后重放出来的思考记录
                     * 也能在左下角显示出来，不会只有当场那一轮才有。
                     */
                    thought = trace.filter { it.kind == ToolKind.Thought },
                    thinking = streaming || trace.any { it.kind == ToolKind.Thought && it.running },
                )
        }
    }
}

@Composable
private fun CodeCard(copied: Boolean, onCopy: () -> Unit) {
    val p = Tok
    var open by remember { mutableStateOf(false) }
    val chevron by androidx.compose.animation.core.animateFloatAsState(
        if (open) 0f else -90f, tween(160), label = "codeChev"
    )
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(
                1.dp, RoundedCornerShape(16.dp), clip = false,
                ambientColor = Color(0x0D000000), spotColor = Color(0x0D000000)
            )
            .background(p.codeBg, RoundedCornerShape(16.dp))
            .border(1.dp, p.border, RoundedCornerShape(16.dp))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clickable { open = !open }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .height(14.dp)
                        .background(p.chipBg, RoundedCornerShape(6.dp))
                        .border(1.dp, p.chipBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        Demo.FILE_LANG,
                        style = txt(10f, 10f, FontWeight.Medium, mono = true),
                        color = p.chipFg
                    )
                }
                Text(
                    Demo.FILE_NAME,
                    style = txt(12f, 16f, FontWeight.Normal, mono = true),
                    color = p.textSecondary,
                    maxLines = 1
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("+156", style = txt(11f, 11f, FontWeight.Normal, mono = true), color = DiffPlus)
                Text("-23", style = txt(11f, 11f, FontWeight.Normal, mono = true), color = DiffMinus)
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onCopy() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (copied) IcCheck else IcCopy, 14.dp, if (copied) LimeKeyword else p.iconSecondary)
                }
                Box(Modifier.graphicsLayer { rotationZ = chevron }) {
                    Icon(IcChevronDownL, 14.dp, p.iconTertiary)
                }
            }
        }
        if (open) Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        androidx.compose.animation.AnimatedVisibility(visible = open) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Demo.code.forEachIndexed { i, line ->
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        (i + 1).toString(),
                        style = txt(11f, 18f, FontWeight.Normal, mono = true),
                        color = p.textTertiary,
                        modifier = Modifier.width(14.dp)
                    )
                    Text(
                        annotated(line),
                        style = txt(11f, 18f, FontWeight.Normal, mono = true),
                        color = p.textSecondary,
                        softWrap = false,
                        maxLines = 1
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun annotated(line: List<CodeSpan>) = buildAnnotatedString {
    val p = Tok
    line.forEach { span ->
        val color = when (span.kind) {
            SpanKind.Plain -> p.textSecondary
            SpanKind.Keyword -> LimeKeyword
            SpanKind.Str -> p.textSecondary
            SpanKind.Punct -> p.textTertiary
            SpanKind.Property -> p.textSecondary
            SpanKind.Accent -> GreenCheck
        }
        withStyle(SpanStyle(color = color)) { append(span.text) }
    }
}

@Composable
private fun ToolChip(copied: Boolean, onCopy: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.bgTertiary)
            .clickable { onCopy() },
        contentAlignment = Alignment.Center
    ) {
        Icon(if (copied) IcCheck else IcCopy, 16.dp, p.iconSecondary)
    }
}

/* ============================== composer ================================ */

@Composable
private fun Composer(state: AppState, backdrop: Backdrop) {
    val p = Tok
    val generating = state.working
    val ctx = androidx.compose.ui.platform.LocalContext.current

    fun beginVoice() {
        state.voiceSeconds = 0
        state.voiceMode = true
        VoiceInput.start(
            ctx = ctx,
            // 语音识别拿到的必须是还原后的原文（草稿里的粘贴段是哨兵）
            initialText = PastedText.expand(state.draft, state.draftPasteBlocks.toList()),
            onText = { text ->
                state.draft = text
                state.draftPasteBlocks.clear()
            },
            onError = { message ->
                state.voiceMode = false
                state.notify(appText("语音输入"), message, "warn")
            },
            onDone = { state.voiceMode = false },
        )
    }

    val micPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) beginVoice()
        else state.notify(appText("需要麦克风权限"), appText("允许录音后才能使用语音输入"), "warn")
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { VoiceInput.cancel() }
    }

    LaunchedEffect(state.voiceMode) {
        while (state.voiceMode) {
            kotlinx.coroutines.delay(1000)
            state.voiceSeconds += 1
        }
    }

    Box(Modifier.fillMaxWidth()) {
        if (generating) ComposerGlow(Modifier.matchParentSize())

        Box(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .then(
                    if (!generating) Modifier
                        .shadow(
                            8.dp, CircleShape, clip = false,
                            ambientColor = Color(0x1A000000), spotColor = Color(0x14000000)
                        )
                    else Modifier
                )
                .clip(CircleShape)
                .then(
                    if (Build.VERSION.SDK_INT >= 33)
                        composerGlassMaterial(backdrop)
                    else Modifier
                )
        ) {
            if (!generating) {
                /* 顶部镜面高光（specular）— 纯白提亮，不带灰黑 */
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.45f),
                                0.4f to Color.White.copy(alpha = 0.10f),
                                1f to Color.Transparent
                            )
                        )
                )
                /* 边缘色散描边（dispersion） */
                Box(
                    Modifier
                        .matchParentSize()
                        .border(
                            1.dp,
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0x338B5CF6),
                                    Color(0x2614B8A6),
                                    Color.White.copy(alpha = 0.4f),
                                    Color(0x2614B8A6),
                                    Color(0x338B5CF6)
                                )
                            ),
                            CircleShape
                        )
                )
            }

            Row(
                Modifier
                    .fillMaxSize()
                    .padding(start = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
            /* add attachment */
            if (!state.voiceMode) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .then(
                        if (!generating && Build.VERSION.SDK_INT >= 33)
                            composerButtonGlass(backdrop)
                        else Modifier.background(if (generating) Color.Transparent else p.bgSecondary, CircleShape)
                    )
                    .clickable {
                        state.addMenuOpen = !state.addMenuOpen
                        state.modelMenuOpen = false
                        state.folderMenuOpen = false
                    }
                    .onGloballyPositioned {
                        val b = it.boundsInWindow()
                        state.addAnchor = androidx.compose.ui.geometry.Rect(
                            left = b.left - state.rootPos.x,
                            top = b.top - state.rootPos.y,
                            right = b.right - state.rootPos.x,
                            bottom = b.bottom - state.rootPos.y
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(IcPlus, 20.dp, p.iconPrimary)
            }
            }

            if (state.voiceMode) {
                /* voice bar: 实时识别文字（未出声时显示声纹） — 停止键 — 计时 */
                Box(Modifier.weight(1f)) {
                    if (state.draft.isBlank()) {
                        Waveform(Modifier.fillMaxWidth())
                    } else {
                        Text(
                            PastedText.expand(state.draft, state.draftPasteBlocks.toList()),
                            style = BodyRegular,
                            color = p.textPrimary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    /* rotating black square: tap to stop voice mode */
                    val spin = rememberInfiniteTransition(label = "voiceSpin")
                    val angle by spin.animateFloat(
                        0f, 360f,
                        infiniteRepeatable(tween(1500, easing = androidx.compose.animation.core.LinearEasing)),
                        label = "angle"
                    )
                    Box(
                        Modifier
                            .size(36.dp)
                            .clickable {
                                VoiceInput.stop()
                                state.voiceMode = false
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = angle }
                                .clip(RoundedCornerShape(9.dp))
                                .border(2.dp, Color(0xFF0A0A0A), RoundedCornerShape(9.dp))
                        )
                        Icon(IcMic, 15.dp, Color(0xFF0A0A0A))
                    }
                    Text(
                        String.format("%02d:%02d", state.voiceSeconds / 60, state.voiceSeconds % 60),
                        style = txt(12f, 16f, FontWeight.Medium, mono = true),
                        color = p.textSecondary
                    )
                }
            } else {
            /* input */
            Box(Modifier.weight(1f)) {
                if (state.draft.isEmpty()) {
                    Text(
                        if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Ask me anything" else "有什么问题就问我",
                        style = BodyRegular,
                        color = p.textPlaceholder,
                        maxLines = 1
                    )
                }
                /*
                 * 粘贴段在 draft 里已被替换成一个哨兵字符（见下面 onValueChange），
                 * 由 PasteFoldField 渲染成一个小图标：整段收缩成一小块，
                 * 按一次退格删掉那个字符 = 整段一起删。
                 */
                PasteFoldField(
                    value = state.draft,
                    onValueChange = { new ->
                        val old = state.draft
                        val edit = PastedText.diff(old, new)
                        // 单次插入超过阈值 → 换成哨兵，原文存进 draftPasteBlocks
                        if (edit.inserted.length > PastedText.PASTE_BLOCK_CHARS) {
                            val idx = state.draftPasteBlocks.size
                            state.draftPasteBlocks.add(edit.inserted)
                            state.draft = old.substring(0, edit.prefix) +
                                PastedText.SENTINEL +
                                old.substring((edit.prefix + edit.removed).coerceAtMost(old.length))
                            return@PasteFoldField
                        }
                        state.draft = new
                        // 哨兵数量变了（删掉/选中删除）：按顺序对齐块记录
                        val aliveSentinels = PastedText.countSentinels(new)
                        if (aliveSentinels < state.draftPasteBlocks.size) {
                            // 找出被删掉的是第几个哨兵：用位置近似判断
                            val kept = ArrayList<String>(aliveSentinels)
                            val newIdx = HashSet(
                                PastedText.sentinelIndices(new).mapIndexed { i, _ -> i }
                            )
                            kept.addAll(state.draftPasteBlocks.take(aliveSentinels))
                            state.draftPasteBlocks.clear()
                            state.draftPasteBlocks.addAll(kept)
                        }
                        if (aliveSentinels == 0) state.draftPasteBlocks.clear()
                    },
                    onExpand = { idx ->
                        // 点图标：把该段还原成真实文本
                        val block = state.draftPasteBlocks.getOrNull(idx) ?: return@PasteFoldField
                        val pos = PastedText.sentinelIndices(state.draft).getOrNull(idx) ?: return@PasteFoldField
                        state.draft = state.draft.substring(0, pos) + block +
                            state.draft.substring(pos + 1)
                        state.draftPasteBlocks.removeAt(idx)
                    },
                    textStyle = BodyRegular.copy(color = p.textPrimary),
                    cursorBrush = SolidColor(Accent500),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!state.voiceMode) {
            /* model picker trigger */
            ModelTrigger(
                state,
                Modifier.onGloballyPositioned {
                    val b = it.boundsInWindow()
                    state.modelAnchor = androidx.compose.ui.geometry.Rect(
                        left = b.left - state.rootPos.x,
                        top = b.top - state.rootPos.y,
                        right = b.right - state.rootPos.x,
                        bottom = b.bottom - state.rootPos.y
                    )
                }
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 6.dp)
            ) {
                /* mic */
                Box(
                    Modifier
                        .size(36.dp)
                        .then(
                            if (Build.VERSION.SDK_INT >= 33)
                                composerButtonGlass(backdrop)
                            else Modifier
                        )
                        .shadow(
                            1.dp, CircleShape, clip = false,
                            ambientColor = Color(0x14000000), spotColor = Color(0x14000000)
                        )
                        .border(1.dp, p.border, CircleShape)
                        .clickable {
                            if (VoiceInput.isRecording()) return@clickable
                            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                                ctx, android.Manifest.permission.RECORD_AUDIO
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                            if (granted) beginVoice()
                            else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(IcMic, 20.dp, p.iconPrimary)
                }

                /* 主按钮（右下角）三态：
                   1. 空闲：有字→发送，无字→禁用
                   2. 运行中 + 有字：显示「发送」，点击=中断当前任务并立即插入对话
                   3. 运行中 + 无字：显示「暂停」，点击=停止任务
                   队列里的消息也由这个按钮发出（点一次发当前草稿/队首）。 */
                SendButton(
                    backdrop = backdrop,
                    /*
                     * 附件也是「有内容」。
                     *
                     * 以前这里只看 state.draft：只选图片/文件、没打字时 draft 是空的，
                     * 按钮始终 disabled，点了毫无反应 —— 这就是「单图片/单文件发不出去」。
                     * 实际上附件链路本身是通的，卡的就是这一个启用条件。
                     */
                    enabled = state.isRunning || state.draft.isNotBlank() ||
                        state.attachments.isNotEmpty(),
                    /*
                     * 用统一的 isRunning 而不是裸 working。
                     *
                     * 踩过的坑：原来这里是 state.working && 草稿为空。
                     * 而 working 会被 onTurnEnd 提前置 false —— AI 明明还在执行命令、
                     * 还在流式出字，按钮却已经变回「发送」箭头，用户以为任务停了。
                     * isRunning 把 retry/streaming/运行中节点都算进去，只要 AI 在动就是暂停图标。
                     */
                    working = state.isRunning && state.draft.isBlank() &&
                        state.attachments.isEmpty()
                ) {
                    when {
                        // 有草稿或仅有附件：都能发
                        state.draft.isNotBlank() || state.attachments.isNotEmpty() -> {
                            if (state.isRunning) {
                                /* 运行中只能排队纯文本：队列按文本存，带附件会静默丢附件 */
                                if (state.attachments.isNotEmpty()) {
                                    state.notify(
                                        appText("暂不能排队"),
                                        appText("运行中只支持排队文字消息，带附件的请等本轮结束再发"),
                                        "warn",
                                    )
                                } else {
                                    val id = state.enqueueMessage(state.draft)
                                    if (id != null) {
                                        state.notify("已加入队列", "点队列里的消息可立即插入对话", "success")
                                    }
                                }
                            } else {
                                state.send(state.draft)
                            }
                        }
                        // 无草稿无附件且任务在跑：暂停
                        else -> state.stop()
                    }
                }
            }
            }
            }
        }
        }
    }
}

/**
 * kokonut ai-voice-input 的点状声纹：一排上下弹动的短竖线。
 * 按可用宽度动态计算竖线数量，铺满录音键左侧的全部空间。
 */
@Composable
private fun Waveform(modifier: Modifier = Modifier) {
    val p = Tok
    BoxWithConstraints(modifier) {
        /* bar 2dp + gap 3dp：数量随宽度铺满整行 */
        val count = ((maxWidth.value + 3f) / 5f).toInt().coerceIn(8, 200)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            repeat(count) { i ->
                val h by rememberInfiniteTransition(label = "w$i").animateFloat(
                    3f, 15f,
                    infiniteRepeatable(
                        tween(420 + (i % 7) * 55, easing = androidx.compose.animation.core.LinearEasing),
                        RepeatMode.Reverse
                    ),
                    label = "h$i"
                )
                Box(
                    Modifier
                        .width(2.dp)
                        .height(h.dp)
                        .clip(CircleShape)
                        .background(p.iconQuaternary)
                )
            }
        }
    }
}

@Composable
private fun SendButton(backdrop: Backdrop, enabled: Boolean, working: Boolean = false, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .size(36.dp)
            .then(
                if (Build.VERSION.SDK_INT >= 33)
                    composerButtonGlass(backdrop)
                else Modifier
            )
            .shadow(
                1.dp, CircleShape, clip = false,
                ambientColor = Color(0x14000000), spotColor = Color(0x14000000)
            )
            .border(1.dp, p.border, CircleShape)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (working) {
            /* pause: two rounded bars */
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.width(4.dp).height(13.dp).clip(CircleShape).background(p.iconPrimary))
                Box(Modifier.width(4.dp).height(13.dp).clip(CircleShape).background(p.iconPrimary))
            }
        } else {
            Icon(IcArrowUp, 20.dp, p.iconPrimary)
        }
    }
}

/**
 * The animated gradient ring that wraps the composer while the agent is working.
 * Mirrors the SVG in the original: three dashed rounded-rect strokes, blurred by
 * 14 / 6 / 0.5, marching one full lap every 4.5s.
 */
@Composable
private fun ComposerGlow(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "loader")
    val phase by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(4500, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(60); visible = true }
    val alpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(450, easing = LinearEasing),
        label = "glowAlpha"
    )

    val brush = Brush.linearGradient(
        0f to Color(0xFF5EEAD4),
        0.3f to Color(0xFF46BAEC),
        0.5f to Color(0xFF9677C8),
        0.7f to Color(0xFFE633A4),
        1f to Color(0xFF00FAA7)
    )

    Box(modifier.graphicsAlpha(alpha)) {
        GlowRing(brush, 12.dp, 10.dp, 0.30f, 0.30f, phase)
        GlowRing(brush, 5.dp, 5.dp, 0.55f, 0.3166f, phase)
        GlowRing(brush, 2.5.dp, 0.5.dp, 1f, 0.3333f, phase)
    }
}

@Composable
private fun GlowRing(
    brush: Brush,
    strokeWidth: Dp,
    blurRadius: Dp,
    alpha: Float,
    dashFraction: Float,
    phase: Float,
) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                clip = true
                shape = CircleShape
            }
    ) {
        androidx.compose.foundation.Canvas(
            Modifier
                .fillMaxSize()
                .blur(blurRadius, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
        ) {
            val perimeter = 2f * (size.width + size.height)
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        0f, 0f, size.width, size.height,
                        CornerRadius(size.height / 2f, size.height / 2f)
                    )
                )
            }
            drawPath(
                path = path,
                brush = brush,
                alpha = alpha,
                style = Stroke(
                    width = strokeWidth.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(
                            perimeter * dashFraction,
                            perimeter * (1f - dashFraction)
                        ),
                        perimeter * phase
                    )
                )
            )
        }
    }
}

/* ============================== footer ================================== */

@Composable
private fun ComposerFooter(state: AppState) {
    val p = Tok
    val footerCtx = androidx.compose.ui.platform.LocalContext.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(26.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FooterItem(
                IcFolderOpen,
                folderLabel(footerCtx, state.folder),
                dropdown = true,
                modifier = Modifier.weight(1f, fill = false),
                open = state.folderMenuOpen,
                onClick = {
                    state.folderMenuOpen = !state.folderMenuOpen
                    state.modeMenuOpen = false
                    state.modelMenuOpen = false
                    state.addMenuOpen = false
                },
                onAnchor = {
                    val b = it.boundsInWindow()
                    state.folderAnchor = androidx.compose.ui.geometry.Rect(
                        left = b.left - state.rootPos.x,
                        top = b.top - state.rootPos.y,
                        right = b.right - state.rootPos.x,
                        bottom = b.bottom - state.rootPos.y
                    )
                }
            )
            FooterItem(
                IcListChecks,
                appText(cxyra.agent.agent.AgentMode.fromId(state.agentMode).label),
                dropdown = true,
                modifier = Modifier.weight(1f, fill = false),
                open = state.modeMenuOpen,
                onClick = {
                    state.modeMenuOpen = !state.modeMenuOpen
                    state.modelMenuOpen = false
                    state.folderMenuOpen = false
                    state.addMenuOpen = false
                },
                onAnchor = {
                    val b = it.boundsInWindow()
                    state.modeAnchor = androidx.compose.ui.geometry.Rect(
                        left = b.left - state.rootPos.x,
                        top = b.top - state.rootPos.y,
                        right = b.right - state.rootPos.x,
                        bottom = b.bottom - state.rootPos.y
                    )
                },
                active = cxyra.agent.agent.AgentMode.fromId(state.agentMode).let {
                    it != cxyra.agent.agent.AgentMode.PLAN
                },
                accent = cxyra.agent.agent.AgentMode.fromId(state.agentMode).let {
                    if (it == cxyra.agent.agent.AgentMode.PLAN) null else Color(it.accentArgb)
                }
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UsagePill(
                state,
                if (state.contextWindow > 0)
                    ((state.usedTokens * 100f) / state.contextWindow).toInt().coerceIn(0, 100)
                else 0,
                onClick = { state.contextMenuOpen = !state.contextMenuOpen },
                onAnchor = {
                    val b = it.boundsInWindow()
                    state.contextAnchor = androidx.compose.ui.geometry.Rect(
                        left = b.left - state.rootPos.x,
                        top = b.top - state.rootPos.y,
                        right = b.right - state.rootPos.x,
                        bottom = b.bottom - state.rootPos.y
                    )
                }
            )
        }
    }
}

/**
 * 底部路径条文案：显示当前工作区的**文件夹名**，而不是 world / 0 这类路径标签。
 *
 * 之前收起时只显示 "world" / "0"，用户看不出自己到底在哪个工作区。
 * 现在取真实目录名（私有空间取向导里填的文件夹名），拿不到才回退。
 */
private fun folderLabel(ctx: android.content.Context, id: String): String {
    val raw = if (id.startsWith("fs:")) id.removePrefix("fs:")
    else cxyra.agent.agent.AgentConfig.workspace
    val path = raw.trimEnd('/')
    if (path.isBlank()) return cxyra.agent.agent.WorkspaceStore.homeName()
    // 私有空间总根 world 之下：显示那个唯一工作区文件夹的名字
    if (cxyra.agent.agent.WorkspaceStore.isPrivatePath(ctx, path)) {
        val home = cxyra.agent.agent.WorkspaceStore.homeName()
        if (path.endsWith("/$home")) return home
        return cxyra.agent.agent.Workspace.defaultName(path)
    }
    return cxyra.agent.agent.Workspace.defaultName(path)
        .ifBlank { cxyra.agent.agent.WorkspaceStore.displayPath(ctx, path) }
}

@Composable
private fun FooterItem(
    icon: ImageVector,
    label: String,
    dropdown: Boolean,
    modifier: Modifier = Modifier,
    open: Boolean = false,
    onClick: (() -> Unit)? = null,
    onAnchor: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null,
    active: Boolean = false,
    accent: Color? = null,
) {
    val p = Tok
    val arrow by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = androidx.compose.animation.core.tween(220),
        label = "footerArrow"
    )
    Row(
        modifier
            .let { if (onClick != null) it.clickable { onClick() } else it }
            .let { if (onAnchor != null) it.onGloballyPositioned(onAnchor) else it },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        val tint = accent ?: if (active) Accent500 else p.iconSecondary
        val textTint = accent ?: if (active) Accent500 else p.textSecondary
        Icon(icon, 16.dp, tint)
        Text(label, style = Body2Medium, color = textTint, maxLines = 1, softWrap = false,
            overflow = TextOverflow.Ellipsis, modifier = if (modifier != Modifier) Modifier.weight(1f, fill = false) else Modifier)
        if (dropdown) {
            Icon(
                IcChevronDown, 16.dp,
                p.iconSecondary,
                modifier = Modifier.graphicsLayer { rotationZ = arrow }
            )
        }
    }
}

/* ════════ AI 结论内联图标：emoji → Lucide（用户偏好：结论图标用 SVG 风格） ════════ */

private val replyEmojiIcons: List<Pair<String, androidx.compose.ui.graphics.vector.ImageVector>> = listOf(
    "✅" to cxyra.agent.ui.IcCheckL,
    "✔️" to cxyra.agent.ui.IcCheckL,
    "✔" to cxyra.agent.ui.IcCheckL,
    "☑️" to cxyra.agent.ui.IcCheckL,
    "❌" to cxyra.agent.ui.IcCloseX,
    "✖️" to cxyra.agent.ui.IcCloseX,
    "⚠️" to cxyra.agent.ui.IcAlertTriangle,
    "⚠" to cxyra.agent.ui.IcAlertTriangle,
    "💡" to cxyra.agent.ui.IcLightbulb,
    "🎯" to cxyra.agent.ui.IcTarget,
    "🚀" to cxyra.agent.ui.IcRocket,
    "⏰" to cxyra.agent.ui.IcClock,
    "📌" to cxyra.agent.ui.IcPin,
    "🔧" to cxyra.agent.ui.IcTools,
    "📁" to cxyra.agent.ui.IcFolder,
    "📂" to cxyra.agent.ui.IcFolder,
    "📄" to cxyra.agent.ui.IcFileText,
    "📝" to cxyra.agent.ui.IcFileText,
    "🔍" to cxyra.agent.ui.IcSearch,
    "🌐" to cxyra.agent.ui.IcGlobe,
    "❓" to cxyra.agent.ui.IcMessageQuestion,
    "⚙️" to cxyra.agent.ui.IcSettings,
    "🧠" to cxyra.agent.ui.IcBrain,
    "📦" to cxyra.agent.ui.IcPackage,
    "📱" to cxyra.agent.ui.IcSmartphone,
    "⏱️" to cxyra.agent.ui.IcClock,
    "⏱" to cxyra.agent.ui.IcClock,
    "📏" to cxyra.agent.ui.IcRuler,
    "❗" to cxyra.agent.ui.IcAlertTriangle,
    "❕" to cxyra.agent.ui.IcAlertTriangle,
    "✏️" to cxyra.agent.ui.IcFilePen,
    "🗑️" to cxyra.agent.ui.IcTrash,
    "🗑" to cxyra.agent.ui.IcTrash,
    "⚡" to cxyra.agent.ui.IcZap,
).sortedByDescending { it.first.length }

/** 文本中的 emoji 替换为对应 Lucide 内联图标。 */
@Composable
internal fun EmojiIconText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    val iconColor = color
    val built: Pair<androidx.compose.ui.text.AnnotatedString, Map<String, androidx.compose.foundation.text.InlineTextContent>> =
        androidx.compose.runtime.remember(text, iconColor) {
            val annotated = androidx.compose.ui.text.AnnotatedString.Builder()
            val contents = mutableMapOf<String, androidx.compose.foundation.text.InlineTextContent>()
            var i = 0
            val fontSize = if (style.fontSize != androidx.compose.ui.unit.TextUnit.Unspecified)
                style.fontSize else androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp)
            while (i < text.length) {
                var hit: Pair<String, androidx.compose.ui.graphics.vector.ImageVector>? = null
                hit = cxyra.agent.ui.ReplyIcons.matchAt(text, i)
                if (hit == null) {
                    for (pair in replyEmojiIcons) {
                        if (text.startsWith(pair.first, i)) { hit = pair; break }
                    }
                }
                if (hit != null) {
                    val id = "ic$i"
                    annotated.appendInlineContent(id, hit.first)
                    val vec = hit.second
                    contents[id] = androidx.compose.foundation.text.InlineTextContent(
                        androidx.compose.ui.text.Placeholder(
                            width = fontSize, height = fontSize,
                            placeholderVerticalAlign = androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter
                        )
                    ) {
                        androidx.compose.material3.Icon(vec, null, tint = iconColor, modifier = Modifier.fillMaxSize())
                    }
                    i += hit.first.length
                } else {
                    annotated.append(text[i].toString())
                    i++
                }
            }
            Pair(annotated.toAnnotatedString(), contents.toMap())
        }
    Text(
        text = built.first,
        style = style,
        color = color,
        inlineContent = built.second,
        maxLines = maxLines,
        modifier = modifier
    )
}

/* ════════ AI 结论自动排版（代码级规范，不依赖 AI 手动格式化） ════════ */

private data class AnswerBlock(
    val kind: String,          // h1/h2/h3/para/bullet/num/quote/code/table/hr
    val text: String = "",
    val indent: Int = 0,
    val marker: String = "",
    val lang: String = "",
    val rows: List<List<String>> = emptyList(),
)

/* ── 轻量 Markdown 块解析：标题 / 列表 / 引用 / 代码块 / 表格 / 分隔线 / 段落 ── */

private val RE_HEAD = Regex("^(#{1,6})\\s+(.*)$")
private val RE_BULLET = Regex("^\\s*[-*+•·▪◦]\\s+(.*)$")
private val RE_NUM = Regex("^\\s*(\\d{1,3})[.、)）]\\s*(.*)$")
private val RE_QUOTE = Regex("^\\s*>+\\s?(.*)$")
private val RE_HR = Regex("^\\s*([-*_])\\s*(\\1\\s*){2,}$")
private val RE_TABLE_SEP = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)+\\|?\\s*$")

private fun splitTableRow(line: String): List<String> =
    line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }

/** 单行规范化：箭头、项目符号、编号写法统一成一种符号。 */
private fun normalizeMarkdownLine(line: String): String {
    var s = line
    s = Regex("^[\\t ]*[*+]\\s+").replace(s, "- ")
    s = Regex("^(\\d{1,3})[)）]\\s*").replace(s, "$1. ")
    s = Regex("\\s*(?:-->|=>|->)\\s*").replace(s, " → ")
    s = Regex(" {2,}").replace(s, " ")
    return s
}

/**
 * 通用规范化（代码级，不依赖模型怎么写）：
 * 1) 行内代码 / 加粗 被换行拆开时合并回一段，避免半个 ` 或 ** 裸露；
 * 2) 箭头、项目符号、编号统一；
 * 3) 围栏代码块内部原样保留。
 */
private fun normalizeAnswerMarkdown(raw: String): String {
    val lines = raw.replace("\r\n", "\n").split("\n")
    val out = StringBuilder()
    var inFence = false
    var hold: StringBuilder? = null
    var ticks = 0
    var bolds = 0

    fun flushHold() {
        hold?.let { out.append(normalizeMarkdownLine(it.toString())).append('\n') }
        hold = null
        ticks = 0
        bolds = 0
    }

    for (line in lines) {
        val t = line.trimStart()
        if (inFence) {
            out.append(line).append('\n')
            if (t.startsWith("```")) inFence = false
            continue
        }
        if (t.startsWith("```")) {
            flushHold()
            out.append(line).append('\n')
            inFence = true
            continue
        }
        if (hold == null) {
            hold = StringBuilder(line)
        } else {
            hold!!.append(' ').append(line.trim())
        }
        ticks += line.count { it == '`' }
        bolds += Regex("\\*\\*").findAll(line).count()
        if (ticks % 2 == 0 && bolds % 2 == 0) flushHold()
    }
    flushHold()
    return out.toString()
}

private fun parseAnswerBlocks(raw: String): List<AnswerBlock> {
    val out = mutableListOf<AnswerBlock>()
    val para = StringBuilder()
    val code = StringBuilder()
    var inCode = false
    var codeLang = ""
    var table = mutableListOf<List<String>>()

    fun flushPara() {
        if (para.isNotBlank()) out.add(AnswerBlock("para", para.toString().trim()))
        para.setLength(0)
    }

    fun flushCode() {
        if (code.isNotBlank()) out.add(AnswerBlock("code", code.toString().trim('\n'), lang = codeLang))
        code.setLength(0)
        codeLang = ""
    }

    fun flushTable() {
        if (table.isNotEmpty()) {
            out.add(AnswerBlock("table", rows = table.toList()))
            table = mutableListOf()
        }
    }

    fun flushAll() { flushPara(); flushTable() }

    for (rawLine in normalizeAnswerMarkdown(raw).split("\n")) {
        if (inCode) {
            if (rawLine.trimStart().startsWith("```")) {
                inCode = false
                flushCode()
            } else {
                code.append(rawLine).append('\n')
            }
            continue
        }
        val trimmed = rawLine.trim()
        if (trimmed.startsWith("```")) {
            flushAll()
            inCode = true
            codeLang = trimmed.removePrefix("```").trim().take(12)
            continue
        }
        if (trimmed.isEmpty()) { flushAll(); continue }

        /* 表格：连续以 | 开头的行（跳过 |---| 分隔行） */
        if (trimmed.startsWith("|") && trimmed.count { it == '|' } >= 2) {
            flushPara()
            if (!RE_TABLE_SEP.matches(trimmed)) table.add(splitTableRow(trimmed))
            continue
        } else if (table.isNotEmpty()) {
            flushTable()
        }

        /* 独立一行的 **加粗** 当作小标题，而不是普通段落 */
        val soloBold = Regex("^\\*\\*(.{1,48}?)\\*\\*[：:]?$").find(trimmed)
        if (soloBold != null) {
            flushAll()
            out.add(AnswerBlock("h3", soloBold.groupValues[1].trim()))
            continue
        }

        val head = RE_HEAD.find(trimmed)
        if (head != null) {
            flushAll()
            out.add(AnswerBlock("h" + head.groupValues[1].length.coerceAtMost(3), head.groupValues[2].trim()))
            continue
        }
        if (RE_HR.matches(trimmed)) { flushAll(); out.add(AnswerBlock("hr")); continue }

        val indent = ((rawLine.length - rawLine.trimStart().length) / 4).coerceIn(0, 5)

        val bullet = RE_BULLET.find(rawLine)
        if (bullet != null) {
            flushAll()
            out.add(AnswerBlock("bullet", bullet.groupValues[1].trim(), indent))
            continue
        }
        val num = RE_NUM.find(rawLine)
        if (num != null) {
            flushAll()
            out.add(AnswerBlock("num", num.groupValues[2].trim(), indent, num.groupValues[1] + "."))
            continue
        }
        val quote = RE_QUOTE.find(rawLine)
        if (quote != null) {
            flushAll()
            out.add(AnswerBlock("quote", quote.groupValues[1].trim(), indent))
            continue
        }

        if (para.isNotEmpty()) para.append('\n')
        para.append(rawLine.trimEnd())
    }
    flushPara(); flushCode(); flushTable()
    return out
}

/** 内联样式扫描：emoji→图标、`代码`、**加粗**、*斜体*、~~删除线~~、[文字](链接)、URL、文件路径。 */
@Composable
private fun rememberInlineAnswer(
    text: String,
    baseColor: Color,
    brighter: Color,
    codeBg: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
): Pair<androidx.compose.ui.text.AnnotatedString, Map<String, androidx.compose.foundation.text.InlineTextContent>> {
    val mono = cxyra.agent.ui.MonoFamily
    val urlRe = Regex("^https?://[\\w\\-.~:/?#\\[\\]@!$&()*+,;=%]+")
    val pathRe = Regex("^(?:[A-Za-z]:\\\\[\\w\\\\.\\-\\s\\u4e00-\\u9fa5]+|(?:(?:[\\w\\-.]+/){1,}[\\w\\-.]+))")
    val linkRe = Regex("^\\[([^\\]]{1,160})\\]\\(([^)\\s]{1,400})\\)")
    return androidx.compose.runtime.remember(text, baseColor, brighter, codeBg, fontSize) {
        val b = androidx.compose.ui.text.AnnotatedString.Builder()
        val contents = mutableMapOf<String, androidx.compose.foundation.text.InlineTextContent>()
        var seq = 0

        fun iconPlaceholder(vec: androidx.compose.ui.graphics.vector.ImageVector) {
            val id = "ic" + (seq++)
            b.appendInlineContent(id, " ")
            contents[id] = androidx.compose.foundation.text.InlineTextContent(
                androidx.compose.ui.text.Placeholder(
                    width = fontSize, height = fontSize,
                    placeholderVerticalAlign = androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter
                )
            ) { androidx.compose.material3.Icon(vec, null, tint = baseColor, modifier = Modifier.fillMaxSize()) }
        }

        /** 行内代码：等宽 + 浅底，两侧各留一个窄空格当内边距。 */
        fun codeSpan(raw: String) {
            val core = raw.trim()
            if (core.isEmpty()) return
            b.pushStyle(androidx.compose.ui.text.SpanStyle(
                fontFamily = mono,
                background = codeBg,
                color = baseColor,
                fontSize = fontSize * 0.9f,
            ))
            b.append("\u200A"); b.append(core); b.append("\u200A")
            b.pop()
        }

        fun scan(t: String, from: Int, to: Int, depth: Int) {
            var i = from
            while (i < to) {
                /* emoji → 内联图标 */
                var hit: Pair<String, androidx.compose.ui.graphics.vector.ImageVector>? =
                    cxyra.agent.ui.ReplyIcons.matchAt(t, i)
                if (hit == null) {
                    for (pair in replyEmojiIcons) {
                        if (t.startsWith(pair.first, i)) { hit = pair; break }
                    }
                }
                if (hit != null) {
                    iconPlaceholder(hit.second)
                    i += hit.first.length
                    continue
                }

                /* 行内代码 */
                if (t[i] == '`') {
                    val end = t.indexOf('`', i + 1)
                    if (end in (i + 1) until to) {
                        codeSpan(t.substring(i + 1, end))
                        i = end + 1
                        continue
                    }
                }

                /* [文字](链接)：只显示文字 */
                if (t[i] == '[') {
                    val lm = linkRe.find(t.substring(i, to))
                    if (lm != null) {
                        b.withLink(
                            androidx.compose.ui.text.LinkAnnotation.Url(
                                url = lm.groupValues[2],
                                styles = androidx.compose.ui.text.TextLinkStyles(
                                    style = androidx.compose.ui.text.SpanStyle(
                                        color = cxyra.agent.ui.Accent500,
                                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                                    )
                                )
                            )
                        ) { b.append(lm.groupValues[1]) }
                        i += lm.value.length
                        continue
                    }
                }

                /* **加粗**（未闭合时直接丢掉标记，避免露出星号） */
                if (t.startsWith("**", i)) {
                    val end = t.indexOf("**", i + 2)
                    if (end in (i + 2) until to) {
                        b.pushStyle(androidx.compose.ui.text.SpanStyle(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            color = if (depth > 0) baseColor else brighter
                        ))
                        scan(t, i + 2, end, depth + 1)
                        b.pop()
                        i = end + 2
                        continue
                    }
                    i += 2
                    continue
                }

                /* ~~删除线~~ */
                if (t.startsWith("~~", i)) {
                    val end = t.indexOf("~~", i + 2)
                    if (end in (i + 2) until to) {
                        b.pushStyle(androidx.compose.ui.text.SpanStyle(
                            textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough,
                            color = baseColor
                        ))
                        scan(t, i + 2, end, depth)
                        b.pop()
                        i = end + 2
                        continue
                    }
                    i += 2
                    continue
                }

                /* *斜体*：只在词边界生效，避免吃掉文件名里的下划线/星号 */
                if (t[i] == '*') {
                    val prevOk = i == 0 || t[i - 1].isWhitespace() ||
                        t[i - 1] == '（' || t[i - 1] == '(' || t[i - 1] == '：' || t[i - 1] == ':' || t[i - 1] == '“'
                    if (prevOk && i + 1 < to && !t[i + 1].isWhitespace()) {
                        val end = t.indexOf('*', i + 1)
                        if (end in (i + 1) until to) {
                            b.pushStyle(androidx.compose.ui.text.SpanStyle(
                                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                            ))
                            scan(t, i + 1, end, depth)
                            b.pop()
                            i = end + 1
                            continue
                        }
                    }
                }

                /* ▲▼ 涨跌：按中文习惯上色（涨红跌绿） */
                if (t[i] == '▲' || t[i] == '▼' || t[i] == '↑' || t[i] == '↓') {
                    val up = t[i] == '▲' || t[i] == '↑'
                    b.pushStyle(androidx.compose.ui.text.SpanStyle(
                        color = if (up) Color(0xFFDC2626) else Color(0xFF16A34A),
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                    ))
                    b.append(t[i])
                    b.pop()
                    i++
                    continue
                }

                /* 裸链接 */
                val url = urlRe.matchAt(t, i)
                if (url != null && url.value.length > 8) {
                    b.withLink(
                        androidx.compose.ui.text.LinkAnnotation.Url(
                            url = url.value,
                            styles = androidx.compose.ui.text.TextLinkStyles(
                                style = androidx.compose.ui.text.SpanStyle(
                                    color = cxyra.agent.ui.Accent500,
                                    textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                                )
                            )
                        )
                    ) { b.append(url.value) }
                    i += url.value.length
                    continue
                }

                /* 文件路径：等宽 + 浅底 */
                val path = pathRe.matchAt(t, i)
                if (path != null && path.value.length > 4 && (path.value.contains('/') || path.value.contains('\\'))) {
                    val v = path.value.trimEnd('.', ',', ')', '，', '。', '）')
                    if (v.length > 4) {
                        codeSpan(v)
                        i += v.length
                        continue
                    }
                }

                b.append(t[i])
                i++
            }
        }

        scan(text, 0, text.length, 0)
        Pair(b.toAnnotatedString(), contents.toMap())
    }
}

/** 结论正文自动排版：标题分级、列表悬挂缩进、代码块换行、表格、引用、分隔线。 */
@Composable
internal fun FormattedAnswer(
    text: String,
    base: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val p = Tok
    val baseColor = color
    val brighter = p.textPrimary
    val codeBg = p.bgTertiary
    val blocks = androidx.compose.runtime.remember(text) { parseAnswerBlocks(text) }
    val fontSize = if (base.fontSize != androidx.compose.ui.unit.TextUnit.Unspecified)
        base.fontSize else androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp)

    val ctx = androidx.compose.ui.platform.LocalContext.current
    val uriHandler = androidx.compose.runtime.remember(ctx) {
        object : androidx.compose.ui.platform.UriHandler {
            override fun openUri(uri: String) = cxyra.agent.LinkOpen.open(ctx, uri)
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalUriHandler provides uriHandler
    ) {
        /* 结论可长按选中复制（系统选择菜单），链接点击按设置里选定的浏览器打开 */
        androidx.compose.foundation.text.selection.SelectionContainer(
            modifier = modifier.fillMaxWidth()
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                blocks.forEach { blk ->
            when (blk.kind) {
                "h1" -> {
                    val built = rememberInlineAnswer(blk.text, brighter, brighter, codeBg, fontSize * 1.3f)
                    Text(
                        built.first, inlineContent = built.second, maxLines = Int.MAX_VALUE,
                        style = txt(17.5f, 25f, FontWeight.SemiBold), color = brighter,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                "h2" -> {
                    val built = rememberInlineAnswer(blk.text, brighter, brighter, codeBg, fontSize * 1.15f)
                    Text(
                        built.first, inlineContent = built.second, maxLines = Int.MAX_VALUE,
                        style = txt(15.5f, 22f, FontWeight.SemiBold), color = brighter,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                "h3" -> {
                    val built = rememberInlineAnswer(blk.text, brighter, brighter, codeBg, fontSize)
                    Text(
                        built.first, inlineContent = built.second, maxLines = Int.MAX_VALUE,
                        style = txt(14.5f, 21f, FontWeight.Medium), color = brighter,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                "bullet" -> Row(
                    Modifier.fillMaxWidth().padding(start = (blk.indent * 12).dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        "•",
                        style = txt(12f, 20f),
                        color = p.textTertiary,
                        modifier = Modifier.width(7.dp)
                    )
                    val built = rememberInlineAnswer(blk.text, baseColor, brighter, codeBg, fontSize)
                    Text(
                        built.first, inlineContent = built.second, maxLines = Int.MAX_VALUE,
                        style = base, color = baseColor,
                        modifier = Modifier.weight(1f)
                    )
                }
                "num" -> Row(
                    Modifier.fillMaxWidth().padding(start = (blk.indent * 14).dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        blk.marker,
                        style = txt(11.5f, 20f, mono = true),
                        color = p.textTertiary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        modifier = Modifier.width(20.dp)
                    )
                    val built = rememberInlineAnswer(blk.text, baseColor, brighter, codeBg, fontSize)
                    Text(
                        built.first, inlineContent = built.second, maxLines = Int.MAX_VALUE,
                        style = base, color = baseColor,
                        modifier = Modifier.weight(1f)
                    )
                }
                "quote" -> Row(
                    Modifier
                        .fillMaxWidth()
                        .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                        .padding(start = (blk.indent * 14).dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(Modifier.width(2.dp).fillMaxHeight().background(p.border, RoundedCornerShape(1.dp)))
                    val built = rememberInlineAnswer(blk.text, p.textTertiary, p.textSecondary, codeBg, fontSize)
                    Text(
                        built.first, inlineContent = built.second, maxLines = Int.MAX_VALUE,
                        style = base, color = p.textTertiary,
                        modifier = Modifier.weight(1f)
                    )
                }
                "code" -> Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.bgSecondary)
                        .border(1.dp, p.border.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
                ) {
                    if (blk.lang.isNotBlank()) {
                        Text(
                            blk.lang,
                            style = txt(9.5f, 13f, mono = true),
                            color = p.textTertiary,
                            modifier = Modifier.padding(start = 10.dp, top = 7.dp)
                        )
                    }
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        blk.text.split("\n").forEach { codeLine ->
                            /* 长命令换行时给续行 14sp 悬挂缩进，避免看起来像另一条命令 */
                            Text(
                                codeLine.ifBlank { " " },
                                style = txt(11.5f, 17f, mono = true).copy(
                                    textIndent = androidx.compose.ui.text.style.TextIndent(
                                        firstLine = androidx.compose.ui.unit.TextUnit(0f, androidx.compose.ui.unit.TextUnitType.Sp),
                                        restLine = androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp),
                                    )
                                ),
                                color = p.textSecondary,
                                maxLines = Int.MAX_VALUE,
                            )
                        }
                    }
                }
                "table" -> {
                    val cols = (blk.rows.maxOfOrNull { it.size } ?: 1).coerceAtLeast(1)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, p.border.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
                    ) {
                        blk.rows.forEachIndexed { ri, row ->
                            val head = ri == 0
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .then(if (head) Modifier.background(p.bgSecondary) else Modifier)
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                for (ci in 0 until cols) {
                                    val cell = row.getOrElse(ci) { "" }
                                    val built = rememberInlineAnswer(
                                        cell,
                                        if (head) brighter else baseColor, brighter, codeBg, fontSize
                                    )
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .padding(end = if (ci < cols - 1) 8.dp else 0.dp)
                                    ) {
                                        Text(
                                            built.first, inlineContent = built.second, maxLines = Int.MAX_VALUE,
                                            style = if (head) txt(fontSize.value, 19f, FontWeight.SemiBold) else base,
                                            color = if (head) brighter else baseColor
                                        )
                                    }
                                }
                            }
                            if (ri < blk.rows.lastIndex) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.9f)))
                            }
                        }
                    }
                }
                "hr" -> Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .height(1.dp)
                        .background(p.border)
                )
                else -> {
                    val built = rememberInlineAnswer(blk.text, baseColor, brighter, codeBg, fontSize)
                    Text(
                        built.first, inlineContent = built.second, maxLines = Int.MAX_VALUE,
                        style = base, color = baseColor, modifier = Modifier.fillMaxWidth()
                    )
                }
                }
            }
        }
    }
}
}

@Composable
private fun UsagePill(
    state: AppState,
    pct: Int,
    onClick: (() -> Unit)? = null,
    onAnchor: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null,
) {
    val p = Tok
    Row(
        Modifier
            .let { if (onClick != null) it.clickable { onClick() } else it }
            .let { if (onAnchor != null) it.onGloballyPositioned(onAnchor) else it }
            .clip(RoundedCornerShape(40.dp))
            .then(menuGlassBackground(state, RoundedCornerShape(40.dp)))
            .padding(start = 6.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
            val stroke = 2.5.dp.toPx()
            val r = (size.minDimension - stroke) / 2f
            drawCircle(color = p.bgQuaternary, radius = r, style = Stroke(stroke))
            drawArc(
                color = p.iconSecondary,
                startAngle = -90f,
                sweepAngle = 360f * pct / 100f,
                useCenter = false,
                style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                topLeft = Offset((size.width - 2 * r) / 2f, (size.height - 2 * r) / 2f),
                size = androidx.compose.ui.geometry.Size(2 * r, 2 * r)
            )
        }
        Text("$pct%", style = Body2Medium, color = p.textSecondary)
    }
}

/* ============================== helpers ================================= */

@Composable
fun Icon(icon: ImageVector, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    androidx.compose.material3.Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size)
    )
}

fun Modifier.graphicsAlpha(a: Float) = this.then(Modifier.graphicsLayer { alpha = a.coerceIn(0f, 1f) })


fun Modifier.graphicsBlur(radiusDp: Float) =
    if (radiusDp <= 0.05f) this else this.blur(radiusDp.dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)


