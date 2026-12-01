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

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Root 管理器（面具 / KernelSU / APatch / MMRL）识别与跳转。
 *
 * 目的：未获得 root 时，点权限页的 Root 开关不该原地不动，
 * 而应直接把用户送到他能点「允许」的那款 root 管理器里。
 * 装了多款时按 [KNOWN] 的优先级取第一个可启动的。
 */
object RootManager {

    /** 包名 + 展示名，顺序即优先级。 */
    private val KNOWN: List<Pair<String, String>> = listOf(
        "com.sukisu.ultra" to "SukiSU Ultra",
        "com.topjohnwu.magisk" to "Magisk",
        "io.github.vvb2060.magisk" to "Magisk Alpha",
        "me.weishu.kernelsu" to "KernelSU",
        "com.rifsxd.ksunext" to "KernelSU Next",
        "me.bmax.apatch" to "APatch",
        "com.bmax.apatch" to "APatch",
        "com.dergoogler.mmrl" to "MMRL",
    )

    /** 已安装的 root 管理器，按优先级排序。 */
    fun installed(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        return KNOWN.filter { (pkg, _) ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
    }

    fun anyInstalled(ctx: Context): Boolean =
        runCatching { installed(ctx).isNotEmpty() }.getOrDefault(false)

    /** 首选包名；一款都没装时返回 null。 */
    fun preferred(ctx: Context): String? =
        runCatching { installed(ctx).firstOrNull()?.first }.getOrNull()

    /** 首选管理器的展示名：优先用系统里的应用名，其次用内置表。 */
    fun preferredLabel(ctx: Context): String? {
        val hit = runCatching { installed(ctx).firstOrNull() }.getOrNull() ?: return null
        val pm = ctx.packageManager
        val app = runCatching { pm.getApplicationInfo(hit.first, 0) }.getOrNull()
        return runCatching { pm.getApplicationLabel(app!!).toString() }.getOrDefault(hit.second)
    }

    /**
     * 跳到 root 管理器，让用户在那里给本应用授权。
     * 依次尝试：标准启动 Intent → monkey 启动 → 该应用系统详情页。
     * @return true 表示已成功发出跳转。
     */
    fun open(ctx: Context, pkg: String? = preferred(ctx)): Boolean {
        val target = pkg ?: return false
        val pm = ctx.packageManager

        // 1) 标准启动 Intent
        val launch = runCatching { pm.getLaunchIntentForPackage(target) }.getOrNull()
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(launch) }.isSuccess) return true
        }

        // 2) monkey 兜底（部分 ROM 上管理器没有 launcher intent）
        if (runCatching {
                ProcessBuilder("sh", "-c", "monkey -p $target -c android.intent.category.LAUNCHER 1")
                    .redirectErrorStream(true).start()
            }.isSuccess
        ) return true

        // 3) 最后退到该应用的系统详情页
        return runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$target"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }
}