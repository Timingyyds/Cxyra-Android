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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.IcExpand
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 虚拟屏浮窗。
 *
 * 显示条件（修复「AI 已经在操作虚拟屏，屏幕上却看不到」）：
 * - 这个对话确实发起过虚拟屏操作（ownerSession 非空，且属于当前对话）；
 * - 只要 AI 在看/动这块屏就显示；即使还没收到第一帧，也显示占位与状态，
 *   而不是整块消失让人以为没生效。
 *
 * 其它规则：
 * - 鼠标画在浮窗画面内部（虚拟屏坐标），绝不跑到主屏幕；
 * - 画面可直接点/拖，等于点击/滑动虚拟屏；
 * - 顶部条拖动移动窗口，可放大、收起、关闭（关闭后留小胶囊可再打开）。
 */
@Composable
fun VirtualScreenOverlay(state: AppState) {
    /*
     * 显示条件（用户要求：没真正用到虚拟屏就绝对别冒出来）：
     *   1. AI 必须在执行中；
     *   2. 本轮必须**真的操作过**虚拟屏（touchedThisTurn）——
     *      以前完全没有这条判断，只要 AI 干活、屏又有画面就一直挂着，
     *      用户根本没调用虚拟屏也照样显示，非常吵；
     *   3. 必须有完整画面，纯色空白帧（应用没真正在这块屏上绘制）不显示。
     */
    if (!state.working) return
    if (!VirtualDisplayController.touchedThisTurn) return

    val frameNow = VirtualDisplayController.frame ?: return
    if (VirtualDisplayController.isBlankFrame(frameNow)) return

    // 执行中：谁在跑就归谁（root + adb_shell 路径漏记也能补上）
    val selfId = state.selectedSessionId
        .ifBlank { state.agent?.currentSessionId.orEmpty() }
        .ifBlank { state.agent?.engine?.sessionId.orEmpty() }
    if (selfId.isNotBlank()) VirtualDisplayController.ownerSession = selfId

    // 归属仍是别的对话（切换会话瞬间）就不显示
    val owner = VirtualDisplayController.ownerSession
    val mine = setOfNotNull(
        state.selectedSessionId.takeIf { it.isNotBlank() },
        state.agent?.currentSessionId?.takeIf { it.isNotBlank() },
        state.agent?.engine?.sessionId?.takeIf { it.isNotBlank() },
    )
    if (owner.isNotBlank() && mine.isNotEmpty() && owner !in mine) return

    val p = Tok
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var closed by remember { mutableStateOf(false) }
    var offset by remember { mutableStateOf(IntOffset.Zero) }
    var hint by remember { mutableStateOf("") }

    LaunchedEffect(expanded) { VirtualDisplayController.overlayExpanded = expanded }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            VirtualDisplayController.overlayRect = null
            VirtualDisplayController.overlayExpanded = false
        }
    }

    if (closed) {
        Box(
            Modifier
                .padding(top = 54.dp, end = 10.dp)
                .size(32.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(p.bgSecondary.copy(alpha = 0.94f))
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .clickable { closed = false },
            contentAlignment = Alignment.Center
        ) {
            Text("屏", style = txt(11f, 15f), color = p.textSecondary)
        }
        return
    }

    val frame = frameNow
    val hasFrame = frame != null
    val blank = frame != null && VirtualDisplayController.isBlankFrame(frame)
    val statusText = when {
        VirtualDisplayController.displayId <= 0 -> "正在启动虚拟屏…"
        !hasFrame -> "已建屏，等待第一帧…"
        blank -> "应用还没在这块屏上绘制"
        else -> ""
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardW = maxWidth * if (expanded) 0.58f else 0.34f
        val aspect = if (hasFrame) {
            frame!!.height.toFloat() / frame.width.coerceAtLeast(1)
        } else 16f / 9f
        val imgH = (cardW * aspect).coerceAtMost(maxHeight * 0.62f)

        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 52.dp, end = 10.dp)
                .offset { offset }
                .width(cardW)
                .onGloballyPositioned { coords ->
                    val b = coords.boundsInWindow()
                    VirtualDisplayController.overlayRect = android.graphics.Rect(
                        b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()
                    )
                }
                .shadow(10.dp, RoundedCornerShape(10.dp))
                .clip(RoundedCornerShape(10.dp))
                .background(p.bgSecondary.copy(alpha = 0.96f))
                .border(1.dp, p.border, RoundedCornerShape(10.dp))
        ) {
            /* 顶部条：按住可移动窗口 */
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            offset += IntOffset(drag.x.roundToInt(), drag.y.roundToInt())
                        }
                    }
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    hint.ifBlank { "虚拟屏" },
                    style = txt(9.5f, 13f), color = p.textTertiary,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    Modifier.size(18.dp).clickable { expanded = !expanded },
                    contentAlignment = Alignment.Center
                ) { Icon(IcExpand, 11.dp, p.iconSecondary) }
                Spacer(Modifier.width(2.dp))
                Box(
                    Modifier.size(18.dp).clickable { closed = true },
                    contentAlignment = Alignment.Center
                ) { Icon(IcCloseX, 11.dp, p.iconSecondary) }
            }

            /* 画面：点=点击虚拟屏，拖=滑动虚拟屏；光标画在画面内部 */
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(imgH)
                    .background(Color.Black)
                    .pointerInput(Unit) {
                        detectTapGestures { pos ->
                            if (!hasFrame) return@detectTapGestures
                            val nx = pos.x / size.width.coerceAtLeast(1)
                            val ny = pos.y / size.height.coerceAtLeast(1)
                            scope.launch {
                                hint = "点击…"
                                val r = VirtualDisplayController.tapInside(nx, ny)
                                hint = if (r.startsWith("已")) "已点击" else "点击失败"
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        var sx = 0f
                        var sy = 0f
                        var dx = 0f
                        var dy = 0f
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        detectDragGestures(
                            onDragStart = { p0 -> sx = p0.x; sy = p0.y; dx = 0f; dy = 0f },
                            onDragEnd = {
                                if (!hasFrame || hypot(dx, dy) <= 8f) return@detectDragGestures
                                val x1 = sx
                                val y1 = sy
                                val x2 = sx + dx
                                val y2 = sy + dy
                                scope.launch {
                                    hint = "滑动…"
                                    val r = VirtualDisplayController.swipeInside(x1 / w, y1 / h, x2 / w, y2 / h)
                                    hint = if (r.startsWith("已")) "已滑动" else "滑动失败"
                                }
                            },
                        ) { change, drag ->
                            change.consume()
                            dx += drag.x
                            dy += drag.y
                        }
                    }
            ) {
                if (hasFrame) {
                    Image(
                        bitmap = frame!!.asImageBitmap(),
                        contentDescription = "虚拟屏画面",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(imgH),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            statusText,
                            style = txt(9.5f, 13f), color = Color(0xFF9CA3AF)
                        )
                    }
                }

                if (blank && statusText.isNotBlank()) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(statusText, style = txt(8.5f, 12f), color = Color(0xFFD1D5DB), maxLines = 1)
                    }
                }

                if (VirtualDisplayController.cursorVisible) {
                    Canvas(Modifier.fillMaxWidth().height(imgH)) {
                        val cx = VirtualDisplayController.cursorX * size.width
                        val cy = VirtualDisplayController.cursorY * size.height
                        drawCircle(
                            color = Color(0x552563EB),
                            radius = 9.dp.toPx(),
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.3.dp.toPx())
                        )
                        val s = 2.6.dp.toPx()
                        val path = Path().apply {
                            moveTo(cx, cy)
                            lineTo(cx, cy + s * 5.2f)
                            lineTo(cx + s * 1.4f, cy + s * 3.9f)
                            lineTo(cx + s * 2.4f, cy + s * 6.0f)
                            lineTo(cx + s * 3.3f, cy + s * 5.6f)
                            lineTo(cx + s * 2.3f, cy + s * 3.6f)
                            lineTo(cx + s * 4.0f, cy + s * 3.6f)
                            close()
                        }
                        drawPath(path, Color.White)
                        drawPath(path, Color(0xFF2563EB), style = Stroke(width = 1.1.dp.toPx()))
                    }
                }
            }
        }
    }
}
