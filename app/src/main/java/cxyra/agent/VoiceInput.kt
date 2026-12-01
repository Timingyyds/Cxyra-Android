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
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 语音输入：优先使用 sherpa-onnx 本地流式识别（完全离线、免费），
 * 本地库或模型不可用时自动回退到系统 SpeechRecognizer。
 *
 * 识别结果实时通过 [start] 的 onText 回调输出（含已有的输入框内容），
 * 停止后只填入输入框，不做自动发送。
 */
object VoiceInput {
    private const val SAMPLE_RATE = 16000
    private const val MODEL_DIR = "sherpa/zh14m"

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val active = AtomicBoolean(false)
    private var recognizer: OnlineRecognizer? = null
    private var job: Job? = null
    /** 每次 start 递增，用于让上一轮录音线程自行退出，避免重启时抢麦克风 */
    private var sessionGen = 0

    private var onText: ((String) -> Unit)? = null
    private var onError: ((String) -> Unit)? = null
    private var onDone: (() -> Unit)? = null

    private var baseText = ""
    private var committed = ""
    private var lastPublished = ""

    private var sysRecognizer: SpeechRecognizer? = null

    /* ---------------- 朗读期间的“抢话”检测 ----------------
     * 识别器在 AI 朗读时不工作（否则会把喇叭声识别成新问题），
     * 只监听麦克风能量：明显高于环境/回声水平并持续 ~300ms 才判定为插话。
     */
    private val bargeActive = AtomicBoolean(false)
    private var bargeJob: Job? = null

