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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.BodyRegular
import cxyra.agent.ui.IcChevronDown
import cxyra.agent.ui.IcFileText
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

/**
 * 粘贴长文本的折叠。
 *
 * 输入框里粘贴段被替换成**一个**哨兵字符，显示时再把哨兵换成**一个**全角空格，
 * 因此变换前后长度 1:1 完全一致（[OffsetMapping.Identity]）：光标、选区、
 * 退格位置全部由 Compose 原生排版决定，不会再出现「竖条浮在图标中间」的错位。
 * 图标只是叠在那个空格的正上方。
 *
 * 按一次退格 = 删掉这一个字符 = 整段一起删掉，天然原子。
 * 发送时 [expand] 把哨兵按顺序还原成真实文本。
 */
internal object PastedText {
    /** 一次性粘贴超过 300 字 → 折叠成图标。 */
    const val PASTE_BLOCK_CHARS = 300

    /** 折叠占位字符（私用区，正常文本里不会出现）。 */
    const val SENTINEL = '\uF8FF'

    /** 哨兵显示成这个字符：全角空格，单字符宽度接近图标大小。 */
    const val GLYPH = '\u3000'

    fun countSentinels(text: String): Int = text.count { it == SENTINEL }

    /** 哨兵在文本中的下标（按出现顺序）。 */
    fun sentinelIndices(text: String): List<Int> =
        text.indices.filter { text[it] == SENTINEL }

    /** 把哨兵按顺序还原成真实文本；块不够时补空串。 */
    fun expand(text: String, blocks: List<String>): String {
        if (blocks.isEmpty()) return text
        val sb = StringBuilder()
        var i = 0
        for (c in text) {
            if (c == SENTINEL) {
                sb.append(blocks.getOrElse(i) { "" })
                i++
            } else sb.append(c)
        }
        return sb.toString()
    }

    /** 摘要：取第一段非空文本，单行超长截断。 */
    fun excerpt(text: String, limit: Int = 90): String {
        val firstLine = text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: return ""
        return if (firstLine.length <= limit) firstLine else firstLine.take(limit) + "…"
    }

    /** 一段正文：是否来自粘贴。 */
    data class Segment(val text: String, val isPaste: Boolean)

    /** 一次编辑：旧串从 [prefix] 起删掉 [removed] 个字符，替换成 [inserted]。 */
    data class Edit(val prefix: Int, val removed: Int, val inserted: String)

