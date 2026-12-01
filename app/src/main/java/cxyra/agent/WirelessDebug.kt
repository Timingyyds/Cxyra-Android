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
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.Random
import java.util.concurrent.TimeUnit

/**
 * 无线调试（设备端 ADB）：
 * - 无障碍服务读取系统「使用配对码配对设备」里的 6 位配对码与端口；
 * - 用 libadb 在本机完成配对 + TLS 连接，连接后可用 shell 控制本机；
 * - 连接时的系统授权弹窗由无障碍自动点「允许」。
 */
object WirelessDebug {
    var status by mutableStateOf("未连接")
        private set
    var detail by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var connected by mutableStateOf(false)
        private set
    var pairingCode by mutableStateOf("")
        private set
    var pairingPort by mutableStateOf(0)
        private set
    /** 读到配对码/端口后自动配对。 */
    var autoPair by mutableStateOf(true)
    /** 正在等待系统 ADB 授权弹窗（只有此时无障碍才会去点“允许”）。 */
    @Volatile var expectAuth: Boolean = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var manager: Manager? = null
    private var appCtx: Context? = null
    /** 配对接口用的主机（来自配对弹窗），连接时用同一主机。 */
    private var host: String = "127.0.0.1"
    /** 无线调试主页面里的连接端口（与配对端口不同）。 */
    private var connectPort: Int = 0
    private var lastAttemptAt = 0L
    @Volatile private var autoPairing = false
    private val shellLock = Any()
    private val prefsName = "cxyra_wireless"

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun isConnected(): Boolean = connected

    /* ---------------- ADB shell（供 AI 工具调用） ---------------- */

    /** 执行一条 adb shell 命令，串行、带超时与输出上限。 */
    suspend fun shellCommand(command: String, timeoutMs: Long = 20_000): String =
        kotlinx.coroutines.withContext(Dispatchers.IO) { shellNow(command, timeoutMs) }

