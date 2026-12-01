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
import android.os.Build
import java.io.File

/**
 * 内置 Termux 用户空间（assets/bootstrap-aarch64.zip）。
 * 路径前缀跟随实际包名（applicationId），首次启动解压到 /data/data/<包名>/files/usr。
 *
 * bootstrap 里 824 个文件（含 419 个 ELF）把 /data/data/cxyra.term/files/usr
 * 编译进字节码。当前 applicationId 为 cxyra.tool，与 cxyra.term 同为 10 个字符，
 * 因此可以做等长二进制替换；安装时会迁移文本和 ELF 中的绝对前缀。
 */
object TermuxEnv {
    /** 实际包名（applicationId）；所有路径都以它为准，不再写死。 */
    fun pkgName(ctx: Context): String = ctx.packageName
    @Volatile private var appCtx: Context? = null

    fun setAppContext(ctx: Context) { appCtx = ctx.applicationContext }
    fun ctx(): Context? = appCtx

    fun prefixDir(ctx: Context): File = File(ctx.filesDir.parentFile, "files/usr")
    fun homeDir(ctx: Context): File = File(ctx.filesDir, "home").apply { mkdirs() }
    fun binDir(ctx: Context): File = File(prefixDir(ctx), "bin")
    fun isInstalled(ctx: Context): Boolean = File(prefixDir(ctx), "bin/bash").exists()

    /** 首次调用时解压 bootstrap（阻塞，约 10-30 秒）；已安装则迁移写死的旧包名。 */
    @Synchronized
    fun ensureInstalled(ctx: Context): Boolean {
        val bash = File(prefixDir(ctx), "bin/bash")
        if (bash.exists()) {
            runCatching {
                if (needsPackageMigration(ctx)) patchAfterInstall(ctx)
                if (!linksHealthy(ctx)) repairLinks(ctx)
                if (!linksHealthy(ctx)) repairBootstrapLibs(ctx)
            }
            return bash.exists()
        }
        if (!install(ctx)) return false
        // bootstrap 的二进制写死 cxyra.term，首次解压后必须迁移到实际 applicationId。
        return runCatching { patchAfterInstall(ctx); true }.getOrDefault(false)
    }

    private fun migrationMarker(ctx: Context): File = File(prefixDir(ctx), ".cxyra-package")

    private fun needsPackageMigration(ctx: Context): Boolean {
        val target = ctx.packageName
        val marker = runCatching {
            migrationMarker(ctx).takeIf { it.isFile }?.readText()?.trim()
        }.getOrNull()
        if (marker == target) return false
        val baked = bakedPackage(ctx)
        return baked == null || baked != target
    }

    /**
     * 解析 SYMLINKS.txt 里的「真实文件」列。
     *
     * 这一列既有相对路径（如 `./lib/libreadline.so.8`），也有**绝对路径**
     * （如 `/data/data/cxyra.term/files/usr/bin/unzip`）。
     *
     * 原来一律用 `File(linkAbs.parentFile, realRel)` 拼接，而 Java 的
     * `File(parent, child)` 在 child 是绝对路径时**不会**忽略 parent，
     * 而是直接接在后面，得到
     * `.../usr/bin/data/data/cxyra.term/files/usr/bin/unzip`
     * 这种根本不存在的路径 —— 于是 bzless / zipinfo / cacert.pem 等
     * 全部变成悬空链接，pip 的 HTTPS 与部分命令随之失效。
     */
    private fun resolveReal(linkAbs: File, realRel: String, prefix: File): File {
        val rel = realRel.trim()
        return when {
            rel.startsWith("/") -> {
                val fixed = rel
                    .replace("/data/user/0/", "/data/data/")
                    .replace("/data/data/com.termux/files/usr", prefix.absolutePath)
                val f = File(fixed)
                if (fixed.startsWith(prefix.absolutePath)) f
                else File(prefix, rel.substringAfterLast("/files/usr/", rel.trimStart('/')))
            }
            else -> File(linkAbs.parentFile, rel.removePrefix("./"))
        }
    }

