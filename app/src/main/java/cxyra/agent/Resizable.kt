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

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Tok

/** 拖动命中区高度（触摸目标）；可见细线仍是 1px。 */
private val HANDLE_HIT_DP = 24.dp

/**
 * 可拖动分栏（对齐 chatcn.dev Resizable 规格，适配成手机上下分栏）。
 *
 * 规格要点：
 *  - 分隔线常态 **1px** 细线，拖动时变 **3px**（用 scaleY 变换，不改布局）；
 *  - 面板尺寸同时支持**百分比**与**像素**约束：百分比决定初始位置，
 *    像素下限保证窄屏也压不没；
 *  - 拖动过程**不做任何动画**，实时跟手；
 *  - 触摸命中区比可见细线宽（视觉 1px，手指命中 24dp）。
 */
@Composable
fun ResizableVerticalSplit(
    top: @Composable () -> Unit,
    bottom: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    defaultTopPercent: Float = 45f,
    topMinDp: Dp = 96.dp,
    bottomMinDp: Dp = 96.dp,
    onSplitChange: ((Float) -> Unit)? = null,
) {
    val p = Tok
    val density = LocalDensity.current
    val lineColor = p.border

    BoxWithConstraints(modifier.fillMaxSize()) {
        val totalPx = with(density) { maxHeight.toPx() }
        val handlePx = with(density) { HANDLE_HIT_DP.toPx() }
        val minTopPx = with(density) { topMinDp.toPx() }
        val minBottomPx = with(density) { bottomMinDp.toPx() }
        val maxTopPx = (totalPx - minBottomPx - handlePx).coerceAtLeast(minTopPx)

        var topPx by remember(totalPx) {
            mutableStateOf(
                (totalPx * (defaultTopPercent.coerceIn(10f, 90f) / 100f))
                    .coerceIn(minTopPx, maxTopPx)
            )
        }
        var dragging by remember { mutableStateOf(false) }
        val shownTop = topPx.coerceIn(minTopPx, maxTopPx)

        Column(Modifier.fillMaxSize()) {
            /* 上：文件树 */
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(with(density) { shownTop.toDp() })
            ) { top() }

            /* 分隔线：视觉 1px，拖动中 3px；命中区 24dp */
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(HANDLE_HIT_DP)
                    .pointerInput(totalPx, minTopPx, maxTopPx) {
                        detectDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                        ) { change, dragAmount ->
                            change.consume()
                            val next = (topPx + dragAmount.y).coerceIn(minTopPx, maxTopPx)
                            topPx = next
                            onSplitChange?.invoke(
                                if (totalPx > 0f) next / totalPx * 100f else defaultTopPercent
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .graphicsLayer { scaleY = if (dragging) 3f else 1f }
                        .background(
                            if (dragging) lineColor.copy(alpha = 0.55f)
                            else lineColor.copy(alpha = 0.75f)
                        )
                )
                /* 拖动中在细线中央加一小段握把，明确可拖动 */
                if (dragging) {
                    Box(
                        Modifier
                            .height(3.dp)
                            .fillMaxWidth(0.18f)
                            .background(lineColor.copy(alpha = 0.9f), RoundedCornerShape(2.dp))
                    )
                }
            }

            /* 下：代码预览 */
            Box(Modifier.fillMaxWidth().weight(1f)) { bottom() }
        }
    }
}