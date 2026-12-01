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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch

/** One line of the code card, already tokenised. */
data class CodeSpan(val text: String, val kind: SpanKind)

enum class SpanKind { Plain, Keyword, Str, Punct, Property, Accent }

data class CodeLine(val spans: List<CodeSpan>)

data class NotifyItem(val title: String, val body: String, val kind: String = "info")

data class ChatTurn(
    val id: Long,
    val prompt: String,
    val attachments: List<Attachment> = emptyList(),
    /* 该轮自己的思考展开（工具/命令/思考过程）与结论 */
    val trace: MutableList<TraceNode> = mutableListOf(),
    var answerText: String? = null,
    /**
     * 本轮**结论**里要展示的分析图/流程图规格（render_ui 产出）。
     *
     * 这些图属于结论，不属于过程：过程流只留一行「分析图」记录，
     * 图本身渲染在结论区顶部。
     */
    val genui: MutableList<String> = mutableListOf(),
    val presentedFiles: MutableList<String> = mutableListOf(),
    var traceExpanded: Boolean = false,
    /** 这一轮自己的 token 用量（tps / 首字 / 缓存 / 上下文 / 累计）。 */
    var usage: AppState.TurnUsage? = null,
    /** 该轮发生的时间（用于日期分隔器）。 */
    val at: Long = System.currentTimeMillis(),
    /** 本轮内发生的上下文压缩记录（用于在对话流里插入分隔条）。 */
    val compactions: androidx.compose.runtime.snapshots.SnapshotStateList<CompactionMark> =
        androidx.compose.runtime.mutableStateListOf(),
    /** 提问里被折叠的粘贴片段（原文），渲染气泡时按块切分用。 */
    val pasteBlocks: List<String> = emptyList(),
    /** 本轮执行中用户插队注入的消息（按顺序），渲染成本轮内的用户气泡。 */
    val steerPrompts: androidx.compose.runtime.snapshots.SnapshotStateList<String> =
        androidx.compose.runtime.mutableStateListOf(),
    /**
     * 与 [steerPrompts] 一一对应的插入位置：插话发生时已经产生的 trace 节点数量。
     *
     * 原来插话只在回合顶部统一渲染，看起来像「一开口就插在最上方」，
     * 与实际发生的时机完全脱节。记下当时的节点数，渲染时就能落在过程中间。
     */
    val steerAnchors: androidx.compose.runtime.snapshots.SnapshotStateList<Int> =
        androidx.compose.runtime.mutableStateListOf(),
)

/** 一次上下文压缩：发生在本轮、节省了多少 token。 */
data class CompactionMark(
    val before: Int,
    val after: Int,
    val at: Long = System.currentTimeMillis(),
    /** 正在进行中（占位条，压缩完成后替换为真实数值）。 */
    val running: Boolean = false,
)

object Demo {
    /** Streaming speed: one character every N ms (~100 chars/s). */
    const val STREAM_MS_PER_CHAR = 10L

    fun tokenize(text: String): List<String> =
        Regex("\\s+|\\p{P}|[^\\s\\p{P}]+").findAll(text).map { it.value }.toList()

    const val STEPS_DELAY = 620L        // pause before the step list appears
    const val STEP_DURATION = 1500L     // time each step stays "running"
    const val RESPONSE_DELAY = 520L     // pause between finishing and the answer

    val steps = listOf(
        "读取项目文件",
        "更新并安装轻型模式令牌",
        "实施深色模式令牌",
        "添加可重复使用的注册主题切换",
        "运行注册表、lint 和生产构建",
    )


