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
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Body2Medium
import cxyra.agent.ui.BodyMedium
import cxyra.agent.ui.BodyRegular
import cxyra.agent.ui.Caption1Medium
import cxyra.agent.ui.Ease
import cxyra.agent.ui.GreenCheck
import cxyra.agent.ui.HeadlineSemibold
import cxyra.agent.ui.IcChevronDown
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.IcCollapseSidebar
import cxyra.agent.ui.IcFolder
import cxyra.agent.ui.IcGitHub
import cxyra.agent.ui.IcInfinity
import cxyra.agent.ui.IcMoon
import cxyra.agent.ui.IcPlus
import cxyra.agent.ui.IcSearch
import cxyra.agent.ui.IcSettings
import cxyra.agent.ui.IcSupport
import cxyra.agent.ui.IcSun
import cxyra.agent.ui.Tok
import cxyra.agent.ui.liquid.FlatBackdrop
import top.yukonga.miuix.kmp.blur.blur as miuixBlur
import top.yukonga.miuix.kmp.blur.drawBackdrop

@Composable
fun Sidebar(state: AppState, onClose: () -> Unit) {
    val p = Tok
    /*
     * 同一时刻只允许展开一个工作区（折叠式手风琴）。
     *
     * 原来用 Set<String> 记录「哪些被折叠、默认全部展开」，
     * 于是 a / b / c 三个工作区的会话列表同时铺开，切换当前工作区后旧的还开着，
     * 侧栏看起来像「一个工作区里冒出了好几个工作区文件夹」。
     * 现在只记「当前展开的是哪一个」，切换工作区时旧的自然闭合。
     */
    var expandedWsId by remember { mutableStateOf("") }
    var ghOpen by remember { mutableStateOf(false) }
    /* 「退出程序」按钮已按用户要求删除，对应的 quitConfirm 状态一并移除 */
    /*
     * 历史记录分批展开：默认只铺最新的 5 条，点一次「刷新」再多 5 条。
     *
     * 不一次全列出来的原因：会话攒到几十上百个时，展开工作区就是几百行，
     * 用户要找的几乎总是最近那几条，却得先划过一大堆旧记录。
     *
     * 用 remember 而不是 rememberSaveable —— 重启程序后自然回到「只显示最新 5 条」。
     * 按 expandedWsId 做 key：换个工作区从头数，别把上一个工作区点开的量带过来。
     */
    var shownCount by remember(expandedWsId) { mutableStateOf(5) }
    /* 真实会话列表（引擎后台刷新到 state.sessions，不在组合期做文件 IO） */
    val sessions = state.sessions

    Column(
        Modifier
            .width(260.dp)
            .fillMaxHeight()
            .background(p.bgFull.copy(alpha = 0.62f))
            .padding(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            /* 工作区 + 搜索 */
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .then(Modifier.sidebarButtonGlass(RoundedCornerShape(10.dp))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(IcFolder, 18.dp, p.iconSecondary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            cxyra.agent.agent.AgentConfig.workspace.trimEnd('/').substringAfterLast('/').ifBlank { "工作区" },
                            style = BodyMedium,
                            color = p.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            cxyra.agent.agent.AgentConfig.workspace,
                            style = cxyra.agent.ui.Caption2Medium,
                            color = p.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .then(Modifier.sidebarButtonGlass(CircleShape))
                        .clickable { },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(IcSearch, 20.dp, p.iconSecondary)
                }
            }

            Spacer(Modifier.height(12.dp))

            /* 固定区：新对话 + 账号授权（不随下方列表滚动） */
            NavRow(IcPlus, if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "New chat" else "新对话", trailing = null) {
                state.agent?.newChat()
                onClose()
            }
            NavRow(IcGitHub, "账号授权", trailing = null) { ghOpen = !ghOpen }

            /* 展开在「账号授权」与「自动化」之间的登录区（不打开设置面板） */
            androidx.compose.animation.AnimatedVisibility(
                visible = ghOpen,
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(160))
            ) {
                Box(Modifier.padding(top = 4.dp)) { SidebarGitHubPanel(state) }
            }

            Spacer(Modifier.height(6.dp))

            /* 固定区：自动化 / 存储库 / 工作区标题常驻；只有下面的对话列表自己滚动 */
            Column(Modifier.weight(1f)) {
                NavRow(IcInfinity, if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Automation" else "自动化", trailing = null)
                NavRow(IcFolder, if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Repository" else "存储库", trailing = null)

                Spacer(Modifier.height(24.dp))

                /* 工作区分组：每个切换过的目录一个独立文件夹（互不打扰），只滚这一段 */
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val workspaces = state.workspaces.ifEmpty { cxyra.agent.agent.WorkspaceStore.all() }
                val currentWs = state.currentWorkspacePath.ifBlank { cxyra.agent.agent.WorkspaceStore.currentPath() }

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 2.dp)
                ) {
                    /* 迁移前的老会话没有 workspaceId：统一归到最早创建的工作区，避免跟着当前工作区乱跳 */
                    val legacyWs = workspaces.minByOrNull { it.createdAt }?.id ?: currentWs
                    workspaces.forEach { ws ->
                        val mine = sessions.filter { it.workspaceId.ifBlank { legacyWs } == ws.id }
                        val isCurrent = ws.id == currentWs
                        /* 只有「当前工作区」且「被显式展开」时才铺开会话；其余一律闭合 */
                        val expanded = isCurrent && expandedWsId == ws.id
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .then(if (isCurrent) Modifier.sidebarGlassHighlight() else Modifier)
                                .clickable {
                                    if (isCurrent) {
                                        /* 再点一次收起；点开时把之前展开的那个顶掉 */
                                        expandedWsId = if (expanded) "" else ws.id
                                    } else {
                                        val switched = cxyra.agent.agent.WorkspaceStore.switchTo(ctx, ws.path)
                                        state.workspaces = cxyra.agent.agent.WorkspaceStore.all()
                                        state.currentWorkspacePath = switched.id
                                        state.folder = "fs:${switched.path}"
                                        /* 切到哪个工作区就只展开哪个，其他全部闭合 */
                                        expandedWsId = switched.id
                                    }
                                }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(IcFolder, 20.dp, p.iconSecondary)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${if (ws.name.contains("/")) cxyra.agent.agent.Workspace.defaultName(ws.path) else ws.name}（${mine.size}）",
                                    style = BodyMedium,
                                    color = if (isCurrent) p.textPrimary else p.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                /*
                                 * 不再显示第二行路径标签（world / 0）。
                                 * 工作区条目只保留「文件夹名（会话数）」一行，
                                 * 路径信息对用户没有意义，还让每一项看起来像两个嵌套工作区。
                                 */
                            }
                            Icon(
                                IcChevronDown, 16.dp, p.iconSecondary,
                                modifier = Modifier.rotate(if (expanded) 0f else -90f)
                            )
                        }

                        if (expanded) {
                            if (mine.isEmpty()) {
                                Text(
                                    if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "No chats yet. Tap New chat to start." else "还没有对话，点「新对话」开始",
                                    style = cxyra.agent.ui.Caption2Medium,
                                    color = p.textTertiary,
                                    modifier = Modifier.padding(start = 36.dp, top = 2.dp, bottom = 8.dp)
                                )
                            }
                            /*
                             * 只铺前 shownCount 条（listSessions 已按 updatedAt 倒序，
                             * 所以就是「最新的那些」）；剩下的靠下面那行「刷新」追加。
                             */
                            mine.take(shownCount).forEach { s ->
                                ThreadRow(
                                    s.title.ifBlank { appText("新对话") },
                                    timeAgo(s.updatedAt),
                                    selected = state.selectedSessionId == s.id,
                                    // 该会话在后台还在跑 → 行尾显示绿色旋转图标
                                    running = state.runningSessions[s.id] == true,
                                    onClick = { state.agent?.resumeSession(s.id) }
                                )
                            }
                            if (mine.size > shownCount) {
                                /*
                                 * 增量加载行。点一次 +5 条，不重排、不跳位——
                                 * 新行直接接在当前列表尾巴下面，用户的视线不用重新找位置。
                                 *
                                 * 文案带「还剩几条」：不然点了几下不知道到底还有多久到头，
                                 * 会一直点到某一下突然没反应，看着像卡了。
                                 */
                                MoreRow(
                                    label = if (cxyra.agent.agent.AgentConfig.profileLanguage == "en")
                                        "Refresh · ${mine.size - shownCount} more"
                                    else "刷新 · 还有 ${mine.size - shownCount} 条",
                                    onClick = {
                                        // 先重读一遍磁盘上的会话（别的新消息/新会话可能刚写进去），
                                        // 再往下多铺 5 条
                                        state.agent?.refreshSessions()
                                        shownCount += 5
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

            }
        }

        Spacer(Modifier.height(12.dp))

        ThemeToggle(dark = state.dark) { state.dark = it }
        Spacer(Modifier.height(8.dp))
        NavRow(IcSupport, "支持", trailing = null)
        NavRow(IcSettings, "设置", trailing = null) {
            state.drawerOpen = false
            state.settingsOpen = true
        }
        /*
         * 这里原来有一个「退出程序」按钮（唯一能真杀掉进程的入口），
         * 已按用户要求删除 —— 侧栏不再提供杀进程的出口。
         * RootKeepAlive.quit() 本身保留，只是不再从这里调用。
         */
        Spacer(Modifier.height(8.dp))
        /*
         * 只有「设置」这一行能打开设置面板。
         *
         * 踩过的坑：底部用户卡片原先也绑了 settingsOpen = true，
         * 于是点头像/用户名也会整屏弹出设置 —— 用户只是想看看账号信息，
         * 却被设置面板盖住，而且那个位置很容易误触。
         * 现在卡片只负责收起侧栏，不再有打开设置的副作用。
         */
        UserCard(state) { state.drawerOpen = false }
    }
}

/** 相对时间显示。 */
private fun timeAgo(ts: Long): String {
    if (ts <= 0) return ""
    val mins = (System.currentTimeMillis() - ts) / 60_000L
    return when {
        mins < 1 -> "现在"
        mins < 60 -> "${mins}m"
        mins < 1440 -> "${mins / 60}h"
        mins < 10080 -> "${mins / 1440}d"
        else -> "${mins / 10080}w"
    }
}

@Composable
private fun NavRow(
    icon: ImageVector,
    label: String,
    trailing: String?,
    onClick: () -> Unit = {},
) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, 20.dp, p.iconSecondary)
        Text(label, style = BodyMedium, color = p.textSecondary, maxLines = 1)
    }
}

