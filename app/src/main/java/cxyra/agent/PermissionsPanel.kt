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

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 权限中心：把程序真正需要的系统权限集中到一处，逐项显示「已授予 / 未授予」
 * 并给出该项对应的唯一动作。包括存储、后台运行、电池优化、无障碍、无线调试与 root。
 */
@Composable
fun PermissionsPanel() {
    val p = Tok
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    var tick by remember { mutableIntStateOf(0) }
    var rootState by remember { mutableStateOf(RootCapability.state) }
    var adbPort by remember { mutableStateOf(RootCapability.adbPort) }
    var busy by remember { mutableStateOf(false) }
    var showPair by remember { mutableStateOf(false) }
    /* 一键授权的逐项结果（权限名 → 是否成功），授权完成后才有内容 */
    var report by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    /*
     * 超级保活的界面状态。
     *
     * 初值走一次同步读（isEnabled/installed 都是 stat 文件，很快），
     * 之后只在开关操作完成时刷新 —— 不去轮询，避免每 1.2 秒读一次磁盘。
     */
    var keepAliveOn by remember { mutableStateOf(RootKeepAlive.isEnabled(ctx)) }
    /*
     * installed 的初值必须是 false，然后异步去问。
     *
     * 它现在要走 su 才能查（/data/adb 应用进不去），一次调用几百毫秒起步，
     * 首次还会弹授权框。放在 remember 初值里就是拿 Composition 线程去等 su，
     * 面板会白屏卡住 —— 必须扔到 IO 线程。
     */
    var installed by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    /*
     * ColorOS「允许完全后台行为」的真实状态。
     *
     * 三态：null = 判断不了（没 root / 非 OPPO）、true/false = 真实值。
     * 读它要走 su + grep 一个 system 私有目录下的 xml，几百毫秒起步，
     * **绝不能**放在组合里同步读，必须异步，且不能每帧都问。
     */
    var realFullBg by remember { mutableStateOf<Boolean?>(RootKeepAlive.colorOsFullBackground) }

    LaunchedEffect(Unit) {
        installed = withContext(kotlinx.coroutines.Dispatchers.IO) { RootKeepAlive.installed() }
        realFullBg = withContext(kotlinx.coroutines.Dispatchers.IO) {
            RootKeepAlive.refreshColorOsFullBackground()
        }
    }
    /*
     * 打开面板期间隔 8 秒重读一次真实状态。
     *
     * 不用 tick（1.2 秒）驱动：那是给磁盘/系统设置这类廉价查询用的，
     * 套在这个 su 查询上会变成每 1.2 秒起一次 su 子进程，纯属浪费电。
     * 8 秒足够跟上用户在系统设置里手动改开关的节奏。
     */
    LaunchedEffect(Unit) {
        while (true) {
            delay(8_000)
            realFullBg = withContext(kotlinx.coroutines.Dispatchers.IO) {
                RootKeepAlive.refreshColorOsFullBackground()
            }
        }
    }

    // 从系统设置返回后自动刷新
    LaunchedEffect(tick) {
        while (true) {
            delay(1200)
            tick++
        }
    }
    LaunchedEffect(tick) {
        rootState = if (RootCapability.state == "unknown") {
            if (RootCapability.probe()) "rooted" else "denied"
        } else RootCapability.state
        adbPort = RootCapability.adbPort
    }

    val storage = PermChecks.storageGranted()
    val background = PermChecks.backgroundAllowed(ctx)
    val battery = PermChecks.batteryIgnored(ctx)
    /*
     * 「完全允许后台行为」以系统里的**真实值**为准（realFullBg）。
     *
     * 读不到真实值时才退回 PermChecks 的估算 —— 那条路只判断
     * Doze 和冻结白名单，判不出真正的那个开关，但至少非 OPPO
     * 机器上不会一直报红。
     *
     * 之前这里直接用估算值，所以白名单写进去了就显示「已授权」，
     * 而用户眼睛看到的耗电管理仍然是关的 —— 就是这个偏差。
     */
    val fullyBackground = realFullBg ?: PermChecks.fullyBackgroundAllowed(ctx)
    val showFully = PermChecks.isColorOs()
    val a11y = PermChecks.accessibilityEnabled(ctx)
    val wireless = WirelessDebug.connected
    val rooted = rootState == "rooted"
    val grantedCount = listOf(storage, background, a11y, rooted).count { it }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp)) {
            Text(
                if (en) "Permissions" else "权限",
                style = cxyra.agent.ui.Body2Medium, color = p.textSecondary
            )
        }

        /* 权限列表：单卡片 + 分隔线 */
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(p.bgSecondary)
                .border(1.dp, p.border.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
        ) {
            PermRow(
                title = if (en) "Storage" else "存储",
                desc = if (en) "Read and write workspace files" else "读写工作区文件（所有文件访问）",
                granted = storage,
                actionLabel = if (storage) null else (if (en) "Grant" else "去授权")
            ) { PermActions.openStorage(ctx) }
            PermDivider()
            PermRow(
                title = if (en) "Background run" else "后台运行",
                desc = if (en) "Keep long tasks alive when the app is not in front"
                else "应用不在前台时继续执行长任务",
                granted = background,
                actionLabel = if (background) null else (if (en) "Open" else "去开启")
            ) { PermActions.openAppDetails(ctx) }
            PermDivider()
            PermRow(
                title = if (en) "Battery optimization" else "电池优化白名单",
                desc = if (en) "Avoid being killed during long tasks" else "避免长任务被系统中断",
                granted = battery,
                actionLabel = if (battery) null else (if (en) "Allow" else "去允许")
            ) { PermActions.openBattery(ctx) }
            /*
             * 「完全允许后台行为」—— 只在 ColorOS 系显示。
             *
             * 单独立一项的原因：它不是电池优化白名单。用户反馈过
             * 「白名单显示已授予，但设置里的耗电管理还是没完全允许」，
             * 因为 ColorOS 用 app freeze + 自己的白名单另管一套，
             * 两项可以一个开一个关。混在一起显示就会误导。
             */
            if (showFully) {
                PermDivider()
                PermRow(
                    title = if (en) "Unrestricted background" else "完全允许后台行为",
                    desc = if (en) "ColorOS battery manager must not freeze this app"
                    else "耗电管理里需设为「允许完全后台行为」，否则会被冻结",
                    granted = fullyBackground,
                    actionLabel = if (fullyBackground) null else (if (en) "Fix" else "去允许")
                ) {
                    /*
                     * 有 root 就直接写那个开关本身（不是写别处再猜），
                     * 没有 root 才跳系统设置 —— 让用户自己翻四层菜单太麻烦。
                     *
                     * 写完必须回读真实状态：写文件可能因 SELinux 或
                     * SharedPreferences 缓存而没生效，不能写完就说成功了。
                     */
                    if (rooted) {
                        Thread {
                            RootKeepAlive.grantFullBackground()
                            val now = RootKeepAlive.refreshColorOsFullBackground()
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                realFullBg = now
                                tick++
                            }
                        }.apply { isDaemon = true }.start()
                    } else {
                        PermActions.openAppDetails(ctx)
                    }
                }
            }
            PermDivider()
            PermRow(
                title = if (en) "Accessibility" else "无障碍服务",
                desc = if (en) "Read on-screen controls for phone control and automation"
                else "读取界面控件，用于手机控制与自动化",
                granted = a11y,
                actionLabel = if (a11y) null else (if (en) "Enable" else "去开启")
            ) { PermActions.openAccessibility(ctx) }
            PermDivider()
            PermRow(
                title = if (en) "Wireless debugging" else "无线调试",
                desc = when {
                    wireless -> if (en) "Connected: ${WirelessDebug.detail}" else "已连接：${WirelessDebug.detail}"
                    adbPort > 0 -> if (en) "Local port 127.0.0.1:$adbPort" else "本机端口 127.0.0.1:$adbPort"
                    else -> if (en) "Open the system panel, enable and pair manually, then come back"
                    else "去系统面板手动开启并配对，然后回到这里"
                },
                granted = wireless,
                actionLabel = when {
                    wireless -> null
                    else -> if (en) "Open panel" else "去开启"
                }
            ) {
                /*
                 * 不再用 root 强制写 adbd / 配对状态。
                 *
                 * 强制开启会绕过用户确认，而且部分机型被强拉起 adbd 后
                 * 开发者设置会直接崩掉。改成跳系统「无线调试」面板，
                 * 由用户手动打开并配对，回来这里再填配对码。
                 */
                showPair = true
                cxyra.agent.WirelessDebug.openWirelessSettings(ctx)
            }

            if (!wireless && !rooted && showPair) {
                WirelessPairForm(ctx) { tick++ }
            }

            PermDivider()
            PermRow(
                title = if (en) "Root" else "Root",
                desc = when {
                    rooted && adbPort > 0 -> if (en) "Granted, local adb $adbPort"
                    else "授予后将自动就绪，走 127.0.0.1 无需网络"
                    rooted -> if (en) "Granted" else "已获得 root"
                    else -> if (en) "Optional: privileged commands and automatic setup"
                    else "可选：特权命令与自动化配置"
                },
                granted = rooted,
                actionLabel = when {
                    rooted -> null
                    rootState == "denied" -> if (en) "Retry" else "重新检测"
                    else -> if (en) "Check" else "检测"
                }
            ) {
                busy = true
                RootCapability.launchApply(ctx) { ok ->
                    busy = false
                    rootState = if (ok) "rooted" else "denied"
                    adbPort = RootCapability.adbPort
                    tick++
                }
            }

            PermDivider()
            /*
             * 超级保活开关。
             *
             * 放开关而不是「去开启」按钮：它是个持续生效的策略，
             * 得能关掉 —— 用户可能临时不想让它一直占着后台地位。
             *
             * 没有 root 时整行置灰：这一项的能力全来自 root
             * （oom 豁免 + 开机脚本），没 root 点它只会失败，不如直接不给点。
             */
            KeepAliveRow(
                enabled = rooted,
                on = keepAliveOn,
                installing = installing,
                statusText = keepAliveStatus(en, rooted, keepAliveOn, installed),
            ) { want ->
                installing = true
                /*
                 * su 调用要几百毫秒到十几秒（首次会弹授权框），
                 * 必须放到主线程之外，否则整个面板卡住不响应。
                 */
                Thread {
                    if (want) RootKeepAlive.enable(ctx) else RootKeepAlive.disable(ctx)
                    installing = false
                    // Compose 状态只能在主线程改
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        keepAliveOn = RootKeepAlive.isEnabled(ctx)
                        installed = RootKeepAlive.installed()
                        tick++
                    }
                }.apply { isDaemon = true }.start()
            }
        }

        /* 一键授权：除了无线调试，其余能靠 root 拿到的权限一次办完 */
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (busy) p.bgTertiary else p.textPrimary)
                .clickable(enabled = !busy) {
                    busy = true
                    RootCapability.launchApply(ctx) { ok ->
                        busy = false
                        rootState = if (ok) "rooted" else "denied"
                        adbPort = RootCapability.adbPort
                        // 逐项结果与保活开关状态一起刷新
                        report = RootCapability.lastReport
                        keepAliveOn = RootKeepAlive.isEnabled(ctx)
                        installed = false  // 需要重新问一遍（走 su，交给下一帧的异步查询）
                        tick++
                    }
                }
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (busy) (if (en) "Setting up…" else "正在配置…")
                else if (en) "Grant everything root allows" else "一键授权（需要 root）",
                style = txt(12f, 17f, FontWeight.Medium),
                color = if (busy) p.textTertiary else p.bgPrimary
            )
        }

        /*
         * 逐项结果回显。
         *
         * 只给一个「成功/失败」的总结论没用：各 ROM 支持的命令并不一样
         * （比如本机就拒绝把应用设进 exempted 待机桶）。
         * 用户需要知道**到底哪一项没成**，而不是面对一个笼统的失败。
         */
        if (report.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.bgSecondary)
                    .border(1.dp, p.border.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                report.forEach { (name, ok) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(if (ok) Color(0xFF16A34A) else Color(0xFFE7000B))
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            name,
                            style = txt(10.5f, 15f),
                            color = p.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            if (ok) (if (en) "OK" else "已授权") else (if (en) "Failed" else "未成功"),
                            style = txt(10f, 14f),
                            color = if (ok) Color(0xFF16A34A) else Color(0xFFE7000B)
                        )
                    }
                }
            }
        }

        Text(
            if (en) "Wireless debugging is intentionally skipped: root reaches everything directly and restarting adbd can break developer settings on some ROMs."
            else "无线调试已跳过：有 root 时各项能力直接走 su，而重启 adbd 在部分机型会让开发者设置崩溃。",
            style = txt(10f, 14f), color = p.textTertiary,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

/**
 * 无线调试手动配对：系统「无线调试 → 使用配对码配对设备」会给出 6 位码与端口；
 * 这里直接输入即可完成配对与连接（本机 127.0.0.1，不依赖网络）。
 */
@Composable
private fun WirelessPairForm(ctx: android.content.Context, onDone: () -> Unit) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    var code by remember { mutableStateOf("") }
    var easePort by remember { mutableStateOf("") }
    var connPort by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxWidth()
            .background(p.bgTertiary.copy(alpha = 0.5f))
            .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            if (en) "In system settings open Wireless debugging → Pair device with pairing code. Enter the 6-digit code and the pairing port below."
            else "在系统设置里打开「无线调试 → 使用配对码配对设备」，把弹窗里的 6 位配对码与端口填到下面。",
            style = txt(10f, 14f), color = p.textTertiary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PermField(if (en) "Pairing code" else "配对码", code, Modifier.weight(1.2f)) { code = it.filter { c -> c.isDigit() }.take(6) }
            PermField(if (en) "Pairing port" else "配对端口", easePort, Modifier.weight(1f)) { easePort = it.filter { c -> c.isDigit() }.take(5) }
        }
        PermField(if (en) "Connection port (optional)" else "连接端口（可留空）", connPort, Modifier.fillMaxWidth()) {
            connPort = it.filter { c -> c.isDigit() }.take(5)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (busy) p.bgTertiary else p.textPrimary)
                    .clickable(enabled = !busy) {
                        if (code.length == 6 && easePort.length >= 4) {
                            busy = true
                            msg = if (en) "Pairing…" else "正在配对…"
                            WirelessDebug.pairWithCode(
                                ctx, code, easePort.toIntOrNull() ?: 0,
                                connPort.toIntOrNull() ?: 0,
                            ) { ok, info ->
                                busy = false
                                msg = info
                                if (ok) { onDone(); showPairReset(ok) }
                            }
                        } else {
                            msg = if (en) "Enter a 6-digit code and the pairing port" else "请填写 6 位配对码和配对端口"
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    if (busy) (if (en) "Pairing…" else "正在配对…") else (if (en) "Pair and connect" else "配对并连接"),
                    style = txt(10.5f, 15f, FontWeight.Medium),
                    color = if (busy) p.textTertiary else p.bgPrimary
                )
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(p.bgPrimary)
                    .border(1.dp, p.border, RoundedCornerShape(7.dp))
                    .clickable { WirelessDebug.openWirelessSettings(ctx) }
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Text(
                    if (en) "Open settings" else "打开系统设置",
                    style = txt(10.5f, 15f), color = p.textPrimary
                )
            }
        }
        if (msg.isNotBlank()) {
            Text(msg, style = txt(10f, 14f), color = p.textTertiary)
        }
    }
}

