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

import org.json.JSONObject

/**
 * 上下文压缩（对齐 DeepSeek Harness compaction-basic）。
 *
 * - 触发：调用方传入当前 projectedTokens（provider prompt + surface 增量），
 *   达到 min(窗口×ratio, 消息预算 − headroom) 才压缩；
 * - 选区：从尾部向前累加到 retain 预算，边界不能劈开 assistant tool-call ↔ tool 结果配对；
 *   首个 system 头节点永不进入压缩区间；
 * - 摘要请求：复用会话 system + tools + 被压缩区间作为真前缀（命中 KV cache），
 *   最后追加固定 8 节 Markdown 压缩指令；
 * - 收缩检查：带 checkpoint 框架的摘要启发式定价必须小于被替换区间的定价；
 * - 失败重试：compactionRetries 次（默认 1），全部失败则保持原历史（fail-soft）。
 */
object Compactor {

    const val CHECKPOINT_TAG = "<compacted-summary>"

    private val CHECKPOINT_PREAMBLE =
        "This is an automatically generated checkpoint condensing an earlier span of the " +
            "conversation to free up context. Treat the captured context as established " +
            "background and build on it without restating it. Continue the task directly from " +
            "the messages that follow, without acknowledging this checkpoint."

    private val INSTRUCTION = """
You are now acting as a compaction engine for this AI coding assistant. Condense the conversation ABOVE into a structured checkpoint that lets another model resume the work with no loss of essential context.

Output EXACTLY the Markdown structure below: keep every section, in order. Use terse bullets, not prose paragraphs. Write "(none)" for an empty section — never drop a section.

## Primary Request and Intent
- [the user's original and evolving goals; quote verbatim where the exact wording matters]

## Key Technical Concepts
- [technologies, frameworks, patterns, and conventions in play]

## Files and Code
- [exact path: why it matters, key changes or snippets]

## Errors and Fixes
- [error: how it was resolved, plus any related user feedback]

## Pending Jobs
- [explicitly requested work not yet completed]

## Current Work
- [precisely what was in progress at this checkpoint]

## Next Step
- [the single next action, directly in line with the most recent request, or "(none)"]

## Critical Context
- [decisions and their rationale, constraints, user preferences, open questions, data needed to continue]

Rules:
- Write concise engineering prose in the conversation's language. Preserve exact file paths, commands, error strings, identifiers, numeric values, function signatures, and syntax fragments.
- Capture user feedback and explicit instructions faithfully, especially corrections.
- Do NOT mention this summarization request or that the context was compacted.
- Output only the checkpoint text: do not call any tool or take any other action.
- If the conversation already contains a $CHECKPOINT_TAG block, it is a PRIOR checkpoint. Do not copy it forward verbatim: preserve still-true facts, drop stale ones, and merge newer information into a single consolidated summary under the same structure.
""".trimIndent()

    /**
     * 选出可压缩区间 [startIdx, endIdx) —— 对齐 Harness selectCompactableRange：
     * - system 头节点永不进入区间；
     * - 从尾部向前累加 retainTokens 作为必须原样保留的尾段；
     * - 边界不能劈开 assistant tool-call ↔ tool 结果配对（起点前、终点后都必须 balanced）；
     * - 满足 retain 后仍必须有可压缩空间，否则返回 null（调用方决定是否放宽）。
     */
    fun selectRegion(
        messages: List<LlmMessage>,
        retainTokens: Int,
    ): Pair<Int, Int>? {
        val firstIdx = if (messages.firstOrNull()?.role == "system") 1 else 0
        if (messages.size - firstIdx < 2) return null

        // 尾部预算：从后往前累加，找到保留区的起点
        var accumulated = 0
        var keepFrom = messages.size
        for (i in messages.indices.reversed()) {
            accumulated += TokenMeter.estimateMessage(messages[i])
            keepFrom = i
            if (accumulated >= retainTokens) break
        }
        if (keepFrom <= firstIdx) return null

        // 起点前必须 balanced：不能把 assistant 的 tool_calls 和它的 tool 结果劈开
        while (keepFrom > firstIdx && !balancedBefore(messages, keepFrom)) {
            keepFrom -= 1
        }
        if (keepFrom <= firstIdx) return null

        // 终点后必须 balanced：不能把一步之内仍在等待结果的调用切断
        val endIdxExclusive = keepFrom
        if (!balancedAfter(messages, endIdxExclusive - 1)) return null

        return firstIdx to endIdxExclusive
    }

    /** 位置 idx 之前是否 balanced：若 idx 是 tool 结果，向前必须能找到它的 assistant 调用。 */
    private fun balancedBefore(messages: List<LlmMessage>, idx: Int): Boolean {
        if (idx <= 0) return true
        val m = messages.getOrNull(idx) ?: return true
        if (m.role != "tool") return true
        // tool 结果的紧邻前一条必须还是同一批调用（assistant/tool），否则视为劈开
        val prev = messages.getOrNull(idx - 1) ?: return false
        return prev.role == "assistant" || prev.role == "tool"
    }

    /** 位置 idx 之后是否 balanced：assistant 发起调用后必须还有 tool 结果跟随。 */
    private fun balancedAfter(messages: List<LlmMessage>, idx: Int): Boolean {
        val m = messages.getOrNull(idx) ?: return true
        if (m.role != "assistant" || m.toolCallId == null) return true
        val next = messages.getOrNull(idx + 1) ?: return false
        return next.role == "tool"
    }

