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

import android.content.Context
import android.util.Base64
import cxyra.agent.Attachment
import cxyra.agent.CompactionMark
import cxyra.agent.PhoneController
import cxyra.agent.VirtualDisplayController
import cxyra.agent.AskStep
import cxyra.agent.ChatTurn
import cxyra.agent.ToolKind
import cxyra.agent.TraceNode
import cxyra.agent.appText
import cxyra.agent.CrawlState
import cxyra.agent.AppState
import cxyra.agent.MsgErrorKind
import cxyra.agent.RepoTouch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.io.File

/**
 * Agent 运行时 —— 引擎与 Compose UI（AppState）之间的桥。
 * 职责：trace 节点构建、流式文本、回答等待、token 统计、会话恢复、取消、定时投递。
 */
class AgentRuntime(
    private val state: cxyra.agent.AppState,
    private val appContext: Context,
) {
    /* 引擎跑在 IO 线程：工具执行/目录扫描/会话写盘绝不能阻塞主线程（Compose 状态写入本身线程安全） */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val store = SessionStore(File(appContext.filesDir, "agent"))
    val client = LlmClient()
    val meter = TokenMeter()
    val jobs = JobRegistry(scope)

    init {
        PhoneController.init(appContext)
        BrowserRuntime.init(appContext)
        BrowserRuntime.onShowRequest = { }
        // 浏览器不再弹独立预览窗：所有动作都进爬虫面板
        BrowserRuntime.onNeedVisible = {
            val snapUrl = BrowserRuntime.snapshot().url
            if (snapUrl.startsWith("http")) state.crawlTrack(snapUrl, depth = 1, CrawlState.FETCHED)
        }
        // 起一轮就挂前台服务，让进程别被系统冻成 cached（详见 startKeepAliveWatchdog）
        startKeepAliveWatchdog()
    }

    private val nullUi: AgentEngine.EngineUi = object : AgentEngine.EngineUi {
        override fun onNode(node: TraceNode): Int = 0
        override fun onUpdate(index: Int, node: TraceNode) {}
        override fun onTextDelta(delta: String) {}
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

    /* ═══════════════ EngineUi：主界面 ═══════════════ */

    private val ui: AgentEngine.EngineUi = object : AgentEngine.EngineUi {
        override fun onNode(node: TraceNode): Int {
            // 浏览器类动作实时喂给「爬虫进度」面板：既记页面，也记具体动作
            runCatching {
                if (node.kind == ToolKind.Fetch || node.kind == ToolKind.Search) {
                    node.url?.takeIf { it.startsWith("http") }?.let {
                        state.crawlTrack(it, depth = 1, CrawlState.FETCHED)
                    }
                    val act = when {
                        node.label.contains("浏览器") -> "open"
                        node.label.contains("抓取") -> "read"
                        node.label.contains("搜索") -> "net"
                        else -> "open"
                    }
                    state.browserAct(
                        act,
                        node.detail ?: node.url ?: node.label,
                        ok = true,
                    )
                }
            }
            /* 本轮仍在执行时，任何新轨迹节点都代表「过程」而非最终答案：
               清空底部流式预览，避免中间轮的过渡文本一直霸占答案区，
               直到整轮任务结束才消失。turn 结束后（working=false）不再清，
               以免把真正的结论擦掉。 */
            if (state.working) {
                state.streamedText = ""
                state.showAnswer = false
                state.streaming = false
            }
            // 新的思考占位行：重置思考计时，秒数从 0 重新跳动
            if (node.kind == ToolKind.Thought && node.running) {
                state.thinkingSeconds = 0
                state.thoughtDone = false
            }
            state.traceNodes.add(node)
            state.traceRevealed = state.traceNodes.size
            state.traceTick++
            return state.traceNodes.size - 1
        }

        override fun onUpdate(index: Int, node: TraceNode) {
            if (index in state.traceNodes.indices) {
                state.traceNodes[index] = node
                state.traceTick++
                // 3D 查看器必须可见才有意义：轨迹被折叠时自动展开
            }
            // 任何文件/命令动作都记录访问路径，用于定位 AI 访问过的 git 仓库
            runCatching {
                node.file?.let { state.noteGitCandidate(it) }
                node.command?.let { cmd ->
                    // 从命令里提取绝对路径（git clone/pull/cd 等）
                    Regex("""(/[\w./_-]{3,})""").findAll(cmd).forEach {
                        val p = it.groupValues[1]
                        if (p.count { ch -> ch == '/' } >= 2) state.noteGitCandidate(p)
                    }
                }
            }
            // 文件操作实时进「仓库地图」：写/改 = M，读 = 虚线，删除 = D
            runCatching {
                val f = node.file
                if (!node.running && f != null) {
                    when (node.kind) {
                        ToolKind.Write -> state.repoTouch(f, RepoTouch.MODIFIED, node.diff.size.takeIf { it > 0 } ?: 0)
                        ToolKind.Edit -> state.repoTouch(f, RepoTouch.MODIFIED, node.diff.size.takeIf { it > 0 } ?: 0)
                        ToolKind.Read -> state.repoTouch(f, RepoTouch.READ)
                        else -> {}
                    }
                }
            }
            // 浏览器动作完成：把结果（成功/失败、字符数）追加到动作流水
            runCatching {
                if ((node.kind == ToolKind.Fetch || node.kind == ToolKind.Search) && !node.running) {
                    val target = node.detail ?: node.url ?: node.label
                    state.browserAct(
                        if (node.label.contains("读取")) "read" else "open",
                        target,
                        ok = node.exitCode == 0,
                        note = node.output?.let { "${it.length} 字符" }
                            ?: node.url?.substringAfter("//")?.substringBefore('/'),
                    )
                }
            }
            // 动作完成时把对应 URL 标记为已抓取（失败则标红）
            runCatching {
                if ((node.kind == ToolKind.Fetch || node.kind == ToolKind.Search) && !node.running) {
                    node.url?.takeIf { it.startsWith("http") }?.let {
                        state.crawlTrack(
                            it, depth = 1,
                            state = if (node.exitCode > 0) CrawlState.FAILED else CrawlState.FETCHED,
                            reason = if (node.exitCode > 0) appText("请求失败") else null,
                        )
                    }
                }
            }
        }

override fun onGenUi(spec: String, title: String) {
            if (spec.isBlank()) return
            // 图是结论的一部分：存进本轮列表，由结论区渲染；过程流里只留一行记录
            state.turnGenUi.add(title to spec)
            /*
             * 必须落盘。
             * 之前只放在内存里的 turnGenUi，重启后回放会话时事件日志里没有这张图，
             * 结论区就只剩文字 —— 用户看到的就是「分析图没保存下来」。
             * 存进会话日志后，replay 会在 genui 事件上重建它。
             */
            val id = currentSessionId.ifBlank { engine.sessionId }
            if (id.isNotBlank()) {
                store.append(id, "genui", JSONObject().put("spec", spec).put("title", title))
            }
        }

override fun resetStreamText() {
            // 每个 step / 每次重试都从干净状态开始，避免上一段文本叠加出「突然重新生成」
            state.streamedText = ""
            state.showAnswer = false
            // 真的开始重发请求了：退避结束，退出「等待重试」态
            state.retryAttempt = 0
        }

        override fun onRetryWaiting(attempt: Int, code: String, waitMs: Long) {
            /*
             * 重试退避期间：本轮仍然是活的。
             *
             * 这里必须把 working 重新置 true —— 引擎的 onTurnEnd 还没被调用，
             * 但界面此前用 working 判断「本轮结束没有」，退避那几秒就会画出
             * 「本轮已中断，没有生成结论」，而实际上请求马上就会重发。
             * retryAttempt 供结论区显示「重试中（第 N 次）」而不是中断说明。
             */
            state.retryAttempt = attempt
            state.working = true
            state.turnInFlight = true
        }

        override fun onTextDelta(delta: String) {
            state.showAnswer = true
            state.streaming = true
            state.streamedText += delta
        }

        override fun onReasoningDelta(delta: String) {
            val index = state.traceNodes.indexOfLast { it.kind == ToolKind.Thought && it.running }
            if (index < 0) return
            val current = state.traceNodes[index]
            val buffer = (current.output ?: "") + delta
            val sentences = buffer.split(Regex("[。；\\n]"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .takeLast(24)
                .map { it.take(400) }
            state.traceNodes[index] = current.copy(output = buffer, sentences = sentences)
            state.traceTick++
        }

        override fun onFirstToken() {
            state.thoughtDone = true
        }

        override fun onTurnStart() {
            /*
             * 通知必须接在真实任务入口，不能只挂会话级 routedUi。
             * 实际 send/regenerate 启动任务时传的是这个 ui，
             * 所以通知逻辑必须在这里执行，否则右上角永远没反应。
             */
            cxyra.agent.TaskNotifier.start(appContext, state)
            state.working = true
            /* 新一轮开始：清掉上一轮的分析图，否则旧图会跟着新一轮的结论一起显示 */
            state.turnGenUi.clear()
            runCatching { state.crawlResetForTurn() }
            // 虚拟屏浮窗只在本轮真正操作过虚拟屏时出现：新一轮先清标记
            runCatching { VirtualDisplayController.beginTurn() }
            // 代理光标只在 AI 运行期间显示
            runCatching { cxyra.agent.AgentCursorOverlayView.beginRun() }
            // 产物跨轮保留：AI 产出的文件要一直显示，直到新会话才清空
        }

        override fun onTurnEnd(finalText: String, aborted: Boolean) {
            cxyra.agent.TaskNotifier.finish(appContext, finalText, aborted, state)
            state.streaming = false
            state.working = false
            // AI 回合结束：收起屏幕上的代理光标
            runCatching { cxyra.agent.AgentCursorOverlayView.hide() }
            if (finalText.isNotBlank()) {
                state.showAnswer = true
                state.streamedText = finalText
            }
            state.traceExpanded = false
            // 本轮用量快照（速度按首 token→末 token 实测）
            val turnUsage = AppState.TurnUsage(
                tokensPerSec = meter.lastTps,
                ttftMs = meter.lastTtftMs.toInt(),
                cacheHit = state.cacheHitText,
                usedTokens = state.usedTokens,
                sessionTokens = sessionTokens,
                requests = sessRequests,
            )
            state.turns.lastOrNull()?.let { turn ->
                turn.trace.clear()
                turn.trace.addAll(state.traceNodes)
                /* 分析图归档进本轮结论：历史轮次重绘时和正文一起显示 */
                turn.genui.clear()
                state.turnGenUi.forEach { (title, spec) -> turn.genui.add(spec) }
                turn.answerText = finalText.ifBlank { turn.answerText }
                turn.presentedFiles.clear()
                turn.presentedFiles.addAll(state.presentedFiles)
                turn.traceExpanded = false
                turn.usage = turnUsage
            }
            // 逐轮用量落盘：重启后按轮恢复，不再全部丢失
            val uid = currentSessionId.ifBlank { engine.sessionId }
            if (uid.isNotBlank()) {
                store.append(uid, "turn/usage", JSONObject()
                    .put("turn", state.turns.size - 1)
                    .put("tps", meter.lastTps.toDouble())
                    .put("ttft", meter.lastTtftMs.toInt())
                    .put("cacheHit", state.cacheHitText)
                    .put("used", state.usedTokens)
                    .put("sessionTokens", sessionTokens)
                    .put("requests", sessRequests))
            }
            if (state.todos.isNotEmpty()) {
                state.todos.clear()
                state.todoActiveIndex = -1
                val id = currentSessionId.ifBlank { engine.sessionId }
                if (id.isNotBlank()) store.append(id, "todo", JSONObject().put("items", JSONArray()))
            }
            meter.let {
                // 每会话累计用量由 onResponseUsage 维护
                // usage 由 onResponseUsage 按请求累加
                state.sessionTokens = sessionTokens
                state.sessionInput = sessInput.toInt()
                state.sessionOutput = sessOutput.toInt()
                state.sessionCacheRead = sessCacheRead.toInt()
                state.sessionCacheWrite = sessCacheWrite.toInt()
                state.sessionRequests = sessRequests
                val billed = sessionBilledInput()
                // 主显示仍是「本次请求」命中率：用最后一次请求的实测值，不要退回累计
                state.cacheHitText = if (state.lastPromptTokens > 0)
                    TokenMeter.formatCacheHit(state.lastCacheReadTokens.toLong(), state.lastPromptTokens.toLong())
                else "-"
                state.cacheHitPercent =
                    if (state.lastPromptTokens > 0) (state.lastCacheReadTokens * 100 / state.lastPromptTokens) else 0
                state.sessionCacheHitText = TokenMeter.formatCacheHit(sessCacheRead, billed)
                state.tokensPerSec = it.lastTps
                state.ttftMs = it.lastTtftMs.toInt()
            }
            refreshSessions()
            // 本轮结束：把排队消息依次发出（内部有 delivering 守卫，不会重入双发）
            deliverQueuedAfterRun()
            // 本轮结束时仍有没被引擎取走的插队消息（模型已输出结论、没有下一个 step）：
            // 直接当作新消息发出去，避免它们卡在缓冲里永不发送。
            flushPendingSteers()
        }

        /**
         * 本轮结束后补发残留的插队消息。
         * 用协程延后一拍，等 state.working 真正归 false 再发。
         */
        private fun flushPendingSteers() {
            if (pendingSteers.isEmpty()) return
            val leftover = pendingSteers.toList()
            pendingSteers.clear()
            scope.launch {
                var waited = 0
                while (state.working && waited < 30_000) {
                    kotlinx.coroutines.delay(100)
                    waited += 100
                }
                leftover.forEach { text ->
                    if (!state.send(text)) return@launch
                    kotlinx.coroutines.delay(120)
                }
            }
        }

        override fun onResponseUsage(
            sessionId: String,
            usage: LlmUsage?,
            stats: TokenMeter.ContextStats?,
        ) {
            val u = usage ?: return
            if (usageSessionId != sessionId) switchUsageSession(sessionId)
            // 新会话首次响应时 switch 会清掉基线，这里用本次统计重新锚定
            if (stats?.hasProviderSample == true) {
                meter.restoreBaseline(stats.pressureTokens, stats.sampleHeuristicTokens)
            }
            sessInput += u.inputTokens
            sessOutput += u.outputTokens
            sessCacheRead += u.cacheReadTokens
            sessCacheWrite += u.cacheWriteTokens
            sessRequests += 1
            sessionTokens = (usageBaseline + sessionBilledInput() + sessOutput).toInt()
            val billed = sessionBilledInput()
            state.sessionTokens = sessionTokens
            state.sessionInput = sessInput.toInt()
            state.sessionOutput = sessOutput.toInt()
            state.sessionCacheRead = sessCacheRead.toInt()
            state.sessionCacheWrite = sessCacheWrite.toInt()
            state.sessionRequests = sessRequests
            state.lastPromptTokens = u.inputTokens + u.cacheReadTokens + u.cacheWriteTokens
            state.lastOutputTokens = u.outputTokens
            state.lastReasoningTokens = u.reasoningTokens
            state.lastCacheReadTokens = u.cacheReadTokens
            // 面板上的「缓存命中」必须是**本次请求**的命中率。
            //
            // 原来用的是会话累计（ΣcacheRead / Σbilled）：新会话第一次请求 cacheRead 必为 0，
            // 于是刚打开就是 0%，之后被首条冷启动永久稀释，看着像"缓存完全没生效"，
            // 实际后续每一步都可能命中 90%+。累计值另外存一份 sessionCacheHitText 供参考。
            val reqPrompt = u.inputTokens + u.cacheReadTokens + u.cacheWriteTokens
            state.cacheHitPercent =
                if (reqPrompt <= 0) 0 else (u.cacheReadTokens * 100 / reqPrompt).toInt()
            state.cacheHitText = TokenMeter.formatCacheHit(u.cacheReadTokens.toLong(), reqPrompt.toLong())
            state.sessionCacheHitText = TokenMeter.formatCacheHit(sessCacheRead, billed)
            if (sessionId.isNotBlank()) {
                store.append(sessionId, "usage", JSONObject()
                    .put("total", sessionTokens)
                    .put("input", sessInput)
                    .put("output", sessOutput)
                    .put("cacheRead", sessCacheRead)
                    .put("cacheWrite", sessCacheWrite)
                    .put("requests", sessRequests)
                    .put("window", AgentConfig.contextWindow)
                    .put("lastPrompt", state.lastPromptTokens)
                    .put("lastOutput", state.lastOutputTokens)
                    .put("lastReasoning", state.lastReasoningTokens)
                    .put("lastCacheRead", state.lastCacheReadTokens)
                    .put("pressure", stats?.pressureTokens ?: 0)
                    .put("sampleHeuristic", stats?.sampleHeuristicTokens ?: -1)
                    .put("projected", stats?.projectedTokens ?: 0))
                // 逐请求审计日志：一行一次 API 调用，含实测 usage 与上下文/估算明细
                val reqPrompt = u.inputTokens + u.cacheReadTokens + u.cacheWriteTokens
                store.appendMeter(sessionId, JSONObject()
                    .put("t", System.currentTimeMillis())
                    .put("model", AgentConfig.model)
                    .put("prompt", reqPrompt)
                    .put("uncachedInput", u.inputTokens)
                    .put("cacheRead", u.cacheReadTokens)
                    .put("cacheWrite", u.cacheWriteTokens)
                    .put("output", u.outputTokens)
                    .put("reasoning", u.reasoningTokens)
                    .put("requestTotal", reqPrompt + u.outputTokens)
                    .put("ctxProjected", stats?.projectedTokens ?: 0)
                    .put("ctxPressure", stats?.pressureTokens ?: 0)
                    .put("ctxHasSample", stats?.hasProviderSample ?: false)
                    .put("ctxSystem", stats?.breakdown?.systemTokens ?: 0)
                    .put("ctxTools", stats?.breakdown?.toolsTokens ?: 0)
                    .put("ctxMessages", stats?.breakdown?.messageTokens ?: 0)
                    .put("ctxMessagesCount", stats?.messages ?: 0)
                    .put("ctxChars", stats?.chars ?: 0)
                    .put("sessTotal", sessionTokens)
                    .put("sessInput", sessInput)
                    .put("sessOutput", sessOutput)
                    .put("sessCacheRead", sessCacheRead)
                    .put("sessRequests", sessRequests)
                    .put("cacheHit", TokenMeter.formatCacheHit(sessCacheRead, billed))
                    .put("tps", meter.lastTps)
                    .put("ttftMs", meter.lastTtftMs))
            }
        }

        override suspend fun waitForAnswer(nodeIndex: Int): String? {
            while (true) {
                state.answers[nodeIndex]?.let { return it }
                delay(80)
            }
        }

        override fun notify(title: String, body: String, kind: String) {
            state.notify(title, body, kind)
            // 压缩事件：记到当前这一轮，聊天流里会插入分隔条
            // 手动压缩已自行更新占位条，这里只处理引擎自动压缩的提示
            if (!state.compacting &&
                (title.contains("上下文压缩") || title.contains("context compact", ignoreCase = true))
            ) {
                val nums = Regex("""(\d+)""").findAll(body).map { it.value.toInt() }.toList()
                if (nums.size >= 2) {
                    state.turns.lastOrNull()?.compactions?.add(CompactionMark(nums[0], nums[1]))
                } else {
                    state.turns.lastOrNull()?.compactions?.add(CompactionMark(0, 0))
                }
                state.traceTick++
            }
        }

        override fun setTodos(todos: List<Pair<String, Boolean>>) {
            // 待办进度卡显示在聊天框上方（不进 trace）
            state.todos.clear()
            state.todos.addAll(todos)
        }

        override fun setTodoActive(index: Int) {
            state.todoActiveIndex = index
        }

        override fun presentFiles(files: List<String>) {
            val merged = (state.presentedFiles + files).distinct()
            val added = merged.size - state.presentedFiles.size
            state.presentedFiles = merged
            if (added > 0) {
                val id = currentSessionId.ifBlank { engine.sessionId }
                if (id.isNotBlank()) store.append(id, "presented/files", JSONObject().put("paths", JSONArray(files)))
            }
            if (added > 0) {
                state.notify("产物已收集", "新增 $added 个文件，已显示在交付物区", "success")
            }
        }

        override fun onUsage(tokensUsed: Int, window: Int, tps: Float, ttftMs: Long) {
            // 引擎回填的是「当前上下文占用」（system + 历史 + 工具定义），不是累计消耗
            state.usedTokens = tokensUsed.coerceAtLeast(0)
            state.contextWindow = window
            state.tokensPerSec = tps
            state.ttftMs = ttftMs.toInt()
        }

        override fun onContextStats(stats: TokenMeter.ContextStats) {
            state.usedTokens = stats.projectedTokens.coerceAtLeast(0)
            state.pressureTokens = stats.pressureTokens
            state.hasProviderSample = stats.hasProviderSample
            state.systemTokens = stats.breakdown.systemTokens
            state.toolsTokens = stats.breakdown.toolsTokens
            state.messageTokens = stats.breakdown.messageTokens
            state.contextChars = stats.chars
            state.contextMessages = stats.messages
        }

        override fun onTitle(title: String) {
            state.sessionTitle = title
        }

        /** 插队消息注入历史：补一条用户气泡。
         * steerInjector 已经在中断后即时添加过，这里判重避免出现两个气泡。 */
        override fun onSteerUserMessage(text: String) {
            if (text.isBlank()) return
            val cur = state.turns.lastOrNull() ?: return
            if (cur.steerPrompts.contains(text)) return
            cur.steerPrompts.add(text)
            cur.steerAnchors.add(cur.trace.size)
            state.traceTick++
        }

        override fun onSessionEvent(type: String, data: JSONObject) {
            if (type == "session/title") {
                state.sessionTitle = data.optString("title", state.sessionTitle)
                refreshSessions()
            }
        }
    }

    val scheduler = Scheduler(File(appContext.filesDir, "agent/schedules.json"), scope) { prompt, _ ->
        deliverScheduled(prompt)
    }

    val subagents: SubagentRunner = SubagentRunner {
        AgentEngine(store, client, TokenMeter(), jobs, subagents, depth = 1)
            .apply { uiRef = nullUi; schedulerRef = scheduler }
    }

    /*
     * 后台会话（用户切走了）的回调一律丢进这里，**绝不能**写进 state。
     *
     * 关键点：onNode 返回 -1 而不是 0。引擎会把返回值当作节点下标，
     * 之后用 onUpdate(index) 原位更新。返回 0 的话，用户切回这个会话时
     * 那次更新会砸到「重放出来的第 0 个节点」上，把别人的内容改坏。
     * -1 天然越界，ui.onUpdate 里的 `index in indices` 判断会直接跳过。
     */
    private val detachedUi: AgentEngine.EngineUi = object : AgentEngine.EngineUi {
        override fun onNode(node: TraceNode): Int = -1
        override fun onUpdate(index: Int, node: TraceNode) {}
        override fun onTextDelta(delta: String) {}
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

    /**
     * 会话级 UI 路由：只有「用户正在看的那个会话」才把实时事件转发给真实界面。
     *
     * 判据是**引擎实例本身**，不是 sessionId 字符串。
     * 新会话第一轮开始时 id 还是空的，runTurn 里才创建出来并回填，
     * 若按字符串比较，中途 id 一改就立刻判成「后台会话」—— 界面瞬间变哑。
     *
     * 这是「切对话不断开」的配套：引擎各跑各的，日志各写各的；
     * 界面上永远只显示当前会话的内容，不会出现 A 会话的思考流进 B 会话。
     */
    private fun routedUi(self: () -> AgentEngine?): AgentEngine.EngineUi =
        object : AgentEngine.EngineUi {
            private fun live(): AgentEngine.EngineUi? {
                val me = self() ?: return null
                return if (engineFor(currentSessionId) === me) ui else null
            }

            override fun onNode(node: TraceNode): Int = live()?.onNode(node) ?: -1
            override fun onUpdate(index: Int, node: TraceNode) { live()?.onUpdate(index, node) }
            override fun onTextDelta(delta: String) { live()?.onTextDelta(delta) }
            override fun resetStreamText() { live()?.resetStreamText() }
            override fun onReasoningDelta(delta: String) { live()?.onReasoningDelta(delta) }
            override fun onFirstToken() { live()?.onFirstToken() }
            override fun onTurnStart() { live()?.onTurnStart() }
            override fun onTurnEnd(finalText: String, aborted: Boolean) {
                val l = live()
                if (l != null) l.onTurnEnd(finalText, aborted) else refreshSessions()
            }
            override fun onRetryWaiting(attempt: Int, code: String, waitMs: Long) {
                live()?.onRetryWaiting(attempt, code, waitMs)
            }
            /*
             * ═══ 切走时不能返回 null ═══
             *
             * 引擎把 waitForAnswer 返回 null 当作「用户取消本轮」，
             * 会直接中止整轮任务。原来这里写的是 `live()?.waitForAnswer(...)`，
             * 一换到别的对话 live() 立刻变 null —— 于是伴随提问/确认/计划审核的
             * 那一轮就被判成取消，用户看到的就是「一切换对话，当前对话就结束了」。
             *
             * 正确语义是**挂起等待**：这个会话需要用户回答，就等用户切回来再问。
             * 用一个较长的上限兜底，避免用户再也不回来时协程永久挂着。
             */
            override suspend fun waitForAnswer(nodeIndex: Int): String? {
                var waited = 0L
                while (waited < 3_600_000L) {   // 最多等 1 小时
                    val l = live()
                    if (l != null) return l.waitForAnswer(nodeIndex)
                    kotlinx.coroutines.delay(300)
                    waited += 300
                }
                return null
            }

            override fun notify(title: String, body: String, kind: String) {
                // 通知与界面无关：后台会话的提醒照样要弹给用户看
                ui.notify(title, body, kind)
            }

            override fun setTodos(todos: List<Pair<String, Boolean>>) { live()?.setTodos(todos) }
            override fun setTodoActive(index: Int) { live()?.setTodoActive(index) }
            override fun presentFiles(files: List<String>) { live()?.presentFiles(files) }
            override fun onUsage(tokensUsed: Int, window: Int, tps: Float, ttftMs: Long) {
                live()?.onUsage(tokensUsed, window, tps, ttftMs)
            }
            override fun onResponseUsage(
                sessionId: String,
                usage: LlmUsage?,
                stats: TokenMeter.ContextStats?,
            ) {
                /*
                 * 用量必须**始终**记到账上，哪怕这个会话已经切走了。
                 *
                 * 这个回调由引擎带着自己的 sessionId 调用，账本是按会话分的，
                 * 后台跑完的那一轮照样要计费、照样要更新上下文基线；
                 * 只是界面上的实时数字不刷新而已。
                 */
                ui.onResponseUsage(sessionId, usage, stats)
            }
            override fun onContextStats(stats: TokenMeter.ContextStats) {
                live()?.onContextStats(stats)
            }
            override fun onTitle(title: String) {
                val l = live()
                if (l != null) l.onTitle(title) else refreshSessions()
            }
            override fun onSessionEvent(type: String, data: JSONObject) {
                live()?.onSessionEvent(type, data)
            }
            override fun onSteerUserMessage(text: String) { live()?.onSteerUserMessage(text) }
            override fun onGenUi(spec: String, title: String) { live()?.onGenUi(spec, title) }
        }

    /*
     * ═══ 每会话一个引擎 ═══
     *
     * 以前全局只有一个 engine，resumeSession 里直接 engine.setSession(id)
     * 把 history 换掉 —— 于是「切到别的对话」等于把正在跑的那一轮从中腰斩：
     * 它的上下文没了、后续 step 拿错历史，任务事实上就断了。
     *
     * 现在按 sessionId 分桶持有引擎：切对话只是把「实时输出接到哪个引擎」
     * 换掉，正在跑的引擎继续跑、继续往自己会话的日志里写。
     */
    private val engines = HashMap<String, AgentEngine>()
    private val enginesLock = Any()

    /** 取（必要时创建）某会话专属的引擎。空 id = 还没落盘的新会话，共用一个桶。 */
    fun engineFor(sessionId: String): AgentEngine = synchronized(enginesLock) {
        engines.getOrPut(sessionId) {
            // 先占位再构造：路由回调里要用到引擎实例本身，构造过程中还不能直接引用
            val holder = arrayOfNulls<AgentEngine>(1)
            val eng = AgentEngine(store, client, meter, jobs, subagents, depth = 0).apply {
                uiRef = routedUi { holder[0] }
                schedulerRef = scheduler
                // 引擎每步开始前取一次「插话」缓冲（用户点队列图标立刻插入的消息）
                steerProvider = {
                    if (pendingSteers.isEmpty()) emptyList()
                    else pendingSteers.toList().also { pendingSteers.clear() }
                }
                if (sessionId.isNotBlank()) runCatching { setSession(sessionId) }
            }
            holder[0] = eng
            eng
        }
    }

    /** 当前正在看的那个会话的引擎（绝大多数 UI 侧调用只需要它）。 */
    val engine: AgentEngine get() = engineFor(currentSessionId)

    /**
     * 用户点队列行左侧图标：把这条消息立刻插入当前对话。
     *
     * - 有任务在跑：追加进引擎的插队缓冲（steerProvider 下一次被调用时取走），
     *   同时立刻在界面上补一条用户气泡，让用户马上看到「已经插进去了」；
     * - 没有任务在跑：直接当新消息发出去。
     *
     * 这是「点一下没反应」的根因修复：之前只改 mode 等引擎下一步来取，
     * 万一模型已输出结论退出循环，就永远没有下一步。
     */
    private val pendingSteers = mutableListOf<String>()

    init {
        state.steerInjector = { text ->
            if (text.isNotBlank()) {
                /*
                 * 插队语义（用户要求）：
                 * 1. 中断正在执行的任务（保留已生成内容，不丢）
                 * 2. 这条消息作为本轮的追加提问，插在「上一条消息下方、执行中内容上方」
                 * 3. 接着针对它继续跑，而不是另开一轮
                 */
                val cur = state.turns.lastOrNull()
                if (state.working) {
                    scope.launch {
                        stopAndWait()
                        // 挂到当前轮：渲染位置就在提问下方、trace 上方
                        cur?.steerPrompts?.add(text)
                        /*
                         * 锚点 = 此刻**实时**已产生的节点数。
                         *
                         * 不能再用 cur.trace.size：执行中的这一轮，trace 要到归档时
                         * 才由 state.traceNodes 拷进 turn.trace，所以此刻它恒为 0，
                         * 结果所有插话的锚点都是 0 → 全堆在回合最顶部。
                         * 实时阶段的权威计数是 state.traceNodes.size。
                         */
                        cur?.steerAnchors?.add(
                            state.traceNodes.size.coerceAtLeast(cur.trace.size)
                        )
                        state.traceTick++
                        // 同一轮续跑（不开新轮，trace 继续追加）。
                        // 挂到 turnJob 上，这样「暂停」还能停掉它。
                        state.working = true
                        state.cancelled = false
                        engine.turnCancelled = false
                        turnJob = scope.launch {
                            runCatching { engine.steerResume(text, ui) }
                        }
                    }
                } else {
                    state.send(text)
                }
            }
        }
    }

    val liveMode: Boolean get() = AgentConfig.isConfigured()

    var currentSessionId: String = ""
    /* 每会话独立 token 计量：累积服务端 usage，持久化在会话日志 usage 事件里 */
    private var sessionTokens = 0
    private var usageSessionId = ""
    private var sessInput = 0L
    private var sessOutput = 0L
    private var sessCacheRead = 0L
    private var sessCacheWrite = 0L
    private var sessRequests = 0
    /** 旧日志没有分项累计时，用最后一次 total 作为基线，避免新请求把累计值冲掉。 */
    private var usageBaseline = 0L
    /*
     * 进行中的本轮任务，按会话存放。
     *
     * 之前是全局面量：切到 B 会话后点「停止」，停掉的是 B 的（空的），
     * A 还在后台跑；更糟的是 [stopAndWait] 之类的等待会把 B 的 job 当成 A 的，
     * 等待条件永远不成立。按会话分开之后，每个对话只关心自己那一个。
     */
    /*
     * 用 ConcurrentHashMap 而不是 HashMap：看守协程每半秒要遍历一遍
     * 判断「还有没有任务在跑」，而任务本身是从主线程/IO 线程增删的。
     * 普通 HashMap 在这两个线程上边读边写会抛 ConcurrentModificationException，
     * 一抛就看守协程死了，保活从此再也不启动。
     */
    private val turnJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    private var turnJob: Job?
        get() = turnJobs[currentSessionId]
        set(value) {
            if (value == null) turnJobs.remove(currentSessionId) else turnJobs[currentSessionId] = value
        }

    /** 该会话是否有任务正在跑（侧栏用它决定要不要显示旋转图标）。 */
    fun isRunning(sessionId: String): Boolean =
        sessionId.isNotBlank() && turnJobs[sessionId]?.isActive == true

    /**
     * 保活看守：只要还有一轮在跑，就让前台服务常驻。
     *
     * 不挂在 turnJobs 的收尾里，是因为「任务开始/结束」有七八处入口
     * （send、steer、regenerate、重试、取消、切会话……），逐个挂钩必然漏一个，
     * 漏掉的那条路就会留下一条永远转圈的通知，或者任务在后台被冻住。
     * 反向轮询只有一个真值来源：还有没有 isActive 的 job。
     *
     * 500ms 的间隔是权衡：再快没意义（服务启停本身要几十毫秒），
     * 再慢的话短任务可能在两次轮询之间就跑完，通知一闪而过。
     */
    private fun startKeepAliveWatchdog() {
        scope.launch {
            while (true) {
                /*
                 * delay 放在循环最前面，不能放到末尾。
                 *
                 * 这个看守是在 init 里启动的，而 turnJobs 字段声明在 init 之后。
                 * scope.launch 是异步派发，一旦 IO 线程立刻抢到执行权，
                 * 读 turnJobs 会读到还没赋值的 null（Kotlin 里就是 NPE）。
                 * 先睡 500ms，构造早已结束，字段一定就绪。
                 */
                delay(500)
                runCatching {
                    val running = turnJobs.values.any { it.isActive }
                    cxyra.agent.TurnForegroundService.sync(appContext, running)
                    /*
                     * 后台思考提示：只有「有任务在跑」且「应用不在前台」才显示。
                     *
                     * 前台时聊天框左上角已经有一枚，再浮一个就是重复；
                     * 复用这条本来就在跑的看守协程，不额外开常驻线程。
                     * sync 内部会去重，状态没变不会重复 addView。
                     */
                    cxyra.agent.TaskThinkingOverlay.sync(
                        appContext,
                        running && !cxyra.agent.MainActivity.isForeground,
                    )
                }
            }
        }
    }

    private var pendingImages: List<LlmImage> = emptyList()

    private fun sessionBilledInput(): Long = sessInput + sessCacheRead + sessCacheWrite

    private fun resetUsageCounters() {
        sessInput = 0L
        sessOutput = 0L
        sessCacheRead = 0L
        sessCacheWrite = 0L
        sessRequests = 0
        usageBaseline = 0L
    }

    /** 从会话日志恢复该会话自己的累计用量（只认新 schema 的 requests 字段）。 */
    private fun restoreUsageFromLog(id: String) {
        var data: JSONObject? = null
        for (e in store.readEvents(id)) if (e.type == "usage") data = e.data
        val d = data ?: return
        sessionTokens = d.optInt("total", 0)
        val pressure = d.optInt("pressure", 0)
        val sample = d.optInt("sampleHeuristic", -1)
        if (pressure > 0 && sample >= 0) meter.restoreBaseline(pressure, sample) else meter.clearBaseline()
        if (d.has("requests")) {
            sessInput = d.optLong("input", 0)
            sessOutput = d.optLong("output", 0)
            sessCacheRead = d.optLong("cacheRead", 0)
            sessCacheWrite = d.optLong("cacheWrite", 0)
            sessRequests = d.optInt("requests", 0)
            state.lastPromptTokens = d.optInt("lastPrompt", 0)
            state.lastOutputTokens = d.optInt("lastOutput", 0)
            state.lastReasoningTokens = d.optInt("lastReasoning", 0)
            state.lastCacheReadTokens = d.optInt("lastCacheRead", 0)
        } else {
            usageBaseline = d.optInt("total", 0).toLong()
        }
    }

    /** 切换计量归属的会话：重载该会话累计值，重置显示。 */
    private fun switchUsageSession(id: String) {
        usageSessionId = id
        meter.clearBaseline()
        resetUsageCounters()
        sessionTokens = 0
        state.lastPromptTokens = 0
        state.lastOutputTokens = 0
        state.lastReasoningTokens = 0
        state.lastCacheReadTokens = 0
        if (id.isNotBlank()) restoreUsageFromLog(id)
        sessionTokens = (usageBaseline + sessionBilledInput() + sessOutput).toInt()
        state.sessionTokens = sessionTokens
        state.sessionInput = sessInput.toInt()
        state.sessionOutput = sessOutput.toInt()
        state.sessionCacheRead = sessCacheRead.toInt()
        state.sessionCacheWrite = sessCacheWrite.toInt()
        state.sessionRequests = sessRequests
        val billed = sessionBilledInput()
        // 恢复会话时还没有新请求，先显示该会话最后一次请求的命中率，避免一进来就 0%
        state.cacheHitText = if (state.lastPromptTokens > 0)
            TokenMeter.formatCacheHit(state.lastCacheReadTokens.toLong(), state.lastPromptTokens.toLong())
        else "-"
        state.cacheHitPercent =
            if (state.lastPromptTokens > 0) (state.lastCacheReadTokens * 100 / state.lastPromptTokens).toInt() else 0
        state.sessionCacheHitText = TokenMeter.formatCacheHit(sessCacheRead, billed)
    }

    /* ═══════════════ 发送 / 停止 ═══════════════ */

    /** 真实引擎发送。返回 false 表示引擎未配置（调用方走 demo）。 */
    fun send(
        text: String,
        attachments: List<Attachment>,
        quick: Boolean = false,
        turnAlreadyAdded: Boolean = false,
        pasteBlocks: List<String> = emptyList(),
    ): Boolean {
        if (!liveMode) return false

        // 附件转模型输入：优先读私有目录里的持久副本（uri 重启后失效）
        val promptExtra = StringBuilder()
        val images = mutableListOf<LlmImage>()
        for (a in attachments) {
            runCatching {
                val local = a.localPath?.let { java.io.File(it) }?.takeIf { it.exists() }
                val bytes = if (local != null) local.readBytes()
                    else appContext.contentResolver.openInputStream(a.uri)?.use { it.readBytes() } ?: return@runCatching
                if (a.isImage && bytes.size < 8L * 1024 * 1024) {
                    images += LlmImage(mimeOf(a.name), Base64.encodeToString(bytes, Base64.NO_WRAP))
                } else if (!a.isImage && bytes.size < 400_000) {
                    promptExtra.append("\n\n【附件 ${a.name}】\n").append(String(bytes, Charsets.UTF_8).take(100_000))
                } else {
                    /*
                     * 既不是图片、也不够小到能当文本读的附件 —— 主要是**视频**。
                     *
                     * 以前这里什么都不做：视频既不进 images，也不进 promptExtra，
                     * 等于凭空消失，AI 只会说「收不到数据」。
                     * 视频本体当然不能塞进 prompt，但**路径必须告诉模型**，
                     * 它才知道该去调用 analyze_video 抽帧看内容。
                     */
                    val path = local?.absolutePath ?: a.uri.toString()
                    val ext = a.name.substringAfterLast('.', "").lowercase()
                    val isVideo = ext in setOf("mp4", "mov", "mkv", "webm", "avi", "3gp", "m4v", "flv", "ts", "m2ts")
                    val sizeMb = "%.1f".format(bytes.size / 1048576.0)
                    if (isVideo) {
                        promptExtra.append("\n\n【视频附件 ${a.name}】$sizeMb MB\n")
                            .append("路径：$path\n")
                            .append("（视频内容不在文本里。要看它讲了什么，请调用 analyze_video 工具，")
                            .append("path 传上面这个路径；默认每 0.5 秒抽一帧。）")
                    } else {
                        promptExtra.append("\n\n【附件 ${a.name}】$sizeMb MB，未内联读取\n")
                            .append("路径：$path\n")
                    }
                }
            }
        }
        pendingImages = images

        // 归档上一轮：把当时的思考展开与结论挂到上一轮对象上（每轮各自独立）
        // 注意：DemoData.send 先 add 了新轮次，lastOrNull 是新轮——归档目标应为倒数第二个
        if (turnAlreadyAdded) {
            /* 重发：当前 turn 就是本轮，不归档自己 */
        } else state.turns.dropLast(1).lastOrNull()?.let { last ->
            if (state.traceNodes.isNotEmpty()) {
                last.trace.clear()
                last.trace.addAll(state.traceNodes)
            }
            last.answerText = state.streamedText.ifBlank { null }
            last.presentedFiles.clear()
            last.presentedFiles.addAll(state.presentedFiles)
            last.traceExpanded = state.traceExpanded
        }

        // 重置本轮 UI
        state.traceNodes.clear()
        state.rowOpen.clear()
        state.nodeProgress.clear()
        state.answers.clear()
        state.showSteps = true
        state.showAnswer = false
        state.streamedText = ""
        state.streaming = false
        state.traceRevealed = 0
        state.thoughtDone = false
        state.traceExpanded = true
        state.working = true
        state.cancelled = false
        state.turnInFlight = true
        state.retryAttempt = 0
        engine.turnCancelled = false

        val fullText = text + promptExtra.toString()
        val snapshotKey = currentSessionId.ifBlank { "live" }
        val snapshotIndex = state.turns.size - 1
        /*
         * 必须在这里把引擎**抓住**，不能中途再读 engine / engine.sessionId。
         *
         * engine 这个 getter 是按 currentSessionId 解析的；新会话第一轮跑完会把
         * currentSessionId 换成真实 id，此时再取 engine 就会为同一个会话
         * 新建出第二个引擎实例（还在跑的那个就被丢在一边了）。
         */
        val eng = engine
        val jobKey = currentSessionId
        val job = scope.launch {
            // 本轮开始前拍工作区快照：撤回时可以把 AI 改过的文件一起还原
            runCatching {
                WorkspaceSnapshot.capture(
                    File(AgentConfig.workspace), appContext.filesDir, snapshotKey, snapshotIndex,
                )
            }
            try {
                eng.runTurn(
                    userText = fullText,
                    images = pendingImages,
                    ui = ui,
                    existingSessionId = currentSessionId.ifBlank { null },
                    quick = quick,
                    pasteBlocks = pasteBlocks,
                    attachments = attachments,
                )
                val realId = eng.sessionId
                rekeyEngine(jobKey, realId)
                if (currentSessionId.isBlank()) currentSessionId = realId
                state.selectedSessionId = currentSessionId
                AgentConfig.lastSessionId = currentSessionId
                AgentConfig.save()
                refreshSessions()
                // 新会话首次提问：把 live 快照目录迁到真实会话 id 下
                if (snapshotKey == "live" && realId.isNotBlank()) {
                    runCatching {
                        val src = File(appContext.filesDir, "snapshots/live")
                        val dst = File(appContext.filesDir, "snapshots/$realId")
                        if (src.exists()) {
                            dst.deleteRecursively()
                            src.renameTo(dst)
                        }
                    }
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                state.working = false
                state.streaming = false
            } catch (e: LlmException) {
                state.working = false
                state.streaming = false
                state.lastError = classifyError(e)
                state.lastErrorDetails = "HTTP ${e.status ?: "-"} · ${e.code}"
                state.lastErrorRetryAt = e.retryAfterMs?.let { System.currentTimeMillis() + it } ?: 0L
            } catch (e: Exception) {
                state.working = false
                state.streaming = false
                state.lastError = MsgErrorKind.GENERIC
                state.lastErrorDetails = e.message
                state.lastErrorRetryAt = 0L
            } finally {
                /*
                 * 只有这一轮的 job 真正退出才算「本轮结束」。
                 *
                 * working 在引擎 onTurnEnd 里就置 false 了，但那时协程还在跑收尾
                 * （写会话、迁移快照、发排队消息）；更关键的是重试退避阶段
                 * working 早已是 false，结论区却因此画出「本轮已中断」。
                 * 界面一律用 turnInFlight 判断本轮是否还活着。
                 *
                 * 注意判定用 jobKey 而不是 currentSessionId：用户可能已经切到
                 * 别的对话了，这时绝不能把这个会话的「结束」写到别人的界面上。
                 */
                if (jobKey == currentSessionId) {
                    state.turnInFlight = false
                    state.retryAttempt = 0
                }
                turnJobs.remove(jobKey)
                // 侧栏那行的旋转图标熄灭（rekey 后新旧键都可能存在，两个都清）
                state.markSessionRunning(jobKey, false)
                state.markSessionRunning(eng.sessionId, false)
            }
        }
        // 先登记再赋给字段：字段的 setter 按 currentSessionId 存，
        // 而新会话跑完后 currentSessionId 会变成新 id，键就对不上了
        turnJobs[jobKey] = job
        state.markSessionRunning(jobKey, true)
        return true
    }

    /**
     * 新会话从「空 id 桶」迁到真实 id 桶。
     *
     * 第一轮提问时 currentSessionId 是空的，引擎存在 "" 这个桶里；跑完才拿到
     * 真实 id。不迁移的话，侧栏按真实 id 调 isRunning() 永远查不到正在跑的任务，
     * 切走再切回来还会为同一个会话再建一个引擎。
     */
    private fun rekeyEngine(oldKey: String, newKey: String) {
        if (oldKey == newKey || newKey.isBlank()) return
        synchronized(enginesLock) {
            val eng = engines.remove(oldKey) ?: return
            engines[newKey] = eng
        }
        val job = turnJobs.remove(oldKey)
        if (job != null) turnJobs[newKey] = job
        // 侧栏图标也要跟着换键，否则新会话跑起来时那一行永远不转
        if (state.runningSessions.remove(oldKey) != null) state.runningSessions[newKey] = true
    }

    /** 把模型异常归到界面上的五类失败，每类对应不同的修复动作。 */
    private fun classifyError(e: LlmException): MsgErrorKind = when (e.code) {
        "AUTH", "INVALID_REQUEST", "QUOTA" -> MsgErrorKind.GENERIC
        "RATE_LIMIT" -> MsgErrorKind.RATE_LIMIT
        "CONTEXT_WINDOW_EXCEEDED" -> MsgErrorKind.CONTEXT
        "EMPTY_RESPONSE" -> MsgErrorKind.FILTERED
        "TIMEOUT", "TRANSPORT", "SERVER" -> MsgErrorKind.NETWORK
        else -> MsgErrorKind.GENERIC
    }

    /**
     * 时间回溯：撤回第 [index] 个提问及其后全部对话，并把工作区文件还原到该提问之前。
     * edit=true 时把原提问填回输入框，供用户修改后重新发送。
     */
    fun rewindTo(index: Int, edit: Boolean = false): Boolean {
        if (state.turns.getOrNull(index) == null) return false
        rewindCore(index, edit)
        return true
    }

    /** 重新发送：回滚该提问及其后内容，等文件恢复完成后原样重发。 */
    fun resend(index: Int): Boolean {
        val turn = state.turns.getOrNull(index) ?: return false
        val prompt = turn.prompt
        val atts = turn.attachments
        val restoreJob = rewindCore(index, edit = false, silent = true, keepTurn = true)
        scope.launch {
            /* 工作区还原可能很慢：最多等 4 秒，超时就先重发，别让消息卡在"消失"状态 */
            if (restoreJob != null) {
                kotlinx.coroutines.withTimeoutOrNull(4_000) { restoreJob.join() }
            }
            state.attachments.clear()
            state.attachments.addAll(atts)
            state.draft = ""
            send(prompt, atts, quick = state.voiceCall, turnAlreadyAdded = true)
        }
        return true
    }

    private fun rewindCore(index: Int, edit: Boolean, silent: Boolean = false, keepTurn: Boolean = false): Job? {
        val turn = state.turns.getOrNull(index) ?: return null
        val prompt = turn.prompt
        stop()
        // 引擎先回滚内存历史与事件日志，UI 立刻清空该提问之后的内容
        engine.rewindToUser(index)
        engine.truncateStoreTo(index)
        val keep = if (keepTurn) index + 1 else index
        while (state.turns.size > keep) state.turns.removeAt(state.turns.lastIndex)
        if (keepTurn) state.turns.getOrNull(index)?.let { t -> t.answerText = null; t.trace.clear() }
        state.traceNodes.clear()
        state.rowOpen.clear()
        state.nodeProgress.clear()
        state.answers.clear()
        state.showSteps = false
        state.showAnswer = false
        state.streamedText = ""
        state.streaming = false
        state.working = false
        state.cancelled = false
        state.thoughtDone = false
        state.traceRevealed = 0
        state.draft = if (edit) prompt else ""
        state.attachments.clear()
        /*
         * 回滚完成：通知所有用户气泡收起「撤回/重发/修改」的确认行。
         *
         * 重发与修改会保留这一轮（keepTurn=true），气泡还在原地，
         * 它的 busy/confirming 是本地 remember 状态，不会自己复位 ——
         * 用户看到的就是确认键一直在转圈。气泡监听这个计数即可。
         */
        state.rewindTick++
        val snapshotKey = currentSessionId.ifBlank { "live" }
        return scope.launch {
            val outcome = runCatching {
                WorkspaceSnapshot.restore(
                    File(AgentConfig.workspace), appContext.filesDir, snapshotKey, index,
                )
            }.getOrDefault(WorkspaceSnapshot.Outcome.FAILED)
            if (!silent) {
                // 关键：快照不完整时**绝不能**再动工作区（旧版本正是在这里把源码删空的）
                val detail = when (outcome) {
                    WorkspaceSnapshot.Outcome.RESTORED -> "对话与工作区文件已恢复到该提问之前"
                    WorkspaceSnapshot.Outcome.INCOMPLETE ->
                        "对话已回滚；该轮文件快照不完整，为保护源码未改动工作区文件"
                    WorkspaceSnapshot.Outcome.NO_SNAPSHOT -> "对话已回滚（该轮没有文件快照）"
                    WorkspaceSnapshot.Outcome.FAILED ->
                        "对话已回滚；工作区文件还原失败，已按回收站原样回滚"
                }
                state.notify(if (edit) "已回到该提问" else "已撤回", detail, "info")
            }
        }
    }

    fun stop() {
        runCatching { cxyra.agent.AgentCursorOverlayView.hide() }
        /*
         * 只停「当前正在看的这个会话」。
         *
         * turnJob 现在按会话存：切到 B 再点停止，停的必须是 B，
         * 绝不能把后台还在跑的 A 一起掐掉 —— 那正是用户要的「切对话不断开」。
         */
        val eng = engine
        turnJob?.cancel()
        turnJobs.remove(currentSessionId)
        eng.cancelTurnFlag()
        jobs.cancelAllFor(currentSessionId)
        state.markSessionRunning(currentSessionId, false)
        state.markSessionRunning(eng.sessionId, false)
        state.working = false
        state.streaming = false
        state.awaiting = null
        /*
         * ═══ 必须把节点的 running 标志也清掉 ═══
         *
         * 踩过的坑：引擎建 Thought 节点时是 running = true（AgentEngine.kt:403），
         * 正常结束时才在 onUpdate 里改回 false。但「用户点暂停」是直接 cancel 协程，
         * 那条 onUpdate 永远执行不到，于是这个节点带着 running=true 一直留在列表里。
         *
         * 后果是两个看似无关的 bug：
         *  1. 左下角「思考中」的判定是 traceNodes.any { it.running } → 恒为 true，
         *     暂停了标签还在转，用户以为任务没停。
         *  2. 发送按钮的 AppState.isRunning 也含 traceNodes.any { it.running }
         *     → 恒判定为「运行中」，于是新消息被塞进排队队列而不是直接发出。
         *     用户看到的就是「暂停后发消息还在排队」。
         *
         * 所以停止时必须显式把这些标志扫一遍清掉 —— 这是两个 bug 的共同根因。
         */
        val frozen = state.traceNodes.toList()
        for (i in frozen.indices) {
            if (frozen[i].running) {
                state.traceNodes[i] = frozen[i].copy(running = false)
            }
        }
        state.retryAttempt = 0
        state.turnInFlight = false
    }

    /**
     * 中断当前任务并等它真正退出。
     *
     * [stop] 里的 turnJob.cancel() 是异步的：调完立刻 send() 会和旧任务并发，
     * 两个轮次同时写 turns / traceNodes / history。插队发送必须等旧的结束。
     */
    private suspend fun stopAndWait(timeoutMs: Long = 8_000) {
        val job = turnJob
        stop()
        if (job == null) return
        var waited = 0L
        while (!job.isCompleted && waited < timeoutMs) {
            kotlinx.coroutines.delay(50)
            waited += 50
        }
    }

    /** 重新生成：回滚引擎最后一轮，原地重跑同一问题（不追加重复的用户消息）。 */
    fun regenerate(): Boolean {
        if (state.working) return false
        val last = state.turns.lastOrNull() ?: return false
        val prompt = engine.rewindLastTurn()
        if (prompt.isNullOrBlank()) return false
        last.answerText = null
        last.trace.clear()
        state.traceNodes.clear()
        state.rowOpen.clear()
        state.nodeProgress.clear()
        state.answers.clear()
        state.showSteps = true
        state.showAnswer = false
        state.streamedText = ""
        state.streaming = false
        state.traceRevealed = 0
        state.thoughtDone = false
        state.traceExpanded = true
        state.working = true
        state.cancelled = false
        state.turnInFlight = true
        state.retryAttempt = 0
        engine.turnCancelled = false
        val eng = engine
        val jobKey = currentSessionId
        val job = scope.launch {
            try {
                eng.runTurn(prompt, ui = ui, existingSessionId = currentSessionId.ifBlank { null })
                rekeyEngine(jobKey, eng.sessionId)
                if (currentSessionId.isBlank()) currentSessionId = eng.sessionId
                state.selectedSessionId = currentSessionId
            } catch (_: kotlinx.coroutines.CancellationException) {
                state.working = false
                state.streaming = false
            } finally {
                if (jobKey == currentSessionId) {
                    state.turnInFlight = false
                    state.retryAttempt = 0
                }
                turnJobs.remove(jobKey)
                state.markSessionRunning(jobKey, false)
                state.markSessionRunning(eng.sessionId, false)
            }
        }
        turnJobs[jobKey] = job
        state.markSessionRunning(jobKey, true)
        return true
    }

    private suspend fun deliverScheduled(prompt: String) {
        state.notify("定时任务", prompt.take(40), "info")
        state.traceNodes.clear()
        state.answers.clear()
        state.showSteps = true
        state.showAnswer = false
        state.streamedText = ""
        state.working = true
        state.turnInFlight = true
        state.retryAttempt = 0
        state.traceRevealed = 0
        val eng = engine
        val jobKey = currentSessionId
        val job = scope.launch {
            try {
                eng.runTurn(prompt, ui = ui, existingSessionId = currentSessionId.ifBlank { null })
                rekeyEngine(jobKey, eng.sessionId)
                if (currentSessionId.isBlank()) currentSessionId = eng.sessionId
            } catch (_: kotlinx.coroutines.CancellationException) {
                state.working = false
            } finally {
                if (jobKey == currentSessionId) {
                    state.turnInFlight = false
                    state.retryAttempt = 0
                }
                turnJobs.remove(jobKey)
                state.markSessionRunning(jobKey, false)
                state.markSessionRunning(eng.sessionId, false)
            }
        }
        turnJobs[jobKey] = job
        state.markSessionRunning(jobKey, true)
    }

    /**
     * 本轮结束：按顺序发送排队消息。
     *
     * 两个坑都修掉了：
     *  1. 之前 forEach + delay(120)，N 条几乎同时 send()，并发改写
     *     turns / traceNodes / engine.history，轮次会串。现在真正串行。
     *  2. 每条发完都会再次触发本函数（onTurnEnd），如果不加 [delivering] 守卫，
     *     剩余消息会被第二个协程重复取走 → 双发。用标志位保证全局只有一个投递协程。
     *
     * 失败的消息不会从队列消失，而是标记 failed 留给用户重试。
     */
    private var delivering = false

    private fun deliverQueuedAfterRun() {
        if (delivering) return
        if (state.takeAfterRunMessages().isEmpty()) return
        delivering = true
        scope.launch {
            try {
                while (true) {
                    // 每轮重新取队首，避免用陈旧快照（用户可能刚删/插入过）
                    val msg = state.takeAfterRunMessages().firstOrNull() ?: break
                    // 前一条还在跑就等它结束，避免并发串轮次
                    var waited = 0
                    while (state.working && waited < 600_000) {
                        kotlinx.coroutines.delay(200)
                        waited += 200
                    }
                    if (state.working) {
                        // 等到超时仍在跑：留在队列里，不硬发
                        state.markQueuedFailed(msg.id)
                        break
                    }
                    if (state.queuedMessages.none { it.id == msg.id }) continue  // 期间被删/转插队
                    state.clearQueuedStatus(msg.id)
                    val ok = state.send(msg.text)
                    if (ok) {
                        state.markQueuedSent(listOf(msg.id))
                    } else {
                        // 发不出去（未配置模型等）：保留消息，标记失败
                        state.markQueuedFailed(msg.id)
                        break
                    }
                    // 让本轮先跑起来，下一轮循环会等它结束
                    kotlinx.coroutines.delay(120)
                }
            } finally {
                delivering = false
            }
        }
    }

    /** 手动压缩一次上下文（来自上下文面板的「压缩」按钮）。 */
    fun compactNow() {
        if (state.compacting) return
        if (state.working) {
            state.notify("上下文压缩", "正在执行任务，稍后再压缩", "warn")
            return
        }
        state.compacting = true
        scope.launch {
            // 立刻在对话流里放一条「正在压缩」，让用户看到反馈
            val placeholder = CompactionMark(0, 0, running = true)
            state.turns.lastOrNull()?.compactions?.add(placeholder)
            state.traceTick++
            try {
                val result = runCatching { engine.compactNow(ui) }.getOrNull()
                val list = state.turns.lastOrNull()?.compactions
                val idx = list?.indexOfFirst { it === placeholder } ?: -1
                if (result == null) {
                    if (idx >= 0) list?.removeAt(idx)
                    state.traceTick++
                    state.notify("上下文压缩", "没有可压缩的历史", "info")
                } else {
                    if (idx >= 0) list?.set(idx, CompactionMark(result.first, result.second))
                    state.traceTick++
                    state.usedTokens = result.second
                }
            } finally {
                state.compacting = false
            }
        }
    }

    /** 会话切换（侧栏选择历史会话）：完整重放 trace（思考/命令/工具卡片/待办）。 */
    fun resumeSession(id: String) {
        scope.launch {
            val meta = store.listSessions().firstOrNull { it.id == id }
            val events = store.readEvents(id)
            val turns = mutableListOf<ChatTurn>()
            val todoItems = mutableListOf<Pair<String, Boolean>>()
            val pendingTurnUsage = mutableMapOf<Int, AppState.TurnUsage>()
            var curCompactions = mutableListOf<CompactionMark>()
            var todoActive = -1
            val restoredFiles = mutableListOf<String>()
            var currentTurnFiles = mutableListOf<String>()
            var pendingPrompt: String? = null
            var pendingPromptAt: Long = System.currentTimeMillis()
            var curTrace = mutableListOf<TraceNode>()
            var curAnswer = ""
            /** 本轮重放出来的分析图规格（genui 事件）。 */
            var curGenUi = mutableListOf<String>()
            var pendingAssistant = ""   // 本步 assistant 文本
            val pendingTexts = mutableListOf<String>()  // 本轮所有 assistant 文本：非最后一条 = 中间小结论
            var lastToolIdx = -1
            var lastToolName = ""
            // 本轮的附件：从 user/message 事件的 attachments 字段还原。
            // uri 已失效（临时授权），只能用私有目录里的 localPath 重建。
            var pendingAttachments = mutableListOf<Attachment>()
            // 本轮提问里被折叠的粘贴段：从 user/message 事件的 paste_blocks 读出，
            // 重放时据此还原成图标，而不是整段展开。
            var pendingPasteBlocks = mutableListOf<String>()
            // 本轮执行中插队注入的用户消息（按顺序）
            var curSteerPrompts = mutableListOf<String>()
            var curSteerAnchors = mutableListOf<Int>()
            fun flushTurn() {
                if (pendingPrompt == null && curTrace.isEmpty() && curAnswer.isBlank()) return
                // 本轮所有中间小结论（除最后一条结论）挂到 trace 尾部
                pendingTexts.dropLast(1).forEach { t ->
                    if (t.isNotBlank()) curTrace += TraceNode(ToolKind.Say, label = "小结", sentences = listOf(t))
                }
                pendingTexts.clear()
                val t = ChatTurn(
                    nextTurnId++, pendingPrompt ?: "", at = pendingPromptAt,
                    attachments = pendingAttachments.toList(),
                    pasteBlocks = pendingPasteBlocks.toList(),
                )
                t.steerPrompts.addAll(curSteerPrompts)
                t.steerAnchors.addAll(curSteerAnchors)
                t.trace.addAll(curTrace)
                t.genui.addAll(curGenUi)
                t.answerText = curAnswer.ifBlank { null }
                t.presentedFiles.addAll(currentTurnFiles)
                t.compactions.addAll(curCompactions)
                curCompactions = mutableListOf()
                turns.add(t)
                curTrace = mutableListOf()
                currentTurnFiles = mutableListOf()
                curAnswer = ""
                pendingPrompt = null
                pendingPasteBlocks = mutableListOf()
                pendingAttachments = mutableListOf()
                curSteerPrompts = mutableListOf()
                curSteerAnchors = mutableListOf()
                curGenUi = mutableListOf()
            }
            for (e in events) {
                when (e.type) {
                    "user/message" -> {
                        /*
                         * 是否插话，只认落盘时的显式标记 steer=true。
                         *
                         * 原来的判据是 `pendingPrompt != null`——但 pendingPrompt 在
                         * 开新一轮后会一直保持非空，于是**第二条提问起全被当成插话**，
                         * 后面所有 trace/结论都 addAll 进同一个 ChatTurn。
                         * 表现出来就是重启后「每段提问下面的过程都空了，
                         * 全挤到最后一次提问里」。这正是本次要修的 bug。
                         *
                         * 老日志没有 steer 字段：一律当作新提问。
                         * 代价是历史里的插话会各自成轮（仍可正常阅读），
                         * 比整段对话的过程被压成一坨要好得多。
                         */
                        val isSteer = e.data.optBoolean("steer", false)
                        if (isSteer && pendingPrompt != null) {
                            curSteerPrompts.add(e.data.optString("text"))
                            /* 老日志没有 anchor 字段：退回「当时已解析的节点数」 */
                            curSteerAnchors.add(e.data.optInt("anchor", curTrace.size))
                        } else {
                            flushTurn()
                            pendingPrompt = e.data.optString("text")
                            pendingPromptAt = e.time
                            // 读回本轮的折叠粘贴段（老会话没有这个字段，自然为空）
                            pendingPasteBlocks = mutableListOf()
                            e.data.optJSONArray("paste_blocks")?.let { arr ->
                                for (i in 0 until arr.length()) {
                                    val s = arr.optString(i)
                                    if (s.isNotBlank()) pendingPasteBlocks.add(s)
                                }
                            }
                            // 读回本轮的附件（content:// uri 已失效，只认私有目录副本）
                            pendingAttachments = mutableListOf()
                            e.data.optJSONArray("attachments")?.let { arr ->
                                for (i in 0 until arr.length()) {
                                    val o = arr.optJSONObject(i) ?: continue
                                    val lp = o.optString("localPath")
                                    if (lp.isBlank()) continue
                                    val f = java.io.File(lp)
                                    if (!f.exists() || f.length() == 0L) continue
                                    pendingAttachments.add(
                                        Attachment(
                                            uri = android.net.Uri.fromFile(f),
                                            name = o.optString("name").ifBlank { f.name },
                                            size = if (o.optLong("size", 0L) > 0) o.optLong("size", 0L) else f.length(),
                                            isImage = o.optBoolean("isImage", false),
                                            localPath = lp,
                                        )
                                    )
                                }
                            }
                        }
                    }
                    "assistant/message" -> {
                        curAnswer = e.data.optString("text")
                        pendingTexts.add(curAnswer)
                        pendingAssistant = curAnswer
                    }
                    "genui" -> {
                        /* 重放分析图/流程图：挂到本轮结论，重启后图和文字一起回来 */
                        val spec = e.data.optString("spec")
                        if (spec.isNotBlank()) curGenUi.add(spec)
                    }
                    "thought" -> {
                        val arr = e.data.optJSONArray("sentences")
                        val sents = if (arr != null)
                            (0 until arr.length()).flatMap { el ->
                                // 兼容旧日志：嵌套数组的 optString 会返回字面 ["..."]，展开内层
                                val raw = arr.optString(el)
                                if (raw.startsWith("[") && raw.endsWith("]")) {
                                    runCatching {
                                        val inner = org.json.JSONArray(raw)
                                        (0 until inner.length()).mapNotNull { inner.optString(it).ifBlank { null } }
                                    }.getOrDefault(listOf(raw))
                                } else listOf(raw).filter { it.isNotBlank() }
                            }
                        else emptyList()
                        pendingAssistant = ""
                        pendingTexts.forEach { t ->
                            if (t.isNotBlank()) curTrace += TraceNode(ToolKind.Say, label = "小结", sentences = listOf(t))
                        }
                        pendingTexts.clear()
                        curTrace += TraceNode(
                            ToolKind.Thought,
                            e.data.optString("label", "思考过程"),
                            sentences = sents,
                            seconds = e.data.optInt("seconds", 0),
                        )
                        lastToolIdx = -1
                    }
                    "turn/usage" -> {
                        val idx = e.data.optInt("turn", -1)
                        if (idx >= 0) {
                            pendingTurnUsage[idx] = AppState.TurnUsage(
                                tokensPerSec = e.data.optDouble("tps", 0.0).toFloat(),
                                ttftMs = e.data.optInt("ttft", 0),
                                cacheHit = e.data.optString("cacheHit", "-"),
                                usedTokens = e.data.optInt("used", 0),
                                sessionTokens = e.data.optInt("sessionTokens", 0),
                                requests = e.data.optInt("requests", 0),
                            )
                        }
                    }
                    "compaction" -> {
                        val before = e.data.optInt("shadowedTokenCount", 0)
                        val after = e.data.optInt("summaryTokenCount", 0)
                        curCompactions += CompactionMark(before, after, e.time)
                    }
                    "presented/files" -> {
                        val arr = e.data.optJSONArray("paths")
                        if (arr != null) for (i in 0 until arr.length()) {
                            val path = arr.optString(i)
                            if (path.isNotBlank()) {
                                if (path !in restoredFiles) restoredFiles.add(path)
                                if (path !in currentTurnFiles) currentTurnFiles.add(path)
                            }
                        }
                    }
                    "todo" -> {
                        todoActive = e.data.optInt("active", -1)
                        val arr = e.data.optJSONArray("items")
                        val items = if (arr != null)
                            (0 until arr.length()).map {
                                arr.getJSONObject(it).optString("text") to arr.getJSONObject(it).optBoolean("done")
                            }
                        else emptyList()
                        // todo_write 是整表替换语义：多次询问不叠加
                        todoItems.clear()
                        todoItems.addAll(items)
                        lastToolIdx = -1
                    }
                    "tool/call" -> {
                        lastToolName = e.data.optString("name")
                        curTrace += engine.buildTraceNode(lastToolName, e.data.optString("args"))
                        lastToolIdx = curTrace.lastIndex
                        // 旧日志没有 presented/files 事件：从 present 调用的参数补回该轮产物。
                        if (lastToolName == "present") {
                            runCatching {
                                val arr = JSONObject(e.data.optString("args")).optJSONArray("files")
                                if (arr != null) for (i in 0 until arr.length()) {
                                    val path = arr.optJSONObject(i)?.optString("path").orEmpty()
                                    if (path.isNotBlank()) {
                                        if (path !in restoredFiles) restoredFiles.add(path)
                                        if (path !in currentTurnFiles) currentTurnFiles.add(path)
                                    }
                                }
                            }
                        }
                    }
                    "tool/result" -> {
                        if (lastToolIdx >= 0 && lastToolIdx < curTrace.size) {
                            curTrace[lastToolIdx] = engine.applyTraceResult(
                                curTrace[lastToolIdx],
                                e.data.optString("name"),
                                e.data.optString("content"),
                                e.data.optBoolean("error"),
                            )
                            /* 来源也要跟着会话落盘/恢复，否则重启后结论后面的「来源」会消失 */
                            val srcArr = e.data.optJSONArray("sources")
                            if (srcArr != null && srcArr.length() > 0) {
                                val pairs = (0 until srcArr.length()).take(4).mapNotNull { i ->
                                    val o = srcArr.optJSONObject(i) ?: return@mapNotNull null
                                    o.optString("title", "来源") to o.optString("url", "")
                                }.filter { it.second.isNotBlank() }
                                if (pairs.isNotEmpty()) {
                                    curTrace[lastToolIdx] = curTrace[lastToolIdx].copy(sources = pairs)
                                }
                            }
                        }
                        lastToolIdx = -1
                        lastToolName = ""
                    }
                }
            }
            flushTurn()
            currentSessionId = id
            state.selectedSessionId = id
            // 切到别的对话：清掉虚拟屏归属与本对话的文件审批记录，
            // 避免上一个对话的虚拟屏/改动串到这个对话里
            runCatching {
                cxyra.agent.VirtualDisplayController.ownerSession = ""
                cxyra.agent.VirtualDisplayController.clearCursor()
                cxyra.agent.FileChanges.clear()
            }
            runCatching { state.crawlBindSession(id) }
            runCatching { state.gitBindSession(id) }
            /*
             * 取这个会话**自己的**引擎，而不是把全局引擎的历史换掉。
             *
             * 换历史 = 把原来那个对话正在跑的一轮从腰斩（它的上下文没了，
             * 后续 step 拿着别人的历史继续）。现在每个会话一个引擎，
             * 这里只是把「显示哪个」切过来；它若还在后台跑，回来照样接得上。
             */
            val eng = engineFor(id)
            if (eng.sessionId != id) runCatching { eng.setSession(id) }
            /*
             * 标题为空的历史会话：按全部用户发言推导回填，否则界面显示成「新对话」，
             * 让人误以为进了新会话（其实上下文是旧的）。
             *
             * 注意这里用 deriveTitle(全部提问) 而不是 fallbackTitle(首条提问)：
             * 老会话的标题常常是「构建啊」这类开场白，重新推导一次反而更贴合内容。
             */
            val resolvedTitle = meta?.title?.takeIf { it.isNotBlank() }
                ?: store.deriveTitle(turns.map { it.prompt })
            if (meta != null && meta.title.isBlank() && resolvedTitle.isNotBlank()) {
                runCatching { store.setTitle(id, resolvedTitle, "derived") }
            }
            state.sessionTitle = resolvedTitle
            state.traceNodes.clear()
            switchUsageSession(id)
            // 该会话还没有任何对话消息（新建后未提问 / 空会话）：
            // 上下文占用显示 0 —— 系统提示词与工具定义的基础占用不算“已用上下文”，
            // 否则新对话在 8K 窗口下会显示成一半以上，看着像没清空。
            val hasConversation = store.readEvents(id).any { it.type == "user/message" }
            val emptyConversation = !hasConversation
            if (emptyConversation) {
                state.usedTokens = 0
                state.pressureTokens = 0
                state.hasProviderSample = false
                state.sessionTokens = 0
                state.sessionInput = 0
                state.sessionOutput = 0
                state.sessionRequests = 0
                state.systemTokens = 0
                state.toolsTokens = 0
                state.messageTokens = 0
                state.contextChars = 0
                state.contextMessages = 0
            }
            // 上下文统计按整个对话重新估算，而不是历史累计的 API 消耗
            if (!emptyConversation) {
                val restoredStats = engine.estimateContextStats()
                state.usedTokens = restoredStats.projectedTokens
                state.pressureTokens = restoredStats.pressureTokens
                state.hasProviderSample = restoredStats.hasProviderSample
                state.systemTokens = restoredStats.breakdown.systemTokens
                state.toolsTokens = restoredStats.breakdown.toolsTokens
                state.messageTokens = restoredStats.breakdown.messageTokens
                state.contextChars = restoredStats.chars
                state.contextMessages = restoredStats.messages
            }
            state.sessionTokens = sessionTokens
            state.traceNodes.clear()
            state.rowOpen.clear()
            state.nodeProgress.clear()
            state.answers.clear()
            turns.forEachIndexed { i, t -> t.usage = pendingTurnUsage[i] }
            state.turns.clear()
            state.turns.addAll(turns)
            state.todos.clear()
            state.todoActiveIndex = todoActive
            // 旧会话末尾残留的 todo 也不应在完成后继续悬浮。
            state.presentedFiles = restoredFiles
            state.showSteps = false
            state.traceExpanded = false
            state.traceRevealed = 0
            state.showAnswer = false
            state.streamedText = ""
            /*
             * 这个会话可能正在后台跑（用户之前切走了）。
             *
             * 以前这里无条件置 false，切回来就显示成「空闲」，
             * 而任务其实还在跑 —— 用户看到的就是「一切换就断了」。
             * 现在按该会话自己的 job 判断：还在跑就保持运行态，
             * 过程流会在后续事件里继续往上长（路由只认当前会话，接得上）。
             */
            val running = isRunning(id)
            state.working = running
            state.streaming = false
            state.turnInFlight = running
            state.retryAttempt = 0
            state.drawerOpen = false
        }
    }

    /** 新开对话：只停掉**当前**会话的 turn，为新会话准备一个干净的引擎与一条空会话记录。 */
    fun newChat() {
        stop()
        // 立即创建空会话：侧栏马上出现「新对话」，重启后也只会回到这个空会话
        val id = runCatching { store.create(WorkspaceStore.currentIdOrFallback()) }.getOrDefault("")
        currentSessionId = id
        /*
         * 只在**新会话自己的**引擎上做重置。
         *
         * 以前是 engine.reset() —— 那时 engine 还指向旧会话，
         * 等于把用户刚离开的那个对话的记忆清空了（切回来就少了上下文）。
         * 现在每个会话一个引擎，这里拿到的是全新桶，reset 不会碰到别人。
         */
        if (id.isNotBlank()) {
            val eng = engineFor(id)
            runCatching { eng.reset() }
            runCatching { eng.setSession(id) }
        }
        AgentConfig.lastSessionId = id
        AgentConfig.save()
        refreshSessions()
        state.todos.clear()
        state.selectedSessionId = id
        runCatching {
            cxyra.agent.VirtualDisplayController.ownerSession = ""
            cxyra.agent.VirtualDisplayController.clearCursor()
            cxyra.agent.FileChanges.clear()
        }
        switchUsageSession(id)
        state.usedTokens = 0
        state.turns.clear()
        state.traceNodes.clear()
        state.answers.clear()
        state.rowOpen.clear()
        state.nodeProgress.clear()
        state.showSteps = false
        state.showAnswer = false
        state.streamedText = ""
        state.working = false
        state.traceRevealed = 0
        state.sessionTitle = ""
        state.presentedFiles = emptyList()
        state.drawerOpen = false
        runCatching { cxyra.agent.AgentCursorOverlayView.hide() }
        runCatching { state.crawlBindSession("") }
        runCatching { state.gitBindSession("") }
        state.notify(appText("新对话"), appText("已就绪"), "info")
    }

    /** 后台刷新侧栏会话列表（IO 线程读 meta，Compose 状态安全更新）。 */
    fun refreshSessions() {
        scope.launch {
            val list = store.listSessions()
            state.sessions.clear()
            state.sessions.addAll(list)
        }
    }

    fun searchSessions(query: String) = store.searchSessions(query)
    fun listSessions() = store.listSessions()
    fun exportSession(id: String): String = store.exportMarkdown(id)

    /** 拉取厂商真实模型列表；成功写缓存并返回列表，失败返回 null + 错误。 */
    suspend fun fetchVendorModels(id: String): Pair<List<String>?, String?> {
        val v = Vendors.byId(id)
        return try {
            val key = AgentConfig.keyOf(id)
            val base = AgentConfig.vendorBaseUrl(v)
            val (models, windows) = Vendors.fetchVendorCatalog(base, key)
            AgentConfig.setModels(id, models)
            AgentConfig.setVendorWindows(id, windows)
            models to null
        } catch (e: Exception) {
            null to (e.message ?: e.toString())
        }
    }

    /** 当前厂商是否已就绪（引擎可发消息）。 */
    val vendorReady: Boolean get() = AgentConfig.isConfigured()

    private var nextTurnId = 100L

    private fun mimeOf(name: String): String = when {
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".webp", true) -> "image/webp"
        name.endsWith(".gif", true) -> "image/gif"
        else -> "image/jpeg"
    }

    init {
        refreshSessions()
        // 只恢复用户上次明确停留的会话；不自动回退到最近会话，
        // 否则点「新对话」后再重启会被旧的最近会话顶掉。
        //
        // 但要排除「空壳会话」：上一版引擎的会话判定有 bug，会在发送时重建新会话，
        // 把界面停留的那个会话留成空壳（meta 有标题、session.jsonl 没消息）。
        // 落到这种会话上就会表现为「对话空了，标题还是旧的」，所以跳过它。
        val last = AgentConfig.lastSessionId
        val resumeId = if (last.isNotBlank() && store.exists(last) && hasContent(last)) {
            last
        } else {
            null
        }
        if (resumeId != null) {
            resumeSession(resumeId)
        } else {
            currentSessionId = ""
            state.selectedSessionId = ""
        }

    }

    /** 会话里是否有真正的对话内容（至少一条用户消息）。 */
    private fun hasContent(id: String): Boolean =
        store.exists(id) && store.readEvents(id).any { it.type == "user/message" }
}
