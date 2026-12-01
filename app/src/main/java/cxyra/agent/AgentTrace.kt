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


import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import android.graphics.Color as AndroidColor
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cxyra.agent.ui.Body2Medium
import cxyra.agent.ui.DiffMinus
import cxyra.agent.ui.DiffPlus
import cxyra.agent.ui.IcBot
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcBrain
import cxyra.agent.ui.IcCheckL
import cxyra.agent.ui.IcMaximize
import cxyra.agent.ui.IcCode
import cxyra.agent.ui.IcCheckCheck
import cxyra.agent.ui.IcCopy
import cxyra.agent.ui.IcChevronDownL
import cxyra.agent.ui.IcExternalLink
import cxyra.agent.ui.IcFileDiff
import cxyra.agent.ui.IcFilePen
import cxyra.agent.ui.IcFilePlus
import cxyra.agent.ui.IcFileText
import cxyra.agent.ui.IcFolderSearch
import cxyra.agent.ui.IcGlobe2
import cxyra.agent.ui.IcImage
import cxyra.agent.ui.IcListChecks
import cxyra.agent.ui.IcMessageQuestion
import cxyra.agent.ui.IcArrowUp
import cxyra.agent.ui.IcChevronRight
import cxyra.agent.ui.IcPenLine
import cxyra.agent.ui.IcXL
import kotlinx.coroutines.launch
import cxyra.agent.ui.IcPlug2
import cxyra.agent.ui.IcSearchL
import cxyra.agent.ui.IcShieldCheck
import cxyra.agent.ui.IcTerminal2
import cxyra.agent.ui.IcWrench
import cxyra.agent.ui.MonoFamily
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

/* ══════════════════════════ model ══════════════════════════ */

enum class ToolKind { Thought, Say, Exec, Read, Write, Edit, Patch, Search, Glob, Fetch, Todo, Mcp, Agent, Image, Ask, Branch, Browse, SubAgent, Preview }

enum class RowType { Add, Del, Ctx, Hunk }

data class DiffRow(val old: Int?, val cur: Int?, val type: RowType, val text: String)

/** One page of the ask panel: a question plus its preset options ("radio" | "check"). */
data class AskStep(val question: String, val options: List<String>, val type: String = "radio")

data class TraceNode(
    val kind: ToolKind,
    val label: String,
    val seconds: Int = 0,
    val detail: String? = null,
    val file: String? = null,
    val command: String? = null,
    val output: String? = null,
    val exitCode: Int = 0,
    val durationMs: Int? = null,
    val add: Int? = null,
    val del: Int? = null,
    val diff: List<DiffRow> = emptyList(),
    val code: String? = null,
    val lineStart: Int = 1,
    val sentences: List<String> = emptyList(),
    val running: Boolean = false,
    val todos: List<Pair<String, Boolean>> = emptyList(),
    val approval: String? = null,
    val sources: List<Pair<String, String>> = emptyList(),
    val imagePrompt: String? = null,
    val question: String? = null,
    val options: List<String> = emptyList(),
    val optionDetails: List<String> = emptyList(),
    val scores: List<Int> = emptyList(),
    val steps: List<AskStep> = emptyList(),
    val url: String? = null,
    val actions: List<Pair<String, String>> = emptyList(),
    val deliverable: String? = null,
    val agentTask: String? = null,
    val agentResult: String? = null,
    val children: List<AgentChild> = emptyList(),
    val previewLang: String? = null,
    val previewDesignH: Int = 375,
    val previewCode: String = "",
    val previewHtml: String = "",
    val imagePath: String? = null,
    val imageMeta: String? = null,
)

data class AgentChild(
    val name: String,
    val desc: String,
    val tools: Int,
    val seconds: Int,
)

/* ══════════════════════════ geometry ══════════════════════════ */

private val ROW_H = 32.dp
private val GUTTER = 48.dp
private val ICON_LEFT = 32.dp
private val ICON_SIZE = 16.dp
private val TEXT_GAP = 8.dp
private val HEADER_H = 26.dp
private val TRUNK_X = 12.5f
private val BEND_R = 6f
private val BRANCH_END = 28f
private const val OUTPUT_LINE_H = 18f

private val FoldEase = androidx.compose.animation.core.CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
private val FoldExpand = tween<androidx.compose.ui.unit.IntSize>(140, easing = FoldEase)
private val FoldAlpha = tween<Float>(140, easing = FoldEase)

@Composable
fun iconFor(node: TraceNode): ImageVector = when (node.kind) {
    ToolKind.Say -> IcBrain
    ToolKind.Thought -> IcBrain
    ToolKind.Exec -> IcTerminal2
    ToolKind.Read -> IcFileText
    ToolKind.Write -> IcFilePlus
    ToolKind.Edit -> IcFilePen
    ToolKind.Patch -> IcFileDiff
    ToolKind.Search -> IcSearchL
    ToolKind.Glob -> IcFolderSearch
    ToolKind.Fetch -> IcGlobe2
    ToolKind.Todo -> IcListChecks
    ToolKind.Mcp -> IcPlug2
    ToolKind.Agent -> IcBot
    ToolKind.Image -> IcImage
    ToolKind.Ask, ToolKind.Branch -> IcMessageQuestion
    ToolKind.Browse -> IcGlobe2
    ToolKind.Preview -> IcCode
    ToolKind.SubAgent -> IcBot
}

/* ══════════════════════════ group ══════════════════════════ */

@Composable
fun AgentTrace(
    nodes: List<TraceNode>,
    revealed: Int,
    working: Boolean,
    seconds: Int = 0,
    expanded: Boolean = working,
    onToggle: () -> Unit = {},
    imageDone: Boolean = false,
    answers: Map<Int, String> = emptyMap(),
    rowOpen: Map<Int, Boolean> = emptyMap(),
    progress: Map<Int, Int> = emptyMap(),
    onBrowseExpand: (String) -> Unit = {},
    onRowToggle: (Int, Boolean) -> Unit = { _, _ -> },
    onChoose: (Int, String) -> Unit = { _, _ -> },
    onInteract: () -> Unit = {},
    modifier: Modifier = Modifier,
    /**
     * 插话气泡：key = 插话发生时已经产生的节点数量，value = 该位置的插话文本。
     * 渲染到对应节点之前，插话就出现在过程里它真实发生的位置；
     * 原来只能挂在回合顶部，看起来像「刚开口就被顶到最上面」。
     */
    steerBubbles: Map<Int, List<String>> = emptyMap(),
    /** 单条插话气泡的渲染插槽（气泡样式由调用方提供）。 */
    steerBubble: @Composable (String) -> Unit = {},
) {
    val p = Tok
    val open = expanded

    Column(modifier.fillMaxWidth()) {
        /* header */
        Row(
            Modifier
                .fillMaxWidth()
                .height(HEADER_H)
                .clickable { onToggle() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(22.dp).height(18.dp), contentAlignment = Alignment.CenterStart) {
                Box(
                    Modifier
                        .offset(x = 5.dp)
                        .graphicsLayer { rotationZ = if (open) 0f else -90f }
                ) {
                    Icon(IcChevronDownL, 14.dp, p.textTertiary)
                }
            }
            TraceTitle(
                text = summary(nodes, revealed, working),
                working = working
            )
        }

        AnimatedVisibility(
            visible = open,
            enter = expandVertically(FoldExpand) + fadeIn(FoldAlpha),
            exit = shrinkVertically(FoldExpand) + fadeOut(FoldAlpha)
        ) {
            val shown = nodes.take(revealed)
            val lastBrowser = shown.indexOfLast {
                it.kind == ToolKind.Fetch && it.label == "浏览器" && it.url != null
            }
            Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                shown.forEachIndexed { index, node ->
                    /* 该位置之前到达的插话：先画气泡，再画节点，位置即真实发生点 */
                    steerBubbles[index]?.forEach { txt -> steerBubble(txt) }
                    if (node.kind == ToolKind.Say) {
                        SayRow(node, first = index == 0, last = index == revealed - 1)
                    } else if (node.kind == ToolKind.Thought) {
                        ThoughtRow(
                            node = node,
                            first = index == 0,
                            last = index == revealed - 1,
                            seconds = if (node.seconds > 0) node.seconds else seconds,
                            working = working && node.seconds == 0,
                        )
                    } else {
                        // 浏览器动作行保留（网站与操作步骤可见），但不再展开内置浏览器预览面板；
                        // 细节统一由「爬虫进度」面板实时展示。
                        val isBrowser = node.kind == ToolKind.Fetch && node.label == "浏览器" && node.url != null
                        val collapsed = isBrowser
                        val rendered = if (collapsed) {
                            node.copy(actions = emptyList(), previewHtml = "", previewCode = "", output = null)
                        } else {
                            node
                        }
                        ToolRow(
                            node = rendered,
                            first = index == 0,
                            last = index == revealed - 1,
                            index = index,
                            imageDone = imageDone,
                            answer = answers[index],
                            answers = answers,
                            rowOpen = if (collapsed) emptyMap() else rowOpen,
                            progress = progress[index],
                            onExpand = onBrowseExpand,
                            onRowToggle = onRowToggle,
                            onChoose = onChoose,
                            onInteract = onInteract,
                            nodeIndex = index,
                        )
                    }
                }
                /* 发生在最后一个节点之后的插话：补在过程末尾，不能丢 */
                steerBubbles.filterKeys { it >= shown.size }.toSortedMap()
                    .values.forEach { list -> list.forEach { txt -> steerBubble(txt) } }
            }
        }

        /*
         * 折叠状态下也必须能看到插话。
         *
         * 上面那个按锚点渲染的块在 AnimatedVisibility 里，过程一收起来就整块不画，
         * 用户插的提问会凭空消失 —— 那是用户自己说的话，不能因为过程折叠就不显示。
         * 所以折叠时按锚点顺序平铺在头部下方。
         */
        if (!open) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                steerBubbles.toSortedMap().values
                    .forEach { list -> list.forEach { txt -> steerBubble(txt) } }
            }
        }
    }
}

