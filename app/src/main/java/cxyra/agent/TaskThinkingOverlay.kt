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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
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
import kotlin.math.roundToInt

/**
 * 后台运行时的右上角「思考」提示。
 *
 * ═══ 它和聊天框左上角那枚的关系 ═══
 *
 * 复用**同一个** [ThinkingPill]，所以图标、逐字上浮、整行扫光、
 * 四句轮换节奏完全一致 —— 用户要的是「一模一样」，不是另做一套。
 *
 * ═══ 什么时候出现 ═══
 *
 * 只有两个条件同时成立才显示：
 *  1. AI 正在执行任务
 *  2. 应用不在前台
 *
 * 应用在前台时，聊天框左上角已经有一枚，再浮一个就是重复噪音。
 * 任务结束或回到前台立即撤掉。
 *
 * ═══ 为什么不用窗口级模糊 ═══
 *
 * ColorOS 会把 FLAG_BLUR_BEHIND / blurBehindRadius 扩到整屏，
 * 导致通知以外的面板一起变糊（前面已经踩过）。这里只用卡片自身的
 * 半透明渐变 + 描边做玻璃观感，与完成通知保持一致。
 */
object TaskThinkingOverlay {
    private const val TAG = "TaskThinkingOverlay"
    private val main = Handler(Looper.getMainLooper())

    private var window: WindowManager? = null
    private var compose: ComposeView? = null
    private var host: ThinkingHost? = null

    /** 当前是否已在显示。sync 靠它去重，避免每 500ms 重复 addView。 */
    @Volatile private var showing = false

    /**
     * 幂等同步：需要就显示，不需要就收起。
     *
     * 由 AgentRuntime 的看守协程每 500ms 调一次（那条协程本来就在跑，
     * 用来维持前台服务）。复用它而不是新起一条，减少常驻线程。
     */
    fun sync(ctx: Context, needed: Boolean) {
        if (needed == showing) return
        val app = ctx.applicationContext
        main.post {
            runCatching {
                if (needed) showNow(app) else hideNow()
            }.onFailure { android.util.Log.w(TAG, "sync failed", it) }
        }
    }

    private fun showNow(ctx: Context) {
        if (compose != null) return

        val canOverlay = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)
        val svc = CxyraAccessibilityService.instance
        if (!canOverlay && svc == null) return

        /*
         * 有悬浮权限时用应用 Context 的独立浮层；
         * 没有才借无障碍服务 Context（TYPE_ACCESSIBILITY_OVERLAY 不接受应用 Context）。
         */
        val hostCtx: Context = if (canOverlay) ctx else svc!!
        val type = if (canOverlay) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
        } else {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        }

        val wm = hostCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val d = ctx.resources.displayMetrics.density
        val insets = edgeInsets(hostCtx)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            // 纯展示，不吃焦点也不吃触摸之外的任何东西
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            /*
             * 与完成通知同一条基线：贴刘海/摄像头下沿，右侧留 4dp。
             * edgeInsets 返回 [top, right, left]，按下标取。
             */
            x = maxOf((8f * d).roundToInt(), insets[1] + (4f * d).roundToInt())
            y = maxOf((4f * d).roundToInt(), insets[0] + (4f * d).roundToInt())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val h = ThinkingHost()
        val cv = ComposeView(hostCtx).apply {
            setViewTreeLifecycleOwner(h)
            setViewTreeViewModelStoreOwner(h)
            setViewTreeSavedStateRegistryOwner(h)
            setContent {
                val night = ctx.resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                CompositionLocalProvider(
                    LocalPalette provides if (night) DarkPalette else LightPalette
                ) {
                    ThinkingCard()
                }
            }
        }
        h.start()
        wm.addView(cv, lp)

        window = wm
        compose = cv
        host = h
        showing = true
    }

    private fun hideNow() {
        runCatching { compose?.let { window?.removeView(it) } }
        runCatching { host?.destroy() }
        window = null
        compose = null
        host = null
        showing = false
    }

    /** 应用退出时兜底清理，避免留下悬浮窗。 */
    fun hide() {
        main.post { runCatching { hideNow() } }
    }

    /** 顶部刘海/挖孔、右侧曲面与系统栏的安全距离（px）。 */
    private fun edgeInsets(ctx: Context): IntArray {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val ins = wm.currentWindowMetrics.windowInsets
            val cutout = ins.getInsets(android.view.WindowInsets.Type.displayCutout())
            val bars = ins.getInsets(
                android.view.WindowInsets.Type.statusBars() or
                    android.view.WindowInsets.Type.navigationBars()
            )
            // 返回 [top, right, left]
            return intArrayOf(
                maxOf(cutout.top, bars.top),
                maxOf(cutout.right, bars.right),
                maxOf(cutout.left, bars.left),
            )
        }
        @Suppress("DEPRECATION")
        val cutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            wm.defaultDisplay?.getCutout()
        } else null
        if (cutout != null) {
            return intArrayOf(cutout.safeInsetTop, cutout.safeInsetRight, cutout.safeInsetLeft)
        }
        val status = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
            .takeIf { it > 0 }?.let { ctx.resources.getDimensionPixelSize(it) } ?: 0
        return intArrayOf(status, 0, 0)
    }
}

/**
 * 承载 ThinkingPill 的玻璃小卡片。
 *
 * 尺寸和留白按「一枚小标签」来定：文字本身只有 11sp，
 * 卡片只做一点点内边距和高光，不要做成一块显眼的浮板。
 */
@androidx.compose.runtime.Composable
private fun ThinkingCard() {
    val p = Tok
    androidx.compose.foundation.layout.Box(
        Modifier
            .shadow(
                8.dp, RoundedCornerShape(10.dp), clip = false,
                ambientColor = Color(0x1F000000), spotColor = Color(0x2E000000),
            )
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to if (p.isDark) Color(0xCC24272B) else Color(0x8CFFFFFF),
                        1.0f to if (p.isDark) Color(0xB31A1C1F) else Color(0x99FFFFFF),
                    )
                ),
                RoundedCornerShape(10.dp),
            )
            .border(
                1.dp,
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = if (p.isDark) 0.20f else 0.75f),
                        1.0f to p.border.copy(alpha = 0.75f),
                    )
                ),
                RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        /* 与聊天框左上角完全同一个组件，样式不可能走样 */
        ThinkingPill(thinking = true)
    }
}

/**
 * WindowManager 里放 ComposeView 必需的三件套宿主。
 *
 * 名字不能叫 Host：TaskToastOverlay.kt 里已经有一个同名的私有类，
 * 同包下两个文件各有一个 Host，引用会被判成「访问另一个文件的私有类」而编译失败。
 */
private class ThinkingHost : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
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