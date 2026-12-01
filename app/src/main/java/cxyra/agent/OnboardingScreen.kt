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

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cxyra.agent.agent.AgentConfig
import cxyra.agent.ui.IcArrowUp
import cxyra.agent.ui.IcCheck
import cxyra.agent.ui.IcFolder
import cxyra.agent.ui.IcUser
import cxyra.agent.ui.Tok
import cxyra.agent.ui.liquid.lens
import cxyra.agent.ui.liquid.vibrancy
import cxyra.agent.ui.txt
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur as miuixBlur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/* ═══════════════════ 启动安装向导（1:1 复刻 21st.dev onboarding-3） ═══════════════════ */

private data class OnboardStep(
    val id: Int,
    val title: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

private val ONBOARD_STEPS = listOf(
    OnboardStep(1, "个人资料", IcUser),
    OnboardStep(2, "工作区", IcFolder),
    OnboardStep(3, "权限设置", IcCheck),
    OnboardStep(4, "完成", IcCheck),
)

private fun storageGranted(): Boolean = Environment.isExternalStorageManager()

private fun batteryIgnored(ctx: Context): Boolean = runCatching {
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    pm.isIgnoringBatteryOptimizations(ctx.packageName)
}.getOrDefault(false)

private fun backgroundAllowed(ctx: Context): Boolean {
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val restricted = am.isBackgroundRestricted
            !restricted
        } else {
            true
        }
    }.getOrDefault(true)
}

private fun accessibilityEnabled(ctx: Context): Boolean {
    return runCatching {
        val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val list = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        var enabled = false
        for (info in list) {
            if (info.resolveInfo?.serviceInfo?.packageName == ctx.packageName) enabled = true
        }
        enabled
    }.getOrDefault(false)
}

private fun openStorageSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

private fun openBatterySettings(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure { openAppDetails(ctx) }
}