/** 侧栏按钮（文件夹/搜索）的玻璃底：无 backdrop 时用半透明磨砂兜底 */
@Composable
private fun Modifier.sidebarButtonGlass(shape: Shape): Modifier {
    val p = Tok
    // 与顶栏圆形按钮（CircleIconButton）同一套：淡阴影 + 半透明白 + 顶部高光 + 描边
    val surface = if (p.isDark) p.bgPrimary.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.58f)
    return this
        .shadow(
            1.dp, shape, clip = false,
            ambientColor = Color(0x14000000), spotColor = Color(0x14000000)
        )
        .clip(shape)
        .background(surface)
        .background(
            androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (p.isDark) 0.10f else 0.35f),
                0.55f to Color.Transparent
            )
        )
        .border(1.dp, p.border, shape)
}

/** 侧栏选中/按压高亮的液态玻璃材质（抽屉下方无内容，用 FlatBackdrop 走同一套管线） */
@Composable
private fun Modifier.sidebarGlassHighlight(
    shape: Shape = RoundedCornerShape(10.dp),
): Modifier {
    val p = Tok
    if (android.os.Build.VERSION.SDK_INT < 33) {
        // 低版本没有 backdrop 模糊：用同样的半透明色兜底，观感一致
        return this.background(
            if (p.isDark) p.bgPrimary.copy(alpha = 0.55f) else p.bgTertiary.copy(alpha = 0.65f),
            shape
        )
    }
    return drawBackdrop(
        backdrop = FlatBackdrop(p.bgFull),
        shape = { shape },
        effects = {
            miuixBlur(3.dp.toPx(), 3.dp.toPx())
        },
        onDrawSurface = {
            drawRect(
                if (p.isDark) p.bgPrimary.copy(alpha = 0.55f)
                else p.bgTertiary.copy(alpha = 0.65f)
            )
        },
    )
}

