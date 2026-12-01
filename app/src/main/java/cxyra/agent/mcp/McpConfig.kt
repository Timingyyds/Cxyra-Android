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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * MCP 服务器配置。
 *
 * 存储格式与 mcp-hub / Claude Desktop / Cursor 的 `mcpServers` 完全一致，可直接互相粘贴：
 * {
 *   "mcpServers": {
 *     "files":  { "command": "npx", "args": ["-y","@modelcontextprotocol/server-filesystem","/sdcard"], "env": {"K":"V"} },
 *     "remote": { "url": "https://example.com/mcp", "headers": {"Authorization":"Bearer x"} },
 *     "legacy": { "type": "sse", "url": "https://example.com/sse" }
 *   }
 * }
 *
 * 扩展字段（本应用写入，其他客户端会忽略）：`enabled`（默认 true）。
 */
data class McpServerSpec(
    val name: String,
    /** stdio | http | sse */
    val transport: String = "stdio",
    val command: String = "",
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    val enabled: Boolean = true,
) {
    /** 界面副标题：stdio 显示命令行，远程显示 URL。 */
    val target: String
        get() = if (transport == "stdio") {
            (listOf(command) + args).joinToString(" ").trim().ifBlank { "(未设置命令)" }
        } else url.ifBlank { "(未设置 URL)" }

    fun toEntry(): JSONObject {
        val o = JSONObject()
        if (transport == "stdio") {
            o.put("command", command)
            o.put("args", JSONArray(args))
            if (env.isNotEmpty()) {
                val e = JSONObject(); env.forEach { (k, v) -> e.put(k, v) }; o.put("env", e)
            }
        } else {
            o.put("type", transport)
            o.put("url", url)
            if (headers.isNotEmpty()) {
                val h = JSONObject(); headers.forEach { (k, v) -> h.put(k, v) }; o.put("headers", h)
            }
        }
        o.put("enabled", enabled)
        return o
    }

    companion object {
        fun fromEntry(name: String, o: JSONObject): McpServerSpec {
            val declared = o.optString("type", "").lowercase()
            val command = o.optString("command", "").ifBlank { o.optString("endpoint", "").takeIf { declared == "stdio" } ?: "" }
            val url = o.optString("url", "").ifBlank { o.optString("endpoint", "").takeIf { declared != "stdio" } ?: "" }
            val transport = when {
                command.isNotBlank() && declared != "sse" && declared != "http" && declared != "streamable-http" -> "stdio"
                declared == "sse" -> "sse"
                declared == "http" || declared == "streamable-http" -> "http"
                command.isNotBlank() -> "stdio"
                o.optString("endpoint", "").isEmpty() && url.isNotEmpty() -> "http"
                else -> "http"
            }
            return McpServerSpec(
                name = name,
                transport = transport,
                command = command,
                args = o.optJSONArray("args")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
                env = o.optJSONObject("env")?.let { e -> e.keys().asSequence().associateWith { e.optString(it) } } ?: emptyMap(),
                url = url,
                headers = o.optJSONObject("headers")?.let { h -> h.keys().asSequence().associateWith { h.optString(it) } } ?: emptyMap(),
                enabled = o.optBoolean("enabled", true),
            )
        }
    }
}

object McpStore {
    private const val PREFS = "cxyra_agent"
    private const val KEY = "mcpServersJson"
    private const val LEGACY_KEY = "mcpServers"

    fun configFile(ctx: Context): File = File(File(ctx.filesDir, "mcp"), "servers.json")

    fun load(ctx: Context): List<McpServerSpec> {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = p.getString(KEY, "")
        if (!raw.isNullOrBlank()) {
            return runCatching { parseServersJson(raw) }.getOrDefault(emptyList())
        }
        // 旧版（数组 + id/endpoint）迁移
        val legacy = p.getString(LEGACY_KEY, "")
        if (!legacy.isNullOrBlank()) {
            val migrated = runCatching {
                val arr = JSONArray(legacy)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    McpServerSpec(
                        name = o.optString("name").ifBlank { o.optString("id") },
                        transport = if (o.optString("transport") == "stdio") "stdio" else "http",
                        command = if (o.optString("transport") == "stdio") o.optString("endpoint") else "",
                        url = if (o.optString("transport") == "stdio") "" else o.optString("endpoint"),
                        enabled = o.optBoolean("enabled", true),
                    )
                }
            }.getOrDefault(emptyList())
            if (migrated.isNotEmpty()) {
                save(ctx, migrated)
                return migrated
            }
            // 旧键存在但为空：继续尝试文件配置
        }
        // 也读一次文件（便于 adb 推送配置）
        val f = configFile(ctx)
        if (f.exists()) {
            return runCatching { parseServersJson(f.readText()) }.getOrDefault(emptyList())
        }
        return emptyList()
    }

    fun save(ctx: Context, list: List<McpServerSpec>) {
        val json = toServersJson(list)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, json).remove(LEGACY_KEY).apply()
        runCatching {
            val f = configFile(ctx)
            f.parentFile?.mkdirs()
            f.writeText(json)
        }
    }

    fun toServersJson(list: List<McpServerSpec>): String {
        val servers = JSONObject()
        list.forEach { servers.put(it.name, it.toEntry()) }
        return JSONObject().put("mcpServers", servers).toString(2)
    }

    /** 解析；兼容带/不带 mcpServers 外壳、以及单个服务器对象。 */
    fun parseServersJson(text: String): List<McpServerSpec> {
        val trimmed = text.trim()
        require(trimmed.startsWith("{")) { "JSON 必须以 { 开头" }
        val root = JSONObject(trimmed)
        val servers = root.optJSONObject("mcpServers") ?: root.optJSONObject("servers") ?: root
        val isEntry = servers.has("command") || servers.has("url")
        if (isEntry) {
            val name = root.optString("name", "mcp-server")
            return listOf(McpServerSpec.fromEntry(name, servers))
        }
        return servers.keys().asSequence().mapNotNull { k ->
            servers.optJSONObject(k)?.let { McpServerSpec.fromEntry(k, it) }
        }.toList()
    }
}

/* ───────────── 工具命名：mcp__<server>__<tool>（OpenAI 限制 64 字符） ───────────── */

private fun sanitize(raw: String): String =
    raw.map { c -> if (c.isLetterOrDigit() || c == '_' || c == '-') c else '_' }.joinToString("")

fun mcpFullName(server: String, tool: String): String {
    val s = sanitize(server)
    val t = sanitize(tool)
    val base = "mcp__" + s + "__"
    val room = 64 - base.length
    return base + if (t.length <= room) t else t.take(room.coerceAtLeast(1))
}

data class McpBoundTool(
    val fullName: String,
    val server: String,
    val tool: McpTool,
)
