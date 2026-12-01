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

package cxyra.agent.mcp

import android.content.Context
import cxyra.agent.agent.AgentConfig
import cxyra.agent.agent.TermuxEnv
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/* ══════════════════════════ 数据 ══════════════════════════ */

data class McpTool(val name: String, val description: String, val schema: JSONObject?)

/** connected | connecting | needs-auth | error | disabled */
data class McpServerState(
    val name: String,
    val transport: String,
    val target: String,
    val status: String = "connecting",
    val tools: List<McpTool> = emptyList(),
    val latencyMs: Long? = null,
    val error: String? = null,
)

open class McpError(message: String) : Exception(message)
class McpAuthRequired(message: String) : McpError(message)

private val JSON_TYPE = "application/json".toMediaType()

/* ══════════════════════════ 传输层 ══════════════════════════ */

private interface McpSession {
    suspend fun request(method: String, params: JSONObject, timeoutMs: Long = 25_000): JSONObject
    fun close()
}

/** stdio：用内置终端（Termux 环境）起子进程，按行收发 JSON-RPC。 */
private class StdioSession(
    private val spec: McpServerSpec,
    private val ctx: Context,
) : McpSession {

    private var proc: Process? = null
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JSONObject>>()
    private val seq = AtomicLong(1L)
    private val writeLock = Any()
    @Volatile private var stderrTail = ""
    @Volatile private var started = false
    @Volatile private var exited = false

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    fun start() {
        if (started) return
        synchronized(writeLock) {
            if (started || exited) return
            val prefix = TermuxEnv.prefixDir(ctx).absolutePath
            val bash = File(prefix, "bin/bash")
            val shell = if (bash.exists()) bash.absolutePath else "/system/bin/sh"
            val cmd = buildString {
                append("exec ").append(quote(spec.command))
                spec.args.forEach { append(' ').append(quote(it)) }
            }
            val isBash = shell.endsWith("/bash")
            val pb = if (isBash) ProcessBuilder(shell, "--norc", "-c", cmd) else ProcessBuilder(shell, "-c", cmd)
            pb.directory(TermuxEnv.homeDir(ctx))
            val env = pb.environment()
            TermuxEnv.shellEnv().forEach { line ->
                val i = line.indexOf('=')
                if (i > 0) env[line.substring(0, i)] = line.substring(i + 1)
            }
            env.putAll(spec.env)
            pb.redirectErrorStream(false)
            val p = try {
                pb.start()
            } catch (e: Exception) {
                exited = true
                throw McpError("无法启动进程：${e.message}")
            }
            proc = p
            started = true
            Thread({ readLoop(p) }, "mcp-out-${spec.name}").apply { isDaemon = true; start() }
            Thread({ errLoop(p) }, "mcp-err-${spec.name}").apply { isDaemon = true; start() }
        }
    }

    private fun readLoop(p: Process) {
        val reader = p.inputStream.bufferedReader()
        try {
            while (true) {
                val line = reader.readLine() ?: break
                val t = line.trim()
                if (t.isEmpty() || !t.startsWith("{")) continue
                val o = runCatching { JSONObject(t) }.getOrNull() ?: continue
                val id = o.opt("id")
                if (id != null && id != JSONObject.NULL && o.has("method")) {
                    // 服务端反向请求（roots/list、ping 等）：回空结果，避免对端一直等
                    respond(id, o.optString("method"))
                    continue
                }
                if (id == null || id == JSONObject.NULL) continue
                val key = when (id) {
                    is Number -> id.toLong()
                    is String -> id.toLongOrNull() ?: continue
                    else -> continue
                }
                val d = pending.remove(key) ?: continue
                if (o.has("error")) {
                    d.completeExceptionally(McpError(o.optJSONObject("error")?.optString("message") ?: "JSON-RPC 错误"))
                } else {
                    d.complete(o.optJSONObject("result") ?: JSONObject())
                }
            }
        } catch (_: Throwable) {
        } finally {
            exited = true
            val msg = "进程已退出" + tail()
            pending.values.forEach { it.completeExceptionally(McpError(msg)) }
            pending.clear()
        }
    }

    private fun errLoop(p: Process) {
        try {
            p.errorStream.bufferedReader().forEachLine { line ->
                stderrTail = (stderrTail + line + "\n").takeLast(3000)
            }
        } catch (_: Throwable) {
        }
    }

    private fun tail(): String = stderrTail.trim().takeLast(600).let { if (it.isEmpty()) "" else "：\n$it" }

    private fun write(o: JSONObject) {
        val p = proc ?: throw McpError("进程未启动")
        synchronized(writeLock) {
            try {
                p.outputStream.write((o.toString() + "\n").toByteArray())
                p.outputStream.flush()
            } catch (e: Exception) {
                throw McpError("写入失败：${e.message}${tail()}")
            }
        }
    }

    private fun respond(id: Any, method: String) {
        val result = when (method) {
            "ping" -> JSONObject()
            "roots/list" -> JSONObject().put("roots", JSONArray())
            else -> JSONObject()
        }
        runCatching {
            write(JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result))
        }
    }

    override suspend fun request(method: String, params: JSONObject, timeoutMs: Long): JSONObject {
        start()
        val id = seq.getAndIncrement()
        val d = CompletableDeferred<JSONObject>()
        pending[id] = d
        val payload = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method)
        if (params.length() > 0) payload.put("params", params)
        write(payload)
        val r = withTimeoutOrNull(timeoutMs) { d.await() }
        pending.remove(id)
        if (r == null) {
            throw McpError(
                if (exited || proc?.isAlive == false) "进程已退出${tail()}"
                else "响应超时（$method，${timeoutMs / 1000}s）${tail()}"
            )
        }
        return r
    }

    override fun close() {
        exited = true
        started = false
        runCatching { proc?.destroy() }
        proc = null
        pending.values.forEach { it.completeExceptionally(McpError("已断开")) }
        pending.clear()
    }
}