private fun showPairReset(ok: Boolean) { /* 由父级刷新状态 */ }

@Composable
private fun PermField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    val p = Tok
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = txt(9.5f, 13f), color = p.textTertiary)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(7.dp))
                .background(p.bgPrimary)
                .border(1.dp, p.border, RoundedCornerShape(7.dp))
                .padding(horizontal = 7.dp, vertical = 5.dp)
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = txt(11f, 15f, mono = true).copy(color = p.textPrimary),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(p.textPrimary),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PermRow(
    title: String,
    desc: String,
    granted: Boolean,
    actionLabel: String?,
    onClick: () -> Unit,
) {
    val p = Tok
    val tone = if (granted) Color(0xFF16A34A) else p.textTertiary
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = actionLabel != null) { onClick() }
            .padding(start = 8.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(tone))
                Spacer(Modifier.width(6.dp))
                Text(title, style = txt(12.5f, 18f, FontWeight.Medium), color = p.textPrimary)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (granted) (if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Granted" else "已授予")
                    else (if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Not granted" else "未授予"),
                    style = txt(9.5f, 13f), color = tone
                )
            }
            Text(
                desc,
                style = txt(10.5f, 15f), color = p.textTertiary,
                modifier = Modifier.padding(start = 12.dp, top = 1.dp)
            )
        }
        if (actionLabel != null) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(p.bgPrimary)
                    .border(1.dp, p.border, RoundedCornerShape(7.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    actionLabel,
                    style = txt(10.5f, 14f, FontWeight.Medium), color = p.textPrimary
                )
            }
        }
    }
}

