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

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * 任务状态通知：开始、完成、提前停止都在右上角提示。
 *
 * 和 TurnForegroundService 那条「后台保活」常驻通知分开：
 *  · keepalive channel 是 LOW，只表示进程还活着，不弹、不响；
 *  · 本通道是 HIGH，用于真正需要用户注意的任务状态，支持 heads-up 横幅。
 *
 * 不依赖小窗，也不抢界面：用户切到任何 App 都能从右上角看到结果。
 */
object TaskNotifier {
    private const val CHANNEL = "cxyra.task.status"
    private const val START_ID = 0x4351
    private const val END_ID = 0x4352

    /** 同时运行的任务数（多个对话可并行，不能用布尔值互相抵消）。 */
    private var activeCount = 0

    @Synchronized
    fun start(ctx: Context, state: AppState? = null) {
        val app = ctx.applicationContext
        /*
         * 普通执行阶段不再弹“任务开始”横幅，也不发系统状态通知。
         * 用户此时看聊天框左上角的思考动画即可知道 AI 正在运行。
         * 这里只登记并行任务数，留给 finish() 做完成/停止提示和计数收尾。
         */
        activeCount++
    }

    @Synchronized
    fun finish(ctx: Context, finalText: String, aborted: Boolean, state: AppState? = null) {
        val app = ctx.applicationContext
        ensureChannel(app)
        // 防止重复回调把计数减成负数，或同一轮弹两次“完成”。
        if (activeCount <= 0) return
        activeCount--

        val summary = finalText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .firstOrNull()
            ?.take(72)
            .orEmpty()
        val endTitle = if (aborted) "任务已提前停止" else "任务完成"
        val endText = when {
            aborted -> "本轮没有继续执行，可回到对话查看或重试"
            summary.isNotBlank() -> summary
            else -> "AI 已结束本轮处理，可回到对话查看结果"
        }
        /*
         * 程序内右上角结果横幅：正常完成和提前停止都显示。
         * 后台任务也是同一个 onTurnEnd 回调，所以不会只在主界面显示。
         */
        if (state != null && MainActivity.isForeground) {
            state.notify(endTitle, endText, if (aborted) "warn" else "success")
        } else {
            TaskToastOverlay.show(app, endTitle, endText)
        }
        notify(
            app,
            END_ID,
            endTitle,
            endText,
            ongoing = false,
        )
        /*
         * 并行任务只做内部计数，不再发“任务仍在进行”横幅。
         * 执行期间的反馈统一由聊天框左上角的思考动画承担。
         */
    }

    @Synchronized
    fun cancel(ctx: Context) {
        activeCount = 0
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching { nm?.cancel(START_ID) }
    }

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "任务状态", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "AI 任务开始、完成或提前停止时提醒"
                setShowBadge(false)
                enableVibration(false)
                // 不播放提示音，但保留高优先级 heads-up 横幅，避免突然出声吓人。
                setSound(null, null)
            }
        )
    }

    private fun notify(
        ctx: Context,
        id: Int,
        title: String,
        text: String,
        ongoing: Boolean,
    ) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (Build.VERSION.SDK_INT >= 19 && !nm.areNotificationsEnabled()) return

        val open = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getActivity(ctx, id, open, piFlags)

        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH)
        }
        val n = b
            .setSmallIcon(ctx.applicationInfo.icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(!ongoing)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(ongoing)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .build()
        runCatching { nm.notify(id, n) }
    }

    private fun cancel(ctx: Context, id: Int) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching { nm?.cancel(id) }
    }
}