private fun summary(nodes: List<TraceNode>, revealed: Int, working: Boolean): String {
    val shown = nodes.take(revealed)
    var commands = 0
    var reads = 0
    var searches = 0
    val edited = mutableListOf<String>()
    var failed = 0
    shown.forEach { n ->
        if (n.exitCode > 0) failed++
        when (n.kind) {
            ToolKind.Exec -> commands++
            ToolKind.Read -> reads++
            ToolKind.Search, ToolKind.Glob -> searches++
            ToolKind.Write, ToolKind.Edit, ToolKind.Patch -> n.file?.let { if (!edited.contains(it)) edited.add(it) }
            else -> {}
        }
    }
    val parts = mutableListOf<String>()
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    if (commands > 0) parts += if (en) "Ran $commands commands" else "运行了 $commands 个命令"
    if (edited.isNotEmpty()) parts += if (en) "Edited ${edited.size} files" else "编辑了 ${edited.size} 个文件"
    if (reads > 0) parts += if (en) "Read $reads files" else "读取了 $reads 个文件"
    if (searches > 0) parts += if (en) "Searched $searches times" else "搜索了 $searches 次"
    if (failed > 0) parts += if (en) "$failed failed" else "$failed 个失败"
    if (parts.isEmpty()) {
        return when {
            working && shown.lastOrNull()?.kind == ToolKind.Thought -> appText("思考中…")
            working -> appText("处理中…")
            shown.any { it.kind == ToolKind.Thought } -> appText("已思考完毕")
            else -> appText("已完成")
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun TraceTitle(text: String, working: Boolean) {
    val p = Tok
    if (!working) {
        Text(text, style = txt(12f, 18f), color = p.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
        label = "x"
    )
    val brush = Brush.linearGradient(
        0f to p.textSecondary,
        0.42f to p.textSecondary,
        0.5f to p.textPrimary,
        0.58f to p.textSecondary,
        1f to p.textSecondary,
        start = Offset(-600f + x * 1200f, 0f),
        end = Offset(x * 1200f, 0f)
    )
    Text(
        text,
        style = txt(12f, 18f, FontWeight.Medium).copy(brush = brush),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/* ══════════════════════════ rail ══════════════════════════ */

@Composable
private fun Rail(hasPredecessor: Boolean, continues: Boolean, failed: Boolean) {
    val p = Tok
    val color = if (failed) Color(0xFFFDA4AF) else p.iconQuaternary
    Canvas(Modifier.width(28.dp).height(ROW_H)) {
        val trunk = TRUNK_X.dp.toPx()
        val rowH = ROW_H.toPx()
        val branchY = rowH / 2f
        val bend = BEND_R.dp.toPx()
        val bendY = branchY - bend
        val end = BRANCH_END.dp.toPx()
        val stroke = 1.dp.toPx()
        val startY = if (hasPredecessor) 0f else -10.dp.toPx()

        drawLine(color, Offset(trunk, startY), Offset(trunk, bendY), stroke)
        val path = Path().apply {
            moveTo(trunk, bendY)
            quadraticBezierTo(trunk, branchY, trunk + bend, branchY)
            lineTo(end, branchY)
        }
        drawPath(path, color, style = Stroke(stroke))
        if (continues) {
            drawLine(color, Offset(trunk, bendY), Offset(trunk, rowH), stroke)
        }
    }
}

/* ══════════════════════════ rows ══════════════════════════ */

@Composable
private fun ToolRow(
    node: TraceNode,
    first: Boolean,
    last: Boolean,
    index: Int,
    imageDone: Boolean = false,
    answer: String? = null,
    answers: Map<Int, String> = emptyMap(),
    rowOpen: Map<Int, Boolean> = emptyMap(),
    progress: Int? = null,
    onExpand: (String) -> Unit = {},
    onRowToggle: (Int, Boolean) -> Unit = { _, _ -> },
    onChoose: (Int, String) -> Unit = { _, _ -> },
    onInteract: () -> Unit = {},
    nodeIndex: Int = 0,
) {
    val p = Tok
    val defaultOpen = if (node.approval != null || node.imagePrompt != null ||
        node.imagePath != null ||
        node.question != null || node.steps.isNotEmpty() ||
        node.agentTask != null || node.previewLang != null ||
        (node.running && node.url != null)
    ) 1 else 0
    /*
     * 历史轮次返回屏幕时会被 LazyColumn 销毁重建。若仍从外部 rowOpen 读取，
     * 用户刚展开的命令会在列表滚出再滚回时被强制关回。这里以本次组合的
     * 本地状态为准，同时把外部状态当作初始值；后续展开不再被过期的外部值覆盖。
     *
     * ═══ 键里必须带上 question / label / approval / steps ═══
     *
     * 踩过的坑（用户报「计划模式执行任务时看不到计划卡」）：
     *
     * executeTools 先建一个**占位节点**交给 submit_plan 复用（pendingNodeIdx），
     * 占位时 question=null、label=工具名 → defaultOpen=0；
     * 随后 submitPlan 用 ui.onUpdate 原地把它覆盖成真正的计划节点
     * （label="执行计划"、question=标题、options=步骤）→ 按新值 defaultOpen 应为 1。
     *
     * 但原来键只有 (nodeIndex, node.command, node.output)，而计划节点的
     * command 和 output 都是 null，与占位节点**完全一致** —— 键没变，
     * remember 不重新求值，openLocal 就卡在占位时的 0。
     * 于是计划卡明明建好了，却一直折叠在那条行里：用户看不到步骤、
     * 改不了内容、点不到批准/拒绝，以为「计划模式没反应」。
     *
     * 把这些决定 defaultOpen 的字段都放进键里：节点从占位变成真计划时
     * 键值发生变化，remember 重新求值，卡片立刻展开。
     */
    var openLocal by remember(
        nodeIndex, node.command, node.output,
        node.question, node.label, node.approval, node.steps,
    ) {
        mutableIntStateOf(
            if (rowOpen.containsKey(nodeIndex)) {
                if (rowOpen[nodeIndex] == true) 1 else 0
            } else defaultOpen
        )
    }
    val open = openLocal
    /*
     * 展开时把新露出来的内容「顶进可视区」。
     *
     * 之前只靠给列表加底部 padding，它只保证「不钻到输入框底下」，
     * 但内容是从下往上长的：贴底那一行一点开，多出来的几十上百 dp 直接
     * 长出视口下沿之外，用户看到的就是「点了展开，内容被聊天框挡住一半」。
     * 这里在展开动画结束后请求一次 bringIntoView，由 LazyColumn 顺手
     * 补上刚好够用的位移，不多滚也不少滚。
     */
    val bir = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.runtime.LaunchedEffect(open) {
        if (open == 1) {
            kotlinx.coroutines.delay(220)   // 等 FoldExpand 动画铺开，否则量到的是旧高度
            runCatching { bir.bringIntoView() }
        }
    }
    val hasBody = node.output != null || node.diff.isNotEmpty() || node.code != null ||
        node.command != null || node.approval != null ||
        node.sources.isNotEmpty() || node.imagePrompt != null ||
        node.imagePath != null ||
        node.question != null || node.steps.isNotEmpty() ||
        node.url != null || node.agentTask != null || node.previewLang != null
    /* 出场动画：淡入 + 上滑 + 轻微缩放（Animatable 真过渡，不再瞬跳） */
    val appear = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        /*
         * 交错延迟必须**封顶**，不能按序号线性增长。
         *
         * 踩过的坑：原来是 delay(60 + 45 * index)。它的本意是让一批同时出现的
         * 节点依次浮现，好看；但一轮任务里节点是一路追加的，index 会越加越大——
         * 第 10 个节点光等待就 510ms，再加上 380ms 动画，接近 1 秒才可见。
         * 用户看到的现象就是「a 和 c 都出来了，b 隔了好久才冒出来」，
         * 而且越到后面的步骤越拖 —— 明明工具早就执行完了，界面还在排队淡入。
         *
         * 现在只给前 3 个节点做轻微交错（最多 150ms），之后立刻显示。
         * 视觉上的「依次浮现」只在同屏批量出现时才需要，长任务的后续节点
         * 要的是**即时可见**，不能让动画本身变成延迟。
         */
        val stagger = (45L * index).coerceAtMost(150L)
        kotlinx.coroutines.delay(40L + stagger)
        appear.animateTo(
            1f,
            androidx.compose.animation.core.tween(380, easing = cxyra.agent.ui.Ease.Out)
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val v = appear.value
                alpha = v
                translationY = (1f - v) * 14f
                val s = 0.97f + 0.03f * v
                scaleX = s
                scaleY = s
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.5f)
            }
    ) {
        Box(Modifier.fillMaxWidth().height(ROW_H)) {
            Rail(hasPredecessor = !first, continues = !last || open == 1, failed = node.exitCode > 0)
            Box(
                Modifier
                    .offset(x = ICON_LEFT, y = 8.dp)
                    .size(ICON_SIZE),
                contentAlignment = Alignment.Center
            ) {
                if (node.running) {
                    SpinnerNode()
                } else {
                    Icon(iconFor(node), 16.dp, if (node.exitCode > 0) Color(0xFFE7000B) else p.iconSecondary)
                }
            }
            Row(
                Modifier
                    .padding(start = GUTTER + TEXT_GAP, end = 2.dp)
                    .height(ROW_H)
                    .fillMaxWidth()
                    /* 点标题只切换详情；拖动从 clickable 的手势竞争中被释放，
                     * 不再出现「稍微滑动后整行吃掉点击」或粘滞感。 */
                    .clickable(enabled = hasBody) {
                        val next = if (open == 1) 0 else 1
                        openLocal = next
                        onRowToggle(nodeIndex, next == 1)
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    node.label,
                    style = txt(12f, 18f, FontWeight.Medium),
                    color = if (node.exitCode > 0) Color(0xFFE7000B) else p.textSecondary,
                    maxLines = 1
                )
                when {
                    node.file != null -> FileBadge(node.file)
                    node.command != null -> CommandPill(node.command)
                    node.detail != null -> Text(
                        node.detail,
                        style = txt(12f, 18f),
                        color = p.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(0.55f)
                    )
                }
                if (node.add != null || node.del != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if ((node.add ?: 0) > 0) Text("+${node.add}", style = mono(11f), color = DiffPlus)
                        if ((node.del ?: 0) > 0) Text("−${node.del}", style = mono(11f), color = DiffMinus)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = open == 1,
            enter = expandVertically(FoldExpand) + fadeIn(FoldAlpha),
            exit = shrinkVertically(FoldExpand) + fadeOut(FoldAlpha)
        ) {
            val wideCard = node.steps.isNotEmpty() || node.approval != null ||
                node.imagePrompt != null || node.imagePath != null
            Column(
                Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(bir)
                    .padding(start = 6.dp, end = 2.dp, bottom = 4.dp)
            ) {
                when {
                    node.imagePath != null -> ScreenshotCard(
                        path = node.imagePath,
                        meta = node.imageMeta ?: "",
                        caption = node.detail ?: "",
                    )
                    node.previewLang != null -> PreviewCard(
                    title = node.file ?: "preview",
                    lang = node.previewLang,
                    code = node.previewCode,
                    html = node.previewHtml,
                    typed = progress ?: node.previewCode.length
                )
                // 浏览器步骤行只保留“打开/读取 · 域名”这一行文字，
                // 不再渲染可展开的浏览器卡片与页面预览。
                node.url != null -> Unit
                    node.agentTask != null -> SubAgentCard(node)
                    node.steps.isNotEmpty() -> AskWizard(
                        steps = node.steps,
                        answers = answers,
                        base = 1000 + nodeIndex * 10,
                        submitted = answer != null,
                        onClose = { onChoose(nodeIndex, "已跳过") },
                        onAnswer = { step, value -> onChoose(1000 + nodeIndex * 10 + step, value) },
                        onFinished = { ans -> onChoose(nodeIndex, ans ?: "已确认") },
                        onRestart = { onChoose(nodeIndex, "__clear__") },
                        onInteract = onInteract
                    )
                    node.label == "执行计划" -> PlanCard(
                        title = node.question ?: "执行计划",
                        steps = node.options,
                        decided = answer,
                        onDecide = { onChoose(nodeIndex, it) }
                    )
                    node.question != null && node.kind == ToolKind.Branch -> ChoicePanel(
                        question = node.question,
                        options = node.options,
                        details = node.optionDetails,
                        scores = node.scores,
                        chosen = answer,
                        header = "考虑 ${node.options.size} 条路径",
                        accent = Color(0xFF0284C7)
                    ) { v -> onChoose(nodeIndex, v) }
                    node.question != null -> AskCard(
                        node.question, node.options, answer
                    ) { v -> onChoose(nodeIndex, v) }
                    node.imagePrompt != null -> ImageGenCard(prompt = node.imagePrompt, done = imageDone)
                    node.approval != null -> ApprovalPanel(
                        question = node.approval,
                        options = emptyList(),
                        details = emptyList(),
                        scores = emptyList(),
                        chosen = answer
                    ) { v -> onChoose(nodeIndex, v) }
                    node.todos.isNotEmpty() -> OutputLines(listOf("待办清单已更新（见下方进度卡）"))
                    node.command != null -> TerminalBlock(node)
                    node.diff.isNotEmpty() -> DiffBlock(node)
                    node.code != null -> CodeExcerpt(node.code, node.lineStart)
                    node.output != null -> OutputLines(node.output.split("\n"))
                    node.sources.isNotEmpty() -> SourcesRow(node.sources)
                }
            }
        }
    }
}

@Composable
private fun SpinnerNode() {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "a"
    )
    Canvas(Modifier.size(14.dp)) {
        drawArc(
            color = Color(0x4D737373),
            startAngle = 0f, sweepAngle = 360f, useCenter = false,
            style = Stroke(1.5.dp.toPx())
        )
        drawArc(
            color = Color(0xB30A0A0A),
            startAngle = angle, sweepAngle = 90f, useCenter = false,
            style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun FileBadge(name: String) {
    val p = Tok
    Row(
        Modifier
            .height(22.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(p.bgSecondary)
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)).background(p.bgPrimary),
            contentAlignment = Alignment.Center
        ) {
            Icon(IcFileText, 14.dp, p.iconSecondary)
        }
        Text(name, style = txt(12f, 16f), color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CommandPill(command: String) {
    val p = Tok
    Box(
        Modifier
            .height(22.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(p.bgSecondary)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            command.replace(Regex("\\s+"), " ").trim(),
            style = mono(11.5f),
            color = p.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/* ══════════════════════════ bodies ══════════════════════════ */

@Composable
private fun BlockFrame(content: @Composable () -> Unit) {
    val p = Tok
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(p.bgPrimary)
            .border(1.dp, p.border, RoundedCornerShape(8.dp))
    ) { content() }
}

@Composable
private fun TerminalBlock(node: TraceNode) {
    val p = Tok
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember(node.command, node.output) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1500)
            copied = false
        }
    }
    BlockFrame {
        Row(
            Modifier
                .fillMaxWidth()
                .background(p.bgSecondary.copy(alpha = 0.4f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(IcTerminal2, 14.dp, p.iconSecondary)
            /* 命令本身也可能很长：单行横向滚动，而不是被省略号截掉 */
            Text(
                node.command ?: "",
                style = txt(12f, 16f),
                color = p.textPrimary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
            )
            node.durationMs?.let {
                Text("${it}ms", style = mono(11f), color = p.textSecondary)
            }
            /* 一键复制整条命令 + 全部输出 */
            CopyChip(copied) {
                val all = buildString {
                    node.command?.let { append("$ ").append(it).append('\n') }
                    node.output?.let { append(it) }
                }
                clipboard.setText(AnnotatedString(all))
                copied = true
            }
            ExitBadge(node.exitCode, node.running)
        }
        node.output?.let { out ->
            OutputPane(out, maxLines = 24)
        }
    }
}

/**
 * 输出面板：能上下滚、也能左右滚，长行不再被省略号砍掉，文字可以长按选中复制。
 *
 * 以前这里是若干条 `Text(maxLines = 1)`，超宽的行直接被截断、而且整块不可滚动，
 * 结果既看不到完整输出，也没法把内容复制出去。
 */
@Composable
private fun OutputPane(text: String, maxLines: Int = 24) {
    val p = Tok
    val v = rememberScrollState()
    val h = rememberScrollState()
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(max = (OUTPUT_LINE_H * maxLines).dp)
            .verticalScroll(v)
            .holdNestedScroll(v)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        SelectionContainer {
            androidx.compose.foundation.layout.Column(
                Modifier.horizontalScroll(h)
            ) {
                val lines = text.split("\n").dropLastWhile { it.isBlank() }
                lines.forEach { line ->
                    Text(
                        if (line.isEmpty()) " " else line,
                        style = mono(12f),
                        color = p.textSecondary,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 小号复制按钮：点一下复制，成功后在图标位置短暂显示勾。 */
@Composable
private fun CopyChip(copied: Boolean, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .height(20.dp)
            .clip(RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (copied) IcCheckL else IcCopy,
            12.dp,
            if (copied) Color(0xFF059669) else p.iconSecondary
        )
    }
}

@Composable
private fun ExitBadge(code: Int, running: Boolean) {
    val ok = code == 0
    val bg = if (running) Color(0x14737373) else if (ok) Color(0x1A10B981) else Color(0x1AE11D48)
    val fg = if (running) Color(0xFF737373) else if (ok) Color(0xFF059669) else Color(0xFFE11D48)
    Box(
        Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            if (running) "running" else "exit $code",
            style = mono(10.5f, FontWeight.Medium),
            color = fg
        )
    }
}

@Composable
private fun DiffBlock(node: TraceNode) {
    val p = Tok
    val added = node.diff.count { it.type == RowType.Add }
    val removed = node.diff.count { it.type == RowType.Del }
    BlockFrame {
        Row(
            Modifier
                .fillMaxWidth()
                .background(p.bgSecondary.copy(alpha = 0.4f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                node.file ?: "patch",
                style = txt(12f, 16f),
                color = p.textPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            if (added > 0) Text("+$added", style = mono(11f, FontWeight.SemiBold), color = DiffPlus)
            if (removed > 0) Text("−$removed", style = mono(11f, FontWeight.SemiBold), color = DiffMinus)
        }
        /* diff 面板同样：上下可滚、左右可滚，长行完整可见且能长按选中复制 */
        val dv = rememberScrollState()
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .verticalScroll(dv)
                .holdNestedScroll(dv)
                .padding(vertical = 4.dp)
        ) {
            SelectionContainer {
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    node.diff.forEach { row ->
                        val bg = when (row.type) {
                            RowType.Add -> Color(0x1410B981)
                            RowType.Del -> Color(0x14E11D48)
                            else -> Color.Transparent
                        }
                        Row(
                            Modifier
                                .background(bg)
                                .height(OUTPUT_LINE_H.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                row.old?.toString() ?: "",
                                style = mono(10.5f),
                                color = if (row.type == RowType.Del) Color(0xFFE11D48) else p.textTertiary,
                                maxLines = 1,
                                modifier = Modifier.width(34.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End
                            )
                            Text(
                                row.cur?.toString() ?: "",
                                style = mono(10.5f),
                                color = if (row.type == RowType.Add) Color(0xFF059669) else p.textTertiary,
                                maxLines = 1,
                                modifier = Modifier.width(34.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End
                            )
                            Text(
                                if (row.type == RowType.Add) "+" else if (row.type == RowType.Del) "−" else "",
                                style = mono(11f, FontWeight.Bold),
                                color = if (row.type == RowType.Add) Color(0xFF059669) else Color(0xFFE11D48),
                                maxLines = 1,
                                modifier = Modifier.width(20.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Text(
                                row.text,
                                style = mono(11.5f),
                                color = if (row.type == RowType.Ctx) p.textSecondary else p.textPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(end = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeExcerpt(code: String, lineStart: Int) {
    val p = Tok
    BlockFrame {
        val v = rememberScrollState()
        Box(
            Modifier
                .heightIn(max = 320.dp)
                .verticalScroll(v)
                .holdNestedScroll(v)
                .padding(vertical = 4.dp)
        ) {
            /* 代码同样支持左右滚动 + 长按选中复制，超长行不再被切断 */
            SelectionContainer {
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    code.trimEnd('\n').split("\n").forEachIndexed { i, line ->
                        Row(verticalAlignment = Alignment.Top) {
                            Text(
                                (lineStart + i).toString(),
                                style = mono(10.5f),
                                color = p.textTertiary.copy(alpha = 0.6f),
                                maxLines = 1,
                                modifier = Modifier.width(44.dp).padding(end = 10.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End
                            )
                            Text(
                                highlight(line),
                                style = mono(12f),
                                color = p.textPrimary,
                                softWrap = false,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OutputLines(lines: List<String>) {
    /* 与命令输出同样支持双向滚动 + 长按选中复制 */
    OutputPane(lines.joinToString("\n"), maxLines = 24)
}



/* ══════════════════════════ branching panel ══════════════════════════ */

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChoicePanel(
    question: String,
    options: List<String>,
    details: List<String>,
    scores: List<Int>,
    chosen: String?,
    header: String,
    accent: Color,
    onChoose: (String) -> Unit,
) {
    val p = Tok
    val pager = androidx.compose.foundation.pager.rememberPagerState { options.size }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    BlockFrame {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(IcMessageQuestion, 14.dp, accent)
                    Text(
                        chosen?.let { "已选择：$it" } ?: header,
                        style = txt(12.5f, 18f, FontWeight.Medium),
                        color = p.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text("左右滑动", style = txt(10.5f, 14f), color = p.textTertiary)
            }

            Text(question, style = txt(13f, 19f), color = p.textSecondary)

            androidx.compose.foundation.pager.HorizontalPager(
                state = pager,
                pageSpacing = 10.dp,
                modifier = Modifier.fillMaxWidth().height(132.dp)
            ) { page ->
                val title = options[page]
                val detail = details.getOrNull(page) ?: ""
                val score = scores.getOrNull(page) ?: 0
                val selected = title == chosen
                val dim = chosen != null && !selected
                Column(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) p.bgSecondary else p.bgPrimary)
                        .border(
                            1.dp,
                            if (selected) Accent500.copy(alpha = 0.55f) else p.border,
                            RoundedCornerShape(12.dp)
                        )
                        .clickable(enabled = chosen == null) { onChoose(title) }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (selected) Accent500 else p.bgSecondary),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                ('A' + page).toString(),
                                style = txt(10f, 12f, FontWeight.Medium, mono = true),
                                color = if (selected) Color.White else p.textTertiary
                            )
                        }
                        Box(Modifier.weight(1f))
                        if (selected) Icon(IcCheckL, 14.dp, Accent500)
                    }
                    Text(
                        title,
                        style = txt(13.5f, 19f, FontWeight.Medium),
                        color = if (dim) p.textTertiary else p.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        detail,
                        style = txt(11.5f, 16f),
                        color = if (dim) p.textTertiary.copy(alpha = 0.7f) else p.textSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (scores.isNotEmpty()) {
                        Box(Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(p.bgTertiary)
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(scores.getOrNull(page)?.div(100f) ?: 0f)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Accent500.copy(alpha = if (dim) 0.4f else 1f))
                                )
                            }
                            Text("$score", style = txt(10.5f, 14f, FontWeight.Medium, mono = true), color = p.textTertiary)
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.indices.forEach { i ->
                    val active = i == pager.currentPage
                    Box(
                        Modifier
                            .padding(horizontal = 3.dp)
                            .size(if (active) 6.dp else 4.dp)
                            .clip(CircleShape)
                            .background(if (active) Accent500 else p.bgQuaternary)
                            .clickable {
                                scope.launch { pager.animateScrollToPage(i) }
                            }
                    )
                }
            }
        }
    }
}



/* ══════════════════════════ AI tool approval (Kokonut UI, 1:1) ══════════ */

@Composable
private fun ApprovalPanel(
    question: String,
    options: List<String>,
    details: List<String>,
    scores: List<Int>,
    chosen: String?,
    onChoose: (String) -> Unit,
) {
    val p = Tok

    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(p.bgSecondary)
            .padding(6.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(p.bgPrimary)
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            /* title row: icon + Run a command + bash tag */
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(p.bgSecondary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(IcTerminal2, 14.dp, p.iconPrimary)
                }
                Text("Run a command", style = txt(14f, 20f, FontWeight.Medium), color = p.textPrimary)
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.bgSecondary)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("bash", style = txt(10.5f, 13f, FontWeight.Medium, mono = true), color = p.textSecondary)
                }
            }

            /* command block */
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.bgSecondary)
                    .padding(horizontal = 10.dp, vertical = 9.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("$", style = txt(12.5f, 18f, mono = true), color = p.textTertiary)
                    Text(
                        "pnpm build",
                        style = txt(12.5f, 18f, mono = true),
                        color = p.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            /* description */
            Text(question, style = txt(12.5f, 19f), color = p.textSecondary)

            /* footer */
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                var skip by remember { androidx.compose.runtime.mutableStateOf(false) }
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (skip) p.textPrimary else Color.Transparent)
                        .border(1.5.dp, if (skip) p.textPrimary else p.bgQuaternary, RoundedCornerShape(4.dp))
                        .clickable { skip = !skip },
                    contentAlignment = Alignment.Center
                ) {
                    if (skip) Icon(IcCheckL, 9.dp, Color.White)
                }
                Text(
                    "不再询问 bash",
                    style = txt(11.5f, 16f),
                    color = p.textSecondary,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )

                if (chosen == null) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .clickable { onChoose("Deny") }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text("Deny", style = txt(12.5f, 18f, FontWeight.Medium), color = p.textSecondary)
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0xFF0A0A0A))
                            .clickable { onChoose("Allow") }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text("Allow", style = txt(12.5f, 18f, FontWeight.Medium), color = Color.White)
                    }
                } else {
                    Text(
                        if (chosen == "Allow") "已允许" else "已拒绝",
                        style = txt(12f, 18f, FontWeight.Medium),
                        color = if (chosen == "Allow") Accent500 else Color(0xFFE7000B)
                    )
                }
            }
        }
    }
}

/* ══════════════════════════ approval card (theshanelevine, 1:1) ═══════ */

/**
 * theshanelevine approval-card 1:1 移植：
 * 多页提问（radio / check），自定义输入，480ms 自动进入下一题，
 * 圆点导航（当前 9dp 粗描边 / 已过实心 / 未到细描边），
 * 末页发送 → 绿色对勾 pop-in + "回答已发送" + 重新开始；
 * 右上 X 关闭卡片 → 折叠成 "打开提问" 药丸。
 */
@Composable
private fun AskWizard(
    steps: List<AskStep>,
    answers: Map<Int, String>,
    base: Int,
    submitted: Boolean = false,
    onAnswer: (step: Int, value: String) -> Unit,
    onFinished: (String?) -> Unit,
    onClose: () -> Unit = {},
    onRestart: () -> Unit = {},
    onInteract: () -> Unit = {},
) {
    val p = Tok
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var page by remember { mutableIntStateOf(0) }
    val picked = remember { androidx.compose.runtime.mutableStateMapOf<Int, Set<Int>>() }
    val custom = remember { androidx.compose.runtime.mutableStateMapOf<Int, String>() }
    var visible by remember { mutableStateOf(true) }

    /* 暗色主题适配：全部走主题 token */
    val ink = p.textPrimary
    val ink2 = p.textSecondary
    val ink3 = p.textTertiary
    val lineStrong = p.bgQuaternary
    val fieldBg = p.bgTertiary
    val green = Color(0xFF16A34A)

    fun syncAnswer(pg: Int) {
        val sel = (picked[pg] ?: emptySet()).sorted()
        val text = if (sel.isEmpty()) (custom[pg] ?: "")
        else sel.map { steps[pg].options[it] }.joinToString("、")
        onAnswer(pg, text)
    }

    fun submit() {
        steps.indices.forEach { syncAnswer(it) }
        val summary = steps.indices.mapNotNull { pg ->
            val sel = (picked[pg] ?: emptySet()).sorted()
            if (sel.isEmpty()) custom[pg]?.takeIf { it.isNotBlank() }
            else sel.map { steps[pg].options[it] }.joinToString("、")
        }.joinToString("；")
        onFinished(summary.ifBlank { null })
    }

    fun toggle(i: Int) {
        val step = steps[page]
        val sel = picked[page] ?: emptySet()
        if (step.type == "radio") {
            /* 单选：选中后清空自定义输入，480ms 后自动进入下一题。
               最后一题不自动提交——必须由用户点发送按钮，引擎才会继续。 */
            picked[page] = setOf(i)
            custom.remove(page)
            syncAnswer(page)
            onInteract()
            scope.launch {
                kotlinx.coroutines.delay(480)
                if (page < steps.lastIndex) { page = page + 1; onInteract() }
            }
        } else {
            picked[page] = if (i in sel) sel - i else sel + i
            syncAnswer(page)
            onInteract()
        }
    }

    /* 折叠态：官方 "Open approval" 药丸 */
    if (!visible) {
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(p.bgPrimary)
                .shadow(
                    8.dp, RoundedCornerShape(8.dp), clip = false,
                    ambientColor = Color(0x14000000), spotColor = Color(0x0F000000)
                )
                .clickable { visible = true; onInteract() }
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(IcMessageQuestion, 13.dp, p.textSecondary)
                Text("打开提问", style = txt(12.5f, 17f, FontWeight.Medium), color = p.textPrimary)
            }
        }
        return
    }

    /* 已提交视图 */
    if (submitted) {
        val pop = remember { androidx.compose.animation.core.Animatable(0f) }
        val up = remember { androidx.compose.animation.core.Animatable(0f) }
        val reveal = androidx.compose.animation.core.CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
        androidx.compose.runtime.LaunchedEffect(Unit) {
            launch { pop.animateTo(1f, tween(300, easing = reveal)) }
            launch { up.animateTo(1f, tween(350, delayMillis = 100, easing = reveal)) }
        }
        Column(
            Modifier.fillMaxWidth().height(148.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.weight(1f))
            Box(
                Modifier
                    .size(24.dp)
                    .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                    .clip(CircleShape)
                    .background(green),
                contentAlignment = Alignment.Center
            ) {
                Icon(IcCheckL, 12.dp, Color.White)
            }
            Text(
                "回答已发送",
                style = txt(13f, 18f, FontWeight.Medium),
                color = ink,
                modifier = Modifier.graphicsLayer {
                    alpha = up.value
                    translationY = (1f - up.value) * 6f
                }
            )
            Text(
                "重新开始",
                style = txt(12f, 16f, FontWeight.Medium),
                color = Accent500,
                modifier = Modifier
                    .graphicsLayer { alpha = up.value }
                    .clickable {
                        page = 0
                        picked.clear()
                        custom.clear()
                        onRestart()
                    }
            )
            Box(Modifier.weight(1f))
        }
        return
    }

    val step = steps[page]
    val sel = picked[page] ?: emptySet()
    val canSend = sel.isNotEmpty() || !(custom[page] ?: "").isBlank()

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(p.bgPrimary)
            .shadow(
                12.dp, RoundedCornerShape(14.dp), clip = false,
                ambientColor = Color(0x14000000), spotColor = Color(0x0F000000)
            )
            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        /* header: question + dismiss */
        Row(verticalAlignment = Alignment.Top) {
            Text(
                step.question,
                style = txt(13f, 18f, FontWeight.Medium),
                color = ink,
                modifier = Modifier.weight(1f)
            )
            Box(
                Modifier
                    .padding(start = 8.dp)
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { visible = false; onInteract() },
                contentAlignment = Alignment.Center
            ) {
                Icon(IcXL, 13.dp, ink3)
            }
        }
        Spacer(Modifier.height(8.dp))

        /* options */
        step.options.forEachIndexed { i, option ->
            val isSel = i in sel
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { toggle(i) }
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(16.dp)
                        .then(
                            if (isSel)
                                Modifier.background(ink, if (step.type == "radio") CircleShape else RoundedCornerShape(5.dp))
                            else
                                Modifier.border(
                                    1.5.dp, lineStrong,
                                    if (step.type == "radio") CircleShape else RoundedCornerShape(5.dp)
                                )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (step.type == "radio") {
                        val dotScale by animateFloatAsState(
                            if (isSel) 1f else 0f, tween(200), label = "radioDot"
                        )
                        Box(
                            Modifier
                                .size(6.dp)
                                .graphicsLayer { scaleX = dotScale; scaleY = dotScale }
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    } else {
                        if (isSel) Icon(IcCheckL, 10.dp, Color.White)
                    }
                }
                Text(
                    option,
                    style = txt(13f, 18f),
                    color = if (isSel) ink else ink2
                )
            }
        }

        /* custom answer row */
        val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { focusRequester.requestFocus() }
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.size(16.dp))
            Box(Modifier.weight(1f)) {
                if ((custom[page] ?: "").isEmpty()) {
                    Text("输入其他答案…", style = txt(13f, 18f), color = ink3, maxLines = 1)
                }
                androidx.compose.foundation.text.BasicTextField(
                    value = custom[page] ?: "",
                    onValueChange = {
                        custom[page] = it
                        if (step.type == "radio") picked.remove(page)
                        syncAnswer(page)
                        onInteract()
                    },
                    singleLine = true,
                    textStyle = txt(13f, 18f).copy(color = ink),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(ink),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }
        }
        Spacer(Modifier.height(6.dp))

        /* footer: prev / dots / next / send — 全部锚定同一条 28dp 中线 */
        Row(
            Modifier.fillMaxWidth().height(28.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavChevron(left = true, enabled = page > 0) { page--; onInteract() }
            Box(Modifier.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    steps.indices.forEach { i ->
                        val active = i == page
                        val passed = i < page
                        Box(
                            Modifier
                                .size(if (active) 9.dp else 7.dp)
                                .clip(CircleShape)
                                .then(
                                    when {
                                        active -> Modifier.border(2.5.dp, ink, CircleShape)
                                        passed -> Modifier.background(ink3, CircleShape)
                                        else -> Modifier.border(1.5.dp, lineStrong, CircleShape)
                                    }
                                )
                                .clickable { if (page != i) { page = i; onInteract() } }
                        )
                    }
                }
            }
            NavChevron(left = false, enabled = page < steps.lastIndex) { page++; onInteract() }
            Box(Modifier.weight(1f))
            Box(
                Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (canSend) p.textPrimary else fieldBg)
                    .clickable(enabled = canSend) {
                        if (page == steps.lastIndex) submit()
                        else { page = page + 1; onInteract() }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(IcArrowUp, 14.dp, if (canSend) p.bgPrimary else ink3)
            }
        }
    }
}

/** 圆点导航两侧的小箭头（用字形饱满的 chevron，s-line 字形太小会显得上下不对称） */
@Composable
private fun NavChevron(left: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(5.dp))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        /* IcChevronDownL：0=朝下，-90=朝右，+90=朝左 */
        Box(Modifier.graphicsLayer { rotationZ = if (left) 90f else -90f }) {
            Icon(IcChevronDownL, 14.dp, if (enabled) Color(0xFF6B6B6B) else Color(0xFFC0C0C0))
        }
    }
}



/* ══════════════════════════ tool: browsing ══════════════════════════ */

@Composable
private fun BrowseCard(url: String, actions: List<Pair<String, String>>, label: String, shown: Int, onExpand: (String) -> Unit = {}) {
    val p = Tok
    val short = url.removePrefix("https://").removePrefix("http://")
    var open by remember { mutableIntStateOf(1) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.bgPrimary)
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        /* header — tap to fold/unfold */
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { open = if (open == 1) 0 else 1 },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (shown < actions.size) SpinnerNode()
            Text(label, style = txt(13f, 18f, FontWeight.SemiBold), color = p.textPrimary)
            Text(
                short,
                style = txt(11.5f, 16f),
                color = p.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text("${actions.size} 步", style = txt(10.5f, 14f, mono = true), color = p.textTertiary)
            Text("7 s", style = txt(10.5f, 14f, mono = true), color = p.textTertiary)

            Box(Modifier.graphicsLayer { rotationZ = if (open == 1) 0f else -90f }) {
                Icon(IcChevronDownL, 13.dp, p.iconTertiary)
            }
        }

        AnimatedVisibility(
            visible = open == 1,
            enter = expandVertically(FoldExpand) + fadeIn(FoldAlpha),
            exit = shrinkVertically(FoldExpand) + fadeOut(FoldAlpha)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                /* actions on the left */
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    actions.take(shown).forEachIndexed { i, pair ->
                        val active = i == shown - 1 && shown < actions.size
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                when (pair.first) {
                                    "打开" -> IcGlobe2
                                    "下滑", "上滑" -> IcChevronDownL
                                    else -> IcPenLine
                                },
                                11.dp,
                                p.iconTertiary
                            )
                            Text(pair.first, style = txt(11.5f, 16f), color = p.textTertiary)
                            Text(
                                pair.second,
                                style = txt(11.5f, 16f),
                                color = p.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (active) SpinnerNode()
                        }
                    }
                }
                /* the live page on the right, whole 1280px design scaled in */
                Box(
                    Modifier
                        .width(170.dp)
                        .height(128.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                        .clickable { onExpand(url) }
                ) {
                    DotField(done = false, modifier = Modifier.fillMaxSize())
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCCFFFFFF))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text("点击打开", style = txt(9.5f, 12f), color = Color(0xFF525252))
                    }
                }
            }
        }
    }
}


/* ── the live site: real WebView, desktop layout scaled to fit on first paint ── */

private const val VIEWPORT_JS =
    "(function(){var m=document.querySelector('meta[name=viewport]');" +
        "if(!m){m=document.createElement('meta');m.name='viewport';" +
        "document.head.appendChild(m);}" +
        "m.setAttribute('content','width=1080, initial-scale=1');})();"

@Composable
fun BrowseFullSite(url: String, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val view = androidx.compose.runtime.remember {
        cxyra.agent.agent.BrowserRuntime.webView(ctx).also { v ->
            (v.parent as? android.view.ViewGroup)?.removeView(v)
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { (view.parent as? android.view.ViewGroup)?.removeView(view) }
    }
    androidx.compose.runtime.LaunchedEffect(url) {
        cxyra.agent.agent.BrowserRuntime.init(ctx)
        cxyra.agent.agent.BrowserRuntime.awaitReady(5000)
        if (url.isNotBlank() && url != cxyra.agent.agent.BrowserRuntime.snapshot().url) {
            cxyra.agent.agent.BrowserRuntime.navigate(url)
        }
    }
    AndroidView(
        factory = { _ ->
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            view
        },
        modifier = modifier.fillMaxSize()
    )
}

/* ══════════════════════════ tool: subagents ══════════════════════════ */

@Composable
private fun SubAgentCard(node: TraceNode) {
    val p = Tok
    var open by remember { mutableIntStateOf(1) }
    var childOpen by remember { mutableIntStateOf(-1) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                "${node.children.sumOf { it.tools }} 个工具",
                style = txt(10.5f, 14f, mono = true),
                color = p.textTertiary
            )
            Text(
                "· ${node.children.sumOf { it.seconds }} s",
                style = txt(10.5f, 14f, mono = true),
                color = p.textTertiary
            )
        }

        androidx.compose.animation.AnimatedVisibility(visible = true) {
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.width(1.dp).heightIn(min = 10.dp).background(p.border))
                Column(
                    Modifier.padding(start = 12.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Text("任务", style = txt(10.5f, 14f), color = p.textTertiary)
                    Text(node.agentTask ?: "", style = txt(12.5f, 19f), color = p.textPrimary)

                    node.children.forEachIndexed { i, child ->
                        val isOpen = childOpen == i
                        Column {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { childOpen = if (isOpen) -1 else i },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(IcBot, 11.dp, p.iconTertiary)
                                Text(child.name, style = txt(12f, 17f, FontWeight.Medium), color = p.textPrimary)
                                Text(
                                    child.desc,
                                    style = txt(11f, 15f),
                                    color = p.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text("${child.tools} 工具", style = txt(10f, 13f, mono = true), color = p.textTertiary)
                                Text("${child.seconds}s", style = txt(10f, 13f, mono = true), color = p.textTertiary)

                            }
                            if (isOpen) {
                                Column(
                                    Modifier.padding(start = 17.dp, top = 4.dp, bottom = 2.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    listOf(
                                        "读取 ${child.desc.take(18)}…",
                                        "运行 ${if (i == 0) "rg cookies app" else if (i == 1) "pnpm test:api" else "pnpm e2e"}",
                                        "结论 · ${if (i == 2) "1 个失败用例待修" else "无阻塞"}",
                                    ).forEach { line ->
                                        Text(line, style = txt(10.5f, 15f), color = p.textTertiary)
                                    }
                                }
                            }
                        }
                    }

                    Text("结果", style = txt(10.5f, 14f), color = p.textTertiary)
                    Text(node.agentResult ?: "", style = txt(12.5f, 19f), color = p.textPrimary)
                }
            }
        }
    }
}

/* ══════════════════════════ todo / approval / sources ══════════════════════════ */

/** 步骤小结论：普通文本块，插在思考展开的分段之间。 */
@Composable
private fun SayRow(node: TraceNode, first: Boolean, last: Boolean) {
    val p = Tok
    val text = node.sentences.firstOrNull() ?: node.output ?: return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, top = 5.dp, bottom = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(16.dp)
                .background(Accent500, RoundedCornerShape(1.dp))
        )
        FormattedAnswer(
            text,
            base = txt(13.5f, 19f, FontWeight.Medium),
            color = p.textPrimary,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * 计划确认卡（计划模式）：先列出步骤，用户批准 / 编辑 / 拒绝后才执行。
 * 批准 = approve；编辑 = edit:步骤1|步骤2|…；拒绝 = reject:理由。
 */
@Composable
private fun PlanCard(
    title: String,
    steps: List<String>,
    decided: String?,
    onDecide: (String) -> Unit,
) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    var editing by remember { mutableStateOf(false) }
    var draft by remember(steps) { mutableStateOf(steps.joinToString("\n")) }
    var rejecting by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    val approved = decided?.startsWith("edit:") == true || decided == "approve"
    val rejected = decided?.startsWith("reject") == true

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (p.isDark) p.bgSecondary.copy(alpha = 0.96f) else Color.White.copy(alpha = 0.96f),
                RoundedCornerShape(12.dp)
            )
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (en) "Plan" else "执行计划",
                style = txt(11f, 15f, FontWeight.Medium), color = p.textTertiary
            )
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    approved -> if (en) "Approved" else "已批准"
                    rejected -> if (en) "Rejected" else "已拒绝"
                    else -> if (en) "Awaiting approval" else "等待确认"
                },
                style = txt(10f, 13f, FontWeight.Medium),
                color = when {
                    approved -> Color(0xFF16A34A)
                    rejected -> Color(0xFFDC2626)
                    else -> Accent500
                }
            )
        }
        Text(title, style = txt(13.5f, 19f, FontWeight.SemiBold), color = p.textPrimary)

        if (editing) {
            androidx.compose.foundation.text.BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                textStyle = txt(11.5f, 17f).copy(color = p.textPrimary),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(p.textPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.bgPrimary)
                    .border(1.dp, p.border, RoundedCornerShape(8.dp))
                    .padding(8.dp)
            )
        } else {
            val shown = if (decided?.startsWith("edit:") == true)
                decided.removePrefix("edit:").split('|').map { it.trim() }.filter { it.isNotEmpty() }
            else steps
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                shown.forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(
                            "${i + 1}.",
                            style = txt(10.5f, 15f, mono = true), color = p.textTertiary
                        )
                        Text(
                            step,
                            style = txt(11.5f, 16f), color = p.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (rejected) {
            Text(
                (if (en) "Note: " else "拒绝理由：") + decided!!.substringAfter(':', "").ifBlank {
                    if (en) "(none)" else "（未填写）"
                },
                style = txt(10.5f, 15f), color = Color(0xFFDC2626)
            )
        }

        if (decided == null) {
            if (rejecting) {
                androidx.compose.foundation.text.BasicTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    textStyle = txt(11.5f, 16f).copy(color = p.textPrimary),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(p.textPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.bgPrimary)
                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                        .padding(8.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (editing) {
                    PlanButton(if (en) "Save plan" else "保存计划", primary = true) {
                        val edited = draft.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                        onDecide("edit:" + edited.joinToString("|"))
                        editing = false
                    }
                    PlanButton(if (en) "Cancel" else "取消") { editing = false; draft = steps.joinToString("\n") }
                } else if (rejecting) {
                    PlanButton(if (en) "Send note" else "发送理由", primary = true) {
                        onDecide("reject:$reason")
                    }
                    PlanButton(if (en) "Back" else "返回") { rejecting = false }
                } else {
                    PlanButton(if (en) "Approve plan" else "批准计划", primary = true) {
                        onDecide("approve")
                    }
                    PlanButton(if (en) "Edit plan" else "编辑计划") { editing = true }
                    PlanButton(if (en) "Reject" else "拒绝") { rejecting = true }
                }
            }
        }
    }
}

@Composable
private fun PlanButton(label: String, primary: Boolean = false, onClick: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (primary) p.textPrimary else p.bgPrimary)
            .border(1.dp, if (primary) p.textPrimary else p.border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = txt(11f, 15f, FontWeight.Medium),
            color = if (primary) p.bgPrimary else p.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
internal fun TodoCard(state: AppState, items: List<Pair<String, Boolean>>, working: Boolean) {
    val p = Tok
    val done = items.count { it.second }
    // 当前步骤完全由 AI 提交的 in_progress 决定；UI 不推断，避免“没执行到就显示进行中/完成”。
    val firstUndone = state.todoActiveIndex.takeIf { it in items.indices && !items[it].second } ?: -1
    var expanded by remember { mutableStateOf(true) }
    val chev by animateFloatAsState(if (expanded) 0f else -90f, tween(200), label = "todoChev")
    /* 1:1 还原 21st.dev task-list：8dp 圆角 + 液态玻璃 + 内边距 6/12/12 */
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(
                1.dp, RoundedCornerShape(8.dp), clip = false,
                ambientColor = Color(0x0D000000), spotColor = Color(0x0D000000)
            )
            .clip(RoundedCornerShape(8.dp))
            .then(menuGlassBackground(state, RoundedCornerShape(8.dp)))
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp)
    ) {
        /* header：进度饼环（随完成度填充）+ 标题 + 右侧计数 + 折叠箭头；点击折叠 */
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
        ) {
            TodoPieIcon(16.dp, done.toFloat() / items.size.coerceAtLeast(1), p.iconSecondary, p.iconTertiary)
            Text("待办", style = txt(13f, 18f, FontWeight.Medium), color = p.textPrimary)
            Box(Modifier.weight(1f))
            Text(
                "$done / ${items.size}",
                style = txt(12.5f, 17f),
                color = p.textTertiary
            )
            Icon(
                IcChevronDownL, 13.dp, p.iconTertiary,
                modifier = Modifier.graphicsLayer { rotationZ = chev }
            )
        }
        if (expanded) {
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEachIndexed { i, (label, checked) ->
                val active = i == firstUndone
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    when {
                        checked -> {
                            /* 完成：灰描边圆 + 灰对勾 */
                            Box(
                                Modifier.size(16.dp).border(1.4.dp, p.iconQuaternary, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(IcCheckL, 8.dp, p.iconTertiary)
                            }
                        }
                        active -> {
                            /* 当前项：working 时转圈加载，静止时实心圆+白箭头 */
                            if (working) {
                                TodoSpinner(16.dp, p.textPrimary)
                            } else {
                                Box(
                                    Modifier.size(16.dp).clip(CircleShape).background(p.textPrimary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        IcChevronDownL, 9.dp, p.bgPrimary,
                                        modifier = Modifier.graphicsLayer { rotationZ = -90f }
                                    )
                                }
                            }
                        }
                        else -> DashedCircle(16.dp, p.iconQuaternary)
                    }
                    if (active && working) {
                        /* 流光扫过文字（还原 _todo-shine：300% 渐变 + 2.25s 循环） */
                        TodoShimmerLabel(label, p.textPrimary, Modifier.weight(1f))
                    } else {
                        Text(
                            label,
                            style = when {
                                checked -> txt(13f, 18f).copy(
                                    color = p.textTertiary,
                                    textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough
                                )
                                active -> txt(13f, 18f, FontWeight.Medium).copy(color = p.textPrimary)
                                else -> txt(13f, 18f).copy(color = p.textTertiary)
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        }
    }
}

/** 头部进度饼环：灰圈 + conic 随完成度填充。 */
@Composable
private fun TodoPieIcon(size: androidx.compose.ui.unit.Dp, fraction: Float, ring: Color, fill: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val stroke = 1.4.dp.toPx()
        drawCircle(color = ring, radius = (this.size.minDimension - stroke) / 2f, style = Stroke(stroke))
        if (fraction > 0.01f) {
            drawArc(
                color = fill,
                startAngle = -90f, sweepAngle = 360f * fraction.coerceIn(0f, 1f), useCenter = true,
                topLeft = Offset(stroke, stroke),
                size = androidx.compose.ui.geometry.Size(this.size.width - stroke * 2, this.size.height - stroke * 2)
            )
        }
    }
}

/** 当前项执行中：旋转的虚线弧（加载态）。 */
@Composable
private fun TodoSpinner(size: androidx.compose.ui.unit.Dp, color: Color) {
    val t = rememberInfiniteTransition(label = "todoSpin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "todoSpinA")
    androidx.compose.foundation.Canvas(Modifier.size(size).graphicsLayer { rotationZ = angle }) {
        val stroke = 1.6.dp.toPx()
        drawArc(
            color = color,
            startAngle = -90f, sweepAngle = 260f, useCenter = false,
            style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        )
    }
}

/** 当前项文字流光：300% 宽渐变左右往复（还原 _todo-shine 关键帧节奏）。 */
@Composable
private fun TodoShimmerLabel(label: String, color: Color, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "todoShine")
    val f by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(
            keyframes {
                0f at 0
                0f at 400          // 18%：起始端停顿
                1f at 1850         // 82%：扫完
                1f at 2250         // 循环末端停顿
            }
        ), label = "todoShineF"
    )
    var widthPx by remember { mutableStateOf(1f) }
    Text(
        label,
        style = txt(13f, 18f, FontWeight.Medium).copy(
            brush = androidx.compose.ui.graphics.Brush.linearGradient(
                *arrayOf(
                    0f to color, 0.3f to color,
                    0.45f to color.copy(alpha = 0.45f), 0.55f to color.copy(alpha = 0.45f),
                    0.7f to color, 1f to color
                ),
                start = androidx.compose.ui.geometry.Offset(widthPx * (1f + f), 0f),
                end = androidx.compose.ui.geometry.Offset(widthPx * (2f + f), 0f),
                tileMode = androidx.compose.ui.graphics.TileMode.Repeated
            )
        ),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
    )
}

/** 虚线圆（待办项状态圈）。 */
@Composable
private fun DashedCircle(size: androidx.compose.ui.unit.Dp, color: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val stroke = 1.5.dp.toPx()
        drawCircle(
            color = color,
            radius = (this.size.minDimension - stroke) / 2f,
            style = Stroke(stroke,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4f, 3.5f)))
        )
    }
}