    private fun shellNow(command: String, timeoutMs: Long = 20_000): String = synchronized(shellLock) {
        val m = manager ?: throw IllegalStateException("无线调试未连接：请先在权限设置里完成配对")
        if (!connected) throw IllegalStateException("无线调试未连接：请先在权限设置里完成配对")
        val stream = m.openStream("shell:$command")
        val out = java.io.ByteArrayOutputStream()
        val worker = Thread {
            try {
                val buf = ByteArray(4096)
                while (true) {
                    val n = stream.read(buf, 0, buf.size)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 512 * 1024) break
                }
            } catch (_: Throwable) {
            }
        }
        worker.start()
        worker.join(timeoutMs)
        runCatching { stream.close() }
        out.toString("UTF-8")
    }

    /**
     * 在现有 ADB 连接上开一条常驻 shell 流（如 app_process 虚拟屏助手），并保持流一直打开。
     *
     * 不能新建第二条连接：adbd/libadb 对同机多连接支持不稳定，实测会直接失败。
     * 也不能用 [shellCommand]：它会超时并主动关闭流，adbd 随即杀掉整条命令的后台进程。
     */
    fun startHeldShell(command: String, onEnd: (String) -> Unit = {}): Boolean {
        val m = manager ?: return false
        if (!connected) return false
        Thread({
            var stream: io.github.muntashirakon.adb.AdbStream? = null
            try {
                // 助手运行期间不能有 socket 读超时，否则流会被 20s 超时切断。
                m.setTimeout(0, TimeUnit.SECONDS)
                val s = m.openStream("shell:$command")
                stream = s
                val buf = ByteArray(4096)
                while (true) {
                    val n = s.read(buf, 0, buf.size)
                    if (n <= 0) break
                }
            } catch (t: Throwable) {
                onEnd("常驻命令流结束：${t.message ?: t.javaClass.simpleName}")
            } finally {
                runCatching { stream?.close() }
            }
        }, "cxyra-held-shell").apply {
            isDaemon = true
            start()
        }
        return true
    }

    /** 用 adb 或 root 把无障碍服务写回开启状态（应用被重启/被系统关闭后自愈）。 */
    fun ensureAccessibility(ctx: Context) {
        scope.launch {
            runCatching {
                val comp = "${ctx.packageName}/${CxyraAccessibilityService::class.java.name}"
                val current = Settings.Secure.getString(
                    ctx.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                ).orEmpty().removePrefix("null").trim()
                if (current.split(':').any { it.equals(comp, ignoreCase = true) }) return@runCatching
                val merged = if (current.isBlank()) comp else "$current:$comp"
                if (RootShell.available()) {
                    RootShell.exec(
                        "settings put secure enabled_accessibility_services '$merged'; " +
                            "settings put secure accessibility_enabled 1",
                    )
                    android.util.Log.d("CxyraWdbg", "accessibility re-enabled via root")
                    return@runCatching
                }
                if (!connected) return@runCatching
                shellNow("settings put secure enabled_accessibility_services '$merged'")
                shellNow("settings put secure accessibility_enabled 1")
                android.util.Log.d("CxyraWdbg", "accessibility re-enabled: $merged")
            }
        }
    }

    /** 连接后做一次 shell 自检，确认 AI 工具可以正常执行命令。 */
    private fun verifyShell() {
        scope.launch {
            runCatching {
                val model = shellNow("getprop ro.product.model", 8_000).trim()
                android.util.Log.d("CxyraWdbg", "shell ok: model=$model")
            }.onFailure {
                android.util.Log.w("CxyraWdbg", "shell failed: ${it.message}")
            }
        }
    }

    /** 应用启动时恢复上次已配对的连接（并在连接成功后自愈无障碍）。 */
    fun connectPersisted(ctx: Context) {
        val sp = ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        if (!sp.getBoolean("paired", false)) return
        // 无线调试的 adbd 只监听本机；历史保存的局域网 IP 会随 Wi-Fi 变化而失效。
        host = "127.0.0.1"
        connectPort = sp.getInt("port", 0)
        scope.launch {
            runCatching {
                val app = ctx.applicationContext
                val m = manager ?: createManager(app).also { manager = it }
                m.setHostAddress(host)
                m.setTimeout(8, TimeUnit.SECONDS)
                var ok = false
                // root 下直接问 adbd 当前 tls_port（端口每次开机都可能变）；没有 root 才试旧端口/NSD。
                val tlsPort = rootTlsPort()
                val candidates = if (tlsPort > 0) listOf(tlsPort)
                else listOfNotNull(connectPort.takeIf { it > 0 })
                for (p in candidates) {
                    if (m.connect(host, p)) {
                        ok = true
                        connectPort = p
                        break
                    }
                }
                if (!ok) ok = m.autoConnect(app, 8_000)
                connected = ok
                if (ok) {
                    status = "已连接无线调试"
                    detail = "$host:$connectPort"
                    sp.edit().putString("host", host).putInt("port", connectPort).apply()
                    ensureAccessibility(app)
                    verifyShell()
                    android.util.Log.d("CxyraWdbg", "restored connection $host:$connectPort")
                }
            }
        }
    }

    /** 从 adbd 状态里拿无线调试端口（需要 root）。 */
    private fun rootTlsPort(): Int {
        if (!RootShell.available()) return 0
        val out = RootShell.exec("dumpsys adb", 6_000)
        return Regex("tls_port=(\\d+)").find(out)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    private class Manager(
        private val key: PrivateKey,
        private val cert: Certificate,
    ) : AbsAdbConnectionManager() {
        init {
            setApi(Build.VERSION.SDK_INT)
            setHostAddress("127.0.0.1")
            setTimeout(20, TimeUnit.SECONDS)
            setThrowOnUnauthorised(false)
        }
        override fun getPrivateKey(): PrivateKey = key
        override fun getCertificate(): Certificate = cert
        override fun getDeviceName(): String = "Cxyra"
    }

    fun isAccessibilityEnabled(ctx: Context): Boolean {
        val expected = "${ctx.packageName}/${CxyraAccessibilityService::class.java.name}"
        val enabled = Settings.Secure.getString(
            ctx.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun openAccessibilitySettings(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** 打开无线调试页面（部分机型只能到开发者选项）。 */
    fun openWirelessSettings(ctx: Context) {
        val candidates = listOf(
            "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
            Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        )
        for (action in candidates) {
            val ok = runCatching {
                ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (ok) return
        }
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** 无障碍服务每帧窗口文本回调。 */
    fun onScreenText(text: String) {
        if (text.isEmpty()) return
        val pairingDialog = text.contains("配对码") || text.contains("与设备配对")
        val endpoints = Regex("(\\d{1,3}(?:\\.\\d{1,3}){3})\\s*:\\s*(\\d{2,5})").findAll(text).toList()
        if (pairingDialog) {
            Regex("配对码[^0-9]{0,16}(\\d{6})").find(text)?.let {
                pairingCode = it.groupValues[1]
            } ?: Regex("(?<!\\d)(\\d{6})(?!\\d)").find(text)?.let {
                pairingCode = it.groupValues[1]
            }
            // 配对弹窗是覆盖层，端口在最后；这里必须用弹窗端口，不是主页的连接端口
            endpoints.lastOrNull()?.let {
                host = it.groupValues[1]
                val port = it.groupValues[2].toInt()
                if (port != pairingPort) pairingPort = port
            }
        } else {
            endpoints.lastOrNull()?.let {
                host = it.groupValues[1]
                connectPort = it.groupValues[2].toInt()
            }
        }

        if (autoPair && !busy && !connected && pairingCode.length == 6 && pairingPort > 0) {
            val ctx = appCtx ?: return
            val now = System.currentTimeMillis()
            if (now - lastAttemptAt < 5000) return
            lastAttemptAt = now
            android.util.Log.d("CxyraWdbg", "auto pair host=$host port=$pairingPort code=$pairingCode")
            pairAndConnect(ctx)
        }
    }

    /** 面板里点击“配对并连接”。 */
    fun pairAndConnect(ctx: Context) {
        if (busy) return
        val code = pairingCode
        val port = pairingPort
        if (code.length != 6 || port <= 0) {
            status = "还没有读到配对码"
            detail = "先在系统里点「使用配对码配对设备」，保持弹窗打开"
            return
        }
        busy = true
        status = "正在配对…"
        detail = "port=$port"
        scope.launch {
            try {
                val app = ctx.applicationContext
                val m = manager ?: createManager(app).also { manager = it }
                m.setHostAddress(host)
                val paired = m.pair(pairingPort, code)
                detail = "pair ${host}:${pairingPort} -> $paired"
                if (!paired) {
                    status = "配对失败（配对码或端口不对）"
                    return@launch
                }
                status = "配对成功，正在连接…"
                expectAuth = true
                scope.launch {
                    kotlinx.coroutines.delay(15_000)
                    expectAuth = false
                }
                val ok = if (connectPort > 0) m.connect(host, connectPort) else m.autoConnect(app, 20_000)
                android.util.Log.d("CxyraWdbg", "connect ok=$ok host=$host port=$connectPort")
                connected = ok
                status = if (ok) "已连接无线调试" else "已配对，但连接失败"
                if (ok) {
                    detail = "$host:$connectPort · Android ${Build.VERSION.RELEASE}"
                    app.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
                        .putBoolean("paired", true)
                        .putString("host", host)
                        .putInt("port", connectPort)
                        .apply()
                    ensureAccessibility(app)
                    verifyShell()
                }
            } catch (t: Throwable) {
                status = "失败：${t.message ?: t.javaClass.simpleName}"
                detail = (t.stackTraceToString()).take(500)
            } finally {
                busy = false
                autoPairing = false
            }
        }
    }

    /**
     * 面板里手动填配对码：显式传入配对码 / 配对端口 / 连接端口，完成后回调（是否成功, 说明文字）。
     * connectPort 传 0 时用 autoConnect 让系统自行发现连接端口。
     */
    fun pairWithCode(
        ctx: Context,
        code: String,
        pairingPort: Int,
        connectPort: Int,
        onResult: (Boolean, String) -> Unit,
    ) {
        if (busy) { onResult(false, "正在配对中，请稍候"); return }
        if (code.length != 6 || pairingPort <= 0) {
            onResult(false, "配对码需 6 位，且配对端口必须填写")
            return
        }
        busy = true
        status = "正在配对…"
        detail = "port=$pairingPort"
        scope.launch {
            var ok = false
            var info = ""
            try {
                val app = ctx.applicationContext
                val m = manager ?: createManager(app).also { manager = it }
                m.setHostAddress(host)
                val paired = m.pair(pairingPort, code)
                if (!paired) {
                    info = "配对失败：配对码或端口不对（系统弹窗需保持打开）"
                    status = info
                    return@launch
                }
                status = "配对成功，正在连接…"
                expectAuth = true
                scope.launch {
                    kotlinx.coroutines.delay(15_000)
                    expectAuth = false
                }
                val port = if (connectPort > 0) connectPort else this@WirelessDebug.connectPort
                val linked = if (port > 0) m.connect(host, port) else m.autoConnect(app, 20_000)
                connected = linked
                ok = linked
                info = if (linked) "配对成功，已连接无线调试" else "已配对，但连接失败：可留空连接端口让系统自动发现"
                status = if (linked) "已连接无线调试" else "已配对，但连接失败"
                if (linked) {
                    detail = "$host:$port · Android ${Build.VERSION.RELEASE}"
                    app.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
                        .putBoolean("paired", true)
                        .putString("host", host)
                        .putInt("port", port)
                        .apply()
                    ensureAccessibility(app)
                    verifyShell()
                }
            } catch (t: Throwable) {
                info = "失败：${t.message ?: t.javaClass.simpleName}"
                status = info
            } finally {
                busy = false
                autoPairing = false
                onResult(ok, info)
            }
        }
    }

    /** 无障碍读到配对码后由 UI 侧调用，避免在服务线程里跑网络。 */
    fun consumeAutoPairRequest(): Boolean {
        if (!autoPairing) return false
        autoPairing = false
        return true
    }

    fun disconnect() {
        scope.launch {
            runCatching { manager?.disconnect() }
            connected = false
            status = "已断开"
            detail = ""
        }
    }

    /** 手动重连（供 AI 工具调用）。 */
    suspend fun reconnect(ctx: Context): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        runCatching {
            val app = ctx.applicationContext
            val m = manager ?: createManager(app).also { manager = it }
            m.setHostAddress(host)
            val ok = if (connectPort > 0) m.connect(host, connectPort) else m.autoConnect(app, 15_000)
            connected = ok
            if (ok) {
                status = "已连接无线调试"
                ensureAccessibility(app)
            }
            ok
        }.getOrDefault(false)
    }

    /**
     * 导出本机 adb 身份的公钥行（`<base64> cxyra@android`）。
     * 供 root 写入 /data/misc/adb/adb_keys —— adbd 只认这里登记过的密钥，
     * 登记后连接无需在手机上点「允许 USB 调试」。
     *
     * adb 的 pubkey 编码（与 OpenSSH 不同）：4 字节长度 + "ssh-rsa"，
     * 4 字节长度 + 公钥指数，4 字节长度 + modulus，最后 base64。
     */
    fun publicKeyLine(ctx: Context): String? = runCatching {
        val (key, _) = loadOrCreateIdentity(ctx)
        val rsa = key as? java.security.interfaces.RSAPrivateCrtKey ?: return null
        val pub = java.security.KeyFactory.getInstance("RSA").generatePublic(
            java.security.spec.RSAPublicKeySpec(rsa.modulus, rsa.publicExponent)
        ) as java.security.interfaces.RSAPublicKey

        val out = java.io.ByteArrayOutputStream()
        fun writeLen(n: Int) {
            out.write((n ushr 24) and 0xFF)
            out.write((n ushr 16) and 0xFF)
            out.write((n ushr 8) and 0xFF)
            out.write(n and 0xFF)
        }
        fun writeString(b: ByteArray) {
            writeLen(b.size); out.write(b)
        }
        // BigInteger.toByteArray() 可能带符号前导 0，需去掉
        fun unsigned(v: java.math.BigInteger): ByteArray {
            val a = v.toByteArray()
            return if (a.size > 1 && a[0] == 0.toByte()) a.copyOfRange(1, a.size) else a
        }
        writeString("ssh-rsa".toByteArray(Charsets.US_ASCII))
        writeString(unsigned(pub.publicExponent))
        writeString(unsigned(pub.modulus))

        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP) + " cxyra@android"
    }.getOrNull()

    private fun createManager(ctx: Context): Manager {
        val (key, cert) = loadOrCreateIdentity(ctx)
        return Manager(key, cert)
    }

    /* ---------------- 本机 ADB 身份（RSA 私钥 + 自签证书） ---------------- */

    private fun loadOrCreateIdentity(ctx: Context): Pair<PrivateKey, X509Certificate> {
        val dir = File(ctx.filesDir, "adb").apply { mkdirs() }
        val keyFile = File(dir, "wadb_key.pk8")
        val certFile = File(dir, "wadb_cert.der")
        if (keyFile.exists() && certFile.exists()) {
            runCatching {
                val key = KeyFactory.getInstance("RSA")
                    .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(certFile.inputStream()) as X509Certificate
                return key to cert
            }
        }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val kp = kpg.generateKeyPair()
        val cert = buildCertificate(kp.private as PrivateKey, kp.public)
        keyFile.writeBytes(kp.private.encoded)
        certFile.writeBytes(cert.encoded)
        return kp.private to cert
    }

    private fun buildCertificate(privateKey: PrivateKey, publicKey: java.security.PublicKey): X509Certificate {
        val subject = android.sun.security.x509.X500Name("CN=Cxyra")
        val algorithm = "SHA256withRSA"
        val notBefore = Date()
        val notAfter = Date(System.currentTimeMillis() + 10L * 365 * 24 * 3600 * 1000)
        val extensions = android.sun.security.x509.CertificateExtensions().apply {
            set(
                "SubjectKeyIdentifier",
                android.sun.security.x509.SubjectKeyIdentifierExtension(
                    android.sun.security.x509.KeyIdentifier(publicKey).identifier
                )
            )
        }
        val info = android.sun.security.x509.X509CertInfo().apply {
            set("version", android.sun.security.x509.CertificateVersion(2))
            set(
                "serialNumber",
                android.sun.security.x509.CertificateSerialNumber(Random().nextInt() and Int.MAX_VALUE)
            )
            set(
                "algorithmID",
                android.sun.security.x509.CertificateAlgorithmId(
                    android.sun.security.x509.AlgorithmId.get(algorithm)
                )
            )
            set("subject", android.sun.security.x509.CertificateSubjectName(subject))
            set("key", android.sun.security.x509.CertificateX509Key(publicKey))
            set("validity", android.sun.security.x509.CertificateValidity(notBefore, notAfter))
            set("issuer", android.sun.security.x509.CertificateIssuerName(subject))
            set("extensions", extensions)
        }
        val impl = android.sun.security.x509.X509CertImpl(info)
        impl.sign(privateKey, algorithm)
        return impl
    }
}