@Composable
private fun ThreadRow(
    name: String,
    time: String,
    selected: Boolean,
    running: Boolean,
    onClick: () -> Unit
) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .then(if (selected) Modifier.sidebarGlassHighlight() else Modifier)
            .clickable { onClick() }
            .padding(start = 36.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            name,
            style = BodyMedium,
            color = p.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box(
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(p.bgTertiary)
                .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
            Text(time, style = Caption1Medium, color = p.textSecondary, maxLines = 1)
        }
        /*
         * 该会话是不是正在后台跑 —— 图标放在这一行的最右端（时间徽标右边）。
         *
         * 用占位而非条件插入：不跑的时候也留同样宽度的空位，
         * 否则任务一开始/一结束，行内文字会被图标挤动一下，看着像在抖。
         */
        Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
            if (running) RunningSpinner()
        }
    }
}

/**
 * 「这个对话正在跑」的绿色旋转指示。
 *
 * 用 270° 的圆弧而不是整圈：整圈转起来在静态截图里像个小圆点，
 * 缺口才看得出是在转。颜色用主题里已有的 GreenCheck，不另立新绿。
 */
@Composable
private fun RunningSpinner(d: androidx.compose.ui.unit.Dp = 11.dp) {
    val transition = rememberInfiniteTransition(label = "sessionRunning")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sessionRunningAngle"
    )
    Canvas(Modifier.size(d).rotate(angle)) {
        val sw = size.minDimension * 0.18f
        drawArc(
            color = GreenCheck,
            startAngle = -90f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(sw / 2f, sw / 2f),
            size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun MoreRow(label: String, onClick: () -> Unit) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(start = 36.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(IcChevronDown, 14.dp, p.textTertiary)
        Text(label, style = Caption1Medium, color = p.textTertiary, maxLines = 1)
    }
}

@Composable
private fun ThemeToggle(dark: Boolean, onChange: (Boolean) -> Unit) {
    val p = Tok
    val offset by animateFloatAsState(if (dark) 32f else 0f, tween(200), label = "thumb")
    Box(
        Modifier
            .then(Modifier.sidebarButtonGlass(CircleShape))
            .padding(4.dp)
    ) {
        Box(Modifier.size(64.dp, 32.dp)) {
            Box(
                Modifier
                    .offset(x = offset.dp)
                    .size(32.dp)
                    .then(Modifier.sidebarButtonGlass(CircleShape))
            )
            Row(Modifier.size(64.dp, 32.dp)) {
                ToggleHalf(IcSun, !dark) { onChange(false) }
                ToggleHalf(IcMoon, dark) { onChange(true) }
            }
        }
    }
}

@Composable
private fun ToggleHalf(icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, 16.dp, if (selected) p.iconPrimary else p.iconSecondary)
    }
}

