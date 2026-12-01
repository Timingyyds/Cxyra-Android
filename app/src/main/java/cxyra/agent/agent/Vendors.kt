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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 模型厂商目录。
 * 图标来源：
 *  - "asset:<id>" = 官网抓取的真实品牌 logo（assets/vendor/<id>.png）
 *  - "vec:<名>"   = 灵犀源码自带品牌矢量
 *  - "lingxi:<名>"= 灵犀线性图标（官网反爬抓不到时兜底）
 * 每个厂商只需填一个 API Key 即可调取模型；支持 GET /models 拉取厂商真实模型列表。
 */
data class Vendor(
    val id: String,
    val name: String,
    val sub: String,
    val icon: String,
    val baseUrl: String,
    val defaultModels: List<String>,
    val needsKey: Boolean = true,
    val contextWindow: Int = 128_000,   // 该厂商默认上下文窗口（token）
)

object Vendors {
    val all = listOf(
        /* ---- 国产 ---- */
        Vendor("deepseek", "深度求索", "通用 · 强推理 · 快速", "asset:deepseek",
            "https://api.deepseek.com/v1", listOf("deepseek-chat", "deepseek-reasoner"), contextWindow = 128_000),
        Vendor("hunyuan", "腾讯混元", "Hunyuan 系列 · 官方 OpenAI 兼容", "asset:hunyuan",
            "https://api.hunyuan.cloud.tencent.com/v1",
            listOf("hunyuan-turbos", "hunyuan-large", "hunyuan-t1", "hunyuan-lite"), contextWindow = 128_000),
        Vendor("qwen", "通义千问", "Qwen 系列 · 阿里云百炼", "asset:qwen",
            "https://dashscope.aliyuncs.com/compatible-mode/v1",
            listOf("qwen-max", "qwen-plus", "qwen-turbo"), contextWindow = 128_000),
        Vendor("doubao", "豆包 · 火山方舟", "Doubao 系列", "asset:doubao",
            "https://ark.cn-beijing.volces.com/api/v3",
            listOf("doubao-1.5-pro-32k", "doubao-pro-128k"), contextWindow = 128_000),
        Vendor("ernie", "文心一言", "文心系列 · 百度千帆", "asset:ernie",
            "https://qianfan.baidubce.com/v2",
            listOf("ernie-4.5-turbo", "ernie-4.0-8k", "ernie-speed-128k"), contextWindow = 128_000),
        Vendor("moonshot", "月之暗面", "Kimi 系列", "asset:moonshot",
            "https://api.moonshot.cn/v1", listOf("moonshot-v1-8k", "moonshot-v1-32k", "moonshot-v1-128k", "kimi-k2"), contextWindow = 128_000),
        Vendor("zhipu", "智谱 AI", "GLM 系列", "asset:zhipu",
            "https://open.bigmodel.cn/api/paas/v4", listOf("glm-4-plus", "glm-4-air", "glm-4-flash"), contextWindow = 128_000),
        Vendor("minimax", "MiniMax", "MiniMax 系列", "asset:minimax",
            "https://api.minimax.chat/v1", listOf("MiniMax-Text-01", "abab6.5s-chat"), contextWindow = 128_000),
        Vendor("siliconflow", "硅基流动", "聚合推理平台", "asset:siliconflow",
            "https://api.siliconflow.cn/v1",
            listOf("deepseek-ai/DeepSeek-V3", "Qwen/Qwen2.5-72B-Instruct"), contextWindow = 64_000),
        /* ---- 海外 ---- */
        Vendor("openai", "OpenAI", "GPT 系列", "asset:openai",
            "https://api.openai.com/v1", listOf("gpt-4o", "gpt-4o-mini"), contextWindow = 128_000),
        Vendor("anthropic", "Anthropic", "Claude 系列（OpenAI 兼容层）", "vec:claude",
            "https://api.anthropic.com/v1", listOf("claude-sonnet-4-5", "claude-haiku-4-5"), contextWindow = 200_000),
        Vendor("google", "Google", "Gemini 系列", "vec:gemini",
            "https://generativelanguage.googleapis.com/v1beta/openai", listOf("gemini-2.0-flash"), contextWindow = 1_000_000),
        Vendor("xai", "xAI", "Grok 系列", "vec:grok",
            "https://api.x.ai/v1", listOf("grok-3", "grok-3-mini"), contextWindow = 131_072),
        Vendor("openrouter", "OpenRouter", "全球模型聚合", "asset:openrouter",
            "https://openrouter.ai/api/v1", listOf("openai/gpt-4o", "anthropic/claude-sonnet-4.5"), contextWindow = 128_000),
        Vendor("ollama", "本地模型", "Ollama · 无需 Key", "lingxi:squareterm",
            "http://127.0.0.1:11434/v1", listOf("qwen2.5"), needsKey = false, contextWindow = 8_192),
        Vendor("custom", "自定义", "任意 OpenAI 兼容端点", "lingxi:braces",
            "", emptyList(), contextWindow = 128_000),
    )

