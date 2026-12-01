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
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import cxyra.agent.ui.BodyMedium
import cxyra.agent.ui.Caption2Medium
import cxyra.agent.ui.IcChevronDownL
import cxyra.agent.ui.IcDownload
import cxyra.agent.ui.IcExternalLink
import cxyra.agent.ui.IcFileArchive
import cxyra.agent.ui.IcFilePen
import cxyra.agent.ui.IcFileText
import cxyra.agent.ui.IcImage
import androidx.compose.ui.graphics.vector.ImageVector
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

data class Source(
    val letter: String,
    val domain: String,
    val title: String,
    val url: String,
)

val DEMO_SOURCES = listOf(
    Source("e", "emilkowal.ski", "Great animations feel fast", "https://emilkowal.ski/ui"),
    Source("w", "web.dev", "Animating with transform and opacity", "https://web.dev/animations"),
    Source("m", "mdn", "prefers-reduced-motion", "https://developer.mozilla.org"),
    Source("m", "mdn", "classList.toggle", "https://developer.mozilla.org"),
)

private val TileBg = Color(0xFFEFEFF1)
private val TileFg = Color(0xFF6B6B6B)

/**
 * AI citations: inline source chips inside the conclusion, then a collapsed
 * "N sources" row of overlapping favicon tiles that expands into the full list.
 */
@Composable
fun CitationsBlock(
    text: String,
    sources: List<Source> = emptyList(),
    artifacts: List<Artifact> = emptyList(),
    showInline: Boolean = true,
) {
    val p = Tok
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        /* 正文统一走排版引擎：带来源/产物时也必须解析 Markdown，
           否则 **加粗**、- 列表、`代码` 会原样露出来（这是之前最难看的来源） */
        FormattedAnswer(
            text = text,
            base = cxyra.agent.ui.BodyRegular,
            color = if (p.isDark) p.textSecondary else p.textPrimary,
        )

        /* sources summary */
        Row(
            Modifier
                .clip(CircleShape)
                .clickable { open = !open }
                .padding(vertical = 3.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(Modifier.height(18.dp)) {
                sources.forEachIndexed { i, src ->
                    Box(
                        Modifier
                            .offset(x = (i * 12).dp, y = 0.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(TileBg)
                            .border(1.5.dp, Color.White, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            src.letter,
                            style = txt(9f, 11f, FontWeight.Medium),
                            color = TileFg
                        )
                    }
                }
            }
            Box(Modifier.width((sources.size * 12 + 6).dp))
            Text(
                buildString {
                    append("${sources.size} 个来源")
                    if (artifacts.isNotEmpty()) append(" · ${artifacts.size} 个产物")
                },
                style = txt(11.5f, 16f),
                color = p.textTertiary,
                maxLines = 1
            )
            Box(
                Modifier.graphicsLayer {
                    rotationZ = if (open) 0f else -90f
                }
            ) {
                Icon(IcChevronDownL, 12.dp, p.textTertiary)
            }
        }

        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(180)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(120))
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .background(p.bgPrimary)
            ) {
                sources.forEachIndexed { i, src ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                // 来源按「设置 → 链接打开方式」打开（内置浏览器 / 系统浏览器）
                                if (src.url.isNotBlank()) cxyra.agent.LinkOpen.open(ctx, src.url)
                            }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(TileBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(src.letter, style = txt(9.5f, 11f, FontWeight.Medium), color = TileFg)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                src.domain,
                                style = txt(11.5f, 15f, FontWeight.Medium),
                                color = p.textPrimary,
                                maxLines = 1
                            )
                            Text(
                                src.title,
                                style = txt(10.5f, 14f),
                                color = p.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(IcExternalLink, 11.dp, p.iconTertiary)
                    }
                }
                artifacts.forEachIndexed { i, item ->
                    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { item.path?.let { openDeliverable(ctx, it) } }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(TileBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(artifactGlyph(item.kind), 10.dp, TileFg)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.name,
                                style = txt(11.5f, 15f, FontWeight.Medium, mono = true),
                                color = p.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(item.meta, style = txt(10.5f, 14f), color = p.textTertiary, maxLines = 1)
                                if ((item.add ?: 0) > 0) Text(
                                    "+${item.add}", style = txt(10f, 13f, mono = true),
                                    color = cxyra.agent.ui.DiffPlus
                                )
                                if ((item.del ?: 0) > 0) Text(
                                    "−${item.del}", style = txt(10f, 13f, mono = true),
                                    color = cxyra.agent.ui.DiffMinus
                                )
                            }
                        }
                        Icon(IcExternalLink, 11.dp, p.iconTertiary)
                    }
                }
            }
        }
    }
}

/** The conclusion paragraph with the source chips truly inline in the text flow. */
@Composable
private fun CitationParagraph(text: String, sources: List<Source>) {
    val p = Tok
    val annotated = buildAnnotatedString {
        append(text)
        append("\u00A0")
        sources.forEachIndexed { i, src ->
            appendInlineContent("cite$i", "[${src.domain}]")
            append("\u00A0")
        }
    }
    val inline = sources.mapIndexed { i, src ->
        "cite$i" to InlineTextContent(
            Placeholder(
                width = ((30f + src.domain.length * 5.4f) / 14f).em,
                height = (18f / 14f).em,
                placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
            )
        ) { InlineChip(src) }
    }.toMap()

    BasicText(
        text = annotated,
        style = cxyra.agent.ui.BodyRegular.copy(color = if (p.isDark) p.textSecondary else p.textPrimary),
        inlineContent = inline
    )
}

@Composable
private fun InlineChip(src: Source) {
    Row(
        Modifier
            .height(18.dp)
            .clip(CircleShape)
            .background(TileBg)
            .padding(start = 2.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier.size(14.dp).clip(CircleShape).background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            Text(src.letter, style = txt(8f, 10f, FontWeight.Medium), color = TileFg)
        }
        Text(src.domain, style = txt(10.5f, 14f), color = TileFg, maxLines = 1)
    }
}

private fun artifactGlyph(kind: ArtifactKind): ImageVector = when (kind) {
    ArtifactKind.Code -> IcFileText
    ArtifactKind.Styles -> IcFilePen
    ArtifactKind.Archive -> IcFileArchive
    ArtifactKind.Image -> IcImage
}