/** Streamable HTTP：POST JSON-RPC，响应可能是 JSON 也可能是 SSE 流。 */
private class HttpSession(private val spec: McpServerSpec) : McpSession {
    @Volatile private var sessionId: String? = null
    private val seq = AtomicLong(1L)

    override suspend fun request(method: String, params: JSONObject, timeoutMs: Long): JSONObject =
        withContext(Dispatchers.IO) {
            val isNotification = method.startsWith("notifications/")
            val body = JSONObject().put("jsonrpc", "2.0")
            if (!isNotification) body.put("id", seq.getAndIncrement())
            body.put("method", method)
            if (params.length() > 0) body.put("params", params)

            val rb = Request.Builder()
                .url(spec.url)
                .post(body.toString().toRequestBody(JSON_TYPE))
                .header("Accept", "application/json, text/event-stream")
            spec.headers.forEach { (k, v) -> rb.header(k, v) }
            sessionId?.let { rb.header("Mcp-Session-Id", it) }
            McpClient.httpClient(timeoutMs).newCall(rb.build()).execute().use { resp ->
                resp.header("Mcp-Session-Id")?.let { sessionId = it }
                if (resp.code == 401 || resp.code == 403) {
                    throw McpAuthRequired("服务器要求登录（HTTP ${resp.code}）")
                }
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw McpError("HTTP ${resp.code}${if (text.isNotBlank()) "：" + text.take(300) else ""}")
                }
                if (text.isBlank()) return@withContext JSONObject()
                val contentType = resp.header("Content-Type").orEmpty()
                val jsonText = if (contentType.contains("event-stream") || text.trimStart().startsWith("event:") || text.contains("\ndata:")) {
                    sseLastJson(text)
                } else text
                parseRpc(jsonText, method)
            }
        }

    override fun close() {}
}

/** 旧版 SSE：GET 建流拿 message endpoint，POST 请求，响应从流里回来。 */
private class SseSession(private val spec: McpServerSpec) : McpSession {
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JSONObject>>()
    private val seq = AtomicLong(1L)
    @Volatile private var postUrl: String? = null
    @Volatile private var failure: String? = null
    private var call: Call? = null
    @Volatile private var started = false

