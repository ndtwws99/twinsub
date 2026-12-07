package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val TwinSubDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Color(0xFF042233),
    primaryContainer = CyanDeepContainer,
    onPrimaryContainer = CyanOnContainer,
    secondary = CinemaAmber,
    onSecondary = Color(0xFF2B1C00),
    secondaryContainer = AmberDeepContainer,
    onSecondaryContainer = AmberOnContainer,
    tertiary = EmeraldAccent,
    onTertiary = Color(0xFF022C1D),
    tertiaryContainer = EmeraldDeepContainer,
    onTertiaryContainer = EmeraldOnContainer,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = MidnightSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = SlateCard,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = SlateCardHigh,
    outline = SlateBorder,
    outlineVariant = Color(0xFF1E2B44),
    error = ErrorCoral,
    onError = Color(0xFF3F0606),
    errorContainer = ErrorDeepContainer,
    onErrorContainer = Color(0xFFFFDADA)
)

private val TwinSubLightColorScheme = lightColorScheme(
    primary = CyanPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = CyanLightContainer,
    onPrimaryContainer = Color(0xFF082F49),
    secondary = AmberPrimaryLight,
    onSecondary = Color.White,
    secondaryContainer = AmberLightContainer,
    onSecondaryContainer = Color(0xFF451A03),
    tertiary = Color(0xFF059669),
    onTertiary = Color.White,
    background = DaylightBg,
    onBackground = TextPrimaryLight,
    surface = DaylightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = DaylightCard,
    onSurfaceVariant = TextSecondaryLight,
    outline = DaylightBorder,
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val TwinSubShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun TwinSubTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) TwinSubDarkColorScheme else TwinSubLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = TwinSubTypography,
        shapes = TwinSubShapes,
        content = content
    )
}
