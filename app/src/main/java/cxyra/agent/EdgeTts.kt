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

package cxyra.agent

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * edge-tts（微软 Edge 朗读接口）离线接入：免费、无需 Key、音色多。
 * 默认音色为用户指定的「辽宁 · 小北（女）」。
 */
object EdgeTts {
    data class Voice(val id: String, val label: String)

    val voices = listOf(
        Voice("zh-CN-liaoning-XiaobeiNeural", "辽宁 · 小北（女）"),
        Voice("zh-CN-XiaoxiaoNeural", "晓晓（女）"),
        Voice("zh-CN-XiaoyiNeural", "晓伊（女）"),
        Voice("zh-CN-shaanxi-XiaoniNeural", "陕西 · 小妮（女）"),
        Voice("zh-CN-YunxiNeural", "云希（男）"),
        Voice("zh-CN-YunjianNeural", "云健（男）"),
        Voice("zh-CN-liaoning-YunbiaoNeural", "辽宁 · 云彪（男）"),
    )

    private const val TRUSTED_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val WSS =
        "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"
    private const val GEC_VERSION = "1-130.0.2849.68"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/130.0.0.0 Safari/537.36 Edg/130.0.0.0"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    /** 合成到缓存 mp3 文件；调用方负责播放与删除。 */
    suspend fun synthesize(
        ctx: Context,
        text: String,
        voice: String,
        ratePercent: Int = 0,
    ): File = withContext(Dispatchers.IO) {
        val clean = text.trim()
        require(clean.isNotEmpty()) { "文本为空" }
        val connId = UUID.randomUUID().toString().replace("-", "")
        val url = "$WSS?TrustedClientToken=$TRUSTED_TOKEN&Sec-MS-GEC=${secMsGec()}" +
            "&Sec-MS-GEC-Version=$GEC_VERSION&ConnectionId=$connId"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .header("Pragma", "no-cache")
            .header("Cache-Control", "no-cache")
            .build()

        val outFile = File(ctx.cacheDir, "edge-tts-${System.currentTimeMillis()}.mp3")
        cleanCache(ctx)

        var socket: WebSocket? = null
        val bytes = suspendCancellableCoroutine<ByteArray> { cont ->
                val listener = object : WebSocketListener() {
                    private var audio = java.io.ByteArrayOutputStream()
                    private var finished = false

                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        socket = webSocket
                        webSocket.send(configMessage())
                        webSocket.send(ssmlMessage(clean, voice, ratePercent, connId))
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (text.contains("Path:turn.end") && !finished) {
                            finished = true
                            runCatching { webSocket.close(1000, null) }
                            if (cont.isActive) cont.resume(audio.toByteArray())
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, data: ByteString) {
                        val arr = data.toByteArray()
                        if (arr.size < 2) return
                        val headerLen = ((arr[0].toInt() and 0xFF) shl 8) or (arr[1].toInt() and 0xFF)
                        if (arr.size < 2 + headerLen) return
                        val header = String(arr, 2, headerLen, Charsets.UTF_8)
                        if (!header.contains("Path:audio")) return
                        val start = 2 + headerLen
                        audio.write(arr, start, arr.size - start)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        if (!finished) {
                            finished = true
                            if (cont.isActive) cont.resumeWithException(
                                IllegalStateException("edge-tts 连接失败：${t.message ?: "网络错误"}", t)
                            )
                        }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        if (!finished) {
                            finished = true
                            if (cont.isActive) {
                                if (audio.size() > 0) cont.resume(audio.toByteArray())
                                else cont.resumeWithException(IllegalStateException("edge-tts 未返回音频"))
                            }
                        }
                    }
                }
                cont.invokeOnCancellation { runCatching { socket?.close(1000, null) } }
                client.newWebSocket(request, listener)
        }
        if (bytes.isEmpty()) throw IllegalStateException("edge-tts 返回空音频")
        outFile.writeBytes(bytes)
        outFile
    }

    private fun configMessage(): String {
        val payload =
            """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},"outputFormat":"audio-24khz-48kbitrate-mono-mp3"}}}}"""
        return "X-Timestamp:${dateString()}\r\n" +
            "Content-Type:application/json; charset=utf-8\r\n" +
            "Path:speech.config\r\n\r\n" + payload
    }

    private fun ssmlMessage(text: String, voice: String, ratePercent: Int, id: String): String {
        val rate = when {
            ratePercent > 0 -> "+${ratePercent}%"
            ratePercent < 0 -> "${ratePercent}%"
            else -> "+0%"
        }
        val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='zh-CN'>" +
            "<voice name='$voice'><prosody rate='$rate'>${escape(text)}</prosody></voice></speak>"
        return "X-RequestId:$id\r\n" +
            "Content-Type:application/ssml+xml\r\n" +
            "X-Timestamp:${dateString()}\r\n" +
            "Path:ssml\r\n\r\n" + ssml
    }

    private fun dateString(): String =
        java.text.SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("GMT") }
            .format(java.util.Date())

    private fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    /** 新版接口要求的 Sec-MS-GEC：5 分钟取整的 Windows 时间戳 + 固定 token 的 SHA256。 */
    private fun secMsGec(): String {
        val winEpoch = 11644473600L
        var ticks = (System.currentTimeMillis() / 1000 + winEpoch) * 10_000_000L
        ticks -= ticks % 3_000_000_000L
        val raw = "$ticks$TRUSTED_TOKEN"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.US_ASCII))
        return digest.joinToString("") { "%02X".format(it) }
    }

    private fun cleanCache(ctx: Context) {
        val now = System.currentTimeMillis()
        ctx.cacheDir.listFiles { f -> f.name.startsWith("edge-tts-") }?.forEach { f ->
            if (now - f.lastModified() > 10 * 60 * 1000) runCatching { f.delete() }
        }
    }
}
