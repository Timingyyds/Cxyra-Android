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
import cxyra.agent.agent.ImageReader
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 视频分析：把视频拆成帧 + 音轨，交给已有的图片理解能力。
 *
 * 核心思路：**视频就是连续的图片**。模型不需要原生支持视频，
 * 只要把帧抽出来当图片看，再拼上时间轴，就能回答「视频里发生了什么」。
 *
 * 默认 **每 0.5 秒一帧**（用户要求的默认值）。这个密度足以覆盖切换、动作、
 * 文字出现消失；再密就是浪费（一小时的视频会抽出 7200 帧）。
 * 调用方可以显式指定 [intervalSec] 或 [maxFrames] 覆盖。
 */
object VideoAnalyzer {

    /** 单次最多抽多少帧：防止用户给一个长视频把内存和时间全吃掉。 */
    private const val HARD_MAX_FRAMES = 240

    data class Meta(
        val durationSec: Double,
        val width: Int,
        val height: Int,
        val fps: Double,
        val videoCodec: String,
        val hasAudio: Boolean,
        val sizeBytes: Long,
    )

    data class Frame(
        val index: Int,
        val atSec: Double,
        val path: String,
    )

    data class Result(
        val meta: Meta,
        val intervalSec: Double,
        val frames: List<Frame>,
        /** 每帧的 OCR 文本（按时间顺序）。 */
        val frameTexts: List<Pair<Double, String>>,
        val outDir: String,
    )

    /* ───────────────────────── ffprobe ───────────────────────── */

    /** 读元信息。ffprobe 不存在时返回 null（不阻断抽帧）。 */
    fun probe(ctx: Context, video: File): Meta? {
        val bin = FfmpegBin.ffprobe(ctx) ?: return null
        val out = runCatching {
            val p = ProcessBuilder(
                bin,
                "-v", "error",
                "-show_format", "-show_streams",
                "-of", "default=noprint_wrappers=1",
                video.absolutePath,
            ).redirectErrorStream(true).start()
            p.waitFor(20, TimeUnit.SECONDS)
            p.inputStream.readBytes().decodeToString()
        }.getOrNull() ?: return null

        /*
         * ffprobe 的输出是若干个流的 key=value 顺序块，同一块内
         * **codec_name 出现在 codec_type 之前**：
         *     index=0
         *     codec_name=h264
         *     ...
         *     codec_type=video
         *     width=640
         * 所以不能「看到 codec_type=video 才开始收值」——那样 codec_name 会漏掉。
         * 这里先按 index= 切块，再在「含 codec_type=video 的那一块」里取值。
         */
        val blocks = ArrayList<MutableList<Pair<String, String>>>()
        for (line in out.lineSequence()) {
            if (!line.contains('=')) continue
            val k = line.substringBefore('=', "").trim()
            val v = line.substringAfter('=', "").trim()
            if (k == "index") blocks.add(ArrayList())
            if (blocks.isEmpty()) blocks.add(ArrayList())
            blocks.last().add(k to v)
        }
        val videoBlock = blocks.firstOrNull { b -> b.any { it.first == "codec_type" && it.second == "video" } }

        fun inVideo(name: String): String? =
            videoBlock?.firstOrNull { it.first == name }?.second

        fun anywhere(name: String): String? =
            blocks.asSequence().flatten().firstOrNull { it.first == name }?.second

        val duration = anywhere("duration")?.toDoubleOrNull() ?: 0.0
        val w = inVideo("width")?.toIntOrNull() ?: 0
        val h = inVideo("height")?.toIntOrNull() ?: 0
        val fps = inVideo("r_frame_rate")?.let { r ->
            val parts = r.split('/')
            if (parts.size == 2) {
                val n = parts[0].toDoubleOrNull() ?: 0.0
                val d = parts[1].toDoubleOrNull() ?: 1.0
                if (d != 0.0) n / d else 0.0
            } else r.toDoubleOrNull() ?: 0.0
        } ?: 0.0
        val codec = inVideo("codec_name") ?: "-"
        val hasAudio = blocks.any { b -> b.any { it.first == "codec_type" && it.second == "audio" } }
        return Meta(duration, w, h, fps, codec, hasAudio, video.length())
    }

    /* ───────────────────────── 抽帧 ───────────────────────── */

    /**
     * 按固定间隔抽帧。
     *
     * 用 `-vf fps=1/interval` 让 ffmpeg 自己按时间采样，比先 decode 全部帧再挑
     * 快几个数量级；`-q:v 3` 保证 JPEG 质量够 OCR 和视觉判断。
     */
    fun extractFrames(
        ctx: Context,
        video: File,
        intervalSec: Double,
        maxFrames: Int,
        outDir: File,
    ): List<Frame>? {
        val bin = FfmpegBin.ffmpeg(ctx) ?: return null
        outDir.mkdirs()
        /* 清掉上一轮残留，避免帧数对不上 */
        outDir.listFiles()?.forEach { it.delete() }

        val fps = 1.0 / intervalSec.coerceAtLeast(0.05)
        val outPattern = File(outDir, "f%04d.jpg").absolutePath
        val cmd = mutableListOf(
            bin, "-hide_banner", "-loglevel", "error",
            "-i", video.absolutePath,
            "-vf", "fps=$fps",
            "-frames:v", maxFrames.toString(),
            "-q:v", "3",
            outPattern,
        )

        val ok = runCatching {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            /* 抽帧可能很慢（长视频 / 大分辨率），给足 5 分钟 */
            if (!p.waitFor(300, TimeUnit.SECONDS)) {
                p.destroyForcibly()
                return null
            }
            // 只要有产出就算成功；ffmpeg 偶尔对某些流报非零但帧是好的
            outDir.listFiles()?.any { it.name.endsWith(".jpg") } == true
        }.getOrDefault(false)
        if (!ok) return null

        val files = outDir.listFiles()?.filter { it.name.endsWith(".jpg") }?.sortedBy { it.name }
            ?: return null
        return files.mapIndexed { i, f ->
            Frame(i, i * intervalSec, f.absolutePath)
        }
    }

