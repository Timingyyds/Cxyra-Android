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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cxyra.agent.ui.Ease
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import java.security.MessageDigest

/** 登录态：勾选「记住我」才持久化，否则每次打开 App 都显示登录页。 */
object LoginStore {
    private const val PREFS = "cxyra_login"

    fun isLoggedIn(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getBoolean("logged_in", false) && p.getBoolean("remember", false)
    }

    fun account(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("account", "") ?: ""

    fun login(ctx: Context, account: String, remember: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("logged_in", true)
            .putBoolean("remember", remember)
            .putString("account", account)
            .commit()
    }

    fun logout(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("logged_in", false)
            .apply()
    }
}

/** 本地账号库：注册后保存 SHA-256 摘要，登录时校验账号 + 密码。 */
object AccountStore {
    private const val PREFS = "cxyra_accounts"

    fun exists(ctx: Context, account: String): Boolean {
        val a = account.trim()
        if (a.isEmpty()) return false
        return prefs(ctx).contains(key(a))
    }

    fun register(ctx: Context, account: String, password: String): Boolean {
        val a = account.trim()
        if (a.isEmpty() || password.isEmpty()) return false
        val p = prefs(ctx)
        if (p.contains(key(a))) return false
        return p.edit().putString(key(a), digest(a, password)).commit()
    }

    fun verify(ctx: Context, account: String, password: String): Boolean {
        val a = account.trim()
        if (a.isEmpty() || password.isEmpty()) return false
        val stored = prefs(ctx).getString(key(a), null) ?: return false
        return stored == digest(a, password)
    }

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(account: String): String =
        "u_" + sha256(account.trim().lowercase())

    private fun digest(account: String, password: String): String =
        sha256("${account.trim().lowercase()}::${password}")

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/**
 * 登录 / 注册页：视觉按 21st.dev 的 shadcn-studio-login-page-01 复刻，文案中文。
 * 登录必须输入已注册的账号和密码；注册成功直接进入。
 */
@Composable
fun LoginScreen(onLogin: (String, Boolean) -> Unit) {
    val p = Tok
    var registerMode by remember { mutableStateOf(false) }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(480, easing = Ease.Out)) }
    val scroll = rememberScrollState()

    Box(
        Modifier
            .fillMaxSize()
            .background(p.bgFull)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        LoginBackdrop(Modifier.fillMaxSize())

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(horizontal = 18.dp, vertical = 24.dp)
                .graphicsLayer {
                    alpha = enter.value
                    translationY = (1f - enter.value) * 30.dp.toPx()
                    val s = 0.965f + 0.035f * enter.value
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 0.42f)
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AnimatedContent(
                targetState = registerMode,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 18 })
                        .togetherWith(fadeOut(tween(150)) + slideOutVertically(tween(180)) { -it / 24 })
                },
                label = "auth-mode",
            ) { register ->
                if (register) {
                    RegisterCard(
                        onDone = onLogin,
                        onBack = { registerMode = false },
                    )
                } else {
                    LoginCard(
                        onLogin = onLogin,
                        onRegister = { registerMode = true },
                    )
                }
            }
        }
    }
}

/* ───────────────────────── 登录卡片 ───────────────────────── */

