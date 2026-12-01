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

/**
 * 可执行文件识别与执行。
 *
 * 识别规则（任一条命中即可执行）：
 *  1. 扩展名在可执行白名单里：sh / bash / zsh / py / rb / pl / lua / js / mjs …
 *  2. 文件带 shebang（`#!...`）：即使没有扩展名（如 `build`、`.profile`）也算
 *  3. 有可执行权限位（Unix 模式 u+x）
 *
 * 执行时按顺序决定解释器：shebang → 扩展名映射 → 直接 exec。
 */
object ExecutableSupport {

    /** 常见脚本扩展名 → 解释器命令（null 表示靠 shebang 或直接执行）。 */
    private val INTERPRETERS: Map<String, String?> = mapOf(
        "sh" to "sh",
        "bash" to "bash",
        "zsh" to "sh",
        "ksh" to "sh",
        "py" to "python3",
        "py3" to "python3",
        "rb" to "ruby",
        "pl" to "perl",
        "lua" to "lua",
        "js" to "node",
        "mjs" to "node",
        "cjs" to "node",
        "php" to "php",
        // rc / 配置类：不是可执行脚本，走 shell 语法检查
        "rc" to "sh",
        "profile" to "sh",
        "bashrc" to "bash",
    )

    /** 可执行白名单扩展名（含 .sh/.py/.rc 等）。 */
    fun isExecutableExtension(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext.isNotEmpty() && INTERPRETERS.containsKey(ext)
    }

    /** 读 shebang 行（前 200 字节），返回解释器路径；没有则 null。 */
    fun shebangOf(file: File): String? = runCatching {
        if (!file.isFile || file.length() == 0L) return null
        file.inputStream().use { ins ->
            val buf = ByteArray(minOf(200L, file.length()).toInt())
            val n = ins.read(buf)
            if (n <= 0) return null
            val head = String(buf, 0, n, Charsets.UTF_8)
            val first = head.lineSequence().firstOrNull() ?: return null
            if (!first.startsWith("#!")) return null
            first.removePrefix("#!").trim().substringBefore(' ').ifBlank { null }
        }
    }.getOrNull()

    /** 文件是否有 Unix 可执行位（u+x）。 */
    fun hasExecMode(file: File): Boolean = runCatching {
        val p = ProcessBuilder("sh", "-c", "test -x '${file.absolutePath.replace("'", "'\\''")}' && echo y")
            .redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        out == "y"
    }.getOrDefault(false)

    /**
     * 综合判断：这个文件能不能执行。
     * 优先级：shebang > 可执行位 > 扩展名。
     */
    fun isExecutable(file: File): Boolean {
        if (!file.isFile) return false
        if (shebangOf(file) != null) return true
        if (isExecutableExtension(file.name)) return true
        return hasExecMode(file)
    }

    /**
     * 解释器的绝对路径。
     *
     * 必须用绝对路径：App 进程的 PATH 里没有 Termux 的 bin 目录，
     * 写裸名 `bash` / `python3` 会直接 127 not found。
     * 优先级：Termux bin（pip/npm/git 只有这里有）→ /system/bin → bash 兜底。
     */
    fun resolveInterpreter(name: String): String {
        if (name.startsWith("/")) return if (File(name).exists()) name else shellExe()
        cxyra.agent.agent.TermuxEnv.ctx()?.let { ctx ->
            val t = File(cxyra.agent.agent.TermuxEnv.binDir(ctx), name)
            if (t.exists()) return t.absolutePath
        }
        val sys = File("/system/bin", name)
        if (sys.exists()) return sys.absolutePath
        return shellExe()
    }

    /** 拿来跑脚本的 shell 绝对路径。 */
    fun shellExe(): String {
        cxyra.agent.agent.TermuxEnv.ctx()?.let { ctx ->
            val b = File(cxyra.agent.agent.TermuxEnv.binDir(ctx), "bash")
            if (b.exists()) return b.absolutePath
        }
        return "/system/bin/sh"
    }

    /**
     * 根据 shebang / 扩展名拼出真正要执行的命令。
     *
     * **为什么绝不「直接 exec 脚本本身」**：工作区在 `/storage/emulated`，
     * 该分区以 `noexec` 挂载（`mount` 可见），内核对任何 exec 都返回
     * EACCES → `can't execute: Permission denied (126)`。这是内核层的挂载
     * 选项，**给 root 也绕不过**，chmod 755 也没用。
     *
     * 唯一可行的做法：用解释器显式读取脚本内容执行（`bash script.sh`），
     * 此时 exec 的是解释器（位于 /data 或 /system，可执行），脚本只是参数。
     *
     * @return 可交给 sh -c 的完整命令行。
     */
    fun commandFor(file: File): String {
        val quoted = "'" + file.absolutePath.replace("'", "'\\''") + "'"

        // 1) shebang 最准：直接照它给的解释器
        val sb = shebangOf(file)
        if (sb != null) {
            val interp = sb.substringAfterLast('/')     // /usr/bin/env python3 → env
            return if (interp == "env") {
                // #!/usr/bin/env python3 → 取 env 后面的真实命令
                val real = sb.substringAfter("env").trim().substringBefore(' ').substringAfterLast('/')
                if (real.isNotBlank()) "${resolveInterpreter(real)} $quoted" else "${shellExe()} $quoted"
            } else {
                "${resolveInterpreter(interp)} $quoted"
            }
        }

        // 2) 扩展名映射
        val ext = file.name.substringAfterLast('.', "").lowercase()
        INTERPRETERS[ext]?.let { return "${resolveInterpreter(it)} $quoted" }

        // 3) 无 shebang、无扩展名：一律交给 shell 读（noexec 下不能直接 exec）
        return "${shellExe()} $quoted"
    }

    /** 把文件设为可执行（chmod 755）。 */
    fun makeExecutable(file: File): Boolean = runCatching {
        val path = file.absolutePath.replace("'", "'\\''")
        val p = ProcessBuilder("sh", "-c", "chmod 755 '$path'").start()
        p.waitFor() == 0
    }.getOrDefault(false)

    /** 猜一个可执行文件该用哪个解释器（用于界面文案）。 */
    fun interpreterLabel(file: File): String {
        val sb = shebangOf(file)
        if (sb != null) return sb
        val ext = file.name.substringAfterLast('.', "").lowercase()
        return INTERPRETERS[ext] ?: "sh"
    }
}