private fun openAppDetails(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun openAccessibilitySettings(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/**
 * 安装向导：启动时显示，走完 4 步进入主界面（测试版每次启动都显示）。
 * 视觉与结构对齐 HAR 中的 onboarding-3；第 2 步为工作区 + 工作模式 + 存储权限，
 * 第 3 步为权限设置（后台运行 / 电池优化 / 无障碍）。
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val p = Tok
    val ctx = LocalContext.current
    var step by remember { mutableStateOf(1) }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var workspace by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(AgentConfig.agentMode.ifBlank { "work" }) }
    var finishing by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    val scroll = rememberScrollState()

    // 系统权限页返回后状态会变：向导期间轻量轮询刷新开关
    LaunchedEffect(Unit) {
        while (true) {
            delay(700)
            tick++
        }
    }
    val storage = remember(tick) { storageGranted() }
    val battery = remember(tick) { batteryIgnored(ctx) }
    val background = remember(tick) { backgroundAllowed(ctx) }
    val a11y = remember(tick) { accessibilityEnabled(ctx) }
    val wireless = remember(tick) { WirelessDebug.connected }

    // root 授权状态：进入第 3 步时探一次，之后每 10 个 tick（约 7 秒）复检一次，
    // 用户从 root 管理器授权返回后开关会自动变绿。
    var rootGranted by remember { mutableStateOf(RootCapability.state == "rooted") }
    LaunchedEffect(step, tick) {
        if (step == 3 && (tick % 10 == 0)) rootGranted = RootCapability.probe()
    }

    /*
     * 权限计数必须和页面上实际展示的 5 项一一对应：
     * 后台运行 / 电池优化 / 无障碍 / 无线调试 / Root。
     * 之前漏了 wireless，所以完成页显示 x/4，而实际有 5 项。
     */
    val permCount = listOf(background, battery, a11y, wireless, rootGranted).count { it }
    val permTotal = 5

    fun finish() {
        if (finishing) return
        finishing = true
        AgentConfig.displayName = "$firstName $lastName".trim()
        AgentConfig.role = role
        AgentConfig.email = email
        AgentConfig.agentMode = mode
        // 向导里填的工作区名 → world 里那个文件夹的名字，并作为全新用户的默认工作区
        if (workspace.isNotBlank()) {
            AgentConfig.workspaceName = workspace.trim()
            runCatching {
                cxyra.agent.agent.WorkspaceStore.applyOnboardingName(ctx, workspace.trim())
            }
        }
        AgentConfig.save()
        onDone()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(p.bgSecondary)
    ) {
        // 四步向导背后同样是 21st.dev Aurora 背景（铺满到刘海/挖孔区域）
        AuroraBackground(Modifier.fillMaxSize())
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp)
                    .shadow(
                        18.dp, shape, clip = false,
                        ambientColor = Color(0x0D000000), spotColor = Color(0x0D000000)
                    )
                    .clip(shape)
                    // 不透背景的玻璃表面：实心底色 + 顶部高光 + 底部厚度 + 亮边
                    .background(p.bgPrimary, shape)
                    .background(
                        Brush.verticalGradient(
                            0f to (if (p.isDark) Color.White.copy(alpha = 0.12f)
                            else Color.White.copy(alpha = 0.70f)),
                            0.36f to Color.Transparent,
                            1f to (if (p.isDark) Color.Black.copy(alpha = 0.24f)
                            else Color.Black.copy(alpha = 0.035f)),
                        ),
                        shape
                    )
                    .border(
                        1.dp,
                        if (p.isDark) Color.White.copy(alpha = 0.18f)
                        else Color.White.copy(alpha = 0.95f),
                        shape
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OnboardLogo(22.dp)
                        Text("Cxyra", style = txt(14f, 20f, FontWeight.SemiBold), color = p.textPrimary)
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(p.bgSecondary)
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Step $step of 4" else "第 $step 步 / 共 4 步",
                            style = txt(11.5f, 16f, FontWeight.Medium),
                            color = p.textSecondary
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OnboardProgress(step / 4f)
                    OnboardStepRow(step)
                }

                Box(Modifier.fillMaxWidth().heightIn(min = 190.dp)) {
                    AnimatedContent(
                        targetState = step,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "onboard-step",
                    ) { s ->
                        when (s) {
                            1 -> ProfileStep(firstName, lastName, role, email,
                                onFirst = { firstName = it },
                                onLast = { lastName = it },
                                onRole = { role = it },
                                onEmail = { email = it })
                            2 -> WorkspaceStep(
                                workspace = workspace,
                                mode = mode,
                                storageGranted = storage,
                                onWorkspace = { workspace = it },
                                onMode = { mode = it },
                                onStorage = { openStorageSettings(ctx) },
                            )
                            3 -> PermissionStep(
                                background = background,
                                battery = battery,
                                a11y = a11y,
                                wireless = wireless,
                                rooted = rootGranted,
                                onBackground = { openAppDetails(ctx) },
                                onBattery = { openBatterySettings(ctx) },
                                onA11y = { openAccessibilitySettings(ctx) },
                                onWireless = {
                                    WirelessDebug.init(ctx)
                                    if (!a11y) openAccessibilitySettings(ctx)
                                    else WirelessDebug.openWirelessSettings(ctx)
                                },
                                onRoot = {
                                    // 未授权：直接跳到已安装的 root 管理器（SukiSU / Magisk / KernelSU / APatch / MMRL）
                                    if (!RootManager.open(ctx)) {
                                        // 一款都没装：退到应用详情页，用户可自行安装
                                        openAppDetails(ctx)
                                    }
                                },
                            )
                            else -> DoneStep(
                                name = "$firstName $lastName".trim(),
                                role = role,
                                email = email,
                                workspace = workspace,
                                mode = mode,
                                permCount = permCount,
                            )
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OnboardBackButton(enabled = step > 1) { if (step > 1) step-- }
                    OnboardPrimaryButton(
                        label = if (step == 4) (if (finishing) "完成中" else "完成") else "下一步",
                        showArrow = step < 4,
                    ) {
                        if (step == 4) finish() else step++
                    }
                }
            }
        }
    }
}

/* ───────────────────────── 头部与进度 ───────────────────────── */