    /** 抽查几个启动必备的动态库链接是否能解析。 */
    private fun linksHealthy(ctx: Context): Boolean = runCatching {
        val prefix = prefixDir(ctx)
        listOf(
            "lib/libreadline.so.8",
            "lib/libncursesw.so.6",
            "lib/libandroid-support.so",
            "bin/sh",
        ).all { File(prefix, it).exists() }
    }.getOrDefault(true)

    /**
     * 只补符号链接，不重解压 bootstrap（秒级）。
     * 用于「文件都在、链接坏了」这种最常见的不一致状态。
     */
    fun repairLinks(ctx: Context): Boolean = runCatching {
        val prefix = prefixDir(ctx)
        val symlinks = File(prefix, "SYMLINKS.txt")
        if (!symlinks.exists()) return@runCatching false
        val lines = symlinks.readLines().map { it.split("←") }.filter { it.size == 2 }
        repeat(2) {
            lines.forEach { parts ->
                val realRel = parts[0]
                val linkRel = parts[1]
                runCatching {
                    val linkAbs = if (linkRel.startsWith("/")) File(linkRel)
                        else File(prefix, linkRel.removePrefix("./"))
                    if (linkAbs == prefix) return@runCatching
                    val exists = try {
                        android.system.Os.lstat(linkAbs.absolutePath); true
                    } catch (_: Exception) { false }
                    if (exists && !linkAbs.exists()) runCatching { linkAbs.delete() }
                    if (!linkAbs.exists()) {
                        val realAbs = resolveReal(linkAbs, realRel, prefix)
                        if (realAbs.exists()) {
                            linkAbs.parentFile?.mkdirs()
                            android.system.Os.symlink(realAbs.absolutePath, linkAbs.absolutePath)
                        }
                    }
                }
            }
        }
        linksHealthy(ctx)
    }.getOrDefault(false)


