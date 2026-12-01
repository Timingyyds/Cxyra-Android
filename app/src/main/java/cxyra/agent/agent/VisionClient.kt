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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 自定义视觉模型通道（OpenAI 兼容 `/chat/completions` + image_url）。
 *
 * 为什么需要它：主对话模型不一定吃图片（DeepSeek 系列就不支持），而本地 OCR
 * 只能"看见字"，看不懂画面内容。这里单独接一个视觉端点做识图，
 * 用户在设置里填了就用它，没填就走原来的本地 OCR。
 *
 * 默认端点是智谱 BigModel 的 `glm-4.6v-flash`：官方标注永久免费、token 不限量、
 * 国内可直连，作为识图兜底最省事。用户也可以换成任意兼容端点。
 */
object VisionClient {

    /**
     * 让视觉模型描述一张图片。
     *
     * @param prompt 想知道什么，默认让模型尽量完整地描述画面 + 读出文字
     * @return 模型回答；未配置 / 调用失败返回 null（调用方回落到本地 OCR）
     */
    suspend fun describe(
        ctx: Context,
        file: File,
        prompt: String = DEFAULT_PROMPT,
        maxTokens: Int = 1024,
    ): String? = withContext(Dispatchers.IO) {
        if (!AgentConfig.visionReady()) return@withContext null
        if (!file.isFile) return@withContext null

        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@withContext null
        /* 单张图别太大：视觉端点普遍有 ~5-20MB 上限，超过就放弃走本地 OCR */
        if (bytes.size > MAX_IMAGE_BYTES) return@withContext null
        val mime = when (file.extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)

        val body = JSONObject().apply {
            put("model", AgentConfig.visionModel)
            put("max_tokens", maxTokens)
            put("temperature", 0.2)
            put(
                "messages",
                JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "content",
                        JSONArray()
                            .put(JSONObject().put("type", "text").put("text", prompt))
                            .put(
                                JSONObject().put("type", "image_url")
                                    .put("image_url", JSONObject().put("url", "data:$mime;base64,$b64"))
                            )
                    )
                )
            )
        }

        val url = AgentConfig.visionBaseUrl.trimEnd('/') + "/chat/completions"
        val conn = runCatching {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = 90_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer ${AgentConfig.visionApiKey}")
            }
        }.getOrNull() ?: return@withContext null

        runCatching {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                lastError = "HTTP $code：${text.take(300)}"
                return@runCatching null
            }
            val o = JSONObject(text)
            val choice = o.optJSONArray("choices")?.optJSONObject(0) ?: return@runCatching null
            val msg = choice.optJSONObject("message") ?: return@runCatching null
            /* 有的端点把 content 返回成数组 [{type:text,text:...}] */
            val contentRaw = msg.opt("content")
            val out = when (contentRaw) {
                is String -> contentRaw
                is JSONArray -> buildString {
                    for (i in 0 until contentRaw.length()) {
                        val part = contentRaw.optJSONObject(i) ?: continue
                        val t = part.optString("text", "")
                        if (t.isNotBlank()) append(t)
                    }
                }
                else -> ""
            }
            lastError = ""
            out.trim().ifBlank { null }
        }.getOrElse { t ->
            lastError = t.message ?: t.javaClass.simpleName
            null
        }.also { runCatching { conn.disconnect() } }
    }

    /** 最近一次失败原因，供工具输出里附带，方便用户判断是 key 错还是网络问题。 */
    @Volatile
    var lastError: String = ""
        private set

    /** 一次性连通性测试：拿一张 1×1 的 PNG 打过去，只验证鉴权和地址。 */
    suspend fun test(ctx: Context): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!AgentConfig.visionReady()) return@withContext false to "请先填写地址、Key 和模型名"
        /* 1×1 透明 PNG */
        val tiny = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
            Base64.DEFAULT
        )
        val tmp = File(ctx.cacheDir, "vision-test.png")
        runCatching { tmp.writeBytes(tiny) }.getOrNull()
            ?: return@withContext false to "写测试图片失败"
        val r = describe(ctx, tmp, prompt = "只回复两个字：正常", maxTokens = 16)
        tmp.delete()
        if (r != null) true to "连接正常（模型回：${r.take(40)}）"
        else false to (lastError.ifBlank { "调用失败，请检查 Key、地址与模型名" })
    }

    private const val MAX_IMAGE_BYTES = 20L * 1024 * 1024

    const val DEFAULT_PROMPT: String =
        "请仔细描述这张图片的内容：主体是什么、在做什么、场景与关键细节。" +
            "如果图里有文字，请把文字原样列出。用简洁的中文分点回答，不要寒暄。"
}