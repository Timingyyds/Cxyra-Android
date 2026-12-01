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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/* ══════════════════════════ 数据模型 ══════════════════════════ */

/** 与 UI 的 Attachment 无关的纯消息模型（OpenAI 兼容 chat 格式）。 */
data class LlmMessage(
    val role: String,                                  // system | user | assistant | tool
    val content: String? = null,
    val toolCalls: List<LlmToolCall>? = null,          // assistant 消息携带的发起调用
    val toolCallId: String? = null,                    // role=tool 时对应发起调用 id
    val images: List<LlmImage>? = null,                // user 消息携带的图片（base64 data URI）
    val hidden: Boolean = false,                       // 内部提醒（不计入用户轮次，用于撤回索引）
)

data class LlmImage(val mimeType: String, val base64: String) {
    fun dataUri(): String = "data:$mimeType;base64,$base64"
}

data class LlmToolCall(val id: String, val name: String, val arguments: String)

data class LlmUsage(
    val inputTokens: Int,          // 未缓存输入
    val outputTokens: Int,         // completion（含 reasoning / 工具调用参数）
    val cacheReadTokens: Int = 0,
    val cacheWriteTokens: Int = 0,
    val totalTokens: Int = inputTokens + outputTokens + cacheReadTokens + cacheWriteTokens,
    val reasoningTokens: Int = 0,  // completion 中的思考 token（不会回传给模型）
)

data class LlmResponse(
    val text: String,
    val reasoning: String,
    val toolCalls: List<LlmToolCall>,
    val usage: LlmUsage?,
    val finishReason: String,       // stop | tool-calls | length | error
    val ttftMs: Long,               // 首 token 延迟
    val totalMs: Long,
    val generationMs: Long = 0,     // 首个 token → 最后一个 token 的实测间隔
) {
    /**
     * 输出 token 速度（tok/s）= 输出 token 数 ÷ (末 token 时刻 − 首 token 时刻)。
     * 严格使用首 token → 末 token 的实测窗口；窗口为 0（服务端把整段合并成
     * 一个 chunk）时改用首 token → 请求结束，避免出现无穷大的假读数。
     */
    fun tokensPerSec(): Float {
        val out = usage?.outputTokens ?: estimateTokens(text)
        if (out <= 1) return 0f
        val windowMs = when {
            generationMs > 0 -> generationMs
            totalMs > ttftMs -> totalMs - ttftMs
            else -> return 0f
        }
        if (windowMs <= 0) return 0f
        return out * 1000f / windowMs
    }
}

class LlmException(
    val code: String,               // AUTH/QUOTA/RATE_LIMIT/CONTEXT_WINDOW_EXCEEDED/INVALID_REQUEST/SERVER/TIMEOUT/TRANSPORT/EMPTY_RESPONSE
    message: String,
    val retryAfterMs: Long? = null,
    val status: Int? = null,
) : Exception(message) {
    fun retryable(): Boolean =
        code in setOf("RATE_LIMIT", "SERVER", "TIMEOUT", "TRANSPORT", "EMPTY_RESPONSE")
}

/* ══════════════════════════ 计量 ══════════════════════════ */

/**
 * 启发式 token 估算：CJK 约 1.6 token/字，其余约 4 字符/token；每条消息再加 4 的固定开销。
 * 仅用于上下文占用与压缩判断；服务端返回 usage 时以 usage 为准。
 */
fun estimateTokens(text: String): Int {
    if (text.isEmpty()) return 0
    var cjk = 0
    var other = 0
    for (ch in text) {
        if (ch.code >= 0x2E80) cjk++ else other++
    }
    return (cjk * 1.6f + other / 4f).toInt().coerceAtLeast(1) + 4
}

/* ══════════════════════════ 客户端 ══════════════════════════ */

class LlmClient {

    data class Handlers(
        val onTextDelta: (String) -> Unit = {},
        val onReasoningDelta: (String) -> Unit = {},
        val onFirstToken: () -> Unit = {},
        val onAttemptStart: () -> Unit = {},
    )

