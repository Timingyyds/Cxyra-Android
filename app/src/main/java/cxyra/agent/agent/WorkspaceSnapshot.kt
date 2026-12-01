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
 * 工作区快照（时间回溯用）。
 *
 * 每次发送提问前把工作区复制一份（只保留最近若干轮，排除 .git/build 等大目录），
 * 撤回时把工作区还原到该提问之前的状态，包括被 AI 改过的文件与新增文件。
 *
 * ⚠️ 历史事故（务必保留这些防护）：
 * 旧实现有两处致命组合，会造成「源码自己消失」——
 *   1) [capture] 有 8 秒拷贝截止时间与体积/文件数上限，**超时后静默停止拷贝，
 *      却仍然返回 true**，快照目录里只有一部分文件；
 *   2) [restore] 不做任何校验，直接 `workspace.listFiles().forEach { deleteRecursively() }`
 *      把整个工作区先删空，再把快照内容拷回去。
 * 于是只要工作区稍大（例如带 148MB assets 的构建工程），快照必然是残缺的，
 * 用户点一次「撤回 / 重新发送」，等于把原始源码整棵树删掉、只剩被 8 秒截断的那半截。
 * 因为删除动作发生在撤回逻辑里而不是 AI 工具调用里，所以看起来「不是 AI 删的」。
 *
 * 现在的策略：
 *   · 快照写成「清单 + 内容」，清单里记录是否**完整**（[MANIFEST]）；
 *   · 不完整的快照仍然保留（供参考），但**永远拒绝用于还原**；
 *   · 还原不再直接删除，而是先把现有内容**移入回收站**（[trashDir]），
 *     拷回失败时按回收站回滚；回收站保留最近若干份，用户可手工取回；
 *   · 任何一步失败都不会让工作区变成「空目录」。
 */
object WorkspaceSnapshot {

    /** 单轮快照的体积上限；超限的快照被判定为不完整，不参与还原。 */
    private const val MAX_BYTES = 512L * 1024 * 1024

    /** 单轮快照的文件数上限。 */
    private const val MAX_FILES = 20000

    /** 单文件上限：超过它的文件不进快照（快照随即判定为不完整）。 */
    private const val MAX_FILE_BYTES = 32L * 1024 * 1024

    /** 拷贝时间预算；用完即判定不完整，**不再静默返回成功**。 */
    private const val COPY_BUDGET_MS = 120_000L

    private const val KEEP_ROUNDS = 40
    private const val KEEP_TRASH = 5

    /** 清单文件名（位于每轮快照目录根部）。 */
    private const val MANIFEST = ".cxyra-snapshot"

    private const val MANIFEST_VERSION = 1

    private val skipNames = setOf(
        ".git", "node_modules", "build", ".gradle", ".idea",
        ".agent-spill", ".agent-snapshots", ".cxyra-trash",
    )

    private fun rootDir(filesDir: File) = File(filesDir, "snapshots")

    private fun roundDir(filesDir: File, sessionKey: String, index: Int) =
        File(rootDir(filesDir), "$sessionKey/turn_$index")

    private fun trashRoot(filesDir: File) = File(filesDir, "workspace-trash")

    private fun trashDir(filesDir: File, sessionKey: String, index: Int) = File(
        trashRoot(filesDir),
        "${sessionKey}_turn_${index}_${System.currentTimeMillis()}",
    )

    /* ------------------------------------------------------------------ */
    /* 安全校验                                                            */
    /* ------------------------------------------------------------------ */

    /** 工作区是否安全可快照：/sdcard、/storage/emulated/0 这类整盘根目录绝不能快照/还原（会拷满磁盘、甚至删空存储）。 */
    fun isSnapshotSafe(workspace: File): Boolean {
        val p = workspace.absolutePath.trimEnd('/')
        if (p.isEmpty() || p == "/") return false
        if (p in setOf(
                "/sdcard", "/storage", "/storage/emulated", "/storage/emulated/0",
                "/data", "/data/user", "/data/user/0",
            )
        ) return false
        // 至少要在共享存储或私有目录下再深一层
        val depth = p.split('/').count { it.isNotEmpty() }
        return depth >= 4
    }

