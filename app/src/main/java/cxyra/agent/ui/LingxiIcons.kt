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

package cxyra.agent.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 灵犀线性图标（移植自灵犀源码 Icons.java：24x24 网格、描边风格、圆头圆角）。
 * 用于模型厂商图标等处。
 */
fun lingxiPath(name: String): Path {
    val p = Path()
    fun circle(cx: Float, cy: Float, r: Float) {
        p.addOval(Rect(Offset(cx - r, cy - r), Size(r * 2, r * 2)))
    }
    fun roundRect(l: Float, t: Float, r: Float, b: Float, radius: Float = 3f) {
        p.addRoundRect(
            RoundRectCompat(Rect(Offset(l, t), Size(r - l, b - t)), radius)
        )
    }
    fun arc(l: Float, t: Float, r: Float, b: Float, start: Float, sweep: Float) {
        p.addArc(Rect(Offset(l, t), Size(r - l, b - t)), start, sweep)
    }
    when (name) {
        "sparkle" -> {
            p.moveTo(12f, 3f); p.lineTo(14.2f, 9.2f); p.lineTo(20.5f, 11.5f); p.lineTo(14.2f, 13.8f)
            p.lineTo(12f, 20f); p.lineTo(9.8f, 13.8f); p.lineTo(3.5f, 11.5f); p.lineTo(9.8f, 9.2f); p.close()
        }
        "bolt" -> {
            p.moveTo(13f, 3f); p.lineTo(5f, 14f); p.lineTo(11f, 14f); p.lineTo(10f, 21f)
            p.lineTo(19f, 10f); p.lineTo(13f, 10f); p.close()
        }
        "zap" -> {
            p.moveTo(13f, 2f); p.lineTo(4f, 13f); p.lineTo(11f, 13f); p.lineTo(11f, 22f)
            p.lineTo(20f, 11f); p.lineTo(13f, 11f); p.close()
        }
        "globe" -> {
            circle(12f, 12f, 9f)
            p.moveTo(3f, 12f); p.lineTo(21f, 12f)
            p.addOval(Rect(Offset(7.5f, 3f), Size(9f, 18f)))
        }
        "layers" -> {
            p.moveTo(12f, 3f); p.lineTo(21f, 8f); p.lineTo(12f, 13f); p.lineTo(3f, 8f); p.close()
            p.moveTo(3f, 12f); p.lineTo(12f, 17f); p.lineTo(21f, 12f)
            p.moveTo(3f, 16f); p.lineTo(12f, 21f); p.lineTo(21f, 16f)
        }
        "squareterm" -> {
            roundRect(3f, 4f, 21f, 20f)
            p.moveTo(7f, 10f); p.lineTo(10f, 12.5f); p.lineTo(7f, 15f)
            p.moveTo(12f, 15.5f); p.lineTo(17f, 15.5f)
        }
        "braces" -> {
            p.moveTo(9f, 4f); p.quadraticBezierTo(6.5f, 4f, 6.5f, 7f); p.lineTo(6.5f, 10f)
            p.quadraticBezierTo(6.5f, 12f, 4.5f, 12f); p.quadraticBezierTo(6.5f, 12f, 6.5f, 14f)
            p.lineTo(6.5f, 17f); p.quadraticBezierTo(6.5f, 20f, 9f, 20f)
            p.moveTo(15f, 4f); p.quadraticBezierTo(17.5f, 4f, 17.5f, 7f); p.lineTo(17.5f, 10f)
            p.quadraticBezierTo(17.5f, 12f, 19.5f, 12f); p.quadraticBezierTo(17.5f, 12f, 17.5f, 14f)
            p.lineTo(17.5f, 17f); p.quadraticBezierTo(17.5f, 20f, 15f, 20f)
        }
        "circle" -> circle(12f, 12f, 8f)
        "loader" -> arc(4f, 4f, 20f, 20f, -90f, 270f)
        "imageicon" -> {
            roundRect(3f, 4f, 21f, 20f)
            circle(8.5f, 9.5f, 1.6f)
            p.moveTo(4f, 17f); p.lineTo(9f, 12f); p.lineTo(14f, 17f); p.lineTo(17f, 14f); p.lineTo(20.5f, 17.5f)
        }
        "gear" -> {
            circle(12f, 12f, 3.2f)
            for (i in 0 until 8) {
                val a = i * Math.PI / 4
                val x = Math.cos(a).toFloat(); val y = Math.sin(a).toFloat()
                p.moveTo(12 + x * 6f, 12 + y * 6f); p.lineTo(12 + x * 9f, 12 + y * 9f)
            }
        }
        "check" -> { p.moveTo(5f, 13f); p.lineTo(9f, 17f); p.lineTo(19f, 7f) }
        "x" -> { p.moveTo(6f, 6f); p.lineTo(18f, 18f); p.moveTo(18f, 6f); p.lineTo(6f, 18f) }
        "database" -> {
            p.addOval(Rect(Offset(3f, 3f), Size(18f, 6f)))
            p.moveTo(3f, 6f); p.lineTo(3f, 18f)
            p.moveTo(21f, 6f); p.lineTo(21f, 18f)
            arc(3f, 3f, 21f, 9f, 0f, 180f)
            arc(3f, 9f, 21f, 15f, 0f, 180f)
            arc(3f, 15f, 21f, 21f, 0f, 180f)
        }
        else -> circle(12f, 12f, 8f)
    }
    return p
}

private fun RoundRectCompat(rect: Rect, radius: Float) =
    androidx.compose.ui.geometry.RoundRect(rect, CornerRadius(radius, radius))

/** 灵犀线性图标 Compose 渲染（描边、圆头、随主题取色）。 */
@Composable
fun LingxiIcon(
    name: String,
    size: Dp,
    color: Color,
    strokeDp: Float = 1.7f,
    modifier: Modifier = Modifier,
) {
    val path = lingxiPath(name)
    Canvas(modifier.size(size)) {
        val s = this.size.width / 24f
        withTransform({ scale(s, s, pivot = Offset.Zero) }) {
            drawPath(
                path, color,
                style = Stroke(width = strokeDp.dp.toPx() / s, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}
