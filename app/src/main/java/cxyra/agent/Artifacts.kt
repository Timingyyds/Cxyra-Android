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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Caption2Medium
import cxyra.agent.ui.DiffMinus
import cxyra.agent.ui.DiffPlus
import cxyra.agent.ui.IcCheck
import cxyra.agent.ui.IcCheckL
import cxyra.agent.ui.IcChevronDown
import cxyra.agent.ui.IcChevronRight
import cxyra.agent.ui.IcCopy
import cxyra.agent.ui.IcDatabase
import cxyra.agent.ui.IcDownload
import cxyra.agent.ui.IcFileArchive
import cxyra.agent.ui.IcFilePen
import cxyra.agent.ui.IcFileText
import cxyra.agent.ui.IcImage
import cxyra.agent.ui.IcMic
import cxyra.agent.ui.IcShare2
import cxyra.agent.ui.IcThumbDown
import cxyra.agent.ui.IcThumbUp
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

enum class ArtifactKind { Code, Styles, Archive, Image }

data class Artifact(
    val name: String,
    val kind: ArtifactKind,
    val meta: String,
    val add: Int? = null,
    val del: Int? = null,
    val path: String? = null,
)

fun openDeliverable(ctx: android.content.Context, path: String) {
    val file = runCatching {
        val raw = java.io.File(path)
        if (raw.isAbsolute) raw else java.io.File(cxyra.agent.agent.AgentConfig.workspace, path)
    }.getOrNull()
    if (file == null || !file.exists()) {
        android.widget.Toast.makeText(ctx, "文件不存在：$path", android.widget.Toast.LENGTH_LONG).show()
        return
    }
    val uri = runCatching {
        androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
    }.getOrNull()
    if (uri == null) {
        android.widget.Toast.makeText(ctx, "无法打开文件：$path", android.widget.Toast.LENGTH_LONG).show()
        return
    }
    val ext = file.extension.lowercase()
    val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
        .setDataAndType(uri, mime)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
            android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching {
        ctx.startActivity(
            android.content.Intent.createChooser(intent, "选择打开方式")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        android.widget.Toast.makeText(ctx, "没有可打开该文件的应用", android.widget.Toast.LENGTH_SHORT).show()
    }
}

val DEMO_ARTIFACTS = listOf(
    Artifact("theme-toggle.tsx", ArtifactKind.Code, "TSX · 2.4 KB", 156, 23),
    Artifact("globals.css", ArtifactKind.Styles, "CSS · 已更新", 12, 4),
    Artifact("boardui-build.zip", ArtifactKind.Archive, "ZIP · 8.2 MB"),
    Artifact("preview-1024.png", ArtifactKind.Image, "PNG · 1024 × 1024"),
)

private fun artifactIcon(kind: ArtifactKind): ImageVector = when (kind) {
    ArtifactKind.Code -> IcFileText
    ArtifactKind.Styles -> IcFilePen
    ArtifactKind.Archive -> IcFileArchive
    ArtifactKind.Image -> IcImage
}

/**
 * Message actions under the answer: copy, regenerate, share, like, dislike.
 */
@Composable
fun TurnActions(
    state: AppState,
    text: String? = null,
    /** 该条结论所属的轮次（-1 = 当前进行中的轮次）。用量弹窗按轮次独立。 */
    turnIndex: Int = -1,
    /**
     * 这一轮的「思考」节点（ToolKind.Thought）。
     *
     * 有内容就在左下角显示「思考」——参照 21st.dev 的 reasoning-text 组件：
     * AI 在推理时左下角出现流动的「思考」字样，进入正文后变成可点开的记录。
     * 空列表则整块不出现（这一轮没有推理过程，不该硬塞一个空入口）。
     */
    thought: List<TraceNode> = emptyList(),
    /** 该轮是否仍在思考（决定「思考」是流动动画还是静态记录）。 */
    thinking: Boolean = false,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val copyText = text ?: state.streamedText

    /* 每个结论各自独立的复制/朗读/点赞状态，避免一处操作影响全部 */
    var copied by remember { androidx.compose.runtime.mutableStateOf(false) }
    var reading by remember { androidx.compose.runtime.mutableStateOf(false) }
    var feedback by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1600)
            copied = false
        }
    }

    val p = Tok
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        /*
         * 「思考」不放这里。
         *
         * 踩过的坑：这里原本渲染 ThinkingPill，结果用户反馈「没出现」。
         * 原因是 TurnActions 只在**结论区**才被调用（AnswerContent 或中断兜底），
         * 而 AI 正在推理时界面走的是「过程流」分支，压根不渲染 TurnActions ——
         * 于是思考标签在真正需要它的那段时间里永远不会出现。
         * 现在改由 ChatScreen 的 AssistantBlock 在过程流下方渲染。
         */
        ActionChip(
            icon = if (copied) IcCheckL else IcCopy,
            label = if (copied) "已复制" else "复制",
            active = copied
        ) {
            if (copyText.isNotBlank()) {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(copyText))
                copied = true
                state.notify(appText("已复制"), if (cxyra.agent.agent.AgentConfig.profileLanguage == "en") "${copyText.length} characters copied" else "${copyText.length} 字符已进剪贴板", "success")
            }
        }

        /* 朗读结论：Agent 语音通道，再点一次停止 */
        ActionChip(
            icon = IcMic,
            label = if (reading) "停止" else "朗读",
            active = reading,
        ) {
            if (reading) {
                VoiceTts.stop()
                reading = false
            } else if (copyText.isNotBlank()) {
                reading = true
                VoiceTts.speak(ctx, copyText) { reading = false }
            }
        }
        /* 本次 Agent 运行的真实用量（tokens / 首字延迟 / 速度 / 缓存命中） */
        ActionChip(
            icon = IcDatabase,
            label = "用量",
            active = state.statsPopupFor == turnIndex,
        ) {
            state.statsPopupFor = if (state.statsPopupFor == turnIndex) -2 else turnIndex
        }
        ActionChip(icon = IcShare2, label = "分享") {
            if (copyText.isNotBlank()) {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, copyText)
                }
                runCatching {
                    ctx.startActivity(android.content.Intent.createChooser(send, "分享结论").apply {
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
            }
        }

        Spacer(Modifier.weight(1f))

        IconAction(icon = IcThumbUp, active = feedback == 1, activeColor = Accent500) {
            feedback = if (feedback == 1) 0 else 1
        }
        IconAction(icon = IcThumbDown, active = feedback == -1, activeColor = Color(0xFFE7000B)) {
            feedback = if (feedback == -1) 0 else -1
        }
    }
}

