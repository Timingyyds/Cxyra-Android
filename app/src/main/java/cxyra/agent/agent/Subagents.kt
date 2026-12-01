package cxyra.agent.agent

import org.json.JSONObject

/**
 * 子代理（文档第十六节）。
 * fork 后端：继承父会话已完成上下文（父对话转录注入子级系统上下文）；
 * spawn 后端：全新会话，prompt 必须自包含。
 * 权限钉死：子级 approvalMode 固定 auto、深度+1、并发容量池限制。
 */
data class SubagentOutcome(
    val name: String,
    val output: String,
    val stopReason: String,      // completed | error | max-tokens | aborted
    val seconds: Int,
    val toolCount: Int,
    val sessionId: String,
)

class SubagentRunner(
    private val engineFactory: () -> AgentEngine,
) {
    private var activeCount = 0
    private val lock = Object()

    /**
     * 运行子代理到完成。
     * @param parentTranscript fork 模式下父会话的已完成对话转录文本（可空）
     */
    suspend fun run(
        prompt: String,
        mode: String,
        name: String,
        description: String,
        depth: Int,
        parentTranscript: String?,
        isActive: suspend () -> Boolean,
        onChildEvent: (name: String, running: Boolean) -> Unit = { _, _ -> },
    ): SubagentOutcome {
        if (depth >= AgentConfig.subagentMaxDepth) {
            return SubagentOutcome(name.ifBlank { "subagent" }, "", "error", 0, 0, "")
        }
        synchronized(lock) {
            if (activeCount >= AgentConfig.subagentMaxActive) {
                return SubagentOutcome(
                    name.ifBlank { "subagent" },
                    "subagent limit reached (active child limit: ${AgentConfig.subagentMaxActive})",
                    "error", 0, 0, "",
                )
            }
            activeCount++
        }
        val start = System.currentTimeMillis()
        val childName = name.ifBlank { "agent-${start % 1000}" }
        onChildEvent(childName, true)
        try {
            val engine = engineFactory()
            val composed = buildString {
                if (mode == "fork" && !parentTranscript.isNullOrBlank()) {
                    append("【父会话上下文（已完成部分，供参考，你只负责新任务）】\n")
                    append(parentTranscript.take(24_000))
                    append("\n\n【你的任务】\n")
                }
                append(prompt)
            }
            return engine.runSubagentTurn(composed, childName, isActive)
        } finally {
            onChildEvent(childName, false)
            synchronized(lock) { activeCount-- }
        }
    }
}
