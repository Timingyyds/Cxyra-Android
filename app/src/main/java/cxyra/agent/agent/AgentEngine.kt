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

import cxyra.agent.AskStep
import cxyra.agent.Attachment
import cxyra.agent.DiffRow
import cxyra.agent.RowType
import cxyra.agent.ToolKind
import cxyra.agent.TraceNode
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Agent 主循环（文档第一/二节）：Step = 一次模型请求 + 它触发的工具执行；Turn = 0..N 个 Step。
 * 流式 UI 经 EngineUi 回调；持久化经 SessionStore；计量经 TokenMeter；
 * 压缩经 Compactor；后台任务经 JobRegistry；委派经 SubagentRunner。
 */
private const val MAX_COMPACTIONS_PER_TURN = 3

class AgentEngine(
    val store: SessionStore,
    val client: LlmClient,
    val meter: TokenMeter,
    val jobs: JobRegistry,
    val subagents: SubagentRunner,
    private val depth: Int = 0,
) {
    /** UI 桥（真实 UI 或子代理收集器）。 */
    interface EngineUi {
        fun onNode(node: TraceNode): Int                       // 追加节点，返回索引
        fun onUpdate(index: Int, node: TraceNode)              // 原位更新节点
fun onTextDelta(delta: String)
        /** 新的一次模型请求开始（首个 step 或重试）：清掉上一步残留的流式文本。 */
        fun resetStreamText() {}
        fun onReasoningDelta(delta: String)
        fun onFirstToken()
        fun onTurnStart()
        fun onTurnEnd(finalText: String, aborted: Boolean)
        /**
         * 正在等待下一次重试（指数退避中）。
         *
         * 退避期间引擎没在流式输出、也没结束本轮，界面若只看 working/streaming
         * 就会以为「本轮已经死了」并画出「本轮已中断」——实际马上还要继续。
         */
        fun onRetryWaiting(attempt: Int, code: String, waitMs: Long) {}
        suspend fun waitForAnswer(nodeIndex: Int): String?     // 阻塞等待 UI 回答；取消返回 null
        fun notify(title: String, body: String, kind: String)
        fun setTodos(todos: List<Pair<String, Boolean>>)
        fun setTodoActive(index: Int) {}
        fun presentFiles(files: List<String>)
        fun onUsage(tokensUsed: Int, window: Int, tps: Float, ttftMs: Long)
        /** 每个模型响应结束后的真实用量与上下文统计（用于会话累计与计量审计日志）。 */
        fun onResponseUsage(
            sessionId: String,
            usage: LlmUsage?,
            stats: TokenMeter.ContextStats? = null,
        ) {}
        fun onContextStats(stats: TokenMeter.ContextStats) {}
        fun onTitle(title: String)
        fun onSessionEvent(type: String, data: JSONObject)     // 已由 engine 落日志，UI 可选择响应
        /** 用户插队消息已注入历史：界面上补一条用户气泡。 */
        fun onSteerUserMessage(text: String) {}
        /**
         * 本轮产出了一张分析图 / 流程图（render_ui）——**属于结论，不属于过程**。
         *
         * 过程流里只留一行「分析图」记录；图本身由 UI 渲染在结论区顶部，
         * 和正文一起作为回答交付。
         */
        fun onGenUi(spec: String, title: String) {}
    }

    private val history = mutableListOf<LlmMessage>()
    var sessionId: String = ""
        private set
    private val observed = mutableSetOf<String>()
    private val todos = mutableListOf<Pair<String, Boolean>>()
    private var turnJob: Job? = null

    fun host(): ToolHost = EngineHost()

    /** 新对话：清空全部会话内状态（历史/待办/读前记录/守卫计数）。 */
    fun reset() {
        sessionId = ""
        history.clear()
        observed.clear()
        todos.clear()
        lastToolKey = null
        lastToolCount = 0
        lastToolResult = null
        turnCancelled = false
    }

    /* ═════════════════ system prompt ═════════════════ */

    /** 整个对话的上下文占用（Harness pressure 口径），用于恢复会话后的显示。 */
    fun estimateContextTokens(): Int =
        meter.project(systemPrompt(), history, Tools.apiChars()).projectedTokens

    fun estimateContextStats(): TokenMeter.ContextStats =
        meter.project(systemPrompt(), history, Tools.apiChars())

    private var quickTurn = false

    /* ── system 前缀缓存 ──────────────────────────────────────────────
     * provider 的前缀缓存只能命中「第一个变化点之前」的部分。system 是请求第一段，
     * 只要它逐字节不变，后面的全部历史就能一直命中。所以这里按 (mode,quick,Mcp)
     * 做记忆化，绝不把时间/待办/工作区这类每轮都变的东西拼进来。
     */
    private var sysCache: String = ""
    private var sysKey: String = ""

    private fun systemPrompt(): String {
        val mcp = cxyra.agent.mcp.McpClient.promptBlock()
        val key = "${AgentMode.current.id}|$quickTurn|${mcp.hashCode()}"
        if (sysCache.isNotEmpty() && key == sysKey) return sysCache
        sysCache = SystemPrompts.build(
            mode = AgentMode.current,
            workspace = "",
            now = "",
            todos = emptyList(),
            quick = quickTurn,
        ) + mcp
        sysKey = key
        return sysCache
    }

    /** 每轮都会变的事实：时间、工作区、语言、地区、待办、root 能力。拼成一条尾部消息。 */
    private fun runtimeContext(): String = SystemPrompts.runtimeContext(
        workspace = AgentConfig.workspace,
        now = SimpleDateFormat("yyyy-MM-dd HH:mm (EEEE)", if (AgentConfig.profileLanguage == "en") Locale.ENGLISH else Locale.CHINESE)
            .apply { timeZone = java.util.TimeZone.getTimeZone(AgentConfig.timeZoneId) }.format(Date()),
        todos = todos,
        language = AgentConfig.profileLanguage,
        region = AgentConfig.homeRegion,
        timeZoneId = AgentConfig.timeZoneId,
        approvalMode = AgentConfig.approvalMode,
        /*
         * 只在后台线程探测一次，结果有缓存（RootShell 内部 5s 失败缓存 / 成功后永久缓存），
         * 不会把 su 调用塞进每一轮请求的同步路径里。
         */
        rootAvailable = runCatching { cxyra.agent.RootShell.available() }.getOrDefault(false),
    )

    /**
     * 真正发给模型的 messages：system 在前、history 原样追加、runtime-context 收尾。
     *
     * runtime-context 必须是**最后一条**：它每轮都变，放在尾部时前面几百 K 的历史
     * 仍然整段命中缓存；放在 system 里则每分钟全量重算一次。
     */
    private fun wireMessages(): List<LlmMessage> {
        val sys = systemPrompt()
        val out = ArrayList<LlmMessage>(history.size + 2)
        out.add(LlmMessage("system", sys))
        out.addAll(history)
        val ctx = runtimeContext()
        if (ctx.isNotBlank()) out.add(LlmMessage("user", ctx, hidden = true))
        // 报告 §3.3：诊断日志，可直接验证前缀是否稳定（sys.hash 连续一致 = 命中）
        runCatching {
            android.util.Log.d(
                "CxyraCache",
                "system.len=${sys.length} system.hash=${sys.hashCode()} " +
                    "history=${history.size} ctx.len=${ctx.length} total=${out.size}"
            )
        }
        return out
    }


    /* ═════════════════ turn 执行 ═════════════════ */

    suspend fun runTurn(
        userText: String,
        images: List<LlmImage> = emptyList(),
        ui: EngineUi,
        existingSessionId: String? = null,
        quick: Boolean = false,
        pasteBlocks: List<String> = emptyList(),
        attachments: List<Attachment> = emptyList(),
    ): String {
        quickTurn = quick
        // 会话初始化
        lastToolName = null
        lastToolNameCount = 0
        // 用 exists()（看 meta.json + session.jsonl 是否在）判断会话是否存在，
        // 不能看 readEvents().isNotEmpty()：readEvents 跳过 header 行，
        // 刚创建还没提问的空会话会返回空 list → 被误判成「不存在」→ 又建一个新会话，
        // 旧的那个永远留成空壳（侧栏一堆「新对话」，重启后对话空但标题是旧的）。
        if (existingSessionId != null && store.exists(existingSessionId)) {
            sessionId = existingSessionId
            loadHistory(existingSessionId)
        } else {
            // 全新会话：必须彻底清空上一段记忆，绝不能串
            sessionId = store.create(WorkspaceStore.currentIdOrFallback())
            history.clear()
            observed.clear()
            todos.clear()
            lastToolKey = null
            lastToolCount = 0
            lastToolResult = null
        }

        // 用户消息
        /*
         * 只有附件、没有文字（用户直接甩一张图 / 一个文件）。
         *
         * 这里补一句占位文本，原因有两个：
         *  1) 主流 OpenAI 兼容接口对「content 里只有 image_url、没有 text 段」的
         *     user 消息处理不一致，有的直接 400；补一段文字最稳。
         *  2) 事件日志与标题都靠 userText：空串会让会话标题退化成「新对话」，
         *     重启回放也只剩一个空气泡。
         * 界面上显示的是 ChatTurn.prompt（仍为空），所以用户看不到这行占位。
         */
        val effectiveText = userText.ifBlank {
            val names = attachments.joinToString("、") { it.name }
            if (names.isNotBlank()) "（发送了附件：$names）" else "（发送了图片）"
        }
        val userMsg = LlmMessage("user", effectiveText, images = images.ifEmpty { null })
        history += userMsg
        // 把折叠的粘贴段一并存进事件：重启后回放仍能显示成图标而不是整段展开
        val userEvent = JSONObject().put("text", effectiveText)
        if (pasteBlocks.isNotEmpty()) {
            userEvent.put("paste_blocks", org.json.JSONArray(pasteBlocks))
        }
        // 附件同样落盘：content:// uri 重启后失效，回放只能靠私有目录里的副本
        if (attachments.isNotEmpty()) {
            val arr = org.json.JSONArray()
            attachments.forEach { a ->
                arr.put(
                    JSONObject()
                        .put("name", a.name)
                        .put("size", a.size)
                        .put("isImage", a.isImage)
                        .put("localPath", a.localPath ?: "")
                )
            }
            userEvent.put("attachments", arr)
        }
        store.append(sessionId, "user/message", userEvent)
        /*
         * 标题：按「用户一直在聊的主体内容」推导，每轮都刷新。
         *
         * 以前只在首轮用 fallbackTitle(首条提问) 钉一次，于是标题永远是
         * 「构建啊」「看看这个」这类开场白，跟对话真正在做什么完全无关；
         * 更早还试过让模型生成标题，那是多余的往返 —— 用户明确要求标题
         * 由自己的内容决定，不要 AI 判断。deriveTitle 是纯词频规则，
         * 用户手动改过名（pinned）则一律不覆盖。
         */
        runCatching {
            val derived = store.refreshDerivedTitle(sessionId)
            if (derived != null) ui.onTitle(derived)
        }

        return runSteps(ui, isNewTurn = true)
    }

    /** 工具结果附加上下文触发的后续 step（guard 提醒等）。 */
    private suspend fun continueSteps(ui: EngineUi): String = runSteps(ui, isNewTurn = false)

    /**
     * 插队续跑：用户在当前轮执行中插入一句新话。
     *
     * 与 [runTurn] 的区别是**不开新轮**——消息追加进同一轮的 history，
     * 然后从当前步继续跑。这样界面上的用户气泡落在本轮提问下方、
     * 已经生成的执行内容上方，trace 也接着往同一张卡里追加。
     */
    suspend fun steerResume(text: String, ui: EngineUi): String {
        if (text.isBlank()) return ""
        turnCancelled = false
        history += LlmMessage("user", text)
        store.append(sessionId, "user/message", JSONObject().put("text", text))
        return runSteps(ui, isNewTurn = false)
    }

    private suspend fun runSteps(ui: EngineUi, isNewTurn: Boolean): String {
        ui.onTurnStart()
        var turnAborted = false
        var finalText = ""
        try {
            var steps = 0
            var pendingContext: String? = null
            var overflowRetries = 0
            var compactionsThisTurn = 0          // 每轮压缩次数上限
            var lastCompactedAtTokens = 0         // 上次压缩后的压力，用于冷却
            /*
             * 思考计时：**每段思考独立计时**，不再整轮累计。
             *
             * 旧实现整轮只用一个计时基准，中间执行工具（读写文件、跑命令）的耗时
             * 也被算进下一次思考，于是界面上出现「第一段几秒 → 第二段几秒 →
             * 第三段十几秒 → 之后几十秒」一路往上加。
             * 现在每一步都新建一段思考节点，各自从本步开始时计时、各自保存自己的内容，
             * 历史记录里读回来的也是每段真实的耗时。
             */
            while (true) {
                if (turnCancelled) { turnAborted = true; finalText = "已取消"; break }
                steps++
                // 不再限制固定步数：工具调用可以一直继续，唯一上限是上下文窗口
                // 排队插话：用户在队列里点图标要求「立刻插入对话」的消息，在下一步边界注入
                steerProvider?.invoke()?.forEach { steerText ->
                    // 不设 hidden：这是用户主动说的话，后续轮次要带上这段上下文
                    history += LlmMessage("user", steerText)
                    store.append(sessionId, "user/message", JSONObject().put("text", steerText).put("steer", true))
                    // 界面上补一条用户气泡，否则用户看不到自己插了什么
                    ui.onSteerUserMessage(steerText)
                }
                if (pendingContext != null) {
                    history += LlmMessage("user", pendingContext, hidden = true)
                    store.append(sessionId, "developer/message", JSONObject().put("text", pendingContext))
                    pendingContext = null
                }

                // ── 步间压力压缩（对齐 Harness compactPressure）──
                // 1) 只在压力 ≥ 阈值时进入；2) 有重试上限；3) 每次压完重新测量，达标即停。
                if (AgentConfig.autoCompact && compactionsThisTurn < MAX_COMPACTIONS_PER_TURN) {
                    var pressure = meter.project(systemPrompt(), history, Tools.apiChars()).projectedTokens
                    val threshold = AgentConfig.thresholdTokens()
                    var attempts = 0
                    while (pressure >= threshold &&
                        attempts <= AgentConfig.compactionRetries &&
                        compactionsThisTurn < MAX_COMPACTIONS_PER_TURN &&
                        currentCoroutineContext().isActive
                    ) {
                        attempts++
                        val before = pressure
                        val compacted = Compactor.compact(
                            system = systemPrompt(),
                            messages = history.toList(),
                            client = client,
                            tools = Tools.toApiJson(),
                            pressureTokens = pressure,
                        ) { currentCoroutineContext().isActive }
                            ?: Compactor.compactLocally(history.toList(), "阈值触发")
                        if (compacted == null || compacted.size >= history.size) break

                        history.clear()
                        history += compacted
                        compactionsThisTurn++
                        pressure = meter.project(systemPrompt(), history, Tools.apiChars()).projectedTokens
                        lastCompactedAtTokens = pressure
                        val checkpointText = compacted.firstOrNull { it.role == "user" }?.content.orEmpty()
                        store.append(sessionId, "compaction",
                            Compactor.event(0, compacted.size, pressure, before, checkpointText))
                        store.appendMeter(sessionId, JSONObject()
                            .put("t", System.currentTimeMillis())
                            .put("event", "compaction")
                            .put("reason", "pressure")
                            .put("before", before)
                            .put("after", pressure))
                        ui.notify("上下文压缩", "历史已压缩为 checkpoint（${before} → ${pressure} tokens）", "info")
                        if (pressure < threshold) break
                    }
                }
                // 压缩之后仍然占满窗口：这一步就停，避免把超限请求发给模型
                var preStats = meter.project(systemPrompt(), history, Tools.apiChars())
                if (preStats.projectedTokens >= AgentConfig.contextWindow) {
                    // 仍超窗：先做一次本地折叠，压缩成功就继续本轮，而不是中止对话
                    val salvaged = Compactor.compactLocally(history.toList(), "超出窗口")
                    if (salvaged != null && salvaged.size < history.size) {
                        history.clear()
                        history += salvaged
                        compactionsThisTurn++
                        preStats = meter.project(systemPrompt(), history, Tools.apiChars())
                        lastCompactedAtTokens = preStats.projectedTokens
                        val afterTokens = preStats.projectedTokens
                        store.append(sessionId, "compaction",
                            Compactor.event(0, salvaged.size, afterTokens, preStats.pressureTokens))
                        ui.notify(
                            "上下文压缩",
                            if (afterTokens < AgentConfig.contextWindow)
                                "已压缩并继续（${afterTokens} / ${AgentConfig.contextWindow} tokens）"
                            else "已压缩，仍接近窗口上限",
                            "info"
                        )
                    }
                }
                if (preStats.projectedTokens >= AgentConfig.contextWindow) {
                    finalText = "（上下文已满：约 ${preStats.projectedTokens} / ${AgentConfig.contextWindow} tokens，已暂停。可继续发消息触发压缩，或新建会话）"
                    break
                }
                // 极端保护：防止工具/模型死循环把设备拖死（几乎不会触发）
                if (steps > AgentConfig.maxStepsPerTurn * 100) {
                    finalText = "（单轮步骤异常多，已暂停）"
                    break
                }

                /*
                 * 每一步都有自己的思考卡与计时基准：
                 * 新建节点 → 只显示本步耗时 → 本步 reasoning 只写进这张卡。
                 */
                val stepStartAt = System.currentTimeMillis()
                var thoughtIdx = -1
                run {
                    val idx = ui.onNode(
                        TraceNode(kind = ToolKind.Thought, label = "思考过程", running = true)
                    )
                    if (idx >= 0) thoughtIdx = idx
                }

                // 请求前兜底规范化：任何未闭合的 tool_calls 都会让服务端直接拒绝
                sanitizeHistory()
                // 请求（上下文溢出时：压缩后重试一次，对齐 Harness maxOverflowRetries）
                val heuristicAtRequest = meter.surfaceHeuristic(systemPrompt(), history, Tools.apiChars())
                val toolsJson = Tools.toApiJson()
                val response = try {
                    client.streamWithRetry(
                        messages = wireMessages(),
                        tools = toolsJson,
                        isActive = { currentCoroutineContext().isActive },
                        handlers = LlmClient.Handlers(
                            onTextDelta = { ui.onTextDelta(it) },
                            onReasoningDelta = { ui.onReasoningDelta(it) },
                            onFirstToken = { ui.onFirstToken() },
                            onAttemptStart = { ui.resetStreamText() },
                        ),
                        onRetry = { attempt, code, waitMs ->
                            ui.onRetryWaiting(attempt, code, waitMs)
                            ui.notify("模型重试", "第 $attempt 次（$code），${waitMs}ms 后重试", "warn")
                        },
                    )
                } catch (e: LlmException) {
                    if (e.code != "CONTEXT_WINDOW_EXCEEDED" || overflowRetries >= AgentConfig.maxOverflowRetries) throw e
                    overflowRetries++
                    val beforeTokens = meter.project(systemPrompt(), history, Tools.apiChars()).projectedTokens
                    // 对齐 Harness context-overflow：绕过阈值与保留策略，强制压一次安全区间
                    val compacted = Compactor.compact(
                        system = systemPrompt(),
                        messages = history.toList(),
                        client = client,
                        tools = toolsJson,
                        pressureTokens = Int.MAX_VALUE,
                    ) { currentCoroutineContext().isActive }
                        ?: Compactor.compactLocally(history.toList(), "溢出恢复")
                    if (compacted == null) throw e
                    history.clear()
                    history += compacted
                    val afterTokens = meter.project(systemPrompt(), history, Tools.apiChars()).projectedTokens
                    val cpText = compacted.firstOrNull { it.role == "user" }?.content.orEmpty()
                    store.append(sessionId, "compaction",
                        Compactor.event(0, compacted.size, afterTokens, beforeTokens, cpText))
                    store.appendMeter(sessionId, JSONObject()
                        .put("t", System.currentTimeMillis())
                        .put("event", "compaction")
                        .put("reason", "overflow")
                        .put("before", beforeTokens)
                        .put("after", afterTokens))
                    ui.notify("上下文溢出", "已压缩历史并重试请求（${beforeTokens} → ${afterTokens} tokens）", "warn")
                    continue
                }

                // 用量累计 + provider 采样锚定（prompt 不含输出）
                meter.record(response, promptEstimate = preStats.projectedTokens)
                val responseUsage = response.usage ?: LlmUsage(
                    inputTokens = preStats.projectedTokens.coerceAtLeast(0),
                    outputTokens = (
                        (TokenMeter.estimateText(response.text) - TokenMeter.BLOCK_OVERHEAD).coerceAtLeast(0) +
                            (TokenMeter.estimateText(response.reasoning) - TokenMeter.BLOCK_OVERHEAD).coerceAtLeast(0)
                        ),
                )
                if (response.usage != null) {
                    val promptTokens = response.usage.inputTokens +
                        response.usage.cacheReadTokens + response.usage.cacheWriteTokens
                    if (promptTokens > 0) meter.anchor(promptTokens, heuristicAtRequest)
                }

                /*
                 * 写回本段思考：只包含本步的 reasoning 与本步耗时，
                 * 不再把整轮累计内容与累计时间塞进同一张卡。
                 */
                val stepSec = ((System.currentTimeMillis() - stepStartAt) / 100).toInt()
                val stepSents = when {
                    response.reasoning.isNotBlank() -> response.reasoning
                        .split(Regex("[。；\\n]"))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .takeLast(24)
                        .map { it.take(400) }
                    else -> response.text.take(200).split("\n").take(2)
                        .map { it.trim() }.filter { it.isNotBlank() }
                        .ifEmpty { listOf("继续执行") }
                }
                /*
                 * 一律叫「思考过程」，不要按有没有 reasoning 分成「步骤 2 / 步骤 3」。
                 *
                 * 那样界面上同一轮里一排卡片名字各不相同，看着像在数步骤而不是在想事情；
                 * 而且老会话里已经把 "步骤 N" 写进了事件日志，重放时还会继续显示。
                 * 统一成固定名字后，新老会话都一致。
                 */
                val stepLabel = "思考过程"
                if (thoughtIdx >= 0) {
                    ui.onUpdate(thoughtIdx, TraceNode(
                        kind = ToolKind.Thought,
                        label = stepLabel,
                        sentences = stepSents,
                        seconds = stepSec,
                    ))
                }
                store.append(sessionId, "thought", JSONObject()
                    .put("label", stepLabel)
                    .put("sentences", JSONArray(stepSents))
                    .put("seconds", stepSec))

                // 结算 assistant 消息（工具调用一并持久化，恢复会话时才能还原完整上下文）
                history += LlmMessage("assistant", response.text.ifEmpty { null }, toolCalls = response.toolCalls.ifEmpty { null })
                val toolCallsJson = JSONArray().also { arr ->
                    response.toolCalls.forEach { c ->
                        arr.put(JSONObject().put("id", c.id).put("name", c.name).put("arguments", c.arguments))
                    }
                }
                store.append(sessionId, "assistant/message", JSONObject()
                    .put("text", response.text)
                    .put("toolCalls", toolCallsJson)
                    .put("usage", JSONObject()
                        .put("input", response.usage?.inputTokens ?: 0)
                        .put("output", response.usage?.outputTokens ?: 0)
                        .put("cacheRead", response.usage?.cacheReadTokens ?: 0))
                    .put("tps", response.tokensPerSec()))

                // assistant 已进入 surface：按 Harness 口径重新投影
                // projected = provider prompt + 采样后 surface 的启发式增量
                val contextStats = meter.project(systemPrompt(), history, Tools.apiChars())
                ui.onUsage(
                    contextStats.projectedTokens,
                    AgentConfig.contextWindow,
                    meter.lastTps,
                    meter.lastTtftMs,
                )
                ui.onContextStats(contextStats)
                ui.onResponseUsage(sessionId, responseUsage, contextStats)

                /*
                 * 这里原本在首个响应后调 generateTitleAsync 让模型起标题，已移除：
                 * 既多一次往返请求，又和用户的要求相反（标题要由他自己的对话内容决定，
                 * 不要 AI 判断）。标题改由 SessionStore.refreshDerivedTitle 在每轮
                 * user/message 落盘后按词频推导 —— 纯本地规则，零请求。
                 */

                if (response.finishReason == "length") {
                    finalText = response.text + "\n（输出达到 max_tokens 上限）"
                    break
                }

                // 无工具调用 → turn 结束
                if (response.toolCalls.isEmpty()) {
                    finalText = response.text
                    break
                }

                // 工具执行
                pendingContext = executeTools(response.toolCalls, ui)

                // 工具结果进入 surface 后再次投影，让上下文占用实时反映新增结果
                val afterTools = meter.project(systemPrompt(), history, Tools.apiChars())
                ui.onUsage(
                    afterTools.projectedTokens,
                    AgentConfig.contextWindow,
                    meter.lastTps,
                    meter.lastTtftMs,
                )
                ui.onContextStats(afterTools)

                // 中间小结论：工具执行完成后模型的解释文本，独立成段（下一段思考展开在其下方）
                if (response.text.isNotBlank()) {
                    ui.onNode(TraceNode(
                        kind = ToolKind.Say, label = "小结",
                        sentences = listOf(response.text),
                    ))
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            turnAborted = true
            finalText = "已取消"
            throw e
        } catch (e: LlmException) {
            finalText = "模型调用失败：${e.message}"
            ui.notify("模型错误", e.message ?: "", "warn")
        } finally {
            // 整个对话的上下文占用（Harness pressure 口径，含最后一条 assistant 回复）
            val contextStats = meter.project(systemPrompt(), history, Tools.apiChars())
            ui.onUsage(
                contextStats.projectedTokens,
                AgentConfig.contextWindow,
                meter.lastTps,
                meter.lastTtftMs,
            )
            ui.onContextStats(contextStats)
            ui.onTurnEnd(finalText, turnAborted)
        }
        return finalText
    }

    /* ═════════════════ 工具执行 ═════════════════ */

    private var lastToolKey: String? = null
    private var lastToolCount = 0
    private var lastToolResult: ToolResult? = null
    private var lastToolName: String? = null
    private var lastToolNameCount = 0

    private suspend fun executeTools(calls: List<LlmToolCall>, ui: EngineUi): String? {
        val results = mutableListOf<Pair<String, ToolResult>>()
        val mode = AgentMode.current

        // 严格串行：上一个工具完整结束（节点收尾+结果入库）后才创建/执行下一个。
        // 这与 VS Code / DeepSeek Harness 的 agent loop 一致：逐个工具 → 逐个结果 → 汇总给模型。
        for (call in calls) {
            val def = Tools.byName(call.name)
            val args = parseArgs(call.arguments)
            // 占位节点（running=true）在轮到它时才出现
            val nodeIdx = ui.onNode(placeholderNode(call, def, args))
            store.append(sessionId, "tool/call", JSONObject()
                .put("id", call.id).put("name", call.name).put("args", call.arguments.take(2000)))

            // 设置 → 工具 里关闭的工具组：直接拒绝
            if (!Tools.isEnabled(call.name)) {
                val r = ToolResult("工具 ${call.name} 已在设置→工具中关闭", isError = true)
                finishNode(ui, nodeIdx, call, def, args, r)
                store.append(sessionId, "tool/result", JSONObject()
                    .put("toolCallId", call.id).put("name", call.name)
                    .put("content", r.content.take(4000)).put("error", true).put("sources", r.extras.optJSONArray("sources") ?: JSONArray()))
                results += call.id to r
                continue
            }

            // 审批（复用占位节点，审批卡只出现一次；完全模式自动批准）
            if (def?.needsApproval?.invoke(args) == true && !mode.autoApprove) {
                val approved = requestApprovalNode(ui, "即将执行 ${def.name}：" + call.arguments.take(200), nodeIdx)
                if (!approved) {
                    val r = ToolResult("[拒绝] 用户拒绝了该操作", isError = true)
                    finishNode(ui, nodeIdx, call, def, args, r)
                    store.append(sessionId, "tool/result", JSONObject()
                        .put("toolCallId", call.id).put("name", call.name)
                        .put("content", r.content.take(4000)).put("error", r.isError).put("sources", r.extras.optJSONArray("sources") ?: JSONArray()))
                    results += call.id to r
                    continue
                }
            }

            // 防重复守卫（代码硬约束）：相同 name+arguments
            // 第 2 次直接复用上次结果不再执行；第 4 次强制拦截并收口。
            val key = call.name + ":" + call.arguments
            if (key == lastToolKey) {
                lastToolCount++
            } else {
                lastToolKey = key
                lastToolCount = 1
                lastToolResult = null
            }
            val cached = lastToolResult
            if (lastToolCount >= 2 && cached != null) {
                val blocked = lastToolCount >= 4
                val r = if (blocked) {
                    lastToolCount = 0
                    ToolResult(
                        "[guard] 已强制停止重复调用：${call.name} 用完全相同参数连续调用了 4 次以上，" +
                            "结果已在上下文中。不要再调用本工具，直接基于已有结果继续，或改用其他方法。",
                        isError = true,
                    )
                } else {
                    ToolResult(
                        "[reuse] 该调用与上一步参数完全相同，已直接复用上次结果（未重复执行）：\n" +
                            cached.content.take(4000),
                        isError = cached.isError,
                    )
                }
                finishNode(ui, nodeIdx, call, def, args, r)
                store.append(sessionId, "tool/result", JSONObject()
                    .put("toolCallId", call.id).put("name", call.name)
                    .put("content", r.content.take(4000)).put("error", r.isError).put("sources", r.extras.optJSONArray("sources") ?: JSONArray()))
                results += call.id to r
                continue
            }

            // 超时 + 执行（交互工具经 pendingNodeIdx 复用占位节点，杜绝重复卡片）
            val toolHost = host() as EngineHost
            toolHost.pendingNodeIdx = nodeIdx
            val r = withToolTimeout(def, args, toolHost) { toolArgs, h ->
                def?.execute(toolArgs, h) ?: ToolResult("unknown tool", isError = true)
            }
            toolHost.pendingNodeIdx = -1
            finishNode(ui, nodeIdx, call, def, args, r)
            store.append(sessionId, "tool/result", JSONObject()
                .put("toolCallId", call.id).put("name", call.name)
                .put("content", r.content.take(4000)).put("error", r.isError).put("sources", r.extras.optJSONArray("sources") ?: JSONArray()))
            results += call.id to r
            lastToolResult = r

            // 连续同类工具计数（跨 step，整轮内有效）
            if (call.name == lastToolName) lastToolNameCount++ else { lastToolName = call.name; lastToolNameCount = 1 }
        }

        // 连续同类工具守卫：同一工具连着调 4 次 → 强制提醒收口作答
        val contextNotes = StringBuilder()
        if (lastToolNameCount >= 4) {
            contextNotes.append("[system] 你已经连续 ${lastToolNameCount} 次调用 ${lastToolName}。现有信息通常已经足够，请立即汇总已有内容直接回答用户，不要再重复抓取/搜索。")
            lastToolNameCount = 0
        }
        for (call in calls) {
            val (id, r) = results.first { it.first == call.id }
            history += LlmMessage("tool", trimToolResult(r.content), toolCallId = id)
        }
        // 待办进度只认 AI 自己提交的 todo_write。
        // 以前这里会在每批工具后自动勾一格，导致「AI 只做完第一步，列表却已全部完成」，
        // 现在一律不替模型推进：AI 干完一步必须自己再调一次 todo_write。
        if (todos.isNotEmpty() && todos.any { !it.second } && calls.none { it.name == "todo_write" }) {
            val doneWork = calls.any { it.name in workTools }
            if (doneWork) {
                contextNotes.append(
                    "[system] 你这批动作已经改变/完成了实际工作，但待办清单没更新。" +
                        "如果这一步确实做完了，立刻调用 todo_write：把刚完成的那项置 completed，" +
                        "把下一步置 in_progress，然后再继续；如果还没做完，保持原状。待办卡里不能出现" +
                        "「还没做却已勾选」的项。"
                )
            }
        }
        // 溢出恢复：上下文窗口超限 → 先裁剪再压缩
        val pressure = meter.project(systemPrompt(), history, Tools.apiChars()).projectedTokens
        if (pressure > AgentConfig.contextWindow) {
            contextNotes.append("[system] 上下文占用已达 ${pressure} tokens，超过窗口 ${AgentConfig.contextWindow}。")
        }
        return contextNotes.toString().ifBlank { null }
    }

    /** 真正在推进任务、且通常对应待办一项的工具。 */
    private val workTools = setOf(
        "write", "edit", "multi_edit", "apply_patch", "shell", "adb_shell", "phone_control",
        "subagent", "browser_click", "browser_type", "browser_js", "browser_download",
        "schedule_create", "job_start", "present", "github_api", "github_download_repo",
    )

    private suspend fun withToolTimeout(
        def: ToolDef?,
        args: JSONObject,
        toolHost: ToolHost,
        block: suspend (JSONObject, ToolHost) -> ToolResult,
    ): ToolResult = try {
        // 强制暂停：外部取消旗标与协程取消同时生效，长工具/网络请求会被立刻打断
        kotlinx.coroutines.withTimeout(def?.timeoutMs ?: 120_000) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
                val watchdog = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    while (turnCancelled.not()) kotlinx.coroutines.delay(150)
                    job?.cancel(kotlinx.coroutines.CancellationException("user-cancelled"))
                }
                try {
                    block(args, toolHost)
                } finally {
                    watchdog.cancel()
                }
            }
        }
    } catch (e: ToolException) {
        ToolResult(e.message ?: "工具错误", isError = true)
    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
        ToolResult("[TOOL_TIMEOUT] 工具超时（${def?.timeoutMs ?: 120_000}ms）", isError = true)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        ToolResult("[工具异常] ${e.message}", isError = true)
    }

    private suspend fun requestApprovalNode(ui: EngineUi, message: String, reuseIdx: Int = -1): Boolean {
        // 复用占位节点（审批卡只出现一次）
        val idx = if (reuseIdx >= 0) reuseIdx
        else ui.onNode(TraceNode(kind = ToolKind.Agent, label = "等待审批", approval = message))
        val answer = ui.waitForAnswer(idx) ?: return false
        return answer == "Allow"
    }

    /**
     * 手动压缩：不管是否达到阈值，立即把较早历史折叠一次。
     * 先尝试模型摘要，失败则本地折叠；返回压缩前后的 token 数（失败返回 null）。
     */
    suspend fun compactNow(ui: EngineUi): Pair<Int, Int>? {
        // 对齐 Harness compactNow：空闲会话维护式压缩，不受阈值限制，
        // 只要存在安全可压缩区间就压一次；失败返回 null 由上层提示。
        if (history.size < 4) return null
        val before = meter.project(systemPrompt(), history, Tools.apiChars()).projectedTokens
        val summarized = Compactor.compact(
            system = systemPrompt(),
            messages = history.toList(),
            client = client,
            tools = Tools.toApiJson(),
            pressureTokens = Int.MAX_VALUE,   // 强制：忽略阈值门控
        ) { currentCoroutineContext().isActive }
        val effective = if (summarized != null && summarized.size < history.size) summarized
        else Compactor.compactLocally(history.toList(), "手动压缩")
        if (effective == null || effective.size >= history.size) return null
        history.clear()
        history += effective
        val after = meter.project(systemPrompt(), history, Tools.apiChars()).projectedTokens
        if (sessionId.isNotBlank()) {
            val cpText = effective.firstOrNull { it.role == "user" }?.content.orEmpty()
            store.append(sessionId, "compaction",
                Compactor.event(0, effective.size, after, before, cpText))
            store.appendMeter(sessionId, JSONObject()
                .put("t", System.currentTimeMillis())
                .put("event", "compaction")
                .put("reason", "manual")
                .put("before", before)
                .put("after", after))
        }
        ui.notify("上下文压缩", "历史已压缩为 checkpoint（${before} → ${after} tokens）", "info")
        return before to after
    }

    /* ═════════════════ 节点构建 ═════════════════ */

    private fun parseArgs(raw: String): JSONObject = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())

    private fun placeholderNode(call: LlmToolCall, def: ToolDef?, args: JSONObject): TraceNode {
        if (call.name.startsWith("browser_")) {
            val info = browserNodeInfo(call.name, args, null)
            return TraceNode(
                ToolKind.Fetch, "浏览器", url = info.url, detail = info.detail,
                actions = info.actions, running = true,
            )
        }
        val kindStr = def?.uiKind ?: "Mcp"
        val kind = runCatching { ToolKind.valueOf(kindStr) }.getOrDefault(ToolKind.Mcp)
        return when (kind) {
            ToolKind.Read -> TraceNode(kind, "读取", file = optStr(args, "file_path"), running = true)
            ToolKind.Write -> TraceNode(kind, "写入", file = optStr(args, "file_path"), running = true)
            ToolKind.Edit -> TraceNode(kind, "编辑", file = optStr(args, "file_path"), running = true)
            ToolKind.Glob -> TraceNode(kind, if (call.name == "present") "交付" else "搜索文件",
                detail = if (call.name == "present") "准备交付文件…" else optStr(args, "pattern", ""),
                running = true)
            ToolKind.Search -> TraceNode(kind, if (call.name == "web_search") "搜索" else "grep",
                detail = if (call.name == "web_search") queriesLabel(args) else optStr(args, "pattern", ""),
                running = true)
            ToolKind.Exec -> TraceNode(kind, if (call.name.startsWith("job") || call.name.startsWith("schedule")) "任务" else "运行",
                command = optStr(args, "command", call.name), running = true)
            ToolKind.Fetch -> TraceNode(kind, "抓取网页", url = optStr(args, "url"),
                actions = listOf("打开" to (optStr(args, "url", "").substringAfter("//").substringBefore('/'))), running = true)
            ToolKind.Todo -> TraceNode(kind, "任务清单", running = true)
            ToolKind.Ask -> TraceNode(kind, "需要你确认", steps = askStepsFromArgs(args), running = true)
            ToolKind.Agent -> TraceNode(kind, "等待审批", approval = optStr(args, "message"), running = true)
            ToolKind.SubAgent -> TraceNode(kind, optStr(args, "description", "子代理"),
                agentTask = optStr(args, "prompt").take(120), running = true)
            else -> TraceNode(ToolKind.Mcp, def?.name ?: call.name,
                detail = args.toString().take(120).ifBlank { call.name }, running = true)
        }
    }

    private data class BrowserNodeInfo(
        val url: String,
        val detail: String,
        val actions: List<Pair<String, String>>,
    )

    private fun browserNodeInfo(name: String, args: JSONObject, resultChars: Int?): BrowserNodeInfo {
        val current = BrowserRuntime.snapshot().url
        val argUrl = optStr(args, "url")
        val url = (if (argUrl.startsWith("http")) argUrl else current).takeIf { it.startsWith("http") } ?: ""
        val short = url.substringAfter("//").substringBefore('/').ifBlank { "当前页面" }
        val action: Pair<String, String> = when (name) {
            "browser_open", "browser_navigate" -> "打开" to short
            "browser_read" -> {
                val mode = when (optStr(args, "mode", "text")) {
                    "html" -> "DOM"
                    "source" -> "源码"
                    else -> "正文"
                }
                "读取" to (mode + if (resultChars != null) " ${resultChars} 字符" else "")
            }
            "browser_click" -> "点击" to optStr(args, "selector")
                .ifBlank { optStr(args, "text").ifBlank { "元素" } }
            "browser_type" -> "填写" to optStr(args, "selector", "输入框")
            "browser_js" -> "执行 JS" to optStr(args, "expression").take(30).ifBlank { "脚本" }
            "browser_network" -> "网络" to optStr(args, "type")
                .ifBlank { optStr(args, "filter").ifBlank { "全部请求" } }
            "browser_response" -> "响应" to "id=${args.optInt("id", -1)}"
            "browser_download" -> "下载" to short
            "browser_cookies" -> "Cookie" to "读取"
            "browser_credentials_save" -> "密码库" to "保存账号"
            "browser_credentials_list" -> "密码库" to "列出账号"
            "browser_credentials_delete" -> "密码库" to "删除账号"
            "browser_autofill" -> "自动填充" to optStr(args, "origin").ifBlank { short }
            "browser_console" -> "控制台" to "读取日志"
            "browser_devtools" -> "DevTools" to "连接信息"
            "browser_screenshot" -> {
                val m = when (optStr(args, "mode", "viewport").lowercase()) {
                    "full", "page", "fullpage" -> "整页"
                    "element", "node" -> "元素"
                    else -> "视口"
                }
                val target = optStr(args, "selector").ifBlank { optStr(args, "text") }
                "截图" to (if (target.isBlank()) m else "$m · $target")
            }
            else -> "操作" to name.removePrefix("browser_")
        }
        val detail = listOf(action.first, action.second).filter { it.isNotBlank() }.joinToString(" · ")
        return BrowserNodeInfo(url, detail, listOf(action))
    }

    private fun queriesLabel(args: JSONObject): String {
        val arr = args.optJSONArray("queries") ?: return optStr(args, "query", "")
        val parts = mutableListOf<String>()
        for (i in 0 until arr.length()) parts += arr.optString(i)
        return parts.joinToString(" / ")
    }

    private fun isPreviewable(file: String): Boolean {
        val ext = file.substringAfterLast('.', "").lowercase()
        return ext in setOf("html", "htm", "jsx", "tsx", "vue", "svelte")
    }

    private fun resolveFile(path: String): java.io.File {
        val file = java.io.File(path)
        return if (file.isAbsolute) file else java.io.File(AgentConfig.workspace, path)
    }

    private fun previewNode(file: String, code: String): TraceNode {
        val ext = file.substringAfterLast('.', "").lowercase()
        val lang = if (ext == "jsx" || ext == "tsx" || ext == "vue" || ext == "svelte") "jsx" else "html"
        val html = if (lang == "html") code else jsxPreviewHtml(code)
        return TraceNode(
            kind = ToolKind.Preview,
            label = "预览",
            file = file,
            previewLang = lang,
            previewCode = code,
            previewHtml = html,
            previewDesignH = 240,
        )
    }

    private fun jsxPreviewHtml(code: String): String {
        val escaped = code.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<style>html,body{margin:0;background:#0F0F0F;color:#E5E5E5;" +
            "font:12px/1.6 ui-monospace,Menlo,Consolas,monospace}pre{padding:12px;white-space:pre-wrap;word-break:break-word}</style>" +
            "</head><body><pre>$escaped</pre></body></html>"
    }


    private fun askStepsFromArgs(args: JSONObject): List<AskStep> {        val out = mutableListOf<AskStep>()
        val arr = args.optJSONArray("questions") ?: return out
        for (i in 0 until arr.length()) {
            val q = arr.getJSONObject(i)
            val opts = mutableListOf<String>()
            val oa = q.optJSONArray("options")
            if (oa != null) for (j in 0 until oa.length()) opts += oa.getString(j)
            out += AskStep(optStr(q, "question", "问题 ${i + 1}"), opts, optStr(q, "type", "radio"))
        }
        return out
    }

    private fun finishNode(
        ui: EngineUi, idx: Int, call: LlmToolCall, def: ToolDef?, args: JSONObject, r: ToolResult,
    ) {
        if (call.name.startsWith("browser_")) {
            if (call.name == "browser_screenshot" && !r.isError) {
                val path = optStr(r.extras, "path")
                if (path.isNotBlank()) {
                    ui.onUpdate(
                        idx,
                        TraceNode(
                            kind = ToolKind.Image,
                            label = "网页截图",
                            imagePath = path,
                            imageMeta = optStr(r.extras, "meta"),
                            detail = optStr(r.extras, "caption").ifBlank { BrowserRuntime.snapshot().url },
                            deliverable = path,
                        ),
                    )
                    return
                }
            }
            val info = browserNodeInfo(call.name, args, r.content.length)
            val snap = BrowserRuntime.snapshot()
            // 访问过的网页自动作为「来源」展示（本地 file:// 不算来源）
            val webSources = if (snap.url.startsWith("http")) {
                listOf(
                    (snap.title.ifBlank { snap.url.substringAfter("//").substringBefore('/') }) to snap.url
                )
            } else emptyList()
            ui.onUpdate(
                idx,
                TraceNode(
                    ToolKind.Fetch, "浏览器", url = info.url,
                    detail = info.detail + if (r.isError) " · 失败" else "",
                    actions = info.actions,
                    sources = webSources,
                    deliverable = if (call.name == "browser_download") {
                        optStr(r.extras, "path").takeIf { it.isNotBlank() }
                    } else null,
                ),
            )
            return
        }
        /* Generative UI：图属于**结论**，不属于过程 */
        if (call.name == "render_ui") {
            val spec = optStr(r.extras, "genui")
            if (spec.isNotEmpty()) {
                val title = optStr(r.extras, "title").ifBlank { "分析图" }
                // 图交给结论区渲染
                ui.onGenUi(spec, title)
                // 过程流只留一行记录，不再塞整张图
                ui.onUpdate(idx, TraceNode(ToolKind.Preview, "分析图", detail = title))
                return
            }
        }
        val kindStr = def?.uiKind ?: "Mcp"
        val kind = runCatching { ToolKind.valueOf(kindStr) }.getOrDefault(ToolKind.Mcp)
        val node = when (kind) {
            ToolKind.Read -> {
                val lines = r.content.lines()
                TraceNode(kind, "读取", file = optStr(args, "file_path"),
                    lineStart = args.optInt("offset", 1),
                    code = lines.take(14).joinToString("\n") { it.substringAfter(": ").take(90) })
            }
            ToolKind.Write -> {
                val file = optStr(args, "file_path")
                val content = optStr(args, "content", "")
                if (isPreviewable(file)) {
                    previewNode(file, content)
                } else {
                    TraceNode(kind, "写入", file = file,
                        add = r.extras.optInt("add", 0), del = 0, lineStart = 1,
                        code = content.lines().take(14).joinToString("\n") { it.take(90) })
                }
            }
            ToolKind.Edit -> {
                val file = optStr(args, "file_path")
                if (isPreviewable(file)) {
                    val content = runCatching { resolveFile(file).readText() }
                        .getOrDefault(optStr(args, "new_string", ""))
                    previewNode(file, content)
                } else {
                    val oldS = optStr(args, "old_string", "")
                    val newS = optStr(args, "new_string", "")
                    val diff = mutableListOf<DiffRow>()
                    oldS.lines().take(10).forEachIndexed { i, l -> diff += DiffRow(i + 1, null, RowType.Del, l.take(90)) }
                    newS.lines().take(10).forEachIndexed { i, l -> diff += DiffRow(null, i + 1, RowType.Add, l.take(90)) }
                    TraceNode(kind, "编辑", file = file,
                        add = r.extras.optInt("add", newS.lines().size), del = r.extras.optInt("del", oldS.lines().size),
                        diff = diff)
                }
            }
            ToolKind.Glob -> TraceNode(kind, if (call.name == "present") "交付文件" else "搜索文件",
                detail = if (call.name == "present")
                    (args.optJSONArray("files")?.let { fa -> (0 until fa.length()).joinToString(", ") { i -> optStr(fa.getJSONObject(i), "path") } } ?: "")
                else optStr(args, "pattern", ""),
                output = if (call.name != "present") r.content.take(1200) else null)
            ToolKind.Search -> TraceNode(kind, if (call.name == "web_search") "搜索" else "grep",
                detail = if (call.name == "web_search") "网页搜索" else optStr(args, "pattern", ""),
                output = if (call.name != "web_search") r.content.take(1400) else null,
                sources = sourcesFrom(r.extras))
            ToolKind.Exec -> {
                val artifacts = artifactsFrom(r.extras)
                if (artifacts.isNotEmpty()) ui.presentFiles(artifacts)
                TraceNode(kind, if (call.name == "shell") "运行" else call.name,
                    command = optStr(r.extras, "command", optStr(args, "command", call.name)),
                    output = r.content.take(1400),
                    exitCode = r.extras.optInt("exitCode", if (r.isError) 1 else 0),
                    durationMs = r.extras.optInt("duration", 0).takeIf { it > 0 },
                    sources = sourcesFrom(r.extras),
                    deliverable = artifacts.firstOrNull())
            }
            ToolKind.Fetch -> {
                val u = optStr(args, "url")
                val webSources = sourcesFrom(r.extras).ifEmpty {
                    if (u.startsWith("http")) {
                        listOf(u.substringAfter("//").substringBefore('/') to u)
                    } else emptyList()
                }
                TraceNode(kind, "抓取网页", url = u,
                    actions = listOf("打开" to u.substringAfter("//").substringBefore('/'),
                        "读取" to "正文 ${r.content.length} 字符"),
                    sources = webSources)
            }
            ToolKind.Todo -> TraceNode(kind, "任务清单", output = r.content.take(200))
            ToolKind.Ask -> TraceNode(kind, "需要你确认", steps = askStepsFromArgs(args))
            ToolKind.Agent -> TraceNode(kind, "等待审批", approval = optStr(args, "message"))
            ToolKind.SubAgent -> TraceNode(kind, optStr(args, "description", "子代理"),
                agentTask = optStr(args, "prompt").take(120),
                agentResult = r.content.take(200),
                children = listOf(cxyra.agent.AgentChild(
                    optStr(r.extras, "name", "subagent"), r.content.take(60),
                    r.extras.optInt("tools", 0), r.extras.optInt("seconds", 0))))
            else -> TraceNode(ToolKind.Mcp, def?.name ?: call.name, detail = r.content.take(200), output = r.content.take(1200))
        }
        ui.onUpdate(idx, node)
    }


    /** org.json 对 JSON null 的 optString 会返回字面 "null"，统一兜住。 */
    private fun optStr(o: JSONObject, key: String, fallback: String = ""): String {
        val v = o.opt(key) ?: return fallback
        return if (v === JSONObject.NULL) fallback else v.toString()
    }

    private fun sourcesFrom(extras: JSONObject): List<Pair<String, String>> {
        val arr = extras.optJSONArray("sources") ?: return emptyList()
        return (0 until arr.length()).take(4).map { i ->
            val o = arr.getJSONObject(i)
            (optStr(o, "title", "来源") to optStr(o, "url", ""))
        }
    }

    /** shell 等工具自动收集到的产物路径。 */
    private fun artifactsFrom(extras: JSONObject): List<String> {
        val arr = extras.optJSONArray("artifacts") ?: return emptyList()
        return (0 until arr.length()).take(24).mapNotNull { i ->
            optStr(arr.getJSONObject(i), "path").takeIf { it.isNotBlank() }
        }.distinct()
    }

    /* ═════════════════ 辅助 ═════════════════ */

    /** 工具结果精简（文档第十五节）：> 8192 字符时 head/tail 保留 + marker。 */
    private fun trimToolResult(content: String): String {
        val threshold = 8192
        if (content.length <= threshold) return content
        val head = content.take(4096)
        val tail = content.takeLast(1024)
        return head + "\n\n[... tool result middle pruned ...]\n\n" + tail
    }

    /* 已删除 generateTitleAsync：标题不再由模型生成，改由 SessionStore 按内容推导。 */

    /**
     * 规范化历史：任何带 toolCalls 的 assistant 后面都必须紧跟其全部 tool 响应。
     *
     * 用户中断、工具超时/崩溃、旧日志缺 tool/result 都会留下「只有 tool_calls、没有 tool 消息」
     * 的序列；OpenAI 兼容服务会直接返回
     * `INVALID_REQUEST: assistant message with 'tool_calls' must be followed by tool messages`。
     * 这里补齐缺失的 tool 响应并丢弃孤立的 tool 消息，保证每次请求都合法。
     */
    private fun sanitizeHistory() {
        if (history.isEmpty()) return
        val out = ArrayList<LlmMessage>(history.size)
        var i = 0
        while (i < history.size) {
            val m = history[i]
            if (m.role == "assistant" && !m.toolCalls.isNullOrEmpty()) {
                out += m
                val expected = m.toolCalls.map { it.id }
                val found = LinkedHashMap<String, LlmMessage>()
                var j = i + 1
                while (j < history.size && history[j].role == "tool") {
                    val id = history[j].toolCallId
                    if (id != null && id in expected && id !in found) found[id] = history[j]
                    j++
                }
                for (id in expected) {
                    out += found[id] ?: LlmMessage(
                        "tool",
                        "[interrupted] 该工具调用在上一次对话中被中断，没有返回结果。请勿重复调用，直接继续。",
                        toolCallId = id,
                    )
                }
                i = j
            } else if (m.role == "tool") {
                i++
            } else {
                out += m
                i++
            }
        }
        if (out.size != history.size) {
            history.clear()
            history += out
        }
    }

    private fun loadHistory(id: String) {
        history.clear()
        // 旧日志没有 toolCalls / toolCallId：按 tool/call 顺序合成 id，并与 tool/result 配对
        val pending = mutableListOf<LlmToolCall>()
        var synthetic = 0
        for (e in store.readEvents(id)) {
            when (e.type) {
                "compaction" -> {
                    // 重建时应用压缩：把此前的历史替换成当时的 checkpoint，
                    // 否则切换会话后上下文会恢复成压缩前的长度。
                    val cp = e.data.optString("checkpoint", "")
                    if (cp.isNotBlank()) {
                        history.clear()
                        pending.clear()
                        history += LlmMessage("user", cp)
                    } else if (e.data.has("shadowedTokenCount")) {
                        // 旧日志只有统计：把此前历史折叠为一条占位 checkpoint，
                        // 保证上下文长度不回退（细节无法恢复，但长度与压缩后一致）。
                        if (history.size > 1) {
                            history.clear()
                            pending.clear()
                            history += LlmMessage(
                                "user",
                                "This is an automatically generated checkpoint condensing an " +
                                    "earlier span of the conversation. Continue from the messages " +
                                    "that follow.",
                            )
                        }
                    }
                }
                "user/message" -> history += LlmMessage("user", optStr(e.data, "text"))
                "assistant/message" -> {
                    val text = optStr(e.data, "text")
                    val calls = mutableListOf<LlmToolCall>()
                    e.data.optJSONArray("toolCalls")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            calls += LlmToolCall(
                                id = o.optString("id", "call_${synthetic++}"),
                                name = o.optString("name"),
                                arguments = o.optString("arguments", "{}"),
                            )
                        }
                    }
                    if (text.isNotBlank() || calls.isNotEmpty()) {
                        history += LlmMessage("assistant", text.ifBlank { null }, toolCalls = calls.ifEmpty { null })
                    }
                    pending.clear()
                    pending += calls
                }
                "tool/call" -> {
                    val cid = e.data.optString("id", "").ifBlank { "call_${synthetic++}" }
                    val name = e.data.optString("name")
                    val args = e.data.optString("args", "{}")
                    val call = LlmToolCall(cid, name, args)
                    val last = history.lastOrNull()
                    if (last?.role == "assistant") {
                        val existing = last.toolCalls.orEmpty()
                        if (existing.none { it.id == cid }) {
                            history[history.lastIndex] = last.copy(toolCalls = existing + call)
                            pending += call
                        }
                    } else {
                        // 极端旧日志：assistant/message 缺失时补一条只含工具调用的 assistant
                        history += LlmMessage("assistant", null, toolCalls = listOf(call))
                        pending += call
                    }
                }
                "tool/result" -> {
                    val name = e.data.optString("name")
                    var cid = e.data.optString("toolCallId", "")
                    if (cid.isBlank()) {
                        val idx = pending.indexOfFirst { it.name == name }
                        cid = if (idx >= 0) pending[idx].id else ""
                    }
                    val content = optStr(e.data, "content")
                    if (content.isNotBlank()) {
                        history += LlmMessage("tool", content, toolCallId = cid.ifBlank { null })
                    }
                    if (cid.isNotBlank()) pending.removeAll { it.id == cid }
                }
            }
        }
        sanitizeHistory()
    }

    /** 序列化已完成对话（fork 子代理用）。 */
    fun transcript(): String = history.joinToString("\n") { m ->
        when (m.role) {
            "user" -> "用户：${m.content}"
            "assistant" -> "助手：${m.content ?: ""}"
            else -> null
        } ?: ""
    }

    fun setSession(id: String) {
        sessionId = id
        loadHistory(id)
    }

    fun cancelTurn() {
        turnJob?.cancel()
        turnCancelled = true
    }

    /* ═════════════════ 子代理回合 ═════════════════ */

    /** 隔离 UI 的子代理运行：无轨迹卡，收集最终文本与工具计数。 */
    suspend fun runSubagentTurn(prompt: String, childName: String, isActive: suspend () -> Boolean): SubagentOutcome {
        val start = System.currentTimeMillis()
        var toolCount = 0
        val text = StringBuilder()
        val childUi = object : EngineUi {
            override fun onNode(node: TraceNode): Int = 0.also { if (node.kind != ToolKind.Thought) toolCount++ }
            override fun onUpdate(index: Int, node: TraceNode) {}
            override fun onTextDelta(delta: String) { text.append(delta) }
            override fun onReasoningDelta(delta: String) {}
            override fun onFirstToken() {}
            override fun onTurnStart() {}
            override fun onTurnEnd(finalText: String, aborted: Boolean) {}
            override suspend fun waitForAnswer(nodeIndex: Int): String? = null
            override fun notify(title: String, body: String, kind: String) {}
            override fun setTodos(todos: List<Pair<String, Boolean>>) {}
            override fun presentFiles(files: List<String>) {}
            override fun onUsage(tokensUsed: Int, window: Int, tps: Float, ttftMs: Long) {}
            override fun onTitle(title: String) {}
            override fun onSessionEvent(type: String, data: JSONObject) {}
        }
        val stopReason = try {
            runTurn(prompt, ui = childUi)
            "completed"
        } catch (e: kotlinx.coroutines.CancellationException) {
            "aborted"
        } catch (e: Exception) {
            "error"
        }
        return SubagentOutcome(
            name = childName,
            output = text.toString().ifBlank { "（子代理无文本输出）" },
            stopReason = stopReason,
            seconds = ((System.currentTimeMillis() - start) / 1000).toInt(),
            toolCount = toolCount,
            sessionId = sessionId,
        )
    }

    /* ═════════════════ ToolHost 实现 ═════════════════ */

    private inner class EngineHost : ToolHost {
        /** executeTools 正在执行的占位节点下标：交互工具复用它，禁止重复建卡。 */
        var pendingNodeIdx = -1

        override fun workspace(): File = File(AgentConfig.workspace).apply { if (!exists()) mkdirs() }
        override fun sessionId(): String = this@AgentEngine.sessionId
        override fun isActive(): Boolean = !this@AgentEngine.turnCancelled

        override fun markObserved(absPath: String) { observed += absPath }
        override fun wasObserved(absPath: String): Boolean = absPath in observed

        override suspend fun askUser(questions: List<Triple<String, List<String>, String>>): List<String>? {
            val ui = uiRef ?: return null
            val steps = questions.map { AskStep(it.first, it.second, it.third) }
            /*
             * 复用 executeTools 已创建的占位节点，绝不二次建卡 ——
             * 但**必须把 steps 真正写进去**。
             *
             * 踩过的坑（用户报「明明向我提问，结果没弹询问框，直接结束了」）：
             * 这里原来只算了 idx，pendingNodeIdx >= 0 时既不建节点也不 onUpdate，
             * 于是列表里留着的还是那个**占位节点**（label=工具名、steps 为空）。
             * 而 ToolRow 的 defaultOpen 要求 steps.isNotEmpty() 才展开，
             * 占位节点不满足 → 整行是折叠的，AskWizard 根本不渲染，
             * 用户看不到问题、选不了选项，只能干等；模型那边 waitForAnswer
             * 永远等不到答案，最后超时收场，表现就是「直接结束了」。
             *
             * submitPlan 一直是对的（它建了 node 并 onUpdate），这里照它补齐。
             */
            val node = TraceNode(
                kind = ToolKind.Ask,
                label = "需要你确认",
                steps = steps,
                running = false,
            )
            val idx = if (pendingNodeIdx >= 0) pendingNodeIdx else ui.onNode(node)
            if (pendingNodeIdx >= 0) ui.onUpdate(idx, node)
            val answer = ui.waitForAnswer(idx) ?: return null
            return listOf(answer)
        }

        override suspend fun submitPlan(
            title: String,
            steps: List<String>,
        ): Triple<PlanDecision, List<String>, String>? {
            val ui = uiRef ?: return null
            val idx = if (pendingNodeIdx >= 0) pendingNodeIdx
            else ui.onNode(TraceNode(kind = ToolKind.Branch, label = "执行计划", question = title, options = steps))
            val node = TraceNode(
                kind = ToolKind.Branch,
                label = "执行计划",
                question = title,
                options = steps,
                running = false,
            )
            ui.onUpdate(idx, node)
            // 用户回答格式："approve" | "reject:<note>" | "edit:<步骤1|步骤2|…>"
            val answer = ui.waitForAnswer(idx) ?: return null
            return when {
                answer.startsWith("reject") -> Triple(
                    PlanDecision.REJECTED, steps, answer.substringAfter(':', "").trim()
                )
                answer.startsWith("edit:") -> {
                    val edited = answer.removePrefix("edit:")
                        .split('|').map { it.trim() }.filter { it.isNotEmpty() }
                    Triple(PlanDecision.APPROVED, edited.ifEmpty { steps }, "")
                }
                else -> Triple(PlanDecision.APPROVED, steps, "")
            }
        }

        override suspend fun requestApproval(message: String): Boolean =
            if (AgentMode.current.autoApprove) true
            else requestApprovalNode(uiRef!!, message, pendingNodeIdx)

        override suspend fun runSubagent(prompt: String, mode: String, name: String, description: String): SubagentOutcome {
            val ui = uiRef!!
            val mainIdx = if (pendingNodeIdx >= 0) pendingNodeIdx
            else ui.onNode(TraceNode(
                kind = ToolKind.SubAgent, label = description.take(30),
                agentTask = prompt.take(120),
                children = listOf(),
            ))
            val outcome = subagents.run(
                prompt = prompt, mode = mode, name = name, description = description,
                depth = depth, parentTranscript = transcript(),
                isActive = { currentCoroutineContext().isActive },
                onChildEvent = { _, _ -> },
            )
            ui.onUpdate(mainIdx, TraceNode(
                kind = ToolKind.SubAgent, label = description.take(30),
                agentTask = prompt.take(120),
                agentResult = outcome.output.take(200),
                children = listOf(cxyra.agent.AgentChild(
                    outcome.name, outcome.output.take(60), outcome.toolCount, outcome.seconds)),
            ))
            store.append(sessionId, "subagent/end", JSONObject()
                .put("name", outcome.name).put("stopReason", outcome.stopReason))
            return outcome
        }

        override fun jobs(): JobRegistry = this@AgentEngine.jobs

        override suspend fun scheduleCreate(prompt: String, timing: JSONObject): JSONObject =
            schedulerRef?.create(prompt, timing) ?: JSONObject().put("error", "调度器未初始化")

        override fun scheduleList(): JSONArray = schedulerRef?.list() ?: JSONArray()

        override fun scheduleDelete(id: String): Boolean = schedulerRef?.delete(id) ?: false

        override fun setTodoActive(index: Int) {
            uiRef?.setTodoActive(index)
            if (sessionId.isNotBlank()) store.append(sessionId, "todo", JSONObject().put(
                "items", JSONArray(todos.map { JSONObject().put("text", it.first).put("done", it.second) }))
                .put("active", index))
        }

        override fun currentTodos(): List<Pair<String, Boolean>> = todos.toList()

        override fun setTodos(list: List<Pair<String, Boolean>>) {
            todos.clear(); todos += list
            uiRef?.setTodos(list)
            if (sessionId.isNotBlank()) {
                store.append(sessionId, "todo", JSONObject().put(
                    "items", JSONArray(list.map { JSONObject().put("text", it.first).put("done", it.second) })))
            }
        }

        override fun presentFiles(files: List<String>) { uiRef?.presentFiles(files) }

        override fun spillDir(): File = File(AgentConfig.workspace, ".agent-spill")
    }

    internal var uiRef: EngineUi? = null
    internal var schedulerRef: Scheduler? = null

    /** 排队插话提供者：每次进入新一步时调用，返回需要立刻注入的用户消息。 */
    var steerProvider: (() -> List<String>)? = null

    /** 取消旗标：宿主 stop() 时置位，EngineHost.isActive() 与请求循环据此中止。 */
    @Volatile var turnCancelled = false

    /* ═════════════ 会话回放（切换对话 / 重启后完整重建 trace）═════════════ */

    /** 从日志的 tool/call 事件重建工具节点（running=false）。 */
    fun buildTraceNode(name: String, argsJson: String): TraceNode =
        runCatching {
            val def = Tools.byName(name)
            placeholderNode(LlmToolCall("replay", name, argsJson), def, parseArgs(argsJson))
                .copy(running = false)
        }.getOrDefault(TraceNode(ToolKind.Mcp, name, detail = argsJson.take(120)))

    /** 从日志的 tool/result 事件把结果套回节点。 */
    fun applyTraceResult(node: TraceNode, name: String, content: String, isError: Boolean): TraceNode {
        val n = node.copy(running = false)
        if (name.startsWith("browser_")) {
            return n.copy(
                actions = n.actions + ("结果" to if (isError) "失败" else "已完成"),
            )
        }
        return when (n.kind) {
            ToolKind.Exec -> n.copy(output = content.take(1400), exitCode = if (isError) 1 else 0)
            ToolKind.Read -> n.copy(code = content.take(600).lines().take(14).joinToString("\n") { it.take(90) })
            ToolKind.SubAgent -> n.copy(agentResult = content.take(200))
            ToolKind.Search -> if (name == "web_search") n else n.copy(output = content.take(1400))
            ToolKind.Fetch -> n.copy(
                actions = listOf("打开" to (n.url ?: "").substringAfter("//").substringBefore('/'),
                    "读取" to "正文 ${content.length} 字符"))
            else -> if (n.output != null || n.kind == ToolKind.Mcp || n.kind == ToolKind.Glob)
                n.copy(output = content.take(1200)) else n
        }
    }

    fun cancelTurnFlag() { turnCancelled = true }

    /** 重新生成：回滚最后一轮（最后一条 user 及其后的 assistant/tool），返回该 user 文本。 */
    fun rewindLastTurn(): String? {
        var idx = -1
        for (i in history.indices.reversed()) {
            val m = history[i]
            if (m.role == "user" && !m.hidden) {
                idx = i
                break
            }
        }
        if (idx < 0) return null
        val text = history[idx].content.orEmpty()
        history.subList(idx, history.size).clear()
        return text
    }

    /**
     * 时间回溯：删除第 [userIndex] 个用户提问及其之后的全部消息（含工具调用/回答），
     * 返回该提问文本。只统计真实用户消息，内部提醒（hidden=true）不参与索引。
     */
    fun rewindToUser(userIndex: Int): String? {
        if (userIndex < 0) return null
        var seen = -1
        var cut = -1
        for (i in history.indices) {
            val m = history[i]
            if (m.role == "user" && !m.hidden) {
                seen++
                if (seen == userIndex) {
                    cut = i
                    break
                }
            }
        }
        if (cut < 0) return null
        val text = history[cut].content.orEmpty()
        history.subList(cut, history.size).clear()
        return text
    }

    /** 同步截断会话日志：让恢复会话/重进 App 也不会把撤回的内容带回来。 */
    fun truncateStoreTo(userIndex: Int) {
        if (sessionId.isBlank()) return
        store.truncateFromUser(sessionId, userIndex)
    }
}
