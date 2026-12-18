package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage

private val JanuDarkGoldColorScheme = darkColorScheme(
    primary = GoldPrimary,
    onPrimary = OnGoldDark,
    primaryContainer = GoldContainer,
    onPrimaryContainer = GoldBright,
    secondary = GoldBright,
    onSecondary = OnGoldDark,
    secondaryContainer = SurfaceElevated,
    onSecondaryContainer = TextIvory,
    tertiary = GoldDeep,
    onTertiary = TextIvory,
    background = BackgroundObsidian,
    onBackground = TextIvory,
    surface = SurfaceObsidian,
    onSurface = TextIvory,
    surfaceVariant = SurfaceCard,
    onSurfaceVariant = TextMuted,
    surfaceContainerLowest = BackgroundObsidian,
    surfaceContainerLow = SurfaceObsidian,
    surfaceContainer = SurfaceCard,
    surfaceContainerHigh = SurfaceElevated,
    outline = OutlineSubtle,
    outlineVariant = OutlineGold,
    error = ErrorRuby,
    onError = OnGoldDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorRuby
)

private val JanuShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun JanuStudioTheme(
    language: AppLanguage = AppLanguage.ENGLISH,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = JanuDarkGoldColorScheme,
        typography = buildStudioTypography(language),
        shapes = JanuShapes,
        content = content
    )
}
