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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Body2Medium
import cxyra.agent.ui.IcFileText
import cxyra.agent.ui.IcImage
import cxyra.agent.ui.IcXL
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt

data class Attachment(
    val uri: Uri,
    val name: String,
    val size: Long,
    val isImage: Boolean,
    /**
     * 应用私有目录里的持久副本（绝对路径）。
     *
     * 系统给我们的 content:// uri 只是临时授权：进程重启后失效，
     * 原文件也可能被清理。要「重启后图片还在」，必须在发送时把字节复制到
     * files/attachments/ 下，之后一律读这个路径。
     * 为空表示还没落盘（刚选中、尚未发送）。
     */
    val localPath: String? = null,
)

object AttachmentIO {

    /** 附件私有目录根：files/attachments */
    private fun rootDir(context: Context): java.io.File =
        java.io.File(context.filesDir, "attachments").apply { mkdirs() }

    /**
     * 把附件的字节复制进私有目录，返回带 [Attachment.localPath] 的副本。
     *
     * 文件名用「时间戳_随机_原名」避免同名覆盖，保留原始扩展名。
     * 复制失败时原样返回（宁可不持久化，也不要让发送失败）。
     */
    fun persist(context: Context, att: Attachment, group: String = "shared"): Attachment {
        if (!att.localPath.isNullOrBlank() && java.io.File(att.localPath).exists()) return att
        return runCatching {
            val dir = java.io.File(rootDir(context), group).apply { mkdirs() }
            val safeName = att.name.replace(Regex("""[\\/:*?"<>|]"""), "_").takeLast(80)
            val dest = java.io.File(dir, "${System.currentTimeMillis()}_${att.name.hashCode().toString(16).take(6)}_$safeName")
            context.contentResolver.openInputStream(att.uri)?.use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            } ?: return@runCatching att
            if (!dest.exists() || dest.length() == 0L) return@runCatching att
            att.copy(localPath = dest.absolutePath, size = dest.length())
        }.getOrDefault(att)
    }

    /** 缩略图源：优先用持久副本，回退到 content uri。 */
    fun thumbUri(att: Attachment): Uri =
        att.localPath?.takeIf { java.io.File(it).exists() }
            ?.let { Uri.fromFile(java.io.File(it)) }
            ?: att.uri

    fun load(context: Context, uri: Uri, isImage: Boolean): Attachment {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "附件"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (c.moveToFirst()) {
                    if (ni >= 0) c.getString(ni)?.let { name = it }
                    if (si >= 0) size = c.getLong(si)
                }
            }
        }
        return Attachment(uri, name, size, isImage)
    }

    fun thumbnail(context: Context, att: Attachment, max: Int = 256): Bitmap? = runCatching {
        val src: java.io.File? = att.localPath?.takeIf { java.io.File(it).exists() }?.let { java.io.File(it) }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (src != null) BitmapFactory.decodeFile(src.absolutePath, bounds)
        else context.contentResolver.openInputStream(att.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > max || bounds.outHeight / sample > max) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        if (src != null) BitmapFactory.decodeFile(src.absolutePath, opts)
        else context.contentResolver.openInputStream(att.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()

    /** 兼容旧调用：直接传 uri。 */
    fun thumbnail(context: Context, uri: Uri, max: Int = 256): Bitmap? =
        thumbnail(context, Attachment(uri, "", 0, true), max)

    fun humanSize(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format("%.1f MB", bytes / 1024f / 1024f)
    }
}

/* ---------------- pending row, sits right above the composer ---------------- */

@Composable
fun PendingAttachments(state: AppState) {
    if (state.attachments.isEmpty()) return
    val p = Tok
    val context = androidx.compose.ui.platform.LocalContext.current

    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        state.attachments.forEach { item ->
            if (item.isImage) {
                val bmp = remember(item.uri, item.localPath) { AttachmentIO.thumbnail(context, item) }
                Box(Modifier.size(56.dp)) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.bgSecondary)
                            .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    ) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(56.dp)
                            )
                        } else {
                            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                                Icon(IcImage, 20.dp, p.iconSecondary)
                            }
                        }
                    }
                    RemoveBadge { state.attachments.remove(item) }
                }
            } else {
                Row(
                    Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.bgPrimary)
                        .border(1.dp, p.border, RoundedCornerShape(12.dp))
                        .padding(start = 8.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(p.bgSecondary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(IcFileText, 16.dp, p.iconSecondary)
                    }
                    Column(Modifier.width(110.dp)) {
                        Text(
                            item.name,
                            style = txt(12f, 16f),
                            color = p.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.size > 0) {
                            Text(AttachmentIO.humanSize(item.size), style = Body2Medium, color = p.textTertiary)
                        }
                    }
                    Box(
                        Modifier.size(20.dp).clip(CircleShape).clickable { state.attachments.remove(item) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(IcXL, 11.dp, p.iconTertiary)
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.RemoveBadge(remove: () -> Unit) {
    val p = Tok
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .padding(2.dp)
            .size(18.dp)
            .clip(CircleShape)
            .background(p.bgPrimary)
            .border(1.dp, p.border, CircleShape)
            .clickable { remove() },
        contentAlignment = Alignment.Center
    ) {
        Icon(IcXL, 10.dp, p.iconSecondary)
    }
}

/* ---------------- attachments inside the sent bubble ---------------- */

@Composable
fun BubbleAttachments(items: List<Attachment>) {
    if (items.isEmpty()) return
    val p = Tok
    val context = androidx.compose.ui.platform.LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.take(3).forEach { item ->
            if (item.isImage) {
                val bmp = remember(item.uri, item.localPath) { AttachmentIO.thumbnail(context, item) }
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.bgSecondary)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                ) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(52.dp)
                        )
                    }
                }
            } else {
                Row(
                    Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.bgSecondary)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(IcFileText, 14.dp, p.iconSecondary)
                    Text(
                        item.name,
                        style = txt(11f, 14f),
                        color = p.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(92.dp)
                    )
                }
            }
        }
    }
}
