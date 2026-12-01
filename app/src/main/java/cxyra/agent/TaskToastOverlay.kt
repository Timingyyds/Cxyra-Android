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

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import cxyra.agent.ui.DarkPalette
import cxyra.agent.ui.LightPalette
import cxyra.agent.ui.LocalPalette
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlin.math.roundToInt

/**
 * 程序内右上角任务状态横幅。
 *
 * 和系统通知的区别：系统通知在通知栏，这个直接浮在 Cxyra 自己的界面右上角，
 * 即使用户切到别的应用，只要进程还活着，任务完成时也能看到。
 *
 * 它只是短暂的状态提示，不包含输入框、消息列表或任何交互，
 * 不是之前已经删除的 MiniChat 悬浮窗。
 */
object TaskToastOverlay {
    private const val TAG = "TaskToastOverlay"
    private val main = Handler(Looper.getMainLooper())
    internal const val SHOW_MS = 3_200L

    private var window: WindowManager? = null
    private var compose: ComposeView? = null
    private var host: Host? = null

    /**
     * 每次显示递增的一代编号。
     *
     * 横幅靠 LaunchedEffect 延迟 3.2 秒自动收起；如果这期间又来了新任务，
     * 旧横幅的计时器不能把新横幅一起关掉，所以必须校验代号。
     */
    @Volatile private var generation = 0L

    fun show(ctx: Context, title: String, body: String) {
        val app = ctx.applicationContext
        main.post {
            runCatching { showNow(app, title, body) }
                .onFailure { android.util.Log.w(TAG, "show failed", it) }
        }
    }

    private fun showNow(ctx: Context, title: String, body: String) {
        hideNow()
        val token = ++generation

        val canOverlay = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)
        val svc = CxyraAccessibilityService.instance
        if (!canOverlay && svc == null) return

