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

import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Root 能力总控。
 *
 * 检测到 root 后可以：
 *  - 直接执行需要 root 的命令（读写任意路径、改系统设置）；
 *  - 自动开启无障碍服务（settings put secure ...）；
 *  - 从 adbd 读取并连接本机 tls 端口，走 127.0.0.1 环路，**无需任何网络**。
 */
object RootCapability {

    /** 检测状态：unknown | rooted | denied */
    var state by mutableStateOf("unknown")
        private set
    /** 当前生效的 adbd 端口（0 = 未取得）。 */
    var adbPort by mutableStateOf(0)
        private set
    var accessibilityOn by mutableStateOf(false)
        private set
    var lastMessage by mutableStateOf("")
        private set

    /**
     * 一键授权后逐项的结果（权限名 → 是否成功）。
     *
     * 用 Compose 状态：面板要在授权完成后立刻把「哪一项没成功」显示出来。
     * 只报一个总结论是没用的 —— 用户看到「失败」却不知道是哪一项，
     * 而这里各 ROM 的差异恰恰是「大部分成功、个别项不被支持」。
     */
    var lastReport by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set

    val rooted: Boolean get() = state == "rooted"

    private val scope = CoroutineScope(Dispatchers.IO)

    /** 只读探测：su 可用且 uid=0。 */
    suspend fun probe(): Boolean = withContext(Dispatchers.IO) {
        val ok = RootShell.available()
        state = if (ok) "rooted" else "denied"
        if (!ok) lastMessage = "未获得 root：请在 Magisk / KernelSU 里授权 Cxyra"
        ok
    }

