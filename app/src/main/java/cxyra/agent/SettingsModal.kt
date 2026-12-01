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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import java.util.TimeZone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Body2Medium
import cxyra.agent.ui.BodyMedium
import cxyra.agent.ui.BodyRegular
import cxyra.agent.ui.IcBookOpen
import cxyra.agent.ui.IcShieldCheck
import cxyra.agent.ui.IcBrackets
import cxyra.agent.ui.IcBranch
import cxyra.agent.ui.IcChevronDown
import cxyra.agent.ui.IcCheckL
import cxyra.agent.ui.IcChevronDownL
import cxyra.agent.ui.IcChevronRight
import cxyra.agent.ui.IcCloseX
import cxyra.agent.ui.IcDatabase
import cxyra.agent.ui.IcFolder2
import cxyra.agent.ui.IcGitMerge
import cxyra.agent.ui.IcImage as IcImageIcon
import cxyra.agent.ui.IcMic as IcMicIcon
import cxyra.agent.ui.IcPalette
import cxyra.agent.ui.IcPlug
import cxyra.agent.ui.IcPlug2
import cxyra.agent.ui.IcS6
import cxyra.agent.ui.IcSettingsLine
import cxyra.agent.ui.IcTools
import cxyra.agent.ui.IcUser
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

private data class NavItem(val label: String, val icon: ImageVector, val page: String?)
private data class NavGroup(val label: String, val items: List<NavItem>)

private val NAV = listOf(
    NavGroup(
        "设置", listOf(
            NavItem("常规", IcS6, "general"),
            NavItem("个人资料", IcUser, "profile"),
            NavItem("商城", IcFolder2, "marketplace"),
            NavItem("图画", IcImageIcon, "image"),
            NavItem("语音", IcMicIcon, "voice"),
            NavItem("MCP 服务器", IcPlug2, "mcp"),
            NavItem("权限", IcShieldCheck, "permissions"),
            NavItem("规则和工作流", IcBranch, null),
            NavItem("工具", IcTools, "tools"),
            NavItem("引擎", IcBrackets, "engine"),
            NavItem("存储", IcDatabase, "storage"),
        )
    ),
    NavGroup(
        "桌面应用", listOf(
            NavItem("常规", IcSettingsLine, null),
            NavItem("插件", IcPlug, null),
            NavItem("开发者", IcBrackets, null),
        )
    ),
    NavGroup(
        "自定义", listOf(
            NavItem("技能", IcBookOpen, null),
            NavItem("Git", IcGitMerge, null),
        )
    ),
)

@Composable
fun SettingsModal(state: AppState) {
    val p = Tok
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    /* 打开：从按钮位置（右下）放大滑入；关闭：缩小 + 模糊 + 滑回按钮 */
    val vis = remember { Animatable(0f) }
    LaunchedEffect(state.settingsOpen) {
        vis.animateTo(
            if (state.settingsOpen) 1f else 0f,
            tween(if (state.settingsOpen) 340 else 240, easing = EaseCubic)
        )
    }
    if (!state.settingsOpen && vis.value <= 0.001f) return
    val e = vis.value

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                /*
                 * 只在真正打开时才接管点击。
                 *
                 * 踩过的坑：关闭动画有 240ms，这段时间里 settingsOpen 已经是 false，
                 * 但整块全屏遮罩还在（要等 vis 归零才 return）。此时用户去点聊天框，
                 * 点击被这层正在淡出的遮罩吃掉 —— 表现就是「点一下没反应、
                 * 要点第二次才进聊天框」。
                 */
                enabled = state.settingsOpen,
            ) { state.settingsOpen = false },
        contentAlignment = Alignment.Center
    ) {
        // 面板背后：Aurora 背景。设置打开期间**暂停动画**（静态一帧），
// 否则 3 个无限动画会在整屏逐帧重绘径向渐变，叠上面板模糊必然掉帧。
        AuroraBackground(
            Modifier.fillMaxSize().graphicsLayer { alpha = e },
            animated = false,
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.08f)))

        val maxDialogH = maxHeight - 32.dp

        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .height(minOf(460.dp, maxDialogH))
                .graphicsLayer {
                    alpha = e
                    val s = 0.55f + 0.45f * e
                    scaleX = s
                    scaleY = s
                    // 从左下角的设置按钮位置展开 / 收回
                    transformOrigin = TransformOrigin(0f, 1f)
                    translationX = -(1f - e) * 220f
                    translationY = (1f - e) * 620f
                }
                // 注意：这里曾对整块面板做 .blur((1f-e)*10f)。
                // 模糊是对整棵子树做 GPU 采样，面板里还有列表/滚动/图标，
                // 每帧重算会直接掉到个位数帧率。改用「透明度 + 轻微缩放」入场，
                // 视觉上更干脆，也没有任何逐帧模糊开销。
                .shadow(
                    1.dp, RoundedCornerShape(24.dp), clip = false,
                    ambientColor = Color(0x14000000), spotColor = Color(0x14000000)
                )
                .clip(RoundedCornerShape(24.dp))
                .background(p.bgFull)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { }
        ) {
            /* section rail */
            Column(
                Modifier
                    .width(56.dp)
                    .fillMaxHeight()
                    .background(p.bgSecondary)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                NAV.forEach { group ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        group.items.forEach { item ->
                            val selected = item.page == state.settingsPage
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) p.bgTertiary else Color.Transparent)
                                    .clickable(enabled = item.page != null) {
                                        item.page?.let { state.settingsPage = it }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    item.icon, 20.dp,
                                    if (selected) p.iconPrimary else p.iconSecondary
                                )
                            }
                        }
                    }
                }
            }

            Box(Modifier.width(1.dp).fillMaxHeight().background(p.border))

            /* content */
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        pageTitle(state.settingsPage),
                        style = txt(18f, 24f, androidx.compose.ui.text.font.FontWeight.Medium),
                        color = p.textPrimary,
                        maxLines = 1
                    )
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(p.bgTertiary)
                            .clickable { state.settingsOpen = false },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(IcCloseX, 14.dp, p.iconSecondary)
                    }
                }

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 12.dp, bottom = 20.dp)
                ) {
                    when (state.settingsPage) {
                        "general" -> GeneralPage(state)
                        "profile" -> ProfilePage()
                        "storage" -> StoragePage(state)
                        "image" -> ImageSettingsPage(state)
                        "voice" -> VoiceSettingsPage(state)
                        "mcp" -> McpServersPage(scope)
                        "permissions" -> PermissionsPanel()
                        "tools" -> ToolsPage(state)
                        "engine" -> EnginePage(state)
                        "marketplace" -> MarketplacePage()
                    }
                }
            }
        }
    }
}

private val EaseCubic = androidx.compose.animation.core.CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

private fun settingsLabel(label: String): String = appText(label)

