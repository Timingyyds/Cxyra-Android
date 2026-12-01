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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.agent.AgentConfig
import cxyra.agent.mcp.McpClient
import cxyra.agent.mcp.McpServerSpec
import cxyra.agent.mcp.McpServerState
import cxyra.agent.mcp.McpStore
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcChevronRight
import cxyra.agent.ui.IcCheckL
import cxyra.agent.ui.IcShieldCheck
import cxyra.agent.ui.IcRefresh
import cxyra.agent.ui.IcChevronDown
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.IcCopy
import cxyra.agent.ui.IcMore
import cxyra.agent.ui.IcPlus
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * MCP 服务器管理（样式对齐 chatcn 的 MCP server manager）：
 * 一行一个服务器 —— 名称 + transport 标签 + 端点/命令，状态用文字说明（已连接 / 需要登录 / 连接失败 / 已关闭），
 * 工具数量与延迟同行展示；每个状态只给一个该做的动作（重试 / 登录 / 启用），停用与删除在行菜单里。
 * 配置与 Claude Desktop / mcp-hub 的 mcpServers JSON 完全互通，可整段粘贴导入。
 */
@Composable
fun McpServersPage(scope: CoroutineScope) {
    val p = Tok
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val en = AgentConfig.profileLanguage == "en"

    var specs by remember { mutableStateOf(McpStore.load(ctx)) }
    var states by remember { mutableStateOf(McpClient.snapshot()) }
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editor by remember { mutableStateOf<McpDraft?>(null) }
    var importing by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            states = McpClient.snapshot()
            delay(1000)
        }
    }

    fun persist(list: List<McpServerSpec>) {
        specs = list
        McpClient.save(ctx, list)
        states = McpClient.snapshot()
    }

    fun connect(spec: McpServerSpec) {
        scope.launch {
            McpClient.connect(spec)
            states = McpClient.snapshot()
        }
    }

    fun persistAndConnect(list: List<McpServerSpec>, connectNames: Collection<String>) {
        persist(list)
        list.filter { it.name in connectNames && it.enabled }.forEach { connect(it) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {

        /* 标题行：MCP 服务器 · N ／ 添加服务器 */
        Row(
            Modifier.fillMaxWidth().padding(start = 2.dp, end = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (en) "MCP servers" else "MCP 服务器",
                    style = txt(13.5f, 18f, FontWeight.Medium),
                    color = p.textPrimary
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "${specs.size}",
                    style = txt(13f, 18f),
                    color = p.textSecondary
                )
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.bgPrimary)
                    .border(1.dp, p.border, RoundedCornerShape(8.dp))
                    .clickable {
                        editor = McpDraft()
                        importing = false
                        notice = null
                    }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(IcPlus, 13.dp, p.iconPrimary)
                Text(
                    if (en) "Add server" else "添加服务器",
                    style = txt(12f, 16f, FontWeight.Medium),
                    color = p.textPrimary
                )
            }
        }

        notice?.let { msg ->
            Text(
                msg,
                style = txt(11.5f, 16f),
                color = p.textSecondary,
                modifier = Modifier.padding(start = 2.dp)
            )
        }

        /* 编辑 / 新建 */
        editor?.let { draft ->
            McpEditorCard(
                draft = draft,
                existing = specs.map { it.name },
                scope = scope,
                onChange = { editor = it },
                onCancel = { editor = null },
                onSave = { spec ->
                    val list = if (draft.original == null) {
                        specs + spec
                    } else {
                        specs.map { if (it.name == draft.original) spec else it }
                    }
                    persist(list)
                    editor = null
                    notice = if (en) "Saved ${spec.name}" else "已保存 ${spec.name}"
                    if (spec.enabled) connect(spec)
                    // 改名时清掉旧连接
                    draft.original?.takeIf { it != spec.name }?.let { McpClient.disconnect(it) }
                },
            )
        }

        /* JSON 导入 */
        if (importing) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.bgPrimary)
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (en) "Import mcpServers JSON" else "导入 mcpServers JSON",
                    style = txt(12.5f, 17f, FontWeight.Medium),
                    color = p.textPrimary
                )
                Text(
                    if (en) "Paste a config from Claude Desktop, Cursor or mcp-hub. Same names are overwritten."
                    else "粘贴 Claude Desktop / Cursor / mcp-hub 的配置，同名服务器会被覆盖。",
                    style = txt(11f, 15f),
                    color = p.textSecondary
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 220.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.bgSecondary)
                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                        .padding(8.dp)
                ) {
                    if (importText.isBlank()) {
                        Text(
                            "{\n  \"mcpServers\": {\n    \"files\": { \"command\": \"npx\", \"args\": [\"-y\", \"@modelcontextprotocol/server-filesystem\", \"/sdcard\"] }\n  }\n}",
                            style = txt(10f, 14f, mono = true),
                            color = p.textTertiary
                        )
                    }
                    BasicTextField(
                        value = importText,
                        onValueChange = { importText = it; importError = null },
                        textStyle = txt(10.5f, 15f, mono = true).copy(color = p.textPrimary),
                        cursorBrush = SolidColor(p.textPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                importError?.let {
                    Text(it, style = txt(11f, 15f), color = Color(0xFFDC2626))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    McpButton(if (en) "Import" else "导入", primary = true) {
                        val parsed = runCatching { McpStore.parseServersJson(importText) }.getOrNull()
                        if (parsed.isNullOrEmpty()) {
                            importError = if (en) "Invalid JSON or no servers found" else "JSON 无效，或没有解析到服务器"
                        } else {
                            val names = parsed.map { it.name }.toSet()
                            val merged = specs.filterNot { it.name in names } + parsed
                            persistAndConnect(merged, names)
                            importing = false
                            importText = ""
                            notice = if (en) "Imported ${parsed.size} server(s)" else "已导入 ${parsed.size} 个服务器"
                        }
                    }
                    McpButton(if (en) "Cancel" else "取消") {
                        importing = false
                        importText = ""
                        importError = null
                    }
                }
            }
        }

        /* 空状态 */
        if (specs.isEmpty() && editor == null && !importing) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.bgSecondary)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    if (en) "No MCP servers yet" else "还没有 MCP 服务器",
                    style = txt(12.5f, 18f, FontWeight.Medium),
                    color = p.textPrimary
                )
                Text(
                    if (en) "Add one to hand its tools to the agent."
                    else "添加一个，把它的工具交给智能体使用（stdio / HTTP / SSE 均可）。",
                    style = txt(11.5f, 16f),
                    color = p.textSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }

        /* 服务器列表：一张卡片，行间分隔线 */
        if (specs.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.bgPrimary)
                    .border(1.dp, p.border.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
            ) {
                specs.forEachIndexed { index, spec ->
                    val st = states.firstOrNull { it.name == spec.name }
                    McpServerRow(
                        spec = spec,
                        state = st,
                        open = expanded.contains(spec.name),
                        onToggleOpen = {
                            expanded = if (expanded.contains(spec.name)) expanded - spec.name
                            else expanded + spec.name
                        },
                        onRetry = { connect(spec) },
                        onEnable = { on ->
                            val list = specs.map { if (it.name == spec.name) it.copy(enabled = on) else it }
                            persist(list)
                            if (on) connect(spec) else McpClient.disconnect(spec.name)
                        },
                        onEdit = {
                            editor = McpDraft.from(spec)
                            importing = false
                        },
                        onRemove = {
                            McpClient.disconnect(spec.name)
                            persist(specs.filterNot { it.name == spec.name })
                        },
                        onCopy = {
                            clipboard.setText(AnnotatedString(McpStore.toServersJson(listOf(spec))))
                            notice = if (en) "Copied ${spec.name} JSON" else "已复制 ${spec.name} 的 JSON"
                        },
                    )
                    if (index < specs.lastIndex) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.9f)))
                    }
                }
            }
        }

        /* 底部动作 */
        Row(
            Modifier.fillMaxWidth().padding(start = 2.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TextLink(
                if (en) "Import JSON" else "导入 JSON",
                p.textSecondary,
                IcChevronRight,
            ) {
                importing = !importing
                editor = null
                importError = null
            }
            TextLink(
                if (en) "Copy config" else "复制配置",
                p.textSecondary,
                IcCopy,
            ) {
                clipboard.setText(AnnotatedString(McpStore.toServersJson(specs)))
                notice = if (en) "Copied mcpServers JSON" else "已复制完整 mcpServers JSON"
            }
            TextLink(
                if (en) "Reconnect all" else "全部重连",
                p.textSecondary,
                IcRefresh,
            ) {
                scope.launch {
                    specs.filter { it.enabled }.forEach { McpClient.connect(it) }
                    states = McpClient.snapshot()
                }
            }
        }

        val injected = McpClient.boundTools().size
        Text(
            if (en) "$injected tool(s) exposed to the agent right now."
            else "当前已向智能体注入 $injected 个 MCP 工具（连接成功后立即生效，新消息即可调用）。",
            style = txt(11f, 15f),
            color = if (injected > 0) Color(0xFF16A34A) else p.textTertiary,
            modifier = Modifier.padding(start = 2.dp, top = 2.dp)
        )

        Text(
            if (en) "Config is compatible with Claude Desktop / Cursor / mcp-hub mcpServers JSON."
            else "配置与 Claude Desktop / Cursor / mcp-hub 的 mcpServers JSON 完全互通；stdio 服务器走内置终端（npx / node / python 已就绪）。",
            style = txt(10.5f, 15f),
            color = p.textTertiary,
            modifier = Modifier.padding(start = 2.dp, top = 2.dp, bottom = 8.dp)
        )
    }
}