    fun byId(id: String): Vendor = all.firstOrNull { it.id == id } ?: all.first()

    /** 该厂商的模型列表：用缓存 / 默认表。 */
    fun modelsFor(id: String): List<String> = AgentConfig.modelsOf(id)

    /** 模型的展示名。 */
    fun labelFor(vendorId: String, modelId: String): String = modelId

    /**
     * 按模型推断上下文窗口，查询链：
     * 0) 厂商 /models 接口实测的 context_length
     * 1) LiteLLM 开源模型库（~4700 模型，assets/model_windows.json）
     * 2) 模型名 k/m 后缀（moonshot-v1-8k → 8192，xx-1m → 1000000）
     * 3) 关键字表
     * 4) 厂商默认
     */
    fun windowFor(v: Vendor, model: String): Int {
        val m = model.lowercase().trim()
        AgentConfig.apiWindowOf(v.id, model)?.let { if (it >= 1024) return it }
        AgentConfig.litellmLookup(m)?.let { if (it >= 1024) return it }
        Regex("(\\d{1,4})k(?=$|[^a-z0-9])").find(m)?.let { r ->
            val n = r.groupValues[1].toIntOrNull() ?: 0
            if (n in 1..2048) return n * 1024
        }
        Regex("(\\d{1,3})m(?=$|[^a-z0-9])").find(m)?.let { r ->
            val n = r.groupValues[1].toIntOrNull() ?: 0
            if (n in 1..10) return n * 1_000_000
        }
        if (m.contains("k2")) return 256_000
        if (m.contains("gemini")) return 1_000_000
        if (m.contains("claude")) return 200_000
        if (m.contains("text-01")) return 1_000_000
        if (m.contains("qwen-max")) return 32_768
        if (m.contains("qwen-plus")) return 131_072
        if (m.contains("qwen-turbo") || m.contains("qwen-long")) return 1_000_000
        if (m.contains("doubao-1.5-pro") || m.contains("hunyuan-turbo")) return 256_000
        if (v.id == "hunyuan" && m.contains("large")) return 256_000
        if (m.contains("deepseek") || m.contains("glm")) return 128_000
        return v.contextWindow
    }

    /** GET {base}/models：返回模型列表 + 各模型实测上下文窗口（API 提供 context_length 时）。 */
    suspend fun fetchVendorCatalog(baseUrl: String, apiKey: String): Pair<List<String>, Map<String, Int>> =
        withContext(Dispatchers.IO) {
            val base = baseUrl.trimEnd('/')
            if (base.isBlank()) throw IllegalArgumentException("未配置端点地址")
            val conn = (URL("$base/models").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText() ?: ""
                if (code !in 200..299) throw RuntimeException("HTTP $code · ${body.take(200)}")
                val root = JSONObject(body)
                val arr = root.optJSONArray("data") ?: root.optJSONArray("models")
                    ?: throw RuntimeException("响应中没有模型列表")
                val out = mutableListOf<String>()
                val windows = mutableMapOf<String, Int>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i)
                    val id = if (o != null)
                        (o.opt("id") ?: o.opt("name"))?.takeIf { it !== JSONObject.NULL }?.toString() ?: ""
                    else arr.optString(i)
                    if (id.isBlank() || out.contains(id)) continue
                    out += id
                    if (o != null) {
                        val w = o.optInt("context_length")
                            .takeIf { it > 0 }
                            ?: o.optInt("max_input_tokens").takeIf { it > 0 }
                            ?: o.optInt("max_tokens").takeIf { it > 1024 }
                            ?: o.optJSONObject("top_provider")?.optInt("context_length")?.takeIf { it > 0 }
                        if (w != null && w in 1024..10_000_000) windows[id.lowercase()] = w
                    }
                }
                out.sorted() to windows
            } finally {
                conn.disconnect()
            }
        }

    /** 兼容旧签名：只取模型列表。 */
    suspend fun fetchModelList(baseUrl: String, apiKey: String): List<String> =
        fetchVendorCatalog(baseUrl, apiKey).first
}
