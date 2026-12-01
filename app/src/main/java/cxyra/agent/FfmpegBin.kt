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
import java.io.File

/**
 * 随 APK 内置的 ffmpeg / ffprobe。
 *
 * 为什么这样做：Termux 里 `pkg install ffmpeg` 要联网、要占用户的空间，还得
 * 保证 prefix 路径正确；而这套工具链对「看视频」是刚需（抽帧、取时长、抽音轨），
 * 缺了整块功能就没了。所以直接把 arm64 静态二进制压进 assets，安装即有。
 *
 * 二进制是 **静态链接** 的（`ELF 64-bit LSB arm64, static`），不依赖 Termux
 * 的 libc/prefix，直接 exec 就能跑 —— 这点已在真机上验证过。
 *
 * 存放策略：
 *  - assets 里是 `ffmpeg.xz`（各 ~17MB，未压缩各 ~49MB，xz 省一半以上）；
 *  - 首次需要时解压到 `filesDir/ffmpeg/`，之后复用；
 *  - 用 assets 的最后修改时间当版本号，App 升级后自动重新解压。
 */
object FfmpegBin {

    private const val ASSET_DIR = "ffmpeg"
    private const val STAMP = ".stamp"

    @Volatile private var ready = false
    @Volatile private var error: String? = null

    /** 解压后的 ffmpeg 绝对路径；还没准备好返回 null。 */
    fun ffmpeg(ctx: Context): String? = ensure(ctx)?.let { File(it, "ffmpeg").absolutePath }

    /** 解压后的 ffprobe 绝对路径；还没准备好返回 null。 */
    fun ffprobe(ctx: Context): String? = ensure(ctx)?.let { File(it, "ffprobe").absolutePath }

    /** 上一次失败原因（供工具报错时展示）。 */
    fun lastError(): String? = error

    /**
     * 确保二进制就绪，返回所在目录。
     *
     * 幂等：成功后 [ready] 为 true，后续调用只是一次布尔判断，不再碰磁盘。
     */
    @Synchronized
    fun ensure(ctx: Context): File? {
        if (ready) return File(ctx.filesDir, "ffmpeg")

        val dir = File(ctx.filesDir, "ffmpeg")
        val ffmpeg = File(dir, "ffmpeg")
        val ffprobe = File(dir, "ffprobe")
        val stamp = File(dir, STAMP)

        // 用 assets 的修改时间做版本标记：App 升级换了二进制就重新解压
        val want = runCatching {
            ctx.assets.open("$ASSET_DIR/ffmpeg.xz").use { }
            // assets 没有 mtime 接口，退而用包自身的 lastUpdateTime
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime.toString()
        }.getOrDefault("0")

        val have = runCatching { stamp.readText() }.getOrNull()
        if (have == want && ffmpeg.isFile && ffmpeg.canExecute() && ffprobe.isFile) {
            ready = true
            error = null
            return dir
        }

        return runCatching {
            dir.mkdirs()
            ffmpeg.delete()
            ffprobe.delete()

            unpack(ctx, "ffmpeg", ffmpeg)
            unpack(ctx, "ffprobe", ffprobe)

            // 解压后必须可执行，否则 exec 会 EACCES
            if (!ffmpeg.setExecutable(true, false) || !ffmpeg.canExecute()) {
                throw IllegalStateException("ffmpeg 解压后不可执行（setExecutable 失败）")
            }
            ffprobe.setExecutable(true, false)

            val probe = runCatching {
                ProcessBuilder(ffmpeg.absolutePath, "-version")
                    .redirectErrorStream(true)
                    .start()
                    .apply { waitFor() }
                    .inputStream.readBytes().decodeToString()
            }.getOrNull()

            if (probe.isNullOrBlank() || !probe.contains("ffmpeg version")) {
                throw IllegalStateException("ffmpeg 无法运行：${probe?.take(200) ?: "无输出"}")
            }

            stamp.writeText(want)
            ready = true
            error = null
            dir
        }.getOrElse { t ->
            error = t.message ?: t.javaClass.simpleName
            null
        }
    }

    /**
     * 从 assets 解出一份 gzip 并解压成可执行文件。
     *
     * 两个坑，都在这里踩过：
     *
     * 1. **assets 后缀不能用 `.gz`**。AAPT 会把以 `.gz` 结尾的 assets 在打包时
     *    自动 gunzip，装到设备上直接是未压缩的 ELF —— 再用 GZIPInputStream 读
     *    就会抛 "Not in GZIP format"。所以资源名用 `.bin`，内容仍是 gzip。
     *
     * 2. **不要引入第三方解压库**。本项目是离线构建，加新 Maven 依赖会拉不到包；
     *    用 JDK 自带的 [java.util.zip.GZIPInputStream] 零依赖、必成功。
     */
    private fun unpack(ctx: Context, name: String, target: File) {
        val asset = "$ASSET_DIR/$name.bin"
        ctx.assets.open(asset).use { input ->
            val head = ByteArray(2)
            val n = input.read(head)
            if (n < 2 || head[0] != 0x1f.toByte() || head[1] != 0x8b.toByte()) {
                throw IllegalStateException(
                    "assets/$asset 不是 gzip（文件头 ${head.take(n).joinToString(" ") { "%02x".format(it) }}）。" +
                        "多半是打包时被自动解压了，检查 build.gradle.kts 的 noCompress。"
                )
            }
            /* 读完头要重新打开流，上面只是为了校验 */
        }
        ctx.assets.open(asset).use { input ->
            java.util.zip.GZIPInputStream(input, 1 shl 16).use { gz ->
                target.outputStream().use { out -> gz.copyTo(out, 1 shl 16) }
            }
        }
    }
}