internal fun appText(label: String): String {
    if (cxyra.agent.agent.AgentConfig.profileLanguage != "en") return label
    return mapOf(
        "常规" to "General", "个人资料" to "Profile", "商城" to "Marketplace",
        "新对话" to "New chat", "现在" to "Now", "已就绪" to "Ready",
        "语音识别" to "Speech recognition", "语音合成" to "Speech synthesis",
        "当前厂商：" to "Current provider: ",
        "在底部输入框左侧点击模型名称，打开模型面板：选择厂商 → 填入 API Key → 保存 → 点「获取厂商模型」拉取真实模型列表并选择。各厂商只需一个 API Key 即可调取其全部模型。" to "Tap the model name beside the composer to choose a provider and model. Enter and save an API Key to fetch the provider's model list.",
        "ask=写文件/执行命令前弹审批卡；auto=自动执行" to "ask: approve writes and commands; auto: run automatically",
        "工作区路径（文件工具与 shell 的根）" to "Workspace path (file tools and shell root)",
        "搜索 API Key（留空时降级为免费抓取）" to "Search API Key (optional)",
        "引擎已就绪：发送消息将由真实模型驱动（工具调用 / 会话持久化 / 压缩 / 子代理均已启用）。" to "Engine ready: messages run on the real model with tools, persistence, compaction and subagents enabled.",
        "未配置 API Key：在底部点击模型名称打开面板，选择厂商并填入 API Key 即可启用智能体。" to "No API Key: tap the model name below, choose a provider and enter an API Key to enable the agent.",
        "已归档 12 个线程" to "12 archived threads",
        "高级" to "Advanced", "目前计划" to "Current plan", "升级至最大" to "Upgrade to max",
        "您使用的流量是常规版的 7 倍。" to "Usage is 7× the standard plan.",
        "您使用的流量是高级版的 7 倍" to "Usage is 7× the premium plan",
        "生成参数" to "Generation parameters",
        "引擎未初始化" to "Engine not initialized",
        "个模型" to "models", "当前" to "current",
        "端点地址（如 https://api.xxx.com/v1）" to "Endpoint URL (e.g. https://api.xxx.com/v1)",
        "计划模式" to "Plan mode", "工作模式" to "Work mode", "完全模式" to "Full mode",
        "先列任务清单，再逐项执行" to "Plan tasks, then execute", "直接动手执行任务" to "Start working immediately",
        "全自动完成，不再逐条询问" to "Fully automatic, no step-by-step prompts",
        "复制" to "Copy", "已复制" to "Copied", "朗读" to "Read aloud",
        "用量" to "Usage", "分享" to "Share", "分享结论" to "Share response",
        "本次统计" to "This response", "Token 速度" to "Token speed",
        "缓存命中" to "Cache hits", "Token 消耗" to "Context tokens",
        "Token 总消耗" to "Total tokens", "当前上下文" to "Current context",
        "拉取请求" to "Pull requests", "审查平台" to "Review provider",
        "返回上一级" to "Parent folder", "没有子文件夹" to "No subfolders",
        "没有存储权限" to "Storage permission not granted", "工作区已切换" to "Workspace changed",
        "选择" to "Select", "文件夹" to "Folder", "思考强度" to "Reasoning effort",
        "深度求索" to "DeepSeek", "通用 · 强推理 · 快速" to "General · reasoning · fast",
        "Hunyuan 系列 · 官方 OpenAI 兼容" to "Hunyuan series · official OpenAI-compatible",
        "Qwen 系列 · 阿里云百炼" to "Qwen series · Alibaba Cloud Model Studio",
        "Doubao 系列" to "Doubao series", "文心系列 · 百度千帆" to "ERNIE series · Baidu Qianfan",
        "Kimi 系列" to "Kimi series", "GLM 系列" to "GLM series", "MiniMax 系列" to "MiniMax series",
        "GPT 系列" to "GPT series", "Claude 系列（OpenAI 兼容层）" to "Claude series · OpenAI-compatible",
        "Gemini 系列" to "Gemini series", "Grok 系列" to "Grok series",
        "Ollama · 无需 Key" to "Ollama · no API key needed",
        "腾讯混元" to "Tencent Hunyuan", "通义千问" to "Qwen", "豆包 · 火山方舟" to "Doubao · Volcano Engine",
        "文心一言" to "ERNIE", "月之暗面" to "Moonshot AI", "智谱 AI" to "Zhipu AI",
        "硅基流动" to "SiliconFlow", "本地模型" to "Local models",
        "自定义" to "Custom", "聚合推理平台" to "Model aggregation platform",
        "全球模型聚合" to "Global model aggregation", "任意 OpenAI 兼容端点" to "Any OpenAI-compatible endpoint",
        "选择 GitHub、GitLab 或 Bitbucket" to "Choose GitHub, GitLab or Bitbucket",
        "链接打开方式" to "Open links in", "选择在应用内或浏览器中打开" to "Open in the app or browser",
        "通知" to "Notifications", "当模式需要做出关键决定时收到通知" to "Notify when a critical decision is needed",
        "当智能体完成任务时显示通知" to "Notify when the agent finishes a task",
        "任务完成时播放音效" to "Play a sound when a task is finished",
        "在 BoardUI 内" to "In Cxyra", "在浏览器中" to "In browser",
        "搜索时区" to "Search time zones", "高级" to "Advanced",
        "生成参数" to "Generation parameters", "目前计划" to "Current plan",
        "您使用的流量是常规版的 7 倍。" to "Usage is 7× the standard plan.",
        "您使用的流量是高级版的 7 倍" to "Usage is 7× the premium plan",
        "升级至最大" to "Upgrade", "工具与安全" to "Tools & safety",
        "上下文窗口与压缩" to "Context & compaction", "存储位置" to "Storage location",
        "今天" to "Today", "本周" to "This week", "全部" to "All",
        "思考中…" to "Thinking…", "处理中…" to "Processing…",
        "已思考完毕" to "Thinking complete", "已完成" to "Completed",
        "总用量" to "Total usage", "昨日" to "Yesterday", "今日" to "Today",
        "TOKEN 用量" to "TOKEN usage", "智能体模式" to "Agent mode", "自动" to "Auto",
        "当前上下文（整段对话）" to "Current context (whole conversation)",
        "上下文占用（预计下次请求）" to "Context usage (next request estimate)",
        "剩余可用" to "Remaining", "窗口" to "Window", "自动识别" to "auto-detected",
        "尚无 provider 用量，纯启发式估算" to "No provider usage yet; heuristic estimate only",
        "运行了" to "Ran", "个命令" to "commands", "编辑了" to "Edited", "个文件" to "files",
        "读取了" to "Read", "搜索了" to "Searched", "次" to "times", "个失败" to "failed",
        "点击开始通话" to "Tap to start call", "正在聆听…" to "Listening…",
        "正在思考…" to "Thinking…", "AI 正在说话…" to "Cxyra is speaking…",
        "通话已结束" to "Call ended", "开始通话" to "Start call", "去设置" to "Open settings",
        "需要麦克风权限" to "Microphone permission needed",
        "通话需要录音权限。系统已不再弹出授权框，请到应用设置中打开「麦克风」，再回到这里开始通话。" to "Calls need microphone access. Enable Microphone in app settings, then return here.",
        "内置终端" to "Built-in terminal",
        "Cxyra 终端环境就绪（bash/apt 已安装）" to "Cxyra terminal ready (bash/apt installed)",
        "终端环境初始化失败" to "Terminal initialization failed",
        "模型列表已更新" to "Model list updated", "模型列表刷新失败" to "Could not refresh models",
        "未填写 API Key" to "API Key missing", "填入 Key 后才能拉取模型列表" to "Enter an API Key before fetching models",
        "模型已切换" to "Model changed", "窗口已恢复自动" to "Automatic window restored",
        "权限设置" to "Permissions", "完成" to "Done", "完成中" to "Finishing", "下一步" to "Next",
        "介绍一下你自己" to "Tell us about yourself",
        "这里填写的信息会同步到「设置 · 个人资料」。" to "These details sync to Settings · Profile.",
        "名字" to "First name", "姓氏" to "Last name", "例如：产品设计师" to "e.g. Product designer",
        "工作区偏好" to "Workspace preferences", "设置工作区与默认工作模式，随时可以修改。" to "Choose a workspace and default mode. You can change these later.",
        "工作区名称" to "Workspace name", "例如：Cxyra 工作区" to "e.g. Cxyra workspace",
        "工作模式" to "Work mode", "存储权限" to "Storage access",
        "允许读写工作区文件（所有文件访问）。未开启时按钮为关闭状态，点击去系统里勾选。" to "Allow access to workspace files. Tap to grant access in system settings.",
        "按需开启；未开启时开关为关闭状态，点击后会打开系统页面由你确认。" to "Enable permissions as needed in system settings.",
        "后台运行权限" to "Background operation", "电池优化白名单" to "Battery optimization exemption",
        "允许 Cxyra 在后台继续运行任务（在应用详情里关闭「限制后台活动」）。" to "Allow Cxyra to continue tasks in the background. Disable background restrictions in app settings.",
        "关闭电池优化，避免长任务被系统中断。" to "Disable battery optimization so long tasks are not interrupted.",
        "允许读取界面控件信息，用于界面识别与自动化操作。" to "Allow reading UI controls for screen recognition and automation.",
        "打开系统无线调试并显示配对码后，自动配对并授权连接（依赖上方无障碍）。" to "Enable wireless debugging and show a pairing code; pairing requires Accessibility.",
        "无障碍模式（Cxyra）" to "Accessibility (Cxyra)", "无线调试（ADB）" to "Wireless debugging (ADB)",
        "一切就绪" to "All set", "确认一下设置，然后进入工作区。" to "Review your settings before entering the workspace.",
        "姓名" to "Name", "权限" to "Permissions", "未填写" to "Not provided", "上一步" to "Back",
        "上周" to "Last week", "前30天" to "Previous 30 days", "近30天" to "Last 30 days",
        "添加" to "Add", "目标" to "Goal", "文件和文件夹" to "Files and folders",
        "图片" to "Image", "任意文件" to "Any file", "从相册选择" to "Choose from gallery",
        "设定目标以获得更快的结果" to "Set a goal for faster results",
        "登录 Cxyra" to "Sign in to Cxyra", "使用账号和密码继续。" to "Continue with your account and password.",
        "账号 *" to "Account *", "密码 *" to "Password *", "确认密码 *" to "Confirm password *",
        "请输入邮箱或手机号" to "Enter email or phone number", "请输入密码" to "Enter password",
        "记住我" to "Remember me", "忘记密码？" to "Forgot password?",
        "登录" to "Sign in", "还没有账号？" to "No account yet?", "创建一个账号" to "Create an account",
        "创建 Cxyra 账号" to "Create a Cxyra account", "注册后即可用账号密码登录。" to "Sign up to use your account and password.",
        "昵称" to "Nickname", "怎么称呼你（可选）" to "What should we call you? (optional)",
        "至少 4 位" to "At least 4 characters", "再次输入密码" to "Enter password again",
        "创建账号" to "Create account", "已有账号？" to "Already have an account?", "返回登录" to "Back to sign in",
        "显示" to "Show", "隐藏" to "Hide",
        "请输入账号和密码" to "Enter your account and password", "密码不正确" to "Incorrect password",
        "账号不存在，请先创建账号" to "Account not found. Create one first.",
        "请输入账号" to "Enter an account", "密码至少 4 位" to "Password must be at least 4 characters",
        "两次输入的密码不一致" to "Passwords do not match",
        "该账号已存在，请直接登录" to "Account already exists. Sign in instead.",
        "请使用注册时的密码，或创建一个新账号" to "Use your registered password or create a new account",
        "端点地址（如 https://api.xxx.com/v1）" to "Endpoint URL (e.g. https://api.xxx.com/v1)",
        "填写 API Key 即可调取模型" to "Enter an API Key to load models",
        "API Key 已配置" to "API Key configured", "刷新中" to "Refreshing",
        "刷新中…" to "Refreshing…", "刷新" to "Refresh", "保存" to "Save", "更新" to "Update",
        "正在刷新模型列表…" to "Refreshing model list…",
        "正在拉取厂商模型列表…" to "Fetching provider models…",
        "保存 API Key 后自动拉取厂商模型列表" to "Save API Key to fetch provider models",
        "图画" to "Images", "语音" to "Voice", "计费" to "Billing",
        "规则和工作流" to "Rules & workflows", "工具" to "Tools", "引擎" to "Engine",
        "存储" to "Storage", "插件" to "Plugins", "开发者" to "Developer",
        "技能" to "Skills", "显示名称" to "Display name", "邮箱" to "Email",
        "角色" to "Role", "语言" to "Language", "时区" to "Time zone",
        "工作区" to "Workspace", "缓存" to "Cache", "已用空间" to "Used space",
        "网络访问" to "Web access", "终端" to "Terminal", "语速" to "Speech rate",
        "识别语言" to "Recognition language", "识别引擎" to "Recognition engine",
        "设置" to "Settings", "桌面应用" to "Desktop app", "自定义" to "Customize",
        "账户" to "Account", "存储位置" to "Storage location", "归档" to "Archive",
        "扩展工具" to "Extended tools", "手机控制" to "Phone control",
        "文档" to "Documents", "电子表格" to "Spreadsheets", "演示文稿" to "Presentations",
        "代码块" to "Code", "安装" to "Install", "已安装" to "Installed",
        "清理" to "Clear", "打开" to "Open", "查看" to "View", "更改" to "Change",
        "限制" to "Limits", "管理限制" to "Manage limits", "关键要求" to "Critical requests",
        "系统通知" to "System notifications", "完成声音" to "Completion sound",
        "图像模型" to "Image model", "比例" to "Aspect ratio", "数量" to "Count",
        "引导" to "Guidance", "合成音色" to "Voice", "试听" to "Preview",
        "停止" to "Stop", "窗口大小" to "Context window", "自动压缩" to "Auto compact",
        "压缩阈值" to "Compaction threshold", "保留尾部" to "Retained tail",
        "工具审批" to "Tool approval", "连接" to "Connection", "网页搜索（可选）" to "Web search (optional)",
        "清理本地缓存以释放空间" to "Clear local cache to free space",
        "搜索 / 抓取网页 / 内置浏览器" to "Search / fetch pages / browser",
        "shell / adb / 后台任务" to "Shell / ADB / background jobs",
        "手机控制 / 子代理 / 定时任务" to "Phone control / subagents / schedules",
        "虚拟屏不干扰主屏幕；主屏幕直接操控" to "Virtual display does not interrupt the main screen",
        "虚拟屏" to "Virtual display", "主屏幕" to "Main screen",
        "本地离线流式识别，不联网也能用" to "Local offline streaming recognition",
        "当前识别模型只支持中文" to "The current recognition model supports Chinese only",
        "普通话" to "Mandarin", "系统默认" to "System default",
        "当前设备只有系统默认中文音色" to "Only the system Chinese voice is available",
        "慢" to "Slow", "标准" to "Normal", "快" to "Fast", "更快" to "Faster",
        "用当前音色朗读一段示例" to "Read a sample using the current voice",
        "跟随底部模型面板选择的厂商" to "Uses the provider selected in the model panel",
        "创建和编辑文档" to "Create and edit documents", "生成电子表格" to "Generate spreadsheets",
        "创建营销素材" to "Create presentation materials", "编写和编辑现有代码" to "Write and edit code"
    )[label] ?: label
}

