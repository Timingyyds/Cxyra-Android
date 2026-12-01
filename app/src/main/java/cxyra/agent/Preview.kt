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

import android.graphics.Color as AndroidColor
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cxyra.agent.ui.IcMaximize
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.delay
import kotlin.math.min

/**
 * Live code preview: the snippet types itself out in the left pane while the
 * right pane shows the rendered page. The page is authored at a fixed 375×300
 * design size and the whole surface is uniformly scaled into the frame — so it
 * always fits completely, on both axes, with no blank and no overflow.
 */
@Composable
fun PreviewCard(
    title: String,
    lang: String,
    code: String,
    html: String,
    typed: Int = code.length,
    modifier: Modifier = Modifier,
) {
    val p = Tok
    val done = typed >= code.length
    val ready = done

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.bgPrimary)
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
    ) {
        /* header */
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (lang == "jsx") Color(0xFFEDE9FE) else Color(0xFFE0F2FE))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(
                    lang.uppercase(),
                    style = txt(9.5f, 12f, FontWeight.Medium, mono = true),
                    color = if (lang == "jsx") Color(0xFF6D28D9) else Color(0xFF0369A1)
                )
            }
            Text(
                title,
                style = txt(11.5f, 16f, mono = true),
                color = p.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            LiveBadge(ready)
            var full by remember { androidx.compose.runtime.mutableStateOf(false) }
            Box(
                Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { full = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(IcMaximize, 12.dp, p.iconTertiary)
            }
            if (full) {
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { full = false },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Transparent)
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null
                            ) { full = false },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            Modifier
                                .size(330.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .border(1.dp, Color(0xFFECECEC), RoundedCornerShape(16.dp))
                                .clickable(
                                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                    indication = null
                                ) { },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (lang == "jsx") Color(0xFFEDE9FE) else Color(0xFFE0F2FE))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        lang.uppercase(),
                                        style = txt(9.5f, 12f, FontWeight.Medium, mono = true),
                                        color = if (lang == "jsx") Color(0xFF6D28D9) else Color(0xFF0369A1)
                                    )
                                }
                                Text(
                                    title,
                                    style = txt(11.5f, 16f, mono = true),
                                    color = Color(0xFF171717),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Box(
                                Modifier
                                    .size(306.dp)
                                    .padding(bottom = 10.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, Color(0xFFECECEC), RoundedCornerShape(10.dp))
                            ) {
                                PreviewContent(lang, html)
                            }
                        }
                    }
                }
            }
        }

        /* code left, live page right */
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .height(158.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.bgSecondary)
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp)
            ) {
                Text(
                    code.take(typed) + if (!done) "▍" else "",
                    style = txt(9.5f, 13f, mono = true),
                    color = p.textSecondary,
                    softWrap = true
                )
            }

            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .height(158.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (ready) Color.White else p.bgSecondary)
                    .border(1.dp, p.border, RoundedCornerShape(8.dp))
            ) {
                if (ready) {
                    /* the two demo samples render natively, so they always fit
                       the frame exactly on both axes */
                    Box(Modifier.fillMaxSize()) {
                        PreviewContent(lang, html)
                    }
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CompilingRow()
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveBadge(ready: Boolean) {
    val p = Tok
    val pulse = rememberInfiniteTransition(label = "live")
    val a by pulse.animateFloat(
        0.35f, 1f,
        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "a"
    )
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (ready) Color(0xFFECFDF5) else p.bgSecondary)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(
                    (if (ready) Color(0xFF059669) else p.iconTertiary)
                        .copy(alpha = if (ready) 1f else a)
                )
        )
        Text(
            if (ready) "实时" else "编译中",
            style = txt(9.5f, 12f, FontWeight.Medium),
            color = if (ready) Color(0xFF059669) else p.textTertiary
        )
    }
}

@Composable
private fun CompilingRow() {
    val p = Tok
    val t = rememberInfiniteTransition(label = "compile")
    val a by t.animateFloat(
        0.25f, 0.85f,
        infiniteRepeatable(tween(820, easing = LinearEasing), RepeatMode.Reverse),
        label = "a"
    )
    Text(
        "正在编译…",
        style = txt(11.5f, 16f),
        color = p.textTertiary.copy(alpha = a)
    )
}

/* ── native samples: pixel-perfect inside any frame ───────────────────── */

@Composable
private fun PreviewContent(lang: String, html: String) {
    if (html.isBlank()) {
        if (lang == "jsx") PreviewJsxSample() else PreviewHeroSample()
        return
    }
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AndroidColor.WHITE)
                settings.javaScriptEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.textZoom = 100
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun onReceivedSslError(
                        view: WebView?,
                        handler: android.webkit.SslErrorHandler,
                        error: android.net.http.SslError,
                    ) {
                        handler.proceed()
                    }
                }
                loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
            }
        },
        update = { it.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null) },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun PreviewJsxSample() {
    val p = Tok
    var dark by remember { mutableStateOf(true) }
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFFAFAFA))
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, Color(0xFFECECEC), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Dark mode", style = txt(13f, 18f, FontWeight.Medium), color = Color(0xFF111111))
                Text("跟随根节点的主题类", style = txt(10.5f, 15f), color = Color(0xFF8A8A8A))
            }
            Box(
                Modifier
                    .size(width = 38.dp, height = 22.dp)
                    .clip(CircleShape)
                    .background(if (dark) Color(0xFF111111) else Color(0xFFD4D4D4))
                    .clickable { dark = !dark },
                contentAlignment = if (dark) Alignment.CenterEnd else Alignment.CenterStart
            ) {
                Box(
                    Modifier
                        .padding(3.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }
    }
}

@Composable
internal fun PreviewHeroSample() {
    Column(
        Modifier
            .fillMaxSize()
            .background(
                androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Color(0xFFF4F4F5), Color(0xFFEDEDEF))
                )
            )
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "Ship faster with tokens",
            style = txt(16f, 21f, FontWeight.SemiBold),
            color = Color(0xFF0F0F0F)
        )
        Text(
            "One registry, every surface.",
            style = txt(11f, 16f),
            color = Color(0xFF8A8A8A),
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
        )
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0F0F0F))
                .padding(horizontal = 13.dp, vertical = 7.dp)
        ) {
            Text("Get started", style = txt(11f, 15f, FontWeight.Medium), color = Color.White)
        }
    }
}
