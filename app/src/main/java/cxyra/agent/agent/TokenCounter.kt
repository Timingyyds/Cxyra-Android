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

package cxyra.agent.agent

import com.knuddels.jtokkit.Encodings
import com.knuddels.jtokkit.api.Encoding
import com.knuddels.jtokkit.api.EncodingType

/**
 * 精确 token 计数：使用 tiktoken 的 cl100k_base 编码（JVM 实现 jtokkit）。
 * 与上游 astrbot_plugin_content_info 的统计口径一致：统计「整个对话」的历史，
 * 而不是累计 API 消耗；无法加载编码器时回退到启发式估算。
 */
object TokenCounter {

    private val encoding: Encoding? by lazy {
        runCatching {
            Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.CL100K_BASE)
        }.getOrNull()
    }

    val precise: Boolean get() = encoding != null

    fun count(text: String): Int {
        if (text.isEmpty()) return 0
        val enc = encoding ?: return estimateTokens(text)
        return runCatching { enc.countTokens(text) }.getOrDefault(estimateTokens(text))
    }
}