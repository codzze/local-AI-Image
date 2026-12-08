package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val OgamLightColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = OnEmerald,
    primaryContainer = EmeraldTint,
    onPrimaryContainer = EmeraldPrimary,
    secondary = SlateSecondary,
    onSecondary = LightSurface,
    secondaryContainer = SlateSecondaryTint,
    onSecondaryContainer = SlateSecondary,
    tertiary = EmeraldPrimary,
    onTertiary = OnEmerald,
    tertiaryContainer = EmeraldTint,
    onTertiaryContainer = EmeraldPrimary,
    error = CrimsonLight,
    onError = LightSurface,
    errorContainer = CrimsonTintLight,
    onErrorContainer = CrimsonLight,
    background = LightCanvas,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = LightSurfaceSubtle,
    onSurfaceVariant = LightInkMuted,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightCanvas,
    surfaceContainer = LightSurfaceSubtle,
    surfaceContainerHigh = LightSurfaceElevated,
    surfaceContainerHighest = LightBorder,
    outline = LightBorder,
    outlineVariant = LightBorderStrong
)

private val OgamDarkColorScheme = darkColorScheme(
    primary = EmeraldPrimaryDark,
    onPrimary = OnEmeraldDark,
    primaryContainer = EmeraldTintDark,
    onPrimaryContainer = EmeraldPrimaryDark,
    secondary = SlateSecondaryDark,
    onSecondary = DarkCanvas,
    secondaryContainer = SlateSecondaryTintDark,
    onSecondaryContainer = SlateSecondaryDark,
    tertiary = EmeraldPrimaryDark,
    onTertiary = OnEmeraldDark,
    tertiaryContainer = EmeraldTintDark,
    onTertiaryContainer = EmeraldPrimaryDark,
    error = CrimsonDark,
    onError = DarkCanvas,
    errorContainer = CrimsonTintDark,
    onErrorContainer = CrimsonDark,
    background = DarkCanvas,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceSubtle,
    onSurfaceVariant = DarkInkMuted,
    surfaceContainerLowest = DarkCanvas,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceSubtle,
    surfaceContainerHigh = DarkSurfaceElevated,
    surfaceContainerHighest = DarkBorder,
    outline = DarkBorder,
    outlineVariant = DarkInkMuted
)

private val ForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun OffGridForgeTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) OgamDarkColorScheme else OgamLightColorScheme,
        typography = ForgeTypography,
        shapes = ForgeShapes,
        content = content
    )
}
