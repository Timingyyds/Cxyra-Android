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
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings

/**
 * 「本轮还在跑」的前台服务 —— 让模型推理在后台继续跑完整。
 *
 * ═══ 为什么必须有它 ═══
 *
 * 引擎本身跑在 `CoroutineScope(SupervisorJob() + Dispatchers.IO)` 上，不依赖
 * Activity，所以切到后台时协程并没有被取消 —— 但进程会被系统降成 cached，
 * Android 12 起直接丢进 cgroup freezer，**整个进程的 CPU 时间片被挂起**。
 * 表现就是：一退到后台，流式输出停住、HTTP 请求不返回、重试退避也走不动，
 * 看着像「模型不跑了」。
 *
 * 前台服务是唯一能让进程保持 active 的普通应用手段，再加一把 PARTIAL_WAKE_LOCK
 * 顶住熄屏后的 CPU 休眠。两样缺一不可：
 *  · 只有前台服务 → 熄屏后 CPU 睡，网络回调收不到
 *  · 只有 WakeLock → 进程仍是 cached，仍可能被冻结
 *
 * ═══ 为什么用 START_NOT_STICKY ═══
 *
 * 服务被系统杀掉说明进程已经没了，重启一个空服务只会留一条永远转圈的通知。
 * 让看守协程在下一次真有任务时重新拉起即可。
 */
class TurnForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        /*
         * 必须在 onStartCommand 里**同步** startForeground —— 主线程上超过几秒
         * 不调用，系统直接抛 RemoteServiceException 把进程干掉，比不保活还糟。
         * 所以这一句留在主线程，且只做最轻的活。
         */
        runCatching { startForeground(NOTI_ID, buildNotification()) }

        acquireLocks()

        /*
         * ═══ 剩下的事全部扔到后台线程 ═══
         *
         * 踩过的坑（这就是「后台跑一下就闪退」的真凶）：
         * 原来这里直接在主线程调
         *   RootKeepAlive.reapplyProtection(this)  → 内部要 runCatching { su ... }
         *   ensureBatteryExemptOnce()              → 内部 startActivity
         * su 是**起子进程 + 等它返回**，几百毫秒到几秒不等（首次还会弹授权框）；
         * 在服务的 onStartCommand 里同步做，主线程被卡住 → ANR →
         * 系统直接杀进程。表现就是切到后台没多久就「闪退」，
         * 而且掉 crash 日志里什么都没有（ANR 不走 FATAL EXCEPTION）。
         *
         * 现在主线程只 startForeground + 拿锁，其余异步。
         * 这些操作本身就是幂等的，晚几百毫秒执行没有任何副作用。
         */
        Thread {
            runCatching { ensureBatteryExemptOnce() }
            if (RootKeepAlive.isEnabled(this)) {
                /*
                 * 常驻标记必须在新进程里重新立起来。
                 * 进程被看门狗救回来时静态字段全是初始值（persistent=false），
                 * 不重立的话 AgentRuntime 的看守协程会按「没任务就不该跑」
                 * 把这个刚救活的服务又停掉，和看门狗一拉一停来回抖。
                 */
                setPersistent(true)
                runCatching { RootKeepAlive.reapplyProtection(this) }
            }
        }.apply { isDaemon = true }.start()

        // 用户从最近任务里划掉，任务也不该跟着死：那是「关界面」，不是「取消」
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseLocks()
        runCatching { stopForeground(true) }
        super.onDestroy()
    }

    /** 最近任务被划掉：界面没了但推理还要继续，所以这里什么都不做。 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    /* ---------- 锁 ---------- */

    private fun acquireLocks() {
        if (wakeLock?.isHeld != true) {
            runCatching {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "cxyra:turn"
                ).apply {
                    setReferenceCounted(false)
                    /*
                     * 不加超时：一轮可能跑几十分钟（长工具链、大文件处理），
                     * 固定超时一到锁就自动释放，任务正好在中途被冻住 —— 比不加更坑。
                     * 生命周期严格绑在这个服务上，服务走 onDestroy 就释放。
                     */
                    acquire()
                }
            }
        }
        if (wifiLock?.isHeld != true) {
            runCatching {
                @Suppress("DEPRECATION")
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                wifiLock = wm.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "cxyra:turn-wifi"
                ).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wakeLock = null
        wifiLock = null
    }

    /* ---------- 通知 ---------- */

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "运行保活",
                // LOW：不出声、不弹窗。它只是个状态指示，不是消息
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                enableVibration(false)
                enableLights(false)
            }
        )
    }

    private fun buildNotification(): Notification {
        val open = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        else PendingIntent.FLAG_UPDATE_CURRENT
        val pi = PendingIntent.getActivity(this, 0, open, flags)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)

        return builder
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("Cxyra 正在运行")
            /*
             * 文案不能说「任务在继续」：有 root 时看门狗会把服务重新拉起来，
             * 这时进程刚重启、手上未必有任务。写成「后台运行中」两种情况都成立。
             */
            .setContentText("后台运行中，切走、划掉任务或熄屏都不会中断")
            .setContentIntent(pi)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .build()
    }

    /* ---------- 电池优化白名单 ---------- */

    private fun ensureBatteryExemptOnce() {
        if (exemptAsked) return
        exemptAsked = true
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isIgnoringBatteryOptimizations(packageName)) return
            /*
             * 前台服务能挡住「进程被冻结」，但挡不住 Doze 对**网络**的限流：
             * 深度休眠时数据连接会被挂起，只有维护窗口才放行。
             * 只有进了电池优化白名单，熄屏 + 省电模式下网络才保持畅通。
             */
            val i = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        }
    }

    companion object {
        private const val CHANNEL_ID = "cxyra.keepalive"
        private const val NOTI_ID = 0x4359 // 'CY'
        private var exemptAsked = false

        /**
         * 复位去重状态。
         *
         * 「退出程序」时进程还没死，`active` 仍停在 true；若不复位，
         * 下次启动时 sync(ctx, true) 会以为服务已在跑而直接跳过，保活就哑了。
         */
        fun resetActive() {
            active = false
        }

        /** 服务当前是不是已经被我们拉起来了（去重用，避免每帧都发 Intent）。 */
        @Volatile
        private var active = false

        /**
         * root 超级保活是否开启：开着就必须常驻，与有没有任务无关。
         *
         * 用内存里的开关而不是每次去查 flag 文件：sync 每 500ms 被问一次，
         * 每次都 stat 一次磁盘纯属浪费。
         */
        @Volatile
        private var persistent = false

        fun setPersistent(on: Boolean) {
            persistent = on
        }

        /**
         * 按「要不要常驻」拉起 / 收掉保活服务。
         *
         * 要不要常驻 = 有任务在跑，**或者**开了 root 保活。
         * 只看任务的话会打架：root 看门狗刚把服务救起来，进程内看守协程
         * 一看到「手上没任务」就立刻把它停掉，两下一拉一停，保活就废了。
         *
         * 幂等：状态没变就直接返回。看守协程每半秒问一次，
         * 不加这个判断会变成每半秒一次 startService。
         */
        fun sync(ctx: Context, running: Boolean) {
            val want = running || persistent
            if (want == active) return
            active = want
            val i = Intent(ctx, TurnForegroundService::class.java)
            runCatching {
                if (want) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
                    else ctx.startService(i)
                } else {
                    ctx.stopService(i)
                }
            }
        }
    }
}