@Composable
private fun ArtifactRow(item: Artifact, onCopy: () -> Unit) {
    val p = Tok
    var copied by remember { mutableIntStateOf(0) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { copied = 1; onCopy() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(p.bgSecondary),
            contentAlignment = Alignment.Center
        ) {
            Icon(artifactIcon(item.kind), 16.dp, p.iconSecondary)
        }
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                style = txt(13f, 18f, FontWeight.Medium, mono = true),
                color = p.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(item.meta, style = Caption2Medium, color = p.textTertiary, maxLines = 1)
                if ((item.add ?: 0) > 0) Text("+${item.add}", style = txt(10.5f, 13f, mono = true), color = DiffPlus)
                if ((item.del ?: 0) > 0) Text("−${item.del}", style = txt(10.5f, 13f, mono = true), color = DiffMinus)
            }
        }
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(
                if (copied == 1) IcCheck else if (item.kind == ArtifactKind.Archive || item.kind == ArtifactKind.Image) IcDownload else IcCopy,
                14.dp,
                if (copied == 1) Accent500 else p.iconTertiary
            )
        }
    }
}

@Composable
private fun ActionChip(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val p = Tok
    Row(
        Modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(if (active) p.bgSecondary else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, 13.dp, if (active) Accent500 else p.iconSecondary)
        Text(
            appText(label),
            style = txt(11f, 16f),
            color = if (active) Accent500 else p.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun IconAction(
    icon: ImageVector,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
) {
    val p = Tok
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(if (active) p.bgSecondary else Color.Transparent)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, 15.dp, if (active) activeColor else p.iconSecondary)
    }
}

/**
 * 回复左下角的「思考中」标记 —— 按 21st.dev @starc007/reasoning-text 的 TSX 源码移植。
 *
 * ═══ 源码结构（不是我猜的，是用户给的完整组件） ═══
 *
 *   DEFAULT_PHRASES = ["Thinking","Reading the context","Connecting the details","Forming a response"]
 *   variant = "cascade"    // 默认；scramble / swap 是另两个变体
 *   interval = 1800        // 每句停留
 *   shimmerDuration = 2.2  // 扫光一轮（秒）
 *   CASCADE_STAGGER = 0.025  // 每个字符错开 25ms 上浮
 *
 *   TEXT_SHIMMER_CLASS_NAME = bg-[length:200%_100%] bg-clip-text text-transparent
 *                             bg-[linear-gradient(110deg,
 *                                 var(--muted-foreground) 30%,
 *                                 var(--foreground) 50%,
 *                                 var(--muted-foreground) 70%)]
 *   keyframes: background-position 200% 0  →  -200% 0
 *
 *   Loader variant="ascii-line" size={14} speed={0.8}
 *   外层 gap-2 / text-sm / font-medium / text-muted-foreground
 *   还有一个 invisible 的「最长句」占位，防止换句时整体宽度跳动
 *
 * ═══ 之前做错的三处（都被这份源码纠正了） ═══
 *
 *  1. 扫光是**整行一道连续渐变**，不是每个字各有一道。
 *     我上一版给每个字单独建 brush，于是每个字自己亮一下，观感全错。
 *     现在按「整行宽度 W、背景宽 2W、位移从 +2W 滑到 −2W」换算成
 *     每个字的 brush 起止点（减掉该字的 x 偏移），拼起来就是一道连续光带。
 *  2. 基色是 muted-foreground（深灰），高光才是 foreground（浅色主题下近黑）。
 *     用户问「不是黑色吗」——是的，亮的那一段就是前景色。
 *  3. 图标是 ascii-line（一排 ASCII 字符），不是圆形转圈。
 */
@Composable
fun ThinkingPill(thinking: Boolean) {
    /* 只在思考中显示；外面虽然已经判过，这里再兜一次，避免被误调用 */
    if (!thinking) return

    val p = Tok
    /*
     * 文案用中文。
     *
     * 之前我一度改成英文原文（Thinking / Reading the context / …），
     * 那是原组件 DEFAULT_PHRASES 的字面内容，但用户明确说「思考不要改成英文」——
     * 这是个中文应用，界面里突然冒出英文短句很突兀。
     * 动效（逐字上浮 + 整行扫光 + ascii-line 图标）保持原样，只换文案。
     */
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    val phrases = if (en) {
        listOf("Thinking", "Reading the context", "Connecting the details", "Forming a response")
    } else {
        listOf("正在思考", "读取上下文", "串联细节", "组织回答")
    }

    /* 每 1800ms 换一句（源码 interval = 1800，且用 max(600, interval) 兜底） */
    var idx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (phrases.size < 2) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(1800)
            idx = (idx + 1) % phrases.size
        }
    }
    val phrase = phrases[idx % phrases.size]

    /*
     * 扫光相位：2.2s 线性一轮。
     * 源码是 CSS animation 匀速走 background-position，所以这里必须 LinearEasing，
     * 用默认的缓入缓出会让光带在中段明显变慢，和原效果差很远。
     */
    val trans = androidx.compose.animation.core.rememberInfiniteTransition(label = "shimmer")
    val phase by trans.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                2200,
                easing = androidx.compose.animation.core.LinearEasing,
            ),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart,
        ),
        label = "shimmerPhase",
    )

    /* 需要按像素算渐变位置，所以量一次文字宽度 */
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val textStyle = txt(14f, 20f, FontWeight.Medium)
    val longest = phrases.maxByOrNull { it.length } ?: phrase
    val longestW = remember(longest) {
        measurer.measure(
            androidx.compose.ui.text.AnnotatedString("$longest…"), textStyle
        ).size.width
    }
    val density = androidx.compose.ui.platform.LocalDensity.current

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AsciiLineLoader()

        /*
         * 宽度固定为「最长句」的宽度（源码里那个 invisible 占位的作用）：
         * 不固定的话，换句时文字变长变短，整行跟着左右跳，
         * 而它又贴在回复左下角，跳动会带着上面的内容一起抖。
         */
        Box(Modifier.width(with(density) { longestW.toDp() })) {
            androidx.compose.animation.AnimatedContent(
                targetState = phrase,
                transitionSpec = {
                    /*
                     * 进场由每个字符自己控制（cascade），这里只做整体的极短淡入；
                     * 出场按源码：opacity→0、y→-100%、0.14s、ease-out。
                     * AnimatedContent 在过渡期间会同时保留新旧两个内容，
                     * 效果等价于源码里的 AnimatePresence。
                     */
                    (androidx.compose.animation.fadeIn(
                        androidx.compose.animation.core.tween(1)
                    ) + androidx.compose.animation.slideInVertically(
                        animationSpec = androidx.compose.animation.core.tween(1),
                        initialOffsetY = { 0 },
                    )).togetherWith(
                        androidx.compose.animation.fadeOut(
                            androidx.compose.animation.core.tween(140)
                        ) + androidx.compose.animation.slideOutVertically(
                            animationSpec = androidx.compose.animation.core.tween(140),
                            targetOffsetY = { -it / 4 },
                        )
                    )
                },
                label = "phrase",
            ) { current ->
                CascadeLine(
                    phrase = "$current…",
                    textStyle = textStyle,
                    phase = phase,
                    base = p.textSecondary,
                    hot = p.textPrimary,
                    measurer = measurer,
                )
            }
        }
    }
}

