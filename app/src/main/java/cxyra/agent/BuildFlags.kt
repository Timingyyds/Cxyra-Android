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

/**
 * 打包期开关：改这个文件后重新打包即可生效，运行时无法更改。
 */
object BuildFlags {

    /**
     * 启动向导（首次四步设置面板）的显示策略。
     *
     *  - `true`  ：**每次**打开应用都显示向导
     *  - `false` ：**只有第一次**打开应用显示，之后不再显示
     *
     * 默认 `false`（仅首次）；需要演示或联调时改成 `true` 重新打包即可。
     */
    const val ONBOARDING_EVERY_LAUNCH: Boolean = false
}