package com.aichat.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object Palette {
    val Bg = Color(0xFF101B18)
    val Surface = Color(0xFF1A2924)
    val Surface2 = Color(0xFF24362E)
    val Surface3 = Color(0xFF31453C)
    val Fg = Color(0xFFF1EDE1)
    val Fg2 = Color(0xFFB2BEB4)
    val Fg3 = Color(0xFFA1AFA4)
    val Disabled = Color(0xFF829186)
    val Line = Color(0xFF41564C)
    val Line2 = Color(0xFF546B5F)
    val Accent = Color(0xFF94D4A5)
    val OnAccent = Color(0xFF102218)
    val AccentText = Accent
    val AccentSoft = Color(0xFF294738)
    val UserBubble = Color(0xFF294738)
    val Danger = Color(0xFFFFAEA5)
    val DangerSoft = Color(0xFF3E2926)
    val Ok = Color(0xFF70D4AB)

    val Grad = Brush.linearGradient(listOf(Accent, Color(0xFF5A9B7D)))
}

/** 圆角：旧版 --r-lg 22 / --r-md 14 / --r-sm 10，气泡另有 16 与 4 的"尖角" */
object Radii {
    val Lg = 22
    val Md = 14
    val Sm = 10
    val Bubble = 16
    val BubbleTail = 4
    /** 小缩略图 / 徽标圆角（消息图片 96dp 缩略图），与旧版 8px 一致 */
    val Tag = 8
}

private val Dark = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Palette.OnAccent,
    primaryContainer = Palette.AccentSoft,
    onPrimaryContainer = Palette.Fg,
    secondary = Palette.Accent,
    onSecondary = Palette.OnAccent,
    secondaryContainer = Palette.AccentSoft,
    onSecondaryContainer = Palette.Fg,
    tertiary = Color(0xFFE4B96D),
    background = Palette.Bg,
    onBackground = Palette.Fg,
    surface = Palette.Surface,
    onSurface = Palette.Fg,
    surfaceVariant = Palette.Surface2,
    onSurfaceVariant = Palette.Fg2,
    surfaceContainerLowest = Palette.Bg,
    surfaceContainerLow = Palette.Surface,
    surfaceContainer = Palette.Surface,
    surfaceContainerHigh = Palette.Surface2,
    surfaceContainerHighest = Palette.Surface3,
    outline = Palette.Line2,
    outlineVariant = Palette.Line,
    error = Palette.Danger,
    onError = Color(0xFF24060A),
    errorContainer = Palette.DangerSoft,
    onErrorContainer = Palette.Danger,
    inverseSurface = Palette.Fg,
    inverseOnSurface = Palette.Bg,
)

@Composable
fun AiChatTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Dark, typography = Typography(), content = content)
}
