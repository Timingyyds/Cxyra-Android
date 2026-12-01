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
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Port of the 21st.dev "image-generation" component.
 *
 * A 1:1 canvas carries an 11dp dot lattice; on top of it a second lattice of
 * darker dots is stencilled by two radial masks that drift and resize on a 4.2s
 * loop (ig-morph) while breathing between .55 and 1 opacity (ig-breathe). The
 * caption uses a 300%-wide gradient that slides across the glyphs (ig-shine).
 */
@Composable
fun ImageGenCard(
    prompt: String,
    resolution: String = "1024 × 1024",
    done: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val p = Tok
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            Modifier
                .widthIn(max = 208.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(if (p.isDark) Color(0xFF1F1F1F) else Color(0xFFFAFAFA))
        ) {
            if (done) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.landscape),
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0x33000000))
                            )
                        )
                )
            } else {
                DotField(done = false, modifier = Modifier.fillMaxSize())
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (p.isDark) Color(0xB81A1A1A) else Color(0xB8FFFFFF))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    resolution,
                    style = txt(11f, 15f, mono = true),
                    color = Color(0xFFA1A1A1),
                    maxLines = 1
                )
            }
        }

        Column(
            Modifier.widthIn(max = 208.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (done) {
                Text(
                    "图片已生成",
                    style = txt(14f, 20f, FontWeight.Medium),
                    color = if (p.isDark) Color(0xFFF5F5F5) else Color(0xFF1A1A1A)
                )
            } else {
                ShiningLabel("Generating image")
            }
            Text(
                "“$prompt”",
                style = txt(13f, 19f),
                color = Color(0xFFA1A1A1),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ShiningLabel(text: String) {
    val p = Tok
    val t = rememberInfiniteTransition(label = "shine")
    val x by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(2250, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Restart),
        label = "x"
    )
    val dark = if (p.isDark) Color(0xFFF5F5F5) else Color(0xFF1A1A1A)
    val dim = dark.copy(alpha = 0.45f)
    /* 300% wide gradient sliding from 100% to 0 (ig-shine) */
    val span = 300f
    val start = (1f - x) * span
    val brush = Brush.linearGradient(
        0f to dark,
        0.3f to dark,
        0.45f to dim,
        0.55f to dim,
        0.7f to dark,
        1f to dark,
        start = Offset(start, 0f),
        end = Offset(start + span, 0f)
    )
    Text(
        text,
        style = txt(14f, 20f, FontWeight.Medium).copy(brush = brush),
        color = dark,
        maxLines = 1
    )
}

@Composable
internal fun DotField(done: Boolean, modifier: Modifier = Modifier) {
    val p = Tok
    val t = rememberInfiniteTransition(label = "morph")
    val morph by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(4200, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Restart),
        label = "morph"
    )
    val breathe by t.animateFloat(
        0.55f, 1f,
        infiniteRepeatable(tween(1900, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "breathe"
    )

    val base = if (p.isDark) Color(0xFFA1A1A1) else Color(0xFFA1A1A1)
    val hot = if (p.isDark) Color(0xFFF5F5F5) else Color(0xFF0B0D12)

    Canvas(modifier.fillMaxSize().padding(2.dp)) {
        val step = 11.dp.toPx()
        val cols = (size.width / step).toInt()
        val rows = (size.height / step).toInt()

        /* two mask ellipses drifting on the 4.2s loop */
        val a1 = morph * 2f * Math.PI.toFloat()
        val c1 = Offset(
            size.width * (0.5f + 0.34f * cos(a1)),
            size.height * (0.5f + 0.30f * sin(a1 * 0.9f + 0.4f))
        )
        val c2 = Offset(
            size.width * (0.5f + 0.26f * cos(a1 * 1.2f + 2.1f)),
            size.height * (0.5f + 0.34f * sin(a1 * 1.1f + 1.2f))
        )
        val r1 = size.minDimension * (0.26f + 0.05f * sin(a1))
        val r2 = size.minDimension * (0.20f + 0.05f * cos(a1 * 1.3f))

        for (i in 0..cols) {
            for (j in 0..rows) {
                val x = i * step + step / 2f
                val y = j * step + step / 2f
                val pos = Offset(x, y)

                /* faint lattice */
                drawCircle(base.copy(alpha = 0.22f), radius = 0.7.dp.toPx(), center = pos)

                /* stencilled cluster */
                val m1 = falloff(pos, c1, r1)
                val m2 = falloff(pos, c2, r2)
                val mask = maxOf(m1, m2)
                if (mask > 0.02f && !done) {
                    drawCircle(
                        hot.copy(alpha = mask * breathe),
                        radius = 1.1.dp.toPx(),
                        center = pos
                    )
                } else if (done && mask > 0.02f) {
                    drawCircle(
                        hot.copy(alpha = mask * 0.7f),
                        radius = 1.1.dp.toPx(),
                        center = pos
                    )
                }
            }
        }
    }
}

/**
 * radial-gradient(#000 0%, #0000 60%): solid core, then a smooth shoulder.
 * (An exponential falloff read far too faint at this dot size.)
 */
private fun falloff(pos: Offset, center: Offset, radius: Float): Float {
    val dx = pos.x - center.x
    val dy = pos.y - center.y
    val d = kotlin.math.sqrt(dx * dx + dy * dy)
    val t = (1f - d / (radius * 1.66f)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
/**
 * 浏览器截图卡：沿用生图卡的视觉语言（点阵封面 → 真实图片、右上分辨率角标、
 * 下方标题+说明），点击进入全屏查看，可再交给系统打开/分享。
 */
@Composable
fun ScreenshotCard(
    path: String,
    meta: String,
    caption: String,
    modifier: Modifier = Modifier,
    done: Boolean = true,
) {
    val p = Tok
    var full by remember { mutableStateOf(false) }
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, path, done) {
        value = if (!done) null
        else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            decodeSampledBitmap(path, 900)
        }
    }
    Column(
        modifier.widthIn(max = 268.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = 360.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (p.isDark) Color(0xFF1F1F1F) else Color(0xFFFAFAFA))
                .clickable(enabled = bitmap != null) { full = true }
        ) {
            val bmp = bitmap
            if (bmp == null) {
                DotField(done = false, modifier = Modifier.fillMaxSize())
            } else {
                androidx.compose.foundation.Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "浏览器截图",
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(1.dp)
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (p.isDark) Color(0xB81A1A1A) else Color(0xB8FFFFFF))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    meta.ifBlank { "PNG" },
                    style = txt(11f, 15f, mono = true),
                    color = Color(0xFFA1A1A1),
                    maxLines = 1
                )
            }
        }

        Column(
            Modifier.widthIn(max = 268.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                if (bitmap == null) "正在准备截图" else "网页截图",
                style = txt(14f, 20f, FontWeight.Medium),
                color = if (p.isDark) Color(0xFFF5F5F5) else Color(0xFF1A1A1A)
            )
            if (caption.isNotBlank()) {
                Text(
                    caption,
                    style = txt(13f, 19f),
                    color = Color(0xFFA1A1A1),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    if (full) ScreenshotOverlay(path) { full = false }
}

@Composable
private fun ScreenshotOverlay(path: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var image by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(path) {
        image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            decodeSampledBitmap(path, 2200)
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xEE000000))
                .clickable { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            image?.let {
                androidx.compose.foundation.Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = "浏览器截图",
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(12.dp)
                )
            }
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x66000000))
                        .clickable { openDeliverable(ctx, path) }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("打开", style = txt(12.5f, 17f, FontWeight.Medium), color = Color.White)
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x66000000))
                        .clickable { onDismiss() }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("关闭", style = txt(12.5f, 17f, FontWeight.Medium), color = Color.White)
                }
            }
        }
    }
}

private fun decodeSampledBitmap(path: String, targetWidth: Int): android.graphics.Bitmap? = runCatching {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    var sample = 1
    while (bounds.outWidth / sample > targetWidth * 2) sample *= 2
    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    android.graphics.BitmapFactory.decodeFile(path, opts)
}.getOrNull()
