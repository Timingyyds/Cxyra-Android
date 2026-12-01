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

import android.accessibilityservice.GestureDescription
import android.app.ActivityOptions
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Path
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cxyra.agent.agent.AgentConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

/**
 * 手机操控层（唯一入口）。
 *
 * 两种目标：
 * - VIRTUAL（默认）：复用 shell 创建的虚拟屏，应用不干扰主屏幕；
 *   输入通过无线调试 `input -d <displayId>` 注入，画面由 `screencap -d` 采集。
 * - MAIN：直接操控主屏幕；优先用无障碍手势 / 全局动作，无无障碍时退回 adb input。
 *
 * 该对象同时被 AI 工具和界面（虚拟屏）使用。
 */
object PhoneController {

    data class Request(
        val action: String,
        val x: Float = -1f,
        val y: Float = -1f,
        val x2: Float = -1f,
        val y2: Float = -1f,
        val durationMs: Long = 300,
        val key: String = "",
        val app: String = "",
        val text: String = "",
        /**
         * type_text 专用：true = 追加到输入框已有内容后面，false = 整体替换。
         *
         * 默认替换：搜索框里通常要先清掉旧关键词再输新的，
         * 追加反而是少数场景（比如往文本框里续写）。
         */
        val append: Boolean = false,
    )

