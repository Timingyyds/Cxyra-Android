package cxyra.agent

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 应用级后台协程作用域。
 *
 * 用于「启动时做一次、失败也不影响界面」的初始化任务（例如终端环境安装、
 * 目录预热）。用 [SupervisorJob]：任何一个子任务失败都不会拖垮其它任务，
 * 也不会把异常抛到主线程。
 */
val BgScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