/**
 * 「超级保活」开关行。
 *
 * 和上面的 PermRow 长得一样，但右边是**开关**不是按钮 ——
 * 它是个能一直开着的策略，能开就得能关。
 * 无 root 时整行置灰并说明原因：这一项的能力全来自 root，点了也只会失败。
 */
@Composable
private fun KeepAliveRow(
    enabled: Boolean,
    on: Boolean,
    installing: Boolean,
    statusText: String,
    onToggle: (Boolean) -> Unit,
) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    val tone = when {
        !enabled -> p.textTertiary
        on -> Color(0xFF16A34A)
        else -> p.textTertiary
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(tone))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (en) "Super keep-alive" else "超级保活",
                    style = txt(12.5f, 18f, FontWeight.Medium), color = p.textPrimary
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (installing) (if (en) "Working…" else "处理中…") else statusText,
                    style = txt(9.5f, 13f), color = tone
                )
            }
            Text(
                if (en) "Root survives being killed: LMK exemption plus a boot watchdog that restarts it in seconds"
                else "有 root 时杀不死：LMK 豁免 + 开机看门狗，被清掉数秒内自动拉起",
                style = txt(10.5f, 15f), color = p.textTertiary,
                modifier = Modifier.padding(start = 12.dp, top = 1.dp)
            )
        }
        SwitchBox(
            checked = on && enabled,
            enabled = enabled && !installing,
            onCheckedChange = onToggle
        )
    }
}