private fun pageTitle(page: String): String {
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    return when (page) {
        "profile" -> if (en) "Profile" else "个人资料"
        "storage" -> if (en) "Storage" else "存储"
    "root" -> if (en) "Root" else "Root 权限"
        "image" -> if (en) "Images" else "图画"
        "voice" -> if (en) "Voice" else "语音"
    "mcp" -> if (en) "MCP servers" else "MCP 服务器"
    "permissions" -> if (en) "Permissions" else "权限"
        "tools" -> if (en) "Tools" else "工具"
        "engine" -> if (en) "Agent engine" else "智能体引擎"
        "marketplace" -> if (en) "Marketplace" else "商城"
        else -> if (en) "General" else "常规"
    }
}

/* ============================ general ================================== */

@Composable
private fun GeneralPage(state: AppState) {
    val p = Tok
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {

        /*
         * 原来这里有一整块「目前计划 / Ultra $149/mo / 升级至最大」卡片，
         * 带一张装饰背景图。用户要求全部删掉，背景留空白。
         */

        /* 链接打开方式：内置浏览器 / 外置浏览器（对结论里的所有链接生效） */
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(appText("链接"), style = Body2Medium, color = p.textSecondary, modifier = Modifier.padding(start = 12.dp))
            SettingsCard {
                SettingsRow(label = "链接打开方式", description = "结论里的链接点击后用哪个浏览器打开") {
                    var linkMode by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(cxyra.agent.agent.AgentConfig.linkOpenMode)
                    }
                    SettingsSelect(
                        value = if (linkMode == "external") "外置浏览器" else "内置浏览器",
                        options = listOf("内置浏览器", "外置浏览器"),
                    ) { picked ->
                        linkMode = if (picked == "外置浏览器") "external" else "inapp"
                        cxyra.agent.agent.AgentConfig.linkOpenMode = linkMode
                        cxyra.agent.agent.AgentConfig.save()
                    }
                }
            }
        }

        /* notifications */
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(appText("通知"), style = Body2Medium, color = p.textSecondary, modifier = Modifier.padding(start = 12.dp))
            SettingsCard {
                SettingsRow(label = "关键要求", description = "当模式需要做出关键决定时收到通知") {
                    Toggle(state.notifyCritical) { state.notifyCritical = it }
                }
                SettingsRow(label = "系统通知", description = "当智能体完成任务时显示通知") {
                    Toggle(state.notifySystem) { state.notifySystem = it }
                }
                SettingsRow(label = "完成声音", description = "任务完成时播放音效") {
                    Toggle(state.notifySound) { state.notifySound = it }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val p = Tok
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.bgSecondary)
            .padding(start = 12.dp)
    ) { content() }
}

