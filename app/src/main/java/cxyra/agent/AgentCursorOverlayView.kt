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
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * 系统级代理光标：由无障碍服务用 TYPE_ACCESSIBILITY_OVERLAY 画在所有应用之上。
 * - 指针尖端对准真实屏幕坐标（主屏幕模式）或虚拟屏坐标（虚拟屏模式）；
 * - 每次动作沿弧线滑入并播放一次点击圆环；
 * - 光标不会自动消失，只有下一个动作才更新位置与标签。
 */
object AgentCursorOverlayView {

    private const val TAG = "CxyraCursor"

    private var appContext: Context? = null
    private var wm: WindowManager? = null
    private var root: CursorView? = null
    private var params: WindowManager.LayoutParams? = null
    private val main = Handler(Looper.getMainLooper())

    /** 最近一次动作，供服务重连后立刻恢复显示。 */
    @Volatile private var lastX = 0.5f
    @Volatile private var lastY = 0.5f
    @Volatile private var lastLabel = ""
    @Volatile private var shown = false

    /**
     * 优先用无障碍悬浮层（TYPE_ACCESSIBILITY_OVERLAY，可覆盖任何应用）；
     * 无障碍没连上时退回「显示在其他应用上层」权限（TYPE_APPLICATION_OVERLAY）。
     */
    fun attach(ctx: Context) {
        if (root != null) return
        main.post {
            if (root != null) return@post
            val w = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val view = CursorView(ctx)
            val a11y = CxyraAccessibilityService.instance != null
            val canOverlay = if (android.os.Build.VERSION.SDK_INT >= 23)
                android.provider.Settings.canDrawOverlays(ctx) else false
            if (!a11y && !canOverlay) {
                android.util.Log.w(TAG, "no overlay path: accessibility off and overlay permission missing")
                return@post
            }
            val type = if (a11y) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                // 允许覆盖到刘海/状态栏区域
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            runCatching {
                w.addView(view, lp)
                wm = w
                root = view
                params = lp
                // 挂载时不绘制任何东西；只有真正的 AI 操作才会 move()。
                android.util.Log.i(TAG, "cursor overlay attached")
            }.onFailure {
                android.util.Log.w(TAG, "attach failed: ${it.message}")
            }
        }
    }

    fun detach() {
        main.post {
            val v = root ?: return@post
            runCatching { wm?.removeView(v) }
            root = null
            params = null
            wm = null
        }
    }

    /** 真实屏幕像素坐标（已换算为 0..1 的显示区域比例）。 */
    @Volatile private var moveCount = 0

    fun move(nx: Float, ny: Float, label: String) {
        // 只有 AI 运行期间才显示光标
        if (!running) return
        moveCount += 1
        lastX = nx.coerceIn(0f, 1f)
        lastY = ny.coerceIn(0f, 1f)
        lastLabel = label
        shown = true
        main.post {
            val v = root
            if (v != null) v.move(lastX, lastY, lastLabel, playRing = true)
            else attachIfPossible()
        }
    }

    private fun attachIfPossible() {
        val ctx = appContext ?: return
        attach(ctx)
    }

    /** 记录应用上下文，供无无障碍时用悬浮窗权限挂载。 */
    fun setAppContext(ctx: Context) {
        appContext = ctx.applicationContext
    }

    fun reset() {
        shown = false
        main.post { root?.clearCursor() }
    }

    /** 一次 AI 回合期间允许显示；回合结束调用 hide()。 */
    @Volatile private var running = false

    fun beginRun() {
        running = true
        main.post { root?.alpha = 1f }
    }

    fun hide() {
        running = false
        shown = false
        main.post { root?.clearCursor() }
    }

    /** 供无障碍服务重连后清理残留。 */
    fun clearNow() {
        shown = false
        main.post { root?.clearCursor() }
    }

    fun isRunning(): Boolean = running