@Composable
private fun UserCard(state: AppState, onClick: () -> Unit = {}) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            /* 与顶栏按钮同款的玻璃表面 */
            .then(Modifier.sidebarButtonGlass(RoundedCornerShape(12.dp)))
            .clickable { onClick() }
            .padding(start = 10.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val cardCtx = androidx.compose.ui.platform.LocalContext.current
        /*
         * 品牌 logo 必须容错加载。
         *
         * 踩过的坑（真机崩溃记录里抓到的）：
         *   java.io.FileNotFoundException: cxyra_logo.png
         *   at cxyra.agent.SidebarKt.UserCard(Sidebar.kt:442)
         * 原来这行是 `assets.open("cxyra_logo.png")` 裸调用，没有任何保护。
         * 一旦这个 asset 因任何原因缺失（换成拆分 APK、构建裁掉资源、
         * 某个变体 assets 没打全），一进侧栏就抛异常 → 整个应用闪退。
         * 而且它写在 Composable 里，崩的是整个界面，不是一个局部。
         *
         * logo 属于纯装饰，缺了不该影响可用性：解不出来就返回 null，下面兜底。
         */
        val logoBmp = androidx.compose.runtime.remember {
            runCatching {
                cardCtx.assets.open("cxyra_logo.png").use { input ->
                    android.graphics.BitmapFactory.decodeStream(input)?.asImageBitmap()
                }
            }.getOrNull()
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            /* 品牌 logo（assets/cxyra_logo.png）；缺失时用首字母圆底兜底 */
            if (logoBmp != null) {
                Image(
                    bitmap = logoBmp,
                    contentDescription = "Cxyra",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                )
            } else {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(p.bgTertiary),
                    contentAlignment = Alignment.Center
                ) {
                    Text("C", style = BodyMedium, color = p.textSecondary)
                }
            }
            Column {
                Text(
                    "Cxyra",
                    style = cxyra.agent.ui.BodyMedium,
                    color = p.textPrimary,
                    maxLines = 1
                )
                Text(
                    if (state.liveMode) {
                        "${cxyra.agent.agent.AgentConfig.vendor().name} · ${cxyra.agent.agent.AgentConfig.model}"
                    } else {
                        "未配置 API Key · 点击设置"
                    },
                    style = cxyra.agent.ui.Caption2Medium,
                    color = p.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
