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
 * 朗读文本清洗：只读「文字 / 英文 / 数字」，装饰符号一律不读。
 *
 * 规则（代码级硬约束，不依赖模型输出格式）：
 * - 围栏代码块整段不读（念命令只会变成噪音）
 * - 行内代码保留内容、去掉反引号
 * - Markdown 标记（# - * > | ** ~~ `）全部去掉
 * - 链接只读文字，裸 URL 不读
 * - 箭头、emoji、表格线等符号不读
 * - 换行折叠成逗号，给出自然停顿
 */
object SpeechText {

    private val FENCE = Regex("```[\\s\\S]*?```")
    private val INLINE_CODE = Regex("`([^`\\n]*)`")
    private val IMAGE = Regex("!\\[[^\\]]*\\]\\([^)]*\\)")
    private val LINK = Regex("\\[([^\\]]*)\\]\\([^)]*\\)")
    private val BARE_URL = Regex("https?://\\S+")
    private val HEADING = Regex("(?m)^[ \\t]{0,3}#{1,6}[ \\t]*")
    private val BULLET = Regex("(?m)^[ \\t]*[-*+•·▪◦][ \\t]+")
    private val NUMBERED = Regex("(?m)^[ \\t]*(\\d{1,3})[.、)）][ \\t]*")
    private val QUOTE = Regex("(?m)^[ \\t]*>+[ \\t]?")
    private val HR = Regex("(?m)^[ \\t]*([-*_])[ \\t]*(\\1[ \\t]*){2,}$")
    private val TABLE_SEP = Regex("(?m)^[ \\t]*\\|?[ \\t]*:?[ \\t]*-{2,}[ \\t]*:?[ \\t]*(\\|[ \\t]*:?[ \\t]*-{2,}[ \\t]*:?[ \\t]*)+\\|?[ \\t]*$")
    private val EMPHASIS = Regex("\\*\\*|~~")
    private val TABLE_PIPE = Regex("[ \\t]*\\|[ \\t]*")
    private val NOT_SPEAKABLE = Regex("[^\\u4e00-\\u9fa5A-Za-z0-9，。、；：？！…—（）《》\u201c\u201d\u2018\u2019,.!?;:·%\\- \\n]")
    private val MULTI_SPACE = Regex("[ \\t]+")
    private val NEWLINES = Regex("[ \\t]*\\n+[ \\t]*")
    private val DUP_PUNCT = Regex("([，。！？；：])[，。！？；：、]+")
    private val LEAD_PUNCT = Regex("^[\\s，。！？；：、,.!?;:]+")
    private val TAIL_PUNCT = Regex("[，、；：\\s]+$")
    private val COMMA_SPACES = Regex("[ \\t]*([，。、；：！？])[ \\t]*")
    private val OPEN_PAREN = Regex("（[ \\t]+")
    private val CLOSE_PAREN = Regex("[ \\t]+）")

    fun clean(raw: String): String {
        var s = raw ?: return ""
        s = s.replace(FENCE, " ")
        s = s.replace(IMAGE, " ")
        s = s.replace(LINK, "$1")
        s = s.replace(BARE_URL, " ")
        s = s.replace(INLINE_CODE, "$1")
        s = s.replace(TABLE_SEP, " ")
        s = s.replace(HEADING, "")
        s = s.replace(BULLET, "")
        s = s.replace(NUMBERED, "$1、")
        s = s.replace(QUOTE, "")
        s = s.replace(HR, " ")
        s = s.replace(TABLE_PIPE, "，")
        s = s.replace(EMPHASIS, "")
        // 单个 * 或 _ 只在被当作强调符号时才有意义，这里统一当装饰去掉（下划线常出现在文件名里，只在两侧是空格时去掉）
        s = s.replace(Regex("[ \\t]\\*[ \\t]*"), " ")
        s = s.replace(Regex("[ \\t]_[ \\t]+"), " ")
        s = s.replace(NOT_SPEAKABLE, " ")
        s = s.replace(MULTI_SPACE, " ")
        s = s.replace(NEWLINES, "，")
        s = s.replace(COMMA_SPACES, "$1")
        s = s.replace(DUP_PUNCT, "$1")
        s = s.replace(OPEN_PAREN, "（")
        s = s.replace(CLOSE_PAREN, "）")
        s = s.replace(LEAD_PUNCT, "")
        s = s.replace(TAIL_PUNCT, "")
        return s.trim()
    }

    /** 有可读内容才朗读。 */
    fun hasSpeech(raw: String): Boolean = clean(raw).any { it.isLetterOrDigit() }
}
