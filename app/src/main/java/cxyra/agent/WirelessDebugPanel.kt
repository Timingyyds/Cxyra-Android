package cxyra.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.delay

/**
 * 无线调试面板：一键打开无线调试 → 无障碍自动读取配对码/端口 → 自动配对并连接。
 */
@Composable
fun WirelessDebugPanel(state: AppState) {
    val ctx = LocalContext.current
    val p = Tok
    var a11y by remember { mutableStateOf(WirelessDebug.isAccessibilityEnabled(ctx)) }

    LaunchedEffect(state.wirelessDebugOpen) {
        while (state.wirelessDebugOpen) {
            a11y = WirelessDebug.isAccessibilityEnabled(ctx)
            if (WirelessDebug.consumeAutoPairRequest()) {
                WirelessDebug.pairAndConnect(ctx)
            }
            delay(400)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable { state.wirelessDebugOpen = false },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.88f)
                .clip(RoundedCornerShape(20.dp))
                .background(p.bgPrimary)
                .clickable {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("无线调试", style = txt(17f, 22f, FontWeight.SemiBold), color = p.textPrimary)
            Text(
                "打开系统无线调试并点「使用配对码配对设备」，本应用会通过无障碍自动读取配对码并完成配对连接。",
                style = txt(11.5f, 16f),
                color = p.textTertiary,
            )

            StatusRow("无障碍服务", if (a11y) "已开启" else "未开启", a11y)
            StatusRow("配对码", if (WirelessDebug.pairingCode.isBlank()) "等待读取" else WirelessDebug.pairingCode, WirelessDebug.pairingCode.isNotBlank())
            StatusRow("配对端口", if (WirelessDebug.pairingPort == 0) "等待读取" else "${WirelessDebug.pairingPort}", WirelessDebug.pairingPort > 0)
            StatusRow("连接状态", WirelessDebug.status, WirelessDebug.connected)

            if (WirelessDebug.detail.isNotBlank()) {
                Text(
                    WirelessDebug.detail,
                    style = txt(10f, 14f),
                    color = p.textTertiary,
                    maxLines = 4,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("打开无线调试") { WirelessDebug.openWirelessSettings(ctx) }
                Pill(if (a11y) "无障碍已开启" else "开启无障碍") {
                    if (!a11y) WirelessDebug.openAccessibilitySettings(ctx)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(
                    if (WirelessDebug.busy) "处理中…" else "配对并连接",
                    primary = true,
                ) { WirelessDebug.pairAndConnect(ctx) }
                if (WirelessDebug.connected) {
                    Pill("断开") { WirelessDebug.disconnect() }
                } else {
                    Pill("关闭") { state.wirelessDebugOpen = false }
                }
            }
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String, ok: Boolean) {
    val p = Tok
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (ok) Accent500 else p.textTertiary.copy(alpha = 0.5f))
        )
        Text(
            label,
            style = txt(11.5f, 16f),
            color = p.textSecondary,
            modifier = Modifier.padding(start = 6.dp).weight(1f),
        )
        Text(value, style = txt(11.5f, 16f), color = if (ok) Accent500 else p.textTertiary)
    }
}

@Composable
private fun Pill(label: String, primary: Boolean = false, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (primary) p.textPrimary else p.bgSecondary)
            .border(1.dp, if (primary) Color.Transparent else p.border, RoundedCornerShape(999.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = txt(12f, 16f, FontWeight.Medium),
            color = if (primary) p.bgPrimary else p.textPrimary,
        )
    }
}
