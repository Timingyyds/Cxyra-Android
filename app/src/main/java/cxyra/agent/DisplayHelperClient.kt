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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 虚拟屏客户端（对照 mika-agent 的 ti.ming.AgentDisplayClient）。
 *
 * 不再去 dumpsys 里"发现"别人的虚拟屏，而是：
 * - 经已配对的无线调试以 shell 身份拉起 app_process 助手（ti.ming.PhoneHelperMain）；
 * - 助手用 shell 权限自己 createVirtualDisplay，并通过 localhost 回报真实 displayId；
 * - 画面由 ImageReader 直接编码回传（不依赖 screencap 和 display token）；
 * - 打开 App / 点击 / 滑动 / 按键全部发给助手，由它在该屏上执行（injectInputEvent）。
 *
 * 这样即使系统重建显示、displayId 变化，也不会出现"id 失效 / 截图全白"。
 */
object DisplayHelperClient {

    var frame by mutableStateOf<Bitmap?>(null)
        private set
    var displayId by mutableStateOf(-1)
        private set
    var width by mutableStateOf(0)
        private set
    var height by mutableStateOf(0)
        private set
    var lastError by mutableStateOf("")
        private set
    var lastResult by mutableStateOf("")
        private set

    private val starting = AtomicBoolean(false)
    private val writeLock = Any()
    private var server: ServerSocket? = null
    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null
    private var token = ""
    private var readerThread: Thread? = null
    @Volatile private var pending: CompletableDeferred<String>? = null

    fun isRunning(): Boolean = displayId > 0 && socket?.isClosed == false

    /** 启动助手并等它建好屏：有 root 直接 su，没 root 才走无线调试。 */
    suspend fun start(ctx: Context): Boolean = withContext(Dispatchers.IO) { startInternal(ctx) }

    private suspend fun startInternal(ctx: Context): Boolean {
        if (isRunning()) return true
        if (!starting.compareAndSet(false, true)) {
            repeat(60) {
                if (isRunning()) return true
                delay(250)
            }
            return isRunning()
        }
        try {
            lastError = ""
            runCatching { java.io.File(ctx.filesDir, "display.log").writeText("") }
            val rooted = RootShell.available()
            trace(ctx, "start rooted=$rooted connected=${WirelessDebug.isConnected()}")
            if (rooted) {
                // 设备已 root：直接以 shell 身份拉起助手，1~2 秒建屏，不依赖无线调试。
                val out = RootShell.exec("pkill -f 'cxyra:display'", 5_000)
                trace(ctx, "pkill(root) out=${out.take(120)}")
            } else {
                if (!WirelessDebug.isConnected()) {
                    lastError = "无线调试未连接，且本机没有 root，无法拉起虚拟屏助手"
                    return false
                }
                // 旧助手在 App 重启后会因为 socket 断开自行退出，这里不再多跑一条 pkill，
                // 避免白等 1~5 秒的 adb shell。
            }
            val srv = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
            server = srv
            val port = srv.localPort
            val tok = randomToken()
            token = tok
            val accepted = CompletableDeferred<Socket>()
            Thread({
                runCatching {
                    srv.soTimeout = 20_000
                    accepted.complete(srv.accept())
                }.onFailure { if (!accepted.isCompleted) accepted.completeExceptionally(it) }
            }, "cxyra-helper-accept").apply { isDaemon = true; start() }

            val apk = ctx.applicationInfo.sourceDir
            val uid = android.os.Process.myUid()
            val helper = "echo '$tok' | CLASSPATH='$apk' app_process /system/bin " +
                "--nice-name='cxyra:display' ti.ming.PhoneHelperMain $port $uid"
            val launched = if (rooted) {
                val out = RootShell.execAsUser(2000, "$helper >/dev/null 2>&1 &")
                trace(ctx, "helper via root out=${out.take(200)}")
                true
            } else {
                WirelessDebug.startHeldShell(helper) { detail ->
                    trace(ctx, "helper shell: $detail")
                }
            }
            if (!launched) {
                lastError = "无法启动虚拟屏助手进程"
                trace(ctx, "launch failed: $lastError")
                return false
            }
            val s = withTimeoutOrNull(22_000) { accepted.await() }
            if (s == null) {
                lastError = "助手连接超时（app_process 可能被系统拒绝）"
                trace(ctx, "accept timeout")
                return false
            }
            trace(ctx, "helper connected")
            socket = s
            s.tcpNoDelay = true
            s.soTimeout = 9_000
            input = DataInputStream(s.getInputStream())
            output = DataOutputStream(s.getOutputStream())

            val hello = readJson() ?: run {
                lastError = "助手握手失败"
                return false
            }
            if (!tok.equals(hello.optString("token"))) {
                lastError = "助手 token 校验失败"
                return false
            }
            writeJson(JSONObject().put("ok", true))
            val ready = readJson() ?: run {
                lastError = "助手未回报 ready"
                return false
            }
            if (ready.optString("ev") != "ready") {
                lastError = "助手建屏失败：${ready.optString("ev")}"
                return false
            }
            displayId = ready.optInt("display", -1)
            width = ready.optInt("width", 0)
            height = ready.optInt("height", 0)
            trace(ctx, "ready display=$displayId ${width}x$height")
            if (displayId <= 0) {
                lastError = "助手建屏失败：无效 displayId"
                return false
            }
            s.soTimeout = 0
            runCatching { server?.close() }
            server = null
            startReader()
            return true
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            trace(ctx, "start failed: ${t.javaClass.simpleName}: ${t.message}")
            runCatching { socket?.close() }
            socket = null
            return false
        } finally {
            starting.set(false)
        }
    }

