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
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 脚本执行的全局状态（单例）。
 *
 * ## 为什么必须做成单例
 *
 * 执行状态原来放在 `FilePreview` 的 `remember` 里。切换预览文件时整个 Composable
 * 被销毁，`output` / `running` / `Job` 全部丢失，**但 su 子进程还在后台跑**。
 * 用户看到的就是：切走再切回来，执行界面没了，任务却仍在跑 —— 而且没法停了。
 *
 * 状态提到这里之后：
 * - 按文件绝对路径持有 → 切到别的文件再切回来，输出原样还在；
 * - 进程组 pid 也记着 → 随时能真杀，不是只取消协程；
 * - 输出逐块追加 → 无换行的内容（进度条、`read -p` 提示）也能实时看到。
 */
object ScriptRunner {

    /** 单个文件的执行状态。 */
    data class RunState(
        val running: Boolean = false,
        val output: String = "",
        val exitCode: Int? = null,
    )

    /** 路径 → 状态。用快照可观察 Map，UI 直接读就会随输出重组。 */
    private val states = mutableStateMapOf<String, RunState>()

    /**
     * 所有状态写入都必须走这里。
     *
     * ## 为什么需要 withMutableSnapshot
     *
     * 脚本输出在 `Dispatchers.IO` 线程逐块到达，直接 `states[path] = ...` 是
     * **跨线程写 Compose 状态**，会破坏快照一致性，崩溃信息是：
     *
     * ```
     * IllegalStateException: Reading a state that was created after the snapshot
     * was taken or in a snapshot that has not yet been applied
     * ```
     *
     * 这正是「重启后闪退」的原因。`Snapshot.withMutableSnapshot` 把写操作包进
     * 一次独立快照并原子提交，UI 线程读到的永远是已应用的完整状态。
     */
    private fun update(path: String, block: (RunState) -> RunState) {
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            states[path] = block(states[path] ?: RunState())
        }
    }

    private val jobs = ConcurrentHashMap<String, Job>()
    private val pgids = ConcurrentHashMap<String, Long>()
    private val procs = ConcurrentHashMap<String, Process>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun state(path: String): RunState = states[path] ?: RunState()

    fun isRunning(path: String): Boolean = state(path).running

    fun clearOutput(path: String) {
        update(path) { it.copy(output = "", exitCode = null) }
    }

    /** 开始执行。已在跑则忽略（避免重复点出两个进程）。 */
    fun start(ctx: Context, file: File) {
        val path = file.absolutePath
        if (isRunning(path)) return
        update(path) { RunState(running = true, output = "") }
        jobs[path] = scope.launch {
            runInternal(ctx.applicationContext, file, path)
        }
    }

    /**
     * 立即停止。
     *
     * 先杀**整个进程组**（脚本可能 fork 出 gradle / java 等子进程，
     * 只杀父 shell 会留下孤儿继续编译），再取消协程。
     */
    fun stop(path: String) {
        val pgid = pgids[path] ?: 0L
        val proc = procs[path]

        if (pgid > 0) {
            killGroup(pgid, hard = false)
            // 给 250ms 让 TERM 生效（gradle 之类会做清理），不顺眼就 KILL
            scope.launch {
                kotlinx.coroutines.delay(250)
                killGroup(pgid, hard = true)
            }
        } else {
            runCatching { proc?.destroyForcibly() }
        }
        jobs[path]?.cancel()
        jobs.remove(path)

        val s = state(path)
        if (s.running) {
            update(path) {
                it.copy(
                    running = false,
                    output = it.output + "\n[Cxyra] 已手动停止\n",
                    exitCode = -9,
                )
            }
        }
    }

    /** 杀进程组。普通 uid 杀自己起的组不需要 root；root 起的组要用 su。 */
    private fun killGroup(pgid: Long, hard: Boolean) {
        val sig = if (hard) "KILL" else "TERM"
        val cmd = "/system/bin/kill -$sig -$pgid 2>/dev/null || kill -$sig -$pgid 2>/dev/null"
        // 自己的进程组：直接 exec kill 即可，无需 root
        val ok = runCatching {
            val p = ProcessBuilder("/system/bin/sh", "-c", cmd)
                .redirectErrorStream(true).start()
            p.waitFor()
            p.exitValue() == 0
        }.getOrDefault(false)
        // 失败则用 root 再试一次（root 起的进程组普通 uid 杀不动）
        if (!ok) runCatching { RootShell.exec(cmd, 4000) }
    }

    private suspend fun runInternal(ctx: Context, file: File, path: String) = withContext(Dispatchers.IO) {
        val cmd = ExecutableSupport.commandFor(file)
        val env = runCatching { cxyra.agent.agent.TermuxEnv.shellEnv().toEnvMap() }
            .getOrDefault(emptyMap())
        val useRoot = RootShell.available()

        val token = "cxyra_" + System.currentTimeMillis().toString(36)
        val launcher = File(ctx.cacheDir, "run_$token.sh")
        val pidFile = File(ctx.cacheDir, "run_$token.pid")
        runCatching { pidFile.delete() }

        val dir = file.parentFile
        append(path, "\$ ${if (useRoot) "[root] " else ""}$cmd\n\n")

        var code = -1
        var proc: Process? = null
        try {
            // 启动器：先把自己的 pid 写盘（用 setsid 起，所以 pid == 进程组 id），
            // 再 cd + 导出环境，最后跑真正的命令。
            val sb = StringBuilder()
            sb.append("#!/system/bin/sh\n")
            sb.append("echo \$\$ > '").append(esc(pidFile.absolutePath)).append("'\n")
            if (dir != null) sb.append("cd '").append(esc(dir.absolutePath)).append("'\n")
            for ((k, v) in env) sb.append("export ").append(k).append("='").append(esc(v)).append("'\n")
            sb.append(cmd).append('\n')
            launcher.parentFile?.mkdirs()
            launcher.writeText(sb.toString())
            launcher.setExecutable(true, false)

            // setsid：让 launcher 成为新会话/进程组组长，之后能整组杀
            val argv = if (useRoot) {
                listOf(RootShell.suPath(), "-c", "exec /system/bin/setsid /system/bin/sh '${esc(launcher.absolutePath)}'")
            } else {
                listOf("/system/bin/setsid", "/system/bin/sh", launcher.absolutePath)
            }
            val pb = ProcessBuilder(argv)
            pb.redirectErrorStream(true)
            if (dir != null) runCatching { pb.directory(dir) }
            val p = pb.start()
            proc = p
            procs[path] = p

            // 等 pidfile 落地，记下进程组 id（最多 2s）
            var pgid = 0L
            for (i in 0 until 40) {
                if (pidFile.exists()) {
                    pgid = runCatching { pidFile.readText().trim().toLong() }.getOrDefault(0L)
                    if (pgid > 0) break
                }
                kotlinx.coroutines.delay(50)
            }
            if (pgid > 0) pgids[path] = pgid

            // 逐块读，不按行：无换行的输出（进度条 / 交互提示）也要实时显示
            val reader = java.io.InputStreamReader(p.inputStream, Charsets.UTF_8)
            val buf = CharArray(2048)
            while (true) {
                val n = try { reader.read(buf) } catch (e: Exception) { -1 }
                if (n <= 0) break
                append(path, String(buf, 0, n))
            }
            code = runCatching { p.waitFor() }.getOrDefault(-1)
        } catch (e: Throwable) {
            append(path, "\n[执行失败] ${e.message}\n")
            code = -1
        } finally {
            withContext(NonCancellable) {
                procs.remove(path)
                pgids.remove(path)
                runCatching { launcher.delete() }
                runCatching { pidFile.delete() }
                val cur = state(path)
                // 只有还没被 stop() 标记过才写结束状态，避免盖掉「已手动停止」
                if (cur.running) {
                    val tail = when {
                        code == 0 -> "\n[退出码 0]"
                        code == 126 -> "\n[退出码 126] 该分区 noexec，无法直接执行；已用解释器运行。"
                        code == -9 -> "\n[已手动停止]"
                        code == -2 -> "\n[超时已终止]"
                        else -> "\n[退出码 $code]"
                    }
                    update(path) { it.copy(running = false, output = it.output + tail, exitCode = code) }
                }
            }
        }
    }

    private fun append(path: String, chunk: String) {
        if (chunk.isEmpty()) return
        // 太长的输出砍头，避免把内存吃满（保留最近 ~400KB）
        update(path) { cur ->
            val merged = if (cur.output.length > 400_000) {
                cur.output.substring(cur.output.length - 300_000) + chunk
            } else cur.output + chunk
            cur.copy(output = merged)
        }
    }

    private fun esc(s: String): String = s.replace("'", "'\\''")

    private fun Array<String>.toEnvMap(): Map<String, String> {
        val m = HashMap<String, String>()
        for (e in this) {
            val parts = e.split("=", limit = 2)
            if (parts.size == 2 && parts[0].isNotEmpty()) m[parts[0]] = parts[1]
        }
        return m
    }
}
