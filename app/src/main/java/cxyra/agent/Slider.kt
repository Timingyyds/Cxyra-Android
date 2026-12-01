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

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

private val SliderEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** 粒子方块的主题色：紫色（思考 = 紫，与能力徽标的推理色一致） */
private val ParticlePurple = Color(0xFF8B5CF6)

/** 粒子画布的跨帧时钟：pulse（脉动相位，速度随 fraction 加快）与 wave（行波秒数） */
private class ParticleClock {
    var last = 0L
    var pulse = 0f
    var wave = 0f
}

/** 官方同款哈希：fract(sin(x*127.1 + y*311.7) * 43758.5453) */
private fun hash2(x: Float, y: Float): Float {
    val d = kotlin.math.sin(x * 127.1f + y * 311.7f) * 43758.5453f
    return d - kotlin.math.floor(d)
}

/**
 * serafimcloud amount-slider, 1:1 还原：
 * - 滚轮翻牌数字（每位竖向滚动 300ms 官方缓动）固定在左侧，不跟随拇指
 * - 轨道 36dp / 圆角 8 / bg-muted；档位小圆点 ≤ 当前值变深
 * - 拇指 24×40 圆角 8 黑色块，弹簧滑动
 */
@Composable
fun AmountSlider(
    value: Int,
    min: Int = 4,
    max: Int = 16,
    suffix: String = "思考强度",
    compact: Boolean = false,
    plain: Boolean = false,
    glassState: cxyra.agent.AppState? = null,
    onChange: (Int) -> Unit,
) {
    val p = Tok
    var trackW by remember { mutableStateOf(1f) }
    val density = LocalDensity.current
    val span = (max - min).coerceAtLeast(1)
    val fraction = ((value - min).toFloat() / span).coerceIn(0f, 1f)
    val animFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 480f),
        label = "fraction"
    )
    val thumbW = with(density) { (if (compact) 18f else 24f).dp.toPx() }
    val thumbCx = thumbW / 2f + animFraction * (trackW - thumbW)

    Column(Modifier.fillMaxWidth()) {
        /* the readout sits on the LEFT and never follows the thumb */
        if (!plain) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = if (compact) 4.dp else 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RollingNumber(
                value = value,
                sizeSp = if (compact) 20f else 34f
            )
            Text(
                suffix,
                style = txt(if (compact) 10f else 12f, if (compact) 13f else 16f),
                color = Color(0xFF9A9A9A),
                modifier = Modifier.padding(bottom = if (compact) 2.dp else 5.dp)
            )
        }
        }

        /* track */
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (compact) 28.dp else 36.dp)
                .onSizeChanged { trackW = it.width.toFloat().coerceAtLeast(1f) }
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (glassState != null)
                        cxyra.agent.menuGlassBackground(glassState, RoundedCornerShape(8.dp))
                    else Modifier.background(Color(0xFFF4F4F5))
                )
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        val f = ((pos.x - thumbW / 2) / (trackW - thumbW)).coerceIn(0f, 1f)
                        onChange(min + Math.round(f * (max - min)))
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        val f = ((change.position.x - thumbW / 2) / (trackW - thumbW)).coerceIn(0f, 1f)
                        onChange(min + Math.round(f * (max - min)))
                    }
                }
        ) {
            /* 方块粒子画布：serafimcloud amount-slider 官方源码 1:1 —
               6dp 网格 / 5dp 方块 / 1dp 缝隙，网格左上对齐；
               拇指左侧：二次方衰减呼吸光晕，范围 = fraction*0.6*宽度；
               拇指右侧：微弱行波，强度 = 0.15*(1-fraction)，fraction→1 时消失；
               每格亮度 = 强度 * 哈希亮度(0.6~1) * 脉动 */
            val time = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
            val clock = remember { ParticleClock() }
            androidx.compose.runtime.LaunchedEffect(Unit) {
                while (true) {
                    androidx.compose.runtime.withFrameNanos { t -> time.longValue = t }
                }
            }
            Canvas(
                Modifier.fillMaxSize()
            ) {
                val dt = if (clock.last == 0L) 0f
                    else ((time.longValue - clock.last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                clock.last = time.longValue
                clock.pulse += dt * (0.3f + animFraction * 3.2f)
                clock.wave += dt

                val tile = 6.dp.toPx()
                val sq = tile - 1.dp.toPx()
                val cols = kotlin.math.ceil(size.width / tile).toInt()
                val rows = kotlin.math.ceil(size.height / tile).toInt()
                val glowReach = animFraction * 0.6f * size.width
                val trail = 0.15f * (1f - animFraction)
                for (c in 0 until cols) {
                    val cx = c * tile + tile / 2f
                    var intensity: Float
                    val accentSide: Boolean
                    if (cx <= thumbCx) {
                        if (glowReach <= 0.5f) continue
                        val f = 1f - (thumbCx - cx) / glowReach
                        if (f <= 0f) continue
                        intensity = f * f
                        accentSide = true
                    } else {
                        if (trail <= 0.002f) continue
                        val span = size.width - thumbCx
                        val t01 = if (span > 0f) (cx - thumbCx) / span else 0f
                        val bell = kotlin.math.sin(t01 * Math.PI).toFloat()
                        val wave = 0.5f + 0.5f * kotlin.math.sin(cx / size.width * 5f - clock.wave * 4.5f)
                        intensity = trail * bell * wave
                        if (intensity <= 0.002f) continue
                        accentSide = false
                    }
                    for (r in 0 until rows) {
                        val ang = hash2(c.toFloat(), r.toFloat()) * 2f * Math.PI.toFloat()
                        val bright = 0.6f + 0.4f * hash2(c + 7.3f, r - 3.1f)
                        val ql = if (accentSide)
                            0.35f + 0.325f * (1f + kotlin.math.sin(clock.pulse * 2.4f + c * 0.9f + r * 0.4f + ang))
                        else
                            0.6f + 0.4f * (0.5f + 0.5f * kotlin.math.sin(clock.pulse * 1.7f + ang))
                        val a = (intensity * bright * ql).coerceIn(0f, 1f)
                        if (a < 0.015f) continue
                        drawRect(
                            color = ParticlePurple.copy(alpha = a),
                            topLeft = androidx.compose.ui.geometry.Offset(c * tile, r * tile),
                            size = androidx.compose.ui.geometry.Size(sq, sq)
                        )
                    }
                }
            }
            /* 档位圆点：官方同款 — 每个档位一颗 4dp 圆点，垂直居中；
               已达到的实心黑，未达到的 30% 黑 */
            (min..max).forEach { v ->
                val f = ((v - min).toFloat() / span)
                val dotCx = thumbW / 2f + f * (trackW - thumbW)
                val passed = v <= value
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset(
                            x = with(density) { (dotCx - 2.dp.toPx()).toDp() }
                        )
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0A0A0A).copy(alpha = if (passed) 1f else 0.3f))
                )
            }
            /* thumb */
            Box(
                Modifier
                    .offset(x = with(density) { (thumbCx - thumbW / 2).toDp() })
                    .size(
                        width = if (compact) 18.dp else 24.dp,
                        height = if (compact) 24.dp else 40.dp
                    )
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0A0A0A))
            )
        }

        /* range labels */
        if (!compact && !plain) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("$min", style = txt(11f, 14f), color = Color(0xFF9A9A9A))
                Text("$max", style = txt(11f, 14f), color = Color(0xFF9A9A9A))
            }
        }
    }
}