/** 头部图标：虚线圆内一个播放三角（还原 21st.dev task-list 标识）。 */
@Composable
private fun DashedPlayIcon(size: androidx.compose.ui.unit.Dp, color: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val stroke = 1.4.dp.toPx()
        drawCircle(
            color = color,
            radius = (this.size.minDimension - stroke) / 2f,
            style = Stroke(stroke,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3.5f, 3f)))
        )
        val r = this.size.minDimension * 0.18f
        val cx = this.size.width / 2f + r * 0.15f
        val cy = this.size.height / 2f
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(cx - r * 0.7f, cy - r)
            lineTo(cx - r * 0.7f, cy + r)
            lineTo(cx + r, cy)
            close()
        }
        drawPath(path, color)
    }
}
@Composable
private fun AskCard(
    question: String,
    options: List<String>,
    chosen: String?,
    onChoose: (String) -> Unit,
) {
    val p = Tok
    BlockFrame {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(IcMessageQuestion, 14.dp, Color(0xFF0284C7))
                Text("需要确认", style = txt(12.5f, 18f, FontWeight.Medium), color = p.textPrimary)
            }
            Text(question, style = txt(13f, 19f), color = p.textPrimary)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEachIndexed { i, option ->
                    val selected = option == chosen
                    val dimmed = chosen != null && !selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) p.bgSecondary else Color.Transparent)
                            .border(
                                1.dp,
                                if (selected) Accent500.copy(alpha = 0.5f) else p.border,
                                RoundedCornerShape(9.dp)
                            )
                            .clickable(enabled = chosen == null) { onChoose(option) }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (selected) Accent500 else p.bgSecondary),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                ('A' + i).toString(),
                                style = txt(10f, 12f, FontWeight.Medium, mono = true),
                                color = if (selected) Color.White else p.textTertiary
                            )
                        }
                        Text(
                            option,
                            style = txt(12.5f, 18f),
                            color = if (dimmed) p.textTertiary else p.textPrimary,
                            maxLines = 2
                        )
                        if (selected) {
                            Box(Modifier.weight(1f))
                            Icon(IcCheckL, 13.dp, Accent500)
                        }
                    }
                }
            }
            if (chosen != null) {
                Text("已选择：$chosen", style = txt(11.5f, 16f), color = p.textTertiary)
            }
        }
    }
}

