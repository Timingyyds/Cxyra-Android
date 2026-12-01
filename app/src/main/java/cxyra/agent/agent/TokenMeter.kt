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

/**
 * Token 计量 —— 严格对齐 DeepSeek Harness（packages/llm/token-meter）。
 *
 * 三条互相独立的口径（不要混用）：
 *
 * 1. 上下文压力 pressure / projected
 *    - pressureTokens = 最近一次请求由 provider 上报的 prompt 大小
 *      （未缓存输入 + 缓存读 + 缓存写；**不含输出**）。
 *    - projectedTokens = pressureTokens + 该次采样之后 surface 的启发式增量，
 *      即“下一次请求的 prompt 预计有多大”。这是上下文占用的展示值。
 *    - 没有 provider usage 时退化为纯启发式估价。
 *
 * 2. 上下文构成 breakdown（system / tools / message）
 *    - 纯启发式，仅用于解释“上下文由什么组成”，**故意不与 projectedTokens 相加**：
 *      固定 4 字符/token 会系统性低估 CJK 与 JSON schema，Harness 明确把这块
 *      当作构成参考而不是总量。
 *
 * 3. 会话累计 usage
 *    - 累计 provider usage 的四个互斥桶：未缓存输入、输出、缓存读、缓存写。
 *      reasoningTokens 已包含在 outputTokens 里，不重复累加。
 *
 * 启发式常量与 Harness estimate.ts 完全一致：
 * CHARS_PER_TOKEN = 4 / BLOCK_OVERHEAD = 4 / ROLE_OVERHEAD = 4。
 */
class TokenMeter {

    data class Totals(
        var uncachedInputTokens: Long = 0,
        var outputTokens: Long = 0,
        var cacheReadTokens: Long = 0,
        var cacheWriteTokens: Long = 0,
        var requests: Int = 0,
    ) {
        fun billedInput(): Long = uncachedInputTokens + cacheReadTokens + cacheWriteTokens
        fun total(): Long = billedInput() + outputTokens

        /** 精确向下取整；部分命中永远不会显示 100。 */
        fun cacheHitPercent(): Int {
            val billed = billedInput()
            return if (billed <= 0) 0 else (cacheReadTokens * 100 / billed).toInt()
        }

        fun cacheHitText(): String = formatCacheHit(cacheReadTokens, billedInput())
    }

    /** Harness contextBreakdown：三项都是启发式，不保证与 projectedTokens 相加。 */
    data class Breakdown(
        val systemTokens: Int = 0,
        val toolsTokens: Int = 0,
        val messageTokens: Int = 0,
    ) {
        val total: Int get() = systemTokens + toolsTokens + messageTokens
    }

    /** 一次 surface 计量结果。 */
    data class ContextStats(
        val projectedTokens: Int,
        val pressureTokens: Int,
        val hasProviderSample: Boolean,
        val breakdown: Breakdown,
        val chars: Int,
        val messages: Int,
        /** 最近一次请求发出前采样到的 surface 启发式总量；无采样为 -1。 */
        val sampleHeuristicTokens: Int = -1,
    )

    @Volatile var totals = Totals()
    /** 最近一次 provider 上报的 prompt token（不含输出）。 */
    @Volatile var pressureTokens = 0
    /** 下一次请求 prompt 的预计大小（pressure + surface 增量）。 */
    @Volatile var projectedTokens = 0
    @Volatile var breakdown = Breakdown()

    var lastTps: Float = 0f
    var lastTtftMs: Long = 0
    var lastDecodeMs: Long = 0

    /** provider 采样时的 surface 启发式总量；-1 表示还没有采样。 */
    private var sampleHeuristic = -1
    private var samplePressure = 0

    /* ═════════════════ usage ═════════════════ */

    /**
     * 累计一次 provider usage。
     * reasoningTokens 已包含在 outputTokens 中，不重复加。
     */
    fun recordUsage(usage: LlmUsage) {
        totals.uncachedInputTokens += usage.inputTokens
        totals.outputTokens += usage.outputTokens
        totals.cacheReadTokens += usage.cacheReadTokens
        totals.cacheWriteTokens += usage.cacheWriteTokens
        totals.requests += 1
    }

    /**
     * 记录一次响应：usage 优先；没有 usage 时用请求前的 surface 估价回填输入，
     * 输出用固定密度估价。速度/TTFT 照常记录。
     */
    fun record(resp: LlmResponse, promptEstimate: Int = 0) {
        val u = resp.usage ?: LlmUsage(
            inputTokens = promptEstimate.coerceAtLeast(0),
            outputTokens = estimateText(resp.text) - BLOCK_OVERHEAD,
        )
        recordUsage(u)
        lastTps = resp.tokensPerSec()
        lastTtftMs = resp.ttftMs.coerceAtLeast(0)
        lastDecodeMs = (resp.totalMs - resp.ttftMs).coerceAtLeast(0)
    }

    /* ═════════════════ pressure ═════════════════ */

    /**
     * 请求完成后锚定 provider 实测 prompt。
     * @param promptTokens 最近一次请求的 prompt（未缓存 + 缓存读 + 缓存写）
     * @param heuristicAtRequest 发请求前的 surface 启发式总量
     */
    fun anchor(promptTokens: Int, heuristicAtRequest: Int) {
        samplePressure = promptTokens.coerceAtLeast(0)
        pressureTokens = samplePressure
        sampleHeuristic = heuristicAtRequest
        projectedTokens = samplePressure
    }