@Composable
private fun SettingsRow(
    label: String,
    description: String?,
    control: @Composable () -> Unit,
) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(settingsLabel(label), style = BodyRegular, color = p.textPrimary)
            if (description != null) {
                Text(
                    appText(description),
                    style = Body2Medium,
                    color = p.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        control()
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.8f)))
}

@Composable
private fun SmallSecondaryButton(label: String, onClick: () -> Unit = {}) {
    val p = Tok
    Box(
        Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.bgPrimary)
            .border(1.dp, p.border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(appText(label), style = BodyMedium, color = p.textPrimary, maxLines = 1)
    }
}

@Composable
private fun Select(value: String, onChange: (String) -> Unit) {
    val p = Tok
    val options = listOf("GitHub", "GitLab", "Bitbucket", "在 BoardUI 内", "在浏览器中")
    Box(
        Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(p.bgPrimary)
            .border(1.dp, p.border, RoundedCornerShape(10.dp))
            .clickable {
                val idx = options.indexOf(value)
                onChange(options[(idx + 1) % options.size])
            }
            .padding(start = 8.dp, end = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = BodyMedium, color = p.textPrimary, maxLines = 1)
            Icon(IcChevronDown, 16.dp, p.iconSecondary)
        }
    }
}

@Composable
private fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = Tok
    val t by animateFloatAsState(if (checked) 1f else 0f, tween(200), label = "toggle")
    Box(
        Modifier
            .size(36.dp, 20.dp)
            .clip(CircleShape)
            .background(
                Color(
                    red = p.bgQuaternary.red + (Accent500.red - p.bgQuaternary.red) * t,
                    green = p.bgQuaternary.green + (Accent500.green - p.bgQuaternary.green) * t,
                    blue = p.bgQuaternary.blue + (Accent500.blue - p.bgQuaternary.blue) * t
                )
            )
            .clickable { onChange(!checked) }
    ) {
        Box(
            Modifier
                .offset(x = (2f + 16f * t).dp, y = 2.dp)
                .size(16.dp)
                .background(Color.White, CircleShape)
        )
    }
}



/* ============================ animated select =========================== */

/**
 * Trigger + panel that unfolds downward out of the trigger (spring-ish),
 * flips above it when there is no room, and closes on outside tap.
 */
