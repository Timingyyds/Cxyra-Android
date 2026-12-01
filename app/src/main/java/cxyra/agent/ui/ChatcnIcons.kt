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

package cxyra.agent.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * chatcn.dev 的描边图标（24×24，stroke 1.5，round cap/join）。
 * 路径数据直接取自 chatcn.dev.har 里的 SVG，用于 MCP 服务器管理等待办任务行。
 */
private fun strokeIcon(name: String, block: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) { block() }
    }.build()

val CcPlus: ImageVector by lazy {
    strokeIcon("CcPlus") {
        moveTo(5f, 12f)
        lineTo(19f, 12f)
        moveTo(12f, 5f)
        lineTo(12f, 19f)
    }
}

val CcChevronRight: ImageVector by lazy {
    strokeIcon("CcChevronRight") {
        moveTo(9.25f, 18f)
        lineTo(13.48f, 13.77f)
        arcTo(2.5f, 2.5f, 0f, false, false, 13.48f, 10.23f)
        lineTo(9.25f, 6f)
    }
}

val CcChevronDown: ImageVector by lazy {
    strokeIcon("CcChevronDown") {
        moveTo(6f, 9.25f)
        lineTo(10.23f, 13.48f)
        arcTo(2.5f, 2.5f, 0f, false, false, 13.77f, 13.48f)
        lineTo(18f, 9.25f)
    }
}

val CcCheck: ImageVector by lazy {
    strokeIcon("CcCheck") {
        moveTo(4.5f, 12.75f)
        lineTo(7.73f, 15.98f)
        arcTo(2.5f, 2.5f, 0f, false, false, 11.27f, 15.98f)
        lineTo(19.75f, 7.5f)
    }
}

val CcEllipsis: ImageVector by lazy {
    strokeIcon("CcEllipsis") {
        moveTo(4.9f, 12f)
        arcTo(0.6f, 0.6f, 0f, true, false, 6.1f, 12f)
        arcTo(0.6f, 0.6f, 0f, true, false, 4.9f, 12f)
        moveTo(11.4f, 12f)
        arcTo(0.6f, 0.6f, 0f, true, false, 12.6f, 12f)
        arcTo(0.6f, 0.6f, 0f, true, false, 11.4f, 12f)
        moveTo(17.9f, 12f)
        arcTo(0.6f, 0.6f, 0f, true, false, 19.1f, 12f)
        arcTo(0.6f, 0.6f, 0f, true, false, 17.9f, 12f)
    }
}

val CcKeyRound: ImageVector by lazy {
    strokeIcon("CcKeyRound") {
        moveTo(9.25f, 8.75f)
        arcTo(6f, 6f, 0f, true, false, 21.25f, 8.75f)
        arcTo(6f, 6f, 0f, true, false, 9.25f, 8.75f)
        moveTo(11f, 13f)
        lineTo(3.25f, 20.75f)
        moveTo(5.75f, 18.25f)
        lineTo(7.75f, 20.25f)
        moveTo(16f, 7.25f)
        arcTo(0.75f, 0.75f, 0f, true, false, 17.5f, 7.25f)
        arcTo(0.75f, 0.75f, 0f, true, false, 16f, 7.25f)
    }
}

val CcCircleX: ImageVector by lazy {
    strokeIcon("CcCircleX") {
        moveTo(3f, 12f)
        arcTo(9f, 9f, 0f, true, false, 21f, 12f)
        arcTo(9f, 9f, 0f, true, false, 3f, 12f)
        moveTo(9f, 9f)
        lineTo(15f, 15f)
        moveTo(15f, 9f)
        lineTo(9f, 15f)
    }
}

val CcRefreshCw: ImageVector by lazy {
    strokeIcon("CcRefreshCw") {
        moveTo(4.37f, 13.34f)
        arcTo(7.76f, 7.76f, 0f, false, true, 14.9f, 4.81f)
        moveTo(13.89f, 7.95f)
        lineTo(16.45f, 6.87f)
        arcTo(1.88f, 1.88f, 0f, false, false, 17.44f, 4.4f)
        lineTo(16.35f, 1.85f)
        moveTo(19.63f, 10.66f)
        arcTo(7.76f, 7.76f, 0f, false, true, 9.1f, 19.19f)
        moveTo(10.11f, 16.05f)
        lineTo(7.55f, 17.13f)
        arcTo(1.88f, 1.88f, 0f, false, false, 6.56f, 19.6f)
        lineTo(7.65f, 22.15f)
    }
}