@Composable
private fun OnboardLogo(size: Dp) {
    val p = Tok
    Canvas(Modifier.size(size)) {
        val u = this.size.minDimension / 24f
        fun block(x: Float, y: Float, deg: Float) {
            rotate(deg, pivot = Offset((x + 4f) * u, (y + 4f) * u)) {
                drawRect(p.textPrimary, topLeft = Offset(x * u, y * u), size = Size(8f * u, 8f * u))
            }
        }
        block(3f, 3f, -6f)
        block(3f, 13f, 5f)
        block(13f, 13f, -4f)
        block(13f, 3f, 15f)
    }
}

@Composable
private fun OnboardProgress(fraction: Float) {
    val p = Tok
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(p.bgTertiary)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(p.textPrimary)
        )
    }
}

@Composable
private fun OnboardStepRow(step: Int) {
    val p = Tok
    Row(Modifier.fillMaxWidth()) {
        ONBOARD_STEPS.forEachIndexed { index, item ->
            val id = index + 1
            val done = id < step
            val current = id == step
            val bg = when {
                current -> p.textPrimary
                done -> p.textPrimary.copy(alpha = 0.10f)
                else -> Color.Transparent
            }
            val border = when {
                current -> p.textPrimary
                done -> p.textPrimary.copy(alpha = 0.40f)
                else -> p.border
            }
            val tint = when {
                current -> p.bgPrimary
                done -> p.textPrimary
                else -> p.textSecondary
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(bg)
                            .border(1.dp, border, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(if (done) IcCheck else item.icon, 14.dp, tint)
                    }
                    Text(
                        appText(item.title),
                        style = txt(11f, 15f, if (current) FontWeight.Medium else FontWeight.Normal),
                        color = if (current) p.textPrimary else p.textSecondary
                    )
                }
            }
        }
    }
}

/* ───────────────────────── 第 1 步：个人资料 ───────────────────────── */

@Composable
private fun ProfileStep(
    firstName: String,
    lastName: String,
    role: String,
    email: String,
    onFirst: (String) -> Unit,
    onLast: (String) -> Unit,
    onRole: (String) -> Unit,
    onEmail: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StepHeading("介绍一下你自己", "这里填写的信息会同步到「设置 · 个人资料」。")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LabeledField("名字", firstName, onFirst, Modifier.weight(1f))
            LabeledField("姓氏", lastName, onLast, Modifier.weight(1f))
        }
        LabeledField("角色", role, onRole, Modifier.fillMaxWidth(), placeholder = "例如：产品设计师")
        LabeledField(
            "邮箱", email, onEmail, Modifier.fillMaxWidth(),
            placeholder = "name@example.com", keyboardType = KeyboardType.Email,
        )
    }
}

/* ───────────────────────── 第 2 步：工作区 + 权限 ───────────────────────── */

@Composable
private fun WorkspaceStep(
    workspace: String,
    mode: String,
    storageGranted: Boolean,
    onWorkspace: (String) -> Unit,
    onMode: (String) -> Unit,
    onStorage: () -> Unit,
) {
    val p = Tok
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StepHeading("工作区偏好", "设置工作区与默认工作模式，随时可以修改。")
        LabeledField(
            "工作区名称", workspace, onWorkspace, Modifier.fillMaxWidth(),
            placeholder = "例如：Cxyra 工作区",
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("工作模式", style = txt(12.5f, 18f, FontWeight.Medium), color = p.textPrimary)
            ModeSelector(mode, onMode)
            Text(
                modeDescription(mode),
                style = txt(11.5f, 16f),
                color = p.textSecondary
            )
        }

        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, p.border, RoundedCornerShape(8.dp))
        ) {
            PermRow(
                "存储权限",
                "允许读写工作区文件（所有文件访问）。未开启时按钮为关闭状态，点击去系统里勾选。",
                storageGranted,
                onStorage,
            )
        }
    }
}