@Composable
private fun SettingsSelect(
    value: String,
    options: List<String>,
    modifier: Modifier = Modifier,
    searchable: Boolean = false,
    onChange: (String) -> Unit,
) {
    val p = Tok
    var open by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var triggerWidth by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }

    androidx.compose.runtime.LaunchedEffect(open) {
        progress.animateTo(
            if (open) 1f else 0f,
            androidx.compose.animation.core.spring(
                dampingRatio = 0.72f,
                stiffness = 620f
            )
        )
    }

    Box(modifier) {
        Row(
            Modifier
                .height(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(p.bgPrimary)
                .border(
                    1.dp,
                    if (open) p.bgQuaternary else p.border,
                    RoundedCornerShape(8.dp)
                )
                .clickable { open = !open; if (open) search = "" }
                .onSizeChanged { triggerWidth = it.width }
                .padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                appText(value),
                style = txt(12.5f, 17f),
                color = p.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = if (searchable) 150.dp else 180.dp)
            )
            Icon(cxyra.agent.ui.CcSelector, 14.dp, p.iconSecondary)
        }

        if (open || progress.value > 0.01f) {
            androidx.compose.ui.window.Popup(
                popupPositionProvider = remember {
                    object : androidx.compose.ui.window.PopupPositionProvider {
                        override fun calculatePosition(
                            anchorBounds: androidx.compose.ui.unit.IntRect,
                            windowSize: androidx.compose.ui.unit.IntSize,
                            layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                            popupContentSize: androidx.compose.ui.unit.IntSize,
                        ): androidx.compose.ui.unit.IntOffset {
                            val gap = 6
                            val margin = 12
                            var y = anchorBounds.bottom + gap
                            if (y + popupContentSize.height > windowSize.height - margin) {
                                y = (anchorBounds.top - popupContentSize.height - gap)
                                    .coerceAtLeast(margin)
                            }
                            var x = anchorBounds.left
                            if (x + popupContentSize.width > windowSize.width - margin) {
                                x = windowSize.width - popupContentSize.width - margin
                            }
                            return androidx.compose.ui.unit.IntOffset(x.coerceAtLeast(margin), y)
                        }
                    }
                },
                onDismissRequest = { open = false },
                properties = androidx.compose.ui.window.PopupProperties(focusable = true)
            ) {
                val panelWidth = with(androidx.compose.ui.platform.LocalDensity.current) {
                    triggerWidth.toDp()
                }
                Column(
                    Modifier
                        .width(if (searchable) 260.dp else panelWidth.coerceAtLeast(112.dp))
                        .graphicsLayer {
                            alpha = progress.value
                            scaleY = 0.92f + 0.08f * progress.value
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        }
                        .shadow(
                            12.dp, RoundedCornerShape(10.dp), clip = false,
                            ambientColor = Color(0x1A000000), spotColor = Color(0x14000000)
                        )
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.bgPrimary)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .padding(4.dp)
                ) {
                    if (searchable) {
                        OutlinedTextField(
                            value = search, onValueChange = { search = it },
                            label = { Text(appText("搜索时区")) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(4.dp)
                        )
                    }
                    Column(Modifier.heightIn(max = if (searchable) 240.dp else 400.dp).verticalScroll(rememberScrollState())) {
                    options.filter { !searchable || it.contains(search.trim(), ignoreCase = true) }.forEach { option ->
                        val selected = option == value
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(30.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (selected) p.bgSecondary else Color.Transparent)
                                .clickable {
                                    onChange(option)
                                    open = false
                                }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                appText(option),
                                style = txt(12.5f, 17f),
                                color = p.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) Icon(IcCheckL, 12.dp, Accent500)
                        }
                    }
                    }
                }
            }
        }
    }
}

/* ============================ image settings =========================== */

@Composable
private fun ImageSettingsPage(state: AppState) {
    val p = Tok
    var ratio by remember { mutableStateOf("4:3") }
    var count by remember { androidx.compose.runtime.mutableIntStateOf(1) }
    var advanced by remember { mutableStateOf(false) }
    var guidance by remember { mutableStateOf("3.0") }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {

        SettingsCard {
            SettingsRow(label = "图像模型", description = "跟随底部模型面板选择的厂商") {
                Text(
                    state.modelId,
                    style = txt(11f, 15f, mono = true),
                    color = p.textPrimary,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }
            SettingsRow(label = "比例", description = null) {
                SettingsSelect(ratio, listOf("1:1", "4:3", "3:4", "16:9")) { ratio = it }
            }
            SettingsRow(label = "数量", description = null) {
                Segmented(count, 1..4) { count = it }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                appText("高级"),
                style = Body2Medium,
                color = p.textSecondary,
                modifier = Modifier.padding(start = 12.dp)
            )
            SettingsCard {
                SettingsRow(
                    label = "生成参数",
                    description = if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Guidance $guidance · random seed" else "引导 $guidance · 随机种子"
                ) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { advanced = !advanced },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(Modifier.graphicsLayer { rotationZ = if (advanced) 0f else -90f }) {
                            Icon(IcChevronDownL, 13.dp, p.iconTertiary)
                        }
                    }
                }
                if (advanced) {
                    SettingsRow(label = "引导", description = null) {
                        SettingsSelect(guidance, listOf("1.0", "3.0", "5.0", "7.5")) { guidance = it }
                    }
                }
            }
        }

        /* ── 自定义视觉模型（识图优先走这条）──
         *
         * 主对话模型不一定吃图（DeepSeek 就不支持），本地 OCR 又只能认字。
         * 这里单独配一个 OpenAI 兼容的视觉端点，填了就优先用它识图，
         * 失败自动回落到本地 OCR —— 不填的人行为完全不变。
         */
        val cfg = cxyra.agent.agent.AgentConfig
        var vEnabled by remember { mutableStateOf(cfg.visionEnabled) }
        var vUrl by remember { mutableStateOf(cfg.visionBaseUrl) }
        var vKey by remember { mutableStateOf(cfg.visionApiKey) }
        var vModel by remember { mutableStateOf(cfg.visionModel) }
        var vMsg by remember { mutableStateOf("") }
        var vTesting by remember { mutableStateOf(false) }
        val vScope = androidx.compose.runtime.rememberCoroutineScope()
        /* Context 必须在 Compose 作用域里取，不能进 launch 协程后再读 LocalContext */
        val vCtx = androidx.compose.ui.platform.LocalContext.current

        fun persistVision() {
            cfg.visionEnabled = vEnabled
            cfg.visionBaseUrl = vUrl.trim()
            cfg.visionApiKey = vKey.trim()
            cfg.visionModel = vModel.trim()
            cfg.save()
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                appText("自定义视觉模型"),
                style = Body2Medium,
                color = p.textSecondary,
                modifier = Modifier.padding(start = 12.dp)
            )
            SettingsCard {
                SettingsRow(
                    label = "启用",
                    description = "开启后，识图先用这里的模型；调用失败自动回落到本地 OCR"
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (vEnabled) Accent500 else p.bgTertiary)
                            .clickable {
                                vEnabled = !vEnabled
                                persistVision()
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            if (vEnabled) appText("已开启") else appText("已关闭"),
                            style = txt(11f, 15f, FontWeight.Medium),
                            color = if (vEnabled) Color.White else p.textSecondary
                        )
                    }
                }

                /* 三行输入：地址 / Key / 模型名。放在行内会被挤扁，所以整行铺开 */
                Column(Modifier.fillMaxWidth().padding(end = 10.dp, top = 10.dp, bottom = 10.dp)) {
                    Text(appText("接口地址"), style = BodyRegular, color = p.textPrimary)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = vUrl,
                        onValueChange = { vUrl = it },
                        singleLine = true,
                        placeholder = { Text("https://open.bigmodel.cn/api/paas/v4", style = txt(11f, 15f)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.8f)))

                Column(Modifier.fillMaxWidth().padding(end = 10.dp, top = 10.dp, bottom = 10.dp)) {
                    Text(appText("API Key"), style = BodyRegular, color = p.textPrimary)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = vKey,
                        onValueChange = { vKey = it },
                        singleLine = true,
                        placeholder = { Text(appText("粘贴智谱/BigModel 的 Key"), style = txt(11f, 15f)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.8f)))

                Column(Modifier.fillMaxWidth().padding(end = 10.dp, top = 10.dp, bottom = 10.dp)) {
                    Text(appText("模型名"), style = BodyRegular, color = p.textPrimary)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = vModel,
                        onValueChange = { vModel = it },
                        singleLine = true,
                        placeholder = { Text("glm-4.6v-flash", style = txt(11f, 15f)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Accent500.copy(alpha = if (vTesting) 0.4f else 1f))
                                .clickable(enabled = !vTesting) {
                                    persistVision()
                                    vTesting = true
                                    vMsg = appText("测试中…")
                                    vScope.launch {
                                        val (ok, msg) = cxyra.agent.agent.VisionClient.test(vCtx)
                                        vMsg = (if (ok) "✓ " else "✗ ") + msg
                                        vTesting = false
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                if (vTesting) appText("测试中…") else appText("测试连接"),
                                style = txt(11.5f, 15f, FontWeight.Medium),
                                color = Color.White
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        if (vMsg.isNotBlank()) {
                            Text(
                                vMsg,
                                style = txt(10.5f, 14f),
                                color = p.textSecondary,
                                maxLines = 3,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        appText("推荐：智谱 glm-4.6v-flash（官方标注永久免费、国内直连）。也可填任意 OpenAI 兼容视觉端点。"),
                        style = txt(10f, 14f),
                        color = p.textTertiary
                    )
                }
            }
        }
    }
}