/**
 * 一行「逐字上浮 + 整行连续扫光」的文字。
 *
 * 上浮：每个字符 opacity 0→1、y +8px→0，按索引错开（源码 CASCADE_STAGGER = 0.025s/字）。
 * 这里用一个 0→1 的总进度折算每个字的局部进度，只驱动一个动画，
 * 比给每个字各建一个 Animatable 省得多，观感一致。
 *
 * 扫光：整行一道渐变。关键是**每个字的 brush 要用同一套行内坐标**——
 * 各自用自己的局部坐标的话，每个字都会单独亮一下，那就不是原效果了。
 * 做法是把整行的渐变起止点减掉该字的 x 偏移，拼起来正好连续。
 */
@Composable
private fun CascadeLine(
    phrase: String,
    textStyle: androidx.compose.ui.text.TextStyle,
    phase: Float,
    base: Color,
    hot: Color,
    measurer: androidx.compose.ui.text.TextMeasurer,
) {
    /* 每个字的宽度，用来累加出 x 偏移，也用来算整行宽度 W */
    val charWidths = remember(phrase) {
        phrase.map { ch ->
            measurer.measure(
                androidx.compose.ui.text.AnnotatedString(ch.toString()), textStyle
            ).size.width
        }
    }
    val totalW = charWidths.sum().toFloat().coerceAtLeast(1f)

    /*
     * 总进度。spring 对应源码里的 SPRING_SWAP。
     * 用 LaunchedEffect(phrase) 而不是 Unit：AnimatedContent 里每换一句
     * 都是一个新的内容作用域，但保险起见仍以 phrase 为 key。
     */
    val enter = remember(phrase) { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(phrase) {
        enter.snapTo(0f)
        enter.animateTo(
            1f,
            androidx.compose.animation.core.spring(
                dampingRatio = androidx.compose.animation.core.Spring.DampingRatioLowBouncy,
                stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
            )
        )
    }
    val v = enter.value

    /*
     * background-position 200% → -200% 的等价换算。
     *
     * CSS：背景图宽 2W、容器 W，position 的百分比位移 = pct × (2W − W) = pct × W。
     * 所以 200% → 位移 +2W，-200% → 位移 −2W，整段行程 4W。
     * 渐变图覆盖 [offset, offset + 2W]，高光在图的 50% 处 = offset + W。
     * phase 0→1 时 offset 从 +2W 滑到 −2W，高光从 +3W 滑到 −W，即从右往左扫过。
     */
    val offset = totalW * (2f - 4f * phase)

    Row {
        var x = 0f
        phrase.forEachIndexed { i, ch ->
            /*
             * 局部进度：总进度折算成「已走过的秒数」，再减掉该字的错开量。
             * 0.56 是这一轮动画的大致时长（秒），0.025 是源码的 CASCADE_STAGGER，
             * 0.40 是单个字符自己的上浮时长。
             */
            val local = ((v * 0.56f - i * 0.025f) / 0.40f).coerceIn(0f, 1f)

            /*
             * 该字用的渐变：起点/终点取整行的位置，再减掉自己的 x 偏移，
             * 换到本字的局部坐标系。这样相邻字符的渐变严格接得上，整行一道光。
             */
            val brush = androidx.compose.ui.graphics.Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to base,
                    0.30f to base,   // muted-foreground 30%
                    0.50f to hot,    // foreground 50%
                    0.70f to base,   // muted-foreground 70%
                    1.00f to base,
                ),
                start = androidx.compose.ui.geometry.Offset(offset - x, 0f),
                end = androidx.compose.ui.geometry.Offset(offset + 2f * totalW - x, 0f),
            )

            Text(
                ch.toString(),
                style = textStyle.copy(brush = brush),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.graphicsLayer {
                    alpha = local
                    /* y 100% → 0%：从下方浮上来 */
                    translationY = (1f - local) * 8f
                },
            )
            x += charWidths[i]
        }
    }
}

