package com.vedit.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Accent = Color(0xFF7FD4C1)
private val OnAccent = Color(0xFF00382F)
private val AccentContainer = Color(0xFF005044)
private val Secondary = Color(0xFFB4CCC5)
private val Tertiary = Color(0xFFFFB68A)
private val Error = Color(0xFFFFB4AB)

private val DarkScheme = darkColorScheme(
    primary = Accent,
    onPrimary = OnAccent,
    primaryContainer = AccentContainer,
    onPrimaryContainer = Color(0xFF9CF2DC),
    secondary = Secondary,
    onSecondary = Color(0xFF1F3530),
    secondaryContainer = Color(0xFF354B46),
    onSecondaryContainer = Color(0xFFCFE8E1),
    tertiary = Tertiary,
    onTertiary = Color(0xFF512400),
    error = Error,
    background = Color(0xFF101413),
    onBackground = Color(0xFFDEE4E1),
    surface = Color(0xFF101413),
    onSurface = Color(0xFFDEE4E1),
    surfaceVariant = Color(0xFF3F4946),
    onSurfaceVariant = Color(0xFFBEC9C5),
    surfaceContainerLowest = Color(0xFF0B0F0E),
    surfaceContainerLow = Color(0xFF181C1B),
    surfaceContainer = Color(0xFF1C201F),
    surfaceContainerHigh = Color(0xFF262B29),
    surfaceContainerHighest = Color(0xFF313634),
    outline = Color(0xFF899390),
    outlineVariant = Color(0xFF3F4946),
)

/** True-black variant (SET-04): pure black backgrounds for OLED screens. */
private val TrueBlackScheme = DarkScheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF111111),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF242424),
)

private val VeditTypography = Typography().let { t ->
    t.copy(
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    )
}

/** The app's dark Material 3 theme (UI-01). The app is always dark; [trueBlack] selects pure black surfaces. */
@Composable
fun VeditTheme(trueBlack: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (trueBlack) TrueBlackScheme else DarkScheme,
        typography = VeditTypography,
        content = content,
    )
}
