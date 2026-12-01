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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 分隔器类型：日期 / 未读 / 事件 / 回到这里。 */
enum class DividerVariant { DATE, UNREAD, EVENT, RESUME }

/**
 * 对话分隔器（按 chatcn conversation-divider 规格）：
 * 细线 + 居中短标签；日期用 Today / Yesterday / 星期+日+月；
 * 未读用蓝色信息色并在线上加小圆点；resume 用虚线；事件保持中性。
 */
@Composable
fun ConversationDivider(
    variant: DividerVariant,
    label: String,
    modifier: Modifier = Modifier,
    center: Boolean = true,
) {
    val p = Tok
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    val tone = when (variant) {
        DividerVariant.UNREAD -> Accent500
        else -> p.textTertiary
    }
    val lineColor = when (variant) {
        DividerVariant.UNREAD -> Accent500.copy(alpha = 0.35f)
        else -> p.border
    }

    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start
    ) {
        if (center) {
            Box(
                Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(lineColor)
            )
        }
        if (variant == DividerVariant.UNREAD) {
            Box(
                Modifier
                    .padding(horizontal = 6.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Accent500)
            )
        }
        Text(
            label,
            style = txt(10.5f, 14f, FontWeight.Medium),
            color = tone,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(lineColor)
        )
    }
}

/**
 * 日期标签格式化（与规格一致）：
 * 今天 / 昨天 / 星期 + 日 + 月；跨年才带年份；去掉地区格式里的逗号。
 */
fun formatDividerDate(at: Long, now: Long = System.currentTimeMillis()): String {
    val en = cxyra.agent.agent.AgentConfig.profileLanguage == "en"
    val zone = java.util.TimeZone.getTimeZone(cxyra.agent.agent.AgentConfig.timeZoneId)
    val cal = Calendar.getInstance(zone).apply { timeInMillis = at }
    val today = Calendar.getInstance(zone).apply { timeInMillis = now }
    val dayDiff = daysBetween(cal, today)

    if (dayDiff == 0) return if (en) "Today" else "今天"
    if (dayDiff == 1) return if (en) "Yesterday" else "昨天"

    val sameYear = cal.get(Calendar.YEAR) == today.get(Calendar.YEAR)
    val locale = if (en) Locale.ENGLISH else Locale.getDefault()
    val pattern = if (en) {
        if (sameYear) "EEE, MMM d" else "EEE, MMM d, yyyy"
    } else {
        if (sameYear) "M月d日 EEE" else "yyyy年M月d日 EEE"
    }
    return SimpleDateFormat(pattern, locale).apply { timeZone = zone }
        .format(Date(at))
        .replace(",", "")
}

private fun daysBetween(a: Calendar, b: Calendar): Int {
    val a0 = Calendar.getInstance(a.timeZone).apply {
        timeInMillis = a.timeInMillis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val b0 = Calendar.getInstance(b.timeZone).apply {
        timeInMillis = b.timeInMillis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    return ((b0.timeInMillis - a0.timeInMillis) / 86_400_000L).toInt()
}
