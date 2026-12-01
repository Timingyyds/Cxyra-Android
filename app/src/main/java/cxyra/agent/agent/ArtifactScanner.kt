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

package cxyra.agent.agent

import java.io.File

/**
 * 工具产物的自动收集。
 *
 * 只收**本次命令真正新产生**的文件：下载的源码、解压出来的目录、构建出的 APK、
 * 导出的压缩包等。原本就存在、只是被改写了内容/mtime 的文件**不算产物** ——
 * 那是「修改」，由「更改的文件」卡片负责，不进交付物区。
 *
 * 判定方式：命令执行前先对候选目录做一次路径快照（[snapshot]），执行后只保留
 * 快照里没有的路径。这样「修改既有文件」永远不会被误判成「产生了新产物」。
 */
object ArtifactScanner {

    private val SKIP_DIRS = setOf(
        "Android", "DCIM", "Movies", "Music", "Pictures", "Ringtones", "Alarms",
        "Notifications", "Podcasts", "Recordings", ".thumbnails", ".cache",
        "node_modules", ".git", ".gradle", "caches", "tmp",
    )

    private val PATH_RE = Regex("""(?:/storage/emulated/0|/sdcard)(?:/[^\s'"`;|&<>()]+)+""")
    private val URL_RE = Regex("""https?://[^\s'"`<>]+""")

    private val KEEP_EXT = Regex(
        """\.(apk|aab|zip|tar|gz|tgz|7z|rar|jar|dex|so|html?|jsx|tsx|vue|svelte|css|scss|less|js|mjs|cjs|json|xml|svg|md|txt|pdf|png|jpe?g|webp|gif|bmp|ico|mp4|webm|mp3|wav|onnx|bin|py|kt|java|c|cc|cpp|h|hpp|go|rs|sh|yml|yaml|toml)$""",
        RegexOption.IGNORE_CASE,
    )

    data class Item(val path: String, val size: Long)

    /** 候选根目录：工作区、Download/Documents、以及命令里出现的路径所在目录。 */
    private fun rootsOf(command: String, cwd: File): List<File> {
        val roots = LinkedHashSet<File>()
        if (cwd.isDirectory) roots += cwd
        runCatching { File(AgentConfig.workspace) }.getOrNull()?.let { ws ->
            roots += File(ws, "Download")
            roots += File(ws, "Documents")
        }
        for (m in PATH_RE.findAll(command)) {
            var p = m.value
            if (p.startsWith("/sdcard")) p = "/storage/emulated/0" + p.removePrefix("/sdcard")
            val f = File(p)
            val dir = when {
                f.isDirectory -> f
                f.parentFile?.isDirectory == true -> f.parentFile
                else -> f.parentFile?.parentFile
            }
            if (dir != null && dir.isDirectory) roots += dir
        }
        return roots.toList()
    }

    private fun depthFor(root: File, cwd: File): Int =
        if (root == cwd || root.name == "Download") 2 else 3

    /**
     * 命令执行前给候选目录拍路径快照，供 [collect] 判断哪些是新产生的文件。
     */
    fun snapshot(command: String, cwd: File): Set<String> {
        val out = HashSet<String>()
        for (root in rootsOf(command, cwd)) {
            if (!root.isDirectory) continue
            runCatching {
                root.walkTopDown()
                    .maxDepth(depthFor(root, cwd))
                    .onEnter { it.name !in SKIP_DIRS && !it.name.startsWith(".") }
                    .filter { it.isFile }
                    .forEach { out += it.absolutePath }
            }
        }
        return out
    }

    /**
     * 收集命令执行后**新产生**的文件。
     *
     * @param before [snapshot] 的结果。只有不在快照里的路径才算产物；
     *               原本就有的文件即使 mtime 变了也不算。
     */
    fun collect(
        command: String,
        cwd: File,
        sinceMs: Long,
        before: Set<String> = emptySet(),
        max: Int = 24,
    ): List<Item> {
        val found = mutableListOf<Item>()
        for (root in rootsOf(command, cwd)) {
            if (!root.isDirectory) continue
            runCatching {
                root.walkTopDown()
                    .maxDepth(depthFor(root, cwd))
                    .onEnter { it.name !in SKIP_DIRS && !it.name.startsWith(".") }
                    .filter { it.isFile }
                    // 新产生的文件必然落在命令开始之后
                    .filter { it.lastModified() >= sinceMs }
                    .filter { it.length() in 1..(600L * 1024 * 1024) }
                    .filter {
                        KEEP_EXT.containsMatchIn(it.name) ||
                            it.name == "APK" || it.name.endsWith(".apk")
                    }
                    // 关键：命令开始前就存在的文件一律排除（那是修改，不是产物）
                    .filter { it.absolutePath !in before }
                    .forEach { f ->
                        val item = Item(f.absolutePath, f.length())
                        if (found.none { it.path == item.path }) found += item
                    }
            }
        }
        return found
            .sortedByDescending { runCatching { File(it.path).lastModified() }.getOrDefault(0L) }
            .take(max)
    }

    /** 从命令里抽取访问过的 URL（最多 4 个），作为来源卡片。 */
    fun urlsFrom(command: String): List<Pair<String, String>> =
        URL_RE.findAll(command)
            .map { it.value.trimEnd('.', ',', ')', ']', '。', '，') }
            .distinct()
            .take(4)
            .map { url ->
                val host = url.substringAfter("//").substringBefore('/').ifBlank { "来源" }
                host to url
            }
            .toList()
}