    /** 单次流式调用（不重试）。isActive 返回 false 时中止。 */
    suspend fun stream(
        messages: List<LlmMessage>,
        tools: List<JSONObject>? = null,
        isActive: suspend () -> Boolean = { true },
        handlers: Handlers = Handlers(),
    ): LlmResponse = withContext(Dispatchers.IO) {
        if (!AgentConfig.isConfigured()) throw LlmException("AUTH", "尚未配置 API Key")
        val start = System.currentTimeMillis()
        var ttft = -1L
        var firstTokAt = 0L
        var lastTokAt = 0L
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val acc = LinkedHashMap<Int, Triple<String, String, StringBuilder>>() // index -> (id, name, args)

        val body = JSONObject().apply {
            put("model", AgentConfig.model)
            put("messages", messagesToJson(messages))
            // maxTokens = 0 表示不限制：整个字段不发送，由服务端按模型能力自然生成
            if (AgentConfig.maxTokens > 0) put("max_tokens", AgentConfig.maxTokens)
            put("stream", true)
            put("stream_options", JSONObject().put("include_usage", true))
            if (tools != null && tools.isNotEmpty()) put("tools", JSONArray(tools))
            if (AgentConfig.reasoningEffort == "off") put("temperature", 0.7)
        }

        val conn = (URL(baseUrl() + "/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = AgentConfig.streamIdleTimeoutMs.toInt()
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer ${AgentConfig.apiKey}")
            setRequestProperty("Accept", "text/event-stream")
        }

        /** org.json 对 JSON null 的 optString 会返回字面 "null"，这里统一兜住。 */
    fun optStr(o: JSONObject, key: String): String {
        val v = o.opt(key) ?: return ""
        return if (v === JSONObject.NULL) "" else v.toString()
    }

    var finish = "stop"
        var usage: LlmUsage? = null
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            if (status !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText() ?: ""
                throw classify(status, err)
            }
            conn.inputStream.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
                    for (raw in lines) {
                        if (!isActive()) throw kotlinx.coroutines.CancellationException("cancelled")
                        val line = raw.trim()
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload == "[DONE]") break
                        val chunk = JSONObject(payload)
                        val choices = chunk.optJSONArray("choices")
                        if (choices != null && choices.length() > 0) {
                            val c = choices.getJSONObject(0)
                            val delta = c.optJSONObject("delta")
                            if (delta != null) {
                                val rd = optStr(delta, "reasoning_content")
                                val cd = optStr(delta, "content")
                                val tcs = delta.optJSONArray("tool_calls")
                                val hasToken = rd.isNotEmpty() || cd.isNotEmpty() ||
                                    (tcs != null && tcs.length() > 0)
                                // 首 token 计时必须落在第一个真实 token 上：
                                // 首个 chunk 常常只有 role、没有内容，不能当成首 token。
                                if (hasToken && ttft < 0) {
                                    val now = System.currentTimeMillis()
                                    ttft = now - start
                                    firstTokAt = now
                                    lastTokAt = now
                                    handlers.onFirstToken()
                                } else if (hasToken) {
                                    lastTokAt = System.currentTimeMillis()
                                }
                                if (rd.isNotEmpty()) { reasoning.append(rd); handlers.onReasoningDelta(rd) }
                                if (cd.isNotEmpty()) { text.append(cd); handlers.onTextDelta(cd) }
                                if (tcs != null) {
                                    for (i in 0 until tcs.length()) {
                                        val tc = tcs.getJSONObject(i)
                                        val idx = tc.optInt("index", 0)
                                        val fn = tc.optJSONObject("function")
                                        val prev = acc.getOrPut(idx) { Triple(
                                            optStr(tc, "id").ifEmpty { "call_$idx" },
                                            fn?.let { optStr(it, "name") } ?: "",
                                            StringBuilder()
                                        ) }
                                        if (optStr(tc, "id").isNotEmpty()) {
                                            acc[idx] = Triple(optStr(tc, "id"), prev.second, prev.third)
                                        }
                                        if (fn != null && optStr(fn, "name").isNotEmpty()) {
                                            acc[idx] = Triple(prev.first, optStr(fn, "name"), prev.third)
                                        }
                                        val ad = fn?.let { optStr(it, "arguments") } ?: ""
                                        if (ad.isNotEmpty()) prev.third.append(ad)
                                    }
                                }
                            }
                            val fr = optStr(c, "finish_reason")
                            if (fr == "length") finish = "length"
                            if (fr == "tool_calls") finish = "tool_calls"
                        }
                        if (chunk.has("usage") && !chunk.isNull("usage")) {
                            usage = usageFromJson(chunk.getJSONObject("usage"))
                        }
                    }
                }
            }
        } catch (e: java.io.IOException) {
            throw LlmException("TRANSPORT", "网络错误: ${e.message}")
        } finally {
            conn.disconnect()
        }
        if (ttft < 0) ttft = System.currentTimeMillis() - start

        val calls = acc.entries.sortedBy { it.key }.map { (idx, t) ->
            LlmToolCall(t.first.ifEmpty { "call_$idx" }, t.second, t.third.toString())
        }
        if (finish == "stop" && calls.isNotEmpty()) finish = "tool_calls"
        LlmResponse(
            text = text.toString(),
            reasoning = reasoning.toString(),
            toolCalls = calls,
            usage = usage,
            finishReason = finish,
            ttftMs = ttft,
            totalMs = System.currentTimeMillis() - start,
            generationMs = if (firstTokAt > 0) (lastTokAt - firstTokAt).coerceAtLeast(0) else 0,
        )
    }

    /** 带指数退避重试的调用（RATE_LIMIT/SERVER/TIMEOUT/TRANSPORT/EMPTY_RESPONSE 可重试）。 */
    suspend fun streamWithRetry(
        messages: List<LlmMessage>,
        tools: List<JSONObject>? = null,
        isActive: suspend () -> Boolean = { true },
        handlers: Handlers = Handlers(),
        onRetry: (attempt: Int, code: String, waitMs: Long) -> Unit = { _, _, _ -> },
    ): LlmResponse {
        var attempt = 0
        var delay = AgentConfig.retryInitialMs
        while (true) {
            handlers.onAttemptStart()
            try {
                val r = stream(messages, tools, isActive, handlers)
                if (r.finishReason != "length" || r.text.isNotEmpty() || r.toolCalls.isNotEmpty()) return r
                throw LlmException("EMPTY_RESPONSE", "空响应")
            } catch (e: LlmException) {
                attempt++
                if (!e.retryable() || attempt > AgentConfig.maxRetries || !isActive()) throw e
                val wait = e.retryAfterMs?.coerceAtMost(AgentConfig.retryMaxMs)
                    ?: delay.coerceAtMost(AgentConfig.retryMaxMs)
                onRetry(attempt, e.code, wait)
                kotlinx.coroutines.delay(wait)
                delay = (delay * 2).coerceAtMost(AgentConfig.retryMaxMs)
            }
        }
    }

    /** 非流式简单调用（标题生成/压缩摘要等辅助用途），复用同一端点。 */
    suspend fun complete(
        system: String,
        user: String,
        maxTokens: Int = 512,
        isActive: suspend () -> Boolean = { true },
    ): String {
        val r = streamWithRetry(
            messages = listOf(
                LlmMessage("system", system),
                LlmMessage("user", user),
            ),
            tools = null,
            isActive = isActive,
            handlers = Handlers(),
        )
        return r.text.trim()
    }

    /* ---- helpers ---- */

    private fun baseUrl(): String = AgentConfig.baseUrl.trimEnd('/')

    private fun messagesToJson(messages: List<LlmMessage>): JSONArray {
        val arr = JSONArray()
        for (m in messages) {
            val o = JSONObject().put("role", m.role)
            when {
                m.images != null && m.role == "user" -> {
                    val parts = JSONArray()
                    if (!m.content.isNullOrEmpty()) parts.put(JSONObject().put("type", "text").put("text", m.content))
                    for (img in m.images) {
                        parts.put(JSONObject().put("type", "image_url")
                            .put("image_url", JSONObject().put("url", img.dataUri())))
                    }
                    o.put("content", parts)
                }
                m.role == "assistant" && m.toolCalls != null -> {
                    if (m.content != null) o.put("content", m.content) else o.put("content", JSONObject.NULL)
                    val tcs = JSONArray()
                    for (tc in m.toolCalls) {
                        tcs.put(JSONObject()
                            .put("id", tc.id)
                            .put("type", "function")
                            .put("function", JSONObject().put("name", tc.name).put("arguments", tc.arguments)))
                    }
                    o.put("tool_calls", tcs)
                }
                else -> o.put("content", m.content ?: "")
            }
            if (m.toolCallId != null) o.put("tool_call_id", m.toolCallId)
            arr.put(o)
        }
        return arr
    }

    private fun usageFromJson(u: JSONObject): LlmUsage {
        val prompt = u.optInt("prompt_tokens", 0)
        val details = u.optJSONObject("prompt_tokens_details")
        val cached = details?.optInt("cached_tokens", 0)
            ?: u.optInt("prompt_cache_hit_tokens", 0)
        val completion = u.optInt("completion_tokens", 0)
        val compDetails = u.optJSONObject("completion_tokens_details")
        val reasoning = compDetails?.optInt("reasoning_tokens", 0)
            ?: u.optInt("reasoning_tokens", 0)
        return LlmUsage(
            inputTokens = (prompt - cached).coerceAtLeast(0),
            outputTokens = completion,
            cacheReadTokens = cached,
            cacheWriteTokens = 0,
            totalTokens = prompt + completion,
            reasoningTokens = reasoning.coerceIn(0, completion),
        )
    }

    private fun classify(status: Int, body: String): LlmException {
        val msg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message") ?: body.take(300)
        }.getOrDefault(body.take(300))
        val code = when {
            status == 401 || status == 403 -> "AUTH"
            status == 402 -> "QUOTA"
            status == 429 -> "RATE_LIMIT"
            status == 400 && msg.contains("context", ignoreCase = true) -> "CONTEXT_WINDOW_EXCEEDED"
            status == 400 || status == 413 -> "INVALID_REQUEST"
            status in 500..599 -> "SERVER"
            else -> "HTTP_$status"
        }
        return LlmException(code, "[$code] $msg", status = status)
    }

    companion object {
        /** URL 编码工具（web 工具用）。 */
        fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8")
    }
}
