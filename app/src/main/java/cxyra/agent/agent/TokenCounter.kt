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