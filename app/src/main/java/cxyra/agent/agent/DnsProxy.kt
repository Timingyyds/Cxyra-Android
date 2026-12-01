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

import android.util.Log
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * 本地 HTTP/CONNECT 代理（127.0.0.1:8118）：
 * 应用 uid 的原生 DNS（getaddrinfo）被网络策略拦截时，
 * 用 Java 解析器（INET，实测可用）代为解析并转发 TCP。
 * apt / curl / git / wget 均通过 http_proxy/https_proxy 走此代理。
 */
object DnsProxy {
    private const val PORT = 8118
    @Volatile private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun start() {
        Log.w("DnsProxy", "start() called")
        if (server?.isBound == true) { Log.w("DnsProxy", "already bound"); return }
        Thread {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress("127.0.0.1", PORT))
                server = ss
                Log.w("DnsProxy", "listening on $PORT")
                while (true) {
                    val client = ss.accept() ?: break
                    pool.execute { handle(client) }
                }
            } catch (e: Throwable) {
                Log.w("DnsProxy", "failed: ${e}")
            }
        }.apply { isDaemon = true; name = "DnsProxy" }.start()
    }

    fun isUp(): Boolean = server?.isBound == true

    private fun handle(client: Socket) {
        runCatching {
            val reader = client.getInputStream().bufferedReader()
            val first = reader.readLine() ?: return
            if (first.startsWith("CONNECT")) {
                // CONNECT host:port HTTP/1.1
                val hostPort = first.split(" ")[1]
                reader.readLine() // headers 读到空行前都丢掉
                while (true) {
                    val l = reader.readLine() ?: break
                    if (l.isEmpty()) break
                }
                val remote = connectRemote(hostPort) ?: run {
                    client.getOutputStream().write(
                        "HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray())
                    client.close(); return
                }
                client.getOutputStream().write(
                    "HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                pipe(client, remote)
            } else {
                // 绝对 URI 的 GET/POST（apt http 源）：重写为相对路径
                val parts = first.split(" ")
                if (parts.size < 2) { client.close(); return }
                val uri = parts[1]
                val hostPort: String
                val newPath: String
                if (uri.startsWith("http://")) {
                    val rest = uri.substring(7)
                    hostPort = rest.substringBefore('/')
                    newPath = "/" + rest.substringAfter('/')
                } else { client.close(); return }
                val headers = StringBuilder()
                while (true) {
                    val l = reader.readLine() ?: break
                    if (l.isEmpty()) break
                    if (l.startsWith("Proxy-", true)) continue
                    headers.append(l).append("\r\n")
                }
                val remote = connectRemote(hostPort) ?: run {
                    client.close(); return
                }
                val method = parts[0]
                remote.getOutputStream().write(
                    "$method $newPath HTTP/1.1\r\nHost: ${hostPort.substringBefore(':')}\r\n".toByteArray())
                remote.getOutputStream().write(headers.toString().toByteArray())
                remote.getOutputStream().write("Connection: close\r\n\r\n".toByteArray())
                // 请求体（若有 Content-Length，透传）
                pipeBidirectionalWithRequest(client, remote, reader)
            }
        }
        runCatching { client.close() }
    }

    private fun connectRemote(hostPort: String): Socket? = runCatching {
        val host = hostPort.substringBefore(':')
        val port = hostPort.substringAfter(':', "443").toInt()
        val s = Socket()
        s.connect(InetSocketAddress(java.net.InetAddress.getByName(host), port), 15000)
        s.soTimeout = 300000
        s
    }.getOrNull()

    private fun pipe(a: Socket, b: Socket) {
        val t1 = Thread { runCatching { a.getInputStream().copyTo(b.getOutputStream()) ; b.shutdownOutput() } }
        val t2 = Thread { runCatching { b.getInputStream().copyTo(a.getOutputStream()) } }
        t1.start(); t2.start()
        t1.join(600_000); t2.join(1000)
        runCatching { a.close() }
        runCatching { b.close() }
    }

    private fun pipeBidirectionalWithRequest(client: Socket, remote: Socket, reader: java.io.BufferedReader) {
        val t1 = Thread {
            runCatching {
                // 已读完头部；剩余请求体由客户端继续发——直接桥接
                client.getInputStream().copyTo(remote.getOutputStream())
                remote.shutdownOutput()
            }
        }
        val t2 = Thread { runCatching { remote.getInputStream().copyTo(client.getOutputStream()) } }
        t1.start(); t2.start()
        t1.join(600_000); t2.join(1000)
        runCatching { client.close() }
        runCatching { remote.close() }
    }

    /** apt 代理配置写到 PREFIX/etc/apt/apt.conf.d/ */
    fun writeAptConf(prefixDir: File) {
        runCatching {
            val d = File(prefixDir, "etc/apt/apt.conf.d")
            d.mkdirs()
            File(d, "99cxyra-proxy").writeText(
                "Acquire::http::Proxy \"http://127.0.0.1:$PORT\";\n" +
                "Acquire::https::Proxy \"http://127.0.0.1:$PORT\";\n")
        }
    }
}