    /** 读清单；没有清单（老格式快照）一律当作不完整。 */
    private fun readManifest(dir: File): Map<String, String>? {
        val f = File(dir, MANIFEST)
        if (!f.isFile) return null
        val text = runCatching { f.readText() }.getOrNull() ?: return null
        return text.lineSequence()
            .mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
            }
            .toMap()
    }

    private fun writeManifest(
        dir: File,
        complete: Boolean,
        files: Int,
        bytes: Long,
        skipped: Int,
        note: String,
    ) {
        val text = buildString {
            appendLine("v=$MANIFEST_VERSION")
            appendLine("complete=${if (complete) 1 else 0}")
            appendLine("files=$files")
            appendLine("bytes=$bytes")
            appendLine("skipped=$skipped")
            appendLine("at=${System.currentTimeMillis()}")
            append("note=$note")
        }
        runCatching { File(dir, MANIFEST).writeText(text) }
    }

    /** 快照是否完整到可以用于还原。 */
    fun isComplete(dir: File): Boolean {
        val m = readManifest(dir) ?: return false
        return m["complete"] == "1"
    }

    /* ------------------------------------------------------------------ */
    /* 快照                                                               */
    /* ------------------------------------------------------------------ */

    /** 发送前拍快照；只有**完整**拷贝成功才返回 true（不完整时不可用于还原）。 */
    fun capture(workspace: File, filesDir: File, sessionKey: String, index: Int): Boolean {
        if (!isSnapshotSafe(workspace)) return false
        val target = roundDir(filesDir, sessionKey, index)
        // 先写到临时目录，全部拷完再改名换上去：避免中途失败留下「半个快照」冒充完整
        val stage = File(rootDir(filesDir), "$sessionKey/.turn_$index.tmp")
        stage.deleteRecursively()
        if (!stage.mkdirs()) return false

        var bytes = 0L
        var count = 0
        var skipped = 0
        var broken = false
        var note = "ok"
        val deadline = System.currentTimeMillis() + COPY_BUDGET_MS

        if (workspace.exists()) {
            val it = workspace.walkTopDown()
                .onEnter { it == workspace || it.name !in skipNames }
                .iterator()
            while (it.hasNext()) {
                val f = it.next()
                if (!f.isFile) continue
                if (System.currentTimeMillis() > deadline) {
                    broken = true; note = "timeout"; break
                }
                if (count >= MAX_FILES) {
                    broken = true; note = "too-many-files"; break
                }
                // 单个文件过大 / 总量超限：不能静默跳过，否则还原时会把它算成「新增文件」删掉
                if (f.length() > MAX_FILE_BYTES) {
                    broken = true; skipped++; note = "file-too-large"; continue
                }
                if (bytes + f.length() > MAX_BYTES) {
                    broken = true; skipped++; note = "too-many-bytes"; continue
                }
                val out = File(stage, f.relativeTo(workspace).path)
                val copied = runCatching {
                    out.parentFile?.mkdirs()
                    f.copyTo(out, overwrite = true)
                    bytes += f.length()
                    count++
                }.isSuccess
                if (!copied) {
                    broken = true; skipped++; note = "copy-failed"
                }
            }
        }

        val complete = !broken && skipped == 0
        writeManifest(stage, complete, count, bytes, skipped, note)

        // 换到正式目录：先清旧的，再把临时目录整体改名过去
        target.deleteRecursively()
        if (!stage.renameTo(target)) {
            // 改名失败（极少数情况）时退化为原地保留，并标记不完整以免被误用
            writeManifest(stage, false, count, bytes, skipped, "rename-failed")
            stage.deleteRecursively()
            return false
        }
        cleanup(filesDir, sessionKey)
        return complete
    }

    /* ------------------------------------------------------------------ */
    /* 还原                                                               */
    /* ------------------------------------------------------------------ */

    enum class Outcome {
        /** 已还原。 */
        RESTORED,

        /** 该轮压根没有快照（例如发送时工作区不安全）。 */
        NO_SNAPSHOT,

        /** 快照不完整（拷贝超时/超限），为保护源码**拒绝还原**。 */
        INCOMPLETE,

        /** 工作区不安全或还原过程出错（工作区已被回收站回滚）。 */
        FAILED,
    }

    /**
     * 还原到该轮快照。
     *
     * 只做「移走 → 拷回」，绝不先删空：任何异常都会用刚移走的回收站内容回滚，
     * 保证工作区不会因为一次还原而变成空目录。
     */
    fun restore(workspace: File, filesDir: File, sessionKey: String, index: Int): Outcome {
        if (!isSnapshotSafe(workspace)) return Outcome.FAILED
        val src = roundDir(filesDir, sessionKey, index)
        if (!src.isDirectory) return Outcome.NO_SNAPSHOT
        // 关键防护：不完整的快照绝不用于还原（旧实现正是这里把源码删空的）
        if (!isComplete(src)) return Outcome.INCOMPLETE

        val trash = trashDir(filesDir, sessionKey, index)
        if (!trash.mkdirs()) return Outcome.FAILED
        workspace.mkdirs()

        // 1) 现有内容移入回收站（可回滚），而不是删除
        val moved = mutableListOf<Pair<File, File>>()
        runCatching {
            workspace.listFiles()?.forEach { f ->
                if (f.name in skipNames) return@forEach
                val dest = File(trash, f.name)
                val ok = f.renameTo(dest) || runCatching {
                    if (f.isDirectory) f.copyRecursively(dest, overwrite = true)
                    else f.copyTo(dest, overwrite = true)
                    f.deleteRecursively()
                    true
                }.getOrDefault(false)
                if (ok) moved += f to dest
            }
        }

        // 2) 拷回快照；失败则按回收站回滚
        val copied = runCatching {
            src.walkTopDown().forEach { f ->
                if (!f.isFile || f.name == MANIFEST) return@forEach
                val out = File(workspace, f.relativeTo(src).path)
                out.parentFile?.mkdirs()
                f.copyTo(out, overwrite = true)
            }
            true
        }.getOrDefault(false)

        if (!copied) {
            // 回滚：清掉拷了一半的内容，再把回收站搬回去
            runCatching {
                workspace.listFiles()?.forEach { f ->
                    if (f.name !in skipNames) f.deleteRecursively()
                }
            }
            moved.forEach { (orig, backup) ->
                runCatching {
                    if (backup.isDirectory) backup.copyRecursively(orig, overwrite = true)
                    else backup.copyTo(orig, overwrite = true)
                }
            }
            return Outcome.FAILED
        }

        pruneTrash(filesDir)
        return Outcome.RESTORED
    }

    /** 丢弃某轮快照（不需要回收站，因为快照本身是副本）。 */
    fun discard(filesDir: File, sessionKey: String, index: Int) {
        runCatching { roundDir(filesDir, sessionKey, index).deleteRecursively() }
    }

    /** 回收站目录（还原前的旧内容备份），供排查/手工取回。 */
    fun trashPath(filesDir: File): File = trashRoot(filesDir)

    private fun cleanup(filesDir: File, sessionKey: String) {
        val dir = File(rootDir(filesDir), sessionKey)
        val rounds = dir.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("turn_") }
            ?.sortedByDescending { it.name.removePrefix("turn_").toIntOrNull() ?: 0 }
            ?: return
        rounds.drop(KEEP_ROUNDS).forEach { runCatching { it.deleteRecursively() } }
    }

    private fun pruneTrash(filesDir: File) {
        val dirs = trashRoot(filesDir).listFiles()?.filter { it.isDirectory } ?: return
        dirs.sortedByDescending { it.lastModified() }
            .drop(KEEP_TRASH)
            .forEach { runCatching { it.deleteRecursively() } }
    }

    /* ------------------------------------------------------------------ */
    /* 兼容：给「是否拍成功」用的旧签名（内部仍走 capture）                  */
    /* ------------------------------------------------------------------ */

    fun discardAll(filesDir: File) {
        runCatching { rootDir(filesDir).deleteRecursively() }
    }
}