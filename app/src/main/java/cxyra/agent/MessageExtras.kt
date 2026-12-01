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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcAlertTriangle
import cxyra.agent.ui.IcCheckL
import cxyra.agent.ui.IcChevronDown
import cxyra.agent.ui.IcChevronRight
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.delay

/* ════════════════════ AI 回复失败提示 ════════════════════ */

/** 失败种类：每种只给出真正能修复它的动作。 */
enum class MsgErrorKind { NETWORK, RATE_LIMIT, CONTEXT, FILTERED, GENERIC }

/**
 * 回复失败块（按 chatcn message-error 规格）：
 * 上方保留已生成的部分内容，下方给出「怎么了」与修复动作；
 * 限流时带秒级倒计时，倒计时结束前重试按钮禁用并说明还剩多久。
 */
@Composable
fun MessageErrorBlock(
    kind: MsgErrorKind,
    details: String? = null,
    retryAt: Long = 0L,
    canRetry: Boolean = true,
    canSwitchModel: Boolean = true,
    onRetry: () -> Unit = {},
    onSwitchModel: () -> Unit = {},
    onNewChat: () -> Unit = {},
    onEdit: () -> Unit = {},
) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    var showDetails by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(kind, retryAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val remainSec = ((retryAt - now) / 1000L).coerceAtLeast(0)

    val title = when (kind) {
        MsgErrorKind.NETWORK -> if (en) "Connection lost" else "连接中断"
        MsgErrorKind.RATE_LIMIT -> if (en) "Rate limit reached" else "触发限流"
        MsgErrorKind.CONTEXT -> if (en) "This chat is too long" else "这个对话太长了"
        MsgErrorKind.FILTERED -> if (en) "Reply withheld" else "回复被拦截"
        MsgErrorKind.GENERIC -> if (en) "The reply failed" else "回复失败"
    }
    val description = when (kind) {
        MsgErrorKind.NETWORK -> if (en) "The request did not reach the model. Your messages are saved."
        else "请求没有送达模型，已发送的消息都还在。"
        MsgErrorKind.RATE_LIMIT -> if (en) "The provider is limiting requests. Retry when the countdown ends."
        else "服务商正在限流，倒计时结束后可重试。"
        MsgErrorKind.CONTEXT -> if (en) "The conversation exceeds the context window. Start a new chat or switch to a larger model."
        else "对话已超出上下文窗口，新建对话或换用更大窗口的模型。"
        MsgErrorKind.FILTERED -> if (en) "The provider withheld this reply. Edit the message and try again."
        else "服务商拦截了这条回复，修改一下提问再试。"
        MsgErrorKind.GENERIC -> if (en) "Something went wrong while generating the reply."
        else "生成回复时出现错误。"
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.bgSecondary)
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            /* 只有图标用红色，标题用文字说明发生了什么 */
            Icon(IcAlertTriangle, 13.dp, Color(0xFFDC2626))
            Spacer(Modifier.width(6.dp))
            Text(
                title,
                style = txt(12.5f, 17f, FontWeight.Medium),
                color = p.textPrimary,
                modifier = Modifier.weight(1f)
            )
            if (kind == MsgErrorKind.RATE_LIMIT && remainSec > 0) {
                Text(
                    "${remainSec}s",
                    style = txt(11f, 15f, mono = true),
                    color = p.textTertiary
                )
            }
        }
        Text(description, style = txt(11f, 16f), color = p.textTertiary)

        /* 修复动作：只显示该种类需要的 */
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val retryEnabled = canRetry && remainSec == 0L
            when (kind) {
                MsgErrorKind.NETWORK, MsgErrorKind.RATE_LIMIT, MsgErrorKind.GENERIC -> {
                    ErrAction(
                        if (kind == MsgErrorKind.RATE_LIMIT && remainSec > 0)
                            (if (en) "Retry in ${remainSec}s" else "${remainSec}s 后可重试")
                        else if (en) "Retry" else "重试",
                        primary = true, enabled = retryEnabled, onClick = onRetry
                    )
                    if (canSwitchModel) ErrAction(if (en) "Switch model" else "切换模型") { onSwitchModel() }
                }
                MsgErrorKind.CONTEXT -> {
                    ErrAction(if (en) "New chat" else "新建对话", primary = true) { onNewChat() }
                    if (canSwitchModel) ErrAction(if (en) "Switch model" else "切换模型") { onSwitchModel() }
                }
                MsgErrorKind.FILTERED -> {
                    ErrAction(if (en) "Edit message" else "修改提问", primary = true) { onEdit() }
                }
            }
        }

        if (!details.isNullOrBlank()) {
            Row(
                Modifier.clickable { showDetails = !showDetails },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (en) "Details" else "详细信息",
                    style = txt(9.5f, 13f), color = p.textTertiary
                )
                Icon(
                    IcChevronDown, 10.dp, p.textTertiary,
                    modifier = Modifier.graphicsLayer { rotationZ = if (showDetails) 180f else 0f }
                )
            }
            AnimatedVisibility(showDetails) {
                Text(
                    details,
                    style = txt(9.5f, 13f, mono = true),
                    color = p.textTertiary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ErrAction(label: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (primary && enabled) p.textPrimary else p.bgPrimary)
            .border(1.dp, if (primary && enabled) p.textPrimary else p.border, RoundedCornerShape(7.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            label,
            style = txt(10.5f, 14f, FontWeight.Medium),
            color = when {
                !enabled -> p.textTertiary
                primary -> p.bgPrimary
                else -> p.textPrimary
            }
        )
    }
}