/** 三档工作模式：与主界面的计划 / 工作 / 完全模式完全一致，带滑动指示器动画。 */
@Composable
private fun ModeSelector(mode: String, onMode: (String) -> Unit) {
    val p = Tok
    val modes = cxyra.agent.agent.AgentMode.entries.map { it.id to cxyra.agent.agent.AgentMode.shortLabel(it) }
    val index = modes.indexOfFirst { it.first == mode }.coerceAtLeast(0)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val itemW = (maxWidth - 6.dp) / 3f
        val x by animateDpAsState(3.dp + itemW * index.toFloat(), tween(220), label = "mode-x")
        Box(
            Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(p.bgSecondary)
        ) {
            Box(
                Modifier
                    .offset(x = x, y = 3.dp)
                    .width(itemW)
                    .height(32.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.bgPrimary)
                    .border(1.dp, p.border, RoundedCornerShape(6.dp))
            )
            Row(Modifier.fillMaxSize()) {
                modes.forEach { (id, label) ->
                    val selected = id == mode
                    val color by animateColorAsState(
                        if (selected) p.textPrimary else p.textSecondary,
                        tween(180), label = "mode-color"
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable { onMode(id) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            style = txt(12.5f, 18f, if (selected) FontWeight.Medium else FontWeight.Normal),
                            color = color
                        )
                    }
                }
            }
        }
    }
}

private fun modeDescription(mode: String): String =
    cxyra.agent.agent.AgentMode.description(cxyra.agent.agent.AgentMode.fromId(mode))

private fun modeLabel(mode: String): String =
    cxyra.agent.agent.AgentMode.label(cxyra.agent.agent.AgentMode.fromId(mode))

/* ───────────────────────── 第 3 步：权限设置 ───────────────────────── */

@Composable
private fun PermissionStep(
    background: Boolean,
    battery: Boolean,
    a11y: Boolean,
    wireless: Boolean,
    rooted: Boolean,
    onBackground: () -> Unit,
    onBattery: () -> Unit,
    onA11y: () -> Unit,
    onWireless: () -> Unit,
    onRoot: () -> Unit,
) {
    val p = Tok
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StepHeading("权限设置", "按需开启；已开启的项会变绿并可点关闭，未开启时点击后会打开系统页面（或对应的 root 管理器）由你确认。")
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, p.border, RoundedCornerShape(8.dp))
        ) {
            PermRow(
                "后台运行权限",
                "允许 Cxyra 在后台继续运行任务（在应用详情里关闭「限制后台活动」）。",
                background, onBackground,
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
            PermRow(
                "电池优化白名单",
                "关闭电池优化，避免长任务被系统中断。",
                battery, onBattery,
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
            PermRow(
                "无障碍模式（Cxyra）",
                "允许读取界面控件信息，用于界面识别与自动化操作。",
                a11y, onA11y,
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
            PermRow(
                "无线调试（ADB）",
                "打开系统无线调试并显示配对码后，自动配对并授权连接（依赖上方无障碍）。",
                wireless, onWireless,
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
            PermRow(
                "Root 权限",
                if (rooted) "已获得 root，特权命令可直接执行。"
                else {
                    val mgr = RootManager.preferredLabel(androidx.compose.ui.platform.LocalContext.current)
                    if (mgr != null) "点击打开「$mgr」为本应用授权，用于特权命令与自动化配置。"
                    else "点击前往应用详情安装 Magisk / SukiSU / KernelSU 等 root 管理器。"
                },
                rooted, onRoot,
            )
        }
    }
}

/* ───────────────────────── 第 4 步：完成 ───────────────────────── */

@Composable
private fun DoneStep(
    name: String,
    role: String,
    email: String,
    workspace: String,
    mode: String,
    permCount: Int,
) {
    val p = Tok
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.textPrimary.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(IcCheck, 20.dp, p.textPrimary)
            }
            StepHeading("一切就绪", "确认一下设置，然后进入工作区。", center = true)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(p.bgSecondary)
                .border(1.dp, p.border, RoundedCornerShape(8.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            SummaryRow("姓名", name.ifBlank { "未填写" })
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
            SummaryRow("工作区", workspace.ifBlank { "未填写" })
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
            SummaryRow("工作模式", modeLabel(mode))
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
            SummaryRow("权限", if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "$permCount / 5 enabled" else "$permCount / 5 已开启")
        }
    }
}

/* ───────────────────────── 基础控件 ───────────────────────── */

@Composable
private fun StepHeading(title: String, description: String, center: Boolean = false) {
    val p = Tok
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(appText(title), style = txt(18f, 25f, FontWeight.SemiBold), color = p.textPrimary)
        Text(
            appText(description),
            style = txt(13f, 20f),
            color = p.textSecondary,
            textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else null
        )
    }
}

