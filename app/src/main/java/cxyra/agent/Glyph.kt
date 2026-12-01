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

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Tok
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 21st.dev「backgrounds-glyph」的 Compose 复刻（低开销版）：
 * 字符预渲染进 atlas，网格 30dp、24fps、衰减用多项式（不逐格 exp），
 * 只绘制亮度超过阈值的格子，避免背景把主线程拖卡。
 */
internal data class GlyphTrail(val x: Float, val y: Float, val born: Long)
internal data class GlyphWave(val x: Float, val y: Float, val born: Long)

internal class GlyphState {
    val trail = mutableStateListOf<GlyphTrail>()
    val waves = mutableStateListOf<GlyphWave>()

    fun push(x: Float, y: Float, pressed: Boolean, down: Boolean) {
        val now = System.currentTimeMillis()
        if (pressed || down) {
            trail.add(GlyphTrail(x, y, now))
            while (trail.size > 8) trail.removeAt(0)
            if (down) {
                waves.add(GlyphWave(x, y, now))
                while (waves.size > 2) waves.removeAt(0)
            }
        }
    }

    fun prune(now: Long) {
        trail.removeAll { now - it.born > 1_100 }
        waves.removeAll { now - it.born > 1_400 }
    }
}

private val GLYPHS = "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789@#&%*+=<>/\\[]{}".toCharArray()
private const val ATLAS_CELL = 64

private fun hash(x: Float): Float {
    val v = sin(x * 12.9898f) * 43758.5453f
    return v - floor(v)
}

private fun noise2(x: Float, y: Float): Float {
    val ix = floor(x)
    val iy = floor(y)
    val fx = x - ix
    val fy = y - iy
    val a = hash(ix + iy * 57f)
    val b = hash(ix + 1f + iy * 57f)
    val c = hash(ix + (iy + 1f) * 57f)
    val d = hash(ix + 1f + (iy + 1f) * 57f)
    val ux = fx * fx * (3f - 2f * fx)
    val uy = fy * fy * (3f - 2f * fy)
    return a * (1f - ux) * (1f - uy) + b * ux * (1f - uy) +
        c * (1f - ux) * uy + d * ux * uy
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun buildAtlas(white: Boolean): ImageBitmap {
    val w = ATLAS_CELL * GLYPHS.size
    val bmp = Bitmap.createBitmap(w, ATLAS_CELL, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val paint = Paint().apply {
        isAntiAlias = true
        typeface = Typeface.MONOSPACE
        textSize = ATLAS_CELL * 0.82f
        textAlign = Paint.Align.CENTER
        color = if (white) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    }
    GLYPHS.forEachIndexed { i, ch ->
        canvas.drawText(ch.toString(), i * ATLAS_CELL + ATLAS_CELL / 2f, ATLAS_CELL * 0.80f, paint)
    }
    return bmp.asImageBitmap()
}

@Composable
internal fun GlyphBackground(state: GlyphState, modifier: Modifier = Modifier) {
    val p = Tok
    val density = LocalDensity.current
    val atlas = remember(p.isDark, density) { buildAtlas(white = p.isDark) }
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        var lastState = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L && now - lastState >= 40_000_000L) {
                    time += (now - last) / 1_000_000_000f
                    lastState = now
                }
                last = now
            }
        }
    }

    Canvas(modifier) {
        val cell = 30.dp.toPx()
        val cols = (size.width / cell).toInt() + 1
        val rows = (size.height / cell).toInt() + 1
        val nowMs = System.currentTimeMillis()
        state.prune(nowMs)
        val activity = (state.trail.size / 8f).coerceIn(0f, 1f)
        val t = time
        val dst = cell.toInt()

        /* 预计算轨迹/波纹的权重，避免每格重复算 exp */
        val trails = state.trail.map {
            val age = (nowMs - it.born) / 1000f
            floatArrayOf(it.x, it.y, (1f - age / 1.1f).coerceAtLeast(0f))
        }
        val waves = state.waves.map {
            val age = (nowMs - it.born) / 1000f
            floatArrayOf(it.x, it.y, age * 430f, (1f - age / 1.4f).coerceAtLeast(0f))
        }

        for (i in 0 until cols) {
            val x = i * cell + cell / 2f
            for (j in 0 until rows) {
                val y = j * cell + cell / 2f
                val cloud = noise2(x / 150f, y / 85f + t * 0.04f) * 0.62f +
                    noise2(x / 64f, y / 38f + t * 0.06f) * 0.38f
                val mask = smoothstep(0.34f - 0.18f * activity, 0.74f, cloud).pow(2.2f)

                var hover = 0f
                for (pt in trails) {
                    val dx = x - pt[0]
                    val dy = y - pt[1]
                    val d2 = dx * dx + dy * dy
                    val f = (1f - d2 / 9_800f).coerceAtLeast(0f)
                    hover += pt[2] * f * f
                }
                var ring = 0f
                for (w in waves) {
                    val dx = x - w[0]
                    val dy = y - w[1]
                    val d = sqrt(dx * dx + dy * dy)
                    val f = (1f - ((d - w[2]) / 42f).pow(2f)).coerceAtLeast(0f)
                    ring += w[3] * f * f
                }

                val alpha = (0.06f + mask * 0.50f + hover * 0.80f + ring * 0.90f)
                    .coerceIn(0f, 1f)
                if (alpha <= 0.17f) continue

                val index = j * cols + i
                val seed = hash(index.toFloat())
                val epoch = floor(t * 0.08f * (0.4f + seed) + seed * 97f)
                val glyph = (hash(index + epoch * 0.137f) * GLYPHS.size)
                    .toInt().coerceIn(0, GLYPHS.lastIndex)

                drawImage(
                    image = atlas,
                    srcOffset = IntOffset(glyph * ATLAS_CELL, 0),
                    srcSize = IntSize(ATLAS_CELL, ATLAS_CELL),
                    dstOffset = IntOffset((x - cell / 2f).toInt(), (y - cell / 2f).toInt()),
                    dstSize = IntSize(dst, dst),
                    alpha = alpha * 0.65f,
                    filterQuality = FilterQuality.Low,
                )
            }
        }
    }
}