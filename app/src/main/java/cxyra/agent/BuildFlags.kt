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