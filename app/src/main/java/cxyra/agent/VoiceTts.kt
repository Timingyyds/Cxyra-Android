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
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * 朗读：优先 edge-tts（在线、免费、音色多，默认辽宁女声小北），
 * 网络不可用时依次回退 sherpa-onnx 离线 VITS / 系统 TextToSpeech，保证一定有声音。
 */
object VoiceTts {
    private const val DIR = "sherpa/aishell3"
    private const val PREFS = "cxyra_voice"
    /** edge-tts 需要签名 token，当前接口返回 403；默认关闭，走离线流式朗读（首字 &lt;1s）。 */
    private const val USE_EDGE = false

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val speaking = AtomicBoolean(false)

    private var engine: OfflineTts? = null
    private var engineError: String? = null
    private var job: Job? = null
    private var track: AudioTrack? = null
    private var player: MediaPlayer? = null

    private var sysTts: TextToSpeech? = null
    private var sysReady = false
    private var seq = 0

    /** 当前朗读音量包络（0..1），供通话界面做随声音强弱收缩的动画。 */
    private val amplitudeState = androidx.compose.runtime.mutableStateOf(0f)
    var amplitude: Float
        get() = amplitudeState.value
        private set(value) {
            amplitudeState.value = value
        }
    private var visualizer: android.media.audiofx.Visualizer? = null
    private var envelopeJob: Job? = null

    /** edge-tts 音色 id。 */
    var edgeVoice: String = EdgeTts.voices.first().id
    /** sherpa 离线音色（0 起始）。 */
    var speakerId: Int = 0
    /** 语速倍率。 */
    var speed: Float = 1.0f

    fun isSpeaking(): Boolean = speaking.get()

    fun isLocalReady(): Boolean = engine != null

    fun lastError(): String? = engineError

    fun speakerCount(): Int = runCatching { engine?.numSpeakers() ?: 0 }.getOrDefault(0)

    fun loadSettings(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        edgeVoice = p.getString("edge_voice", edgeVoice) ?: edgeVoice
        speakerId = p.getInt("speaker", 0)
        speed = p.getFloat("speed", 1.0f)
    }

    fun saveSettings(ctx: Context, voice: String, speedValue: Float) {
        edgeVoice = voice
        speed = speedValue
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("edge_voice", voice)
            .putFloat("speed", speedValue)
            .apply()
    }

    fun saveSpeed(ctx: Context, speedValue: Float) {
        speed = speedValue
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("speed", speedValue)
            .apply()
    }

    fun setSpeaker(ctx: Context, id: Int) {
        speakerId = id
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("speaker", id)
            .apply()
    }