    /** 恢复会话时载入上次持久化的 provider 锚点。 */
    fun restoreBaseline(pressure: Int, heuristicSample: Int) {
        samplePressure = pressure.coerceAtLeast(0)
        pressureTokens = samplePressure
        sampleHeuristic = heuristicSample
        projectedTokens = if (heuristicSample < 0) 0 else samplePressure
    }

    fun clearBaseline() {
        samplePressure = 0
        pressureTokens = 0
        sampleHeuristic = -1
        projectedTokens = 0
    }

    /**
     * 按当前 surface 重新投影上下文占用，并返回完整计量结果。
     * projected = pressure + (当前启发式 − 采样时启发式)。
     */
    fun project(
        system: String,
        messages: List<LlmMessage>,
        toolsChars: Int,
    ): ContextStats {
        val current = surfaceHeuristic(system, messages, toolsChars)
        val b = breakdownOf(system, messages, toolsChars)
        breakdown = b
        projectedTokens = if (sampleHeuristic < 0) current
        else (samplePressure + (current - sampleHeuristic)).coerceAtLeast(0)
        return ContextStats(
            projectedTokens = projectedTokens,
            pressureTokens = if (sampleHeuristic < 0) 0 else samplePressure,
            hasProviderSample = sampleHeuristic >= 0,
            breakdown = b,
            chars = surfaceChars(system, messages, toolsChars),
            messages = messages.size + 1,
            sampleHeuristicTokens = sampleHeuristic,
        )
    }

    /* ═════════════════ 启发式估价 ═════════════════ */

    fun surfaceHeuristic(system: String, messages: List<LlmMessage>, toolsChars: Int): Int =
        estimateSystem(system) + estimateTools(toolsChars) +
            messages.sumOf { estimateMessage(it) }

    fun breakdownOf(system: String, messages: List<LlmMessage>, toolsChars: Int): Breakdown {
        val systemTokens = estimateSystem(system)
        val toolsTokens = estimateTools(toolsChars)
        val messageTokens = messages.sumOf { estimateMessage(it) }
        return Breakdown(systemTokens, toolsTokens, messageTokens)
    }

    fun surfaceChars(system: String, messages: List<LlmMessage>, toolsChars: Int): Int {
        var chars = system.length + toolsChars
        for (m in messages) {
            chars += (m.content ?: "").length
            m.toolCalls?.forEach { chars += it.name.length + it.arguments.length }
        }
        return chars
    }

    companion object {
        /** Harness 固定密度：4 字符/token。 */
        const val CHARS_PER_TOKEN = 4

        /** JSON 结构/类型标签的每块固定开销。 */
        const val BLOCK_OVERHEAD = 4

        /** 每条消息的 role 字段开销。 */
        const val ROLE_OVERHEAD = 4

        private fun ceilDiv(chars: Int, per: Int = CHARS_PER_TOKEN): Int =
            if (chars <= 0) 0 else (chars + per - 1) / per

        /** 文本块：ceil(len/4) + block 开销。 */
        fun estimateText(text: String?): Int =
            if (text.isNullOrEmpty()) 0 else ceilDiv(text.length) + BLOCK_OVERHEAD

        /** system prompt：ceil(chars/4) + role 开销（没有 block 开销）。 */
        fun estimateSystem(text: String?): Int =
            if (text.isNullOrEmpty()) 0 else ceilDiv(text.length) + ROLE_OVERHEAD

        /** 工具 schema：ceil(chars/4) + block 开销。 */
        fun estimateTools(toolsChars: Int): Int =
            if (toolsChars <= 0) 0 else ceilDiv(toolsChars) + BLOCK_OVERHEAD

        /** 工具调用块：name + arguments 的密度价 + block 开销。 */
        fun estimateToolCall(name: String, arguments: String): Int =
            ceilDiv(name.length) + ceilDiv(arguments.length) + BLOCK_OVERHEAD

        /**
         * 单条消息：system 走 estimateSystem；其余 = 各内容块之和 + role 开销。
         * 图片按 Harness 的引用结构价（不含 base64 本体），本体价格由 route 决定。
         */
        fun estimateMessage(message: LlmMessage): Int {
            if (message.role == "system") return estimateSystem(message.content)
            var tokens = estimateText(message.content)
            message.toolCalls?.forEach {
                tokens += estimateToolCall(it.name, it.arguments)
            }
            message.images?.forEach {
                tokens += BLOCK_OVERHEAD + ceilDiv(it.mimeType.length + 24)
            }
            return tokens + ROLE_OVERHEAD
        }

        /** 缓存命中率展示：部分命中最多 99.9，真正全命中才显示 100。 */
        fun formatCacheHit(cacheRead: Long, prompt: Long): String {
            if (prompt <= 0) return "-"
            if (cacheRead >= prompt) return "100"
            val pct = cacheRead * 100.0 / prompt
            val tenths = Math.floor(pct * 10) / 10.0
            if (tenths >= 100.0) return "99.9"
            val whole = tenths.toInt()
            return if (tenths == whole.toDouble()) "$whole"
            else String.format(java.util.Locale.US, "%.1f", tenths)
        }
    }
}
