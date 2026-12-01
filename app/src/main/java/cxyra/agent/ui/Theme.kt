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

package cxyra.agent.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import cxyra.agent.R

/* ---------------------------------------------------------------------------
 * Design tokens, taken 1:1 from the captured CSS custom properties.
 * ------------------------------------------------------------------------- */

data class Palette(
    val bgFull: Color,
    val bgPrimary: Color,
    val bgSecondary: Color,
    val bgTertiary: Color,
    val bgQuaternary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textPlaceholder: Color,
    val iconPrimary: Color,
    val iconSecondary: Color,
    val iconTertiary: Color,
    val iconQuaternary: Color,
    val border: Color,
    val kbdBg: Color,
    val codeBg: Color,
    val chipBg: Color,
    val chipBorder: Color,
    val chipFg: Color,
    val scrim: Color,
    val isDark: Boolean,
)

val LightPalette = Palette(
    bgFull = Color(0xFFFFFFFF),
    bgPrimary = Color(0xFFFFFFFF),
    bgSecondary = Color(0xFFF7F7F7),
    bgTertiary = Color(0xFFEBEBEB),
    bgQuaternary = Color(0xFFD4D4D4),
    textPrimary = Color(0xFF0A0A0A),
    textSecondary = Color(0xFF737373),
    textTertiary = Color(0xFFA1A1A1),
    textPlaceholder = Color(0xFFA1A1A1),
    iconPrimary = Color(0xFF0A0A0A),
    iconSecondary = Color(0xFF737373),
    iconTertiary = Color(0xFFA1A1A1),
    iconQuaternary = Color(0xFFD4D4D4),
    border = Color(0xFFEBEBEB),
    kbdBg = Color(0xFFEBEBEB),
    codeBg = Color(0xFFFFFFFF),
    chipBg = Color(0xFFFAF5FF),
    chipBorder = Color(0xFFF3E8FF),
    chipFg = Color(0xFFA855F7),
    scrim = Color(0x66000000),
    isDark = false,
)

val DarkPalette = Palette(
    bgFull = Color(0xFF121212),
    bgPrimary = Color(0xFF171717),
    bgSecondary = Color(0xFF171717),
    bgTertiary = Color(0xFF262626),
    bgQuaternary = Color(0xFF404040),
    textPrimary = Color(0xFFFAFAFA),
    textSecondary = Color(0xFFA1A1A1),
    textTertiary = Color(0xFF525252),
    textPlaceholder = Color(0xFF737373),
    iconPrimary = Color(0xFFFAFAFA),
    iconSecondary = Color(0xFFA1A1A1),
    iconTertiary = Color(0xFF525252),
    iconQuaternary = Color(0xFF404040),
    border = Color(0xFF262626),
    kbdBg = Color(0xFF404040),
    codeBg = Color(0xFF121212),
    chipBg = Color(0xFF2E1065),
    chipBorder = Color(0xFF59168B),
    chipFg = Color(0xFFC27AFF),
    scrim = Color(0x99000000),
    isDark = true,
)

val LocalPalette: ProvidableCompositionLocal<Palette> = compositionLocalOf { LightPalette }

val Tok: Palette
    @Composable @ReadOnlyComposable get() = LocalPalette.current

/* Semantic colours that never change between themes. */
val Accent500 = Color(0xFF0083FF)
val Accent600 = Color(0xFF0062FB)
val Accent400 = Color(0xFF7EC6FF)
val Accent700 = Color(0xFF004DE5)
val GreenCheck = Color(0xFF00BC7D)
val LimeKeyword = Color(0xFF7CCF00)
val CodeBlue = Color(0xFF2B7FFF)
val DiffPlus = Color(0xFF047857)
val DiffMinus = Color(0xFFE7000B)

/* ---------------------------------------------------------------------------
 * Motion: exact cubic-bezier curves from the source.
 * ------------------------------------------------------------------------- */
object Ease {
    /** drawer / main-panel shift  (.325s) */
    val Drawer = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

    /** message + step entrance  (.45s / .38s / .26s) */
    val Out = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** user bubble fade-in (.5s) */
    val Message = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

    /** collapse-out of the step list (.28s) */
    val In = CubicBezierEasing(0.4f, 0f, 1f, 1f)
}

/* ---------------------------------------------------------------------------
 * Typography
 * ------------------------------------------------------------------------- */
val InterFamily = FontFamily(
    Font(R.font.inter_400, FontWeight.Normal),
    Font(R.font.inter_500, FontWeight.Medium),
    Font(R.font.inter_600, FontWeight.SemiBold),
)

val MonoFamily = FontFamily(
    Font(R.font.jbmono_400, FontWeight.Normal),
    Font(R.font.jbmono_500, FontWeight.Medium),
)

fun txt(
    size: Float,
    lineHeight: Float,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: Float = 0f,
    mono: Boolean = false,
): TextStyle = TextStyle(
    fontFamily = if (mono) MonoFamily else InterFamily,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = weight,
    letterSpacing = letterSpacing.sp,
)

/** text-headline-medium – 16 / 24, 500 */
val HeadlineMedium = txt(16f, 24f, FontWeight.Medium)
/** text-headline-semibold – 16 / 24, 600 */
val HeadlineSemibold = txt(16f, 24f, FontWeight.SemiBold)
/** text-body-regular – 14 / 20 */
val BodyRegular = txt(14f, 20f, FontWeight.Normal, 0.14f)
/** text-body-medium – 14 / 20, 500 */
val BodyMedium = txt(14f, 20f, FontWeight.Medium, 0.14f)
/** text-body-2-medium – 13 / 16, 500 */
val Body2Medium = txt(13f, 16f, FontWeight.Medium, 0.13f)
/** text-caption-1-medium – 12 / 16, 500 */
val Caption1Medium = txt(12f, 16f, FontWeight.Medium, 0.12f)
/** text-caption-1-semibold – 12 / 16, 600 */
val Caption1Semibold = txt(12f, 16f, FontWeight.SemiBold, 0.12f)
/** text-caption-2-medium – 11 / 14, 500 */
val Caption2Medium = txt(11f, 14f, FontWeight.Medium, 0.11f)