    /* ---- agent trace for the coding scenario ---------------------------- */
    val trace: List<TraceNode> = listOf(
        TraceNode(
            kind = ToolKind.Thought,
            label = "思考过程",
            sentences = listOf(
                "先把写死的颜色找出来，换成一层语义令牌，深色模式才有地方挂。",
                "搜了一下 registry 里现有的 next-themes 用法，确认 API 形状。",
                "主题切换只改根节点的 class，再存一份选择，不用碰每个组件。",
                "把 bg/text/border 三类先枚举出来，避免漏掉边框和阴影里的硬编码。",
                "globals.css 里保留 :root 和 .dark 两套，变量名和 Figma 令牌对齐。",
                "theme-toggle.tsx 放在 components/ui 下，导出命名和现有组件一致。",
                "localStorage 的 key 定成 boardui-theme，加 SSR 保护的读写函数。",
                "切换时给 html 加 transition，但 prefers-reduced-motion 下要关掉。",
                "SSR 首帧不能闪：脚本要在 hydration 前把 class 放到 html 上。",
                "跑 lint 看命名和导入顺序，再跑 production build 确认没有回归。",
                "build 里发现两个 tree-shaking 警告，先修掉再提交。",
                "最后补一份使用说明，告诉后续的人怎么加新的语义色。",
            ),
        ),
        TraceNode(
            kind = ToolKind.Read,
            label = "读取",
            file = "globals.css",
            lineStart = 12,
            code = """  --background: #ffffff;
  --foreground: #0a0a0a;
  --card: #ffffff;
  --muted: #f7f7f7;""",
        ),
        TraceNode(
            kind = ToolKind.Search,
            label = "搜索",
            detail = "next-themes 主题切换最佳实践",
            sources = listOf(
                "next-themes 文档" to "https://github.com/pacocoursey/next-themes",
                "MDN prefers-color-scheme" to "https://developer.mozilla.org",
            ),
        ),
        TraceNode(
            kind = ToolKind.Browse,
            label = "浏览",
            detail = "buchumingdetiming.top",
            url = "https://buchumingdetiming.top/preview",
            actions = listOf(
                "打开" to "buchumingdetiming.top",
                "下滑" to "页面底部",
                "上滑" to "回到顶部",
                "点击" to "抖音二维码",
            ),
        ),
        TraceNode(
            kind = ToolKind.SubAgent,
            label = "组件改造",
            detail = "两套布局、三个 API 路由和一个端到端测试",
            agentTask = "检查迁移到新框架版本后有哪些地方会坏",
            agentResult = "两套布局、三个 API 路由和一个端到端测试在升级前需要改动",
            children = listOf(
                AgentChild("路由代理", "两套布局读取 cookie：(shop) 与 account", 7, 14),
                AgentChild("API 代理", "三个 GET 处理需要显式 revalidate", 9, 20),
                AgentChild("测试代理", "41 / 42 通过，结算用到了过期购物车", 4, 23),
            ),
        ),
        TraceNode(
            kind = ToolKind.Exec,
            label = "运行",
            command = "rg \"#[0-9a-f]{6}\" app --type css",
            output = "app/globals.css:14:#ffffff\napp/globals.css:22:#0a0a0a\napp/globals.css:31:#ebebeb",
            exitCode = 0,
            durationMs = 420,
        ),
        TraceNode(
            kind = ToolKind.Edit,
            label = "编辑",
            file = "globals.css",
            add = 12,
            del = 4,
            diff = listOf(
                DiffRow(12, 12, RowType.Ctx, ":root {"),
                DiffRow(13, null, RowType.Del, "  --background: #ffffff;"),
                DiffRow(null, 13, RowType.Add, "  --background: var(--color-white);"),
                DiffRow(null, 14, RowType.Add, "  --foreground: var(--color-neutral-950);"),
                DiffRow(14, 15, RowType.Ctx, "}"),
                DiffRow(null, 16, RowType.Add, ".dark {"),
                DiffRow(null, 17, RowType.Add, "  --background: var(--color-neutral-925);"),
                DiffRow(15, 18, RowType.Ctx, "}"),
            ),
        ),
        TraceNode(
            kind = ToolKind.Write,
            label = "写入",
            file = "theme-toggle.tsx",
            add = 156,
            del = 23,
            lineStart = 1,
            code = """const nextTheme = theme === "dark" ? "light" : "dark";

document.documentElement.classList.toggle(
  "dark",
  nextTheme === "dark",
);
localStorage.setItem("boardui:theme", nextTheme);""",
        ),
        TraceNode(
            kind = ToolKind.Preview,
            label = "预览",
            file = "theme-toggle.tsx",
            previewLang = "jsx",
            previewDesignH = 150,
            previewCode = "export function ThemeToggle() {\n  const [dark, setDark] = useState(false)\n\n  return (\n    <button\n      role=\"switch\"\n      aria-checked={dark}\n      onClick={() => setDark(!dark)}\n    >\n      {dark ? \"Dark\" : \"Light\"}\n    </button>\n  )\n}",
            previewHtml = "<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>html,body{margin:0;height:100%;overflow:hidden}body{background:#fff;font-family:-apple-system,Segoe UI,Roboto,sans-serif}.hero{height:100%;display:flex;flex-direction:column;justify-content:center;padding:0 9%;background:linear-gradient(160deg,#F4F4F5,#EDEDEF)}h1{margin:0;font-size:clamp(13px,4.6vw,17px);line-height:1.2;color:#0F0F0F;letter-spacing:-0.02em}p{margin:5px 0 10px;font-size:clamp(9px,2.6vw,11px);color:#8A8A8A}.cta{align-self:flex-start;background:#0F0F0F;color:#fff;font-size:10.5px;padding:6px 12px;border-radius:8px;text-decoration:none}</style></head><body><section class=\"hero\"><h1>Ship faster with tokens</h1><p>One registry, every surface.</p><a class=\"cta\" href=\"#\">Get started</a></section></body></html>",
        ),
        TraceNode(
            kind = ToolKind.Preview,
            label = "预览",
            file = "preview.html",
            previewLang = "html",
            previewDesignH = 158,
            previewCode = "<!doctype html>\n<section class=\"hero\">\n  <h1>Ship faster with tokens</h1>\n  <p>One registry, every surface.</p>\n  <a class=\"cta\" href=\"#\">Get started</a>\n</section>",
            previewHtml = "<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>html,body{margin:0;height:100%}body{background:#fff;font-family:-apple-system,Segoe UI,Roboto,sans-serif}.hero{height:100%;display:flex;flex-direction:column;justify-content:center;padding:0 9%;background:linear-gradient(160deg,#F4F4F5,#EDEDEF)}h1{margin:0;font-size:clamp(17px,6vw,25px);line-height:1.25;color:#0F0F0F;letter-spacing:-0.02em}p{margin:7px 0 13px;font-size:clamp(10.5px,3.2vw,12.5px);color:#8A8A8A}.cta{align-self:flex-start;background:#0F0F0F;color:#fff;font-size:12px;padding:8px 15px;border-radius:9px;text-decoration:none}</style></head><body><section class=\"hero\"><h1>Ship faster with tokens</h1><p>One registry, every surface.</p><a class=\"cta\" href=\"#\">Get started</a></section></body></html>",
        ),
        TraceNode(
            kind = ToolKind.Todo,
            label = "主题迁移清单",
            todos = listOf(
                "更新颜色令牌" to true,
                "新增可复用主题切换" to true,
                "运行 lint 和生产构建" to false,
            ),
        ),
        TraceNode(
            kind = ToolKind.Exec,
            label = "运行",
            command = "pnpm lint",
            output = "✓ 0 problems (0 errors, 0 warnings)",
            exitCode = 0,
            durationMs = 3120,
        ),
        TraceNode(
            kind = ToolKind.Exec,
            label = "运行",
            command = "pnpm build",
            output = "Creating an optimized production build ...\n✓ Compiled successfully in 4.2s\nRoute (app)                 Size\n○ /                        1.2 kB",
            exitCode = 0,
            durationMs = 8420,
        ),
        TraceNode(
            kind = ToolKind.Image,
            label = "生成图片",
            imagePrompt = "a calm mountain lake at dawn",
        ),
        TraceNode(
            kind = ToolKind.Ask,
            label = "需要你确认",
            steps = listOf(
                AskStep(
                    "主题切换用哪种实现方式？",
                    listOf(
                        "next-themes 接入",
                        "自建 Context + localStorage",
                        "只跟随系统偏好",
                    ),
                ),
                AskStep(
                    "颜色令牌放在哪里？",
                    listOf(
                        "globals.css 的 :root 与 .dark",
                        "独立 tokens.css",
                        "写进 Tailwind 主题配置",
                    ),
                ),
                AskStep(
                    "提交前跑哪些校验？",
                    listOf(
                        "lint + production build",
                        "只跑 lint",
                        "lint + build + 单测",
                        "e2e 冒烟测试",
                    ),
                    type = "check",
                ),
            ),
        ),
        TraceNode(
            kind = ToolKind.Agent,
            label = "等待审批",
            approval = "即将写入 2 个文件并执行 pnpm build，是否继续？",
        ),
    )

    const val PROMPT = "更新我们的深色模式颜色标记，并向注册表添加可重复使用的主题切换。完成后运行 lint 和生产构建。"

    const val ANSWER = "完成 - 语义深色模式标记和可重复使用的主题切换已连接。该切换从一处更新根主题并保留选择："

    const val FILE_NAME = "theme-toggle.tsx"
    const val FILE_LANG = "TSX"