    fun stop() {
        displayId = -1
        runCatching { output?.let { writeJson(JSONObject().put("cmd", "release")) } }
        runCatching { socket?.close() }
        runCatching { server?.close() }
        socket = null
        server = null
        input = null
        output = null
        frame = null
        pending = null
    }

    /** 在虚拟屏打开应用；助手会先 force-stop 主屏同实例再新建任务。 */
    suspend fun openApp(pkg: String, userId: Int = -1, timeoutMs: Long = 12_000): String {
        if (!isRunning()) return "虚拟屏助手未运行"
        val wait = CompletableDeferred<String>()
        pending = wait
        val sent = writeJson(JSONObject().put("cmd", "open").put("pkg", pkg).put("user", userId))
        if (!sent) {
            pending = null
            return "发送启动命令失败"
        }
        return withTimeoutOrNull(timeoutMs) { wait.await() }
            ?: lastError.ifBlank { "启动结果未知" }
    }

    /**
     * 执行一条手势命令并等待助手回执。
     * 以前只判断“命令是否写进 socket”，助手没执行也会被当成成功，
     * 于是出现“AI 以为点了、屏幕没反应”。现在必须收到 status=ok 才算成功。
     */
    private suspend fun execGesture(o: JSONObject, timeoutMs: Long = 4_000): String {
        if (!isRunning()) return "虚拟屏助手未运行"
        // 上一条命令还没回执：短暂等到它结束（最多 600ms），避免 pending 被覆盖。
        var waited = 0
        while (pending != null && waited < 600) {
            kotlinx.coroutines.delay(30)
            waited += 30
        }
        if (pending != null) pending = null
        val wait = CompletableDeferred<String>()
        pending = wait
        if (!writeJson(o)) {
            pending = null
            return "发送命令失败"
        }
        return withTimeoutOrNull(timeoutMs) { wait.await() }
            ?: run { pending = null; lastError.ifBlank { "命令执行超时" } }
    }

    suspend fun tapAck(x: Int, y: Int): String =
        execGesture(JSONObject().put("cmd", "tap").put("x", x).put("y", y))

    suspend fun swipeAck(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): String =
        execGesture(JSONObject().put("cmd", "swipe")
            .put("x1", x1).put("y1", y1).put("x2", x2).put("y2", y2)
            .put("ms", ms.coerceIn(50, 3000)))

    suspend fun keyAck(code: Int): String =
        execGesture(JSONObject().put("cmd", "key").put("code", code))

    fun tap(x: Int, y: Int): Boolean =
        writeJson(JSONObject().put("cmd", "tap").put("x", x).put("y", y))

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): Boolean =
        writeJson(
            JSONObject().put("cmd", "swipe")
                .put("x1", x1).put("y1", y1).put("x2", x2).put("y2", y2)
                .put("ms", ms.coerceIn(50, 3000))
        )

    fun key(code: Int): Boolean =
        writeJson(JSONObject().put("cmd", "key").put("code", code))

    private fun startReader() {
        readerThread?.interrupt()
        readerThread = Thread({
            val ins = input
            try {
                while (true) {
                    if (ins == null) break
                    val type = ins.readByte()
                    val len = ins.readInt()
                    if (len < 0 || len > 8 * 1024 * 1024) break
                    val data = ByteArray(len)
                    ins.readFully(data)
                    if (type.toInt() == 1) {
                        val bmp = BitmapFactory.decodeByteArray(data, 0, len) ?: continue
                        frame = bmp
                    } else if (type.toInt() == 2) {
                        val o = JSONObject(String(data, Charsets.UTF_8))
                        when (o.optString("ev")) {
                            "result" -> {
                                val status = o.optString("status")
                                val cmd = o.optString("cmd")
                                lastResult = "$status:$cmd"
                                if (status != "ok") {
                                    lastError = o.optString("detail").ifBlank { lastResult }
                                }
                                pending?.complete(lastResult)
                                pending = null
                            }
                            "status" -> {
                                displayId = o.optInt("display", displayId)
                                width = o.optInt("width", width)
                                height = o.optInt("height", height)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.d("CxyraDisplay", "reader ended: ${t.message}")
            } finally {
                if (displayId > 0) {
                    displayId = -1
                    lastError = "虚拟屏助手连接已断开"
                }
                pending?.complete("虚拟屏助手连接已断开")
                pending = null
            }
        }, "cxyra-display-reader").apply { isDaemon = true; start() }
    }

    private fun readJson(): JSONObject? = try {
        val ins = input ?: return null
        if (ins.readByte().toInt() != 2) return null
        val len = ins.readInt()
        if (len <= 0 || len > 1024 * 1024) return null
        val data = ByteArray(len)
        ins.readFully(data)
        JSONObject(String(data, Charsets.UTF_8))
    } catch (t: Throwable) {
        null
    }

    private fun writeJson(o: JSONObject): Boolean = synchronized(writeLock) {
        val out = output ?: return false
        return try {
            val data = o.toString().toByteArray(Charsets.UTF_8)
            out.writeByte(2)
            out.writeInt(data.size)
            out.write(data)
            out.flush()
            true
        } catch (t: Throwable) {
            lastError = "发送命令失败：${t.message}"
            false
        }
    }

    private fun trace(ctx: Context, msg: String) {
        android.util.Log.d("CxyraDisplay", msg)
        runCatching {
            java.io.File(ctx.filesDir, "display.log").appendText("${System.currentTimeMillis()} $msg\n")
        }
    }

    private fun randomToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val sb = StringBuilder()
        for (b in bytes) sb.append(String.format("%02x", b))
        return sb.toString()
    }
}