    private lateinit var appCtx: Context

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        VirtualDisplayController.init(appCtx)
        AgentCursorOverlayView.setAppContext(appCtx)
    }

    private fun cursor(x: Float, y: Float, kind: String, label: String) {
        if (!virtualMode) {
            // 主屏幕：光标直接画在真实屏幕上
            runCatching {
                AgentCursorOverlayView.attach(appCtx)
                AgentCursorOverlayView.move(x, y, label)
            }
            return
        }
        // 虚拟屏：光标必须画在虚拟屏浮窗里，绝不能跑到主屏幕上。
        // 坐标是虚拟屏内部 0..1 归一化值，由浮窗按自身尺寸换算。
        VirtualDisplayController.moveCursor(x, y, kind, label)
    }

    val virtualMode: Boolean get() = AgentConfig.phoneControlMode != "main"

    /** AI 工具入口；返回可直接回灌给模型的文本。 */
    suspend fun handle(req: Request): String = when (req.action.lowercase()) {
        "read_virtual", "read" -> readVirtual()
        "tap_text" -> tapText(req.text)
        "type_text", "input_text" -> typeText(req.text, req.app.ifBlank { null }, req.append)
        "screen" -> screen()
        "tap" -> tap(req.x, req.y)
        "swipe" -> swipe(req.x, req.y, req.x2, req.y2, req.durationMs)
        "key" -> key(req.key)
        "open_app" -> openApp(req.app)
        "apps" -> apps()
        "clipboard_get" -> clipboardGet()
        "clipboard_set" -> clipboardSet(req.text)
        else -> "未知 action：${req.action}（可用 read_virtual/tap_text/type_text/screen/tap/swipe/key/open_app/apps/clipboard_get/clipboard_set）"
    }

    /* ═════════════ 直接写入文字（无障碍 ACTION_SET_TEXT） ═════════════ */

    /**
     * 把文字直接写进当前输入框 —— 不经过剪贴板，也不弹粘贴菜单。
     *
     * 这是「AI 填搜索框」的正确做法。以前只能 clipboard_set + 长按 + 粘贴，
     * 用户看到的是文字被粘进去，而且会覆盖掉他自己的剪贴板内容。
     *
     * 优先走无障碍 ACTION_SET_TEXT；只有无障碍不可用或该输入框不认这个 API 时，
     * 才退回剪贴板方案，并且**明确告诉模型用了兜底**，方便它判断是否要再确认一次。
     *
     * @param hint 可选：输入框的提示文字（如「搜索」），用来精确定位是哪一个框
     * @param append true = 追加到原有内容后面，false = 整体替换
     */
    private suspend fun typeText(raw: String, hint: String?, append: Boolean): String {
        val text = raw
        if (text.isEmpty()) return "type_text 需要 text 参数"

        val svc = CxyraAccessibilityService.instance
        if (svc != null) {
            val displayId = if (virtualMode) {
                if (!VirtualDisplayController.ensure()) {
                    return "虚拟屏不可用：${DisplayHelperClient.lastError.ifBlank { "请确认无线调试已连接" }}"
                }
                VirtualDisplayController.displayId
            } else {
                -1   // 主屏幕：用当前活动窗口
            }
            val r = svc.setText(displayId, text, hint, append)
            if (r.startsWith("OK")) {
                cursor(0.5f, 0.92f, "type", "输入文字")
                return "已完成：$r"
            }
            /*
             * 无障碍写在失败时已经带上了原因（找不到框 / 该框不认 ACTION_SET_TEXT），
             * 这里继续往下走剪贴板兜底，但把原因带上，别让模型以为是无条件成功。
             */
            val fallback = clipboardFallback(text)
            return "$r\n已改用剪贴板兜底：$fallback"
        }

        // 没有无障碍：只能剪贴板
        return "无障碍未连接（建议在权限设置里开启，能直接写入文字）。" + clipboardFallback(text)
    }

    /** 兜底：把文本放进剪贴板，提示模型接下来要长按输入框再点粘贴。 */
    private fun clipboardFallback(text: String): String {
        val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Cxyra", text))
        return "已放入剪贴板（${text.length} 字符）。下一步：长按输入框 → tap_text(\"粘贴\")"
    }

    /* ═════════════ 虚拟屏文字（无障碍读 + 按文字点，最短链路） ═════════════ */

    /**
     * 直接读虚拟屏里的文字节点，不给模型看截图。
     * 这是 mika 的操控路径：open_app → read_virtual → tap_text → 再 read_virtual，
     * 每步 1 个工具调用，不需要 screenshot + image_analyze + 坐标换算。
     */
    private suspend fun readVirtual(): String {
        if (!virtualMode) return "read_virtual 仅在虚拟屏模式可用；主屏幕请用 screen"
        if (!VirtualDisplayController.ensure()) {
            return "虚拟屏不可用：${DisplayHelperClient.lastError.ifBlank { "请确认无线调试已连接" }}"
        }
        val svc = CxyraAccessibilityService.instance
            ?: return "无障碍服务未连接，无法读取虚拟屏文字（请在权限设置里开启 Cxyra 无障碍）"
        val nodes = svc.readDisplayNodes(VirtualDisplayController.displayId)
            ?: return "虚拟屏窗口暂不可读（应用可能还没绘制或使用自绘界面）；稍后再试，或改用 screen 截图"
        if (nodes.isEmpty()) return "虚拟屏当前没有可读文字，稍等 500ms 再 read_virtual"
        val lines = nodes.asSequence()
            .distinctBy { it.text to it.cx to it.cy }
            .take(80)
            .joinToString("\n") { "${if (it.clickable) "*" else "-"}${it.text.take(40)}" }
        return "虚拟屏文字（* 可点击；直接 tap_text 点文字即可）:\n$lines"
    }

    /** 按文字在虚拟屏点击：无障碍定位控件 → 助手注入该坐标。 */
    private suspend fun tapText(text: String): String {
        if (text.isBlank()) return "缺少 text（要点击的文字）"
        if (!virtualMode) return "tap_text 仅在虚拟屏模式可用"
        if (!VirtualDisplayController.ensure()) {
            return "虚拟屏不可用：${DisplayHelperClient.lastError.ifBlank { "请确认无线调试已连接" }}"
        }
        val svc = CxyraAccessibilityService.instance ?: return "无障碍服务未连接"
        val node = svc.findDisplayNode(VirtualDisplayController.displayId, text)
            ?: return "虚拟屏上找不到包含「$text」的控件；先 read_virtual 查看当前文字"
        val dw = VirtualDisplayController.width.coerceAtLeast(1)
        val dh = VirtualDisplayController.height.coerceAtLeast(1)
        cursor(node.cx.toFloat() / dw, node.cy.toFloat() / dh, "click", "点击「${node.text.take(12)}」")
        var last = DisplayHelperClient.tapAck(node.cx, node.cy)
        if (!last.startsWith("ok")) {
            kotlinx.coroutines.delay(180)
            last = DisplayHelperClient.tapAck(node.cx, node.cy)
        }
        return if (last.startsWith("ok")) {
            "已点击「${node.text.take(30)}」(${node.cx},${node.cy})"
        } else {
            "点击失败（已重试）：${DisplayHelperClient.lastError.ifBlank { last }}"
        }
    }

    /* ═════════════ screen ═════════════ */

    private suspend fun screen(): String {
        if (virtualMode) {
            if (!VirtualDisplayController.ensure()) {
                return "虚拟屏启动失败：${DisplayHelperClient.lastError.ifBlank { "请确认无线调试已连接" }}"
            }
            val file = VirtualDisplayController.captureToFile()
                ?: return "虚拟屏已启动（displayId=${VirtualDisplayController.displayId}），但还没有收到画面，请稍后重试。"
            val bmp = VirtualDisplayController.frame
            val blankHint = if (bmp != null && VirtualDisplayController.isBlankFrame(bmp)) {
                "\n注意：画面是纯色空白，说明还没有应用在该屏上绘制。请先调用 " +
                    "phone_control(action=\"open_app\", app=\"<包名>\")，它会先停掉主屏同实例再在虚拟屏新建任务。"
            } else ""
            return "目标：虚拟屏 ${VirtualDisplayController.width}x${VirtualDisplayController.height}" +
                "（displayId=${VirtualDisplayController.displayId}）\n截图：${file.absolutePath}$blankHint\n" +
                "你可以调用 image_analyze(path=\"${file.absolutePath}\", ocr=true, qr=true, labels=true) 读取文字与位置。"
        }
        val text = CxyraAccessibilityService.instance?.dumpScreenText()
        return if (text.isNullOrBlank()) {
            "主屏幕无障碍未连接或无文本。请在权限设置中开启 Cxyra 无障碍；也可用 adb_shell 的 uiautomator dump。"
        } else "目标：主屏幕\n$text"
    }

    /* ═════════════ gestures ═════════════ */

    suspend fun tap(nx: Float, ny: Float): String {
        if (nx < 0f || ny < 0f) return "缺少坐标：x/y 使用 0..1 归一化值"
        cursor(nx, ny, "click", "点击")
        // 让光标先落位再注入手势（否则会出现动作已完成、光标才滑到）
        kotlinx.coroutines.delay(60)
        return if (virtualMode) {
            if (!VirtualDisplayController.ensure()) {
                return "虚拟屏不可用：${DisplayHelperClient.lastError.ifBlank { "请确认无线调试已连接" }}"
            }
            val x = (nx.coerceIn(0f, 1f) * VirtualDisplayController.width).toInt()
            val y = (ny.coerceIn(0f, 1f) * VirtualDisplayController.height).toInt()
            // 必须拿到助手回执才算点击成功；失败自动重试一次，避免“说点了其实没点”。
            var last = DisplayHelperClient.tapAck(x, y)
            if (!last.startsWith("ok")) {
                kotlinx.coroutines.delay(180)
                last = DisplayHelperClient.tapAck(x, y)
            }
            if (last.startsWith("ok")) "已点击虚拟屏 ($x,$y)"
            else "点击失败（已重试）：${DisplayHelperClient.lastError.ifBlank { last }}"
        } else {
            val dm = appCtx.resources.displayMetrics
            val x = (nx.coerceIn(0f, 1f) * dm.widthPixels).toInt()
            val y = (ny.coerceIn(0f, 1f) * dm.heightPixels).toInt()
            val a11y = CxyraAccessibilityService.instance
            // 等待手势真正完成；被拦下/取消时改用 adb 注入，避免“AI 以为点了、屏幕没动”。
            if (a11y != null && a11y.tapAwait(x.toFloat(), y.toFloat())) {
                "已点击主屏幕 ($x,$y)"
            } else {
                val r = adbInput("input tap $x $y")
                if (r.startsWith("输入注入失败") || r.startsWith("无线调试未连接")) r
                else "已点击主屏幕 ($x,$y)"
            }
        }
    }

    suspend fun swipe(nx: Float, ny: Float, nx2: Float, ny2: Float, durationMs: Long): String {
        if (nx < 0f || ny < 0f || nx2 < 0f || ny2 < 0f) return "缺少坐标：起点/终点都用 0..1 归一化值"
        cursor(nx, ny, "drag", "滑动")
        kotlinx.coroutines.delay(60)
        return if (virtualMode) {
            if (!VirtualDisplayController.ensure()) {
                return "虚拟屏不可用：${DisplayHelperClient.lastError.ifBlank { "请确认无线调试已连接" }}"
            }
            val w = VirtualDisplayController.width
            val h = VirtualDisplayController.height
            var last = DisplayHelperClient.swipeAck(
                (nx.coerceIn(0f, 1f) * w).toInt(), (ny.coerceIn(0f, 1f) * h).toInt(),
                (nx2.coerceIn(0f, 1f) * w).toInt(), (ny2.coerceIn(0f, 1f) * h).toInt(),
                durationMs,
            )
            if (!last.startsWith("ok") && !last.contains("超时")) {
                kotlinx.coroutines.delay(180)
                last = DisplayHelperClient.swipeAck(
                    (nx.coerceIn(0f, 1f) * w).toInt(), (ny.coerceIn(0f, 1f) * h).toInt(),
                    (nx2.coerceIn(0f, 1f) * w).toInt(), (ny2.coerceIn(0f, 1f) * h).toInt(),
                    durationMs,
                )
            }
            if (last.startsWith("ok")) "已滑动虚拟屏"
            else "滑动失败（已重试）：${DisplayHelperClient.lastError.ifBlank { last }}"
        } else {
            val dm = appCtx.resources.displayMetrics
            val x1 = nx.coerceIn(0f, 1f) * dm.widthPixels
            val y1 = ny.coerceIn(0f, 1f) * dm.heightPixels
            val x2 = nx2.coerceIn(0f, 1f) * dm.widthPixels
            val y2 = ny2.coerceIn(0f, 1f) * dm.heightPixels
            val a11y = CxyraAccessibilityService.instance
            if (a11y != null && a11y.swipe(x1, y1, x2, y2, durationMs)) "已滑动主屏幕"
            else adbInput("input swipe ${x1.toInt()} ${y1.toInt()} ${x2.toInt()} ${y2.toInt()} ${durationMs.coerceIn(50, 3000)}")
        }
    }

    suspend fun key(key: String): String {
        val k = key.lowercase()
        cursor(0.5f, 0.92f, "key", "按键 $k")
        if (virtualMode) {
            if (!VirtualDisplayController.ensure()) {
                return "虚拟屏不可用：${DisplayHelperClient.lastError.ifBlank { "请确认无线调试已连接" }}"
            }
            val code = when (k) {
                "back" -> 4
                "home" -> 3
                "recents", "recent" -> 187
                "power" -> 26
                "enter" -> 66
                "delete", "backspace" -> 67
                else -> 0
            }
            if (code == 0) return "虚拟屏 key 仅支持 back/home/recents/power/enter/delete；通知栏请用主屏幕模式"
            val ack = DisplayHelperClient.keyAck(code)
            return if (ack.startsWith("ok")) "已发送按键 $k"
            else "按键失败：${DisplayHelperClient.lastError.ifBlank { ack }}"
        }
        val action = when (k) {
            "back" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
            "recents", "recent" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications", "notification" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings", "settings" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            else -> -1
        }
        val a11y = CxyraAccessibilityService.instance
        if (action > 0 && a11y != null && a11y.global(action)) return "已执行 $k"
        val code = when (k) {
            "back" -> 4
            "home" -> 3
            "recents", "recent" -> 187
            "power" -> 26
            "enter" -> 66
            "delete", "backspace" -> 67
            "notifications", "notification" -> 0
            else -> -1
        }
        if (k.startsWith("notify")) return adbInput("cmd statusbar expand-notifications")
        if (code < 0) return "不支持的 key：$key"
        return adbInput("input keyevent $code")
    }

    /* ═════════════ apps ═════════════ */

    fun launchableApps(): List<Pair<String, String>> {
        val pm = appCtx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        return list.mapNotNull { ri ->
            val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty()
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            if (label.isEmpty()) null else label to pkg
        }.distinctBy { it.second }.sortedBy { it.first.lowercase() }
    }

    private fun apps(): String {
        val list = launchableApps()
        if (list.isEmpty()) return "没有可启动的应用（或缺少包可见性）"
        return "可启动应用（label | package）：\n" + list.take(200).joinToString("\n") { "${it.first} | ${it.second}" }
    }

    suspend fun openApp(query: String): String {
        if (query.isBlank()) return "缺少 app（包名或应用名）"
        val all = launchableApps()
        val pkg = all.firstOrNull { it.second.equals(query, true) }?.second
            ?: all.firstOrNull { it.first.equals(query, true) }?.second
            ?: all.firstOrNull { it.first.contains(query, true) }?.second
            ?: query
        if (!virtualMode) {
            val intent = appCtx.packageManager.getLaunchIntentForPackage(pkg)
                ?: return "找不到可启动的应用：$query（可先调用 action=apps 查看列表）"
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            return runCatching { appCtx.startActivity(intent) }.fold(
                onSuccess = { "已在主屏幕启动：$pkg" },
                onFailure = { "启动失败：${it.message}" },
            )
        }
        if (!VirtualDisplayController.ensure()) {
            return "虚拟屏启动失败：${DisplayHelperClient.lastError.ifBlank { "请确认无线调试已连接" }}"
        }
        // 由 shell 助手执行：先 force-stop 主屏同实例，再在它自己创建的屏上新建任务。
        val result = DisplayHelperClient.openApp(pkg)
        if (!result.startsWith("ok:")) {
            return "虚拟屏启动失败：$pkg（displayId=${VirtualDisplayController.displayId}）\n" +
                "助手返回：${result.take(400)}"
        }
        VirtualDisplayController.lastPackage = pkg
        kotlinx.coroutines.delay(700)
        return "已在虚拟屏启动 $pkg（displayId=${VirtualDisplayController.displayId}）。" +
            "不要重复调用 open_app；需要看画面直接用 action=\"screen\" 或 tap/swipe。"
    }

    /* ═════════════ clipboard ═════════════ */

    private fun clipboardGet(): String {
        val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(appCtx)?.toString().orEmpty()
        return if (text.isBlank()) "剪贴板为空" else "剪贴板：\n$text"
    }

    private fun clipboardSet(text: String): String {
        val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Cxyra", text))
        return "已写入剪贴板（${text.length} 字符）"
    }

    /**
     * 输入注入：优先 root（su 直接执行 input），没有 root 才走无线调试。
     * 这样即使机型打开无线调试会崩，root 设备仍能正常点击/滑动。
     */
    private suspend fun adbInput(cmd: String): String = try {
        ShellRunner.input(appCtx, cmd, 8_000)
    } catch (e: Exception) {
        "输入注入失败：${e.message}"
    }
}