    val code: List<List<CodeSpan>> = listOf(
        listOf(
            CodeSpan("const ", SpanKind.Keyword),
            CodeSpan("nextTheme", SpanKind.Accent),
            CodeSpan(" = ", SpanKind.Keyword),
            CodeSpan("theme", SpanKind.Plain),
            CodeSpan(" === ", SpanKind.Keyword),
            CodeSpan("\"dark\"", SpanKind.Str),
            CodeSpan(" ? ", SpanKind.Keyword),
            CodeSpan("\"light\"", SpanKind.Str),
            CodeSpan(" : ", SpanKind.Keyword),
            CodeSpan("\"dark\"", SpanKind.Str),
            CodeSpan(";", SpanKind.Punct),
        ),
        emptyList(),
        listOf(
            CodeSpan("document", SpanKind.Plain),
            CodeSpan(".", SpanKind.Punct),
            CodeSpan("documentElement", SpanKind.Property),
            CodeSpan(".", SpanKind.Punct),
            CodeSpan("classList", SpanKind.Property),
            CodeSpan(".", SpanKind.Punct),
            CodeSpan("toggle", SpanKind.Property),
            CodeSpan("(", SpanKind.Punct),
        ),
        listOf(
            CodeSpan("  \"dark\"", SpanKind.Str),
            CodeSpan(",", SpanKind.Punct),
        ),
        listOf(
            CodeSpan("  ", SpanKind.Plain),
            CodeSpan("nextTheme", SpanKind.Accent),
            CodeSpan(" === ", SpanKind.Keyword),
            CodeSpan("\"dark\"", SpanKind.Str),
            CodeSpan(",", SpanKind.Punct),
        ),
        listOf(
            CodeSpan(");", SpanKind.Punct),
        ),
        listOf(
            CodeSpan("localStorage", SpanKind.Plain),
            CodeSpan(".", SpanKind.Punct),
            CodeSpan("setItem", SpanKind.Property),
            CodeSpan("(", SpanKind.Punct),
            CodeSpan("\"boardui:theme\"", SpanKind.Str),
            CodeSpan(", ", SpanKind.Plain),
            CodeSpan("nextTheme", SpanKind.Accent),
            CodeSpan(");", SpanKind.Punct),
        ),
    )
}

/* ------------------------------------------------------------------------- */

class AppState {
    var modelId by mutableStateOf("deepseek-chat")
    var thinking by mutableStateOf("medium")
    var mpProviderId by mutableStateOf("deepseek")
    var mpQuery by mutableStateOf("")
    var mpKeyDraft by mutableStateOf("")          // 模型面板当前厂商的 Key 草稿
    var mpFetching by mutableStateOf(false)       // 正在拉取厂商模型列表
    var mpFetchVendorId by mutableStateOf("")     // 正在刷新模型列表的厂商
    var mpModelsVersion by mutableStateOf(0)      // 模型缓存版本号：拉取/切换后自增，驱动列表重组
    var mpModelError by mutableStateOf("")        // 拉取模型列表的错误信息

    /* ---- 登录态渠道账号态（已移除授权登录渠道，保留字段占位避免 UI 引用断裂）---- */
    /** 退出登录的二次确认弹窗（渠道 id，空串=不显示）。 */
    var logoutConfirm by mutableStateOf("")

    var modelMenuOpen by mutableStateOf(false)
    var folderMenuOpen by mutableStateOf(false)
    var addMenuOpen by mutableStateOf(false)
    var addAnchor by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    var settingsOpen by mutableStateOf(false)
    /* 浏览器爬虫进度（右上角「更多」里打开） */
    var crawlOpen by mutableStateOf(false)
    /** 用户主动关闭后，本回合不再自动弹出爬虫面板。 */
    var crawlUserClosed by mutableStateOf(false)
    var extraMenuOpen by mutableStateOf(false)
    /* 工作区文件浏览面板（右上角「更多」里打开）：上文件树 / 下代码预览 */
    var browsePanelOpen by mutableStateOf(false)
    /* Git graph（替代原仓库地图）：AI 与人的提交历史 */
    var repoMapOpen by mutableStateOf(false)
    var gitRepoName by mutableStateOf("")
    val gitCommits = androidx.compose.runtime.mutableStateListOf<GitCommit>()
    var gitLoaded by mutableStateOf(false)
    /** AI 会话里出现过的目录，作为 git 仓库的额外候选。 */
    val gitCandidates = androidx.compose.runtime.mutableStateListOf<String>()

    /** 最近一次被 AI 访问过的 git 仓库根目录（优先展示它）。 */
    var gitLastRepo by mutableStateOf("")

    /** 记录 AI 访问过的路径：向上找含 .git 的目录，找到就记为最新仓库。 */
    /** 请求 AI 立即压缩一次上下文（手动）。 */
    /** 手动压缩进行中：按钮置灰、禁止重复点击。 */
    var compacting by mutableStateOf(false)

    fun requestManualCompact() {
        if (compacting) return
        val rt = agent ?: run {
            notify(appText("上下文压缩"), appText("引擎未就绪"), "warn")
            return
        }
        rt.compactNow()
    }

    fun noteGitCandidate(path: String) {
        if (path.isBlank()) return
        val start = java.io.File(path)
        var dir: java.io.File? = if (start.isDirectory) start else start.parentFile
        var hops = 0
        while (dir != null && hops < 8) {
            if (java.io.File(dir, ".git").exists()) {
                val abs = dir.absolutePath
                if (gitLastRepo != abs) gitLastRepo = abs
                if (gitCandidates.contains(abs)) gitCandidates.remove(abs)
                gitCandidates.add(0, abs)          // 最新访问排最前
                while (gitCandidates.size > 12) gitCandidates.removeAt(gitCandidates.lastIndex)
                gitLoaded = false                   // 触发重新读取
                return
            }
            dir = dir.parentFile
            hops++
        }
        // 不是仓库：也记下目录，供后续在它下面找仓库
        val p = if (start.isDirectory) start.absolutePath else start.parentFile?.absolutePath ?: return
        if (p.length < 4) return
        if (!gitCandidates.contains(p)) {
            gitCandidates.add(p)
            while (gitCandidates.size > 12) gitCandidates.removeAt(gitCandidates.lastIndex)
        }
    }
    var gitError by mutableStateOf("")

    /** 每个会话各自一份 git 快照，互不串。 */
    private val gitBySession = mutableMapOf<String, Pair<String, List<GitCommit>>>()
    private var gitOwner = ""

    private fun gitStoreCurrent() {
        if (gitOwner.isBlank()) return
        gitBySession[gitOwner] = gitRepoName to gitCommits.toList()
    }