@Composable
private fun LoginCard(onLogin: (String, Boolean) -> Unit, onRegister: () -> Unit) {
    val p = Tok
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val ctx = androidx.compose.ui.platform.LocalContext.current

    fun submit() {
        if (account.isBlank() || password.isBlank()) {
            error = appText("请输入账号和密码")
            return
        }
        if (!AccountStore.verify(ctx, account, password)) {
            error = appText(if (AccountStore.exists(ctx, account)) "密码不正确" else "账号不存在，请先创建账号")
            return
        }
        error = ""
        keyboard?.hide()
        onLogin(account.trim(), remember)
    }

    AuthCard {
        AuthBrand()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("登录 Cxyra", style = txt(23f, 30f, FontWeight.Bold), color = p.textPrimary)
            Text("使用账号和密码继续。", style = txt(14f, 21f), color = p.textSecondary)
        }

        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            FieldLabel("账号 *")
            LoginField(
                value = account,
                onValueChange = { account = it; error = "" },
                placeholder = "请输入邮箱或手机号",
                keyboardType = KeyboardType.Email,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            FieldLabel("密码 *")
            LoginField(
                value = password,
                onValueChange = { password = it; error = "" },
                placeholder = "请输入密码",
                keyboardType = KeyboardType.Password,
                isPassword = true,
                showPassword = showPassword,
                onTogglePassword = { showPassword = !showPassword },
                imeAction = ImeAction.Done,
            )
        }

        if (error.isNotBlank()) {
            Text(error, style = txt(12.5f, 18f), color = Color(0xFFDC2626))
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LoginCheckbox(remember) { remember = it }
            Text(
                "记住我",
                style = txt(13f, 18f),
                color = p.textSecondary,
                modifier = Modifier.padding(start = 8.dp)
            )
            Box(Modifier.weight(1f))
            Text(
                "忘记密码？",
                style = txt(13f, 18f, FontWeight.Medium).copy(textDecoration = TextDecoration.Underline),
                color = p.textPrimary,
                modifier = Modifier.clickable { error = appText("请使用注册时的密码，或创建一个新账号") }
            )
        }

        PrimaryAction("登录", onSubmit = { submit() })

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("还没有账号？", style = txt(13.5f, 19f), color = p.textSecondary)
            Text(
                "创建一个账号",
                style = txt(13.5f, 19f, FontWeight.SemiBold).copy(textDecoration = TextDecoration.Underline),
                color = p.textPrimary,
                modifier = Modifier
                    .padding(start = 5.dp)
                    .clickable { onRegister() }
            )
        }
    }
}

/* ───────────────────────── 注册卡片 ───────────────────────── */

@Composable
private fun RegisterCard(onDone: (String, Boolean) -> Unit, onBack: () -> Unit) {
    val p = Tok
    var nickname by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val ctx = androidx.compose.ui.platform.LocalContext.current

    fun submit() {
        val a = account.trim()
        when {
            a.isBlank() -> error = appText("请输入账号")
            password.length < 4 -> error = appText("密码至少 4 位")
            password != confirm -> error = appText("两次输入的密码不一致")
            !AccountStore.register(ctx, a, password) -> error = appText("该账号已存在，请直接登录")
            else -> {
                error = ""
                keyboard?.hide()
                onDone(a, remember)
            }
        }
    }

    AuthCard {
        AuthBrand()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("创建 Cxyra 账号", style = txt(23f, 30f, FontWeight.Bold), color = p.textPrimary)
            Text("注册后即可用账号密码登录。", style = txt(14f, 21f), color = p.textSecondary)
        }

        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            FieldLabel("昵称")
            LoginField(
                value = nickname,
                onValueChange = { nickname = it },
                placeholder = "怎么称呼你（可选）",
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            FieldLabel("账号 *")
            LoginField(
                value = account,
                onValueChange = { account = it; error = "" },
                placeholder = "请输入邮箱或手机号",
                keyboardType = KeyboardType.Email,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            FieldLabel("密码 *")
            LoginField(
                value = password,
                onValueChange = { password = it; error = "" },
                placeholder = "至少 4 位",
                keyboardType = KeyboardType.Password,
                isPassword = true,
                showPassword = showPassword,
                onTogglePassword = { showPassword = !showPassword },
                imeAction = ImeAction.Next,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            FieldLabel("确认密码 *")
            LoginField(
                value = confirm,
                onValueChange = { confirm = it; error = "" },
                placeholder = "再次输入密码",
                keyboardType = KeyboardType.Password,
                isPassword = true,
                showPassword = showPassword,
                imeAction = ImeAction.Done,
            )
        }

        if (error.isNotBlank()) {
            Text(error, style = txt(12.5f, 18f), color = Color(0xFFDC2626))
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LoginCheckbox(remember) { remember = it }
            Text(
                "记住我",
                style = txt(13f, 18f),
                color = p.textSecondary,
                modifier = Modifier.padding(start = 8.dp)
            )
        }

        PrimaryAction("创建账号", onSubmit = { submit() })

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("已有账号？", style = txt(13.5f, 19f), color = p.textSecondary)
            Text(
                "返回登录",
                style = txt(13.5f, 19f, FontWeight.SemiBold).copy(textDecoration = TextDecoration.Underline),
                color = p.textPrimary,
                modifier = Modifier
                    .padding(start = 5.dp)
                    .clickable { onBack() }
            )
        }
    }
}

/* ───────────────────────── 卡片骨架 ───────────────────────── */

@Composable
private fun AuthCard(content: @Composable () -> Unit) {
    val p = Tok
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .widthIn(max = 400.dp)
            .shadow(
                26.dp, shape, clip = false,
                ambientColor = Color(0x14000000), spotColor = Color(0x1C000000)
            )
            .clip(shape)
            .background(p.bgPrimary)
            .border(1.dp, p.border, shape)
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) { content() }
}