/**
 * 虚拟屏控制 —— 复用 shell 已创建的 VirtualDisplay（dsh-agent）。
 *
 * 应用自身没有 CAPTURE_VIDEO_OUTPUT，不能用 DisplayManager.createVirtualDisplay
 * 创建 public 虚拟屏；因此改为：
 * - 用无线调试读取 `dumpsys display`，找到 shell 创建的虚拟屏 displayId；
 * - 先 `am force-stop` 主屏同实例，再 `cmd activity start-activity --display <id>` 建新任务；
 * - `input -d <id>` 注入点击/滑动；
 * - `screencap -p -d <id>` 截图，解码后显示在浮窗。
 */
object VirtualDisplayController {
    /** 助手持续回传的实时画面（Compose 直接订阅该状态）。 */
    val frame: Bitmap? get() = DisplayHelperClient.frame
    val displayId: Int get() = DisplayHelperClient.displayId
    val width: Int get() = DisplayHelperClient.width
    val height: Int get() = DisplayHelperClient.height
    var lastPackage by mutableStateOf("")
    /** 虚拟屏浮窗在真实屏幕上的位置（像素）：仅用于界面定位，不再换算光标。 */
    @Volatile var overlayRect: android.graphics.Rect? = null

    /* ── 浮窗内的代理光标（虚拟屏专用） ──
       坐标是虚拟屏画面内部 0..1；只在浮窗里画，不会出现在主屏幕。 */
    var cursorVisible by mutableStateOf(false)
    var cursorX by mutableStateOf(0.5f)
    var cursorY by mutableStateOf(0.5f)
    var cursorLabel by mutableStateOf("")
    var cursorKind by mutableStateOf("idle")
    var cursorSeq by mutableStateOf(0)