@Composable
private fun ApprovalCard(note: String, decided: String?, onChoose: (String) -> Unit) {
    val p = Tok
    BlockFrame {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(IcShieldCheck, 14.dp, Color(0xFFB45309))
                Text("等待审批", style = txt(12.5f, 18f, FontWeight.Medium), color = p.textPrimary)
            }
            Text(note, style = txt(12.5f, 18f), color = p.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (decided == null) {
                    Box(
                        Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0A0A0A))
                            .clickable { onChoose("批准") }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("批准", style = txt(12.5f, 16f, FontWeight.Medium), color = Color.White)
                    }
                    Box(
                        Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.bgSecondary)
                            .clickable { onChoose("拒绝") }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("拒绝", style = txt(12.5f, 16f, FontWeight.Medium), color = p.textPrimary)
                    }
                } else {
                    Text("已 $decided", style = txt(12.5f, 16f, FontWeight.Medium), color = p.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun SourcesRow(sources: List<Pair<String, String>>) {
    val p = Tok
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        sources.take(3).forEach { (name, _) ->
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(p.bgPrimary)
                    .border(1.dp, p.border, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(IcGlobe2, 10.dp, p.iconTertiary)
                Text(name, style = txt(11f, 14f), color = p.textSecondary, maxLines = 1)
                Icon(IcExternalLink, 10.dp, p.iconTertiary)
            }
        }
    }
}

/* ══════════════════════════ thought ══════════════════════════ */

@Composable
private fun ThoughtRow(
    node: TraceNode,
    first: Boolean,
    last: Boolean,
    seconds: Int,
    working: Boolean,
) {
    val p = Tok
    var open by remember { mutableIntStateOf(if (working) 1 else 0) }
    /*
     * 是否「展开全文」。
     *
     * 以前这块是 heightIn(max=220.dp) + verticalScroll，等于在 LazyColumn 里再套
     * 一个竖向滚动区。嵌套滚动会抢走手指：手指落在思考文字上往下拖，
     * 里面的小滚动区先吃掉手势，而它又没有可滚空间（内容没超过 220dp），
     * 结果整个对话也不动 —— 用户反映的「思考文字上下滑不动」就是这个。
     *
     * 现在**不在这里滚动**：文字直接铺开（超过 220dp 就先截断显示），
     * 想看完点「展开全文」。这样任何位置的拖拽都只由外层对话列表处理，
     * 不会再有点不动/滑不动的地方。
     */
    var fullyOpen by remember { mutableStateOf(false) }

    /* 展开后请外层列表把这块内容带进视口，避免被底部输入框压住（与 ToolRow 同一套做法） */
    val bir = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.runtime.LaunchedEffect(open) {
        if (open == 1) {
            kotlinx.coroutines.delay(220)   // 等 FoldExpand 铺开，否则量到的是旧高度
            runCatching { bir.bringIntoView() }
        }
    }

    /*
     * 本行自己的计时器（单位：十分之一秒）。
     *
     * 以前秒数直接用全局 state.thinkingSeconds，而那个计时器只在
     * 「!streaming && !thoughtDone」时才自增 —— 模型一开口（streaming 变 true，
     * 先吐 reasoning 也一样）它就停了。于是秒数在思考中途卡死，直到本轮结束、
     * 节点拿回真实 seconds 才一次性跳到终点，观感就是「前期跳几秒就不动，
     * 思考完才刷新」。
     *
     * 现在每条还在思考的节点自己从 0 数：working 的生命周期就是这条思考的
     * 生命周期，与流式输出无关，秒数能一路跳到自己结束。
     */
    var liveTenths by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(working) {
        if (!working) return@LaunchedEffect
        liveTenths = 0
        while (true) {
            kotlinx.coroutines.delay(100)
            liveTenths += 1
        }
    }
    /*
     * 取两者较大值：引擎写回的 seconds 是权威值，本地计时负责「还没写回时也在动」。
     * 这样无论处于哪个阶段，数字只增不减，不会回跳。
     */
    val shownTenths = if (working) maxOf(liveTenths, seconds) else maxOf(seconds, liveTenths)

    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(ROW_H)) {
            Rail(hasPredecessor = !first, continues = !last || open == 1, failed = false)
            Box(
                Modifier.offset(x = ICON_LEFT, y = 8.dp).size(ICON_SIZE),
                contentAlignment = Alignment.Center
            ) {
                Icon(IcBrain, 16.dp, p.iconSecondary)
            }
            Row(
                Modifier
                    .padding(start = GUTTER + TEXT_GAP)
                    .height(ROW_H)
                    .fillMaxWidth()
                    .clickable { open = if (open == 1) 0 else 1 },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                /*
                 * 标题固定为「思考过程」。
                 *
                 * 引擎过去在没有 reasoning 时写入 "步骤 N"，于是同一轮里一排卡片
                 * 名字各异（思考过程 / 步骤 2 / 步骤 3），看着像在数步骤。
                 * 新会话已经在引擎侧统一；这里再兜一层，老会话日志里存的
                 * "步骤 N" 重放时同样显示成「思考过程」，不用等用户重开对话。
                 */
                Text(
                    if (node.label.startsWith("步骤")) "思考过程" else node.label,
                    style = txt(12f, 18f, FontWeight.Medium),
                    color = p.textSecondary
                )
                if (shownTenths > 0) {
                    Text(
                        // shownTenths 存的是**十分之一秒**：10 → 1.0s、24 → 2.4s。
                        // 不能对整数部分做 coerce，否则 5（0.5s）会被写成 1.5s。
                        "${shownTenths / 10}.${shownTenths % 10}s",
                        style = mono(11f),
                        color = if (working) p.textTertiary else p.textTertiary.copy(alpha = 0.55f)
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = open == 1,
            enter = expandVertically(FoldExpand) + fadeIn(FoldAlpha),
            exit = shrinkVertically(FoldExpand) + fadeOut(FoldAlpha)
        ) {
            /*
             * 思考正文恢复**可滚动**，但把嵌套滚动截在本块内部。
             *
             * 历史：最早这里是 heightIn(220dp) + verticalScroll，手指落在文字上拖，
             * 内层没滚空间却先吃掉手势，整个对话纹丝不动 → 表现为「思考文字滑不动」。
             * 后来干脆去掉滚动、改成截断 + 「展开全文」，结果变成了另一个极端：
             * 内容长了只能展开，展开途中想看中间某句仍然拖不动。
             *
             * 现在两者兼得：内部真的能滚（[holdNestedScroll] 保证剩余手势不外溢，
             * 不会带着整屏对话一起跑），滚出内容了就只滚这里。
             */
            val v = rememberScrollState()
            Column(
                Modifier
                    .fillMaxWidth()
                    /* 展开后请外层列表把这块内容带进视口，避免被底部输入框压住 */
                    .bringIntoViewRequester(bir)
                    .then(
                        if (fullyOpen) Modifier
                        else Modifier
                            .heightIn(max = 220.dp)
                            .verticalScroll(v)
                            .holdNestedScroll(v)
                    )
                    .padding(start = ICON_LEFT + ICON_SIZE + 12.dp, end = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                node.sentences.forEach { s ->
                    Text(s, style = txt(12.5f, 20f), color = p.textSecondary)
                }
                /* 内容被裁掉时给一个纯点击的展开入口（不是滚动区） */
                if (node.sentences.size > 6 || node.sentences.sumOf { it.length } > 300) {
                    Text(
                        if (fullyOpen) "收起" else "展开全文",
                        style = txt(11.5f, 16f, FontWeight.Medium),
                        color = p.textTertiary,
                        modifier = Modifier
                            .clickable { fullyOpen = !fullyOpen }
                            .padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/* ══════════════════════════ helpers ══════════════════════════ */

/**
 * 把子面板的滚动「截住」，不往上递给外层对话列表。
 *
 * 踩坑背景：命令输出 / 代码摘录 / diff / 思考正文这些块，自己是可竖向滚动的，
 * 但它们长在 LazyColumn 的条目里 —— Compose 的嵌套滚动会在子块已经滚到头时，
 * 把剩下的手势**继续传给外层的 LazyColumn**，于是用户拖代码面板，
 * 到底是代码不动了、整个对话记录开始上下跑（用户原话：「上下滑动不要对话记录上下动」）。
 *
 * 判定用 [state].maxValue > 0：
 *   · 面板里确实还有可滚内容 → 剩余手势一律吃掉，对话纹丝不动；
 *   · 内容一屏装得下（maxValue == 0，比如三五行输出）→ 不吃，手势照常交给外层，
 *     否则用户手指落在短代码块上会「拖不动对话」，那是另一个方向的坑。
 */
@Composable
private fun Modifier.holdNestedScroll(
    state: androidx.compose.foundation.ScrollState,
): Modifier {
    val conn = remember(state) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): Offset =
                if (available.y != 0f && state.maxValue > 0) Offset(0f, available.y)
                else Offset.Zero
        }
    }
    return this.nestedScroll(conn)
}

private fun mono(size: Float, weight: FontWeight = FontWeight.Normal) =
    txt(size, size + 6f, weight, mono = true)

private val KEYWORDS = setOf(
    "const", "let", "var", "function", "return", "if", "else", "for", "of", "in", "while", "do",
    "new", "class", "extends", "interface", "type", "enum", "import", "export", "from", "as",
    "default", "async", "await", "try", "catch", "finally", "throw", "switch", "case", "typeof",
    "null", "undefined", "true", "false", "fn", "struct", "impl", "pub", "use", "mut", "match", "def"
)

@Composable
private fun highlight(line: String): AnnotatedString = buildAnnotatedString {
    val commentIdx = line.indexOf("//").let { if (it >= 0) it else line.indexOf("#").let { h -> if (h > 0) h else -1 } }
    val codePart = if (commentIdx >= 0) line.substring(0, commentIdx) else line
    val commentPart = if (commentIdx >= 0) line.substring(commentIdx) else ""

    Regex("(\"(?:[^\"\\\\]|\\\\.)*\"|'(?:[^'\\\\]|\\\\.)*'|`(?:[^`\\\\]|\\\\.)*`)|([A-Za-z_$][\\w$]*)|(\\d+(?:\\.\\d+)?)|([^\\w\\s\"'`]+)|(\\s+)")
        .findAll(codePart)
        .forEach { m ->
            val tok = m.value
            when {
                m.groupValues[1].isNotEmpty() -> withStyle(SpanStyle(color = Color(0xFF059669))) { append(tok) }
                m.groupValues[2].isNotEmpty() -> {
                    when {
                        tok in KEYWORDS -> withStyle(SpanStyle(color = Color(0xFF7C3AED))) { append(tok) }
                        tok.first().isUpperCase() -> withStyle(SpanStyle(color = Color(0xFF0284C7))) { append(tok) }
                        else -> append(tok)
                    }
                }
                m.groupValues[3].isNotEmpty() -> withStyle(SpanStyle(color = Color(0xFFD97706))) { append(tok) }
                m.groupValues[4].isNotEmpty() -> withStyle(SpanStyle(color = Color(0xFFA1A1A1))) { append(tok) }
                else -> append(tok)
            }
        }
    if (commentPart.isNotEmpty()) {
        withStyle(SpanStyle(color = Color(0xFFA1A1A1), fontStyle = FontStyle.Italic)) { append(commentPart) }
    }
}


/** 计划卡需要的 AppState 引用（由 ChatApp 注入，避免穿透大量函数签名）。 */
object PlanCardHost {
    var state: AppState? = null
}
