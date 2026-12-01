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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.IcArchive
import cxyra.agent.ui.IcCode
import cxyra.agent.ui.IcDatabase
import cxyra.agent.ui.IcFileText
import cxyra.agent.ui.IcFolderOpen
import cxyra.agent.ui.IcGlobe2

/**
 * 按文件扩展名映射图标。
 *
 * 全部是 Lucide 风格的 24dp 线性图标（stroke=2、圆头圆角），
 * 与工作区面板里 IcFolderOpen / IcFileText 完全同一套视觉，
 * 所以树里文件夹和各类文件放在一起是统一的。
 */
object FileTypeIcons {

    /** 文件类别：决定图标，也决定预览方式。 */
    enum class Kind {
        FOLDER, IMAGE, VIDEO, AUDIO, CODE, MARKUP, DOC, SHEET, SLIDES, PDF, ARCHIVE, BINARY, TEXT
    }

    /** 扩展名 → 类别。 */
    fun kindOf(name: String, isDir: Boolean): Kind {
        if (isDir) return Kind.FOLDER
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png", "jpg", "jpeg", "webp", "gif", "bmp", "ico", "heic", "avif" -> Kind.IMAGE
            "mp4", "webm", "mkv", "mov", "3gp", "avi", "m4v" -> Kind.VIDEO
            "mp3", "wav", "ogg", "flac", "aac", "m4a", "opus" -> Kind.AUDIO
            "kt", "kts", "java", "py", "js", "mjs", "cjs", "ts", "tsx", "jsx",
            "c", "cc", "cpp", "h", "hpp", "go", "rs", "rb", "php", "swift",
            "sh", "bash", "zsh", "gradle", "json", "xml", "yml", "yaml", "toml",
            "css", "scss", "less", "sql", "kt", "dart", "lua" -> Kind.CODE
            "html", "htm", "xhtml", "svg", "vue", "svelte" -> Kind.MARKUP
            "md", "markdown", "txt", "log", "csv", "rtf" -> Kind.TEXT
            "doc", "docx", "pages", "odt" -> Kind.DOC
            "xls", "xlsx", "numbers", "ods" -> Kind.SHEET
            "ppt", "pptx", "key", "odp" -> Kind.SLIDES
            "pdf" -> Kind.PDF
            "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "jar", "apk", "aab" -> Kind.ARCHIVE
            "so", "dex", "onnx", "bin", "dat", "db", "sqlite", "ttf", "otf" -> Kind.BINARY
            else -> Kind.TEXT
        }
    }

    /** 类别 → 图标。 */
    fun iconFor(kind: Kind): ImageVector = when (kind) {
        Kind.FOLDER -> IcFolderOpen
        Kind.IMAGE -> IcImage
        Kind.VIDEO -> IcVideo
        Kind.AUDIO -> IcMusic
        Kind.CODE -> IcCode
        Kind.MARKUP -> IcGlobe2
        Kind.DOC -> IcFileText
        Kind.SHEET -> IcSheet
        Kind.SLIDES -> IcSlides
        Kind.PDF -> IcFilePdf
        Kind.ARCHIVE -> IcArchive
        Kind.BINARY -> IcDatabase
        Kind.TEXT -> IcFileText
    }

    /** 类别 → 主题色（不同类型一眼区分）。 */
    fun tintFor(kind: Kind, iconPrimary: Color, iconSecondary: Color): Color = when (kind) {
        Kind.FOLDER -> iconPrimary
        Kind.IMAGE -> Color(0xFF8B5CF6)
        Kind.VIDEO -> Color(0xFFEC4899)
        Kind.AUDIO -> Color(0xFFF59E0B)
        Kind.CODE -> Color(0xFF2563EB)
        Kind.MARKUP -> Color(0xFF06B6D4)
        Kind.DOC -> Color(0xFF3B82F6)
        Kind.SHEET -> Color(0xFF16A34A)
        Kind.SLIDES -> Color(0xFFEA580C)
        Kind.PDF -> Color(0xFFDC2626)
        Kind.ARCHIVE -> Color(0xFFA855F7)
        Kind.BINARY -> Color(0xFF6B7280)
        Kind.TEXT -> iconSecondary
    }

    /** 是否可以用内置 WebView 渲染（HTML / SVG / JSX）。 */
    fun isWebRenderable(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("html", "htm", "xhtml", "svg", "jsx", "tsx", "vue", "svelte")
    }
}

