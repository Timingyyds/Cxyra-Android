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

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import cxyra.agent.ui.Tok

/**
 * 21st.dev「Aurora」背景的 1:1 Compose 复刻：
 * 3 个 75% 大小的径向渐变光斑（primary / muted-foreground / accent-foreground），
 * opacity 0.3，关键帧
 * 0% translate(0) scale(1) → 33% translate(12%,9%) rotate(14deg) scale(1.10)
 * → 66% translate(-9%,13%) rotate(-10deg) scale(0.94) → 100% 回起点。
 * 为了在手机上肉眼可见，基准周期从 20s 缩短到 8s（三光斑 8 / 10.8 / 13.6s）。
 * 三个光斑在同一个 Canvas 内按 alpha 依次叠加，避免逐层组合导致的重绘卡顿。
 */
private data class AuroraSpot(
    val left: Float,
    val top: Float,
    val durationMs: Int,
    val phase: Float,
)

private data class AuroraFrame(
    val tx: Float,
    val ty: Float,
    val rot: Float,
    val scale: Float,
)

/**
 * Aurora 极光背景。
 *
 * @param animated 光斑是否随时间移动。
 *   - `true` ：3 个无限动画，全屏逐帧重绘（首页 / 向导用，视觉最好）
 *   - `false`：只画一帧静态渐变（设置面板等重界面用）。
 *     设置面板里再叠动画，会导致整屏逐帧重绘 + 与面板内容争抢帧预算，明显卡顿。
 */
@Composable
fun AuroraBackground(
    modifier: Modifier = Modifier,
    intensity: Float = 0.30f,
    animated: Boolean = true,
) {
    val p = Tok
    val colors = listOf(p.textPrimary, p.textSecondary, p.textPrimary)
    val spots = listOf(
        AuroraSpot(-0.15f, -0.30f, 8_000, 0f),
        AuroraSpot(0.40f, -0.15f, 10_800, 0.222f),
        AuroraSpot(0.10f, 0.35f, 13_600, 0.382f),
    )

    /** 真正画光斑：values 为三个光斑的相位。 */
    fun drawAurora(drawScope: androidx.compose.ui.graphics.drawscope.DrawScope, values: FloatArray) {
        val w = drawScope.size.width
        val h = drawScope.size.height
        if (w <= 0f || h <= 0f) return
        spots.forEachIndexed { i, spot ->
            val t = (values[i] + spot.phase) % 1f
            val frame = auroraFrame(t)
            val bw = w * 0.75f * frame.scale
            val bh = h * 0.75f * frame.scale
            val cx = w * spot.left + w * 0.75f / 2f + w * 0.75f * frame.tx
            val cy = h * spot.top + h * 0.75f / 2f + h * 0.75f * frame.ty
            val r = minOf(bw, bh) / 2f
            drawScope.rotate(frame.rot, pivot = Offset(cx, cy)) {
                drawScope.drawOval(
                    brush = Brush.radialGradient(
                        0f to colors[i].copy(alpha = intensity),
                        0.55f to colors[i].copy(alpha = intensity * 0.55f),
                        1f to Color.Transparent,
                        center = Offset(cx, cy),
                        radius = r,
                    ),
                    topLeft = Offset(cx - bw / 2f, cy - bh / 2f),
                    size = Size(bw, bh),
                )
            }
        }
    }

    // 静态模式：不启动无限动画，只画一帧
    if (!animated) {
        Canvas(modifier.clipToBounds()) {
            drawAurora(this, floatArrayOf(0.18f, 0.42f, 0.68f))
        }
        return
    }

    val t0 by rememberInfiniteTransition(label = "aurora-0").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(spots[0].durationMs, easing = LinearEasing), RepeatMode.Restart),
        label = "aurora-t0",
    )
    val t1 by rememberInfiniteTransition(label = "aurora-1").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(spots[1].durationMs, easing = LinearEasing), RepeatMode.Restart),
        label = "aurora-t1",
    )
    val t2 by rememberInfiniteTransition(label = "aurora-2").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(spots[2].durationMs, easing = LinearEasing), RepeatMode.Restart),
        label = "aurora-t2",
    )
    val values = floatArrayOf(t0, t1, t2)

    Canvas(modifier.clipToBounds()) {
        drawAurora(this, values)
    }
}

/* 旧的 Canvas 绘制体已合并进 drawAurora，此处不再保留重复实现 */

private fun auroraFrame(t: Float): AuroraFrame = when {
    t < 0.33f -> {
        val f = t / 0.33f
        AuroraFrame(
            lerp(0f, 0.12f, f), lerp(0f, 0.09f, f),
            lerp(0f, 14f, f), lerp(1f, 1.10f, f),
        )
    }
    t < 0.66f -> {
        val f = (t - 0.33f) / 0.33f
        AuroraFrame(
            lerp(0.12f, -0.09f, f), lerp(0.09f, 0.13f, f),
            lerp(14f, -10f, f), lerp(1.10f, 0.94f, f),
        )
    }
    else -> {
        val f = (t - 0.66f) / 0.34f
        AuroraFrame(
            lerp(-0.09f, 0f, f), lerp(0.13f, 0f, f),
            lerp(-10f, 0f, f), lerp(0.94f, 1f, f),
        )
    }
}

private fun lerp(a: Float, b: Float, f: Float): Float = a + (b - a) * f