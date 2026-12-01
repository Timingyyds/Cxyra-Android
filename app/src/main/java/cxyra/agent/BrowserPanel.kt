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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cxyra.agent.agent.BrowserRuntime
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.BodyMedium
import cxyra.agent.ui.BodyRegular
import cxyra.agent.ui.Caption1Medium
import cxyra.agent.ui.Caption2Medium
import cxyra.agent.ui.IcChevronRight
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.IcGlobe
import cxyra.agent.ui.IcRefresh
import cxyra.agent.ui.IcTerminal
import cxyra.agent.ui.Tok
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun BrowserContent(state: AppState) {
    val p = Tok
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var snap by remember { mutableStateOf(BrowserRuntime.snapshot()) }
    var address by remember { mutableStateOf("") }
    var addressEditing by remember { mutableStateOf(false) }
    var toolbox by remember { mutableStateOf(false) }
    var toolTab by remember { mutableIntStateOf(0) }
    var domText by remember { mutableStateOf("") }
    var consoleInput by remember { mutableStateOf("") }
    var consoleOutput by remember { mutableStateOf("") }
    var openNetId by remember { mutableIntStateOf(-1) }

    LaunchedEffect(Unit) {
        BrowserRuntime.init(ctx)
        while (true) {
            val current = BrowserRuntime.snapshot()
            snap = current
            if (!addressEditing && current.url != "about:blank" && current.url.isNotEmpty()) {
                address = current.url
            }
            delay(320)
        }
    }

    fun go() {
        val target = address.trim()
        if (target.isBlank()) return
        addressEditing = false
        scope.launch {
            if (!BrowserRuntime.navigate(target)) {
                val message = BrowserRuntime.lastNavigateError.ifBlank { "无法打开：$target" }
                android.widget.Toast.makeText(ctx, message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(p.bgSecondary)
                .border(1.dp, p.border, RoundedCornerShape(11.dp))
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavIcon(IcChevronRight, rotation = 180f, enabled = snap.ready) {
                scope.launch { BrowserRuntime.goBack() }
            }
            NavIcon(IcChevronRight, rotation = 0f, enabled = snap.ready) {
                scope.launch { BrowserRuntime.goForward() }
            }
            NavIcon(IcRefresh, enabled = snap.ready) {
                scope.launch {
                    if (snap.loading) BrowserRuntime.stopLoading() else BrowserRuntime.reload()
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.bgFull)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = address,
                    onValueChange = { address = it },
                    singleLine = true,
                    textStyle = Caption1Medium.copy(color = p.textPrimary),
                    cursorBrush = SolidColor(Accent500),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { addressEditing = it.isFocused },
                )
                if (address.isEmpty()) {
                    Text("输入网址或搜索内容", style = Caption1Medium, color = p.textTertiary)
                }
            }
            if (snap.loading) {
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Accent500),
                )
            }
            NavIcon(IcTerminal, enabled = snap.ready) {
                toolbox = !toolbox
                if (toolbox && toolTab == 1) {
                    scope.launch { domText = BrowserRuntime.pageHtml() }
                }
            }
            NavIcon(IcCloseX, enabled = snap.ready) {
                scope.launch { BrowserRuntime.navigate("about:blank") }
                address = ""
            }
        }

        if (snap.loading || snap.progress in 1..99) {
            LinearProgressIndicator(
                progress = { snap.progress.coerceIn(0, 100) / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp).padding(top = 2.dp),
                color = Accent500,
                trackColor = Color.Transparent,
            )
        }

        /* 网页区域：尺寸固定为整个可用高度，不随工具箱开关变化 */
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxSize()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White),
            ) {
                val webCtx = androidx.compose.ui.platform.LocalContext.current
                val panelWebView = androidx.compose.runtime.remember {
                    BrowserRuntime.webView(webCtx)
                }
                androidx.compose.runtime.DisposableEffect(Unit) {
                    onDispose {
                        (panelWebView.parent as? android.view.ViewGroup)?.removeView(panelWebView)
                    }
                }
                AndroidView(
                    factory = { _ ->
                        (panelWebView.parent as? android.view.ViewGroup)?.removeView(panelWebView)
                        panelWebView
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            /* 工具箱：底部抽屉叠在网页之上，不改变网页本身的尺寸 */
            if (toolbox) {
                ToolboxPanel(
                    snap = snap,
                    tab = toolTab,
                    onTab = { tab ->
                        toolTab = tab
                        if (tab == 1) scope.launch { domText = BrowserRuntime.pageHtml() }
                    },
                    domText = domText,
                    onRefreshDom = { scope.launch { domText = BrowserRuntime.pageHtml() } },
                    consoleInput = consoleInput,
                    consoleOutput = consoleOutput,
                    onConsoleInput = { consoleInput = it },
                    onRunConsole = {
                        val js = consoleInput.trim()
                        if (js.isNotEmpty()) {
                            scope.launch {
                                val value = runCatching { BrowserRuntime.evalJs(js) }
                                    .getOrElse { "执行失败：${it.message}" }
                                consoleOutput = if (value.isBlank()) "(无返回值)" else value.take(20_000)
                            }
                        }
                    },
                    openNetId = openNetId,
                    onOpenNet = { id -> openNetId = if (openNetId == id) -1 else id },
                    onClear = {
                        when (toolTab) {
                            0 -> {
                                BrowserRuntime.clearNetwork()
                                openNetId = -1
                            }
                            1 -> scope.launch { domText = BrowserRuntime.pageHtml() }
                            else -> {
                                BrowserRuntime.clearConsole()
                                consoleOutput = ""
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        /* 网络/源码/控制台占面板高度的 46%：比例可读，且网页尺寸不动 */
                        .fillMaxHeight(0.46f)
                        .padding(top = 6.dp),
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().height(18.dp).padding(top = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(IcGlobe, null, tint = p.iconTertiary, modifier = Modifier.size(11.dp))
            Text(
                snap.title.ifBlank { snap.url.ifBlank { "内置浏览器" } },
                style = Caption2Medium,
                color = p.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp).weight(1f),
            )
            Text("DevTools: chrome://inspect", style = Caption2Medium, color = p.textTertiary)
        }
    }
}

@Composable
private fun ToolboxPanel(
    snap: BrowserRuntime.Snapshot,
    tab: Int,
    onTab: (Int) -> Unit,
    domText: String,
    onRefreshDom: () -> Unit,
    consoleInput: String,
    consoleOutput: String,
    onConsoleInput: (String) -> Unit,
    onRunConsole: () -> Unit,
    openNetId: Int,
    onOpenNet: (Int) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = Tok
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(p.bgSecondary)
            .border(1.dp, p.border, RoundedCornerShape(10.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolTab("网络", tab == 0) { onTab(0) }
            ToolTab("源码/DOM", tab == 1) { onTab(1) }
            ToolTab("控制台", tab == 2) { onTab(2) }
            Box(Modifier.weight(1f))
            Text(
                "清空/刷新",
                style = Caption2Medium,
                color = p.textSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onClear() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        when (tab) {
            0 -> NetworkLog(snap, openNetId, onOpenNet)
            1 -> DomView(domText, onRefreshDom)
            else -> ConsoleView(consoleInput, consoleOutput, onConsoleInput, onRunConsole)
        }
    }
}

@Composable
private fun ToolTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = Tok
    Text(
        label,
        style = Caption1Medium,
        color = if (selected) Accent500 else p.textSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) p.bgFull else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun NetworkLog(
    snap: BrowserRuntime.Snapshot,
    openId: Int,
    onOpen: (Int) -> Unit,
) {
    val p = Tok
    val entries = remember(snap.networkVersion) { BrowserRuntime.networkEntries(200) }
    if (entries.isEmpty()) {
        EmptyHint("暂无网络请求。打开页面后，fetch/XHR 请求会显示在这里。")
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
        items(entries, key = { it.id }) { entry ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onOpen(entry.id) }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.method,
                        style = Caption2Medium,
                        color = if (entry.status in 200..299) DiffPlusColor else p.textSecondary,
                        modifier = Modifier.width(42.dp),
                    )
                    Text(
                        entry.url,
                        style = Caption2Medium,
                        color = p.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        entry.status.toString(),
                        style = Caption2Medium,
                        color = p.textTertiary,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                Text(
                    "${entry.type} · ${entry.source} · ${entry.mime.ifBlank { "unknown" }} · ${entry.size} chars",
                    style = Caption2Medium,
                    color = p.textTertiary,
                    maxLines = 1,
                )
                if (openId == entry.id && entry.body.isNotBlank()) {
                    Text(
                        entry.body.take(4000),
                        style = Caption2Medium,
                        color = p.textSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 150.dp)
                            .verticalScroll(rememberScrollState())
                            .background(p.bgFull, RoundedCornerShape(4.dp))
                            .padding(6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DomView(domText: String, onRefresh: () -> Unit) {
    val p = Tok
    Column(Modifier.fillMaxSize()) {
        Text(
            if (domText.isBlank()) "点击刷新读取当前页面 DOM/源码" else "当前 DOM（${domText.length} 字符，已截断到 200K）",
            style = Caption2Medium,
            color = p.textTertiary,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onRefresh() }
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
        Text(
            domText,
            style = Caption2Medium,
            color = p.textSecondary,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp)
                .padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun ConsoleView(
    input: String,
    output: String,
    onInput: (String) -> Unit,
    onRun: () -> Unit,
) {
    val p = Tok
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.bgFull)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = input,
                    onValueChange = onInput,
                    singleLine = true,
                    textStyle = Caption2Medium.copy(color = p.textPrimary, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                    cursorBrush = SolidColor(Accent500),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onRun() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (input.isEmpty()) {
                    Text("在页面执行 JavaScript，例如 document.title", style = Caption2Medium, color = p.textTertiary)
                }
            }
            Text(
                "执行",
                style = Caption1Medium,
                color = Accent500,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onRun() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(
            output.ifBlank { BrowserRuntime.consoleSnapshot() },
            style = Caption2Medium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
            color = p.textSecondary,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp)
                .padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun EmptyHint(text: String) {
    val p = Tok
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = Caption1Medium, color = p.textTertiary)
    }
}

@Composable
private fun NavIcon(
    icon: ImageVector,
    enabled: Boolean,
    rotation: Float = 0f,
    onClick: () -> Unit,
) {
    val p = Tok
    Box(
        Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) p.iconSecondary else p.iconQuaternary,
            modifier = Modifier.size(16.dp).graphicsLayer(rotationZ = rotation),
        )
    }
}

private val DiffPlusColor = Color(0xFF1F9D55)