    /** 求 old→new 的最小编辑区间（公共前后缀之外的部分）。 */
    fun diff(old: String, new: String): Edit {
        val max = minOf(old.length, new.length)
        var p = 0
        while (p < max && old[p] == new[p]) p++
        var s = 0
        while (s < max - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
        return Edit(p, old.length - p - s, new.substring(p, new.length - s))
    }

    /** 按粘贴块把全文切成若干段（气泡渲染用）。 */
    fun segments(full: String, blocks: List<String>): List<Segment> {
        if (full.isEmpty() || blocks.isEmpty()) return listOf(Segment(full, false))
        val out = ArrayList<Segment>()
        var cursor = 0
        for (b in blocks) {
            if (b.isEmpty()) continue
            val idx = full.indexOf(b, cursor)
            if (idx < 0) continue
            if (idx > cursor) out.add(Segment(full.substring(cursor, idx), false))
            out.add(Segment(b, true))
            cursor = idx + b.length
        }
        if (cursor < full.length) out.add(Segment(full.substring(cursor), false))
        return out.ifEmpty { listOf(Segment(full, false)) }
    }
}

/**
 * 哨兵 → 全角空格的 1:1 变换。
 *
 * 长度不变、索引不变，所以用 [OffsetMapping.Identity]：
 * 光标落在哨兵前后与视觉位置完全一致，选区高亮也正好框住那个占位。
 */
internal class PasteGlyph : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val full = text.text
        if (full.indexOf(PastedText.SENTINEL) < 0) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val styled = buildAnnotatedString {
            for (c in full) {
                if (c == PastedText.SENTINEL) {
                    // 全角空格本身透明，图标叠在上面
                    withStyle(SpanStyle(color = Color.Transparent)) {
                        append(PastedText.GLYPH)
                    }
                } else append(c)
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }
}

private inline fun androidx.compose.ui.text.AnnotatedString.Builder.withStyle(
    style: SpanStyle,
    block: androidx.compose.ui.text.AnnotatedString.Builder.() -> Unit,
) {
    val start = pushStyle(style)
    block()
    pop(start)
}

/** 选区落在哨兵上时，扩成一个整字符（点一下就整块选中）。 */
internal fun snapSelection(text: String, range: TextRange): TextRange {
    val idx = PastedText.sentinelIndices(text)
    if (idx.isEmpty()) return range
    for (p in idx) {
        if (range.start == p || range.end == p || range.start == p + 1) return TextRange(p, p + 1)
    }
    return range
}

/* ════════════════════ 输入框：合拢成图标的输入框 ════════════════════ */

/**
 * 把粘贴段合拢成一个小 SVG 图标的输入框。
 *
 * 占位是**一个**全角空格字符（原生排版参与），图标按它的包围盒居中叠加，
 * 因此光标、选区、点选、退格位置都与视觉完全对齐。
 */
@Composable
internal fun PasteFoldField(
    value: String,
    onValueChange: (String) -> Unit,
    onExpand: (index: Int) -> Unit,
    textStyle: TextStyle,
    cursorBrush: androidx.compose.ui.graphics.Brush = SolidColor(Accent500),
    modifier: Modifier = Modifier,
    maxLines: Int = 6,
) {
    val p = Tok
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val sentinelCount = PastedText.countSentinels(value)
    val iconPx = with(LocalDensity.current) { 15.dp.toPx() }

    Box(modifier) {
        androidx.compose.foundation.text.BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = false,
            maxLines = maxLines,
            textStyle = textStyle,
            cursorBrush = cursorBrush,
            visualTransformation = PasteGlyph(),
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth(),
        )

        val lr = layout
        if (lr != null && sentinelCount > 0) {
            val positions = PastedText.sentinelIndices(value)
            val density = LocalDensity.current
            positions.forEachIndexed { i, idx ->
                if (idx >= lr.layoutInput.text.length) return@forEachIndexed
                val rect = runCatching { lr.getBoundingBox(idx) }.getOrNull()
                    ?: return@forEachIndexed
                // 图标中心对准占位字符的中心
                val cx = (rect.left + rect.right) / 2f
                val cy = (rect.top + rect.bottom) / 2f
                val half = iconPx / 2f
                Box(
                    Modifier
                        .offset(
                            x = with(density) { (cx - half).toDp() },
                            y = with(density) { (cy - half).toDp() },
                        )
                        .size(15.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    /*
                     * 这里**故意不加 clickable**。
                     *
                     * 用户明确要求：折叠成图标的粘贴内容不允许被点开。
                     * 之前点了会调用 onExpand，把整段原文塞回输入框，
                     * 一个几百行的粘贴直接把输入区撑爆，还得手动删掉。
                     * 现在它就是个纯装饰标记 —— 内容已经完整发出去了，
                     * 想回看原文请看上面气泡或去历史里找，不要在这里展开。
                     */
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = rememberVectorPainter(IcFileText),
                        contentDescription = "已折叠的粘贴内容",
                        modifier = Modifier.size(14.dp),
                        colorFilter = ColorFilter.tint(Accent500),
                    )
                }
            }
        }
    }
}

/* ════════════════════ 气泡里的粘贴段 ════════════════════ */

/** 气泡内容：普通段落正文，粘贴段落折叠成图标 + 摘要（可展开看全文）。 */
@Composable
internal fun BubbleSegments(segments: List<PastedText.Segment>) {
    val p = Tok
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        segments.forEach { seg ->
            if (seg.isPaste) {
                BubblePasteInline(seg.text)
            } else if (seg.text.isNotBlank()) {
                Text(seg.text.trim(), style = BodyRegular, color = p.textPrimary)
            }
        }
    }
}

/**
 * 气泡里的单个粘贴段：只显示图标，**不可点击、不可展开**。
 *
 * 用户明确要求：不管在输入框、排队消息还是已发送的气泡里，
 * 这个折叠图标都不允许被自己展开。
 *
 * 原来的实现在这里挂了 clickable + AnimatedVisibility，点一下就把整段
 * 原文铺在对话里 —— 一次几百行的粘贴会瞬间占满整屏，把上下文全推走，
 * 而且很容易误触（图标才 16dp）。
 * 内容已经完整记录在会话里，需要原文应该去导出/历史里看，
 * 而不是在气泡里点开撑爆界面。
 */
@Composable
internal fun BubblePasteInline(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .padding(3.dp),
    ) {
        Image(
            painter = rememberVectorPainter(IcFileText),
            contentDescription = "已折叠的粘贴内容",
            modifier = Modifier.size(16.dp),
            colorFilter = ColorFilter.tint(Accent500),
        )
    }
}