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
import kotlin.jvm.JvmName
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.ZipInputStream

/**
 * GitHub 接入层：
 *  - OAuth 设备码登录（用户只需在浏览器输入一次性代码，无需 API Key / client secret）
 *  - 登录后以账号身份调用 REST API（AI 工具据此管理仓库）
 *  - 任意公开仓库源码 zip 下载并解压到工作区
 */
object GitHub {
    private const val PREFS = "cxyra_github"
    private const val API = "https://api.github.com"
    private const val DEVICE_CODE_URL = "https://github.com/login/device/code"
    private const val TOKEN_URL = "https://github.com/login/oauth/access_token"

    /** 公开的 OAuth 应用 client_id（授权页会显示为 GitHub CLI），设备码流程不需要 secret。 */
    const val DEFAULT_CLIENT_ID = "178c6fc778ccc68e1d6a"

    private var prefs: SharedPreferences? = null

    var token by mutableStateOf("")
        private set
    var login by mutableStateOf("")
        private set
    var avatarUrl by mutableStateOf("")
        private set
    @get:JvmName("clientIdValue")
    var clientId by mutableStateOf(DEFAULT_CLIENT_ID)
        private set

    val loggedIn: Boolean get() = token.isNotBlank()

    fun init(ctx: Context) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        token = p.getString("token", "") ?: ""
        login = p.getString("login", "") ?: ""
        avatarUrl = p.getString("avatar", "") ?: ""
        clientId = (p.getString("clientId", "") ?: "").ifBlank { DEFAULT_CLIENT_ID }
    }

    fun saveClientId(id: String) {
        clientId = id.trim().ifBlank { DEFAULT_CLIENT_ID }
        prefs?.edit()?.putString("clientId", clientId)?.apply()
    }

    fun logout() {
        token = ""
        login = ""
        avatarUrl = ""
        prefs?.edit()?.remove("token")?.remove("login")?.remove("avatar")?.apply()
    }

    data class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val verificationUri: String,
        val intervalSec: Int,
        val expiresIn: Int,
    )

    /** 第一步：向 GitHub 申请一次性用户代码。 */
    suspend fun startDeviceFlow(scope: String = "repo read:user"): DeviceCode = withContext(Dispatchers.IO) {
        val body = form("client_id" to clientId, "scope" to scope)
        val (status, text) = http(
            "POST", DEVICE_CODE_URL, body, null,
            "application/json", "application/x-www-form-urlencoded", 30_000,
        )
        val json = runCatching { JSONObject(text) }.getOrNull()
            ?: throw IllegalStateException("GitHub 响应异常（HTTP $status）：${text.take(200)}")
        json.optString("error").takeIf { it.isNotBlank() }?.let {
            throw IllegalStateException(errorText(it, json))
        }
        DeviceCode(
            deviceCode = json.optString("device_code"),
            userCode = json.optString("user_code"),
            verificationUri = json.optString("verification_uri").ifBlank { "https://github.com/login/device" },
            intervalSec = json.optInt("interval", 5).coerceAtLeast(1),
            expiresIn = json.optInt("expires_in", 900),
        )
    }

    /** 第二步：轮询等待用户在浏览器完成授权，成功后自动写入令牌与账号信息。 */
    suspend fun awaitDeviceToken(device: DeviceCode, onStatus: (String) -> Unit = {}): Boolean {
        val deadline = System.currentTimeMillis() + device.expiresIn * 1000L
        var interval = device.intervalSec
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val body = form(
                "client_id" to clientId,
                "device_code" to device.deviceCode,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
            )
            val (status, text) = withContext(Dispatchers.IO) {
                http(
                    "POST", TOKEN_URL, body, null,
                    "application/json", "application/x-www-form-urlencoded", 30_000,
                ).let { it.first to it.second }
            }
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (json == null) throw IllegalStateException("授权响应异常（HTTP $status）：${text.take(200)}")
            val access = json.optString("access_token")
            if (access.isNotBlank()) {
                token = access
                val (name, avatar) = withContext(Dispatchers.IO) { fetchUser(access) }
                login = name
                avatarUrl = avatar
                prefs?.edit()
                    ?.putString("token", access)
                    ?.putString("login", name)
                    ?.putString("avatar", avatar)
                    ?.apply()
                return true
            }
            when (json.optString("error")) {
                "authorization_pending" -> onStatus("等待你在浏览器中确认授权…")
                "slow_down" -> { interval += 5; onStatus("请稍候…") }
                "expired_token" -> throw IllegalStateException("设备码已过期，请重新登录")
                "access_denied" -> throw IllegalStateException("你取消了授权")
                else -> throw IllegalStateException(errorText(json.optString("error"), json))
            }
        }
        throw IllegalStateException("授权超时，请重新登录")
    }

    /** 已登录账号信息（GET /user）。 */
    private fun fetchUser(accessToken: String): Pair<String, String> {
        val (status, text) = http("GET", "$API/user", null, accessToken, "application/vnd.github+json", null, 30_000)
        if (status !in 200..299) throw IllegalStateException("读取 GitHub 账号失败（HTTP $status）：${text.take(200)}")
        val o = JSONObject(text)
        return o.optString("login") to o.optString("avatar_url")
    }

    /**
     * 以登录身份调用 GitHub REST API。
     * path 支持 "/user/repos"、"repos/owner/repo/contents/a.txt" 或完整 URL。
     */
    suspend fun api(method: String, path: String, body: String? = null): String = withContext(Dispatchers.IO) {
        val url = if (path.startsWith("http://") || path.startsWith("https://")) path
        else API + "/" + path.trimStart('/')
        val (status, text) = http(
            method.uppercase(), url, body?.takeIf { it.isNotBlank() },
            token.ifBlank { null }, "application/vnd.github+json", "application/json", 60_000,
        )
        if (status !in 200..299) {
            throw IllegalStateException("GitHub API ${method.uppercase()} $path → HTTP $status：${text.take(600)}")
        }
        text
    }

    /**
     * 下载仓库源码 zip 并解压到 [dest]（解压时去掉 zip 顶层的 owner-repo-sha 目录）。
     * 公开仓库无需登录；私有仓库使用已登录令牌。
     */
    suspend fun downloadRepo(
        owner: String,
        repo: String,
        ref: String?,
        dest: File,
        onStatus: (String) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        require(owner.isNotBlank() && repo.isNotBlank()) { "owner/repo 不能为空" }
        onStatus("解析仓库信息…")
        val branch = ref?.trim().orEmpty().ifBlank {
            runCatching { JSONObject(api("GET", "/repos/$owner/$repo")).optString("default_branch") }
                .getOrNull().orEmpty().ifBlank { "main" }
        }
        val url = if (token.isNotBlank()) "$API/repos/$owner/$repo/zipball/$branch"
        else "https://codeload.github.com/$owner/$repo/zip/$branch"
        onStatus("下载 $owner/$repo@$branch …")
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile ?: dest, ".${dest.name}.download.zip")
        try {
            downloadTo(url, tmp)
            onStatus("解压到 ${dest.absolutePath} …")
            if (dest.exists()) dest.deleteRecursively()
            dest.mkdirs()
            unzipInto(tmp, dest)
        } finally {
            runCatching { tmp.delete() }
        }
        dest
    }

    /* ───────────────────────── 内部实现 ───────────────────────── */

    private fun errorText(code: String, json: JSONObject): String {
        val desc = json.optString("error_description")
        val msg = when (code) {
            "device_flow_disabled" -> "该 OAuth 应用未启用设备码登录，请在设置里换一个 Client ID"
            "incorrect_client_credentials" -> "Client ID 无效，请在设置里填写自己的 OAuth App Client ID"
            "unsupported_grant_type" -> "设备码授权方式不可用"
            "bad_verification_code" -> "设备码无效，请重新登录"
            else -> code.ifBlank { "未知错误" }
        }
        return if (desc.isBlank()) msg else "$msg：$desc"
    }

    private fun form(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }

    private fun http(
        method: String,
        urlStr: String,
        body: String?,
        token: String?,
        accept: String,
        contentType: String?,
        timeoutMs: Int,
    ): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 20_000
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Cxyra-App")
                setRequestProperty("Accept", accept)
                token?.let { setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    doOutput = true
                    if (contentType != null) setRequestProperty("Content-Type", contentType)
                }
            }
            if (body != null) conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            status to text
        } finally {
            conn?.disconnect()
        }
    }

    /** 二进制下载：逐跳处理重定向，跨域（api → codeload）时不再携带令牌。 */
    private fun downloadTo(urlStr: String, out: File) {
        var current = urlStr
        var auth: String? = token.ifBlank { null }
        var hop = 0
        while (true) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 180_000
                setRequestProperty("User-Agent", "Cxyra-App")
                setRequestProperty("Accept", "*/*")
                auth?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            val status = conn.responseCode
            if (status in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank() || hop++ > 6) throw IllegalStateException("下载重定向异常（HTTP $status）")
                current = if (location.startsWith("http")) location else URL(URL(current), location).toString()
                if (!current.startsWith(API)) auth = null
                continue
            }
            if (status !in 200..299) {
                val msg = runCatching { conn.errorStream?.bufferedReader()?.readText().orEmpty() }.getOrDefault("")
                conn.disconnect()
                throw IllegalStateException("下载失败（HTTP $status）：${msg.take(200)}")
            }
            out.parentFile?.mkdirs()
            var total = 0L
            conn.inputStream.use { input ->
                FileOutputStream(out).use { fos ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > 512L * 1024 * 1024) throw IllegalStateException("仓库压缩包超过 512MB")
                        fos.write(buf, 0, n)
                    }
                }
            }
            conn.disconnect()
            return
        }
    }

    private fun unzipInto(zip: File, dest: File) {
        val destCanonical = dest.canonicalFile
        var prefix: String? = null
        var files = 0
        var total = 0L
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            var entry = zin.nextEntry
            while (entry != null) {
                val raw = entry.name.replace('\\', '/')
                if (prefix == null) {
                    val idx = raw.indexOf('/')
                    prefix = if (idx > 0) raw.substring(0, idx + 1) else ""
                }
                var name = raw
                val pf = prefix.orEmpty()
                if (pf.isNotEmpty() && name.startsWith(pf)) name = name.removePrefix(pf)
                if (name.isNotBlank()) {
                    val out = File(destCanonical, name).canonicalFile
                    if (out.path != destCanonical.path &&
                        !out.path.startsWith(destCanonical.path + File.separator)
                    ) throw IllegalStateException("压缩包包含越界路径：$name")
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { fos ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = zin.read(buf)
                                if (n <= 0) break
                                total += n
                                if (total > 512L * 1024 * 1024) throw IllegalStateException("仓库解压后超过 512MB")
                                fos.write(buf, 0, n)
                            }
                        }
                        files++
                        if (files > 50_000) throw IllegalStateException("仓库文件数超过 50000")
                    }
                }
                zin.closeEntry()
                entry = zin.nextEntry
            }
        }
    }
}
