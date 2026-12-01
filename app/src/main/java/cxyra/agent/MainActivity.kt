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

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import cxyra.agent.agent.AgentConfig
import cxyra.agent.ui.DarkPalette
import cxyra.agent.ui.LightPalette
import cxyra.agent.ui.LocalPalette

/**
 * The whole interface is rendered at 80% — same effect as a browser zoom, implemented
 * by shrinking the density so every dp and sp scales consistently (insets included).
 */
private const val UI_SCALE = 0.8f

class MainActivity : ComponentActivity() {


    private var lastBackAt = 0L

    override fun onResume() {
        super.onResume()
        isForeground = true
    }

    override fun onPause() {
        isForeground = false
        super.onPause()
    }

    companion object {
        /** 任务提示据此选择“应用内局部玻璃通知”或“后台轻量悬浮提示”。 */
        @Volatile var isForeground = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        /*
         * 这里原来会调 RecentsHider.sync() 把本任务从「最近任务」里摘掉，
         * 现已按用户要求整条移除 —— 应用照常出现在后台任务列表里。
         */
        WirelessDebug.init(applicationContext)
        PhoneController.init(applicationContext)
        WirelessDebug.connectPersisted(applicationContext)
        // 有 root 时只自动打开无障碍；**不再重启 adbd**（部分机型会让开发者设置崩溃）。
        // root 设备的所有 shell 能力直接走 su，不需要 adb 通道。
        Thread {
            runCatching {
                if (RootShell.available()) {
                    WirelessDebug.ensureAccessibility(applicationContext)
                    /*
                     * 有 root 就自动上「超级保活」：oom 豁免 + 进程外看门狗。
                     *
                     * 放在这个已有的探测线程里顺带做，不额外起线程 ——
                     * su 调用本身要几百毫秒，扔主线程会卡首帧。
                     * 用户点过「退出程序」后 flag 文件已删，这里会重新写回：
                     * 「再点程序图标就是又触发」，正是要的效果。
                     */
                    RootKeepAlive.enable(applicationContext)
                }
            }
        }.apply { isDaemon = true }.start()

        /* two-step exit: first press warns, second press goes home (never kills) */
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val now = System.currentTimeMillis()
                if (now - lastBackAt < 2000) {
                    moveTaskToBack(true)          // 返回桌面，不杀进程
                } else {
                    lastBackAt = now
                    android.widget.Toast
                        .makeText(this@MainActivity, "再按一次返回桌面", android.widget.Toast.LENGTH_SHORT)
                        .show()
                }
            }
        })

        /* full screen: the status bar is hidden, swipe from the top edge to peek */
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        setContent {
            val state = remember { AppState() }
            /*
             * 任务执行中 / 后台任务运行中不熄屏。
             *
             * 构建、apt 装包、爬取这类长任务动辄十几分钟，屏幕一旦熄灭，
             * 部分机型会冻结后台协程与子进程的输出读取，任务看起来「卡死」。
             * 忙碌期间挂 FLAG_KEEP_SCREEN_ON，空闲即摘掉，不影响待机省电。
             */
            androidx.compose.runtime.LaunchedEffect(state.working, state.streaming) {
                val busy = state.working || state.streaming
                if (busy) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            /*
             * 不再在启动时预热虚拟屏。
             *
             * 以前这里无条件 ensure()：只要手机操控模式是虚拟屏，一进 App 就
             * 立刻拉起 shell 助手建一块屏，并开始每 100ms 推帧。结果是用户根本
             * 没让 AI 操作手机，后台也一直挂着一个 160MB 的助手进程和一块虚拟屏，
             * 既费电又容易被系统判定为高占用而回收主进程。
             *
             * 现在改成**按需创建**：只有 AI 真正调用 phone_control 时（见
             * Tools.kt 里的 ensure()）才建屏，用完不主动保活。
             */
            /* 真实 Agent 引擎初始化（放在组合外第一个效果里，保证 ChatApp 判断 liveMode 前就绪） */
            androidx.compose.runtime.DisposableEffect(Unit) {
                if (state.agent == null) state.initAgent(applicationContext)
                onDispose { }
            }
            val palette = if (state.dark) DarkPalette else LightPalette

            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !palette.isDark
                    controller.isAppearanceLightNavigationBars = !palette.isDark
                }
            }

            val base = LocalDensity.current
            val scaled = Density(density = base.density * UI_SCALE, fontScale = base.fontScale)

            /*
             * 是否显示启动向导，由打包开关 + 首次标记共同决定：
             *  - BuildFlags.ONBOARDING_EVERY_LAUNCH = true  → 每次启动都显示
             *  - BuildFlags.ONBOARDING_EVERY_LAUNCH = false → 只有第一次显示
             *
             * 注意：不能直接读 AgentConfig.onboarded 就完事——initAgent 在
             * DisposableEffect 里执行，晚于本处 remember 求值，那时配置还没 load，
             * onboarded 恒为 false，等于开关永远失效。
             * 所以这里先同步 load 一次（幂等），确保读到真实值。
             */
            val onboardedBefore = remember {
                runCatching {
                    AgentConfig.load(applicationContext)
                    AgentConfig.onboarded
                }.getOrDefault(false)
            }
            var onboardingDone by remember {
                mutableStateOf(!BuildFlags.ONBOARDING_EVERY_LAUNCH && onboardedBefore)
            }

            CompositionLocalProvider(LocalPalette provides palette, LocalDensity provides scaled) {
                AnimatedContent(
                    targetState = onboardingDone,
                    transitionSpec = {
                        (fadeIn(tween(360)) + scaleIn(initialScale = 1.015f, animationSpec = tween(360)))
                            .togetherWith(fadeOut(tween(200)))
                    },
                    label = "onboarding-to-chat",
                ) { done ->
                    if (!done) {
                        OnboardingScreen(onDone = {
                            // 完成向导：写首次标记（下次启动据此判断是否跳过）
                            onboardingDone = true
                            if (!AgentConfig.onboarded) {
                                AgentConfig.onboarded = true
                                AgentConfig.save()
                            }
                        })
                    } else {
                        Box(Modifier.fillMaxSize().background(palette.bgFull)) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    // 面板直接铺到屏幕顶部（圆角由 ChatScreen 自己处理），
                                    // 只避让底部系统手势区，避免顶部出现一条空白背景带
                                    .windowInsetsPadding(
                                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
                                    )
                            ) {
                                ChatApp(state)
                            }
                        }
                    }
                }
            }
        }
    }
}