    /**
     * 执行压缩事务：摘要 → 原子替换 [start, end) 区间为一个 checkpoint 消息。
     * 返回压缩后的新消息列表；失败返回 null（保持原样，fail-soft）。
     *
     * @param tools 会话的工具 schema（摘要请求复用真前缀以命中 KV cache）
     * @param pressureTokens 当前 projectedTokens
     */
    suspend fun compact(
        system: String,
        messages: List<LlmMessage>,
        client: LlmClient,
        tools: List<JSONObject>? = null,
        pressureTokens: Int,
        isActive: suspend () -> Boolean,
    ): List<LlmMessage>? {
        // 选区：优先按 retainTokens 保留尾部；没有可压空间时放宽到 0（仍尊重配对边界）
        val region = selectRegion(messages, AgentConfig.retainTokens())
            ?: selectRegion(messages, 0)
            ?: return null
        val (start, end) = region
        val regionMsgs = messages.subList(start, end)
        if (regionMsgs.isEmpty()) return null

        // 摘要请求 = 会话 system + 工具 schema + 被压缩区间 + 压缩指令（真前缀）
        val request = ArrayList<LlmMessage>(regionMsgs.size + 2)
        if (system.isNotBlank()) request += LlmMessage("system", system)
        request += regionMsgs
        request += LlmMessage("user", INSTRUCTION)

        val before = regionMsgs.sumOf { TokenMeter.estimateMessage(it) }
        val attempts = 1 + AgentConfig.compactionRetries.coerceAtLeast(0)
        for (attempt in 0 until attempts) {
            if (!isActive()) return null
            val text = try {
                client.streamWithRetry(
                    messages = request,
                    tools = tools,
                    isActive = isActive,
                ).text.trim()
            } catch (_: Exception) {
                null
            }
            if (text.isNullOrBlank()) continue

            val checkpoint = LlmMessage(
                role = "user",
                content = "$CHECKPOINT_PREAMBLE\n\n$CHECKPOINT_TAG\n$text\n$CHECKPOINT_TAG",
            )
            // 收缩检查：checkpoint 的启发式定价必须小于被替换区间
            val after = TokenMeter.estimateMessage(checkpoint)
            if (after >= before) continue

            return messages.subList(0, start) + checkpoint + messages.subList(end, messages.size)
        }
        return null
    }

    /**
     * 本地兜底压缩：不调用模型，直接把中段消息折叠成一条结构化摘要占位。
     * 用于「模型摘要失败 / 摘要后仍超窗」的情形——宁可丢细节，也必须让对话继续。
     */
    fun compactLocally(
        messages: List<LlmMessage>,
        reason: String,
    ): List<LlmMessage>? {
        val firstIdx = if (messages.firstOrNull()?.role == "system") 1 else 0
        val size = messages.size - firstIdx
        if (size < 4) return null
        // 保留最近 1/3，折叠前面的 2/3
        val keepCount = (size / 3).coerceAtLeast(2)
        val cutEnd = (messages.size - keepCount).coerceAtLeast(firstIdx + 1)
        val dropped = messages.subList(firstIdx, cutEnd)
        if (dropped.isEmpty()) return null

        // 提取用户提问与关键结论，压成短摘要（不依赖模型）
        val points = dropped.mapNotNull { m ->
            when (m.role) {
                "user" -> (m.content ?: "").lineSequence().joinToString(" ").trim()
                    .take(120).ifBlank { null }?.let { "用户：$it" }
                "assistant" -> (m.content ?: "").lineSequence().joinToString(" ").trim()
                    .take(120).ifBlank { null }?.let { "助手：$it" }
                else -> null
            }
        }.take(12)

        val summary = buildString {
            appendLine(CHECKPOINT_PREAMBLE)
            appendLine()
            appendLine(CHECKPOINT_TAG)
            appendLine("[本地压缩 · $reason] 已折叠 ${dropped.size} 条较早消息，保留摘要如下：")
            points.forEach { appendLine("- $it") }
            appendLine(CHECKPOINT_TAG)
        }
        val checkpoint = LlmMessage(role = "user", content = summary)
        val result = messages.subList(0, firstIdx) + checkpoint +
            messages.subList(cutEnd, messages.size)
        // 必须确实变小，否则放弃
        val before = messages.sumOf { TokenMeter.estimateMessage(it) }
        val after = result.sumOf { TokenMeter.estimateMessage(it) }
        return if (after < before) result else null
    }

    /** 事件日志中的 compaction 记录（用于审计/追溯）。 */
    fun event(
        startIdx: Int,
        endIdx: Int,
        summaryTokens: Int,
        beforeTokens: Int,
        checkpoint: String = "",
    ): JSONObject =
        JSONObject()
            .put("compactionId", "cp_${System.currentTimeMillis()}")
            .put("shadowedRange", "$startIdx:$endIdx")
            .put("shadowedTokenCount", beforeTokens)
            .put("summaryTokenCount", summaryTokens)
            // checkpoint 全文：重建历史时用它替换被折叠的消息，否则切换会话会退回压缩前
            .put("checkpoint", checkpoint)
}