val CcPower: ImageVector by lazy {
    strokeIcon("CcPower") {
        moveTo(16.88f, 6.04f)
        arcTo(8.5f, 8.5f, 0f, true, true, 7.12f, 6.04f)
        moveTo(12f, 2.75f)
        lineTo(12f, 11f)
    }
}

val CcX: ImageVector by lazy {
    strokeIcon("CcX") {
        moveTo(6f, 6f)
        lineTo(18f, 18f)
        moveTo(18f, 6f)
        lineTo(14.12f, 9.88f)
        moveTo(9.88f, 14.12f)
        lineTo(6f, 18f)
    }
}

val CcCopy: ImageVector by lazy {
    strokeIcon("CcCopy") {
        moveTo(11.5f, 9f)
        lineTo(18.5f, 9f)
        arcTo(2.5f, 2.5f, 0f, false, true, 21f, 11.5f)
        lineTo(21f, 18.5f)
        arcTo(2.5f, 2.5f, 0f, false, true, 18.5f, 21f)
        lineTo(11.5f, 21f)
        arcTo(2.5f, 2.5f, 0f, false, true, 9f, 18.5f)
        lineTo(9f, 11.5f)
        arcTo(2.5f, 2.5f, 0f, false, true, 11.5f, 9f)
        moveTo(6f, 15f)
        lineTo(5.5f, 15f)
        arcTo(2.5f, 2.5f, 0f, false, true, 3f, 12.5f)
        lineTo(3f, 5.5f)
        arcTo(2.5f, 2.5f, 0f, false, true, 5.5f, 3f)
        lineTo(12.5f, 3f)
        arcTo(2.5f, 2.5f, 0f, false, true, 15f, 5.5f)
        lineTo(15f, 6f)
    }
}

val CcArrowRight: ImageVector by lazy {
    strokeIcon("CcArrowRight") {
        moveTo(12.5f, 18.5f)
        lineTo(17.23f, 13.77f)
        arcTo(2.5f, 2.5f, 0f, false, false, 17.23f, 10.23f)
        lineTo(12.5f, 5.5f)
        moveTo(5f, 12f)
        lineTo(14f, 12f)
    }
}

val CcSearch: ImageVector by lazy {
    strokeIcon("CcSearch") {
        moveTo(4f, 10.75f)
        arcTo(6.75f, 6.75f, 0f, true, false, 17.5f, 10.75f)
        arcTo(6.75f, 6.75f, 0f, true, false, 4f, 10.75f)
        moveTo(15.75f, 15.75f)
        lineTo(20.25f, 20.25f)
    }
}

val CcTerminal: ImageVector by lazy {
    strokeIcon("CcTerminal") {
        moveTo(6f, 3f)
        lineTo(18f, 3f)
        arcTo(3f, 3f, 0f, false, true, 21f, 6f)
        lineTo(21f, 18f)
        arcTo(3f, 3f, 0f, false, true, 18f, 21f)
        lineTo(6f, 21f)
        arcTo(3f, 3f, 0f, false, true, 3f, 18f)
        lineTo(3f, 6f)
        arcTo(3f, 3f, 0f, false, true, 6f, 3f)
        moveTo(7.5f, 8.75f)
        lineTo(9.37f, 10.62f)
        arcTo(1.25f, 1.25f, 0f, false, true, 9.37f, 12.38f)
        lineTo(7.5f, 14.25f)
        moveTo(12.5f, 15.25f)
        lineTo(16.5f, 15.25f)
    }
}

val CcLock: ImageVector by lazy {
    strokeIcon("CcLock") {
        moveTo(7f, 10.5f)
        lineTo(17f, 10.5f)
        arcTo(3f, 3f, 0f, false, true, 20f, 13.5f)
        lineTo(20f, 18f)
        arcTo(3f, 3f, 0f, false, true, 17f, 21f)
        lineTo(7f, 21f)
        arcTo(3f, 3f, 0f, false, true, 4f, 18f)
        lineTo(4f, 13.5f)
        arcTo(3f, 3f, 0f, false, true, 7f, 10.5f)
        moveTo(8f, 7.5f)
        lineTo(8f, 7f)
        arcTo(4f, 4f, 0f, false, true, 12f, 3f)
        arcTo(4f, 4f, 0f, false, true, 16f, 7f)
        lineTo(16f, 7.5f)
    }
}

/** 下拉选择器：上下双箭头（比单个小箭头更明确，也更大一点） */
val CcSelector: ImageVector by lazy {
    strokeIcon("CcSelector") {
        moveTo(8f, 9f)
        lineTo(12f, 5f)
        lineTo(16f, 9f)
        moveTo(8f, 15f)
        lineTo(12f, 19f)
        lineTo(16f, 15f)
    }
}
