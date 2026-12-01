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

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Tok
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 21st.dev「logo-burst」1:1 复刻：
 * 260 条从中心放射的细线（tentacleCount=260, radius=0.48, duration=1.35s,
 * particleRatio=0.62, seed=23），每条线的长度/线宽/透明度/延迟/生长速度/
 * 端点小圆点/沿线中点都按原实现的 mulberry32 随机序列生成；
 * 浅色 #D6D2CA、深色 #3F3F46；呼吸缩放 1 + 0.1·sin(t·1.28 + phase)。
 */
private data class MidDot(val t: Float, val size: Float, val alpha: Float)

private data class Tentacle(
    val angle: Float,
    val length: Float,
    val width: Float,
    val alpha: Float,
    val delay: Float,
    val grow: Float,
    val phase: Float,
    val tip: Boolean,
    val tipSize: Float,
    val mids: List<MidDot>,
)

private fun mulberry32(seed: Int): () -> Float {
    var g = seed
    return {
        g = g + 1831565813
        var y = (g xor (g ushr 15)) * (1 or g)
        y = y + (y xor (y ushr 7)) * (61 or y) xor y
        (((y xor (y ushr 14)) ushr 0).toLong() and 0xFFFFFFFFL).toFloat() / 4294967296f
    }
}

private fun createTentacles(count: Int, seed: Int, particleRatio: Float): List<Tentacle> {
    val rnd = mulberry32(seed)
    val out = ArrayList<Tentacle>(count)
    for (i in 0 until count) {
        val angle = i.toFloat() / count * (2f * PI.toFloat()) + (rnd() - 0.5f) * (2f * PI.toFloat() * 0.018f)
        val r = rnd()
        val length = when {
            r < 0.12f -> 0.22f + rnd() * 0.18f
            r < 0.78f -> 0.48f + rnd() * 0.32f
            else -> 0.78f + rnd() * 0.22f
        }.coerceIn(0.16f, 1f)
        val tip = rnd() < particleRatio
        val midCount = when {
            rnd() < 0.22f -> 2
            rnd() < 0.48f -> 1
            else -> 0
        }
        val mids = ArrayList<MidDot>(midCount)
        repeat(midCount) {
            mids += MidDot(0.28f + rnd() * 0.52f, 0.55f + rnd() * 0.7f, 0.28f + rnd() * 0.38f)
        }
        out += Tentacle(
            angle = angle,
            length = length,
            width = 0.35f + rnd() * 0.85f,
            alpha = 0.22f + rnd() * 0.55f,
            delay = rnd() * 0.42f + i.toFloat() / count * 0.08f,
            grow = 0.55f + rnd() * 0.7f,
            phase = rnd() * 2f * PI.toFloat(),
            tip = tip,
            tipSize = 0.85f + rnd() * 1.35f,
            mids = mids,
        )
    }
    return out
}

@Composable
fun LogoBurst(modifier: Modifier = Modifier, replayKey: Int = 0) {
    val p = Tok
    val dark = p.isDark
    val color = if (dark) Color(0xFF3F3F46) else Color(0xFFD6D2CA)
    val tentacles = remember { createTentacles(260, 23, 0.62f) }
    var startNanos by remember { mutableLongStateOf(0L) }
    var nowNanos by remember { mutableLongStateOf(0L) }

    /* 每次重播（点击）重置起点；帧循环只负责推进 nowNanos */
    LaunchedEffect(replayKey) {
        val n = System.nanoTime()
        startNanos = n
        nowNanos = n
    }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { n -> nowNanos = n }
        }
    }

    Canvas(modifier) {
        if (startNanos <= 0L || nowNanos <= 0L) return@Canvas
        val elapsed = ((nowNanos - startNanos).coerceAtLeast(0L)) / 1_000_000_000f
        val rotation = elapsed * 0.15f
        /* 待机：整体缓慢收缩 / 舒张 */
        val idleScale = 1f + 0.055f * sin(elapsed * 0.7f)
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension * 0.48f
        val duration = 1.35f

        for (t in tentacles) {
            val raw = ((elapsed - t.delay) / duration)
            if (raw <= 0f) continue
            val prog = raw.coerceAtMost(1f)
            /* easeOutQuart */
            val eased = 1f - (1f - prog).let { it * it * it * it }
            val breath = 1f + 0.1f * sin(elapsed * 1.28f + t.phase)
            val len = radius * t.length * eased * breath * idleScale
            val angle = t.angle + rotation
            val dx = cos(angle)
            val dy = sin(angle)
            val end = Offset(cx + dx * len, cy + dy * len)

            drawLine(
                color = color.copy(alpha = t.alpha * 0.92f),
                start = Offset(cx, cy),
                end = end,
                strokeWidth = (t.width * 0.9f).dp.toPx(),
                cap = StrokeCap.Round,
            )

            if (t.tip) {
                drawCircle(
                    color = color.copy(alpha = (t.alpha * 0.78f).coerceIn(0f, 1f)),
                    radius = (t.tipSize * 0.9f * breath * 0.9f).dp.toPx(),
                    center = end,
                )
            }
            for (m in t.mids) {
                val mp = Offset(cx + dx * len * m.t, cy + dy * len * m.t)
                drawCircle(
                    color = color.copy(alpha = m.alpha),
                    radius = (m.size * 0.85f).dp.toPx(),
                    center = mp,
                )
            }
        }
    }
}