    /** 预加载离线模型（仅作为回退，耗时，放在后台线程）。 */
    fun prepare(ctx: Context): Boolean {
        engine?.let { return true }
        return try {
            val modelConfig = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = "$DIR/vits-aishell3.int8.onnx",
                    lexicon = "$DIR/lexicon.txt",
                    tokens = "$DIR/tokens.txt",
                    noiseScale = 0.667f,
                    noiseScaleW = 0.8f,
                    lengthScale = 1.0f,
                ),
                numThreads = 4,
                provider = "cpu",
            )
            val config = OfflineTtsConfig(
                model = modelConfig,
                maxNumSentences = 1,
                silenceScale = 0.2f,
            )
            engine = OfflineTts(assetManager = ctx.applicationContext.assets, config = config)
            engineError = null
            if (speakerId >= speakerCount()) speakerId = 0
            android.util.Log.d(
                "CxyraTts",
                "sherpa fallback ready: speakers=${speakerCount()} sr=${runCatching { engine?.sampleRate() }.getOrNull()}"
            )
            true
        } catch (t: Throwable) {
            engineError = t.message ?: t.javaClass.simpleName
            android.util.Log.e("CxyraTts", "sherpa tts init failed: ${t.message}", t)
            false
        }
    }

    /** 后台预热系统 TTS 引擎（首字延迟的关键：提前完成引擎加载 + 空跑一次）。 */
    fun warmUp(ctx: Context) {
        scope.launch { ensureSystemTts(ctx) }
    }

    /** 开始采集朗读音量包络：优先真实波形，失败则用合成包络。 */
    private fun startEnvelope() {
        stopEnvelope()
        val ok = runCatching {
            val v = android.media.audiofx.Visualizer(0)
            v.captureSize = 512
            v.setDataCaptureListener(
                object : android.media.audiofx.Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: android.media.audiofx.Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int,
                    ) {
                        if (waveform == null || waveform.isEmpty()) return
                        var sum = 0.0
                        for (b in waveform) {
                            val s = b.toInt()
                            sum += (s * s).toDouble()
                        }
                        val rms = kotlin.math.sqrt(sum / waveform.size) / 128.0
                        val target = (rms * 2.4).toFloat().coerceIn(0f, 1f)
                        amplitude = amplitude * 0.65f + target * 0.35f
                    }

                    override fun onFftDataCapture(
                        visualizer: android.media.audiofx.Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int,
                    ) {
                    }
                },
                40,
                true,
                false,
            )
            v.enabled = true
            visualizer = v
        }.isSuccess
        android.util.Log.d("CxyraTts", "amplitude source: visualizer=$ok")
        if (ok) return
        // 无法采集系统混音（部分机型限制）时，用语音式包络模拟强弱
        envelopeJob = scope.launch {
            var t = 0.0
            while (speaking.get()) {
                t += 0.35
                val base = 0.45 + 0.30 * kotlin.math.sin(t) + 0.18 * kotlin.math.sin(t * 2.7)
                amplitude = base.toFloat().coerceIn(0.12f, 1f)
                kotlinx.coroutines.delay(70)
            }
            amplitude = 0f
        }
    }

    private fun stopEnvelope() {
        runCatching { visualizer?.enabled = false }
        runCatching { visualizer?.release() }
        visualizer = null
        envelopeJob?.cancel()
        envelopeJob = null
        amplitude = 0f
    }

    /** 朗读文本；播完（或被 stop）后回调 onDone。 */
    fun speak(ctx: Context, text: String, onDone: () -> Unit = {}) {
        // 只读文字/英文/数字：Markdown 标记、代码块、箭头、emoji 等装饰一律不读
        val clean = SpeechText.clean(text)
        if (clean.isEmpty()) {
            onDone()
            return
        }
        stop()
        speaking.set(true)
        startEnvelope()
        job = scope.launch {
            var handled = false
            if (USE_EDGE) {
                handled = runCatching { speakEdge(ctx, clean) }.getOrDefault(false)
            }
            // 系统 TTS 已预热：延迟最低（100–300ms），优先使用
            if (!handled && speaking.get()) {
                handled = runCatching { speakWithSystemQueued(ctx, clean) }.getOrDefault(false)
            }
            // 系统没有中文引擎时只报告错误（旧的离线 VITS 模型已删除）
            if (!handled && speaking.get()) {
                engineError = engineError ?: "没有可用的语音合成引擎"
            }
            if (speaking.getAndSet(false)) main.post { onDone() }
            stopEnvelope()
        }
    }

    fun stop() {
        speaking.set(false)
        job?.cancel()
        job = null
        stopEnvelope()
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { sysTts?.stop() }
    }

    fun release() {
        stop()
        runCatching { engine?.release() }
        engine = null
        runCatching { sysTts?.shutdown() }
        sysTts = null
        sysReady = false
    }

    /* ---------------- edge-tts ---------------- */

    private suspend fun speakEdge(ctx: Context, text: String): Boolean {
        val file = try {
            EdgeTts.synthesize(ctx, text, edgeVoice, ((speed - 1f) * 100).toInt())
        } catch (t: Throwable) {
            android.util.Log.w("CxyraTts", "edge-tts failed: ${t.message}")
            return false
        }
        if (!speaking.get()) {
            runCatching { file.delete() }
            return true
        }
        android.util.Log.d("CxyraTts", "edge-tts ok voice=$edgeVoice bytes=${file.length()}")
        val played = playFile(ctx, file)
        runCatching { file.delete() }
        return played
    }

    private suspend fun playFile(ctx: Context, file: File): Boolean =
        suspendCancellableCoroutine { cont ->
            var done = false
            fun finish(ok: Boolean) {
                if (done) return
                done = true
                if (cont.isActive) cont.resume(ok)
            }
            val mp = MediaPlayer()
            player = mp
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                mp.setDataSource(file.absolutePath)
                mp.setOnCompletionListener { finish(true) }
                mp.setOnErrorListener { _, _, _ ->
                    finish(false)
                    true
                }
                mp.prepare()
                mp.start()
            } catch (t: Throwable) {
                android.util.Log.w("CxyraTts", "mp3 play failed: ${t.message}")
                runCatching { mp.release() }
                if (player === mp) player = null
                finish(false)
                return@suspendCancellableCoroutine
            }
            cont.invokeOnCancellation {
                runCatching { mp.stop() }
                runCatching { mp.release() }
                if (player === mp) player = null
            }
        }

    /* ---------------- 离线 VITS 流式朗读（边说边生成，首字 <1s） ---------------- */

    private suspend fun speakLocal(ctx: Context, text: String): Boolean {
        if (!prepare(ctx)) return false
        val local = engine ?: return false
        val rate = sanitizeRate(runCatching { local.sampleRate() }.getOrDefault(22050))
        val minBuf = AudioTrack.getMinBufferSize(
            rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        // 100ms 缓冲：首字尽快出声
        val bufferBytes = maxOf(minBuf, rate / 10 * 2)
        val tr = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = tr
        var totalFrames = 0L
        val startedAt = SystemClock.uptimeMillis()
        var first = true
        try {
            tr.play()
            for (sentence in splitSentences(text)) {
                if (!speaking.get()) return true
                // 注意：不能用 generateWithCallback（JNI lambda 签名不兼容会直接闪退）
                val audio = local.generate(sentence, speakerId, speed)
                if (first) {
                    first = false
                    android.util.Log.d(
                        "CxyraTts",
                        "first audio after ${SystemClock.uptimeMillis() - startedAt}ms chars=${sentence.length} sr=$rate"
                    )
                }
                if (!speaking.get()) return true
                totalFrames += writeSamples(tr, audio.samples)
            }
            waitPlayed(tr, totalFrames)
            return true
        } catch (t: Throwable) {
            android.util.Log.w("CxyraTts", "local stream failed: ${t.message}")
            return false
        } finally {
            runCatching { tr.stop() }
            runCatching { tr.release() }
            if (track === tr) track = null
        }
    }

    private fun writeSamples(tr: AudioTrack, samples: FloatArray): Int {
        if (samples.isEmpty()) return 0
        val pcm = ShortArray(samples.size)
        // 本地回退路径加一点增益（约 +3dB），避免听感偏小
        val gain = 1.4f
        for (i in samples.indices) {
            pcm[i] = (samples[i] * gain * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
        var offset = 0
        while (offset < pcm.size && speaking.get()) {
            val n = tr.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_BLOCKING)
            if (n <= 0) break
            offset += n
        }
        return offset
    }

    private fun waitPlayed(tr: AudioTrack, totalFrames: Long) {
        if (totalFrames <= 0) return
        val deadline = SystemClock.uptimeMillis() + 120_000
        while (speaking.get() && SystemClock.uptimeMillis() < deadline) {
            val played = tr.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            if (played >= totalFrames) break
            Thread.sleep(20)
        }
    }

    /** JNI 返回的采样率偶尔不可信，钳到常见 TTS 采样率。 */
    private fun sanitizeRate(rate: Int): Int = when {
        rate <= 0 -> 22050
        rate < 16000 -> 22050
        rate > 48000 -> 48000
        else -> rate
    }

    /* ---------------- 系统 TTS（预热 + 逐句入队，首字最快） ---------------- */

    private suspend fun speakWithSystemQueued(ctx: Context, text: String): Boolean {
        if (!ensureSystemTts(ctx)) return false
        val engine = sysTts ?: return false
        val segments = splitSentences(text)
        if (segments.isEmpty()) return true
        runCatching { engine.stop() }
        runCatching { engine.setSpeechRate(speed.coerceIn(0.5f, 2.0f)) }
        val base = ++seq
        val lastId = "cxyra-$base-${segments.lastIndex}"
        val requestedAt = SystemClock.uptimeMillis()
        suspendCancellableCoroutine<Unit> { cont ->
            var finished = false
            fun finish() {
                if (finished) return
                finished = true
                if (cont.isActive) cont.resume(Unit)
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId == "cxyra-$base-0") {
                        android.util.Log.d(
                            "CxyraTts",
                            "system first audio after ${SystemClock.uptimeMillis() - requestedAt}ms, first=${segments.first().length} chars"
                        )
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == lastId) finish()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == lastId || utteranceId == null) finish()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == lastId || utteranceId == null) finish()
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    finish()
                }
            })
            segments.forEachIndexed { index, sentence ->
                val params = android.os.Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f)
                }
                val ret = engine.speak(sentence, TextToSpeech.QUEUE_ADD, params, "cxyra-$base-$index")
                if (ret != TextToSpeech.SUCCESS) {
                    finish()
                    return@suspendCancellableCoroutine
                }
            }
            cont.invokeOnCancellation { runCatching { engine.stop() } }
        }
        return true
    }

    private fun ensureSystemTts(ctx: Context): Boolean {
        if (sysReady) return true
        if (sysTts == null) {
            val app = ctx.applicationContext
            sysTts = TextToSpeech(app) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val e = sysTts
                    if (e != null) {
                        e.setAudioAttributes(
                            AudioAttributes.Builder()
                                // 走媒体音量：比无障碍/通知通道更响
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        val lang = e.setLanguage(Locale.SIMPLIFIED_CHINESE)
                        sysReady = lang != TextToSpeech.LANG_MISSING_DATA &&
                            lang != TextToSpeech.LANG_NOT_SUPPORTED
                        if (!sysReady) {
                            val fallback = e.setLanguage(Locale.CHINESE)
                            sysReady = fallback != TextToSpeech.LANG_MISSING_DATA &&
                                fallback != TextToSpeech.LANG_NOT_SUPPORTED
                        }
                        if (sysReady) {
                            // 0 音量空跑一次，把引擎/音色加载进内存
                            val params = android.os.Bundle().apply {
                                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0f)
                            }
                            runCatching {
                                e.speak("嗯", TextToSpeech.QUEUE_FLUSH, params, "cxyra-warmup")
                            }
                            android.util.Log.d("CxyraTts", "system tts warmed up")
                        }
                    }
                }
            }
        }
        val endAt = SystemClock.uptimeMillis() + 3000
        while (!sysReady && SystemClock.uptimeMillis() < endAt) Thread.sleep(50)
        return sysReady
    }

    /* ---------------- 文本切句 ---------------- */

    private fun splitSentences(text: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        for (ch in text) {
            sb.append(ch)
            val isBreak = ch in "。！？!?；;\n"
            // 首句压到 16 字（逗号也可断开），让第一声尽快出来
            val limit = if (out.isEmpty()) 16 else 60
            val softBreak = out.isEmpty() && ch in "，,、：:"
            if (isBreak || softBreak || sb.length >= limit) {
                val piece = sb.toString().trim()
                if (piece.isNotEmpty()) out += piece
                sb.clear()
            }
        }
        val rest = sb.toString().trim()
        if (rest.isNotEmpty()) out += rest
        return if (out.isEmpty()) listOf(text) else out
    }
}
