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
import java.util.zip.Inflater
import java.io.ByteArrayOutputStream

/**
 * 真实 Git 历史读取：直接解压 `.git/objects` 里的对象，不依赖 git 二进制。
 * 支持松散对象 + packed-refs；遇到 packfile 内对象（无法简单解压）时沿该分支停止。
 */
object GitRepoReader {

    /**
     * 优先用 Termux 里的真实 git 读取（能处理 packfile，顺序与 GitHub 一致）；
     * 没有 git 时退回内置对象解析。
     */
    fun readPreferred(repoDir: File, limit: Int = 200): List<GitCommit> {
        val git = findGitDir(repoDir) ?: return emptyList()
        val root = git.parentFile ?: return emptyList()
        val viaCli = runGitLog(root, limit)
        if (viaCli.isNotEmpty()) return viaCli
        return read(repoDir, limit)
    }

    /** 调 git log --topo-order 并解析成提交列表。 */
    private fun runGitLog(root: File, limit: Int): List<GitCommit> {
        val ctx = cxyra.agent.agent.TermuxEnv.ctx() ?: return emptyList()
        cxyra.agent.agent.TermuxEnv.ensureInstalledSafely()
        val prefix = cxyra.agent.agent.TermuxEnv.prefixDir(ctx)
        val gitBin = File(prefix, "bin/git")
        if (!gitBin.exists()) return emptyList()
        return runCatching {
            val fmt = "%H%x1f%P%x1f%an%x1f%at%x1f%D%x1f%s%x1f%b%x1e"
            val cmd = "${gitBin.absolutePath} -C '${root.absolutePath}' log --topo-order -n $limit --pretty=format:'$fmt'"
            val proc = Runtime.getRuntime().exec(
                arrayOf(File(prefix, "bin/bash").absolutePath, "-c", cmd),
                cxyra.agent.agent.TermuxEnv.shellEnv(),
                root,
            )
            val text = proc.inputStream.bufferedReader().readText()
            proc.waitFor()
            if (text.isBlank()) return emptyList()
            val RS = 0x1E.toChar()
            val US = 0x1F.toChar()
            text.split(RS).mapNotNull { raw ->
                val rec = raw.trim()
                if (rec.isBlank()) return@mapNotNull null
                val f = rec.split(US)
                if (f.size < 5) return@mapNotNull null
                val sha = f[0].trim()
                val parents = f[1].trim().split(' ').filter { it.isNotBlank() }
                val author = f[2].trim()
                val epoch = f[3].trim().toLongOrNull() ?: 0L
                val refs = f[4].split(',').map { it.trim() }
                    .map { it.removePrefix("HEAD ->").trim() }
                    .filter { it.isNotBlank() && it != "HEAD" }.take(3)
                val subject = f.getOrNull(5)?.trim().orEmpty()
                val body = f.getOrNull(6)?.trim().orEmpty()
                GitCommit(
                    sha = sha, parents = parents, subject = subject, body = body,
                    author = author,
                    authorKind = if (looksLikeAgent(author, body.ifBlank { subject })) "agent" else "person",
                    date = relativeTime(epoch), refs = refs,
                )
            }
        }.getOrDefault(emptyList())
    }

