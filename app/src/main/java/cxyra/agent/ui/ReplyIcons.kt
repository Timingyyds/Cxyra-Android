package cxyra.agent.ui

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.vector.ImageVector

/** emoji -> Lucide 图标运行时映射（assets/emoji_icons.json + LucideIcons 全量库）。 */
object ReplyIcons {
    private var emojiMap: Map<String, ImageVector> = emptyMap()

    fun init(context: Context) {
        runCatching {
            val json = context.assets.open("emoji_icons.json").bufferedReader().use { it.readText() }
            val arr = org.json.JSONArray(json)
            val m = mutableMapOf<String, ImageVector>()
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                val emoji = pair.optString(0)
                val name = pair.optString(1)
                LucideIcons[name]?.let { m[emoji] = it }
            }
            emojiMap = m
        }
    }

    /** 最长优先匹配：从 text 的 index 处找到可替换的 emoji，返回 (emoji, icon)。 */
    fun matchAt(text: String, index: Int): Pair<String, ImageVector>? {
        for ((emoji, vec) in emojiMap) {
            if (text.startsWith(emoji, index)) return emoji to vec
        }
        return null
    }

    fun size(): Int = emojiMap.size
}