    /** 刷新无障碍开关的真实状态。 */
    suspend fun refreshAccessibility(ctx: Context) = withContext(Dispatchers.IO) {
        val comp = "${ctx.packageName}/${CxyraAccessibilityService::class.java.name}"
        val cur = Settings.Secure.getString(
            ctx.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty().removePrefix("null")
        accessibilityOn = cur.split(':').any { it.equals(comp, ignoreCase = true) }
    }

    /**
     * 一键授权：把「面板上所有能靠 root 拿到的权限」一次性办掉。
     *
     * 不包含无线调试 —— 那项要改 adb/开发者选项、还会重启 adbd，
     * 部分机型会让开发者设置崩溃，而且 root 设备根本不需要 adb 通道，
     * 所以按用户要求显式跳过。
     *
     * 每一项都独立 runCatching：某一项失败（ROM 不支持某条命令）不该
     * 把后面的项一起拖垮，也不该让整次「一键授权」报失败。
     */
    suspend fun applyAll(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        appContext = ctx.applicationContext
        if (!probe()) return@withContext false

        val report = linkedMapOf<String, Boolean>()

        // 1) 所有文件访问（MANAGE_EXTERNAL_STORAGE 是 appop，不是普通运行时权限）
        report["存储"] = runCatching {
            RootShell.exec("appops set ${ctx.packageName} MANAGE_EXTERNAL_STORAGE allow", 8_000)
            PermChecks.storageGranted()
        }.getOrDefault(false)

        // 2) 后台运行不限流
        report["后台运行"] = runCatching {
            RootShell.exec(
                "appops set ${ctx.packageName} RUN_ANY_IN_BACKGROUND allow; " +
                    "appops set ${ctx.packageName} RUN_IN_BACKGROUND allow",
                8_000,
            )
            true
        }.getOrDefault(false)

        // 3) 电池优化白名单
        report["电池优化"] = runCatching {
            RootShell.exec("cmd deviceidle whitelist +${ctx.packageName}", 8_000)
            PermChecks.batteryIgnored(ctx)
        }.getOrDefault(false)

        // 4) 通知（targetSdk 28 下默认已授予，设了也无害，兼容以后升 targetSdk）
        report["通知"] = runCatching {
            RootShell.exec(
                "pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS",
                8_000,
            )
            true
        }.getOrDefault(false)

        // 5) 无障碍
        report["无障碍"] = runCatching {
            WirelessDebug.ensureAccessibility(ctx)
            refreshAccessibility(ctx)
            accessibilityOn
        }.getOrDefault(false)

        // 6) 超级保活（oom 豁免 + 开机看门狗）
        report["超级保活"] = runCatching { RootKeepAlive.enable(ctx) }.getOrDefault(false)

        /*
         * 待机桶**故意不设**。
         *
         * 实测这台 ROM 会直接拒绝：`am set-standby-bucket <pkg> exempted` 和
         * 数字 5 都报 `Cannot set the standby bucket to 5`（只有系统应用能进
         * exempted 档）。电池优化白名单已经能拿到同样的免限流效果，
         * 所以这里不再发那条必然失败的调用，免得日志里全是噪音。
         */

        lastReport = report

        // 至少 root + 无障碍到位才算成功；其余项按项记录，供面板逐条显示
        report["无障碍"] == true
    }

    /**
     * 用 root 强制打开无线调试并返回可连接的端口。
     *
     * 不需要网络、不需要用户去系统里开「无线调试」、也不需要配对码：
     *  1. 打开开发者选项与 adb 开关；
     *  2. 打开 adb 的无线（tcp）监听；
     *  3. 重启 adbd 让配置生效；
     *  4. 读出实际端口（优先 tls_port，其次 tcp port）；
     *  5. 把本应用的 adb 公钥写进 /data/misc/adb/adb_keys，免授权直接连。
     */
    suspend fun ensureAdbPort(): Int = withContext(Dispatchers.IO) {
        if (!RootShell.available()) return@withContext 0

        // 已经能读到端口就直接用，避免每次都重启 adbd
        currentTlsPort().let { if (it > 0) return@withContext it }

        // 1) 打开开发者选项与 adb
        RootShell.exec(
            "settings put global development_settings_enabled 1; " +
                "settings put global adb_enabled 1",
            8_000,
        )

        // 2) 开 tcp 监听并重启 adbd（root 才能做）
        RootShell.exec(
            "setprop service.adb.tcp.port 5555; " +
                "stop adbd; start adbd",
            10_000,
        )

        // 3) 等 adbd 起来，读出真实端口
        repeat(8) {
            Thread.sleep(400)
            val tls = currentTlsPort()
            if (tls > 0) {
                installAdbKey()
                return@withContext tls
            }
        }

        // 4) 兜底：经典 tcp 端口
        val tcp = RootShell.exec("getprop service.adb.tcp.port", 3_000).trim().toIntOrNull() ?: 0
        if (tcp > 0) installAdbKey()
        tcp
    }

    /**
     * 把本机 adb 公钥写进 adb_keys，让 adbd 无条件信任本应用（root 下才可行）。
     * 这样连接时不需要在手机上点「允许 USB 调试」。
     */
    private fun installAdbKey(ctx: Context? = appContext): Boolean {
        val c = ctx ?: appContext ?: return false
        return runCatching {
            val pub = WirelessDebug.publicKeyLine(c) ?: return false
            // 追加到系统 adb_keys（去重）
            val existing = RootShell.exec("cat /data/misc/adb/adb_keys 2>/dev/null", 5_000)
            if (existing.contains(pub.takeLast(40))) return true
            val merged = (existing.trim() + "\n" + pub + "\n").trim()
            RootShell.exec(
                "mkdir -p /data/misc/adb; " +
                    "printf '%s\\n' " + shellQuote(merged) + " > /data/misc/adb/adb_keys; " +
                    "chmod 640 /data/misc/adb/adb_keys; " +
                    "chown system:shell /data/misc/adb/adb_keys 2>/dev/null; " +
                    "restorecon /data/misc/adb/adb_keys 2>/dev/null",
                8_000,
            )
            true
        }.getOrDefault(false)
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    var appContext: Context? = null

    /** 从 dumpsys adb 读 tls_port。 */
    private fun currentTlsPort(): Int {
        val out = RootShell.exec("dumpsys adb", 6_000)
        Regex("tls_port=(\\d+)").find(out)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        Regex("adb tcp port: (\\d+)").find(out)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return 0
    }

    /** 后台执行一段 root 命令（供 Agent 工具使用）。 */
    fun exec(command: String, timeoutMs: Long = 15_000): String =
        if (RootShell.available()) RootShell.exec(command, timeoutMs)
        else "[无 root] 该命令需要 root 权限"

    fun launchApply(ctx: Context, onDone: (Boolean) -> Unit = {}) {
        scope.launch {
            val ok = runCatching { applyAll(ctx) }.getOrDefault(false)
            withContext(Dispatchers.Main) { onDone(ok) }
        }
    }
}