        /*
         * 有悬浮权限时用应用 Context 的独立浮层。
         * 只有没有权限时才借无障碍服务 Context，避免 TYPE_ACCESSIBILITY_OVERLAY
         * 被应用 Context 添加时抛 SecurityException。
         */
        val hostCtx = if (canOverlay) ctx else svc!!
        val type = if (canOverlay) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
        } else {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        }
        val wm = hostCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val d = ctx.resources.displayMetrics.density
        val (screenW, screenH) = screenBounds(hostCtx)
        val insets = safeEdgeInsets(hostCtx)

        /*
         * 用户说的 70% 是“比原横幅缩小到 70%”，不是占屏宽 70%。
         * 原横幅上限 280dp，因此目标宽度为 280 × 0.70 = 196dp。
         * 小屏/分屏时再用可用宽度封顶，避免溢出；普通手机就是 196dp。
         */
        val usableW = (screenW - insets.left - insets.right).coerceAtLeast(1)
        val targetW = minOf((196f * d).roundToInt(), usableW)
            .coerceAtLeast(minOf((120f * d).roundToInt(), usableW))

        /*
         * 不能用 WindowManager 的 FLAG_BLUR_BEHIND / blurBehindRadius。
         * ColorOS 会把这种窗口级模糊扩到整屏，导致通知以外的所有面板一起变糊。
         * 这里只用横幅自身的半透明渐变、描边和阴影做局部玻璃观感。
         */
        val lp = WindowManager.LayoutParams(
            targetW,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END

            /*
             * 贴到刘海/摄像头下沿，仅留 4dp；不再额外加 6dp。
             * 右侧同样只留 4dp，并取系统曲面/导航栏安全区的较大值。
             */
            x = maxOf((8f * d).roundToInt(), insets.right + (4f * d).roundToInt())
            y = maxOf((4f * d).roundToInt(), insets.top + (4f * d).roundToInt())

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }

            /* 不使用窗口级模糊：ColorOS 会把它扩成整屏模糊。 */
        }

        val h = Host()
        val cv = ComposeView(hostCtx).apply {
            setViewTreeLifecycleOwner(h)
            setViewTreeViewModelStoreOwner(h)
            setViewTreeSavedStateRegistryOwner(h)
            setContent {
                val palette = if (isNightMode(ctx)) DarkPalette else LightPalette
                CompositionLocalProvider(LocalPalette provides palette) {
                    TaskToast(title, body, token) { hide(token) }
                }
            }
        }
        h.start()
        wm.addView(cv, lp)
        window = wm
        compose = cv
        host = h
    }

    private data class Edges(val top: Int, val right: Int, val left: Int)

    /** 当前屏幕物理范围；刘海屏/曲面屏不能只用 Resources.displayMetrics。 */
    private fun screenBounds(ctx: Context): Pair<Int, Int> {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            return b.width() to b.height()
        }
        val dm = ctx.resources.displayMetrics
        return dm.widthPixels to dm.heightPixels
    }

    /**
     * 顶部刘海/挖孔、右侧曲面与导航栏安全距离。
     *
     * 曲面屏没有统一的安全区 API，所以右侧额外留 6dp；
     * 顶部/左右则优先取系统 displayCutout 和 systemBars 的真实 inset。
     */
    private fun safeEdgeInsets(ctx: Context): Edges {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val ins = wm.currentWindowMetrics.windowInsets
            val cutout = ins.getInsets(android.view.WindowInsets.Type.displayCutout())
            val bars = ins.getInsets(
                android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars()
            )
            return Edges(
                top = maxOf(cutout.top, bars.top),
                right = maxOf(cutout.right, bars.right),
                left = maxOf(cutout.left, bars.left),
            )
        }
        @Suppress("DEPRECATION")
        val cutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            wm.defaultDisplay?.getCutout()
        } else {
            null
        }
        if (cutout != null) {
            return Edges(
                top = cutout.safeInsetTop,
                right = cutout.safeInsetRight,
                left = cutout.safeInsetLeft,
            )
        }
        val status = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
            .takeIf { it > 0 }?.let { ctx.resources.getDimensionPixelSize(it) } ?: 0
        return Edges(top = status, right = 0, left = 0)
    }

    private fun isNightMode(ctx: Context): Boolean =
        ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun hideNow() {
        runCatching { compose?.let { window?.removeView(it) } }
        runCatching { host?.destroy() }
        compose = null
        window = null
        host = null
    }

    /** 只允许当前代号的计时器关闭自己，避免误关后来居上的新横幅。 */
    fun hide(token: Long) {
        main.post {
            if (generation == token) hideNow()
        }
    }

    fun hide() {
        main.post {
            generation++
            hideNow()
        }
    }
}

@Composable
private fun TaskToast(title: String, body: String, token: Long, onDone: () -> Unit) {
    val p = Tok
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(token) {
        kotlinx.coroutines.delay(TaskToastOverlay.SHOW_MS)
        visible = false
        kotlinx.coroutines.delay(220)
        onDone()
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(tween(240)) { -it / 2 } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(180)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .shadow(
                    10.dp, RoundedCornerShape(12.dp), clip = false,
                    ambientColor = Color(0x1F000000), spotColor = Color(0x33000000),
                )
                .clip(RoundedCornerShape(12.dp))
                /*
                 * 与聊天框 composerGlassMaterial 同款的玻璃收尾：
                 * 浅色 55% 白、暗色 50% 深色底，背景模糊由窗口级
                 * blurBehindRadius 提供。这里再叠一条顶部高光，
                 * 保持和输入框一样的边缘反光，而不是一块纯色卡片。
                 */
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to if (p.isDark) Color(0xCC24272B) else Color(0x8CFFFFFF),
                            1.0f to if (p.isDark) Color(0xB31A1C1F) else Color(0x99FFFFFF),
                        )
                    ),
                    RoundedCornerShape(12.dp),
                )
                .border(
                    1.dp,
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.White.copy(alpha = if (p.isDark) 0.20f else 0.75f),
                            1.0f to p.border.copy(alpha = 0.75f),
                        )
                    ),
                    RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 9.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                Modifier.size(5.dp).clip(CircleShape).background(p.textPrimary),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = txt(11f, 15f, FontWeight.Medium),
                    color = p.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (body.isNotBlank()) {
                    Text(
                        body,
                        style = txt(9.5f, 13f),
                        color = p.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private class Host : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val saved = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        store.clear()
    }
}
