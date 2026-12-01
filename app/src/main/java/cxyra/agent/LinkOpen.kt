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
import android.widget.Toast
import cxyra.agent.agent.AgentConfig
import cxyra.agent.agent.BrowserRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 结论/来源里链接的打开方式（设置 → 常规 → 链接打开方式）：
 * - inapp：应用内置浏览器面板
 * - external：系统浏览器
 * 任何一步失败都会回落另一种方式，并给出提示，绝不再"点了没反应"。
 */
object LinkOpen {

    private val scope = CoroutineScope(Dispatchers.Main)

    fun open(ctx: Context, rawUrl: String) {
        var url = rawUrl.trim()
        if (url.isEmpty()) {
            toast(ctx, "该来源没有可打开的链接")
            return
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
        if (AgentConfig.linkOpenMode == "external" && openExternal(ctx, url)) return
        openInApp(ctx, url)
    }

    private fun openExternal(ctx: Context, url: String): Boolean = runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrDefault(false)

    private fun openInApp(ctx: Context, url: String) {
        val app = ctx.applicationContext
        runCatching { BrowserRuntime.init(app) }
        runCatching { BrowserRuntime.requestShow() }
        scope.launch {
            val ready = runCatching { BrowserRuntime.awaitReady(6000) }.getOrDefault(false)
            val ok = ready && runCatching { BrowserRuntime.navigate(url) }.getOrDefault(false)
            if (!ok) {
                // 内置浏览器起不来（WebView 未就绪等）：退回系统浏览器，再不行才提示
                if (!openExternal(ctx, url)) toast(ctx, "打不开这个链接：$url")
            }
        }
    }

    private fun toast(ctx: Context, msg: String) {
        runCatching { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }
    }
}