    /** 读取仓库最近 [limit] 条提交（新→旧）。找不到仓库返回空列表。 */
    fun read(repoDir: File, limit: Int = 200): List<GitCommit> {
        val gitDir = findGitDir(repoDir) ?: return emptyList()
        val headRef = readText(File(gitDir, "HEAD"))?.trim() ?: return emptyList()

        // HEAD → 起始 sha（支持 detached HEAD）
        val tipSha = when {
            headRef.startsWith("ref:") -> resolveRef(gitDir, headRef.removePrefix("ref:").trim())
            headRef.length >= 40 -> headRef
            else -> null
        } ?: return emptyList()

        val refsBySha = mutableMapOf<String, MutableList<String>>()
        collectRefs(gitDir, refsBySha)

        val out = mutableListOf<GitCommit>()
        val seen = mutableSetOf<String>()
        // 广度优先：先主干再合并进来的父提交，天然接近 git log 顺序
        val queue = ArrayDeque<String>()
        queue.add(tipSha)
        while (queue.isNotEmpty() && out.size < limit) {
            val sha = queue.removeFirst()
            if (!seen.add(sha)) continue
            val obj = readCommitObject(gitDir, sha) ?: continue
            val refs = refsBySha[sha].orEmpty()
            out += GitCommit(
                sha = sha,
                parents = obj.parents,
                subject = obj.message.lineSequence().firstOrNull()?.trim().orEmpty(),
                body = obj.message.lineSequence().drop(1).joinToString("\n").trim(),
                author = obj.authorName,
                authorKind = if (looksLikeAgent(obj.authorName, obj.message)) "agent" else "person",
                date = relativeTime(obj.authorEpochSeconds),
                refs = refs,
                files = emptyList(),
            )
            obj.parents.forEach { queue.add(it) }
            // 当前检出的分支排在 refs 首位
            if (sha == tipSha) {
                val headName = headRef.removePrefix("ref:").trim().removePrefix("refs/heads/")
                if (headName.isNotBlank() && refsBySha[sha]?.contains(headName) != true) {
                    refsBySha.getOrPut(sha) { mutableListOf() }.add(0, headName)
                    out[out.lastIndex] = out.last().copy(
                        refs = refsBySha.getValue(sha).distinct().take(3)
                    )
                }
            }
        }
        return out
    }

    /**
     * 在多个候选目录里寻找 git 仓库：
     * 工作区本身、工作区下的直接子目录（AI 常把仓库 clone 到 work/xxx），
     * 以及最近的几个子目录（找 .git 存在的那一层）。
     */
    fun findRepo(roots: List<File>, maxDepth: Int = 3): File? {
        roots.forEach { root ->
            if (!root.isDirectory) return@forEach
            findGitDir(root)?.let { return root }
            // 广度优先看子目录（限制数量，避免扫全盘）
            val queue = ArrayDeque<Pair<File, Int>>()
            root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.take(40)?.forEach { queue.add(it to 1) }
            while (queue.isNotEmpty()) {
                val (dir, depth) = queue.removeFirst()
                if (File(dir, ".git").exists()) return dir
                if (depth >= maxDepth) continue
                dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.take(12)?.forEach { queue.add(it to depth + 1) }
            }
        }
        return null
    }

    /** 仓库根目录（用于标题）：优先远端地址里的 owner/repo，否则用目录名。 */
    fun repoLabel(repoDir: File): String {
        val gitDir = findGitDir(repoDir) ?: return repoDir.name
        val cfg = readText(File(gitDir, "config")).orEmpty()
        val url = Regex("""url\s*=\s*(\S+)""").find(cfg)?.groupValues?.get(1)
        if (url != null) {
            val cleaned = url.removeSuffix(".git").trimEnd('/')
            val parts = cleaned.split('/', ':').filter { it.isNotBlank() }
            if (parts.size >= 2) return parts.takeLast(2).joinToString("/")
        }
        return repoDir.name
    }

    /* ───────────── 内部实现 ───────────── */

    private data class CommitObj(val parents: List<String>, val authorName: String, val authorEpochSeconds: Long, val message: String)

    private fun findGitDir(start: File): File? {
        var dir: File? = start
        var hops = 0
        while (dir != null && hops < 6) {
            val cand = File(dir, ".git")
            if (cand.isDirectory) return cand
            // worktree: .git 是文件，内容 "gitdir: /path"
            if (cand.isFile) {
                val line = readText(cand)?.trim().orEmpty()
                if (line.startsWith("gitdir:")) {
                    val p = line.removePrefix("gitdir:").trim()
                    val resolved = if (File(p).isAbsolute) File(p) else File(dir, p)
                    if (resolved.isDirectory) return resolved
                }
            }
            dir = dir.parentFile
            hops++
        }
        return null
    }

    private fun resolveRef(gitDir: File, ref: String): String? {
        val loose = File(gitDir, ref)
        if (loose.isFile) return readText(loose)?.trim()
        // packed-refs
        val packed = File(gitDir, "packed-refs")
        if (packed.isFile) {
            val hit = packed.readLines().firstOrNull { line ->
                !line.startsWith("#") && !line.startsWith("^") &&
                    line.trim().split(' ').let { it.size == 2 && it[1] == ref }
            }
            if (hit != null) return hit.trim().split(' ')[0]
        }
        return null
    }

