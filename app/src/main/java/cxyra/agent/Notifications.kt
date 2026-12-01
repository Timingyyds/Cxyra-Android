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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 通知：1:1 对齐 HAR（21st.dev shugar/toast）的堆叠机制——
 * 多条通知重叠在右上角，最新的在前、旧的依次向后下移并缩小；
 * 关闭/自动消失都先播放退出动画再从列表移除；配色只用主题黑白，不区分颜色类型。
 */
@Composable
fun NotificationHost(state: AppState) {
    val items = state.notifications
    val scope = rememberCoroutineScope()
    val hiding = remember { mutableStateMapOf<NotifyItem, Boolean>() }

    /* 队列最旧的一条：3s 后播放退出动画再移除 */
    LaunchedEffect(items.size) {
        if (items.isEmpty()) return@LaunchedEffect
        delay(3000)
        val oldest = items.firstOrNull() ?: return@LaunchedEffect
        if (hiding[oldest] == true) return@LaunchedEffect
        hiding[oldest] = true
        delay(230)
        items.remove(oldest)
        hiding.remove(oldest)
    }

    fun dismiss(item: NotifyItem) {
        if (hiding[item] == true) return
        scope.launch {
            hiding[item] = true
            delay(230)
            state.notifications.remove(item)
            hiding.remove(item)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                // 与后台横幅一致：贴刘海/摄像头下沿 4dp，右侧留 4dp。
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End)
                )
                .padding(top = 4.dp, end = 4.dp)
                .widthIn(max = 196.dp)
        ) {
            val shown = items.takeLast(3)
            shown.forEachIndexed { index, item ->
                val depth = shown.lastIndex - index
                AnimatedVisibility(
                    visible = hiding[item] != true,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .zIndex((10 - depth).toFloat())
                        .offset(y = (depth * 9).dp)
                        .scale(1f - depth * 0.045f),
                    enter = slideInVertically(tween(240)) { -it / 2 } + fadeIn(tween(200)),
                    exit = slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(180)),
                ) {
                    NotificationCard(item, state, onDismiss = { dismiss(item) })
                }
            }
        }
    }
}

@Composable
private fun NotificationCard(item: NotifyItem, state: AppState, onDismiss: () -> Unit) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(menuGlassBackground(state, RoundedCornerShape(12.dp)))
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .shadow(
                8.dp, RoundedCornerShape(12.dp), clip = false,
                ambientColor = Color(0x1A000000), spotColor = Color(0x14000000)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                style = txt(12.5f, 17f, FontWeight.Medium),
                color = p.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.body.isNotBlank()) {
                Text(
                    item.body,
                    style = txt(11f, 15f),
                    color = p.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Icon(IcCloseX, 13.dp, p.textSecondary)
        }
    }
}