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

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 会话持久化 —— 事件溯源 JSONL（文档第五节）。
 *
 * 文件布局：filesDir/agent/sessions/<sessionId>/session.jsonl + meta.json
 * 第一行 header {type:"session", version, id, createdAt, title?}，随后每行一个事件。
 * 追加写、永不重写；压缩/裁剪通过 compaction 事件记录（原始数据保留）。
 */
class SessionStore(private val root: File) {

    private companion object {
        /**
         * 标题推导里要滤掉的虚词。
         *
         * 不滤的话，「我」「的」「这个」「一下」这类词在任何一句话里都高频出现，
         * 按词频排第一的永远是它们，标题就变成「这个 · 一下」。
         */
        val TITLE_STOP = setOf(
            "这个", "那个", "一下", "我们", "你们", "他们", "什么", "怎么", "为什么",
            "就是", "还是", "可以", "然后", "现在", "已经", "如果", "因为", "所以",
            "但是", "而且", "以及", "还有", "一个", "没有", "不是", "就是", "自己",
            "时候", "问题", "东西", "地方", "需要", "应该", "可能", "这样", "那样",
            "帮我", "给我", "请你", "麻烦", "谢谢", "你好", "好的", "继续", "开始",
            "一下", "之前", "之后", "里面", "上面", "下面", "左边", "右边",
        )

        /** 整条消息就是一句附和：不参与标题推导。 */
        val TITLE_FILLER = setOf(
            "ok", "okay", "yes", "no", "go", "继续", "好的", "好", "嗯", "哦", "行",
            "可以", "对", "是的", "没问题", "收到", "谢谢", "在吗", "开始吧", "加油",
        )
    }

    data class SessionMeta(
        val id: String,
        val title: String,
        val createdAt: Long,
        val updatedAt: Long,
        val file: File,
        /** 创建时所属工作区（路径）；空=迁移前的老会话，按当前工作区归类 */
        val workspaceId: String = "",
        /**
         * 用户手动改过名字。
         *
         * 置位后自动推导的标题一律不再覆盖 —— 用户亲手起的名字必须留得住，
         * 否则下一次提问标题就被「内容推导」冲掉，改名等于白改。
         */
        val pinned: Boolean = false,
    )

    data class SessionEvent(
        val seq: Int,
        val type: String,
        val time: Long,
        val data: JSONObject,
    )

    /** 一次 API 请求的实测用量（时间 + prompt+输出 tokens），用于按天/周汇总。 */
    data class UsageTick(val time: Long, val tokens: Long)

    private val sessionsDir: File get() = File(root, "sessions").apply { mkdirs() }
    private val lock = Any()

    /* ---- 创建 / 打开 ---- */

    fun create(workspaceId: String = ""): String {
        val id = "s_" + UUID.randomUUID().toString().replace("-", "").take(20)
        val dir = dirOf(id).apply { mkdirs() }
        val header = JSONObject()
            .put("type", "session")
            .put("version", 1)
            .put("id", id)
            .put("createdAt", System.currentTimeMillis())
        File(dir, "session.jsonl").writeText(header.toString() + "\n")
        writeMeta(
            id,
            SessionMeta(
                id = id, title = "",
                createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis(),
                file = File(dir, "session.jsonl"),
                workspaceId = workspaceId,
            )
        )
        return id
    }

    private fun dirOf(id: String) = File(sessionsDir, id)
    private fun logFile(id: String) = File(dirOf(id), "session.jsonl")
    private fun meterFile(id: String) = File(dirOf(id), "meter.jsonl")

    /**
     * 会话是否「真的存在」。
     *
     * 判据是 meta.json 或 session.jsonl 任一存在，而不是 readEvents().isNotEmpty()：
     * readEvents 跳过 header 行，刚创建还没提问的空会话返回空 list，
     * 用它判断会把空壳会话误判成不存在 → 发送时重建新会话、旧会话残留成空标题。
     */
    fun exists(id: String): Boolean {
        if (id.isBlank()) return false
        val dir = dirOf(id)
        return dir.isDirectory && (metaFile(id).exists() || logFile(id).exists())
    }