    /* ───────────────────────── 主流程 ───────────────────────── */

    /**
     * 保证 ffmpeg 能读到这个文件（**不需要 root**）。
     *
     * 常见情况是视频在 /storage/emulated/0/... 下，App 没有「所有文件访问」权限时
     * 直接 open 会 EACCES，ffmpeg 就会报 Permission denied —— 用户看到这句
     * 很容易以为是「需要 root」，其实只是存储权限。
     *
     * 处理顺序：
     *  1. 文件本身可读 → 直接用，不做任何复制（省时间和空间）；
     *  2. 读不了 → 用 contentResolver 把它复制进 cacheDir，再把副本交给 ffmpeg。
     *     复制走的是系统授权通道，同样不需要 root。
     */
    private fun ensureReadable(ctx: Context, src: File): File {
        if (src.canRead()) {
            // 能读还不够：目录不可搜索时同样会失败，用一次真实 open 验证
            val ok = runCatching { src.inputStream().use { it.read(ByteArray(1)) } }.isSuccess
            if (ok) return src
        }
        val dst = File(ctx.cacheDir, "vsrc-${System.currentTimeMillis()}-${src.name}")
        val copied = runCatching {
            ctx.contentResolver.openInputStream(android.net.Uri.fromFile(src))?.use { input ->
                dst.outputStream().use { out -> input.copyTo(out, 1 shl 16) }
            } != null
        }.getOrDefault(false)
        if (!copied || !dst.isFile || dst.length() == 0L) {
            dst.delete()
            throw java.io.FileNotFoundException(
                "读不到视频文件：${src.absolutePath}。" +
                    "请在系统设置里给 Cxyra 开启「所有文件访问」权限后重试（此项不需要 root）。"
            )
        }
        dst.deleteOnExit()
        return dst
    }

    suspend fun analyze(
        ctx: Context,
        path: String,
        intervalSec: Double = 0.5,
        maxFrames: Int = HARD_MAX_FRAMES,
        ocr: Boolean = true,
    ): Result {
        val raw = ImageReader.resolve(ctx, path)
            ?: throw java.io.FileNotFoundException("视频不存在或无权访问：$path")
        if (!raw.isFile) throw java.io.FileNotFoundException("不是文件：${raw.absolutePath}")
        /* App 进程自己读不到就直接复制一份到私有目录再交给 ffmpeg。
         * 这一步**不需要 root** —— 需要的是「所有文件访问」权限；
         * 没有该权限时用 contentResolver 走 Shell/MediaProvider 授权通道也能拿到字节。 */
        val file = ensureReadable(ctx, raw)

        val meta = probe(ctx, file)
        val interval = intervalSec.coerceIn(0.05, 60.0)
        val budget = maxFrames.coerceIn(1, HARD_MAX_FRAMES)

        val outDir = File(ctx.cacheDir, "video-${System.currentTimeMillis()}")
        val frames = extractFrames(ctx, file, interval, budget, outDir)
            ?: throw IllegalStateException(
                "抽帧失败。ffmpeg: ${FfmpegBin.lastError() ?: "未知错误"}"
            )
        if (frames.isEmpty()) throw IllegalStateException("没有抽到任何帧，可能不是有效视频")

        val texts = ArrayList<Pair<Double, String>>(frames.size)
        if (ocr) {
            for (f in frames) {
                val r = runCatching { ImageReader.analyze(ctx, f.path, ocr = true, qr = false, maxChars = 1200) }
                    .getOrNull()
                val t = r?.lines?.joinToString("\n") { it.text }?.trim().orEmpty()
                if (t.isNotBlank()) texts.add(f.atSec to t)
            }
        }

        return Result(
            meta = meta ?: Meta(0.0, 0, 0, 0.0, "-", false, file.length()),
            intervalSec = interval,
            frames = frames,
            frameTexts = texts,
            outDir = outDir.absolutePath,
        )
    }

    /** 抽音轨成 wav，供语音转文字使用（当前工具不自动调用，留给后续）。 */
    fun extractAudio(ctx: Context, video: File, out: File): Boolean {
        val bin = FfmpegBin.ffmpeg(ctx) ?: return false
        return runCatching {
            val p = ProcessBuilder(
                bin, "-hide_banner", "-loglevel", "error", "-y",
                "-i", video.absolutePath,
                "-vn", "-acodec", "pcm_s16le", "-ar", "16000", "-ac", "1",
                out.absolutePath,
            ).redirectErrorStream(true).start()
            p.waitFor(300, TimeUnit.SECONDS) && out.isFile && out.length() > 0
        }.getOrDefault(false)
    }
}