/**
 * 左侧的 ASCII 线条加载器 —— 按源码里的 `Loader variant="ascii-line"` 原样实现。
 *
 * ═══ 源码（不是猜的） ═══
 *
 *   s0 = {
 *     "ascii-line": ["|", "/", "-", "\\"],     ← 就这四个字符循环
 *     ...
 *   }
 *   function RM({ variant = "spinner", size = 32, speed = 1, label }) {
 *     return (
 *       <span className="inline-flex items-center justify-center text-foreground">
 *         {s0[variant] && <OM frames={s0[variant]} size={size} speed={speed} />}
 *       </span>
 *     )
 *   }
 *   用法：<Loader variant="ascii-line" size={14} speed={0.8} label="Reasoning" />
 *
 * ═══ 我之前错在哪 ═══
 *
 * 上一版我凭「ascii-line」这个名字自己臆想成一排制块字符的波峰横向扫动
 * （▁▂▃▄▅▆▇ 那种）。源码里根本没有这回事 —— 它就是把 `|` `/` `-` `\`
 * 四个字符轮流显示，最朴素的那个旋转指示符。用户说「谁要这种波峰」是对的，
 * 那不是复刻，是我编的。
 *
 * ═══ 尺寸与节奏 ═══
 *
 *  · 字符尺寸 14（源码 size={14}），用等宽字体保证四帧宽度一致 ——
 *    比例字体下 `|` 比 `-` 窄，轮播时整行会左右抖。
 *  · 速度 0.8（源码 speed={0.8}）：基准每帧 100ms，speed 越大越快，
 *    所以实际每帧 100 / 0.8 = 125ms。
 *  · 颜色 text-foreground（近黑），不是灰色 —— 和右侧文字的基色区分开，
 *    原组件就是这么处理的。
 */
@Composable
private fun AsciiLineLoader() {
    val p = Tok
    /* 源码 s0["ascii-line"] 的四帧，顺序一字不差 */
    val frames = listOf("|", "/", "-", "\\")
    val speed = 0.8f
    val frameMs = (100f / speed).toLong()   // ≈125ms/帧

    var i by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(frameMs)
            i = (i + 1) % frames.size
        }
    }

    /*
     * 用固定宽度包一层：等宽字体下四帧本来就同宽，
     * 但不同 ROM 的等宽字体覆盖的字符可能不一致，
     * 固定 14dp 宽能保证轮播时右侧文字绝不左右移动。
     */
    Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
        Text(
            frames[i],
            style = txt(12f, 14f, mono = true),
            color = p.textPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}