    /** 追加一条计量/上下文审计日志（每请求一行 JSON），便于逐条核对统计口径。 */
    fun appendMeter(id: String, data: JSONObject) {
        if (id.isBlank()) return
        synchronized(lock) {
            val f = meterFile(id)
            f.parentFile?.mkdirs()
            f.appendText(data.toString() + "\n")
        }
    }

    /** 追加事件（同步落盘；调用方在 IO 线程）。返回 seq。 */
    fun append(id: String, type: String, data: JSONObject): Int = synchronized(lock) {
        val f = logFile(id)
        val seq = if (f.exists()) countLines(f) - 1 else 0
        f.appendText(
            JSONObject()
                .put("type", type)
                .put("time", System.currentTimeMillis())
                .put("data", data)
                .toString() + "\n"
        )
        touch(id)
        seq
    }

    /**
     * 时间回溯：删除第 [userIndex] 个 user/message 及其之后的所有事件。
     *
     * 事件日志是追加写的；撤回必须真正截断，否则切换会话或重进 App 时旧内容会复活。
     */
    fun truncateFromUser(id: String, userIndex: Int) {
        if (userIndex < 0) return
        val f = logFile(id)
        if (!f.exists()) return
        synchronized(lock) {
            val lines = f.readLines()
            if (lines.size <= 1) return
            var seen = -1
            var cut = lines.size
            for (i in 1 until lines.size) {
                val line = lines[i]
                if (line.isBlank()) continue
                val type = runCatching { JSONObject(line).optString("type") }.getOrDefault("")
                if (type == "user/message") {
                    seen++
                    if (seen == userIndex) {
                        cut = i
                        break
                    }
                }
            }
            if (cut < lines.size) {
                f.writeText(lines.take(cut).joinToString("\n") + "\n")
                touch(id)
            }
        }
    }

    /** 读取全部事件（不含 header）。 */
    fun readEvents(id: String): List<SessionEvent> {
        val f = logFile(id)
        if (!f.exists()) return emptyList()
        val out = mutableListOf<SessionEvent>()
        f.readLines().forEachIndexed { idx, line ->
            if (line.isBlank() || idx == 0) return@forEachIndexed
            runCatching {
                val o = JSONObject(line)
                out.add(SessionEvent(idx - 1, o.getString("type"), o.getLong("time"), o.getJSONObject("data")))
            }
        }
        return out
    }

    /* ---- 会话列表 / 标题 / 元数据 ---- */

