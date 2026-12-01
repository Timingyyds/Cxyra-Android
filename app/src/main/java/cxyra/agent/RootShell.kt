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

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 本机 root 通道（对齐 mika 的 RootCheck）。
 *
 * 设备已 root 时，虚拟屏助手和无障碍自愈都直接走 su，不再等无线调试：
 * - 助手用 `su 2000 -c` 以 shell 身份拉起 app_process，1~2 秒就能建屏；
 * - 无障碍用 `su -c settings put secure ...` 直接写回，不需要用户手动去设置里开。
 */
object RootShell {

    @Volatile private var rooted = false
    @Volatile private var checkedAt = 0L

    /** 最近一次检测/执行的失败原因，供界面与日志排查「明明有 root 却没用上」。 */
    @Volatile var lastError: String? = null
        private set

    /** 失败缓存时长。授权弹窗可能还没点，别长时间把「有 root」记成「没有」。 */
    private const val FAIL_TTL_MS = 5_000L

    /**
     * 检测 root。
     *
     * 失败只缓存 5 秒（原来 15 秒），一旦成功就永久缓存，后续 su 调用不再探测。
     *
     * 关键修复：原来 probe 先 `readText()` 再 `waitFor`，而 `readText` 会一直读到
     * 流关闭为止 —— su 正在弹授权框时流不会关闭，于是整个检测线程无限阻塞，
     * 表现为「有时候它不认识 root」；即便用户随后点了允许，也早已被判定为失败。
     * 现在改成「先按超时等待进程，再读已产出的输出」，超时就杀进程。
     */
    fun available(): Boolean {
        if (rooted) return true
        if (System.currentTimeMillis() - checkedAt < FAIL_TTL_MS) return false
        synchronized(this) {
            if (rooted) return true
            if (System.currentTimeMillis() - checkedAt < FAIL_TTL_MS) return false
            rooted = probe()
            checkedAt = System.currentTimeMillis()
            return rooted
        }
    }

    /** 主动重新探测一次（忽略失败缓存）。用户手动点「用 root 执行」时调用。 */
    fun requestPermission(): Boolean {
        invalidate()
        return available()
    }

    /**
     * 清掉缓存，下次 available() 必定重新探测。
     *
     * 命令输出里出现 Permission denied 时调用：说明这次 su 调用被拒，
     * 缓存里的 true 已经不可信（授权被撤销 / 超时），要重新问一次。
     */
    fun invalidate() {
        synchronized(this) {
            checkedAt = 0L
            rooted = false
        }
    }

    /** 找一个能用的 su：不同 root 方案装在不同位置。公开给 ScriptRunner 用。 */
    fun suPath(): String = suBinary()

    private fun suBinary(): String {
        val candidates = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/debug_ramdisk/su",
            "/data/adb/ksu/bin/su",      // KernelSU
            "/data/adb/ap/bin/su",       // APatch
            "/data/adb/magisk/su",
        )
        for (c in candidates) if (File(c).exists()) return c
        return "su"
    }

    /**
     * 起 su 子进程并带超时收输出。
     *
     * 顺序很重要：先 `waitFor(timeout)`，再读输出。
     * 直接读流会被「等待用户点授权的 su」卡死（见 available 的注释）。
     *
     * @return exitCode + 合并后的 stdout/stderr；超时返回 -2，启动失败返回 -1
     */
    private fun runSu(command: String, timeoutMs: Long): Pair<Int, String> {
        var p: Process? = null
        return try {
            val pb = ProcessBuilder(suBinary(), "-c", command).redirectErrorStream(true)
            p = pb.start()
            val proc = p
            // 后台线程收输出，避免管道缓冲区写满导致子进程阻塞
            val sb = StringBuilder()
            val reader = Thread {
                runCatching {
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(sb) { sb.append(line).append('\n') }
                    }
                }
            }.apply { isDaemon = true; start() }

            val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                lastError = "su 执行超时（${timeoutMs}ms）：可能在等待授权"
                return -2 to synchronized(sb) { sb.toString() }
            }
            reader.join(800)
            proc.exitValue() to synchronized(sb) { sb.toString() }
        } catch (e: Throwable) {
            lastError = "su 启动失败：${e.message}"
            runCatching { p?.destroyForcibly() }
            -1 to ""
        }
    }

    private fun probe(): Boolean {
        val (code, out) = runSu("id", 20_000)
        val ok = out.contains("uid=0")
        lastError = when {
            ok -> null
            code == -2 -> "root 授权超时：请在弹出的对话框点「允许」"
            code == -1 -> lastError
            else -> "su 返回 uid≠0：${out.trim().take(120)}"
        }
        if (ok) return true
        return false
    }

    fun exec(command: String, timeoutMs: Long = 12_000): String {
        val (code, out) = runSu(command, timeoutMs)
        if (looksDenied(out)) invalidate()
        if (code != 0 && out.isBlank()) lastError = "su 执行失败（exit=$code）"
        return out
    }

    /** 带退出码的执行，供需要精确判定成功/失败的调用方（如 inject）使用。 */
    fun execDetailed(command: String, timeoutMs: Long = 12_000): Pair<Int, String> {
        val r = runSu(command, timeoutMs)
        if (looksDenied(r.second)) invalidate()
        return r
    }

    private fun looksDenied(out: String): Boolean {
        val s = out.lowercase()
        return s.contains("permission denied") || s.contains("not allowed") ||
            s.contains("su: ") || s.contains("cannot execute")
    }

    /** 以指定 uid 的身份执行（su 2000 -c），用于让助手以 shell 权限建 public 虚拟屏。 */
    fun execAsUser(uid: Int, command: String): String =
        exec("su $uid -c \"${command.replace("\"", "\\\"")}\"")

    /**
     * 以 root 身份流式执行，逐行回调（脚本面板用）。
     *
     * 为什么必须走 root：工作区里的脚本常常要调别的 App 私有的工具链
     * （如 `/data/user/0/ti.ming.toolchain/files/tc/jdk/bin/java`）。
     * 那个目录是 `drwx------ u0_a509`，本 App 是 u0_a236，跨应用沙箱直接
     * EACCES —— 这不是 noexec，也不是 chmod 能解决的，只有 root 能读。
     */
    fun execStream(
        command: String,
        workDir: String? = null,
        env: Map<String, String> = emptyMap(),
        timeoutMs: Long = 600_000,
        onLine: (String) -> Unit,
    ): Int = runCatching {
        val sb = StringBuilder()
        if (workDir != null) sb.append("cd '").append(workDir.replace("'", "'\\''")).append("' && ")
        for ((k, v) in env) {
            sb.append("export ").append(k).append("='").append(v.replace("'", "'\\''")).append("'; ")
        }
        sb.append(command)

        val pb = ProcessBuilder(suBinary(), "-c", sb.toString())
        pb.redirectErrorStream(true)
        if (workDir != null) {
            // 让 su 的父进程也落在工作区，相对路径才不会飘
            runCatching { pb.directory(File(workDir)) }
        }
        val p = pb.start()
        p.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { onLine(it) }
        }
        if (p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) p.exitValue()
        else { p.destroyForcibly(); -2 }
    }.getOrElse { e ->
        onLine("[执行失败] ${e.message}")
        -1
    }
}