    private fun collectRefs(gitDir: File, into: MutableMap<String, MutableList<String>>) {
        val heads = File(gitDir, "refs/heads")
        heads.listFiles()?.forEach { f ->
            readText(f)?.trim()?.let { sha -> into.getOrPut(sha) { mutableListOf() }.add(f.name) }
        }
        val packed = File(gitDir, "packed-refs")
        if (packed.isFile) {
            packed.forEachLine { line ->
                if (line.startsWith("#") || line.startsWith("^")) return@forEachLine
                val parts = line.trim().split(' ')
                if (parts.size == 2 && parts[1].startsWith("refs/heads/")) {
                    into.getOrPut(parts[0]) { mutableListOf() }.add(parts[1].removePrefix("refs/heads/"))
                }
            }
        }
    }

    /** 读并解压一个 commit 对象；packfile 内的对象读不到就返回 null。 */
    private fun readCommitObject(gitDir: File, sha: String): CommitObj? {
        if (sha.length < 40) return null
        val path = File(gitDir, "objects/${sha.take(2)}/${sha.drop(2)}")
        if (!path.isFile) return null
        val raw = inflate(path.readBytes()) ?: return null
        val headerEnd = raw.indexOf(0.toByte())
        if (headerEnd <= 0) return null
        val header = String(raw, 0, headerEnd, Charsets.UTF_8)
        if (!header.startsWith("commit ")) return null
        val body = String(raw, headerEnd + 1, raw.size - headerEnd - 1, Charsets.UTF_8)

        val parents = mutableListOf<String>()
        var authorName = ""
        var epoch = 0L
        val msg = StringBuilder()
        var inMessage = false
        body.lineSequence().forEach { line ->
            when {
                inMessage -> msg.append(line).append('\n')
                line.isEmpty() -> inMessage = true
                line.startsWith("parent ") -> parents += line.removePrefix("parent ").trim()
                line.startsWith("author ") -> {
                    val v = line.removePrefix("author ")
                    // "Name <mail> 1700000000 +0800"
                    val m = Regex("""^(.*?)\s*<[^>]*>\s*(\d+)\s*([+-]\d{4})?$""").find(v)
                    if (m != null) {
                        authorName = m.groupValues[1].trim()
                        epoch = m.groupValues[2].toLongOrNull() ?: 0L
                    } else authorName = v.substringBefore('<').trim()
                }
            }
        }
        return CommitObj(parents, authorName, epoch, msg.toString().trim())
    }

    private fun inflate(data: ByteArray): ByteArray? = runCatching {
        val inf = Inflater()
        inf.setInput(data)
        val out = ByteArrayOutputStream(data.size * 4)
        val buf = ByteArray(8192)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0) {
                if (inf.needsInput() || inf.needsDictionary()) break
            } else out.write(buf, 0, n)
        }
        inf.end()
        out.toByteArray()
    }.getOrNull()

    private fun readText(f: File): String? =
        runCatching { if (f.isFile) f.readText().trim() else null }.getOrNull()

    private fun looksLikeAgent(name: String, message: String): Boolean {
        val n = name.lowercase()
        return n.contains("agent") || n.contains("cxyra") || n.contains("bot") ||
            message.contains("[agent]", ignoreCase = true) ||
            message.contains("Co-authored-by: Cxyra", ignoreCase = true)
    }

    private fun relativeTime(epochSeconds: Long): String {
        if (epochSeconds <= 0) return ""
        val diff = System.currentTimeMillis() / 1000 - epochSeconds
        val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
        return when {
            diff < 60 -> if (en) "just now" else "刚刚"
            diff < 3600 -> if (en) "${diff / 60} min ago" else "${diff / 60} 分钟前"
            diff < 86_400 -> if (en) "${diff / 3600} h ago" else "${diff / 3600} 小时前"
            diff < 2_592_000 -> if (en) "${diff / 86_400} d ago" else "${diff / 86_400} 天前"
            else -> if (en) "${diff / 2_592_000} mo ago" else "${diff / 2_592_000} 个月前"
        }
    }
}