    /** 切换到某会话：载入它自己的 git 数据（没有就是空，绝不显示别处的历史）。 */
    fun gitBindSession(sessionId: String) {
        // 即便 id 相同也要刷新一次：新对话可能复用了空串
        if (sessionId == gitOwner && sessionId.isNotBlank()) return
        gitStoreCurrent()
        gitOwner = sessionId
        val snap = gitBySession[sessionId]
        gitCommits.clear()
        snap?.second?.let { gitCommits.addAll(it) }
        gitRepoName = snap?.first ?: ""
        gitLoaded = snap != null
        gitError = ""
        if (snap == null) {
            // 新分支/新对话：立刻重新读取，不等旧数据
            gitLoaded = false
        }
    }

    /** 从工作区的真实 git 仓库读取提交历史（IO 线程，结果回主线程）。 */
    fun loadGitHistory() {
        val ctx = appCtx ?: return
        val root = java.io.File(cxyra.agent.agent.AgentConfig.workspace)
        Thread {
            // 先把 AI 会话里出现过的路径作为候选（AI 可能把仓库 clone 到别处）
            val candidates = buildList {
                // 最新被 AI 访问过的仓库优先
                gitLastRepo.takeIf { it.isNotBlank() }?.let { add(java.io.File(it)) }
                gitCandidates.toList().forEach { path -> add(java.io.File(path)) }
                add(root)
            }
            val repoRoot = runCatching { GitRepoReader.findRepo(candidates) }.getOrNull()
            val commits = if (repoRoot == null) emptyList()
                else runCatching { GitRepoReader.readPreferred(repoRoot) }.getOrDefault(emptyList())
            val label = if (repoRoot == null) "" else
                runCatching { GitRepoReader.repoLabel(repoRoot) }.getOrDefault(repoRoot.name)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                gitCommits.clear()
                gitCommits.addAll(commits)
                gitRepoName = label
                gitLoaded = true
                gitError = if (commits.isEmpty())
                    (if (cxyra.agent.agent.AgentConfig.profileLanguage == "en")
                        "No git history found in the workspace" else "工作区里没有找到 git 提交历史")
                else ""
                gitStoreCurrent()
            }
        }.start()
    }
    val repoFiles = androidx.compose.runtime.mutableStateListOf<RepoFile>()

    /** 记录 AI 对文件的一次操作（新增/修改/删除/重命名/只读）。 */
    fun repoTouch(path: String, kind: RepoTouch, lines: Int = 0) {
        if (path.isBlank()) return
        val i = repoFiles.indexOfFirst { it.path == path }
        if (i >= 0) {
            val old = repoFiles[i]
            repoFiles[i] = old.copy(
                size = if (lines > 0) lines else old.size,
                churn = old.churn + 1,
                touch = kind,
            )
        } else {
            repoFiles.add(RepoFile(path, lines.coerceAtLeast(1), 1, kind))
        }
    }
    var crawlRoot by mutableStateOf("")
    var crawlStatus by mutableStateOf("idle")   // idle | crawling | paused | done | error
    var crawlPulse by mutableStateOf(0)
    val crawlPages = androidx.compose.runtime.mutableStateListOf<CrawlPage>()
    /** 浏览器逐步操作流水（面板下半区实时显示）。 */
    val browserActions = androidx.compose.runtime.mutableStateListOf<BrowserAction>()

    /** 每个会话各自的爬虫/浏览器快照：切换或新建对话时互不影响。 */
    private class CrawlSnapshot(
        val root: String,
        val status: String,
        val pages: List<CrawlPage>,
        val actions: List<BrowserAction>,
    )
    private val crawlBySession = mutableMapOf<String, CrawlSnapshot>()
    private var crawlOwner: String = ""

    private fun crawlStoreCurrent() {
        if (crawlOwner.isBlank()) return
        crawlBySession[crawlOwner] = CrawlSnapshot(
            crawlRoot, crawlStatus, crawlPages.toList(), browserActions.toList()
        )
    }

    /** 切换到某个会话：载入它自己的浏览器面板数据（没有就是空）。 */
    fun crawlBindSession(sessionId: String) {
        if (sessionId == crawlOwner) return
        crawlStoreCurrent()
        crawlOwner = sessionId
        val snap = crawlBySession[sessionId]
        crawlRoot = snap?.root ?: ""
        crawlStatus = snap?.status ?: "idle"
        crawlPages.clear()
        snap?.pages?.let { crawlPages.addAll(it) }
        browserActions.clear()
        snap?.actions?.let { browserActions.addAll(it) }
        crawlOpen = snap != null && snap.pages.isNotEmpty()
        crawlPulse += 1
    }

    fun browserAct(kind: String, target: String, ok: Boolean = true, note: String? = null) {
        browserActions.add(BrowserAction(kind, target, ok, note))
        if (browserActions.size > 200) browserActions.removeAt(0)
        crawlPulse += 1
    }

    /** 记录一次浏览器页面动作（导航/点击/读取），实时刷新爬虫面板。 */
    fun crawlTrack(url: String, depth: Int = 1, state: CrawlState = CrawlState.FETCHED, reason: String? = null) {
        if (url.isBlank()) return
        if (crawlRoot.isBlank()) crawlRoot = url.substringAfter("//").substringBefore('/')
        crawlStatus = "crawling"
        // 不自动弹出：面板只在用户点击右上角菜单时打开
        val i = crawlPages.indexOfFirst { it.url == url }
        if (i >= 0) {
            crawlPages[i] = crawlPages[i].copy(state = state, reason = reason)
        } else {
            crawlPages.add(CrawlPage(url = url, depth = depth, state = state, reason = reason))
            if (crawlPages.size > 300) crawlPages.removeAt(0)
        }
        crawlPulse += 1
    }

    fun crawlFinish(error: String? = null) {
        crawlStatus = if (error != null) "error" else "done"
        crawlPulse += 1
    }

    /** AI 回合开始时重置“用户已关闭”标记，让下一轮能再次自动展开。 */
    fun crawlResetForTurn() {
        crawlUserClosed = false
        crawlStatus = "idle"
        crawlPages.clear()
        crawlRoot = ""
        browserActions.clear()
    }

    /**
     * 导出当前对话为 Markdown：任意 AI 都能直接读懂的完整记录。
     * 含用户提问、工具调用、结论、产物路径与会话元数据。
     */
    fun exportConversation() {
        val ctx = appCtx ?: return
        val sb = StringBuilder()
        sb.appendLine("# Cxyra 对话记录")
        sb.appendLine()
        sb.appendLine("- 导出时间：" + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
            .apply { timeZone = java.util.TimeZone.getTimeZone(cxyra.agent.agent.AgentConfig.timeZoneId) }
            .format(java.util.Date()))
        sb.appendLine("- 时区：" + cxyra.agent.agent.AgentConfig.timeZoneId)
        sb.appendLine("- 模型：" + cxyra.agent.agent.AgentConfig.model)
        sb.appendLine("- 工作区：" + cxyra.agent.agent.AgentConfig.workspace)
        sb.appendLine("- 会话标题：" + sessionTitle.ifBlank { "未命名" })
        sb.appendLine()
        sb.appendLine("> 本文件由 Cxyra 自动导出，供其他 AI 阅读上下文；工具行以引用块标注。")
        sb.appendLine()
        turns.forEachIndexed { i, turn ->
            sb.appendLine("## 第 ${i + 1} 轮")
            sb.appendLine()
            sb.appendLine("### 用户")
            sb.appendLine()
            sb.appendLine(turn.prompt.ifBlank { "（空）" })
            sb.appendLine()
            val tools = turn.trace.filter { it.kind != ToolKind.Thought && it.kind != ToolKind.Say }
            if (tools.isNotEmpty()) {
                sb.appendLine("### 执行过程")
                sb.appendLine()
                tools.forEach { n ->
                    val target = n.file ?: n.url ?: n.command ?: n.detail ?: ""
                    sb.appendLine("> - ${n.label} ${target}".trim())
                }
                sb.appendLine()
            }
            val steps = turn.trace.filter { it.kind == ToolKind.Thought }.flatMap { it.sentences }
            if (steps.isNotEmpty()) {
                sb.appendLine("### 思考要点")
                sb.appendLine()
                steps.forEach { sb.appendLine("- $it") }
                sb.appendLine()
            }
            turn.answerText?.let {
                sb.appendLine("### 结论")
                sb.appendLine()
                sb.appendLine(it)
                sb.appendLine()
            }
            if (turn.presentedFiles.isNotEmpty()) {
                sb.appendLine("### 交付文件")
                sb.appendLine()
                turn.presentedFiles.forEach { sb.appendLine("- `$it`") }
                sb.appendLine()
            }
        }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        val dir = java.io.File(cxyra.agent.agent.AgentConfig.workspace)
            .let { if (it.isDirectory && it.canWrite()) it else ctx.filesDir }
        val file = java.io.File(dir, "cxyra-conversation-$stamp.md")
        runCatching {
            file.writeText(sb.toString())
            notify(
                if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Conversation exported" else "对话已导出",
                file.absolutePath, "success"
            )
        }.onFailure {
            notify(
                if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "Export failed" else "导出失败",
                it.message ?: "", "warn"
            )
        }
    }
    /* 代理光标：手机控制的动作回显（归一化坐标，0..1） */
    var cursorX by mutableStateOf(0.5f)
    var cursorY by mutableStateOf(0.5f)
    var cursorLabel by mutableStateOf("")
    var cursorKind by mutableStateOf("idle")     // click | type | select | scroll | navigate | key | hover | drag | wait | idle
    var cursorSeq by mutableStateOf(0)           // 每次动作自增：驱动滑动动画与点击圆环
    var cursorTick by mutableStateOf(0)          // 同坐标重复动作也触发圆环
    var cursorVisible by mutableStateOf(false)
    var cursorTrail by mutableStateOf(true)

    /** AI 的每次手机操作都记录到这里，界面据此绘制光标轨迹。 */
    fun agentCursor(x: Float, y: Float, kind: String, label: String) {
        cursorX = x.coerceIn(0f, 1f)
        cursorY = y.coerceIn(0f, 1f)
        cursorKind = kind
        cursorLabel = label
        cursorVisible = true
        cursorSeq += 1
        cursorTick += 1
    }
    var folder by mutableStateOf("workspace")
    var modelAnchor by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    var folderAnchor by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    var rootPos by mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
    var settingsPage by mutableStateOf("general")
    var reviewProvider by mutableStateOf("GitHub")
    var prDestination by mutableStateOf("在 BoardUI 内")
    var notifyCritical by mutableStateOf(true)
    var notifySystem by mutableStateOf(false)
    var notifySound by mutableStateOf(false)
    var drawerOpen by mutableStateOf(false)
    var callOpen by mutableStateOf(false)
    var wirelessDebugOpen by mutableStateOf(false)
    var panelOpen by mutableStateOf(false)
    var codeTab by mutableIntStateOf(0)
    var dark by mutableStateOf(false)
    var working by mutableStateOf(false)
    var stepIndex by mutableIntStateOf(-1)   // -1 = not mounted, size = finished
    var traceRevealed by mutableIntStateOf(0)
    var thinkingSeconds by mutableIntStateOf(0)
    var thoughtDone by mutableStateOf(false)
    var traceExpanded by mutableStateOf(false)
    var scenario by mutableStateOf("coding")
    var imagePrompt by mutableStateOf("")
    var imageDone by mutableStateOf(false)
    var awaiting by mutableStateOf<String?>(null)
    val answers = androidx.compose.runtime.mutableStateMapOf<Int, String>()
    var cancelled by mutableStateOf(false)
    var agentMode by mutableStateOf(cxyra.agent.agent.AgentConfig.agentMode)
    var phoneControlMode by mutableStateOf(cxyra.agent.agent.AgentConfig.phoneControlMode)
    var modeMenuOpen by mutableStateOf(false)
    var modeAnchor by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    var contextMenuOpen by mutableStateOf(false)
    var contextAnchor by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    var contextWindow by mutableIntStateOf(16000)
    var statsPopup by mutableStateOf(false)
    /** 当前展开用量的轮次：-2 = 未打开，-1 = 进行中的这一轮，>=0 = 历史轮次。 */
    var statsPopupFor by mutableIntStateOf(-2)
    /**
     * 工作区/文件面板当前浏览路径。
     *
     * 初值故意留空：启动后由 [initAgent] 从 WorkspaceStore 同步真实工作区路径。
     * 硬编码 "/storage/emulated/0" 会让重启后面板显示「手机存储」的内容，
     * 而底部路径条却按 AgentConfig.workspace 显示 world，两者不一致。
     */
    var fsPath by mutableStateOf("")
    /** 工作区菜单里「新建文件夹」输入框是否打开。 */
    var newFolderDialog by mutableStateOf(false)
    /** 新建文件夹的输入内容。 */
    var newFolderName by mutableStateOf("")
    /** 目录内容变化计数：新建文件夹后 +1 让列表重建。 */
    var fsTick by mutableIntStateOf(0)
    var fsPick by mutableStateOf<String?>(null)
    var voiceMode by mutableStateOf(false)
    var voiceCall by mutableStateOf(false)
    var voiceSeconds by mutableIntStateOf(0)
    var browseFullOpen by mutableStateOf(false)
    var browseFullUrl by mutableStateOf("")
    var presentedFiles by mutableStateOf<List<String>>(emptyList())
    val rowOpen = androidx.compose.runtime.mutableStateMapOf<Int, Boolean>()
    val nodeProgress = androidx.compose.runtime.mutableStateMapOf<Int, Int>()
    var traceTick by mutableIntStateOf(0)   // 提问卡交互后触发列表跟随滚动
    var glassBackdrop by mutableStateOf<top.yukonga.miuix.kmp.blur.Backdrop?>(null)
    val notifications = androidx.compose.runtime.mutableStateListOf<NotifyItem>()

    fun notify(title: String, body: String, kind: String = "info") {
        notifications.add(NotifyItem(appText(title), appText(body), kind))
        if (notifications.size > 3) notifications.removeAt(0)
    }
    var showSteps by mutableStateOf(false)
    var showAnswer by mutableStateOf(false)
    var streamedText by mutableStateOf("")
    var streaming by mutableStateOf(false)
    /**
     * 本轮产出的分析图 / 流程图规格（render_ui）。
     *
     * 这些是**结论**的一部分：过程流里只有一行「分析图」记录，
     * 图本身渲染在结论区，和正文一起交付。回合结束时归档进 ChatTurn.genui。
     */
    val turnGenUi = androidx.compose.runtime.mutableStateListOf<Pair<String, String>>()
    /* 最近一次回复失败（用于消息错误块） */
    var lastError by mutableStateOf<MsgErrorKind?>(null)
    var lastErrorDetails by mutableStateOf<String?>(null)
    var lastErrorRetryAt by mutableStateOf(0L)

    /**
     * 本轮是否仍在进行（从 send 起，到 turnJob 真正退出为止）。
     *
     * 与 [working] 不同：[working] 由引擎的 onTurnEnd 提前置 false，
     * 而 retry 退避、收尾写盘这些阶段 turnJob 还活着、模型确实还在处理。
     * 只靠 [working] 判断会把这些阶段误判成「本轮已中断」。
     */
    var turnInFlight by mutableStateOf(false)

    /**
     * 统一的「AI 现在正在干活」判定 —— 界面所有「是否运行中」都该问这一个。
     *
     * 踩过的坑：不同地方各自用 working / turnInFlight / streaming 拼条件，
     * 每个字段被清空的时机都不一样（working 由 onTurnEnd 提前清、streaming 在
     * 首字前后跳变、turnInFlight 到 job 退出才清），于是同一时刻
     * 按钮画成「发送」、底部却写着「已中断」，自相矛盾。
     *
     * 这里把「只要还有任何一丝在跑」都算运行中：
     *  · working / turnInFlight —— 引擎和任务本身
     *  · retryAttempt         —— 退避重试中，请求马上重发
     *  · streaming            —— 正在流式出字
     *  · 还有 running 节点     —— 工具正在执行
     *
     * 用户的原话是「只要 AI 在回复，那它肯定在运行」，所以判定要偏保守：
     * 宁可多认一会儿运行中（按钮多显示一秒暂停），也不能误报「已停止」。
     */
    val isRunning: Boolean
        get() = working || turnInFlight || retryAttempt > 0 || streaming ||
            traceNodes.any { it.running }

    /** 正在等下一次重试（第几次）。重试等待期间绝不能显示「已中断」。 */
    var retryAttempt by mutableIntStateOf(0)

    /**
     * 撤回/重发/修改的完成计数。
     *
     * 确认键点下去后图标会原地转圈，但回滚是异步的（还要还原工作区文件）；
     * 气泡本身可能不会消失（重发/修改会保留这一轮），所以需要一个「操作真的结束了」
     * 的信号来把确认行收回去 —— 之前是硬等 12 秒，用户看到的就是一直转圈。
     */
    var rewindTick by mutableIntStateOf(0)

    /**
     * 输入框草稿。
     *
     * 每次改动都落盘（防抖见 [persistDraft]），进程被杀 / 重启后由
     * [restoreDraft] 读回 —— 用户打在输入框里没发出去的字不会丢。
     */
    private var draftRaw by mutableStateOf("")

    var draft: String
        get() = draftRaw
        set(value) {
            draftRaw = value
            persistDraft(value)
        }

    /** 草稿落盘防抖：连续输入只在停顿后写一次。 */
    private var draftSaveJob: kotlinx.coroutines.Job? = null

    /** 写草稿到 SharedPreferences（IO 线程、300ms 防抖）。 */
    private fun persistDraft(text: String) {
        draftSaveJob?.cancel()
        draftSaveJob = BgScope.launch {
            kotlinx.coroutines.delay(300)
            runCatching {
                val prefs = appCtx?.getSharedPreferences("cxyra_agent", android.content.Context.MODE_PRIVATE)
                    ?: return@runCatching
                if (text.isEmpty()) prefs.edit().remove("draft").apply()
                else prefs.edit().putString("draft", text).apply()
            }
        }
    }

    /** 启动时恢复草稿（在 [initAgent] 里调用）。 */
    private fun restoreDraft(context: android.content.Context) {
        val saved = runCatching {
            context.getSharedPreferences("cxyra_agent", android.content.Context.MODE_PRIVATE)
                .getString("draft", "") ?: ""
        }.getOrDefault("")
        if (saved.isNotEmpty()) draft = saved
    }

    /**
     * 草稿里被折叠的粘贴片段（原文，按出现顺序）。
     *
     * 只记录**一次性粘贴**超过 [PastedText.PASTE_BLOCK_CHARS] 字的那几段；
     * 用户自己敲的字不在这里，所以渲染时只有粘贴段会变内联标记。
     */
    val draftPasteBlocks = androidx.compose.runtime.mutableStateListOf<String>()

    /** 清空草稿：同时清掉粘贴片段记录，避免串到下一次输入。 */
    fun clearDraft() {
        draft = ""
        draftPasteBlocks.clear()
        // setter 已负责落盘删除（空串 → remove），这里不用额外处理
    }

    /* ── 排队消息：Agent 运行期间的输入 ── */
    /**
     * mode：
     *  - sendAfterRun：本轮结束后自动依次发送
     *  - steer：下一步边界立刻插话
     * status：null（就绪）| sending（发送中）| failed（失败，保留在队列里可重试）
     */
    data class QueuedMsg(
        val id: Long,
        var text: String,
        var mode: String = "sendAfterRun",
        var status: String? = null,
    ) {
        val isSteer: Boolean get() = mode == "steer"
        val isSending: Boolean get() = status == "sending"
        val isFailed: Boolean get() = status == "failed"
    }

    val queuedMessages = androidx.compose.runtime.mutableStateListOf<QueuedMsg>()
    private var queuedSeq = 0L

    /** 入队：粘贴段先还原成原文再存。返回新消息 id（失败返回 null）。
     * 全部按 sendAfterRun 排队，等上一个任务结束后依次执行；
     * 想立刻插入对话，点队列行左侧的图标（→ [injectQueued]）。 */
    fun enqueueMessage(text: String): Long? {
        val t = PastedText.expand(text, draftPasteBlocks.toList()).trim()
        if (t.isEmpty()) return null
        val id = queuedSeq++
        queuedMessages.add(QueuedMsg(id, t))
        clearDraft()
        return id
    }

    /**
     * 把某条排队消息立刻插入对话：从队列移除后主动推给运行时。
     *
     * 推给运行时的语义是「中断当前任务，把这条作为新一轮发出去」，
     * 所以对话顺序天然正确，不会插进正在跑的轮次里。
     */
    fun injectQueued(id: Long) {
        val i = queuedMessages.indexOfFirst { it.id == id }
        if (i < 0) return
        val msg = queuedMessages[i]
        if (msg.isSending) return
        // 先从队列移除，避免被 deliverQueuedAfterRun 再发一次
        queuedMessages.removeAt(i)
        steerInjector?.invoke(msg.text)
    }

    /** 草稿直接插入对话（右下角发送键在任务运行中时走这条）。 */
    fun injectQueuedText(text: String) {
        val t = PastedText.expand(text, draftPasteBlocks.toList()).trim()
        if (t.isEmpty()) return
        steerInjector?.invoke(t)
    }

    /** 由 AgentRuntime 注入：把一条消息立刻插入当前对话。 */
    var steerInjector: ((String) -> Unit)? = null

    fun removeQueued(id: Long) {
        val i = queuedMessages.indexOfFirst { it.id == id }
        if (i >= 0) queuedMessages.removeAt(i)
    }

    fun restoreQueued(msg: QueuedMsg, index: Int) {
        if (queuedMessages.none { it.id == msg.id }) {
            queuedMessages.add(index.coerceIn(0, queuedMessages.size), msg)
        }
    }

    fun moveQueued(from: Int, to: Int) {
        if (from !in queuedMessages.indices || to !in queuedMessages.indices || from == to) return
        val item = queuedMessages.removeAt(from)
        queuedMessages.add(to, item)
    }

    /** 就地编辑某条排队消息的内容。 */
    fun updateQueuedText(id: Long, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val i = queuedMessages.indexOfFirst { it.id == id }
        if (i >= 0) queuedMessages[i] = queuedMessages[i].copy(text = t)
    }

    /** 取出被用户点图标要求立刻插入对话的消息（交给引擎在下一步注入）。
     * 取出即从队列移除：注入是同步完成的，不需要再在列表里显示。 */
    fun takeSteerMessages(): List<String> {
        val items = queuedMessages.filter { it.isSteer && it.status == null }
        if (items.isEmpty()) return emptyList()
        val ids = items.map { it.id }.toSet()
        queuedMessages.removeAll { it.id in ids }
        return items.map { it.text }
    }

    /** 上一个任务结束后要依次发送的消息（按队列顺序，排除已被插队注入的）。 */
    fun takeAfterRunMessages(): List<QueuedMsg> =
        queuedMessages.filter { !it.isSteer && !it.isSending }.toList()

    fun markQueuedSent(ids: List<Long>) {
        queuedMessages.removeAll { it.id in ids }
    }

    /** 标记失败：保留在队列里，用户可以点重试或删除。 */
    fun markQueuedFailed(id: Long) {
        val i = queuedMessages.indexOfFirst { it.id == id }
        if (i >= 0) queuedMessages[i] = queuedMessages[i].copy(status = "failed")
    }

    fun clearQueuedStatus(id: Long) {
        val i = queuedMessages.indexOfFirst { it.id == id }
        if (i >= 0) queuedMessages[i] = queuedMessages[i].copy(status = null)
    }

    fun clearAllQueued() {
        queuedMessages.clear()
    }

    var runId by mutableIntStateOf(0)
    var copied by mutableStateOf(false)
    var feedback by mutableIntStateOf(0)

    val turns = mutableStateListOf<ChatTurn>()
    val attachments = mutableStateListOf<Attachment>()
    private var nextId = 0L

    /* ---- 真实 Agent 引擎（agent 包）---- */
    var agent: cxyra.agent.agent.AgentRuntime? = null
    val traceNodes = androidx.compose.runtime.mutableStateListOf<TraceNode>()
    val sessions = androidx.compose.runtime.mutableStateListOf<cxyra.agent.agent.SessionStore.SessionMeta>()
    /* 工作区列表：每个切换过的目录一个分组，会话按创建时的工作区归类 */
    var workspaces by mutableStateOf<List<cxyra.agent.agent.Workspace>>(emptyList())
    var currentWorkspacePath by mutableStateOf("")
    /* 待办进度卡：显示在聊天框上方，随引擎 todo_write 实时更新 */
    val todos = androidx.compose.runtime.mutableStateListOf<Pair<String, Boolean>>()
    /** AI 明确标注为 in_progress 的条目下标（-1 = 无）。UI 不再自行推断当前步骤。 */
    var todoActiveIndex by mutableStateOf(-1)
    var usedTokens by mutableIntStateOf(0)
    var systemTokens by mutableIntStateOf(0)
    var toolsTokens by mutableIntStateOf(0)
    var messageTokens by mutableIntStateOf(0)
    var pressureTokens by mutableIntStateOf(0)
    var hasProviderSample by mutableStateOf(false)
    var contextChars by mutableIntStateOf(0)
    var contextMessages by mutableIntStateOf(0)
    var sessionTokens by mutableIntStateOf(0)
    var sessionInput by mutableIntStateOf(0)
    var sessionOutput by mutableIntStateOf(0)
    var sessionCacheRead by mutableIntStateOf(0)
    var sessionCacheWrite by mutableIntStateOf(0)
    var sessionRequests by mutableIntStateOf(0)
    var lastPromptTokens by mutableIntStateOf(0)
    var lastOutputTokens by mutableIntStateOf(0)
    var lastReasoningTokens by mutableIntStateOf(0)
    var lastCacheReadTokens by mutableIntStateOf(0)
    var cacheHitPercent by mutableIntStateOf(0)
    /** 每轮自己的用量快照：重启后由会话日志恢复，供历史轮次的「用量」展示。 */
    data class TurnUsage(
        val tokensPerSec: Float = 0f,
        val ttftMs: Int = 0,
        val cacheHit: String = "-",
        val usedTokens: Int = 0,
        val sessionTokens: Int = 0,
        val requests: Int = 0,
    )
    val turnUsage = androidx.compose.runtime.mutableStateMapOf<Int, TurnUsage>()

    var cacheHitText by mutableStateOf("-")

    /**
     * 会话累计缓存命中率（ΣcacheRead / Σbilled），仅作参考。
     *
     * 与 [cacheHitText] 分开：后者是**本次请求**的命中率，面板主显示用它，
     * 因为累计值会被新会话第一条冷启动永久稀释，看着永远像"缓存没生效"。
     */
    var sessionCacheHitText by mutableStateOf("-")
    var tokensPerSec by mutableStateOf(0f)
    var ttftMs by mutableIntStateOf(0)
    var sessionTitle by mutableStateOf("")
    /* 当前选中的会话 id：侧栏高亮按 id 匹配（标题可能重复/为空） */
    var selectedSessionId by mutableStateOf("")

    /**
     * 正在跑任务的会话（侧栏那一行的「绿色旋转图标」靠它驱动）。
     *
     * 必须是 Compose 可观察的状态，不能去问 runtime.isRunning()：
     * 后者是普通函数，任务开始/结束都不会触发重组 ——
     * 图标要么一直转不停，要么永远不出现。
     */
    val runningSessions = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()

    fun markSessionRunning(id: String, running: Boolean) {
        if (id.isBlank()) return
        if (running) runningSessions[id] = true else runningSessions.remove(id)
    }

    val liveMode: Boolean get() = agent?.liveMode == true

    private var appCtx: android.content.Context? = null

    fun initAgent(context: android.content.Context) {
        appCtx = context.applicationContext
        restoreDraft(context)
        cxyra.agent.agent.AgentConfig.load(context)
        cxyra.agent.agent.WorkspaceStore.init(context)
        workspaces = cxyra.agent.agent.WorkspaceStore.all()
        currentWorkspacePath = cxyra.agent.agent.WorkspaceStore.currentPath()
        /*
         * 面板浏览路径必须跟真实工作区对齐：
         * 之前 fsPath 初值是硬编码的 /storage/emulated/0，重启后
         * 面板内容来自手机存储、底部路径条却显示 world，两者错位，
         * 而且「切到私有目录」按钮按 fsPath 判方向，第一次点等于原地。
         */
        fsPath = cxyra.agent.agent.WorkspaceStore.current()?.path
            ?: cxyra.agent.agent.AgentConfig.workspace
        folder = "fs:$fsPath"
        cxyra.agent.GitHub.init(context)
        cxyra.agent.ui.ReplyIcons.init(context)
        cxyra.agent.agent.TermuxEnv.setAppContext(context)
        cxyra.agent.mcp.McpClient.boot(context)
        cxyra.agent.agent.DnsProxy.start()
        Thread {
            val ok = cxyra.agent.agent.TermuxEnv.ensureInstalled(context)
            notify("内置终端", if (ok) "Cxyra 终端环境就绪（bash/apt 已安装）" else "终端环境初始化失败", if (ok) "success" else "warn")
        }.start()
        agent = cxyra.agent.agent.AgentRuntime(this, context)
        /* 同步真实配置到 UI 状态 */
        modelId = cxyra.agent.agent.AgentConfig.model
        contextWindow = cxyra.agent.agent.AgentConfig.contextWindow
        agentMode = cxyra.agent.agent.AgentConfig.agentMode
        phoneControlMode = cxyra.agent.agent.AgentConfig.phoneControlMode
    }

    fun stop() {
        agent?.stop()
        runId += 1
        working = false
        streaming = false
        awaiting = null
    }

    /** 重新生成最后一条回答：回滚引擎历史后原地重跑，不会追加重复的用户消息。 */
    fun regenerate() {
        val ag = agent ?: return
        if (!ag.liveMode) return
        if (working) {
            notify("正在生成", "先点停止，或等当前回答结束再重新生成", "warn")
            return
        }
        if (!ag.regenerate()) notify("无法重新生成", "没有可重跑的问题", "warn")
    }

    /** 撤回/修改：回到第 index 个提问的状态，工作区文件也一起回滚。 */
    fun rewindTo(index: Int, edit: Boolean = false) {
        agent?.rewindTo(index, edit) ?: notify("撤回失败", "Agent 未就绪", "warn")
    }

    /** 重新发送：回滚到该提问后原样重发。 */
    fun resend(index: Int) {
        agent?.resend(index) ?: notify("重新发送失败", "Agent 未就绪", "warn")
    }

    /** 发送一条消息。返回 false 表示没发出去（未配置模型 / 内容为空）。 */
    fun send(text: String): Boolean {
        val ag = agent
        if (ag == null || !ag.liveMode) {
            /*
             * 未配置模型时**不要**自动弹设置面板。
             *
             * 踩过的坑：这里原来是 `settingsOpen = true; settingsPage = "engine"`，
             * 结果用户只是点一下输入框/发条消息，整个设置面板就盖上来 ——
             * 看起来像「点聊天框触发了设置」，非常突兀，还会打断正在看的内容。
             *
             * 现在只给一次轻提示，用户想配置时自己从侧栏「设置」进去。
             */
            notify("请先配置模型", "点顶部的模型名称 → 选择厂商 → 填入 API Key", "warn")
            return false
        }
        val trimmed = pastedExpand(text).trim()
        /*
         * 只有附件、没有文字也要能发。
         *
         * 以前这里只看文字：只选了一张图片、输入框里没打字时 trimmed 是空串，
         * 直接 return false —— 按钮亮了、点了却什么都没发生。
         * 现在改成「文字与附件全空」才拦，附件本身就是一条完整消息。
         */
        if (trimmed.isEmpty() && attachments.isEmpty()) return false
        /*
         * 附件必须先落盘再发送：系统给的 content:// uri 只是临时授权，
         * 进程重启后失效（图片就没了）。persist 把字节复制进 files/attachments/，
         * 事件里存 localPath，重启后仍能还原气泡里的图片。
         */
        val atts = appCtx?.let { c -> attachments.map { AttachmentIO.persist(c, it, "sent") } }
            ?: attachments.toList()
        val blocks = draftPasteBlocks.toList()
        turns.add(ChatTurn(id = nextId++, prompt = trimmed, attachments = atts, pasteBlocks = blocks))
        attachments.clear()
        clearDraft()
        copied = false
        feedback = 0
        ag.send(trimmed, atts, quick = voiceCall, pasteBlocks = blocks)
        return true
    }

    /** 把草稿里的哨兵占位还原成原文（粘贴段展开）。 */
    fun pastedExpand(text: String): String =
        PastedText.expand(text, draftPasteBlocks.toList())
}
