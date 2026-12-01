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
