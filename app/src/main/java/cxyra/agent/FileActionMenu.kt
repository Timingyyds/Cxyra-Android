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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.IcArchive
import cxyra.agent.ui.IcTrash
import cxyra.agent.ui.IcTerminal2
import cxyra.agent.ui.IcFilePen
import cxyra.agent.ui.IcXL
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 长按文件 / 文件夹弹出的操作菜单。
 *
 * 动作随类型变化：
 *  - 普通条目：删除、压缩
 *  - 压缩包：删除、解压、浏览包内内容
 */
@Composable
fun FileActionMenu(
    file: File,
    isDir: Boolean,
    anchorX: androidx.compose.ui.unit.Dp = 0.dp,
    anchorY: androidx.compose.ui.unit.Dp = 0.dp,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
    onChanged: () -> Unit,
    onOpenArchive: (File) -> Unit,
) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    var busy by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    /* 重命名输入态 */
    var renameMode by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf(file.name) }

    val isArchive = !isDir && isZipLike(file)

    /* 展开动画：0→1 驱动透明度与缩放 */
    val appear = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        appear.animateTo(1f, androidx.compose.animation.core.tween(160))
    }

    /*
     * 从文件行的**左下角**展开：
     * x 对齐文件行左侧（anchorX 是文件名起点，往前退到行首），
     * y 落在该行下方（anchorY 是该行高度 + 少量间距）。
     */
    androidx.compose.ui.window.Popup(
        alignment = Alignment.TopStart,
        offset = androidx.compose.ui.unit.IntOffset(
            with(androidx.compose.ui.platform.LocalDensity.current) {
                (anchorX - 4.dp).roundToPx()
            }.coerceAtLeast(0),
            with(androidx.compose.ui.platform.LocalDensity.current) { anchorY.roundToPx() },
        ),
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .graphicsLayer {
                    val e = appear.value
                    alpha = e
                    scaleX = 0.90f + 0.10f * e
                    scaleY = 0.90f + 0.10f * e
                    /* 从左上角展开，和「左下角弹出」的视觉起点一致 */
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                }
                .width(196.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(p.bgPrimary)
                .border(1.dp, p.border, RoundedCornerShape(14.dp))
                .padding(vertical = 8.dp)
        ) {
            /* 标题：文件名 */
            Text(
                file.name,
                style = txt(12f, 17f, androidx.compose.ui.text.font.FontWeight.Medium),
                color = p.textPrimary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 6.dp)
            )

            if (hint.isNotBlank()) {
                Text(
                    hint, style = txt(10f, 14f), color = Accent500,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                )
            }

            if (busy.isNotBlank()) {
                Text(
                    busy, style = txt(10.5f, 15f), color = p.textTertiary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            /* 压缩包：解压 / 浏览 */
            if (isArchive) {
                ActionRow(
                    icon = IcUnzip,
                    label = if (en) "Extract here" else "解压到当前目录",
                    tint = Color(0xFF16A34A),
                ) {
                    busy = if (en) "Extracting…" else "解压中…"
                    val target = FileArchiver.extractTo(file)
                    busy = ""
                    if (target != null) {
                        hint = if (en) "Extracted: ${target.name}" else "已解压：${target.name}"
                        onChanged()
                    } else {
                        hint = if (en) "Extract failed" else "解压失败"
                    }
                }
                ActionRow(
                    icon = IcArchive,
                    label = if (en) "Browse archive" else "浏览压缩包内容",
                    tint = Color(0xFFA855F7),
                ) {
                    onOpenArchive(file)
                }
            }

            /* 压缩（文件夹和普通文件都能压） */
            if (!isArchive) {
                ActionRow(
                    icon = IcArchive,
                    label = if (en) "Compress to zip" else "压缩为 zip",
                    tint = Color(0xFFA855F7),
                ) {
                    busy = if (en) "Compressing…" else "压缩中…"
                    val out = FileArchiver.zip(file)
                    busy = ""
                    if (out != null) {
                        hint = if (en) "Created: ${out.name}" else "已生成：${out.name}"
                        onChanged()
                    } else {
                        hint = if (en) "Compress failed" else "压缩失败"
                    }
                }
            }

            /* 设为可执行：自动检测 shebang / 扩展名，是脚本才允许 */
            if (!isDir) {
                val alreadyExec = ExecutableSupport.isExecutable(file)
                ActionRow(
                    icon = IcTerminal2,
                    label = if (alreadyExec) {
                        if (en) "Already executable" else "已是可执行文件"
                    } else if (en) "Mark executable" else "设为可执行",
                    tint = Color(0xFF2563EB),
                ) {
                    if (alreadyExec) {
                        hint = "该文件已可执行（${ExecutableSupport.interpreterLabel(file)}）"
                    } else {
                        val detected = ExecutableSupport.shebangOf(file) != null ||
                            ExecutableSupport.isExecutableExtension(file.name)
                        if (!detected) {
                            hint = "不是脚本（没有 shebang 也不是已知脚本后缀），未修改"
                        } else if (ExecutableSupport.makeExecutable(file)) {
                            hint = "已设为可执行（${ExecutableSupport.interpreterLabel(file)}）"
                            onChanged()
                        } else {
                            hint = "设置失败"
                        }
                    }
                }
            }

            /* 重命名 */
            if (!renameMode) {
                ActionRow(
                    icon = IcFilePen,
                    label = if (en) "Rename" else "重命名",
                    tint = Color(0xFF6B7280),
                ) { renameMode = true; renameDraft = file.name }
            } else {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it },
                        singleLine = true,
                        textStyle = txt(11f, 15f).copy(color = p.textPrimary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent500),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.bgSecondary)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PillText("确定", Accent500, true) {
                            val newName = renameDraft.trim()
                            when {
                                newName.isEmpty() || newName == file.name -> renameMode = false
                                newName.contains('/') -> hint = "名称不能包含 /"
                                else -> {
                                    val ok = runCatching {
                                        file.renameTo(File(file.parentFile, newName))
                                    }.getOrDefault(false)
                                    if (ok) { renameMode = false; onChanged() }
                                    else hint = "重命名失败（可能已存在同名文件）"
                                }
                            }
                        }
                        PillText("取消", p.textSecondary, false) { renameMode = false }
                    }
                }
            }

            if (!confirmDelete) {
                ActionRow(
                    icon = IcTrash,
                    label = if (en) "Delete" else "删除",
                    tint = Color(0xFFDC2626),
                ) { confirmDelete = true }
            } else {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    Text(
                        if (isDir) {
                            if (en) "Delete this folder and everything inside?"
                            else "删除这个文件夹及其中全部内容？"
                        } else {
                            if (en) "Delete this file?" else "删除这个文件？"
                        },
                        style = txt(10.5f, 15f), color = p.textSecondary
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PillText(if (en) "Delete" else "确认删除", Color(0xFFDC2626), true) {
                            val ok = runCatching {
                                if (isDir) file.deleteRecursively() else file.delete()
                            }.getOrDefault(false)
                            if (ok) onDeleted() else hint = if (en) "Delete failed" else "删除失败"
                        }
                        PillText(if (en) "Cancel" else "取消", p.textSecondary, false) {
                            confirmDelete = false
                        }
                    }
                }
            }

            Spacer(Modifier.width(1.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clickable { onDismiss() }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (en) "Cancel" else "取消",
                    style = txt(11f, 15f), color = p.textTertiary
                )
            }
        }
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    val p = Tok
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        androidx.compose.foundation.Image(
            rememberVectorPainter(icon), null,
            Modifier.size(16.dp),
            colorFilter = ColorFilter.tint(tint)
        )
        Text(label, style = txt(11.5f, 16f), color = p.textPrimary)
    }
}