    private fun start() {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            Thread({ streamLoop() }, "mcp-sse-${spec.name}").apply { isDaemon = true; start() }
        }
    }

    private fun streamLoop() {
        try {
            val rb = Request.Builder().url(spec.url).get().header("Accept", "text/event-stream")
            spec.headers.forEach { (k, v) -> rb.header(k, v) }
            val c = McpClient.httpClient(0).newCall(rb.build())
            call = c
            c.execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    failure = "auth:服务器要求登录（HTTP ${resp.code}）"
                    return
                }
                if (!resp.isSuccessful) {
                    failure = "HTTP ${resp.code}"
                    return
                }
                val src = resp.body?.source() ?: run { failure = "空响应"; return }
                var event = ""
                val data = StringBuilder()
                while (true) {
                    val line = src.readUtf8Line() ?: break
                    when {
                        line.isEmpty() -> {
                            onEvent(event, data.toString())
                            event = ""
                            data.clear()
                        }
                        line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                        line.startsWith("data:") -> data.append(line.removePrefix("data:").trim())
                    }
                }
            }
        } catch (e: Throwable) {
            if (failure == null) failure = e.message ?: "连接中断"
        } finally {
            val msg = failure ?: "连接已关闭"
            pending.values.forEach { it.completeExceptionally(McpError(msg)) }
            pending.clear()
        }
    }

    private fun onEvent(event: String, data: String) {
        if (data.isBlank()) return
        if (event == "endpoint") {
            postUrl = runCatching { URI(spec.url).resolve(data).toString() }.getOrDefault(data)
            return
        }
        if (event.isNotEmpty() && event != "message") return
        val o = runCatching { JSONObject(data) }.getOrNull() ?: return
        val id = o.opt("id") ?: return
        val key = when (id) {
            is Number -> id.toLong()
            is String -> id.toLongOrNull() ?: return
            else -> return
        }
        val d = pending.remove(key) ?: return
        if (o.has("error")) d.completeExceptionally(McpError(o.optJSONObject("error")?.optString("message") ?: "JSON-RPC 错误"))
        else d.complete(o.optJSONObject("result") ?: JSONObject())
    }

    override suspend fun request(method: String, params: JSONObject, timeoutMs: Long): JSONObject {
        start()
        // 等 endpoint
        val readyDeadline = System.currentTimeMillis() + 15_000
        while (postUrl == null && failure == null && System.currentTimeMillis() < readyDeadline) {
            kotlinx.coroutines.delay(60)
        }
        failure?.let {
            throw if (it.startsWith("auth:")) McpAuthRequired(it.removePrefix("auth:")) else McpError(it)
        }
        val target = postUrl ?: throw McpError("SSE 未返回 endpoint（15s）")
        val isNotification = method.startsWith("notifications/")
        val body = JSONObject().put("jsonrpc", "2.0")
        if (!isNotification) body.put("id", seq.getAndIncrement())
        body.put("method", method)
        if (params.length() > 0) body.put("params", params)

        val d = if (!isNotification) CompletableDeferred<JSONObject>().also { pending[(body.opt("id") as Number).toLong()] = it } else null
        withContext(Dispatchers.IO) {
            val rb = Request.Builder().url(target).post(body.toString().toRequestBody(JSON_TYPE))
                .header("Accept", "application/json")
            spec.headers.forEach { (k, v) -> rb.header(k, v) }
            McpClient.httpClient(30_000).newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw McpError("HTTP ${resp.code}（POST $target）")
                }
            }
        }
        if (d == null) return JSONObject()
        val r = withTimeoutOrNull(timeoutMs) { d.await() }
        pending.remove((body.opt("id") as Number).toLong())
        return r ?: throw McpError("响应超时（$method）")
    }

    override fun close() {
        runCatching { call?.cancel() }
        pending.values.forEach { it.completeExceptionally(McpError("已断开")) }
        pending.clear()
    }
}

private fun parseRpc(text: String, method: String): JSONObject {
    val o = runCatching { JSONObject(text) }.getOrNull()
        ?: throw McpError("响应不是 JSON（$method）：${text.take(200)}")
    if (o.has("error")) {
        val e = o.optJSONObject("error")
        throw McpError(e?.optString("message") ?: "JSON-RPC 错误")
    }
    return o.optJSONObject("result") ?: JSONObject()
}

private fun sseLastJson(body: String): String {
    val datas = body.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("data:") }
        .map { it.removePrefix("data:").trim() }
        .filter { it.startsWith("{") }
        .toList()
    return datas.lastOrNull() ?: body
}

/* ══════════════════════════ 管理器 ══════════════════════════ */

object McpClient {

    private val sessions = ConcurrentHashMap<String, McpSession>()
    private val states = ConcurrentHashMap<String, McpServerState>()
    private val mutexes = ConcurrentHashMap<String, Mutex>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var appCtx: Context? = null
    @Volatile private var booted = false
    @Volatile var specs: List<McpServerSpec> = emptyList()
        private set

    private var fast: OkHttpClient? = null
    private var slow: OkHttpClient? = null