/* ═══════════════════ 本文件专用的 Lucide 图标 ═══════════════════
 * 与 ui/Icons*.kt 里生成的图标同样的构造方式（stroke 线性），
 * 放在这里避免去改动脚本生成的 Icons.kt。
 */

private fun lucide(name: String, vararg paths: String): ImageVector = ImageVector.Builder(
    name = name, defaultWidth = 24.dp, defaultHeight = 24.dp,
    viewportWidth = 24f, viewportHeight = 24f,
).apply {
    paths.forEach { d ->
        addPath(
            pathData = addPathNodes(d),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
}.build()

/** 图片：方框 + 山 + 太阳 */
val IcImage: ImageVector by lazy {
    lucide(
        "IcImage",
        "M3 5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z",
        "m3 16 5-5a2 2 0 0 1 3 0l4 4 2-2a2 2 0 0 1 3 0l4 4",
        "M8.5 9.5h.01",
    )
}

/** 视频：方框 + 播放三角 */
val IcVideo: ImageVector by lazy {
    lucide(
        "IcVideo",
        "M3 5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z",
        "m10 8 6 4-6 4Z",
    )
}

/** 音频：音符 */
val IcMusic: ImageVector by lazy {
    lucide(
        "IcMusic",
        "M9 18V5l12-2v13",
        "M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z",
        "M21 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z",
    )
}

/** 表格：表格线 */
val IcSheet: ImageVector by lazy {
    lucide(
        "IcSheet",
        "M3 3h18v18H3Z",
        "M3 9h18",
        "M3 15h18",
        "M9 3v18",
        "M15 3v18",
    )
}

/** 幻灯片：屏幕 + 底座 */
val IcSlides: ImageVector by lazy {
    lucide(
        "IcSlides",
        "M3 4h18v12H3Z",
        "M12 16v4",
        "M9 20h6",
        "M7.5 8h4",
        "M7.5 11h7",
    )
}

/** PDF：带折角的文件 + 内部线条 */
val IcFilePdf: ImageVector by lazy {
    lucide(
        "IcFilePdf",
        "M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z",
        "M14 2v4a2 2 0 0 0 2 2h4",
        "M8 13h8",
        "M8 17h5",
    )
}

/** 播放：实心三角（Lucide play） */
val IcPlay: ImageVector by lazy {
    lucide("IcPlay", "m6 4 14 8-14 8Z")
}

/** 暂停：两条竖线（Lucide pause） */
val IcPause: ImageVector by lazy {
    lucide(
        "IcPause",
        "M8 5v14",
        "M16 5v14",
    )
}

/** 实心右三角：文件夹展开箭头（比 chevron 更醒目） */
val IcTriangleRight: ImageVector by lazy {
    ImageVector.Builder(
        name = "IcTriangleRight", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f,
    ).apply {
        addPath(
            pathData = addPathNodes("M8 5l11 7-11 7Z"),
            fill = SolidColor(Color.Black),
        )
    }.build()
}

/** 解压：向下箭头进入盒子 */
val IcUnzip: ImageVector by lazy {
    lucide(
        "IcUnzip",
        "M3 7h18v13H3Z",
        "M12 3v7",
        "m9 7 3 3 3-3",
        "M3 7 1.5 4h21L21 7",
    )
}

/** 重做：IcUndo 的水平镜像（用 scaleX=-1 渲染，这里给个占位定义避免重复） */
val IcRedo: ImageVector by lazy {
    lucide(
        "IcRedo",
        "M9 14 4 9l5-5",
        "M4 9h10.5a5.5 5.5 0 0 1 0 11H11",
    )
}