/** 开关本体：与引导页同一套画法，颜色跟主题走。 */
@Composable
private fun SwitchBox(checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val p = Tok
    val knob by androidx.compose.animation.core.animateDpAsState(
        if (checked) 20.dp else 2.dp,
        androidx.compose.animation.core.tween(160),
        label = "keepAliveKnob"
    )
    Box(
        Modifier
            .width(40.dp)
            .height(22.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (checked) p.textPrimary.copy(alpha = if (enabled) 1f else 0.55f)
                else p.bgTertiary
            )
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
    ) {
        Box(
            Modifier
                .offset(x = knob, y = 2.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(p.bgPrimary.copy(alpha = if (enabled) 1f else 0.75f))
        )
    }
}

/** 状态文案：把「有没有 root / 装没装成 / 开没开」翻译成一句人话。 */
private fun keepAliveStatus(en: Boolean, rooted: Boolean, on: Boolean, installed: Boolean): String = when {
    !rooted -> if (en) "Needs root" else "需要 root"
    on && installed -> if (en) "On" else "已开启"
    // flag 在但脚本没落地：多半是 /data/adb 写不进去，得让用户看见
    on && !installed -> if (en) "Script missing" else "脚本未就位"
    else -> if (en) "Off" else "已关闭"
}

@Composable
private fun PermDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Tok.border.copy(alpha = 0.6f))
    )
}

