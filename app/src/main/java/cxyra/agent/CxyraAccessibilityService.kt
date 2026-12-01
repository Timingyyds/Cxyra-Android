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

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Cxyra 无障碍服务：
 * - 配对阶段：只扫描系统设置窗口，读取无线调试配对码，并自动点 ADB 授权“允许”；
 * - 手机操控：向 AI/虚拟屏提供主屏幕文字读取、点击、滑动、返回/主页/多任务/通知栏等能力。
 */
class CxyraAccessibilityService : AccessibilityService() {

    private var lastScanAt = 0L
    private val main = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        instance = this
        super.onServiceConnected()
        // 无障碍服务一连接就建立系统悬浮光标（之后由 PhoneController 驱动位置）
        AgentCursorOverlayView.attach(this)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        AgentCursorOverlayView.detach()
        super.onDestroy()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        AgentCursorOverlayView.detach()
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg != "com.android.settings") return
        val now = SystemClock.uptimeMillis()
        if (now - lastScanAt < 600) return
        lastScanAt = now

        val root = rootInActiveWindow ?: return
        val text = StringBuilder()
        collect(root, text, 0)
        if (text.isEmpty()) return
        val all = text.toString()
        WirelessDebug.onScreenText(all)
        if (WirelessDebug.expectAuth) autoAllow(all, root)
    }

    /* ═════════════ 主屏幕读取 ═════════════ */

    /** 读取当前窗口的文字与可点击区域（供 AI 决策）。 */
    fun dumpScreenText(): String? {
        val root = rootInActiveWindow ?: return null
        val sb = StringBuilder()
        sb.append("package: ").append(root.packageName ?: "?").append('\n')
        dumpNode(root, sb, 0)
        return sb.toString().take(12_000)
    }

    private fun dumpNode(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (node == null || depth > 28 || sb.length > 12_000) return
        val label = node.text?.toString()?.trim()?.ifEmpty { null }
            ?: node.contentDescription?.toString()?.trim()?.ifEmpty { null }
        if (label != null || node.isClickable) {
            val r = Rect()
            node.getBoundsInScreen(r)
            sb.append(if (node.isClickable) "* " else "- ")
            if (label != null) sb.append(label)
            sb.append(" [").append(r.left).append(',').append(r.top)
                .append("][").append(r.right).append(',').append(r.bottom).append("]\n")
        }
        for (i in 0 until node.childCount) dumpNode(node.getChild(i), sb, depth + 1)
    }

    /* ═════════════ 虚拟屏文字（按 displayId 读无障碍节点） ═════════════ */

    data class DisplayNode(
        val text: String,
        val clickable: Boolean,
        val cx: Int,
        val cy: Int,
        val bounds: Rect,
    )

    /** 读取指定虚拟屏上的文字节点；返回 null 表示无障碍拿不到该屏窗口。 */
    fun readDisplayNodes(displayId: Int, maxNodes: Int = 400): List<DisplayNode>? {
        val wins = windowsFor(displayId)
        if (wins.isEmpty()) return null
        val out = ArrayList<DisplayNode>()
        for (w in wins) {
            val root = w.root ?: continue
            walkDisplayNodes(root, 0, maxNodes, out)
            if (out.size >= maxNodes) break
        }
        return out
    }

    /** 在指定虚拟屏按文字找控件，返回可点击中心点（优先自身可点击，其次最近的可点击祖先）。 */
    fun findDisplayNode(displayId: Int, needle: String): DisplayNode? {
        val key = needle.trim()
        if (key.isEmpty()) return null
        for (w in windowsFor(displayId)) {
            val root = w.root ?: continue
            val hits = ArrayList<AccessibilityNodeInfo>()
            collectTextMatches(root, key, 0, hits)
            val target = hits.firstOrNull { it.isClickable } ?: hits.firstOrNull() ?: continue
            val clickable = clickableAncestorOf(target) ?: target
            val r = Rect()
            clickable.getBoundsInScreen(r)
            if (r.width() <= 0 || r.height() <= 0) continue
            val label = clickable.text?.toString()?.trim()?.ifEmpty { null }
                ?: clickable.contentDescription?.toString()?.trim()?.ifEmpty { null }
                ?: key
            return DisplayNode(label, true, r.centerX(), r.centerY(), r)
        }
        return null
    }

    private fun windowsFor(displayId: Int): List<AccessibilityWindowInfo> {
        val all = try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                windowsOnAllDisplays[displayId].orEmpty()
            } else emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        return all.ifEmpty {
            runCatching { windows.filter { it.displayId == displayId } }.getOrDefault(emptyList())
        }
    }

    private fun walkDisplayNodes(
        node: AccessibilityNodeInfo?,
        depth: Int,
        limit: Int,
        out: MutableList<DisplayNode>,
    ) {
        if (node == null || depth > 30 || out.size >= limit) return
        val label = node.text?.toString()?.trim()?.ifEmpty { null }
            ?: node.contentDescription?.toString()?.trim()?.ifEmpty { null }
        if (label != null) {
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0) {
                out += DisplayNode(label, node.isClickable, r.centerX(), r.centerY(), r)
            }
        }
        for (i in 0 until node.childCount) {
            walkDisplayNodes(runCatching { node.getChild(i) }.getOrNull(), depth + 1, limit, out)
        }
    }

    private fun collectTextMatches(
        node: AccessibilityNodeInfo?,
        needle: String,
        depth: Int,
        out: MutableList<AccessibilityNodeInfo>,
    ) {
        if (node == null || depth > 30 || out.size >= 80) return
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        if (text.contains(needle, ignoreCase = true) || desc.contains(needle, ignoreCase = true)) {
            out += node
        }
        for (i in 0 until node.childCount) {
            collectTextMatches(runCatching { node.getChild(i) }.getOrNull(), needle, depth + 1, out)
        }
    }

    private fun clickableAncestorOf(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = node
        var guard = 0
        while (cur != null && guard++ < 8) {
            if (cur.isClickable) return cur
            cur = cur.parent
        }
        return null
    }

    /* ═════════════ 直接写入文字（无障碍 ACTION_SET_TEXT） ═════════════ */

    /**
     * 把文字**直接写进输入框**，不用剪贴板、不用粘贴。
     *
     * ═══ 为什么需要它 ═══
     *
     * 以前 AI 要填一个搜索框/登录框，只能 clipboard_set + 长按 + 点「粘贴」——
     * 用户看到的是「文字被粘贴进去」，而不是像人打字那样直接出现在光标处。
     * 而且这会污染用户剪贴板，多步操作还容易失败。
     *
     * ACCESSIBILITY 提供的 ACTION_SET_TEXT 可以一步到位：
     * 找到可编辑节点，把文本作为 ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE 传进去，
     * 文字立刻出现在框里，且不碰剪贴板。系统自带的「自动填充」用的就是这套 API。
     *
     * ═══ 找输入框的顺序 ═══
     *
     *  1. 若指定了 target 文字：先按文字找到它附近的可编辑节点（如「搜索」框）
     *  2. 否则用系统焦点（AccessibilityNodeInfo.FOCUS_INPUT）——最准
     *  3. 都没有就在窗口里扫第一个 isEditable 的节点
     *
     * 找不到就返回失败原因，交给上层决定是否退回粘贴，绝不静默失败。
     *
     * @param displayId 虚拟屏 id；传 -1 表示用主屏幕的当前窗口
     * @param text 要写入的文字（会整体替换原有内容）
     * @param target 可选：用来定位输入框的提示文字
     * @param append true = 追加到末尾，false = 整体替换
     */
    fun setText(
        displayId: Int,
        text: String,
        target: String? = null,
        append: Boolean = false,
    ): String {
        val roots = if (displayId >= 0) {
            windowsFor(displayId).mapNotNull { it.root }
        } else {
            listOfNotNull(rootInActiveWindow)
        }
        if (roots.isEmpty()) return "FAIL:无障碍读取不到窗口（应用可能还没绘制）"

        // 1) 指定了提示文字：按它找邻近的可编辑节点
        if (!target.isNullOrBlank()) {
            for (root in roots) {
                val hits = ArrayList<AccessibilityNodeInfo>()
                collectTextMatches(root, target.trim(), 0, hits)
                for (h in hits) {
                    val edit = editableSelfOrDescendant(h) ?: editableAncestorOf(h) ?: continue
                    if (writeInto(edit, text, append)) return "OK:已写入（按提示「$target」定位）"
                }
            }
        }

        // 2) 系统焦点
        for (root in roots) {
            val focused = runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
            val edit = focused?.let { editableSelfOrDescendant(it) ?: editableAncestorOf(it) }
            if (edit != null && writeInto(edit, text, append)) return "OK:已写入（焦点输入框）"
        }

        // 3) 兜底：扫第一个可编辑节点
        for (root in roots) {
            val edit = firstEditable(root, 0) ?: continue
            if (writeInto(edit, text, append)) return "OK:已写入（第一个输入框）"
        }

        return "FAIL:没找到可编辑的输入框。先用 tap_text 点一下输入框让它获得焦点，再 type_text"
    }

    /** 自身可编辑就返回自身，否则在子树里找第一个可编辑节点。 */
    private fun editableSelfOrDescendant(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        return firstEditable(node, 0)
    }

    private fun firstEditable(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 30) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val r = firstEditable(runCatching { node.getChild(i) }.getOrNull(), depth + 1)
            if (r != null) return r
        }
        return null
    }

    /** 往上找最近的可编辑祖先（点的是输入框里的文字时，真正的框在父层）。 */
    private fun editableAncestorOf(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = node.parent
        var guard = 0
        while (cur != null && guard++ < 8) {
            if (cur.isEditable) return cur
            cur = cur.parent
        }
        return null
    }

    /**
     * 真正执行写入。
     *
     * ACTION_SET_TEXT 需要节点 focusable 且已获得焦点，否则部分应用会忽略。
     * 所以先 ACTION_FOCUS，再 SET_TEXT；两者都试过仍失败就返回 false，
     * 由调用方退回别的方案。
     */
    private fun writeInto(node: AccessibilityNodeInfo, text: String, append: Boolean): Boolean {
        runCatching { if (!node.isFocused) node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }

        val payload = if (append) {
            // 追加：把已有内容接在前面。节点自身 text 就是当前内容
            (node.text?.toString().orEmpty()) + text
        } else {
            text
        }
        val args = android.os.Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                payload,
            )
        }
        val ok = runCatching {
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
        if (ok) return true

        /*
         * 少数自绘输入框不认 ACTION_SET_TEXT，退回「聚焦 + 逐个输入」也做不到
         * （无障碍没有直接打字 API）。这里如实返回失败，由上层决定用剪贴板兜底，
         * 不要假装成功 —— 否则 AI 会以为已经填好了。
         */
        return false
    }

    /* ═════════════ 主屏幕手势 ═════════════ */

    /** 手势是否真的被系统执行完（dispatchGesture 成功只代表“已派发”）。 */
    private fun dispatch(path: Path, durationMs: Long, done: (Boolean) -> Unit): Boolean {
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(20, 3000))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = done(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = done(false)
        }, main)
    }

    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y); lineTo(x, y) }
        return dispatch(path, 40) {}
    }

    /** 点击并等待系统完成回调：返回 false 表示手势被取消（例如被别的窗口拦截）。 */
    fun tapAwait(x: Float, y: Float, timeoutMs: Long = 1200): Boolean {
        val latch = java.util.concurrent.CountDownLatch(1)
        var ok = false
        val path = Path().apply { moveTo(x, y); lineTo(x, y) }
        val sent = dispatch(path, 40) { done -> ok = done; latch.countDown() }
        if (!sent) return false
        latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        return ok
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 300): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        return dispatch(path, durationMs) {}
    }

    fun global(action: Int): Boolean = performGlobalAction(action)

    /* ═════════════ 配对辅助 ═════════════ */

    private fun collect(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (node == null || depth > 20 || sb.length > 4000) return
        node.text?.let { if (it.isNotEmpty()) sb.append(it).append('\n') }
        for (i in 0 until node.childCount) collect(node.getChild(i), sb, depth + 1)
    }

    /** 只在“允许 USB 调试吗”这类弹窗上点允许。 */
    private fun autoAllow(all: String, root: AccessibilityNodeInfo) {
        val isAdbAuthDialog = all.contains("USB 调试") &&
            (all.contains("允许") || all.contains("始终允许")) &&
            (all.contains("RSA") || all.contains("指纹") || all.contains("始终允许"))
        if (!isAdbAuthDialog) return
        for (label in listOf("始终允许", "允许")) {
            val nodes = runCatching { root.findAccessibilityNodeInfosByText(label) }.getOrNull() ?: continue
            for (node in nodes) {
                var target: AccessibilityNodeInfo? = node
                var hop = 0
                while (target != null && hop < 3) {
                    if (target.isClickable) {
                        runCatching { target.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                        WirelessDebug.expectAuth = false
                        return
                    }
                    target = target.parent
                    hop++
                }
            }
        }
    }

    override fun onInterrupt() {
    }

    companion object {
        @Volatile
        var instance: CxyraAccessibilityService? = null
            private set
    }
}
