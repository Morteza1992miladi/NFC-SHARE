package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = Color(0xFF002028),
    primaryContainer = CyanDeepContainer,
    onPrimaryContainer = CyanSoft,
    secondary = MintEmerald,
    onSecondary = Color(0xFF002116),
    secondaryContainer = MintContainer,
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = AmberWarm,
    onTertiary = Color(0xFF281800),
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = Color(0xFFFDE68A),
    error = CoralError,
    onError = Color(0xFF2D000D),
    errorContainer = CoralContainer,
    onErrorContainer = Color(0xFFFECDD3),
    background = MidnightBg,
    onBackground = SlateTextPrimary,
    surface = MidnightSurface,
    onSurface = SlateTextPrimary,
    surfaceVariant = MidnightSurfaceHigh,
    onSurfaceVariant = SlateTextSecondary,
    surfaceContainerHigh = MidnightSurfaceHigh,
    surfaceContainerHighest = MidnightSurfaceHighest,
    outline = SlateOutline
)

private val LightColorScheme = lightColorScheme(
    primary = CyanPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = CyanContainerLight,
    onPrimaryContainer = Color(0xFF00344E),
    secondary = MintSecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = MintContainerLight,
    onSecondaryContainer = Color(0xFF022C22),
    tertiary = AmberWarm,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    error = Color(0xFFE11D48),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF4C0519),
    background = ArcticBg,
    onBackground = InkPrimaryLight,
    surface = ArcticSurface,
    onSurface = InkPrimaryLight,
    surfaceVariant = ArcticSurfaceHigh,
    onSurfaceVariant = InkSecondaryLight,
    surfaceContainerHigh = ArcticSurfaceHigh,
    outline = OutlineLight
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}