    fun httpClient(timeoutMs: Long): OkHttpClient {
        if (timeoutMs <= 0) return slow ?: buildClient(0).also { slow = it }
        return if (timeoutMs <= 60_000) {
            fast ?: buildClient(60_000).also { fast = it }
        } else {
            slow ?: buildClient(0).also { slow = it }
        }
    }

    private fun buildClient(readMs: Long) = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(if (readMs <= 0) 0 else readMs, TimeUnit.MILLISECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun ctx(): Context? = appCtx

    /** 应用启动时调用：读配置并连接所有启用的服务器（后台）。 */
    fun boot(ctx: Context) {
        appCtx = ctx.applicationContext
        if (booted) return
        booted = true
        specs = McpStore.load(ctx)
        if (specs.isEmpty()) return
        scope.launch {
            specs.filter { it.enabled }.forEach { connect(it) }
        }
    }

    fun reload(ctx: Context) {
        specs = McpStore.load(ctx)
    }

    fun stateOf(name: String): McpServerState? = states[name]

    fun snapshot(): List<McpServerState> = specs.map { spec ->
        states[spec.name] ?: McpServerState(spec.name, spec.transport, spec.target, if (spec.enabled) "idle" else "disabled")
    }

    fun save(ctx: Context, list: List<McpServerSpec>) {
        specs = list
        McpStore.save(ctx, list)
    }

    suspend fun connect(spec: McpServerSpec): McpServerState {
        val mutex = mutexes.getOrPut(spec.name) { Mutex() }
        return mutex.withLock {
            disconnectLocked(spec.name)
            if (!spec.enabled) {
                return@withLock McpServerState(spec.name, spec.transport, spec.target, "disabled")
                    .also { states[spec.name] = it }
            }
            states[spec.name] = McpServerState(spec.name, spec.transport, spec.target, "connecting")
            val started = System.currentTimeMillis()
            try {
                val ctx = appCtx ?: throw McpError("应用上下文未初始化")
                val session: McpSession = when (spec.transport) {
                    "stdio" -> {
                        if (spec.command.isBlank()) throw McpError("未填写启动命令")
                        StdioSession(spec, ctx)
                    }
                    "sse" -> SseSession(spec)
                    else -> {
                        if (spec.url.isBlank()) throw McpError("未填写端点 URL")
                        HttpSession(spec)
                    }
                }
                try {
                    session.request(
                        "initialize",
                        JSONObject()
                            .put("protocolVersion", "2024-11-05")
                            .put("capabilities", JSONObject())
                            .put("clientInfo", JSONObject().put("name", "Cxyra").put("version", "1.0")),
                        90_000,
                    )
                    runCatching { session.request("notifications/initialized", JSONObject(), 8_000) }
                    val list = session.request("tools/list", JSONObject(), 60_000)
                    val tools = list.optJSONArray("tools")?.let { arr ->
                        (0 until arr.length()).mapNotNull { i ->
                            val t = arr.optJSONObject(i) ?: return@mapNotNull null
                            McpTool(
                                name = t.optString("name"),
                                description = t.optString("description", ""),
                                schema = t.optJSONObject("inputSchema"),
                            )
                        }
                    } ?: emptyList()
                    sessions[spec.name] = session
                    android.util.Log.d("CxyraMcp", "connected ${spec.name} tools=${tools.size} ${System.currentTimeMillis() - started}ms")
                    McpServerState(
                        spec.name, spec.transport, spec.target, "connected", tools,
                        latencyMs = System.currentTimeMillis() - started,
                    ).also { states[spec.name] = it }
                } catch (e: Throwable) {
                    runCatching { session.close() }
                    throw e
                }
            } catch (e: McpAuthRequired) {
                McpServerState(spec.name, spec.transport, spec.target, "needs-auth", error = e.message)
                    .also { states[spec.name] = it }
            } catch (e: Throwable) {
                android.util.Log.w("CxyraMcp", "connect failed ${spec.name}: ${e.message}")
                McpServerState(
                    spec.name, spec.transport, spec.target, "error",
                    error = humanError(e),
                ).also { states[spec.name] = it }
            }
        }
    }

    private fun humanError(e: Throwable): String {
        val raw = e.message ?: e.javaClass.simpleName
        return when {
            raw.contains("Cannot run program") || raw.contains("No such file") ->
                "启动失败：找不到命令。确认内置终端已装好（npx/node 需 apt 安装）。"
            raw.contains("ENOENT") -> "启动失败：找不到命令或脚本（ENOENT）。"
            raw.contains("401") || raw.contains("403") -> "服务器拒绝访问（$raw）。请检查 headers / token 是否有效。"
            raw.contains("timeout", true) -> "连接超时：$raw"
            else -> raw
        }
    }

    private suspend fun ensureSession(name: String): McpSession? {
        val spec = specs.firstOrNull { it.name == name } ?: return null
        sessions[name]?.let { return it }
        val st = connect(spec)
        return if (st.status == "connected") sessions[name] else null
    }

    suspend fun callTool(server: String, tool: String, args: JSONObject): String {
        val session = ensureSession(server) ?: throw McpError(stateOf(server)?.error ?: "服务器未连接：$server")
        val res = session.request(
            "tools/call",
            JSONObject().put("name", tool).put("arguments", args),
            180_000,
        )
        val text = formatContent(res)
        if (res.optBoolean("isError", false)) throw McpError(text.ifBlank { "工具返回错误" })
        return text
    }

    private fun formatContent(res: JSONObject): String {
        val content = res.optJSONArray("content")
        if (content != null && content.length() > 0) {
            val parts = (0 until content.length()).mapNotNull { i ->
                val c = content.optJSONObject(i) ?: return@mapNotNull null
                when (c.optString("type")) {
                    "text" -> c.optString("text")
                    "image" -> "[图片 ${c.optString("mimeType", "image")}]"
                    "audio" -> "[音频 ${c.optString("mimeType", "audio")}]"
                    "resource" -> c.optJSONObject("resource")?.optString("text")
                        ?: c.optJSONObject("resource")?.optString("uri")?.let { "[resource $it]" }
                    else -> c.toString().take(500)
                }
            }.filter { !it.isNullOrBlank() }
            if (parts.isNotEmpty()) return parts.joinToString("\n")
        }
        return res.optJSONObject("structuredContent")?.toString(2) ?: res.toString()
    }

    fun disconnect(name: String) {
        mutexes.getOrPut(name) { Mutex() }
        disconnectLocked(name)
    }

    private fun disconnectLocked(name: String) {
        sessions.remove(name)?.let { runCatching { it.close() } }
    }

    fun disconnectAll() {
        sessions.keys.toList().forEach { disconnect(it) }
    }

    /** 已连接服务器暴露给 Agent 的工具（扁平化 + 命名空间）。 */
    private var lastBoundCount = -1

    fun boundTools(): List<McpBoundTool> {
        val out = mutableListOf<McpBoundTool>()
        for (spec in specs) {
            val st = states[spec.name] ?: continue
            if (st.status != "connected") continue
            st.tools.forEach { t ->
                out += McpBoundTool(mcpFullName(spec.name, t.name), spec.name, t)
            }
        }
        if (out.size != lastBoundCount) {
            lastBoundCount = out.size
            android.util.Log.d("CxyraMcp", "tools exposed to agent = ${out.size}: " + out.joinToString(",") { it.fullName })
        }
        return out
    }

    fun boundTool(fullName: String): McpBoundTool? = boundTools().firstOrNull { it.fullName == fullName }

    /**
     * 系统提示词里的 MCP 段落：明确告诉模型「这些服务器已连接、工具名长这样」，
     * 否则模型只看到一堆陌生函数名，容易回答“我没有这个能力”。
     */
    fun promptBlock(): String {
        val connected = specs.mapNotNull { sp -> states[sp.name]?.takeIf { it.status == "connected" } }
        if (connected.isEmpty()) {
            val configured = specs.count { it.enabled }
            return if (configured == 0) "" else
                "\n## MCP\n已配置 $configured 个 MCP 服务器，但当前没有一个连接成功（在设置→MCP 服务器里可看到失败原因并重试）。" +
                    "用户要求外部能力时，先说明服务器未连接，不要假装调用不存在的工具。\n"
        }
        return buildString {
            appendLine()
            appendLine("## MCP servers (external tools)")
            appendLine("以下 MCP 服务器已连接，它们的工具已经作为函数提供给你（命名规则 mcp__服务器__工具）：")
            connected.forEach { st ->
                append("- ${st.name}（${st.transport}）：")
                appendLine(st.tools.joinToString("、") { mcpFullName(st.name, it.name) })
            }
            appendLine("用户的需求涉及这些服务（文件、数据库、搜索、第三方系统等）时，直接调用上述工具；不要回答“我没有这个工具”。")
        }
    }
}