/** 翻牌数字：每一位在 0-9 的竖列里滚动到目标位（300ms，官方同款缓动） */
@Composable
private fun RollingNumber(value: Int, sizeSp: Float) {
    val digits = value.toString().map { it - '0' }
    Row(verticalAlignment = Alignment.Bottom) {
        digits.forEachIndexed { i, d ->
            RollingDigit(digit = d, sizeSp = sizeSp, key = "${digits.size}-$i")
        }
    }
}

@Composable
private fun RollingDigit(digit: Int, sizeSp: Float, key: String) {
    val density = LocalDensity.current
    androidx.compose.animation.AnimatedContent(
        targetState = digit,
        transitionSpec = {
            (androidx.compose.animation.slideInVertically(
                tween(300, easing = SliderEase)
            ) { -it } + androidx.compose.animation.fadeIn(tween(300))) togetherWith
                (androidx.compose.animation.slideOutVertically(
                    tween(300, easing = SliderEase)
                ) { it } + androidx.compose.animation.fadeOut(tween(300)))
        },
        label = "roll$key"
    ) { d ->
        Text(
            "$d",
            style = txt(sizeSp, sizeSp + 2, FontWeight.SemiBold),
            color = Color(0xFF0F0F0F),
            maxLines = 1
        )
    }
}