/**
 * arc-library segmented-control 的移植：gliding selection highlight。
 * 高亮 pill 在选项之间以 spring 滑行（layoutId="selection" 的 layout 动画），
 * 画在文字下层并带边框与阴影；只有高亮在移动、文字颜色跟随它过渡，
 * 选项本身不缩放、不变重。
 */
@Composable
private fun Segmented(
    value: Int,
    range: IntRange,
    labels: List<String>? = null,
    onChange: (Int) -> Unit,
) {
    val p = Tok
    val pad = 3.dp
    val segW = if (labels != null) (if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") 62.dp else 42.dp) else 26.dp
    val segH = 24.dp
    val idx = range.indexOf(value).coerceAtLeast(0)

    /* gliding highlight: spring morph，轻微回弹后贴合选中项 */
    val indicatorX by animateDpAsState(
        targetValue = segW * idx,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 480f),
        label = "segIndicator"
    )

    Box(
        Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.bgTertiary)
            .padding(pad)
    ) {
        /* selection pill — 在所有 label 的下层滑行 */
        Box(
            Modifier
                .offset(x = indicatorX)
                .size(segW, segH)
                .shadow(
                    1.dp, RoundedCornerShape(6.dp), clip = false,
                    ambientColor = Color(0x14000000), spotColor = Color(0x14000000)
                )
                .clip(RoundedCornerShape(6.dp))
                .background(p.bgPrimary)
                .border(1.dp, p.border, RoundedCornerShape(6.dp))
        )
        Row {
            range.forEach { n ->
                val selected = n == value
                /* label 颜色跟随高亮过渡（muted → foreground） */
                val ct by animateFloatAsState(if (selected) 1f else 0f, tween(180), label = "segLabel")
                val labelColor = androidx.compose.ui.graphics.lerp(p.textSecondary, p.textPrimary, ct)
                Box(
                    Modifier
                        .size(segW, segH)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onChange(n) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        labels?.getOrNull(n - range.first)?.let(::appText) ?: "$n",
                        style = txt(12.5f, 16f),
                        color = labelColor
                    )
                }
            }
        }
    }
}


/* ============================ voice settings =========================== */