@Composable
private fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val p = Tok
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(appText(label), style = txt(12.5f, 18f, FontWeight.Medium), color = p.textPrimary)
        OnboardTextField(value, onValueChange, placeholder, keyboardType)
    }
}

@Composable
private fun OnboardTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
) {
    val p = Tok
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(shape)
            .background(p.bgPrimary)
            .border(1.dp, p.border, shape)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) {
            Text(appText(placeholder), style = txt(13f, 19f), color = p.textPlaceholder, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = txt(13f, 19f).copy(color = p.textPrimary),
            cursorBrush = SolidColor(p.textPrimary),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PermRow(
    label: String,
    description: String,
    granted: Boolean,
    onClick: () -> Unit,
) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            // 已授权：整行不可点，开关也不可点，避免误跳系统页；
            // onClick 内再兜一次底，防状态刷新延迟（700ms 轮询）时点击穿透。
            .clickable(enabled = !granted) { if (!granted) onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(appText(label), style = txt(13f, 19f, FontWeight.Medium), color = p.textPrimary)
            Text(appText(description), style = txt(11.5f, 16f), color = p.textSecondary)
        }
        OnboardSwitch(granted, enabled = !granted) { if (!granted) onClick() }
    }
}

@Composable
private fun OnboardSwitch(checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    val p = Tok
    val knob by animateDpAsState(if (checked) 20.dp else 2.dp, tween(160), label = "knob")
    Box(
        Modifier
            .width(40.dp)
            .height(22.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (checked) p.textPrimary.copy(alpha = if (enabled) 1f else 0.55f) else p.bgTertiary)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
    ) {
        Box(
            Modifier
                .offset(x = knob, y = 2.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(p.bgPrimary.copy(alpha = if (enabled) 1f else 0.75f))
        )
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    val p = Tok
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(appText(label), style = txt(13f, 19f), color = p.textSecondary)
        Text(appText(value), style = txt(13f, 19f, FontWeight.Medium), color = p.textPrimary)
    }
}

@Composable
private fun OnboardBackButton(enabled: Boolean, onClick: () -> Unit) {
    val p = Tok
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .height(38.dp)
            .clip(shape)
            .background(if (enabled) p.bgSecondary else p.bgSecondary.copy(alpha = 0.45f))
            .border(1.dp, p.border.copy(alpha = if (enabled) 1f else 0.5f), shape)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                IcArrowUp, 15.dp,
                if (enabled) p.textPrimary else p.textTertiary,
                Modifier.graphicsLayer { rotationZ = -90f },
            )
            Text(
                appText("上一步"),
                style = txt(12.5f, 18f, FontWeight.Medium),
                color = if (enabled) p.textPrimary else p.textTertiary
            )
        }
    }
}

/** 与聊天框同源的液态玻璃：只做重磨砂（12dp）+ 半透明表面，去掉提饱和/折射，
 *  避免极光大色块被 lens 折射后看起来反而更"清晰/突兀"。 */
@Composable
private fun onboardingGlass(backdrop: Backdrop, shape: Shape): Modifier {
    val p = Tok
    return if (Build.VERSION.SDK_INT >= 33) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                miuixBlur(12.dp.toPx(), 12.dp.toPx())
            },
            onDrawSurface = {
                drawRect(
                    if (p.isDark) p.bgPrimary.copy(alpha = 0.55f)
                    else Color.White.copy(alpha = 0.55f)
                )
            },
        )
    } else {
        Modifier.background(
            if (p.isDark) Color(0xCC1C1C1E) else Color(0xCCFFFFFF),
            shape
        )
    }
}

@Composable
private fun OnboardPrimaryButton(label: String, showArrow: Boolean, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.textPrimary)
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(appText(label), style = txt(12.5f, 18f, FontWeight.Medium), color = p.bgPrimary)
            if (showArrow) {
                Icon(
                    IcArrowUp, 15.dp, p.bgPrimary,
                    Modifier.graphicsLayer { rotationZ = 90f },
                )
            }
        }
    }
}