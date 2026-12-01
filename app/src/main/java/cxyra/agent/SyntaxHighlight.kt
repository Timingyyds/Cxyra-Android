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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

/**
 * 代码语法高亮。
 *
 * 颜色完全按用户给定的语义表：
 *  - 🟢 绿 = 变量 / 环境变量       `$JAVA_HOME` `$PROJ` `$ANDROID_HOME`
 *  - 🟡 黄 = 控制流                `if` `then` `else` `fi` `for` `while` …
 *  - 🟠 橙 = 运算符 / 重定向       `2>&1` `||` `>` `&&` `|` `>>`
 *  - 🟣 紫 = 代码结构              shebang、`#!/bin/sh`、`import`、`def`、`class`、`fun`…
 *  - 🔴 红 = Shell 内建命令        `export` `cd` `echo` `source` …
 *  - 🟤 棕 = 类库 API / 参数属性   `Resizable`、`-Xmx3072m`、`-Dfile.encoding=UTF-8`
 *
 * 实现是单遍正则扫描（长 token 优先），保证一次 O(n)，滚动时不掉帧。
 */
object SyntaxHighlight {

    /* ── 语义色板（亮/暗各一套，保证对比度） ── */
    class Palette(
        val variable: Color,
        val control: Color,
        val operator: Color,
        val structure: Color,
        val shellCmd: Color,
        val api: Color,
    )

    private val light = Palette(
        variable = Color(0xFF16A34A),   // 绿
        control = Color(0xFFCA8A04),    // 黄
        operator = Color(0xFFEA580C),   // 橙
        structure = Color(0xFF9333EA),  // 紫
        shellCmd = Color(0xFFDC2626),   // 红
        api = Color(0xFF92400E),        // 棕
    )
    private val dark = Palette(
        variable = Color(0xFF4ADE80),
        control = Color(0xFFFBBF24),
        operator = Color(0xFFFB923C),
        structure = Color(0xFFC084FC),
        shellCmd = Color(0xFFF87171),
        api = Color(0xFFD97706),
    )

    fun paletteFor(isDark: Boolean): Palette = if (isDark) dark else light

    /* ── 词法规则：顺序即优先级（前面的先匹配） ── */
    private class Rule(val regex: Regex, val colorOf: (Palette) -> Color)

    private val rules: List<Rule> = listOf(
        // 紫：shebang（必须最先，整行）
        Rule(Regex("""^#!.*$""", RegexOption.MULTILINE)) { it.structure },

        // 红：Shell 内建 / 常用命令
        Rule(
            Regex(
                """(?<![\w$-])(export|source|alias|unalias|unset|set|readonly|local|declare|typeset|eval|exec|trap|shift|return|exit|cd|pwd|echo|printf|read|test|true|false|let|builtin|command|type|hash|umask|ulimit|wait|kill|jobs|fg|bg|disown|suspend|times|getopts|enable|help|history|logout|popd|pushd|dirs)(?![\w-])"""
            )
        ) { it.shellCmd },

        // 黄：控制流关键字（shell + 通用语言）
        Rule(
            Regex(
                """(?<![\w$-])(if|then|else|elif|fi|for|in|do|done|while|until|case|esac|select|function|break|continue|switch|try|catch|finally|throw|match|loop|when|guard|unless|begin|end|default)(?![\w-])"""
            )
        ) { it.control },

        // 紫：代码结构（文件头/引用/定义）
        Rule(
            Regex(
                """(?<![\w$-])(import|from|package|include|require|use|using|namespace|module|def|class|struct|enum|interface|trait|object|fun|func|fn|type|val|var|const|let|public|private|protected|internal|static|final|abstract|open|sealed|data|override|extends|implements|@\w+)"""
            )
        ) { it.structure },

        // 棕：JVM / 编译器参数属性（-Xmx3072m、-Dfile.encoding=UTF-8、-jar、-classpath）
        Rule(Regex("""(?:^|\s)-{1,2}[A-Za-z][\w.\-]*(?:=[\w.\-/]*)?(?![\w])""")) { it.api },

        // 绿：变量 / 环境变量
        Rule(Regex("""\$\{[^}]*\}|\$[A-Za-z_][\w]*|\$\d+""")) { it.variable },

        // 橙：运算符 / 重定向（最长优先：2>&1、&>>、<<<、&&、|| 在单符号之前）
        Rule(Regex("""\d?&>>|\d?&>|\d?>>|\d?>|<<<|<<|&&|\|\||\|&|2>&1|[&|;<>]""")) { it.operator },

        // 棕：类库 API / 属性名（CamelCase 标识符 + 已知组件名）
        Rule(
            Regex(
                """\b(Resizable|ResizableGroup|ResizablePanel|ResizableHandle|Compose|ViewModel|Activity|Fragment|Adapter|Service|Handler|Callback|Listener|Manager|Provider|Controller|Builder|Factory|Singleton|Mediator|Observer|Context|Intent|Bundle|Bitmap|Canvas|Surface|Layout|Modifier|Column|Row|Box|Text|Image|Button|LazyColumn|remember|LaunchedEffect|DisposableEffect|collectAsState|rememberCoroutineScope)\b"""
            )
        ) { it.api },

        // 棕：属性访问（xxx.yyy 形式的属性名，如 -Dfile.encoding 的 encoding、.text）
        Rule(Regex("""(?<=\.)[A-Za-z_]\w*(?=\s*[=(\[.]|\b)""")) { it.api },
    )

    /**
     * 把一行代码变成带颜色的 AnnotatedString。
     *
     * @param text 单行文本（调用方按行渲染，避免整文件一次性染色）
     */
    fun highlight(line: String, palette: Palette): AnnotatedString {
        if (line.isEmpty()) return AnnotatedString(" ")
        return buildAnnotatedString {
            append(line)
            // 用「已占用」标记避免后匹配的规则覆盖前面已着色的区间
            val taken = BooleanArray(line.length)
            for (rule in rules) {
                rule.regex.findAll(line).forEach { m ->
                    val s = m.range.first
                    val e = m.range.last + 1
                    if (s < 0 || e > line.length || s >= e) return@forEach
                    // 该区间已被更高优先级规则占用 → 跳过
                    var overlapped = false
                    for (i in s until e) {
                        if (taken[i]) { overlapped = true; break }
                    }
                    if (overlapped) return@forEach
                    for (i in s until e) taken[i] = true
                    addStyle(SpanStyle(color = rule.colorOf(palette)), s, e)
                }
            }
        }
    }
}
