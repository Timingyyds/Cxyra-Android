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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Body2Medium
import cxyra.agent.ui.Caption2Medium
import cxyra.agent.ui.Tok
import cxyra.agent.ui.liquid.vibrancy
import cxyra.agent.ui.txt
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.blur as miuixBlur
import top.yukonga.miuix.kmp.blur.drawBackdrop

/**
 * 左侧栏内嵌的登录区：账号授权点击后展开在两行按钮之间，
 * 包含 GitHub 设备码登录与仓库源码下载。
 */
@Composable
fun SidebarGitHubPanel(state: AppState) {
    val p = Tok
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var device by remember { mutableStateOf<GitHub.DeviceCode?>(null) }
    var status by remember { mutableStateOf("") }
    var repo by remember { mutableStateOf("") }
    var dlBusy by remember { mutableStateOf(false) }
    var dlStatus by remember { mutableStateOf("") }

    /* 与聊天框同源的液体玻璃：同 backdrop + vibrancy + blur；
       不使用折射透镜/边缘高光（侧栏在 backdrop 覆盖范围外，会在四周折射出一圈灰色） */
    val shape = RoundedCornerShape(10.dp)
    val backdrop = state.glassBackdrop
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (android.os.Build.VERSION.SDK_INT >= 33 && backdrop != null)
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { shape },
                        effects = {
                            vibrancy()
                            miuixBlur(4.dp.toPx(), 4.dp.toPx())
                        },
                        onDrawSurface = {
                            drawRect(
                                if (p.isDark) p.bgPrimary.copy(alpha = 0.66f)
                                else Color.White.copy(alpha = 0.66f)
                            )
                        },
                    )
                else Modifier.background(p.bgSecondary, shape)
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (GitHub.loggedIn) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "@${GitHub.login}",
                        style = Body2Medium, color = p.textPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "已授权 · AI 可管理你的仓库",
                        style = Caption2Medium, color = p.textSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                MiniButton("退出") {
                    GitHub.logout()
                    device = null
                    status = ""
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("GitHub 未登录", style = Body2Medium, color = p.textPrimary, maxLines = 1)
                    Text(
                        "登录后 AI 可直接管理仓库",
                        style = Caption2Medium, color = p.textSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                MiniButton(if (busy) "请稍候" else "登录") {
                    if (!busy) {
                        busy = true
                        status = "正在获取设备码…"
                        device = null
                        scope.launch {
                            try {
                                val d = GitHub.startDeviceFlow()
                                device = d
                                status = "等待你在浏览器中确认授权…"
                                openUrl(ctx, d.verificationUri)
                                GitHub.awaitDeviceToken(d) { status = it }
                                status = "登录成功"
                                device = null
                            } catch (e: Exception) {
                                status = "登录失败：" + (e.message ?: "")
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
            device?.let { d ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        d.userCode,
                        style = txt(15f, 19f, FontWeight.Medium, mono = true),
                        color = Accent500,
                        maxLines = 1
                    )
                    MiniButton("打开授权页") { openUrl(ctx, d.verificationUri) }
                }
            }
            if (status.isNotBlank()) {
                Text(
                    status,
                    style = txt(9.5f, 13f),
                    color = p.textTertiary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.8f)))

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(p.bgPrimary)
                    .border(1.dp, p.border, RoundedCornerShape(7.dp))
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                BasicTextField(
                    value = repo,
                    onValueChange = { repo = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = p.textPrimary,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (repo.isBlank()) {
                            Text(
                                "owner/repo",
                                style = txt(11f, 14f),
                                color = p.textTertiary,
                                maxLines = 1
                            )
                        }
                        inner()
                    }
                )
            }
            MiniButton(if (dlBusy) "下载中" else "下载") {
                if (!dlBusy) {
                    val slug = repo.trim()
                        .removePrefix("https://github.com/")
                        .removePrefix("http://github.com/")
                        .removeSuffix(".git")
                        .trim('/')
                    val parts = slug.split('/')
                    if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) {
                        dlStatus = "填 owner/repo"
                    } else {
                        dlBusy = true
                        dlStatus = "下载中…"
                        scope.launch {
                            try {
                                val dest = java.io.File(
                                    cxyra.agent.agent.AgentConfig.workspace,
                                    "GitHub/${parts[0]}-${parts[1]}"
                                )
                                GitHub.downloadRepo(parts[0], parts[1], null, dest) { dlStatus = it }
                                dlStatus = "已存到 " + dest.absolutePath
                            } catch (e: Exception) {
                                dlStatus = "失败：" + (e.message ?: "")
                            } finally {
                                dlBusy = false
                            }
                        }
                    }
                }
            }
        }
        if (dlStatus.isNotBlank()) {
            Text(
                dlStatus,
                style = txt(9.5f, 13f),
                color = p.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MiniButton(label: String, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(p.bgPrimary)
            .border(1.dp, p.border, RoundedCornerShape(7.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = txt(10.5f, 14f), color = p.textPrimary, maxLines = 1)
    }
}

private fun openUrl(ctx: android.content.Context, url: String) {
    runCatching {
        ctx.startActivity(
            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        android.widget.Toast.makeText(ctx, "无法打开浏览器：$url", android.widget.Toast.LENGTH_SHORT).show()
    }
}