/** 权限状态检测与跳转（集中一处，避免各处重复实现）。 */
object PermChecks {
    fun storageGranted(): Boolean = runCatching {
        Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()
    }.getOrDefault(false)

    fun batteryIgnored(ctx: Context): Boolean = runCatching {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }.getOrDefault(false)

    /**
     * 「完全允许后台行为」—— 和电池优化白名单**不是**一回事。
     *
     * 踩过的坑：面板一直显示「电池优化白名单：已授予」，可系统设置里
     * 「耗电管理 → 允许完全后台行为」还是关着的。因为
     * isIgnoringBatteryOptimizations 只回答「Doze 会不会限制它」，
     * 而 ColorOS 那套冻结/后台管理是另一条独立链路（app freeze +
     * oplus_customize_app_freeze_whitelist），两者可以一个开一个不开。
     *
     * 所以单独做这一项检测，把两边都判上，才对得上用户眼睛看到的。
     */
    fun fullyBackgroundAllowed(ctx: Context): Boolean = runCatching {
        // 标准侧：系统有没有限制后台执行
        val stdOk = backgroundAllowed(ctx)
        // ColorOS 侧：冻结白名单里有没有本包（值是分号分隔的包名列表）
        val raw = runCatching {
            Settings.Secure.getString(ctx.contentResolver, "oplus_customize_app_freeze_whitelist")
        }.getOrNull()
        /*
         * raw 为 null = 这台机器不是 ColorOS，或读不到这个键。
         * 这种情况不能判成「未允许」，否则非 OPPO 机器上这一项永远是红的。
         * 只有确实读到了值、且里面没有本包，才算没完全允许。
         */
        val oppoOk = raw == null || raw.split(';').any { it.trim() == ctx.packageName }
        stdOk && oppoOk
    }.getOrDefault(false)

    /** 判断是否 ColorOS 系（决定要不要显示「完全后台行为」这一项）。 */
    fun isColorOs(): Boolean = runCatching {
        Build.MANUFACTURER.equals("OPPO", true) ||
            Build.MANUFACTURER.equals("OnePlus", true) ||
            Build.MANUFACTURER.equals("realme", true) ||
            java.io.File("/data/system/oplus").exists() ||
            java.io.File("/data/oplus").exists()
    }.getOrDefault(false)

    fun backgroundAllowed(ctx: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isBackgroundRestricted.not()
        } else true
    }.getOrDefault(true)

    fun accessibilityEnabled(ctx: Context): Boolean = runCatching {
        val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo?.serviceInfo?.packageName == ctx.packageName }
    }.getOrDefault(false)

    fun notificationGranted(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(
            "android.permission.POST_NOTIFICATIONS"
        ) == PackageManager.PERMISSION_GRANTED
}

object PermActions {
    fun openStorage(ctx: Context) = runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure { openAppDetails(ctx) }

    fun openBattery(ctx: Context) = runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure { openAppDetails(ctx) }

    fun openAppDetails(ctx: Context) = runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun openAccessibility(ctx: Context) = runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