    /** 浮窗是否展开（放大）——用于在展开后自动接管点击/滑动。 */
    var overlayExpanded by mutableStateOf(false)

    /** 谁开的这块屏：会话 id。只有这个对话才允许显示浮窗，别的对话不串。 */
    @Volatile var ownerSession: String = ""

    /** 本轮是否真的操作过虚拟屏；没碰过就不显示浮窗（防止别的对话自己冒出虚拟屏）。 */
    var touchedThisTurn by mutableStateOf(false)

    /** 新一轮开始：只清掉上一轮残留的光标，不隐藏虚拟屏本身。 */
    fun beginTurn() {
        touchedThisTurn = false
        clearCursor()
    }

    fun moveCursor(nx: Float, ny: Float, kind: String, label: String) {
        touchedThisTurn = true
        cursorX = nx.coerceIn(0f, 1f)
        cursorY = ny.coerceIn(0f, 1f)
        cursorKind = kind
        cursorLabel = label
        cursorVisible = true
        cursorSeq += 1
    }

    fun clearCursor() {
        cursorVisible = false
        cursorLabel = ""
    }

    /**
     * 用户直接点浮窗画面：把该点换算成虚拟屏坐标并注入。
     *
     * 先走 `input -d <id> tap`（root/无线调试都可用，退出码可靠），
     * 失败才退回助手的 injectInputEvent 回执 —— 以前只靠助手回执，
     * 而 image 助手在部分机型会静默拒绝，界面就报「点击失败」。
     */
    suspend fun tapInside(nx: Float, ny: Float): String {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val x = (nx.coerceIn(0f, 1f) * w).toInt()
        val y = (ny.coerceIn(0f, 1f) * h).toInt()
        moveCursor(nx, ny, "click", "点击")
        if (!ensure()) return "虚拟屏不可用：${DisplayHelperClient.lastError}"

        val shell = runCatching {
            ShellRunner.inject(appCtx, "input tap $x $y", 8_000, displayId)
        }.getOrNull()
        if (shell?.ok == true) return "已点击虚拟屏 ($x,$y)"

        var last = DisplayHelperClient.tapAck(x, y)
        if (!last.startsWith("ok")) {
            kotlinx.coroutines.delay(150)
            last = DisplayHelperClient.tapAck(x, y)
        }
        return if (last.startsWith("ok")) "已点击虚拟屏 ($x,$y)"
        else "点击失败：${DisplayHelperClient.lastError.ifBlank { shell?.output ?: last }}"
    }

