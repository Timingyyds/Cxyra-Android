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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shell 执行入口：优先 root，失败再降级到无线调试（adb）。
 *
 * 背景：部分机型打开「无线调试」会让开发者设置崩溃，adbd 也起不来。
 * 有 root 时完全不需要那条路径，直接用 su 执行，等价于 `adb shell`（同为 shell uid
 * 能做的事，root 只会更多），因此优先 root、无线调试作为兜底。
 */
object ShellRunner {

    enum class Mode { ROOT, ADB, NONE }

    /** 上一次实际使用的通道，供界面显示。 */
    @Volatile var lastMode: Mode = Mode.NONE
        private set

    val available: Boolean get() = RootShell.available() || WirelessDebug.isConnected()

    /**
     * 执行一条 shell 命令。
     * @param preferAdb 需要 adb 特有语义时（如 `pm`、`am` 在 root 下同样可用，
     *        但某些命令依赖 adbd 的 shell 权限）可强制走 adb。
     */
    suspend fun exec(
        ctx: Context?,
        command: String,
        timeoutMs: Long = 20_000,
        preferAdb: Boolean = false,
    ): Result = withContext(Dispatchers.IO) {
        // 1) root 优先
        if (!preferAdb && RootShell.available()) {
            val out = runCatching { RootShell.exec(command, timeoutMs) }.getOrDefault("")
            if (out.isNotBlank() && !looksLikeFailure(out)) {
                lastMode = Mode.ROOT
                return@withContext Result(true, out, Mode.ROOT)
            }
        }
        // 2) 降级：无线调试
        if (WirelessDebug.isConnected()) {
            val out = runCatching { WirelessDebug.shellCommand(command, timeoutMs) }
            if (out.isSuccess) {
                lastMode = Mode.ADB
                return@withContext Result(true, out.getOrDefault(""), Mode.ADB)
            }
        }
        // 3) 反向兜底：没连 adb 但 root 上面因为输出为空被跳过，再试一次
        if (RootShell.available()) {
            val out = runCatching { RootShell.exec(command, timeoutMs) }.getOrDefault("")
            lastMode = Mode.ROOT
            return@withContext Result(out.isNotBlank(), out, Mode.ROOT)
        }
        lastMode = Mode.NONE
        Result(false, "没有可用通道：请授予 root，或在权限页连接无线调试", Mode.NONE)
    }

    /**
     * 输入注入（点击/滑动/按键）。
     *
     * `input` 成功时本来就不输出任何内容，而 exec() 用「空输出」判定失败，
     * 于是 root 下明明点到了却报「点击失败」。这里改成显式检查退出码。
     */
    suspend fun inject(
        ctx: Context?,
        command: String,
        timeoutMs: Long = 8_000,
        displayId: Int = -1,
    ): Result = withContext(Dispatchers.IO) {
        val full = if (displayId > 0 && !command.contains(" -d ")) {
            // 需要指定虚拟屏时补上 -d
            val head = command.substringBefore(' ')
            val rest = command.substringAfter(' ', "")
            "$head -d $displayId $rest"
        } else command
        val probe = "$full; echo __RC=$?"
        // 1) root
        if (RootShell.available()) {
            val raw = runCatching { RootShell.exec(probe, timeoutMs) }.getOrDefault("")
            val denied = raw.lowercase().let {
                it.contains("permission denied") || it.startsWith("su:") || it.contains("not found")
            }
            val rc = Regex("__RC=(\\d+)").find(raw)?.groupValues?.get(1)?.toIntOrNull()
            if (!denied && rc == 0) {
                lastMode = Mode.ROOT
                return@withContext Result(true, "exit=0", Mode.ROOT)
            }
        }
        // 2) 无线调试
        if (WirelessDebug.isConnected()) {
            val raw = runCatching { WirelessDebug.shellCommand(probe, timeoutMs) }
            if (raw.isSuccess) {
                val out = raw.getOrDefault("")
                val rc = Regex("__RC=(\\d+)").find(out)?.groupValues?.get(1)?.toIntOrNull()
                if (rc == 0) {
                    lastMode = Mode.ADB
                    return@withContext Result(true, "exit=0", Mode.ADB)
                }
                lastMode = Mode.ADB
                return@withContext Result(false, out.trim().ifBlank { "exit=$rc" }, Mode.ADB)
            }
        }
        lastMode = Mode.NONE
        Result(false, "没有可用通道：请授予 root，或在权限页连接无线调试", Mode.NONE)
    }

    /** 兼容旧调用：返回文本（成功时为空说明已注入）。 */
    suspend fun input(ctx: Context?, command: String, timeoutMs: Long = 8_000): String {
        val r = inject(ctx, command, timeoutMs)
        return if (r.ok) "" else r.output
    }

    data class Result(val ok: Boolean, val output: String, val mode: Mode)

    /** 常见失败特征：su 被拒绝、命令不存在。 */
    private fun looksLikeFailure(out: String): Boolean {
        val t = out.trim()
        if (t.isEmpty()) return true
        val lower = t.lowercase()
        return lower.startsWith("su:") ||
            lower.contains("permission denied") ||
            lower.contains("not found") ||
            lower.contains("inaccessible") ||
            lower == "killed"
    }
}
