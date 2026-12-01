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

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcPhone
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CallPhase { Off, Listening, Thinking, Speaking }

/**
 * 语音通话界面：
 * - 开始 / End 相互切换；End 之后仍停留在本界面，可直接再次开始；
 * - 进入即用离线 sherpa 识别，实时显示识别文字，静音 1.2 秒自动发给 AI；
 * - AI 回复用 sherpa-onnx VITS（aishell3，174 个音色）离线朗读，模型不可用回退系统 TTS；
 * - 朗读结束后自动重新开始聆听，支持连续多轮对话。
 */
@Composable
fun CallScreen(onClose: () -> Unit, state: AppState) {
    val p = Tok
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { onClose() }

    var phase by remember { mutableStateOf(CallPhase.Off) }
    var liveText by remember { mutableStateOf("") }
    var replyText by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("") }
    var seconds by remember { mutableIntStateOf(0) }
    var retries by remember { mutableIntStateOf(0) }
    var baseline by remember { mutableIntStateOf(0) }
    /* 系统不再弹授权框（永久拒绝）时，改用应用内引导去设置开启 */
    var permBlocked by remember { mutableStateOf(false) }

    val exchange = remember { MutableInteractionSource() }

    fun stopAll() {
        VoiceInput.stop()
        VoiceInput.stopBargeIn()
        VoiceTts.stop()
        state.stop()
        state.voiceCall = false
        phase = CallPhase.Off
    }

    lateinit var beginCaptureRef: () -> Unit

    fun startListening() {
        if (phase == CallPhase.Listening) return
        liveText = ""
        phase = CallPhase.Listening
        beginCaptureRef()
    }

    fun beginCapture() {
        VoiceInput.start(
            ctx = ctx,
            initialText = "",
            onText = { text ->
                // AI 说话时也保持监听，用于随时打断
                if (phase == CallPhase.Listening || phase == CallPhase.Speaking) liveText = text
            },
            onError = { msg ->
                if (phase == CallPhase.Listening) {
                    if (retries < 2) {
                        retries += 1
                        statusText = "重新连接麦克风…"
                        phase = CallPhase.Off
                        scope.launch {
                            delay(800)
                            if (state.voiceCall) startListening()
                        }
                    } else {
                        statusText = msg
                        phase = CallPhase.Off
                        state.notify("语音通话", msg, "warn")
                    }
                }
            },
            onDone = { /* 状态机自行控制，忽略被动结束回调 */ },
        )
    }

    beginCaptureRef = { beginCapture() }

    lateinit var startCallRef: () -> Unit
    val micPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCallRef()
        } else {
            statusText = "未授予麦克风权限，无法通话"
            state.voiceCall = false
            phase = CallPhase.Off
            val act = ctx.findActivity()
            val canAskAgain = act != null && ActivityCompat.shouldShowRequestPermissionRationale(
                act, android.Manifest.permission.RECORD_AUDIO
            )
            if (canAskAgain) {
                state.notify("需要录音权限", "允许麦克风后才能使用语音通话", "warn")
            } else {
                permBlocked = true
            }
        }
    }

    fun hasMicPermission(): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(
            ctx, android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun startCall() {
        // 没有录音权限时先拉起系统授权框，不要在无权限状态下硬启动识别
        if (!hasMicPermission()) {
            micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
            return
        }
        retries = 0
        seconds = 0
        liveText = ""
        replyText = ""
        statusText = ""
        state.voiceCall = true
        startListening()
    }
    startCallRef = { startCall() }

    fun endCall() {
        stopAll()
        statusText = appText("通话已结束")
    }

    /* 进入通话：先拿录音权限，授权回调里再真正开始 */
    LaunchedEffect(Unit) {
        state.voiceCall = true
        startCall()
        // 预热系统 TTS：引擎加载 + 0 音量空跑，首字延迟压到 100–300ms
        VoiceTts.warmUp(ctx)
    }

    DisposableEffect(Unit) {
        onDispose {
            VoiceInput.stop()
            VoiceTts.stop()
            state.voiceCall = false
        }
    }

    /* 计时 */
    LaunchedEffect(phase) {
        while (phase != CallPhase.Off) {
            delay(1_000)
            seconds += 1
        }
    }

    /* 静音判停 → 发送（0.5 秒） */
    LaunchedEffect(liveText, phase) {
        if (phase != CallPhase.Listening || liveText.isBlank()) return@LaunchedEffect
        delay(500)
        if (phase != CallPhase.Listening) return@LaunchedEffect
        val text = liveText.trim()
        if (text.isBlank()) return@LaunchedEffect
        liveText = ""
        phase = CallPhase.Thinking
        VoiceInput.stop()
        baseline = state.turns.size
        state.send(text)
    }

    /* AI 回复完成 → 朗读（同时保持监听，可被打断）→ 继续聆听 */
    LaunchedEffect(state.working, state.turns.size, phase) {
        if (phase != CallPhase.Thinking) return@LaunchedEffect
        if (state.working) return@LaunchedEffect
        delay(400)
        if (phase != CallPhase.Thinking || state.working) return@LaunchedEffect
        // 本轮回复在 streamedText 里；turns[baseline].answerText 要到下一轮才归档
        val reply = state.streamedText.trim()
            .ifBlank { state.turns.getOrNull(baseline)?.answerText?.trim().orEmpty() }
        if (reply.isEmpty()) {
            if (state.turns.size <= baseline) {
                statusText = "没有收到回复，请再说一次"
                phase = CallPhase.Off
                state.voiceCall = false
            } else {
                startListening()
            }
            return@LaunchedEffect
        }
        replyText = reply
        phase = CallPhase.Speaking
        liveText = ""
        // 朗读期间不跑语音识别（避免把自己的声音当新问题），只用麦克风能量判断插话
        VoiceInput.startBargeIn(ctx) {
            if (phase == CallPhase.Speaking) {
                VoiceTts.stop()
                replyText = ""
                phase = CallPhase.Listening
                startListening()
            }
        }
        VoiceTts.speak(ctx, reply) {
            if (phase == CallPhase.Speaking) {
                replyText = ""
                liveText = ""
                VoiceInput.stopBargeIn()
                startListening()
            }
        }
    }

    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.30f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse-a",
    )

    val status = when (phase) {
        CallPhase.Off -> appText(statusText.ifBlank { "点击开始通话" })
        CallPhase.Listening -> appText("正在聆听…")
        CallPhase.Thinking -> appText("正在思考…")
        CallPhase.Speaking -> appText("AI 正在说话…")
    }

    /* AI 说话时随音量强弱收缩：声音越大越接近原大小，停顿/轻声时收缩更多 */
    val speakingScale = 0.70f + 0.28f * VoiceTts.amplitude.coerceIn(0f, 1f)
    val logoScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = when (phase) {
            CallPhase.Speaking -> speakingScale
            CallPhase.Thinking -> 0.90f
            else -> 1f
        },
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = if (phase == CallPhase.Speaking) 90 else 420,
            easing = androidx.compose.animation.core.FastOutSlowInEasing,
        ),
        label = "logoScale",
    )

    Box(Modifier.fillMaxSize().background(p.bgFull)) {
        LogoBurst(
            replayKey = 0,
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.88f)
                .aspectRatio(1f)
                .graphicsLayer {
                    scaleX = logoScale
                    scaleY = logoScale
                },
        )

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (phase == CallPhase.Off) p.textTertiary.copy(alpha = 0.5f)
                            else p.textPrimary.copy(alpha = pulse)
                        )
                )
                Text(
                    if (phase == CallPhase.Off) status else "$status  ${formatClock(seconds)}",
                    style = txt(12f, 17f),
                    color = p.textSecondary,
                )
            }
            /* 开始 / End 切换 */
            Row(
                Modifier
                    .height(46.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (phase == CallPhase.Off) p.textPrimary else Color(0xFFDC2626))
                    .clickable(interactionSource = exchange, indication = null) {
                        if (phase == CallPhase.Off) {
                            startCall()
                        } else {
                            endCall()
                        }
                    }
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(IcPhone, 17.dp, p.bgPrimary)
                Text(
                    if (phase == CallPhase.Off) appText("开始通话") else "End",
                    style = txt(14f, 19f, FontWeight.Medium),
                    color = p.bgPrimary,
                )
            }
        }
    }

    /* 麦克风被永久拒绝：系统不会再弹授权框，引导去应用设置开启 */
    if (permBlocked) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { permBlocked = false },
            containerColor = p.bgPrimary,
            titleContentColor = p.textPrimary,
            textContentColor = p.textSecondary,
            title = { Text(appText("需要麦克风权限"), style = txt(16f, 22f, FontWeight.SemiBold)) },
            text = {
                Text(
                    appText("通话需要录音权限。系统已不再弹出授权框，请到应用设置中打开「麦克风」，再回到这里开始通话。"),
                    style = txt(13f, 20f),
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    permBlocked = false
                    val intent = android.content.Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", ctx.packageName, null),
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { ctx.startActivity(intent) }
                }) {
                    Text(appText("去设置"), style = txt(14f, 20f, FontWeight.Medium), color = Accent500)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { permBlocked = false }) {
                    Text(appText("取消"), style = txt(14f, 20f, FontWeight.Medium), color = p.textSecondary)
                }
            },
        )
    }
}

/** 向上找到宿主 Activity（权限 rationale 判断需要 Activity）。 */
private fun android.content.Context.findActivity(): android.app.Activity? {
    var c: android.content.Context = this
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}

private fun formatClock(total: Int): String {
    val m = total / 60
    val s = total % 60
    return "%02d:%02d".format(m, s)
}
