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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object BrowserRuntime {
    data class NetEntry(
        val id: Int,
        val method: String,
        val url: String,
        val status: Int,
        val mime: String,
        val size: Int,
        val body: String,
        val source: String,
        val type: String,
        val headers: String,
        val ts: Long,
    )

    data class Snapshot(
        val ready: Boolean,
        val url: String,
        val title: String,
        val loading: Boolean,
        val progress: Int,
        val networkVersion: Int,
        val consoleVersion: Int,
    )

    data class FetchResult(
        val status: Int,
        val mime: String,
        val bytes: Int,
        val text: String,
        val truncated: Boolean,
    )

    data class DownloadResult(
        val path: String,
        val bytes: Long,
        val mime: String,
        val preview: String,
    )

    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val netLock = Any()
    private val consoleLock = Any()
    private val network = ArrayDeque<NetEntry>()
    private val consoleLines = ArrayDeque<String>()

    @Volatile private var appCtx: Context? = null
    @Volatile private var webViewRef: WebView? = null
    @Volatile private var netSeq = 0
    @Volatile private var netVersion = 0
    @Volatile private var consoleVersion = 0
    @Volatile var currentUrl: String = "about:blank"
        private set
    @Volatile var currentTitle: String = ""
        private set
    @Volatile var loading: Boolean = false
        private set
    @Volatile var progress: Int = 0
        private set

    /** 最近一次导航失败的原因（本地文件不存在、路径是目录等）。 */
    @Volatile var lastNavigateError: String = ""
        private set

    /** 最近一次截图路径（识图工具未传 path 时默认分析它）。 */
    @Volatile var lastShotPath: String = ""
        private set

    @Volatile var onShowRequest: (() -> Unit)? = null
    @Volatile var onStateChanged: (() -> Unit)? = null
    /** 仅截图等必须真实渲染的场景：请求把共享 WebView 挂到可见容器。 */
    @Volatile var onNeedVisible: (() -> Unit)? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        if (webViewRef == null) {
            main.post { createWebView(ctx.applicationContext) }
        }
    }

    /** 浏览器当前画面快照（供面板内实时渲染；在 IO 线程抓取，不阻塞 UI）。 */
    suspend fun liveFrame(): android.graphics.Bitmap? = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext null
        if (wv.width <= 0 || wv.height <= 0) return@withContext null
        runCatching { captureViewport(wv) }.getOrNull()
    }

    /** 面板画面尺寸：优先真实 WebView 尺寸。 */
    fun viewportSize(): Pair<Int, Int>? {
        val wv = webViewRef ?: return null
        if (wv.width <= 0 || wv.height <= 0) return null
        return wv.width to wv.height
    }

    fun requestShow() {
        onShowRequest?.invoke()
    }

    fun ensureVisible() {
        onNeedVisible?.invoke()
    }

    /** 等待 WebView 真正挂载并有尺寸（截图前必须满足，否则 draw 出来是空白）。 */
    suspend fun awaitVisible(timeoutMs: Long = 3000): Boolean {
        var waited = 0L
        while (waited < timeoutMs) {
            val wv = webViewRef
            if (wv != null && wv.isAttachedToWindow && wv.width > 0 && wv.height > 0) return true
            delay(120)
            waited += 120
        }
        val wv = webViewRef
        return wv != null && wv.isAttachedToWindow && wv.width > 0 && wv.height > 0
    }

    fun snapshot(): Snapshot = Snapshot(
        ready = webViewRef != null,
        url = currentUrl,
        title = currentTitle,
        loading = loading,
        progress = progress,
        networkVersion = netVersion,
        consoleVersion = consoleVersion,
    )

    fun webView(ctx: Context): WebView {
        val existing = webViewRef
        if (existing != null) return existing
        appCtx = ctx.applicationContext
        return createWebView(ctx.applicationContext)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(ctx: Context): WebView {
        webViewRef?.let { return it }
        val wv = WebView(ctx)
        WebView.setWebContentsDebuggingEnabled(true)
        wv.setBackgroundColor(Color.WHITE)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            allowFileAccess = true
            allowContentAccess = true
            allowFileAccessFromFileURLs = true
            allowUniversalAccessFromFileURLs = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(NetBridge, "CxyraNet")

        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                currentUrl = url ?: currentUrl
                loading = true
                progress = 0
                notifyChanged()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                currentUrl = url ?: currentUrl
                currentTitle = view.title.orEmpty()
                loading = false
                progress = 100
                injectHook(view)
                CookieManager.getInstance().flush()
                notifyChanged()
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                injectHook(view)
                view.evaluateJavascript(VIEWPORT_JS, null)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                if (!url.isNullOrBlank()) currentUrl = url
                notifyChanged()
            }


            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) {
                    loading = false
                    notifyChanged()
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: android.webkit.SslErrorHandler,
                error: android.net.http.SslError,
            ) {
                handler.proceed()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return !(url.startsWith("http://") || url.startsWith("https://") ||
                    url.startsWith("about:") || url.startsWith("file://"))
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): android.webkit.WebResourceResponse? {
                val url = request.url.toString()
                if (url.startsWith("http")) {
                    val headers = runCatching {
                        JSONObject(request.requestHeaders).toString().take(2000)
                    }.getOrDefault("")
                    addNet(
                        method = request.method,
                        url = url,
                        status = 0,
                        mime = "",
                        body = "",
                        source = "request",
                        type = classify(url, request.isForMainFrame, ""),
                        headers = headers,
                    )
                }
                return null
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress = newProgress
                loading = newProgress < 100
                notifyChanged()
            }

            override fun onConsoleMessage(msg: android.webkit.ConsoleMessage): Boolean {
                val line = "[${msg.messageLevel().name.lowercase()}] ${msg.message()} (${msg.sourceId()}:${msg.lineNumber()})"
                synchronized(consoleLock) {
                    consoleLines.addLast(line.take(4000))
                    while (consoleLines.size > 300) consoleLines.removeFirst()
                    consoleVersion++
                }
                notifyChanged()
                return true
            }

        }

        wv.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            io.launch {
                val result = runCatching { download(url, null) }.getOrNull()
                main.post {
                    val context = appCtx
                    if (context != null) {
                        val message = if (result != null) "已下载：${result.path}" else "下载失败：$url"
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        webViewRef = wv
        notifyChanged()
        return wv
    }

    private fun notifyChanged() {
        main.post { onStateChanged?.invoke() }
    }

    private fun injectHook(view: WebView) {
        view.evaluateJavascript(NETWORK_HOOK_JS, null)
    }

    private val NetBridge = object {
        @JavascriptInterface
        fun push(json: String) {
            runCatching {
                val obj = JSONObject(json)
                val url = absoluteUrl(obj.optString("url"))
                if (!url.startsWith("http")) return
                val mime = obj.optString("mime", "")
                val source = obj.optString("source", "js")
                addNet(
                    method = obj.optString("method", "GET").uppercase(),
                    url = url,
                    status = obj.optInt("status", 0),
                    mime = mime,
                    body = obj.optString("body", "").take(600_000),
                    source = source,
                    type = if (source == "fetch" || source == "xhr") source else classify(url, false, mime),
                    headers = obj.optString("headers", "").take(2000),
                )
            }
        }
    }

    private fun addNet(
        method: String,
        url: String,
        status: Int,
        mime: String,
        body: String,
        source: String,
        type: String,
        headers: String,
    ) {
        val now = System.currentTimeMillis()
        synchronized(netLock) {
            if (source != "request") {
                val existing = network.firstOrNull {
                    it.url == url && it.method == method && it.source == "request" && now - it.ts < 60_000
                }
                if (existing != null) {
                    network.remove(existing)
                    network.addFirst(
                        existing.copy(
                            status = status,
                            mime = mime,
                            size = body.length,
                            body = body,
                            source = source,
                            type = type,
                            headers = headers.ifBlank { existing.headers },
                            ts = now,
                        )
                    )
                    netVersion++
                    notifyChanged()
                    return
                }
            } else {
                val hasJs = network.any {
                    it.url == url && it.method == method &&
                        (it.source == "fetch" || it.source == "xhr") && now - it.ts < 60_000
                }
                if (hasJs) return
                val duplicate = network.any {
                    it.url == url && it.method == method && it.source == "request" && now - it.ts < 1500
                }
                if (duplicate) return
            }
            val entry = NetEntry(
                id = ++netSeq,
                method = method,
                url = url,
                status = status,
                mime = mime,
                size = body.length,
                body = body,
                source = source,
                type = type,
                headers = headers,
                ts = now,
            )
            network.addFirst(entry)
            while (network.size > 600) network.removeLast()
            netVersion++
        }
        notifyChanged()
    }

    private fun classify(url: String, isMainFrame: Boolean, mime: String): String {
        if (isMainFrame) return "document"
        val m = mime.lowercase()
        when {
            m.contains("css") -> return "css"
            m.contains("javascript") -> return "js"
            m.contains("font") || m.contains("woff") || m.contains("ttf") -> return "font"
            m.contains("wasm") -> return "wasm"
            m.contains("video") || m.contains("audio") || m.contains("mpegurl") -> return "media"
            m.contains("manifest") -> return "manifest"
            m.contains("image") -> return "image"
            m.contains("json") -> return "json"
            m.contains("html") -> return "document"
        }
        val ext = runCatching { URL(url).path.substringAfterLast('.', "").lowercase() }.getOrDefault("")
        return when (ext) {
            "css" -> "css"
            "js", "mjs" -> "js"
            "woff", "woff2", "ttf", "otf", "eot" -> "font"
            "wasm" -> "wasm"
            "mp4", "webm", "m3u8", "mp3", "ogg", "wav" -> "media"
            "webmanifest", "manifest" -> "manifest"
            "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif" -> "image"
            "json" -> "json"
            "html", "htm", "xhtml" -> "document"
            "xml" -> "xml"
            else -> "other"
        }
    }

    private fun absoluteUrl(url: String): String {
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        val base = currentUrl
        if (!base.startsWith("http")) return url
        return runCatching { URL(URL(base), url).toString() }.getOrDefault(url)
    }

    suspend fun awaitReady(timeoutMs: Long = 6000): Boolean {
        var waited = 0L
        while (webViewRef == null && waited < timeoutMs) {
            delay(120)
            waited += 120
        }
        return webViewRef != null
    }

    suspend fun navigate(rawUrl: String): Boolean = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext false
        val url = try {
            normalizeUrl(rawUrl)
        } catch (e: Exception) {
            lastNavigateError = e.message ?: "无法打开地址：$rawUrl"
            notifyChanged()
            return@withContext false
        }
        lastNavigateError = ""
        wv.loadUrl(url)
        true
    }

    suspend fun goBack(): Boolean = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext false
        if (wv.canGoBack()) {
            wv.goBack()
            true
        } else false
    }

    suspend fun goForward(): Boolean = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext false
        if (wv.canGoForward()) {
            wv.goForward()
            true
        } else false
    }

    suspend fun reload(): Boolean = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext false
        wv.reload()
        true
    }

    suspend fun stopLoading(): Boolean = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext false
        wv.stopLoading()
        true
    }

    suspend fun evalJs(expression: String, timeoutMs: Long = 20_000): String =
        withContext(Dispatchers.Main) {
            val wv = webViewRef ?: throw IllegalStateException("浏览器尚未初始化")
            suspendCancellableCoroutine { cont ->
                var finished = false
                val timeout = Runnable {
                    if (!finished) {
                        finished = true
                        cont.resume("")
                    }
                }
                main.postDelayed(timeout, timeoutMs)
                wv.evaluateJavascript(expression) { value ->
                    if (!finished) {
                        finished = true
                        main.removeCallbacks(timeout)
                        cont.resume(decodeJsValue(value))
                    }
                }
            }
        }

    data class ShotResult(
        val path: String,
        val width: Int,
        val height: Int,
        val mode: String,
        val url: String,
        val title: String,
    )

    /**
     * 对内置浏览器截图并保存为 PNG。
     * mode: viewport 当前视口 / full 整页（滚动拼接）/ element 指定元素（selector 或 text 定位）。
     */
    suspend fun screenshot(
        mode: String = "viewport",
        selector: String = "",
        text: String = "",
        maxHeightPx: Int = 12_000,
    ): ShotResult = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: throw IllegalStateException("浏览器尚未初始化")
        // 尚未挂载到窗口时宽高为 0：临时按屏幕尺寸布局，保证可以绘制
        if (wv.parent == null && (wv.width <= 0 || wv.height <= 0)) {
            val dm = wv.resources.displayMetrics
            val w = dm.widthPixels.coerceAtLeast(1)
            val h = dm.heightPixels.coerceAtLeast(1)
            wv.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY),
            )
            wv.layout(0, 0, w, h)
        }

        val bitmap = when (mode.lowercase()) {
            "full", "page", "fullpage" -> {
                val metrics = pageMetrics(wv)
                val targetH = (metrics.height * metrics.dpr).toInt().coerceIn(1, maxHeightPx)
                captureRegionPx(wv, 0, 0, wv.width.coerceAtLeast(1), targetH)
            }
            "element", "node" -> captureElement(wv, selector, text, maxHeightPx)
            else -> captureViewport(wv)
        }

        val dir = File(Environment.getExternalStorageDirectory(), "Download/cxyra-shots")
        dir.mkdirs()
        val file = File(dir, "shot-${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val w = bitmap.width
        val h = bitmap.height
        bitmap.recycle()
        lastShotPath = file.absolutePath
        ShotResult(file.absolutePath, w, h, mode, currentUrl, currentTitle)
    }

    private fun captureViewport(wv: WebView): android.graphics.Bitmap {
        val bmp = android.graphics.Bitmap.createBitmap(
            wv.width.coerceAtLeast(1), wv.height.coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        wv.draw(canvas)
        return bmp
    }

    private suspend fun captureElement(wv: WebView, selector: String, text: String, maxHeightPx: Int): android.graphics.Bitmap {
        val sel = JSONObject.quote(selector)
        val txt = JSONObject.quote(text)
        val locate = """
            (function(){
              var sel=$sel, txt=$txt, el=null;
              if (sel) { try { el=document.querySelector(sel); } catch(e){} }
              if (!el && txt) {
                var all=document.querySelectorAll('img,canvas,svg,video,picture,[role=img],[aria-label],[title]');
                for (var i=0;i<all.length;i++){
                  var a=all[i];
                  var hay=(a.getAttribute('alt')||'')+' '+(a.getAttribute('title')||'')+' '+(a.getAttribute('aria-label')||'')+' '+(a.innerText||'');
                  if (hay.indexOf(txt)>=0) { el=a; break; }
                }
              }
              if (!el) return '';
              try { el.scrollIntoView({block:'center', inline:'center'}); } catch(e){}
              return 'OK';
            })()
        """.trimIndent()
        if (evalJsBlocking(wv, locate) != "OK") return captureViewport(wv)
        delay(200)
        val raw = evalJsBlocking(
            wv,
            "(function(){var el=document.querySelector($sel);if(!el)return '';var r=el.getBoundingClientRect();return JSON.stringify({left:r.left,top:r.top,w:r.width,h:r.height,dpr:window.devicePixelRatio||1,sx:window.scrollX,sy:window.scrollY});})()",
        )
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return captureViewport(wv)
        val dpr = obj.optDouble("dpr", 1.0).toFloat().coerceAtLeast(1f)
        val wPx = (obj.optDouble("w", 0.0).toFloat() * dpr).toInt()
        val hPx = (obj.optDouble("h", 0.0).toFloat() * dpr).toInt()
        if (wPx <= 0 || hPx <= 0) return captureViewport(wv)
        val vw = wv.width.coerceAtLeast(1)
        val vh = wv.height.coerceAtLeast(1)

        // 元素完整落在视口内：直接裁剪当前帧，避免滚动拼接带来的错位（二维码等小元素走这里）
        val left = (obj.optDouble("left", 0.0).toFloat() * dpr).toInt()
        val top = (obj.optDouble("top", 0.0).toFloat() * dpr).toInt()
        if (left >= 0 && top >= 0 && left + wPx <= vw && top + hPx <= vh) {
            val frame = captureViewport(wv)
            val cropW = wPx.coerceAtMost(vw - left)
            val cropH = hPx.coerceAtMost(vh - top)
            val crop = android.graphics.Bitmap.createBitmap(frame, left, top, cropW, cropH)
            frame.recycle()
            return crop
        }

        // 超出视口：用页面绝对坐标滚动拼接
        val absX = ((obj.optDouble("left", 0.0) + obj.optDouble("sx", 0.0)).toFloat() * dpr).toInt()
        val absY = ((obj.optDouble("top", 0.0) + obj.optDouble("sy", 0.0)).toFloat() * dpr).toInt()
        return captureRegionPx(wv, absX, absY, wPx, hPx.coerceAtMost(maxHeightPx))
    }

    private data class PageMetrics(val width: Float, val height: Float, val dpr: Float)

    private suspend fun pageMetrics(wv: WebView): PageMetrics {
        val raw = evalJsBlocking(
            wv,
            "(function(){var d=document.documentElement;return JSON.stringify({w:Math.max(d.scrollWidth,d.clientWidth),h:Math.max(d.scrollHeight,d.clientHeight),dpr:window.devicePixelRatio||1});})()",
        )
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return PageMetrics(0f, 0f, 1f)
        return PageMetrics(
            obj.optDouble("w", 0.0).toFloat(),
            obj.optDouble("h", 0.0).toFloat(),
            obj.optDouble("dpr", 1.0).toFloat().coerceAtLeast(1f),
        )
    }

    /** 按物理像素区域截图；超出视口的部分滚动分段拼接。 */
    private suspend fun captureRegionPx(
        wv: WebView, x: Int, y: Int, w: Int, h: Int,
    ): android.graphics.Bitmap {
        val vw = wv.width.coerceAtLeast(1)
        val vh = wv.height.coerceAtLeast(1)
        val outW = w.coerceIn(1, vw)
        val outH = h.coerceAtLeast(1)
        val originScroll = wv.scrollY
        val out = android.graphics.Bitmap.createBitmap(outW, outH, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(Color.WHITE)
        var done = 0
        while (done < outH) {
            wv.scrollTo(0, y + done)
            delay(120)
            val frame = android.graphics.Bitmap.createBitmap(vw, vh, android.graphics.Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(frame).drawColor(Color.WHITE)
            wv.draw(android.graphics.Canvas(frame))
            val srcX = x.coerceIn(0, (vw - 1).coerceAtLeast(0))
            val srcW = outW.coerceAtMost(vw - srcX)
            val srcY = (y + done - wv.scrollY).coerceIn(0, (vh - 1).coerceAtLeast(0))
            val srcH = (outH - done).coerceAtMost(vh - srcY).coerceAtLeast(1)
            if (srcW > 0) {
                val part = android.graphics.Bitmap.createBitmap(frame, srcX, srcY, srcW, srcH)
                canvas.drawBitmap(part, 0f, done.toFloat(), null)
                part.recycle()
            }
            frame.recycle()
            done += srcH
        }
        wv.scrollTo(0, originScroll)
        return out
    }

    suspend fun awaitLoad(timeoutMs: Long = 15_000): Boolean {
        if (webViewRef == null) return false
        val started = System.currentTimeMillis()
        delay(250)
        while (System.currentTimeMillis() - started < timeoutMs) {
            if (!loading) return true
            delay(180)
        }
        return !loading
    }

    suspend fun pageText(maxChars: Int = 100_000): String {
        val text = evalJs("(document.body && document.body.innerText) || ''")
        return text.take(maxChars)
    }

    suspend fun pageHtml(maxChars: Int = 200_000): String {
        val html = evalJs("document.documentElement ? document.documentElement.outerHTML : ''")
        return html.take(maxChars)
    }

    suspend fun clickSelector(selector: String): Boolean = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext false
        val js = """
            (function(){
              var el = document.querySelector(${JSONObject.quote(selector)});
              if(!el) return 'NOT_FOUND';
              el.scrollIntoView({block:'center', inline:'center'});
              el.click();
              return 'OK';
            })()
        """.trimIndent()
        val result = evalJsBlocking(wv, js)
        result == "OK"
    }

    suspend fun clickText(text: String): Boolean = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext false
        val js = """
            (function(){
              var target = ${JSONObject.quote(text)}.trim();
              var nodes = Array.prototype.slice.call(document.querySelectorAll('a,button,input,[role=button],[onclick],summary,label'));
              for (var i=0;i<nodes.length;i++){
                var n=nodes[i];
                var t=(n.innerText||n.value||n.getAttribute('aria-label')||'').trim();
                if(t && t.indexOf(target)>=0){
                  n.scrollIntoView({block:'center',inline:'center'});
                  n.click();
                  return 'OK';
                }
              }
              return 'NOT_FOUND';
            })()
        """.trimIndent()
        evalJsBlocking(wv, js) == "OK"
    }

    suspend fun clickPoint(x: Float, y: Float): Boolean = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext false
        val js = """
            (function(){
              var el = document.elementFromPoint($x, $y);
              if(!el) return 'NOT_FOUND';
              el.click();
              return 'OK';
            })()
        """.trimIndent()
        evalJsBlocking(wv, js) == "OK"
    }

    suspend fun typeInto(selector: String, text: String, submit: Boolean): Boolean = withContext(Dispatchers.Main) {
        val wv = webViewRef ?: return@withContext false
        val js = """
            (function(){
              var el = document.querySelector(${JSONObject.quote(selector)});
              if(!el) return 'NOT_FOUND';
              el.focus();
              var value = ${JSONObject.quote(text)};
              if('value' in el){ el.value = value; } else { el.innerText = value; }
              el.dispatchEvent(new Event('input', {bubbles:true}));
              el.dispatchEvent(new Event('change', {bubbles:true}));
              if($submit){
                if(el.form && el.form.requestSubmit) { el.form.requestSubmit(); }
                else {
                  el.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));
                  el.dispatchEvent(new KeyboardEvent('keyup',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));
                }
              }
              return 'OK';
            })()
        """.trimIndent()
        evalJsBlocking(wv, js) == "OK"
    }

    private suspend fun evalJsBlocking(view: WebView, expression: String): String =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                var finished = false
                val timeout = Runnable {
                    if (!finished) {
                        finished = true
                        cont.resume("")
                    }
                }
                main.postDelayed(timeout, 10_000)
                view.evaluateJavascript(expression) { value ->
                    if (!finished) {
                        finished = true
                        main.removeCallbacks(timeout)
                        cont.resume(decodeJsValue(value))
                    }
                }
            }
        }

    private fun decodeJsValue(value: String?): String {
        if (value == null || value == "null") return ""
        return runCatching {
            if (value.startsWith("\"")) JSONTokener(value).nextValue() as? String ?: value else value
        }.getOrDefault(value)
    }

    fun networkSnapshot(
        filter: String = "",
        limit: Int = 50,
        withBody: Boolean = false,
        type: String = "",
    ): JSONArray {
        val copy = synchronized(netLock) { network.toList() }
        val out = JSONArray()
        for (entry in copy) {
            if (out.length() >= limit) break
            if (filter.isNotBlank() && !entry.url.contains(filter, ignoreCase = true)) continue
            if (type.isNotBlank() &&
                !entry.type.equals(type, ignoreCase = true) &&
                !entry.source.equals(type, ignoreCase = true)
            ) continue
            val obj = JSONObject()
                .put("id", entry.id)
                .put("method", entry.method)
                .put("url", entry.url)
                .put("status", entry.status)
                .put("mime", entry.mime)
                .put("size", entry.size)
                .put("source", entry.source)
                .put("type", entry.type)
                .put("headers", entry.headers.take(2000))
                .put("time", entry.ts)
            if (withBody && entry.body.isNotEmpty()) obj.put("body", entry.body.take(20_000))
            out.put(obj)
        }
        return out
    }

    fun findNetwork(id: Int): NetEntry? = synchronized(netLock) { network.firstOrNull { it.id == id } }

    fun networkEntries(limit: Int = 300): List<NetEntry> = synchronized(netLock) { network.take(limit) }

    fun cookies(url: String? = null): String {
        val target = url?.takeIf { it.startsWith("http") } ?: currentUrl
        return runCatching { CookieManager.getInstance().getCookie(target).orEmpty() }.getOrDefault("")
    }

    fun flushCookies() {
        runCatching { CookieManager.getInstance().flush() }
    }

    fun consoleSnapshot(limit: Int = 100): String = synchronized(consoleLock) {
        consoleLines.toList().takeLast(limit).joinToString("\n")
    }

    fun clearNetwork() {
        synchronized(netLock) {
            network.clear()
            netVersion++
        }
        notifyChanged()
    }

    fun clearConsole() {
        synchronized(consoleLock) {
            consoleLines.clear()
            consoleVersion++
        }
        notifyChanged()
    }

    suspend fun fetchSource(url: String, maxChars: Int = 200_000): FetchResult = withContext(Dispatchers.IO) {
        val normalized =
            if (url.startsWith("http") || url.startsWith("file://") || url.startsWith("content://")) url
            else absoluteUrl(url)
        if (!normalized.startsWith("http")) return@withContext readLocalSource(normalized, maxChars)
        val conn = (URL(normalized).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent())
            setRequestProperty("Accept", "*/*")
            CookieManager.getInstance().getCookie(normalized)?.let { setRequestProperty("Cookie", it) }
        }
        val status = conn.responseCode
        val contentType = conn.contentType.orEmpty()
        val stream = if (status in 200..299) conn.inputStream else conn.errorStream
        val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
        conn.disconnect()
        val text = decodeText(bytes, contentType)
        FetchResult(
            status = status,
            mime = contentType,
            bytes = bytes.size,
            text = text.take(maxChars),
            truncated = text.length > maxChars,
        )
    }

    /** 读取本地 file:// / content:// 资源源码（browser_read mode=source 用）。 */
    private fun readLocalSource(url: String, maxChars: Int): FetchResult {
        if (url.startsWith("content://")) {
            val ctx = appCtx ?: throw IllegalStateException("浏览器尚未初始化")
            val uri = android.net.Uri.parse(url)
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw java.io.FileNotFoundException("无法读取：$url")
            val text = String(bytes, Charsets.UTF_8)
            return FetchResult(200, "text/plain", bytes.size, text.take(maxChars), text.length > maxChars)
        }
        val path = if (url.startsWith("file://")) {
            runCatching { java.net.URI(url).path }.getOrNull().orEmpty()
        } else url
        val file = File(path)
        if (!file.exists()) throw java.io.FileNotFoundException("本地文件不存在或无权访问：$path")
        val bytes = file.readBytes()
        val mime = android.webkit.MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(file.extension.lowercase()).orEmpty().ifBlank { "text/plain" }
        val text = String(bytes, Charsets.UTF_8)
        return FetchResult(200, mime, bytes.size, text.take(maxChars), text.length > maxChars)
    }

    suspend fun download(url: String, requestedPath: String?): DownloadResult = withContext(Dispatchers.IO) {
        val normalized = if (url.startsWith("http")) url else absoluteUrl(url)
        val conn = (URL(normalized).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent())
            setRequestProperty("Accept", "*/*")
            CookieManager.getInstance().getCookie(normalized)?.let { setRequestProperty("Cookie", it) }
        }
        val status = conn.responseCode
        if (status !in 200..299) {
            conn.disconnect()
            throw IllegalStateException("HTTP $status")
        }
        val mime = conn.contentType.orEmpty()
        val disposition = conn.getHeaderField("Content-Disposition").orEmpty()
        val target = resolveDownloadTarget(normalized, requestedPath, disposition, mime)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".part")
        var total = 0L
        conn.inputStream.use { input ->
            FileOutputStream(temp).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    total += n
                    if (total > 64L * 1024 * 1024) throw IllegalStateException("超过 64MB 下载上限")
                }
            }
        }
        conn.disconnect()
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        val preview = if (isTextMime(mime, target.name)) {
            runCatching { target.readText().take(4000) }.getOrDefault("")
        } else ""
        DownloadResult(target.absolutePath, total, mime, preview)
    }

    private fun resolveDownloadTarget(
        url: String,
        requestedPath: String?,
        disposition: String,
        mime: String,
    ): File {
        val downloadRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "cxyra-browser")
        val workspaceRoot = runCatching { File(AgentConfig.workspace).canonicalFile }.getOrNull()
        val rawName = extractFileName(url, disposition, mime)
        if (requestedPath.isNullOrBlank()) {
            return File(downloadRoot, rawName)
        }
        val candidate = if (File(requestedPath).isAbsolute) File(requestedPath) else File(downloadRoot, requestedPath)
        val canonical = candidate.canonicalFile
        val allowed = (workspaceRoot != null && canonical.path.startsWith(workspaceRoot.path + File.separator)) ||
            canonical.path.startsWith(downloadRoot.canonicalPath + File.separator)
        if (!allowed) {
            throw IllegalArgumentException("下载路径必须位于工作区或 Download/cxyra-browser 下")
        }
        return canonical
    }

    private fun extractFileName(url: String, disposition: String, mime: String): String {
        val fromHeader = Regex("filename\\*?=(?:UTF-8''|\"?)([^\";]+)", RegexOption.IGNORE_CASE)
            .find(disposition)?.groupValues?.getOrNull(1)
        val fromUrl = runCatching { URL(url).path.substringAfterLast('/') }.getOrDefault("")
        val name = (fromHeader ?: fromUrl).let {
            runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
        }.ifBlank { "download" }
        val sanitized = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").take(120)
        if (sanitized.contains('.')) return sanitized
        val ext = when {
            mime.contains("html") -> ".html"
            mime.contains("json") -> ".json"
            mime.contains("javascript") -> ".js"
            mime.contains("css") -> ".css"
            mime.contains("plain") -> ".txt"
            mime.contains("png") -> ".png"
            mime.contains("jpeg") -> ".jpg"
            mime.contains("svg") -> ".svg"
            else -> ""
        }
        return sanitized + ext
    }

    private fun isTextMime(mime: String, name: String): Boolean =
        mime.startsWith("text/") || mime.contains("json") || mime.contains("javascript") ||
            mime.contains("xml") || name.endsWith(".html") || name.endsWith(".js") ||
            name.endsWith(".json") || name.endsWith(".css") || name.endsWith(".txt")

    private fun decodeText(bytes: ByteArray, contentType: String?): String {
        val charset = Regex("charset=([^;]+)", RegexOption.IGNORE_CASE)
            .find(contentType.orEmpty())?.groupValues?.getOrNull(1)?.trim()?.trim('"')
        return runCatching {
            bytes.toString(java.nio.charset.Charset.forName((charset ?: "UTF-8").trim()))
        }.getOrDefault(String(bytes, Charsets.UTF_8))
    }

    private fun userAgent(): String =
        runCatching { webViewRef?.settings?.userAgentString }.getOrNull()
            ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    private fun normalizeUrl(raw: String): String {
        val input = raw.trim()
        if (input.isEmpty()) return "about:blank"
        if (input.startsWith("http://") || input.startsWith("https://") || input.startsWith("about:") ||
            input.startsWith("data:") || input.startsWith("content://")
        ) return input
        // file:// 地址：校验文件确实存在，避免空白页
        if (input.startsWith("file://")) {
            val path = runCatching { java.net.URI(input).path }.getOrNull().orEmpty()
            return localFileUrl(path.ifBlank { input.removePrefix("file://") })
        }
        // 本地文件路径：/storage/emulated/0/a.html、/sdcard/a.html、~/a.html
        if (looksLikeLocalPath(input)) {
            return localFileUrl(input)
        }
        val looksLikeHost = !input.contains(' ') && (input.contains('.') || input.startsWith("localhost"))
        return if (looksLikeHost) "https://$input"
        else "https://www.bing.com/search?q=" + java.net.URLEncoder.encode(input, "UTF-8")
    }

    /* 网页/静态资源扩展名：无协议且以此结尾时视为本地文件，而不是网站 */
    private val LOCAL_FILE_EXT = Regex(
        "\\.(html?|xhtml|jsx|tsx|vue|svelte|css|scss|less|js|mjs|cjs|json|xml|svg|txt|md|" +
            "png|jpe?g|webp|gif|bmp|ico|pdf|wasm|mp4|webm|mp3|wav|woff2?|ttf)$",
        RegexOption.IGNORE_CASE
    )

    private fun looksLikeLocalPath(input: String): Boolean {
        // 绝对路径/家目录优先：即使路径含空格也按本地文件处理
        if (input.startsWith("/") || input.startsWith("~/") || input.startsWith("\\\\")) return true
        if (input.contains("://") || input.contains(' ')) return false
        // 裸文件名（page.html / bundle.jsx）：按本地文件处理，相对外部存储根目录
        return LOCAL_FILE_EXT.containsMatchIn(input.substringBefore('?').substringBefore('#'))
    }

    /** 把本地路径转成可直接渲染的 file:// URL；文件不存在或不可读时抛出明确错误。 */
    private fun localFileUrl(rawPath: String): String {
        val root = Environment.getExternalStorageDirectory()?.absolutePath ?: "/storage/emulated/0"
        val path = when {
            rawPath.startsWith("~/") -> root + rawPath.removePrefix("~")
            rawPath.startsWith("/") -> rawPath
            else -> File(root, rawPath).absolutePath
        }
        val file = File(path)
        if (!file.exists()) {
            throw java.io.FileNotFoundException("本地文件不存在或无权访问：$path")
        }
        if (file.isDirectory) {
            throw IllegalArgumentException("这是一个目录，不能作为网页打开：$path")
        }
        return android.net.Uri.fromFile(file).toString()
    }

    fun devToolsHint(): String {
        val url = currentUrl
        return buildString {
            appendLine("内置浏览器已启用 WebView 远程调试（chrome://inspect）。")
            appendLine("完整 DevTools 使用方式：")
            appendLine("1. 手机开启 USB 调试并用数据线连接电脑；")
            appendLine("2. 电脑 Chrome 打开 chrome://inspect/#devices；")
            appendLine("3. 在列表中找到 Cxyra 的 WebView 页面，点击 inspect；")
            appendLine("4. 可完整使用 Elements / Console / Network / Sources / Performance。")
            appendLine("当前页面：$url")
        }
    }


    private const val VIEWPORT_JS =
        "(function(){var m=document.querySelector('meta[name=viewport]');" +
            "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}" +
            "m.setAttribute('content','width=device-width, initial-scale=1, maximum-scale=5, user-scalable=yes');})();"

    private val NETWORK_HOOK_JS = """
        (function(){
          if (window.__cxyraNetHooked) return;
          window.__cxyraNetHooked = true;
          var seq = 0;
          function clip(s, n){
            if (typeof s !== 'string') return '';
            return s.length > n ? s.slice(0, n) + '\n...[truncated]' : s;
          }
          function report(o){
            try { CxyraNet.push(JSON.stringify(o)); } catch(e){}
          }
          var originalFetch = window.fetch;
          if (originalFetch) {
            window.fetch = function(input, init){
              var url = (typeof input === 'string') ? input : ((input && input.url) || '');
              var method = (init && init.method) || (input && input.method) || 'GET';
              var id = ++seq;
              var started = Date.now();
              return originalFetch.apply(this, arguments).then(function(resp){
                try {
                  var clone = resp.clone();
                  clone.text().then(function(body){
                    var headers = {};
                    try { clone.headers.forEach(function(v, k){ headers[k] = v; }); } catch(e){}
                    report({
                      id: id, url: url, method: String(method).toUpperCase(),
                      status: resp.status, mime: headers['content-type'] || '',
                      body: clip(body, 524288), ts: started, source: 'fetch'
                    });
                  }).catch(function(){});
                } catch(e){}
                return resp;
              });
            };
          }
          var xhrOpen = XMLHttpRequest.prototype.open;
          var xhrSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function(method, url){
            this.__cxyra = { id: ++seq, method: String(method || 'GET').toUpperCase(), url: String(url || ''), ts: Date.now() };
            return xhrOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function(){
            var xhr = this;
            xhr.addEventListener('loadend', function(){
              try {
                var info = xhr.__cxyra || {};
                var ct = '';
                try { ct = xhr.getResponseHeader('content-type') || ''; } catch(e){}
                var body = '';
                try { if (xhr.responseType === '' || xhr.responseType === 'text') body = clip(xhr.responseText, 524288); } catch(e){}
                report({
                  id: info.id || 0, url: info.url || '', method: info.method || 'GET',
                  status: xhr.status || 0, mime: ct, body: body, ts: info.ts || Date.now(), source: 'xhr'
                });
              } catch(e){}
            });
            return xhrSend.apply(this, arguments);
          };
        })();
    """.trimIndent()
}