    fun listSessions(): List<SessionMeta> {
        val out = mutableListOf<SessionMeta>()
        sessionsDir.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            val meta = readMeta(dir.name) ?: return@forEach
            out += meta
        }
        return out.sortedByDescending { it.updatedAt }
    }

    private fun metaFile(id: String) = File(dirOf(id), "meta.json")

    private fun readMeta(id: String): SessionMeta? = runCatching {
        val mf = metaFile(id)
        if (!mf.exists()) return null
        val o = JSONObject(mf.readText())
        SessionMeta(
            id = o.getString("id"),
            title = o.optString("title", ""),
            createdAt = o.getLong("createdAt"),
            updatedAt = o.getLong("updatedAt"),
            file = logFile(id),
            workspaceId = o.optString("workspaceId", ""),
        )
    }.getOrNull()

    private fun writeMeta(id: String, meta: SessionMeta) {
        metaFile(id).writeText(
            JSONObject()
                .put("id", meta.id)
                .put("title", meta.title)
                .put("createdAt", meta.createdAt)
                .put("updatedAt", meta.updatedAt)
                .put("workspaceId", meta.workspaceId)
                .toString() + "\n"
        )
    }

    private fun touch(id: String) {
        val m = readMeta(id) ?: return
        writeMeta(id, m.copy(updatedAt = System.currentTimeMillis()))
    }

    /**
     * 标题事件（最后一条生效；source: derived | user）。
     *
     * 规则：
     *   · source = "user"（用户手改）→ 写入并**置 pinned**，此后自动推导永不覆盖；
     *   · 其余来源（按内容推导）→ 只在未 pinned 时更新。
     * 以前还允许 "provider"（模型生成）覆盖，现在标题完全由用户内容决定，不再问模型。
     */
    fun setTitle(id: String, title: String, source: String) {
        if (title.isBlank()) return
        append(id, "session/title", JSONObject().put("title", title).put("source", source))
        val m = readMeta(id) ?: return
        if (source == "user") {
            writeMeta(id, m.copy(title = title.take(64), pinned = true))
            return
        }
        if (m.pinned) return
        writeMeta(id, m.copy(title = title.take(64)))
    }

    /**
     * 按「用户一直在聊什么」推导标题 —— 纯规则，不调用模型。
     *
     * 为什么不用首条提问：第一条常常只是「构建啊」「看看这个」这种开场，
     * 真正的主体是后面几轮反复出现的名词（项目名、模块名、要修的东西）。
     * 所以统计**全部**用户消息的词频，优先取跨轮反复出现、且最近仍在出现的词。
     */
    fun deriveTitle(prompts: List<String>): String {
        val texts = prompts.map { it.trim() }.filter { it.isNotEmpty() }
        if (texts.isEmpty()) return "新对话"
        // 纯附和（「好的」「继续」「嗯」）不算内容，避免它们把标题带偏
        val content = texts.filter { !isFiller(it) }.ifEmpty { texts }

        val count = HashMap<String, Int>()
        val lastSeen = HashMap<String, Int>()
        val firstSeen = HashMap<String, Int>()
        content.forEachIndexed { idx, t ->
            for (w in titleTerms(t)) {
                count[w] = count.getOrDefault(w, 0) + 1
                lastSeen[w] = idx
                if (w !in firstSeen) firstSeen[w] = idx
            }
        }
        if (count.isEmpty()) return content.last().replace(Regex("\\s+"), " ").take(20)

        val multiTurn = content.size >= 2
        val ranked = count.keys.sortedWith(
            compareByDescending<String> { if (multiTurn && count.getOrDefault(it, 0) >= 2) 1 else 0 }
                .thenByDescending { count.getOrDefault(it, 0) }
                .thenByDescending { lastSeen.getOrDefault(it, 0) }
                .thenBy { firstSeen.getOrDefault(it, 0) }
        )
        // 去重：被更长词包含的短词丢掉（「撤回」与「撤回消息」只留一个）
        val picked = mutableListOf<String>()
        for (w in ranked) {
            if (picked.any { it.contains(w) || w.contains(it) }) continue
            picked += w
            if (picked.size >= 3) break
        }
        if (picked.isEmpty()) return content.last().replace(Regex("\\s+"), " ").take(20)
        var title = picked.joinToString(" · ")
        if (title.length > 20) title = title.take(20)
        return title
    }

    /**
     * 重新按当前会话的全部用户消息推导标题并落盘。
     *
     * 每一轮用户发言后调用一次，标题就随「主体内容」演进，而不是钉死在第一句。
     * 返回新标题；没变化 / 已被用户 pin 住时返回 null（调用方据此决定要不要刷新侧栏）。
     */
    fun refreshDerivedTitle(id: String): String? {
        if (id.isBlank()) return null
        val meta = readMeta(id) ?: return null
        if (meta.pinned) return null
        val prompts = readEvents(id)
            .filter { it.type == "user/message" }
            .map { it.data.optString("text", "") }
        if (prompts.isEmpty()) return null
        val title = deriveTitle(prompts)
        if (title.isBlank() || title == meta.title) return null
        append(id, "session/title", JSONObject().put("title", title).put("source", "derived"))
        writeMeta(id, meta.copy(title = title.take(64)))
        return title
    }

    /** 从一段话里抽候选词：拉丁词/标识符原样保留，中文取 2–3 字滑窗并滤掉虚词。 */
    private fun titleTerms(text: String): List<String> {
        val out = LinkedHashSet<String>()
        Regex("[A-Za-z][A-Za-z0-9_.\\-]{1,}").findAll(text).forEach { m ->
            val w = m.value.trimEnd('.', '-', '_')
            if (w.length in 2..24) out += w
        }
        Regex("[\\u4e00-\\u9fa5]{2,}").findAll(text).forEach { m ->
            val run = m.value
            if (run.length <= 4) {
                if (run !in TITLE_STOP) out += run
            } else {
                for (n in 2..3) for (i in 0..run.length - n) {
                    val w = run.substring(i, i + n)
                    if (w !in TITLE_STOP) out += w
                }
            }
        }
        return out.filter { it.length >= 2 }.take(40)
    }

    /** 整条都是附和的短消息：不参与标题推导。 */
    private fun isFiller(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.length > 6) return false
        return t in TITLE_FILLER || t.all { it !in 'a'..'z' && it !in '0'..'9' && it in "嗯哦啊好吧对是的不没了行可以继续" }
    }

    /** 确定性 fallback 标题（无内容可用时的兜底）。 */
    fun fallbackTitle(text: String): String {
        val words = text.trim().split(Regex("\\s+"))
        val byWords = words.take(8).joinToString(" ")
        return if (byWords.length > 40) text.take(40) else byWords.ifBlank { "新对话" }
    }

    /* ---- 搜索 / 导出 ---- */

    /** 全文搜索所有会话（简单包含匹配，命中标题或事件文本）。 */
    fun searchSessions(query: String): List<Pair<SessionMeta, Int>> {
        val hits = mutableListOf<Pair<SessionMeta, Int>>()
        for (m in listSessions()) {
            var count = if (m.title.contains(query)) 1 else 0
            for (e in readEvents(m.id)) {
                if (e.data.toString().contains(query)) count++
            }
            if (count > 0) hits += m to count
        }
        return hits.sortedByDescending { it.second }
    }

    /**
     * 汇总所有会话的逐请求 token 用量（按真实调用时间）。
     *
     * 新日志读 meter.jsonl 的 requestTotal；没有 meter 的旧会话回退到
     * session.jsonl 里 usage 事件的累计差值，避免重复计数。
     */
    fun usageTicks(): List<UsageTick> {
        val out = mutableListOf<UsageTick>()
        sessionsDir.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            var rows = 0
            val meter = File(dir, "meter.jsonl")
            if (meter.exists()) {
                runCatching {
                    meter.useLines { lines ->
                        for (line in lines) {
                            if (line.isBlank()) continue
                            val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
                            val t = o.optLong("t", 0L)
                            val total = if (o.has("requestTotal")) {
                                o.optLong("requestTotal", 0L)
                            } else {
                                o.optLong("prompt", 0L) + o.optLong("output", 0L)
                            }
                            if (t > 0L && total > 0L) {
                                out += UsageTick(t, total)
                                rows++
                            }
                        }
                    }
                }
            }
            if (rows > 0) return@forEach
            var prev = 0L
            for (e in readEvents(dir.name)) {
                if (e.type != "usage") continue
                val total = e.data.optLong("total", 0L)
                val delta = total - prev
                if (delta > 0L) out += UsageTick(e.time, delta)
                prev = total
            }
        }
        return out
    }

    /** 导出为 Markdown 转写（省略内部事件，工具调用折叠）。 */
    fun exportMarkdown(id: String): String {
        val meta = readMeta(id)
        val sb = StringBuilder("# ${meta?.title?.ifBlank { "会话" } ?: "会话"}\n\n")
        val df = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).apply {
            timeZone = java.util.TimeZone.getTimeZone(AgentConfig.timeZoneId)
        }
        for (e in readEvents(id)) {
            when (e.type) {
                "user/message" -> sb.append("**用户**（${df.format(Date(e.time))}）\n${e.data.optString("text")}\n\n")
                "assistant/message" -> sb.append("**助手**（${df.format(Date(e.time))}）\n${e.data.optString("text")}\n\n")
                "tool/call" -> sb.append("> 🔧 调用 `${e.data.optString("name")}`：${e.data.optString("args").take(200)}\n\n")
                "tool/result" -> sb.append("> ↩ 结果：${e.data.optString("content").take(300)}\n\n")
            }
        }
        return sb.toString()
    }

    private fun countLines(f: File): Int = f.useLines { lines -> lines.count() }
}