/* ───────────────────────── 行 ───────────────────────── */

@Composable
private fun McpServerRow(
    spec: McpServerSpec,
    state: McpServerState?,
    open: Boolean,
    onToggleOpen: () -> Unit,
    onRetry: () -> Unit,
    onEnable: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    onCopy: () -> Unit,
) {
    val p = Tok
    val en = AgentConfig.profileLanguage == "en"
    var menu by remember { mutableStateOf(false) }

    val status = when {
        !spec.enabled -> "disabled"
        state == null -> "idle"
        else -> state.status
    }
    val tone = when (status) {
        "connected" -> Color(0xFF16A34A)
        "needs-auth" -> Color(0xFFD97706)
        "error" -> Color(0xFFDC2626)
        "disabled" -> p.textTertiary
        else -> Accent500
    }
    val statusText = when (status) {
        "connected" -> if (en) "Connected" else "已连接"
        "needs-auth" -> if (en) "Sign in needed" else "需要登录"
        "error" -> if (en) "Error" else "连接失败"
        "disabled" -> if (en) "Off" else "已关闭"
        "idle" -> if (en) "Not connected" else "未连接"
        else -> if (en) "Connecting" else "连接中"
    }
    val toolCount = state?.tools?.size ?: 0

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.Top
        ) {
            /* 展开箭头 */
            Box(
                Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onToggleOpen() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    IcChevronDown, 12.dp, p.iconTertiary,
                    Modifier.rotate(if (open) 0f else -90f)
                )
            }
            Spacer(Modifier.width(4.dp))

            Column(Modifier.weight(1f)) {
                /* 名称 + transport 标签 */
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        spec.name,
                        style = txt(13f, 18f, FontWeight.Medium),
                        color = if (spec.enabled) p.textPrimary else p.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(p.bgTertiary)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            spec.transport,
                            style = txt(9f, 12f, mono = true),
                            color = p.textSecondary
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                /* 端点 / 命令 */
                Text(
                    spec.target,
                    style = txt(10.5f, 15f, mono = true),
                    color = p.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                /* 状态 + 工具数 + 延迟 */
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val icon = when (status) {
                        "connected" -> IcCheckL
                        "error" -> IcCloseX
                        "needs-auth" -> IcShieldCheck
                        "disabled", "idle" -> IcCloseX
                        else -> IcRefresh
                    }
                    Icon(icon, 11.dp, tone)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        statusText,
                        style = txt(11.5f, 15f, FontWeight.Medium),
                        color = tone
                    )
                    Text(
                        buildString {
                            append(" · ")
                            append(if (en) "$toolCount tools" else "$toolCount 个工具")
                            state?.latencyMs?.let { append(" · ${it}ms") }
                        },
                        style = txt(11.5f, 15f),
                        color = p.textSecondary,
                        maxLines = 1
                    )
                }
            }

            /* 该状态需要的唯一动作 */
            if (status == "idle") {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .border(1.dp, p.border, RoundedCornerShape(7.dp))
                        .clickable { onRetry() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(IcCloseX, 10.dp, p.textPrimary)
                        Text(
                            if (en) "Connect" else "连接",
                            style = txt(11f, 15f, FontWeight.Medium),
                            color = p.textPrimary
                        )
                    }
                }
            }
            if (status == "error" || status == "needs-auth") {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (status == "needs-auth") p.textPrimary else Color.Transparent)
                        .border(
                            1.dp,
                            if (status == "needs-auth") p.textPrimary else p.border,
                            RoundedCornerShape(7.dp)
                        )
                        .clickable { onRetry() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    val fg = if (status == "needs-auth") p.bgPrimary else p.textPrimary
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(if (status == "needs-auth") IcShieldCheck else IcRefresh, 10.dp, fg)
                        Text(
                            when (status) {
                                "needs-auth" -> if (en) "Sign in" else "登录"
                                else -> if (en) "Retry" else "重试"
                            },
                            style = txt(11f, 15f, FontWeight.Medium),
                            color = fg
                        )
                    }
                }
            }

            /* 行菜单 */
            Box {
                Box(
                    Modifier
                        .padding(start = 2.dp)
                        .size(20.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .clickable { menu = true },
                    contentAlignment = Alignment.Center
                ) { Icon(IcMore, 14.dp, p.iconSecondary) }
                androidx.compose.material3.DropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                ) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(if (en) "Edit" else "编辑", style = txt(12f, 16f)) },
                        onClick = { menu = false; onEdit() }
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = {
                            Text(
                                if (spec.enabled) (if (en) "Turn off" else "关闭")
                                else (if (en) "Turn on" else "启用"),
                                style = txt(12f, 16f)
                            )
                        },
                        onClick = { menu = false; onEnable(!spec.enabled) }
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(if (en) "Copy JSON" else "复制 JSON", style = txt(12f, 16f)) },
                        onClick = { menu = false; onCopy() }
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(if (en) "Remove" else "删除", style = txt(12f, 16f), color = Color(0xFFDC2626)) },
                        onClick = { menu = false; onRemove() }
                    )
                }
            }
        }

        /* 没展开也先把失败原因露出来：这是"AI 不认识 MCP"最常见的现场 */
        if (!open && status == "error" && !state?.error.isNullOrBlank()) {
            Text(
                state!!.error!!,
                style = txt(11f, 16f),
                color = Color(0xFFDC2626),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(start = 34.dp, end = 12.dp, bottom = 8.dp)
            )
        }

        /* 展开区：错误原因 + 工具清单 */
        if (open) {
            if (!state?.error.isNullOrBlank()) {
                Text(
                    state!!.error!!,
                    style = txt(11f, 16f),
                    color = p.textSecondary,
                    modifier = Modifier.fillMaxWidth().padding(start = 34.dp, end = 12.dp, bottom = 8.dp)
                )
            }
            val tools = state?.tools.orEmpty()
            if (tools.isEmpty()) {
                Text(
                    if (status == "connected") {
                        if (en) "Connected, but the server exposes no tools."
                        else "已连接，但该服务器没有提供工具。"
                    } else {
                        if (en) "No tools listed while not connected."
                        else "未连接成功，暂无工具。"
                    },
                    style = txt(11f, 16f),
                    color = p.textTertiary,
                    modifier = Modifier.fillMaxWidth().padding(start = 34.dp, end = 12.dp, bottom = 10.dp)
                )
            } else {
                Column(
                    Modifier.fillMaxWidth().padding(start = 34.dp, end = 12.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    tools.forEach { t ->
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                t.name,
                                style = txt(10.5f, 14f, FontWeight.Medium, mono = true),
                                color = p.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (t.description.isNotBlank()) {
                                Text(
                                    t.description,
                                    style = txt(10.5f, 14f),
                                    color = p.textTertiary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Text(
                        if (en) "Callable by the agent as mcp__${spec.name}__<tool>"
                        else "智能体可直接调用：mcp__${spec.name}__<工具名>",
                        style = txt(9.5f, 13f, mono = true),
                        color = p.textTertiary
                    )
                }
            }
        }
    }
}

/* ───────────────────────── 编辑表单 ───────────────────────── */

private data class McpDraft(
    var name: String = "",
    var transport: String = "stdio",
    var command: String = "",
    var args: String = "",
    var env: String = "",
    var url: String = "",
    var headers: String = "",
    var enabled: Boolean = true,
    var original: String? = null,
) {
    companion object {
        fun from(s: McpServerSpec) = McpDraft(
            name = s.name,
            transport = s.transport,
            command = s.command,
            args = s.args.joinToString("\n"),
            env = s.env.entries.joinToString("\n") { "${it.key}=${it.value}" },
            url = s.url,
            headers = s.headers.entries.joinToString("\n") { "${it.key}: ${it.value}" },
            enabled = s.enabled,
            original = s.name,
        )
    }
}

private fun parseArgs(raw: String): List<String> {
    val lines = raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.size > 1) return lines
    val one = lines.firstOrNull() ?: return emptyList()
    // 单行：按空格拆，支持 "..." / '...'
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var quote: Char? = null
    for (c in one) {
        when {
            quote != null && c == quote -> quote = null
            quote == null && (c == '"' || c == '\'') -> quote = c
            quote == null && c.isWhitespace() -> {
                if (cur.isNotEmpty()) { out += cur.toString(); cur.clear() }
            }
            else -> cur.append(c)
        }
    }
    if (cur.isNotEmpty()) out += cur.toString()
    return out
}

private fun parseKv(raw: String, sep: Char): Map<String, String> =
    raw.split("\n").mapNotNull { line ->
        val t = line.trim()
        if (t.isEmpty() || t.startsWith("#")) return@mapNotNull null
        val i = t.indexOf(sep)
        if (i <= 0) null else t.substring(0, i).trim() to t.substring(i + 1).trim()
    }.toMap()

@Composable
private fun McpEditorCard(
    draft: McpDraft,
    existing: List<String>,
    scope: CoroutineScope,
    onChange: (McpDraft) -> Unit,
    onCancel: () -> Unit,
    onSave: (McpServerSpec) -> Unit,
) {
    val p = Tok
    val en = AgentConfig.profileLanguage == "en"
    var error by remember { mutableStateOf<String?>(null) }

    fun d(block: McpDraft.() -> McpDraft) = onChange(draft.block())

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.bgPrimary)
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                if (draft.original == null) (if (en) "New server" else "添加服务器")
                else (if (en) "Edit server" else "编辑服务器"),
                style = txt(13f, 18f, FontWeight.Medium),
                color = p.textPrimary
            )
            Box(
                Modifier.size(22.dp).clip(CircleShape).clickable { onCancel() },
                contentAlignment = Alignment.Center
            ) { Icon(IcCloseX, 12.dp, p.iconSecondary) }
        }

        McpField(if (en) "Name" else "名称", draft.name, mono = true) { d { copy(name = it) } }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("stdio", "http", "sse").forEach { t ->
                val sel = draft.transport == t
                Box(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (sel) p.bgTertiary else Color.Transparent)
                        .border(1.dp, if (sel) p.border else p.border.copy(alpha = 0.6f), RoundedCornerShape(7.dp))
                        .clickable { d { copy(transport = t) } }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        t,
                        style = txt(11f, 15f, FontWeight.Medium, mono = true),
                        color = if (sel) p.textPrimary else p.textSecondary
                    )
                }
            }
        }

        if (draft.transport == "stdio") {
            McpField(if (en) "Command" else "启动命令（如 npx / node / python）", draft.command, mono = true) {
                d { copy(command = it) }
            }
            McpField(
                if (en) "Arguments (one per line)" else "参数（每行一个）",
                draft.args, mono = true, lines = 2
            ) { d { copy(args = it) } }
            McpField(
                if (en) "Environment (KEY=VALUE per line)" else "环境变量（每行 KEY=VALUE）",
                draft.env, mono = true, lines = 2
            ) { d { copy(env = it) } }
        } else {
            McpField(
                if (draft.transport == "sse") (if (en) "SSE endpoint URL" else "SSE 端点地址")
                else (if (en) "Endpoint URL" else "端点地址（https://.../mcp）"),
                draft.url, mono = true
            ) { d { copy(url = it) } }
            McpField(
                if (en) "Headers (KEY: VALUE per line)" else "请求头（每行 KEY: VALUE）",
                draft.headers, mono = true, lines = 2
            ) { d { copy(headers = it) } }
        }

        /* 启用开关 */
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 30.dp, height = 18.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (draft.enabled) Accent500 else p.bgTertiary)
                    .clickable { d { copy(enabled = !enabled) } },
                contentAlignment = if (draft.enabled) Alignment.CenterEnd else Alignment.CenterStart
            ) {
                Box(
                    Modifier
                        .padding(horizontal = 2.dp)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                if (en) "Enabled (connect on save)" else "启用（保存后立即连接）",
                style = txt(11.5f, 16f),
                color = p.textSecondary
            )
        }

        error?.let { Text(it, style = txt(11f, 15f), color = Color(0xFFDC2626)) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            McpButton(if (en) "Save" else "保存", primary = true) {
                val name = draft.name.trim()
                val transport = draft.transport
                val command = draft.command.trim()
                val url = draft.url.trim()
                val problem = when {
                    name.isBlank() -> if (en) "Name is required" else "请填写名称"
                    name != draft.original && existing.contains(name) ->
                        if (en) "A server with this name already exists" else "已存在同名服务器"
                    !name.all { it.isLetterOrDigit() || it == '_' || it == '-' } ->
                        if (en) "Name: letters, digits, _ and - only" else "名称只能用字母、数字、下划线和短横线"
                    transport == "stdio" && command.isBlank() -> if (en) "Command is required" else "请填写启动命令"
                    transport != "stdio" && !url.startsWith("http") ->
                        if (en) "URL must start with http" else "端点必须以 http 开头"
                    else -> null
                }
                if (problem != null) {
                    error = problem
                } else {
                    onSave(
                        McpServerSpec(
                            name = name,
                            transport = transport,
                            command = command,
                            args = parseArgs(draft.args),
                            env = parseKv(draft.env, '='),
                            url = url,
                            headers = parseKv(draft.headers, ':'),
                            enabled = draft.enabled,
                        )
                    )
                }
            }
            McpButton(if (en) "Cancel" else "取消") { onCancel() }
        }
    }
}

@Composable
private fun McpField(
    label: String,
    value: String,
    mono: Boolean = false,
    lines: Int = 1,
    onChange: (String) -> Unit,
) {
    val p = Tok
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = txt(10.5f, 14f), color = p.textTertiary)
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (lines > 1) 22.dp * lines else 30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(p.bgSecondary)
                .border(1.dp, p.border, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 7.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = lines == 1,
                textStyle = txt(11.5f, 16f, mono = mono).copy(color = p.textPrimary),
                cursorBrush = SolidColor(p.textPrimary),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun McpButton(label: String, primary: Boolean = false, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (primary) p.textPrimary else Color.Transparent)
            .border(1.dp, if (primary) p.textPrimary else p.border, RoundedCornerShape(7.dp))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 5.dp)
    ) {
        Text(
            label,
            style = txt(11.5f, 16f, FontWeight.Medium),
            color = if (primary) p.bgPrimary else p.textPrimary
        )
    }
}

@Composable
private fun TextLink(
    label: String,
    color: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .clickable { onClick() }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        icon?.let { Icon(it, 11.dp, color) }
        Text(
            label,
            style = txt(11.5f, 16f, FontWeight.Medium),
            color = color
        )
    }
}
