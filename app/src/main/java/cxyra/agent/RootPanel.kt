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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

/**
 * Root 能力面板：检测状态、root 专属能力开关、本机 adb 端口。
 * 未获得 root 时只显示检测结果与引导，不提供任何越权操作。
 */
@Composable
fun RootPanel() {
    val p = Tok
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        RootCapability.probe()
        RootCapability.refreshAccessibility(ctx)
    }

    val rooted = RootCapability.rooted
    val tone = when (RootCapability.state) {
        "rooted" -> Color(0xFF16A34A)
        "denied" -> Color(0xFFDC2626)
        else -> p.textTertiary
    }
    val statusText = when (RootCapability.state) {
        "rooted" -> if (en) "Root granted" else "已获得 root"
        "denied" -> if (en) "No root" else "没有 root"
        else -> if (en) "Checking" else "检测中"
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp)) {
            Text(
                if (en) "Root" else "Root 权限",
                style = cxyra.agent.ui.Body2Medium, color = p.textSecondary
            )
        }

        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.bgSecondary)
                .border(1.dp, p.border.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(tone))
                Spacer(Modifier.width(7.dp))
                Text(
                    statusText,
                    style = txt(13f, 19f, FontWeight.Medium), color = tone,
                    modifier = Modifier.weight(1f)
                )
                if (busy) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp, color = Accent500
                    )
                }
            }
            Text(
                if (en)
                    "With root, Cxyra can run privileged commands, enable Accessibility automatically, and connect adb over 127.0.0.1 — no network needed."
                else
                    "获得 root 后，Cxyra 可执行特权命令、自动开启无障碍，并通过 127.0.0.1 连接 adbd —— 完全不需要网络。",
                style = txt(11f, 16f), color = p.textTertiary
            )

            if (rooted) {
                RootRow(
                    if (en) "Accessibility" else "无障碍服务",
                    if (RootCapability.accessibilityOn) (if (en) "On" else "已开启") else (if (en) "Off" else "未开启"),
                    RootCapability.accessibilityOn
                )
                RootRow(
                    if (en) "Local adb port" else "本机 adb 端口",
                    if (RootCapability.adbPort > 0) "127.0.0.1:${RootCapability.adbPort}" else (if (en) "Not available" else "未取得"),
                    RootCapability.adbPort > 0
                )
            }

            if (!rooted) {
                Text(
                    if (en)
                        "Grant superuser access to Cxyra in Magisk / KernelSU, then tap Retry."
                    else
                        "请在 Magisk / KernelSU 里给 Cxyra 授权超级用户，然后点「重新检测」。",
                    style = txt(10.5f, 15f), color = p.textTertiary
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RootButton(
                    if (busy) (if (en) "Working…" else "处理中…")
                    else if (rooted) (if (en) "Apply all" else "一键配置")
                    else (if (en) "Retry" else "重新检测"),
                    primary = true,
                    enabled = !busy
                ) {
                    busy = true
                    msg = ""
                    RootCapability.launchApply(ctx) { ok ->
                        busy = false
                        msg = if (ok) RootCapability.lastMessage
                        else if (en) "Root not available" else "没有获得 root 权限"
                    }
                }
            }

            if (msg.isNotBlank()) {
                Text(msg, style = txt(10.5f, 15f), color = p.textTertiary)
            }
        }
    }
}

@Composable
private fun RootRow(label: String, value: String, ok: Boolean) {
    val p = Tok
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = txt(11.5f, 16f), color = p.textSecondary, modifier = Modifier.weight(1f))
        Text(
            value,
            style = txt(11f, 15f, mono = true),
            color = if (ok) Color(0xFF16A34A) else p.textTertiary
        )
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.6f)))
}

@Composable
private fun RootButton(label: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    !enabled -> p.bgTertiary
                    primary -> p.textPrimary
                    else -> p.bgPrimary
                }
            )
            .border(1.dp, if (primary && enabled) p.textPrimary else p.border, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            style = txt(11f, 15f, FontWeight.Medium),
            color = when {
                !enabled -> p.textTertiary
                primary -> p.bgPrimary
                else -> p.textPrimary
            }
        )
    }
}