@Composable
private fun AuthBrand() {
    val p = Tok
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LoginLogo(34.dp)
        Text("Cxyra", style = txt(18f, 24f, FontWeight.Bold), color = p.textPrimary)
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(appText(text), style = txt(13f, 18f, FontWeight.Medium), color = Tok.textSecondary)
}

@Composable
private fun PrimaryAction(label: String, onSubmit: () -> Unit) {
    val p = Tok
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .pressScale(source)
            .clip(RoundedCornerShape(10.dp))
            .background(p.textPrimary)
            .clickable(interactionSource = source, indication = null) { onSubmit() },
        contentAlignment = Alignment.Center
    ) {
        Text(appText(label), style = txt(14f, 20f, FontWeight.Medium), color = p.bgPrimary)
    }
}

/* ───────────────────────── 背景几何装饰 ───────────────────────── */

@Composable
private fun LoginBackdrop(modifier: Modifier) {
    val p = Tok
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(686f / 671f)
        ) {
            val k = size.width / 686f
            val ink = p.textPrimary
            withTransform({ scale(k, k, pivot = Offset.Zero) }) {
                val fill = PathParser().parsePathString(LoginBackdropPaths.FILL).toPath()
                drawPath(fill, ink.copy(alpha = 0.12f))

                val dashed = PathParser().parsePathString(LoginBackdropPaths.DASHED).toPath()
                drawPath(
                    dashed, ink.copy(alpha = 0.34f),
                    style = Stroke(
                        width = 1.4f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                    )
                )

                val stroke = PathParser().parsePathString(LoginBackdropPaths.STROKE).toPath()
                drawPath(stroke, ink.copy(alpha = 0.24f), style = Stroke(width = 1.4f))
            }
        }
    }
}

/* ───────────────────────── Logo ───────────────────────── */

@Composable
private fun LoginLogo(size: Dp) {
    val p = Tok
    Canvas(Modifier.size(size)) {
        val k = this.size.minDimension / 328f
        val parser = PathParser()
        val path = Path()
        listOf(
            "M165.018 72.3008V132.771C165.018 152.653 148.9 168.771 129.018 168.771H70.2288",
            "M166.627 265.241L166.627 204.771C166.627 184.889 182.744 168.771 202.627 168.771L261.416 168.771",
            "M238.136 98.8184L196.76 139.707",
            "M135.688 200.957L94.3128 241.845",
            "M133.689 137.524L92.5566 96.3914",
            "M237.679 241.803L196.547 200.671",
        ).forEach { d -> path.addPath(parser.parsePathString(d).toPath()) }

        withTransform({ scale(k, k, pivot = Offset.Zero) }) {
            drawCircle(p.textPrimary, radius = 164f, center = Offset(164f, 164.5f))
            drawPath(path, p.bgPrimary, style = Stroke(width = 20f, cap = StrokeCap.Round))
        }
    }
}

/* ───────────────────────── 基础控件 ───────────────────────── */

@Composable
private fun LoginField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    showPassword: Boolean = false,
    onTogglePassword: (() -> Unit)? = null,
    imeAction: ImeAction = ImeAction.Next,
) {
    val p = Tok
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(shape)
            .background(p.bgPrimary)
            .border(1.dp, p.border, shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(appText(placeholder), style = txt(14f, 20f), color = p.textPlaceholder, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = txt(14f, 20f).copy(color = p.textPrimary),
                cursorBrush = SolidColor(p.textPrimary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
                    imeAction = imeAction
                ),
                visualTransformation = if (isPassword && !showPassword) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (onTogglePassword != null) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onTogglePassword() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    appText(if (showPassword) "隐藏" else "显示"),
                    style = txt(11.5f, 16f, FontWeight.Medium),
                    color = p.textTertiary
                )
            }
        }
    }
}

@Composable
private fun LoginCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val p = Tok
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .size(18.dp)
            .clip(shape)
            .border(1.dp, if (checked) p.textPrimary else p.border, shape)
            .background(if (checked) p.textPrimary else Color.Transparent)
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Text("✓", style = txt(10.5f, 14f, FontWeight.Bold), color = p.bgPrimary)
        }
    }
}

/** 按压缩放反馈：0.965，spring 回弹。 */
@Composable
private fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = spring(stiffness = 900f, dampingRatio = 0.7f),
        label = "press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}