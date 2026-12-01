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
import java.util.concurrent.CopyOnWriteArrayList

/**
 * AI 对文件的每次写入/编辑留一份前后内容，供「更改的文件」卡片审批与撤回。
 *
 * 规则（用户要求）：
 * - 允许：保留修改，条目转为已允许，不再提供撤回；
 * - 拒绝：把文件还原成修改前的内容（新建文件则删除）。
 *
 * 记录只服务于界面，最多保留 200 条；切换会话时清空，避免串到别的对话。
 */
object FileChanges {

    data class Entry(
        val id: Long,
        val path: String,        // 展示用（模型传入的相对路径）
        val absPath: String,
        val isNew: Boolean,
        val added: Int,
        val deleted: Int,
        val before: String?,
        val after: String,
        val session: String,
        val at: Long = System.currentTimeMillis(),
    )

    enum class State { PENDING, APPROVED, REVERTED }

    /**
     * 变更记录。
     *
     * ⚠️ **不能用 `mutableStateListOf`**：写入发生在工具执行的 IO 协程里，
     * 而读取发生在 Compose 的组合线程。Compose 快照列表在跨线程并发读写时会抛
     * `IllegalStateException: Reading a state that was created after the snapshot
     * was taken` —— 表现为列表渲染那一帧直接闪退。
     *
     * 所以这里用线程安全的普通列表，再用一个 [version] 计数器提供可观察性：
     * 每次变更自增，界面读它建立重组依赖。
     */
    private val store = CopyOnWriteArrayList<Entry>()

    /**
     * 变更版本号：任何写操作后自增。
     *
     * ⚠️ **故意是普通 volatile 字段，不是 Compose State**。写入发生在工具执行的
     * IO 线程，如果这里用 `mutableStateOf`，主线程在已存在的组合快照里读它会抛
     * `Reading a state that was created after the snapshot was taken`。
     *
     * 界面侧通过 [listener] 感知变化：回调里把版本号搬到主线程的 Compose state，
     * 这样写的人（IO）和读的人（组合）都在各自的线程上，互不干扰。
     */
    @Volatile
    var version: Long = 0L
        private set

    /** 变更通知：在**写入线程**上调用，实现方负责切到主线程。 */
    @Volatile
    var listener: ((Long) -> Unit)? = null

    /** 只读快照（线程安全，返回的是不可变副本）。 */
    val entries: List<Entry> get() = store.toList()

    private val stateById = java.util.concurrent.ConcurrentHashMap<Long, State>()

    /** 已被用户撤回的文件（模型传入的相对路径）：统计列表里也不再显示。 */
    private val revertedStore = CopyOnWriteArrayList<String>()

    /** 已撤回路径的只读快照。 */
    val revertedPaths: List<String> get() = revertedStore.toList()

    private val seq = java.util.concurrent.atomic.AtomicLong(0)

    fun record(
        path: String,
        abs: File,
        before: String?,
        after: String,
        session: String,
        added: Int,
        deleted: Int,
    ) {
        // 同一文件又被改动：撤销记录失效，重新出现在变更列表
        revertedStore.remove(path)
        val id = seq.incrementAndGet()
        store.add(
            Entry(
                id = id,
                path = path,
                absPath = abs.absolutePath,
                isNew = before == null,
                added = added.coerceAtLeast(0),
                deleted = deleted.coerceAtLeast(0),
                before = before,
                after = after,
                session = session,
            )
        )
        stateById[id] = State.PENDING
        while (store.size > 200) {
            val old = store.removeAt(0)
            stateById.remove(old.id)
        }
        bump()
    }

    fun stateOf(e: Entry): State = stateById[e.id] ?: State.PENDING

    /**
     * 待审条目：同一路径只保留最新一条。
     *
     * AI 经常对同一个文件连续写多次（读 → 改 → 再改），逐条列出会让同一个
     * 文件名在面板里重复出现。这里按路径去重，只展示最后一笔改动。
     */
    fun pendingEntries(): List<Entry> {
        val out = LinkedHashMap<String, Entry>()
        store.forEach { e ->
            if (stateOf(e) == State.PENDING) out[e.path] = e
        }
        return out.values.sortedByDescending { it.id }
    }

    /** 可展示的条目：同一路径合并成一条；已允许的不再显示。 */
    fun visibleEntries(): List<Entry> {
        val out = LinkedHashMap<String, Entry>()
        store.forEach { e ->
            if (stateOf(e) == State.APPROVED) return@forEach
            out[e.path] = e
        }
        return out.values.sortedByDescending { it.id }
    }

    fun pendingCount(): Int = pendingEntries().size

    fun approve(e: Entry) {
        stateById[e.id] = State.APPROVED
        bump()
    }

    fun approveAll() {
        store.filter { stateOf(it) == State.PENDING }.forEach { stateById[it.id] = State.APPROVED }
        bump()
    }

    /** 拒绝：把文件还原到修改前；失败返回 false。 */
    fun revert(e: Entry): Boolean {
        val ok = runCatching {
            val f = File(e.absPath)
            if (e.isNew) {
                !f.exists() || f.delete()
            } else {
                val text = e.before ?: return@runCatching false
                f.parentFile?.mkdirs()
                f.writeText(text)
                true
            }
        }.getOrDefault(false)
        if (ok) {
            stateById[e.id] = State.REVERTED
            if (e.path !in revertedStore) revertedStore.add(e.path)
            val i = store.indexOfFirst { it.id == e.id }
            if (i >= 0) store.removeAt(i)
            bump()
        }
        return ok
    }

    /** 全部拒绝：按记录倒序还原，保证同一文件多次修改回到最初内容。 */
    fun revertAll(): Int {
        var n = 0
        store.filter { stateOf(it) == State.PENDING }
            .sortedByDescending { it.id }
            .forEach { if (revert(it)) n++ }
        return n
    }

    /** 版本自增并通知（可从任意线程调用）。 */
    private fun bump() {
        val v = version + 1
        version = v
        runCatching { listener?.invoke(v) }
    }

    fun clear() {
        store.clear()
        stateById.clear()
        revertedStore.clear()
        bump()
    }
}