    fun startBargeIn(ctx: Context, onDetect: () -> Unit) {
        if (bargeActive.get()) return
        bargeActive.set(true)
        bargeJob = scope.launch(Dispatchers.Default) {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf, 3200),
                )
            } catch (t: Throwable) {
                bargeActive.set(false)
                return@launch
            }
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                bargeActive.set(false)
                return@launch
            }
            val buf = ShortArray(1600)
            var baseline = 0.04
            var loudFrames = 0
            var frames = 0
            try {
                record.startRecording()
                while (bargeActive.get()) {
                    val n = record.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    var sum = 0.0
                    for (i in 0 until n) {
                        val s = buf[i] / 32768.0
                        sum += s * s
                    }
                    val rms = kotlin.math.sqrt(sum / n)
                    frames++
                    // 前 ~500ms 只学习回声基线
                    if (frames > 5) {
                        val trigger = rms > maxOf(0.10, baseline * 2.3)
                        if (trigger) loudFrames++ else loudFrames = maxOf(0, loudFrames - 1)
                        if (loudFrames >= 3) {
                            bargeActive.set(false)
                            main.post { onDetect() }
                            break
                        }
                        baseline = baseline * 0.9 + rms * 0.1
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { record.stop() }
                runCatching { record.release() }
                bargeActive.set(false)
            }
        }
    }

    fun stopBargeIn() {
        bargeActive.set(false)
        bargeJob?.cancel()
        bargeJob = null
    }

    fun isRecording(): Boolean = active.get()

    fun start(
        ctx: Context,
        initialText: String = "",
        onText: (String) -> Unit,
        onError: (String) -> Unit,
        onDone: () -> Unit = {},
    ) {
        val prevJob = job
        if (active.get()) active.set(false)
        this.onText = onText
        this.onError = onError
        this.onDone = onDone
        baseText = initialText
        committed = ""
        lastPublished = ""
        active.set(true)
        val gen = ++sessionGen

        val local = try {
            recognizer ?: buildRecognizer(ctx).also { recognizer = it }
        } catch (t: Throwable) {
            // 非 arm64 设备缺少 .so、或模型缺失：回退系统识别
            active.set(false)
            startSystem(ctx, t.message)
            return
        }
        job = scope.launch {
            prevJob?.join()
            if (gen != sessionGen) return@launch
            runLocal(local, gen)
        }
    }

    /** 结束录音并保留已识别文字（不发送）。 */
    fun stop() {
        if (!active.getAndSet(false)) return
        main.post { releaseSystem() }
        job?.let { j -> scope.launch { j.join() } }
        job = null
    }

    /** 丢弃本次录音（仍保留已填入的文字）。 */
    fun cancel() {
        active.set(false)
        sessionGen++
        job?.cancel()
        job = null
        main.post { releaseSystem() }
    }

    private fun releaseSystem() {
        runCatching { sysRecognizer?.stopListening() }
        runCatching { sysRecognizer?.destroy() }
        sysRecognizer = null
    }

    private fun buildRecognizer(ctx: Context): OnlineRecognizer {
        val modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = "$MODEL_DIR/encoder-epoch-99-avg-1.int8.onnx",
                decoder = "$MODEL_DIR/decoder-epoch-99-avg-1.int8.onnx",
                joiner = "$MODEL_DIR/joiner-epoch-99-avg-1.int8.onnx",
            ),
            tokens = "$MODEL_DIR/tokens.txt",
            numThreads = 2,
            provider = "cpu",
        )
        val config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = modelConfig,
            enableEndpoint = true,
            decodingMethod = "greedy_search",
        )
        return OnlineRecognizer(assetManager = ctx.applicationContext.assets, config = config)
    }

    private suspend fun runLocal(recognizer: OnlineRecognizer, gen: Int) = withContext(Dispatchers.Default) {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufferSize = if (minBuffer > 0) minBuffer * 2 else SAMPLE_RATE
        val record = try {
            AudioRecord(
                // VOICE_COMMUNICATION 自带回声消除/降噪，避免 AI 说话时把自己读进去
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        } catch (t: Throwable) {
            reportError("无法打开麦克风：${t.message ?: "未知错误"}")
            return@withContext
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            reportError("麦克风初始化失败，可能没有录音权限")
            return@withContext
        }

        var aec: android.media.audiofx.AcousticEchoCanceler? = null
        runCatching {
            if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                aec = android.media.audiofx.AcousticEchoCanceler.create(record.audioSessionId)
                aec?.enabled = true
            }
        }

        val stream = recognizer.createStream()
        val samples = ShortArray(1600)
        val floats = FloatArray(1600)
        try {
            record.startRecording()
            while (active.get() && gen == sessionGen) {
                val n = record.read(samples, 0, samples.size)
                if (n <= 0) continue
                for (i in 0 until n) floats[i] = samples[i] / 32768.0f
                stream.acceptWaveform(floats.copyOf(n), SAMPLE_RATE)
                while (recognizer.isReady(stream)) recognizer.decode(stream)
                if (recognizer.isEndpoint(stream)) {
                    val piece = recognizer.getResult(stream).text.trim()
                    if (piece.isNotEmpty()) committed += piece
                    recognizer.reset(stream)
                }
                publish(committed + recognizer.getResult(stream).text.trim(), gen)
            }
            // 收尾：把缓冲区里剩下的音频解完
            stream.inputFinished()
            while (recognizer.isReady(stream)) recognizer.decode(stream)
            val tail = recognizer.getResult(stream).text.trim()
            publish(committed + tail, gen)
        } catch (t: Throwable) {
            reportError("语音识别中断：${t.message ?: "未知错误"}")
        } finally {
            runCatching { aec?.release() }
            runCatching { record.stop() }
            runCatching { record.release() }
            runCatching { stream.release() }
            if (gen == sessionGen) main.post { onDone?.invoke() }
        }
    }

    private fun publish(text: String, gen: Int = sessionGen) {
        if (gen != sessionGen) return
        if (text == lastPublished) return
        lastPublished = text
        val full = baseText + text
        main.post { if (gen == sessionGen) onText?.invoke(full) }
    }

    private fun reportError(message: String) {
        main.post { onError?.invoke(message) }
    }

    /* ---------------- 系统 SpeechRecognizer 兜底 ---------------- */

    private fun startSystem(ctx: Context, reason: String?) {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            reportError("本地语音模型不可用（${reason ?: "未知原因"}），该设备也没有系统语音识别服务")
            main.post { onDone?.invoke() }
            return
        }
        active.set(true)
        main.post {
            val sr = try {
                SpeechRecognizer.createSpeechRecognizer(ctx.applicationContext)
            } catch (t: Throwable) {
                active.set(false)
                reportError("系统语音识别初始化失败：${t.message ?: "未知错误"}")
                onDone?.invoke()
                return@post
            }
            sysRecognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) publish(text.trim())
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) publish(text.trim())
                    active.set(false)
                    releaseSystem()
                    onDone?.invoke()
                }

                override fun onError(error: Int) {
                    active.set(false)
                    releaseSystem()
                    reportError("系统语音识别失败（错误码 $error）")
                    onDone?.invoke()
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            }
            runCatching { sr.startListening(intent) }.onFailure {
                active.set(false)
                releaseSystem()
                reportError("系统语音识别启动失败：${it.message ?: "未知错误"}")
                onDone?.invoke()
            }
        }
    }
}