@Composable
private fun VoiceSettingsPage(state: AppState) {
    val p = Tok
    val ctx = androidx.compose.ui.platform.LocalContext.current
    /* 真实可调项：识别固定中文；合成只有系统默认音色；语速映射到系统 TTS 速率 */
    val speedSteps = listOf(0.85f, 1.0f, 1.15f, 1.3f)
    val savedIdx = remember {
        speedSteps.indexOfFirst { kotlin.math.abs(it - VoiceTts.speed) < 0.01f }.takeIf { it >= 0 } ?: 1
    }
    var speedIdx by remember { androidx.compose.runtime.mutableIntStateOf(savedIdx) }
    var previewing by remember { mutableStateOf(false) }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { if (previewing) VoiceTts.stop() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                appText("语音识别"),
                style = Body2Medium,
                color = p.textSecondary,
                modifier = Modifier.padding(start = 12.dp)
            )
            SettingsCard {
                SettingsRow(label = "识别引擎", description = "本地离线流式识别，不联网也能用") {
                    Text("sherpa-onnx", style = BodyMedium, color = p.textSecondary)
                }
                SettingsRow(label = "识别语言", description = "当前识别模型只支持中文") {
                    Text(appText("普通话"), style = BodyMedium, color = p.textSecondary)
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                appText("语音合成"),
                style = Body2Medium,
                color = p.textSecondary,
                modifier = Modifier.padding(start = 12.dp)
            )
            SettingsCard {
                SettingsRow(label = "合成音色", description = "当前设备只有系统默认中文音色") {
                    Text(appText("系统默认"), style = BodyMedium, color = p.textSecondary)
                }
                SettingsRow(label = "语速", description = null) {
                    Segmented(
                        speedIdx + 1, 1..4,
                        labels = listOf("慢", "标准", "快", "更快")
                    ) { idx ->
                        speedIdx = idx - 1
                        VoiceTts.saveSpeed(ctx, speedSteps[idx - 1])
                    }
                }
                SettingsRow(label = "试听", description = "用当前音色朗读一段示例") {
                    SmallSecondaryButton(if (previewing) "停止" else "试听") {
                        if (previewing) {
                            VoiceTts.stop()
                            previewing = false
                        } else {
                            previewing = true
                            VoiceTts.speak(ctx, "你好，我是 Cxyra。这是当前的合成音色。") {
                                previewing = false
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ============================ other pages ============================== */

@Composable
private fun ProfilePage() {
    val p = Tok
    val config = cxyra.agent.agent.AgentConfig
    var name by remember { mutableStateOf(config.displayName) }
    var email by remember { mutableStateOf(config.email) }
    var role by remember { mutableStateOf(config.role) }
    var region by remember { mutableStateOf(config.homeRegion) }
    var language by remember { mutableStateOf(config.profileLanguage) }
    var zone by remember { mutableStateOf(config.timeZoneId) }
    var editing by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    val zones = remember { TimeZone.getAvailableIDs().filter { '/' in it || it == "UTC" }.sorted() }
    val english = language == "en"
    fun edit(field: String, value: String) { draft = value; editing = field }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SettingsCard {
            SettingsRow(if (english) "Display name" else "显示名称", name.ifBlank { if (english) "Not set" else "未设置" }) {
                SmallSecondaryButton(if (english) "Edit" else "编辑") { edit("name", name) }
            }
            SettingsRow(if (english) "Email" else "邮箱", email.ifBlank { if (english) "Not set" else "未设置" }) {
                SmallSecondaryButton(if (english) "Edit" else "编辑") { edit("email", email) }
            }
            SettingsRow(if (english) "Role" else "角色", role.ifBlank { if (english) "Not set" else "未设置" }) {
                SmallSecondaryButton(if (english) "Edit" else "编辑") { edit("role", role) }
            }
            SettingsRow(if (english) "Region (self-declared)" else "所在地区（自行填写）", region.ifBlank { if (english) "Not set" else "未设置" }) {
                SmallSecondaryButton(if (english) "Edit" else "编辑") { edit("region", region) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (english) "Account" else "账户", style = Body2Medium, color = p.textSecondary, modifier = Modifier.padding(start = 12.dp))
            SettingsCard {
                SettingsRow(if (english) "Language" else "语言", null) {
                    SettingsSelect(if (language == "en") "English" else "简体中文", listOf("简体中文", "English")) { selected ->
                        language = if (selected == "English") "en" else "zh-CN"
                        config.profileLanguage = language
                        config.save()
                    }
                }
                SettingsRow(if (english) "Time zone" else "时区", null) {
                    SettingsSelect(zone, zones, searchable = true) { selected ->
                        zone = selected
                        config.timeZoneId = selected
                        config.save()
                    }
                }
            }
        }
    }
    when (editing) {
        "name", "email", "role", "region" -> AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(when (editing) { "name" -> if (english) "Display name" else "显示名称"; "email" -> if (english) "Email" else "邮箱"; "region" -> if (english) "Region" else "所在地区"; else -> if (english) "Role" else "角色" }) },
            text = { OutlinedTextField(draft, { draft = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                when (editing) {
                    "name" -> { name = draft.trim(); config.displayName = name }
                    "email" -> { email = draft.trim(); config.email = email }
                    "role" -> { role = draft.trim(); config.role = role }
                    "region" -> { region = draft.trim(); config.homeRegion = region }
                }
                config.save(); editing = null
            }) { Text(if (english) "Save" else "保存") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(if (english) "Cancel" else "取消") } }
        )
    }
}

/**
 * 存储面板：全部使用真实数据。
 *
 * - 已用/可用：读 `StatFs` 的 blockCount / availableBlocks（整机分区）
 * - 缓存：递归统计 cacheDir + codeCacheDir 的真实体积
 * - 工作区：读 WorkspaceStore 当前路径，打开按钮直接跳文件面板
 * - 清理缓存：真正删除 cacheDir 下的内容，并回写统计值
 */
@Composable
private fun StoragePage(state: AppState) {
    val p = Tok
    val ctx = androidx.compose.ui.platform.LocalContext.current
    /* tick 用于统计刷新：清理缓存 / 外部变化后 +1 重新计算 */
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }

    // 整机存储分区统计
    val (usedBytes, totalBytes, freeBytes) = remember(tick) {
        runCatching {
            val st = android.os.StatFs(android.os.Environment.getDataDirectory().absolutePath)
            val total = st.blockCountLong * st.blockSizeLong
            val free = st.availableBlocksLong * st.blockSizeLong
            Triple(total - free, total, free)
        }.getOrDefault(Triple(0L, 0L, 0L))
    }
    // 本应用缓存真实体积
    val cacheBytes = remember(tick) {
        runCatching {
            fun sizeOf(f: java.io.File): Long {
                if (!f.exists()) return 0L
                if (f.isFile) return f.length()
                return f.listFiles()?.sumOf { sizeOf(it) } ?: 0L
            }
            sizeOf(ctx.cacheDir) + sizeOf(ctx.codeCacheDir ?: ctx.cacheDir)
        }.getOrDefault(0L)
    }
    // 当前工作区（真实路径）
    val wsPath = remember(tick) {
        cxyra.agent.agent.WorkspaceStore.current()?.path
            ?: cxyra.agent.agent.AgentConfig.workspace
    }
    val wsDisplay = remember(tick) {
        cxyra.agent.agent.WorkspaceStore.displayPath(ctx, wsPath).ifBlank { "world" }
    }
    val wsSize = remember(tick) {
        runCatching {
            fun sizeOf(f: java.io.File): Long {
                if (!f.exists()) return 0L
                if (f.isFile) return f.length()
                return f.listFiles()?.sumOf { sizeOf(it) } ?: 0L
            }
            sizeOf(java.io.File(wsPath))
        }.getOrDefault(0L)
    }

    fun human(b: Long): String = when {
        b <= 0L -> "0 B"
        b < 1024L -> "$b B"
        b < 1024L * 1024 -> "${b / 1024} KB"
        b < 1024L * 1024 * 1024 -> String.format("%.1f MB", b / 1024f / 1024f)
        else -> String.format("%.2f GB", b / 1024f / 1024f / 1024f)
    }
    val pct = if (totalBytes > 0) (usedBytes * 100 / totalBytes).toInt() else 0

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SettingsCard {
            /* 真实分区占用 */
            SettingsRow(
                label = "已用空间",
                description = if (totalBytes > 0) "${human(usedBytes)} / ${human(totalBytes)}" else "无法读取"
            ) {
                Text("$pct%", style = BodyMedium, color = p.textSecondary)
            }
            /* 真实可用空间 */
            SettingsRow(label = "可用空间", description = "系统分区剩余") {
                Text(human(freeBytes), style = BodyMedium, color = p.textSecondary)
            }
            /* 真实缓存体积 + 真清理 */
            SettingsRow(
                label = "缓存",
                description = if (cacheBytes > 0) "${human(cacheBytes)} · 清理本地缓存以释放空间"
                else "暂无缓存"
            ) {
                SmallSecondaryButton(if (cacheBytes > 0) "清理" else "已空") {
                    if (cacheBytes <= 0) return@SmallSecondaryButton
                    runCatching {
                        ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                        ctx.codeCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                    }
                    tick++   // 重新统计
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                appText("存储位置"), style = Body2Medium, color = p.textSecondary,
                modifier = Modifier.padding(start = 12.dp)
            )
            SettingsCard {
                /* 真实工作区：只显示 world / 0，不暴露绝对路径 */
                SettingsRow(
                    label = "工作区",
                    description = "$wsDisplay · ${human(wsSize)}"
                ) {
                    SmallSecondaryButton("打开") {
                        /* 关掉设置面板，让文件面板直接落在当前工作区 */
                        state.settingsOpen = false
                        state.fsPath = wsPath
                        state.folder = "fs:$wsPath"
                        state.folderMenuOpen = true
                    }
                }
                SettingsRow(
                    label = "刷新统计",
                    description = "重新计算占用与缓存体积"
                ) {
                    SmallSecondaryButton("刷新") { tick++ }
                }
            }
        }
    }
}

@Composable
private fun ToolsPage(state: AppState) {
    val p = Tok
    var web by remember { mutableStateOf(cxyra.agent.agent.AgentConfig.webAccess) }
    var terminal by remember { mutableStateOf(cxyra.agent.agent.AgentConfig.terminalEnabled) }
    var ext by remember { mutableStateOf(cxyra.agent.agent.AgentConfig.mcpEnabled) }
    var phoneMode by remember { mutableStateOf(cxyra.agent.agent.AgentConfig.phoneControlMode) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SettingsCard {
            SettingsRow(label = "网络访问", description = "搜索 / 抓取网页 / 内置浏览器") {
                Toggle(web) {
                    web = it
                    cxyra.agent.agent.AgentConfig.webAccess = it
                    cxyra.agent.agent.AgentConfig.save()
                }
            }
            SettingsRow(label = "终端", description = "shell / adb / 后台任务") {
                Toggle(terminal) {
                    terminal = it
                    cxyra.agent.agent.AgentConfig.terminalEnabled = it
                    cxyra.agent.agent.AgentConfig.save()
                }
            }
            SettingsRow(label = "扩展工具", description = "手机控制 / 子代理 / 定时任务") {
                Toggle(ext) {
                    ext = it
                    cxyra.agent.agent.AgentConfig.mcpEnabled = it
                    cxyra.agent.agent.AgentConfig.save()
                }
            }
            SettingsRow(label = "手机控制", description = "虚拟屏不干扰主屏幕；主屏幕直接操控") {
                SettingsSelect(
                    value = if (phoneMode == "main") "主屏幕" else "虚拟屏",
                    options = listOf("虚拟屏", "主屏幕")
                ) {
                    phoneMode = if (it == "主屏幕") "main" else "virtual"
                    cxyra.agent.agent.AgentConfig.phoneControlMode = phoneMode
                    cxyra.agent.agent.AgentConfig.save()
                    state.phoneControlMode = phoneMode
                }
            }
        }
    }
}

@Composable
private fun MarketplacePage() {
    val p = Tok
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SettingsCard {
            SettingsRow(label = "文档", description = "创建和编辑文档") { SmallSecondaryButton("安装") }
            SettingsRow(label = "电子表格", description = "生成电子表格") { SmallSecondaryButton("安装") }
            SettingsRow(label = "演示文稿", description = "创建营销素材") { SmallSecondaryButton("安装") }
            SettingsRow(label = "代码块", description = "编写和编辑现有代码") { SmallSecondaryButton("已安装") }
        }
    }
}

/* ============================ agent engine ================================== */

@Composable
private fun EnginePage(state: AppState) {
    val p = Tok
    var compactThreshold by remember { mutableStateOf(cxyra.agent.agent.AgentConfig.thresholdRatio) }
    var compactRetain by remember { mutableStateOf(cxyra.agent.agent.AgentConfig.retainRatio) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(appText("连接"), style = Body2Medium, color = p.textSecondary, modifier = Modifier.padding(start = 12.dp))
            SettingsCard {
                Column(Modifier.padding(end = 10.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${appText("当前厂商：")}${appText(cxyra.agent.agent.AgentConfig.vendor().name)} · ${cxyra.agent.agent.AgentConfig.model}",
                        style = Body2Medium, color = p.textPrimary
                    )
                    Text(
                        appText("在底部输入框左侧点击模型名称，打开模型面板：选择厂商 → 填入 API Key → 保存 → 点「获取厂商模型」拉取真实模型列表并选择。各厂商只需一个 API Key 即可调取其全部模型。"),
                        style = txt(10.5f, 15f), color = p.textTertiary
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(appText("上下文窗口与压缩"), style = Body2Medium, color = p.textSecondary, modifier = Modifier.padding(start = 12.dp))
            SettingsCard {
                SettingsRow(label = "自动压缩", description = null) {
                    Toggle(cxyra.agent.agent.AgentConfig.autoCompact) {
                        cxyra.agent.agent.AgentConfig.autoCompact = it
                        cxyra.agent.agent.AgentConfig.save()
                    }
                }
                SettingsRow(
                    label = "压缩阈值",
                    description = null
                ) {
                    SettingsSelect(
                        value = String.format(java.util.Locale.US, "%.1f", compactThreshold),
                        options = listOf("0.6", "0.7", "0.8", "0.9")
                    ) {
                        compactThreshold = it.toFloat()
                        cxyra.agent.agent.AgentConfig.thresholdRatio = compactThreshold
                        cxyra.agent.agent.AgentConfig.save()
                    }
                }
                SettingsRow(
                    label = "保留尾部",
                    description = null
                ) {
                    SettingsSelect(
                        value = String.format(java.util.Locale.US, "%.2f", compactRetain),
                        options = listOf("0.08", "0.16", "0.24")
                    ) {
                        compactRetain = it.toFloat()
                        cxyra.agent.agent.AgentConfig.retainRatio = compactRetain
                        cxyra.agent.agent.AgentConfig.save()
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(appText("工具与安全"), style = Body2Medium, color = p.textSecondary, modifier = Modifier.padding(start = 12.dp))
            SettingsCard {
                SettingsRow(label = "工具审批", description = "ask=写文件/执行命令前弹审批卡；auto=自动执行") {
                    /* AgentConfig 是普通字段，不是 Compose 状态：用本地 state 才能切完立刻变 */
                    var approval by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(cxyra.agent.agent.AgentConfig.approvalMode)
                    }
                    SettingsSelect(
                        value = approval,
                        options = listOf("auto", "ask")
                    ) {
                        approval = it
                        cxyra.agent.agent.AgentConfig.approvalMode = it
                        cxyra.agent.agent.AgentConfig.save()
                    }
                }
                EngineTextField("工作区路径（文件工具与 shell 的根）", cxyra.agent.agent.AgentConfig.workspace) {
                    cxyra.agent.agent.AgentConfig.workspace = it
                    cxyra.agent.agent.AgentConfig.save()
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(appText("网页搜索（可选）"), style = Body2Medium, color = p.textSecondary, modifier = Modifier.padding(start = 12.dp))
            SettingsCard {
                EngineTextField("搜索 API Key（留空时降级为免费抓取）", cxyra.agent.agent.AgentConfig.webSearchApiKey, secret = true) {
                    cxyra.agent.agent.AgentConfig.webSearchApiKey = it
                    cxyra.agent.agent.AgentConfig.save()
                }
            }
        }

        Text(
            appText(if (state.liveMode) "引擎已就绪：发送消息将由真实模型驱动（工具调用 / 会话持久化 / 压缩 / 子代理均已启用）。"
            else "未配置 API Key：在底部点击模型名称打开面板，选择厂商并填入 API Key 即可启用智能体。"),
            style = txt(10.5f, 15f),
            color = p.textTertiary,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

@Composable
private fun EngineTextField(
    label: String,
    value: String,
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    val p = Tok
    val textState = remember { androidx.compose.runtime.mutableStateOf(value) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(end = 10.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Text(appText(label), style = Body2Medium, color = p.textSecondary)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(p.bgPrimary)
                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 9.dp)
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = textState.value,
                onValueChange = { textState.value = it; onChange(it) },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = p.textPrimary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
                visualTransformation = if (secret)
                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                else
                    androidx.compose.ui.text.input.VisualTransformation.None,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