    /** 用户直接拖浮窗画面：换算成虚拟屏坐标注入滑动。 */
    suspend fun swipeInside(nx: Float, ny: Float, nx2: Float, ny2: Float, ms: Long = 260): String {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        moveCursor(nx, ny, "drag", "滑动")
        if (!ensure()) return "虚拟屏不可用：${DisplayHelperClient.lastError}"
        val sx = (nx.coerceIn(0f, 1f) * w).toInt()
        val sy = (ny.coerceIn(0f, 1f) * h).toInt()
        val ex = (nx2.coerceIn(0f, 1f) * w).toInt()
        val ey = (ny2.coerceIn(0f, 1f) * h).toInt()
        val shellSw = runCatching {
            ShellRunner.inject(appCtx, "input swipe $sx $sy $ex $ey ${ms.coerceIn(50, 3000)}", 8_000, displayId)
        }.getOrNull()
        if (shellSw?.ok == true) return "已滑动虚拟屏"
        val r = DisplayHelperClient.swipeAck(
            (nx.coerceIn(0f, 1f) * w).toInt(), (ny.coerceIn(0f, 1f) * h).toInt(),
            (nx2.coerceIn(0f, 1f) * w).toInt(), (ny2.coerceIn(0f, 1f) * h).toInt(),
            ms,
        )
        return if (r.startsWith("ok")) "已滑动虚拟屏" else "滑动失败：${DisplayHelperClient.lastError.ifBlank { r }}"
    }

