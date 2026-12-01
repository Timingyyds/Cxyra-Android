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