    /** 覆盖层视图：全屏透明，只画指针、标签和圆环。 */
    private class CursorView(ctx: Context) : View(ctx) {

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.6f)
            color = Color.parseColor("#2563EB")
        }
        private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#2563EB")
        }
        private val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(11f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.6f)
            color = Color.parseColor("#2563EB")
        }

        private var x = 0.5f
        private var y = 0.5f
        private var label = ""
        private var curX = -1f
        private var curY = -1f
        private var ringStart = 0L
        private var ringOn = false
        private var visible = false
        private var fromX = 0f
        private var fromY = 0f
        private var animStart = 0L
        private var animDur = 0

        private val path = Path()
        private val rect = RectF()

        private fun dp(v: Float): Float = v * resources.displayMetrics.density

        fun move(nx: Float, ny: Float, text: String, playRing: Boolean) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) {
                post { move(nx, ny, text, playRing) }
                return
            }
            fromX = if (curX >= 0) curX else nx * w
            fromY = if (curY >= 0) curY else ny * h
            x = nx
            y = ny
            label = text
            visible = true
            val tx = x * w
            val ty = y * h
            val dist = kotlin.math.hypot((tx - fromX).toDouble(), (ty - fromY).toDouble()).toFloat()
            // 更快：120–320ms（原来是 280–720ms），动作与光标几乎同步
            animDur = (120 + 200 * (dist / (w.coerceAtLeast(1f))).coerceIn(0f, 1f)).toInt()
            animStart = android.os.SystemClock.uptimeMillis()
            if (playRing) {
                ringOn = true
                ringStart = animStart + (animDur * 0.7f).toInt()
            }
            invalidate()
        }

        fun clearCursor() {
            visible = false
            curX = -1f
            curY = -1f
            ringOn = false
            label = ""
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            // 没有正在进行的 AI 操作：什么都不画（否则会常驻一个默认位置的指针）。
            if (!visible) return
            if (curX < 0f && width > 0) {
                curX = x * width
                curY = y * height
                fromX = curX
                fromY = curY
            }
            val now = android.os.SystemClock.uptimeMillis()
            val tx = x * width
            val ty = y * height
            val dur = animDur.coerceAtLeast(1)
            val t = ((now - animStart).toFloat() / dur).coerceIn(0f, 1f)
            val e = 1f - (1f - t) * (1f - t)          // easeOutQuad
            // 弧线：中点抬起，幅度随水平距离
            val arc = (kotlin.math.sin(e * Math.PI).toFloat()) * (tx - fromX) * 0.06f
            curX = fromX + (tx - fromX) * e
            curY = fromY + (ty - fromY) * e

            val px = curX + arc
            val py = curY

            // 点击圆环
            if (ringOn) {
                val rt = ((now - ringStart).toFloat() / 520f).coerceIn(0f, 1f)
                if (rt >= 1f) ringOn = false else {
                    val r = dp(6f) + dp(22f) * rt
                    ringPaint.alpha = ((1f - rt) * 220).toInt()
                    canvas.drawCircle(px, py, r, ringPaint)
                }
            }

            // 指针箭头（尖端在 px,py）
            val s = dp(1f)
            path.reset()
            path.moveTo(px, py)
            path.lineTo(px, py + 16f * s)
            path.lineTo(px + 4.1f * s, py + 12.1f * s)
            path.lineTo(px + 7.1f * s, py + 18.5f * s)
            path.lineTo(px + 9.9f * s, py + 17.2f * s)
            path.lineTo(px + 6.9f * s, py + 11.1f * s)
            path.lineTo(px + 12.1f * s, py + 11.1f * s)
            path.close()
            canvas.drawPath(path, fill)
            canvas.drawPath(path, stroke)

            // 动作标签：靠近右/下边缘时翻转
            if (label.isNotBlank()) {
                val padH = dp(7f)
                val padV = dp(6f)
                val tw = labelText.measureText(label)
                val bw = tw + padH * 2
                val bh = dp(22f)
                val flipX = px + bw + dp(18f) > width
                val flipY = py + bh + dp(18f) > height
                val bx = if (flipX) px - bw - dp(10f) else px + dp(16f)
                val by = if (flipY) py - bh - dp(10f) else py + dp(16f)
                rect.set(bx, by, bx + bw, by + bh)
                canvas.drawRoundRect(rect, dp(7f), dp(7f), labelBg)
                val baseline = by + bh / 2f - (labelText.descent() + labelText.ascent()) / 2f
                canvas.drawText(label, bx + padH, baseline, labelText)
            }

            if (t < 1f || ringOn) postInvalidateOnAnimation()
        }
    }
}