    private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun created(): Boolean = displayId > 0

    /**
     * 启动/复用虚拟屏助手：助手用 shell 权限自己创建 VirtualDisplay，
     * displayId 由握手直接回报，不再从 dumpsys 里猜，也不依赖 screencap。
     */
    suspend fun ensure(): Boolean {
        val ctx = appCtx ?: return false
        return DisplayHelperClient.start(ctx)
    }

    /** 等助手下一次回传画面（刚启动时最多 2 秒）。 */
    suspend fun captureNow(): Bitmap? {
        DisplayHelperClient.frame?.let { return it }
        if (!ensure()) return null
        repeat(8) {
            DisplayHelperClient.frame?.let { return it }
            kotlinx.coroutines.delay(250)
        }
        return DisplayHelperClient.frame
    }

    /** 判断是否为纯色空白帧（全白/全黑）：虚拟屏没真正渲染应用时就是这种画面。 */
    fun isBlankFrame(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return true
        val first = bmp.getPixel(w / 2, h / 2)
        val points = listOf(
            w / 4 to h / 4, 3 * w / 4 to h / 4,
            w / 2 to h / 2,
            w / 4 to 3 * h / 4, 3 * w / 4 to 3 * h / 4,
            w / 2 to h / 8, w / 2 to 7 * h / 8,
        )
        return points.all { bmp.getPixel(it.first, it.second) == first }
    }

    /** 截图并保存到 App 私有目录，返回给 image_analyze 的文件。 */
    suspend fun captureToFile(): File? {
        val ctx = appCtx ?: return null
        val bmp = captureNow() ?: return null
        val dir = File(ctx.filesDir, "phone").apply { mkdirs() }
        val file = File(dir, "virtual.png")
        return runCatching {
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
            file
        }.getOrNull()
    }

    /** 助手会持续回传帧，这里保留接口用于 UI 控制（当前无需额外采集）。 */
    fun setCaptureActive(active: Boolean) {
        // no-op：画面由 DisplayHelperClient 的帧线程持续推送。
    }
}