    fun install(ctx: Context): Boolean {
        return try {
            val prefix = prefixDir(ctx)
            prefix.mkdirs()
            val zip = File(ctx.cacheDir, "bootstrap.zip")
            ctx.assets.open("bootstrap-aarch64.zip").use { input -> zip.outputStream().use { input.copyTo(it) } }
            // 解压
            val stage = File(ctx.cacheDir, "bootstrap_stage").apply { deleteRecursively(); mkdirs() }
            java.util.zip.ZipInputStream(zip.inputStream()).use { zis ->
                var e = zis.nextEntry
                val buf = ByteArray(65536)
                while (e != null) {
                    val f = File(stage, e.name)
                    if (e.isDirectory) { f.mkdirs() } else {
                        f.parentFile?.mkdirs()
                        f.outputStream().use { fos ->
                            var n: Int
                            while (zis.read(buf).also { n = it } > 0) fos.write(buf, 0, n)
                        }
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
            // stage/usr -> files/usr（覆盖移动）
            val stageUsr = File(stage, "usr")
            if (stageUsr.isDirectory && !prefix.exists()) {
                if (!stageUsr.renameTo(prefix)) {
                    stageUsr.copyRecursively(prefix, overwrite = true)
                }
            } else {
                stageUsr.copyRecursively(prefix, overwrite = true)
            }
            // 可执行位
            prefix.walkTopDown().forEach { f ->
                if (f.isFile && (f.path.contains("/bin/") || f.path.contains("/lib/"))) {
                    f.setExecutable(true, false)
                    f.setReadable(true, false)
                }
            }
            // 符号链接：usr/SYMLINKS.txt 每行 "绝对链接路径←相对目标"
            val symlinks = File(prefix, "SYMLINKS.txt")
            if (symlinks.exists()) {
                // 行格式：真实文件(相对) ← 要创建的链接(绝对/相对 PREFIX)。跑两遍保证链式 .so 就绪
                val lines = symlinks.readLines().map { it.split("←") }.filter { it.size == 2 }
                repeat(2) {
                    lines.forEach { parts ->
                        val realRel = parts[0]
                        val linkRel = parts[1]
                        runCatching {
                            val linkAbs = if (linkRel.startsWith("/")) File(linkRel)
                                else File(prefix, linkRel.removePrefix("./"))
                            if (linkAbs == prefix) return@runCatching
                            /*
                             * File.exists() 会**跟随符号链接**：目标不存在时返回 false，
                             * 即使链接的目录项本身还在。于是坏链接被当成「不存在」，
                             * 接着 Os.symlink 因 EEXIST 抛错并被 runCatching 吞掉 ——
                             * 坏链接永远修不回来。
                             * 用 lstat 判断目录项，悬空先删再建。
                             */
                            val exists = try {
                                android.system.Os.lstat(linkAbs.absolutePath); true
                            } catch (_: Exception) { false }
                            if (exists && !linkAbs.exists()) runCatching { linkAbs.delete() }
                            if (!linkAbs.exists()) {
                                val realAbs = resolveReal(linkAbs, realRel, prefix)
                                // 目标不存在就不建链：SYMLINKS.txt 里本身有失效条目
                                if (realAbs.exists()) {
                                    linkAbs.parentFile?.mkdirs()
                                    android.system.Os.symlink(realAbs.absolutePath, linkAbs.absolutePath)
                                }
                            }
                        }
                    }
                }
            }
            homeDir(ctx).mkdirs()
            File(prefix, "tmp").mkdirs()
            DnsProxy.writeAptConf(prefix)
            // git FUSE dubious ownership 修复：全局放行所有目录
            runCatching {
                val gc = File(homeDir(ctx), ".gitconfig")
                if (!gc.exists()) gc.writeText("[safe]\n\tdirectory = *\n\tdirectory = /storage/emulated/0/**\n\tdirectory = /sdcard/**\n")
            }
            zip.delete()
            stage.deleteRecursively()
            File(prefix, "bin/bash").exists()
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 修 bootstrap 的 soname 符号链接。
     *
     * 现象：`CANNOT LINK EXECUTABLE ".../bin/bash": library "libreadline.so.8" not found`。
     * 根因不是「库没装」，而是**缺少 SONAME 软链**：包里有 `libreadline.so.8.1`，
     * 但 `libreadline.so.8` 这条链在解压/搬迁/恢复数据后可能丢（链是绝对路径，
     * 目标也必须存在）。这里按目录里实际存在的版本文件把链补回来。
     */
    fun repairBootstrapLibs(ctx: Context): Int {
        val lib = File(prefixDir(ctx), "lib")
        if (!lib.isDirectory) return 0
        val versioned = Regex("^(lib.+\\.so)\\.(\\d+)(\\.\\d+)+$")
        var fixed = 0
        for (f in lib.listFiles().orEmpty()) {
            val m = versioned.find(f.name) ?: continue
            if (!f.isFile) continue
            val soname = "${m.groupValues[1]}.${m.groupValues[2]}"   // libX.so.8
            val link = File(lib, soname)
            if (link.exists()) continue
            runCatching {
                java.nio.file.Files.createSymbolicLink(link.toPath(), f.toPath())
                fixed++
            }
        }
        return fixed
    }

    /** shell 工具用的环境变量（termux 风格）。 */
    fun shellEnv(): Array<String> {
        val ctx = ctx() ?: return emptyArray()
        val prefix = prefixDir(ctx).absolutePath
        val ld = File(prefix, "lib/libtermux-exec.so")
        val path = "$prefix/bin:/system/bin:/system/xbin:/vendor/bin"
        val list = mutableListOf(
            "PATH=$path",
            "LD_LIBRARY_PATH=$prefix/lib",
            "PREFIX=$prefix",
            "HOME=" + homeDir(ctx).absolutePath,
            "TMPDIR=" + File(prefix, "tmp").absolutePath,
            "LANG=en_US.UTF-8",
            "SHELL=" + File(prefix, "bin/bash").absolutePath,
            "GIT_CONFIG_GLOBAL=" + File(homeDir(ctx), ".gitconfig").absolutePath,
            "EXTERNAL_STORAGE=/storage/emulated/0",
            "http_proxy=http://127.0.0.1:8118",
            "https_proxy=http://127.0.0.1:8118",
            "HTTP_PROXY=http://127.0.0.1:8118",
            "HTTPS_PROXY=http://127.0.0.1:8118",
            "no_proxy=127.0.0.1,localhost",
            // node/npm 的 OpenSSL 配置目录是编译期写死的，包名变了要用环境变量指到新前缀
            "OPENSSL_CONF=" + File(prefix, "etc/tls/openssl.cnf").absolutePath,
        )
        if (ld.exists()) list.add("LD_PRELOAD=$ld")
        return list.toTypedArray()
    }

    /** apt/dpkg 安装后跑一遍：把新装包里的 com.termux 路径等长补丁掉。 */
    fun ctx2(): Context? = ctx()
    fun ensureInstalledSafely(): Boolean = runCatching { ctx()?.let { ensureInstalled(it) } ?: false }.getOrDefault(false)
    fun patchAfterInstallSafely() { runCatching { ctx()?.let { patchAfterInstall(it) } } }

    fun patchAfterInstall(ctx: Context) {
        val prefix = prefixDir(ctx)
        val target = ctx.packageName
        val tokens = listOf("com.termux", "cxyra.term", "cxyra.tool", "cxyra.agent", "cxyra.sheng").filter { it != target }
        prefix.walkTopDown().forEach { f ->
            if (!f.isFile || f.length() == 0L || f.length() > 50_000_000L) return@forEach
            runCatching {
                val bb = f.readBytes()
                val isText = !bb.take(8192).contains(0.toByte())
                if (isText) {
                    // 文本：任意长度都能重写（shebang、apt 配置、脚本里的绝对路径）
                    val text = String(bb, Charsets.UTF_8)
                    var nt = text
                    tokens.forEach { tok -> nt = nt.replace(tok, target) }
                    if (nt != text) f.writeText(nt)
                } else {
                    // 二进制：只能等长替换，长度不同一律跳过，避免把 ELF 写坏
                    var changed = false
                    tokens.filter { it.length == target.length }.forEach { tok ->
                        val old = tok.toByteArray()
                        val new = target.toByteArray()
                        var pos = 0
                        while (pos <= bb.size - old.size) {
                            var match = true
                            for (j in old.indices) if (bb[pos + j] != old[j]) { match = false; break }
                            if (match) {
                                System.arraycopy(new, 0, bb, pos, old.size)
                                pos += old.size
                                changed = true
                            } else pos++
                        }
                    }
                    if (changed) f.writeBytes(bb)
                }
            }
        }
        if (File(prefix, "bin/bash").exists() && !needsPackageMigration(ctx)) {
            runCatching { migrationMarker(ctx).writeText(target + "\n") }
        }
    }

    /** 诊断：bootstrap 二进制里写死的前缀包名（与当前包名不一致时终端会部分工具异常）。 */
    fun bakedPackage(ctx: Context): String? = runCatching {
        val bash = File(prefixDir(ctx), "bin/bash")
        if (!bash.exists()) return@runCatching null
        val bytes = bash.readBytes()
        val needle = "/data/data/".toByteArray()
        var i = 0
        while (i <= bytes.size - needle.size) {
            var m = true
            for (j in needle.indices) if (bytes[i + j] != needle[j]) { m = false; break }
            if (m) {
                val sb = StringBuilder()
                var k = i + needle.size
                while (k < bytes.size && (bytes[k].toInt().toChar().isLetterOrDigit() || bytes[k].toInt().toChar() == '.')) {
                    sb.append(bytes[k].toInt().toChar()); k++
                }
                if (sb.isNotEmpty()) return@runCatching sb.toString()
            }
            i++
        }
        null
    }.getOrNull()
}