@Composable
private fun PillText(label: String, color: Color, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (filled) color.copy(alpha = 0.12f) else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(label, style = txt(10.5f, 14f, androidx.compose.ui.text.font.FontWeight.Medium), color = color)
    }
}

/** 是否是可处理的压缩包（目前只支持 zip 系）。 */
fun isZipLike(f: File): Boolean {
    val e = f.extension.lowercase()
    return e in setOf("zip", "jar", "apk", "aar", "war")
}

/**
 * 压缩 / 解压实现（纯 JDK，无第三方依赖）。
 */
object FileArchiver {

    /**
     * 把文件或目录打成同名 zip，输出到同目录。
     * @return 生成的 zip；失败返回 null。
     */
    fun zip(src: File): File? = runCatching {
        val base = src.name.substringBeforeLast('.', src.name)
        var out = File(src.parentFile, "$base.zip")
        var n = 1
        while (out.exists()) out = File(src.parentFile, "$base(${n++}).zip")

        ZipOutputStream(FileOutputStream(out).buffered()).use { zos ->
            if (src.isDirectory) {
                val rootLen = src.absolutePath.length + 1
                src.walkTopDown().forEach { f ->
                    if (f == src) return@forEach
                    val rel = f.absolutePath.substring(rootLen).replace('\\', '/')
                    if (f.isDirectory) {
                        zos.putNextEntry(ZipEntry("$rel/"))
                        zos.closeEntry()
                    } else {
                        zos.putNextEntry(ZipEntry(rel))
                        f.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            } else {
                zos.putNextEntry(ZipEntry(src.name))
                src.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        out
    }.getOrNull()

    /**
     * 解压到同名目录（已存在则追加序号），返回目标目录。
     * @return 解压目录；失败返回 null。
     */
    fun extractTo(zipFile: File): File? = runCatching {
        val base = zipFile.name.substringBeforeLast('.', zipFile.name)
        var dest = File(zipFile.parentFile, base)
        var n = 1
        while (dest.exists()) dest = File(zipFile.parentFile, "$base(${n++})")
        dest.mkdirs()

        ZipInputStream(FileInputStream(zipFile).buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                // 防目录穿越：拒绝 ../ 越权路径
                val name = entry.name.replace('\\', '/')
                if (!name.contains("../") && !name.startsWith("/")) {
                    val target = File(dest, name)
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).buffered().use { zis.copyTo(it) }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        dest
    }.getOrNull()

    /** 读取 zip 内的条目名列表（用于浏览包内内容）。 */
    fun listEntries(zipFile: File, limit: Int = 3000): List<String> = runCatching {
        val out = ArrayList<String>()
        ZipInputStream(FileInputStream(zipFile).buffered()).use { zis ->
            var e = zis.nextEntry
            while (e != null && out.size < limit) {
                out.add(e.name)
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        out
    }.getOrDefault(emptyList())

    /** 从 zip 中读出单个条目的文本内容（预览用，限制体积）。 */
    fun readEntry(zipFile: File, entryName: String, maxBytes: Int = 600_000): String? = runCatching {
        ZipInputStream(FileInputStream(zipFile).buffered()).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                if (e.name == entryName) {
                    val buf = ByteArray(maxBytes)
                    var total = 0
                    while (total < maxBytes) {
                        val r = zis.read(buf, total, maxBytes - total)
                        if (r <= 0) break
                        total += r
                    }
                    val text = String(buf, 0, total, Charsets.UTF_8)
                    return@runCatching if (text.contains('\u0000')) null else text
                }
                zis.closeEntry()
                e = zis.nextEntry
            }
            null
        }
    }.getOrNull()
}