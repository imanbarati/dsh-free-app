package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class DshSemanticColors(
    val healthy: Color,
    val healthyContainer: Color,
    val degraded: Color,
    val degradedContainer: Color,
    val withdrawn: Color,
    val withdrawnContainer: Color,
    val reasoning: Color,
    val reasoningContainer: Color,
    val borderSubtle: Color,
    val codeSurface: Color
)

private val DarkSemanticColors = DshSemanticColors(
    healthy = PhosphorMint,
    healthyContainer = PhosphorMintContainer,
    degraded = VinylAmber,
    degradedContainer = VinylAmberContainer,
    withdrawn = CrimsonSignal,
    withdrawnContainer = CrimsonContainer,
    reasoning = ElectricCyan,
    reasoningContainer = ElectricCyanContainer,
    borderSubtle = ObsidianBorder,
    codeSurface = Color(0xFF0D0F16)
)

private val LightSemanticColors = DshSemanticColors(
    healthy = StudioMint,
    healthyContainer = StudioMintContainer,
    degraded = StudioAmber,
    degradedContainer = StudioAmberContainer,
    withdrawn = StudioCrimson,
    withdrawnContainer = StudioCrimsonContainer,
    reasoning = StudioCyan,
    reasoningContainer = StudioCyanContainer,
    borderSubtle = PaperBorder,
    codeSurface = Color(0xFFEBE7DD)
)

val LocalDshColors = staticCompositionLocalOf { DarkSemanticColors }

private val DshDarkColorScheme = darkColorScheme(
    primary = VinylAmber,
    onPrimary = VinylAmberOn,
    primaryContainer = VinylAmberContainer,
    onPrimaryContainer = VinylAmberSoft,
    secondary = PhosphorMint,
    onSecondary = PhosphorMintOn,
    secondaryContainer = PhosphorMintContainer,
    onSecondaryContainer = PhosphorMint,
    tertiary = ElectricCyan,
    onTertiary = ElectricCyanOn,
    tertiaryContainer = ElectricCyanContainer,
    onTertiaryContainer = ElectricCyan,
    background = ObsidianCanvas,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianSurfaceContainer,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceContainer,
    surfaceContainerHigh = ObsidianSurfaceElevated,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = InkMuted,
    outlineVariant = ObsidianBorder,
    error = CrimsonSignal,
    onError = CrimsonOn,
    errorContainer = CrimsonContainer,
    onErrorContainer = Color(0xFFFFB4BE)
)

private val DshLightColorScheme = lightColorScheme(
    primary = StudioAmber,
    onPrimary = Color.White,
    primaryContainer = StudioAmberContainer,
    onPrimaryContainer = Color(0xFF3E2200),
    secondary = StudioMint,
    onSecondary = Color.White,
    secondaryContainer = StudioMintContainer,
    onSecondaryContainer = Color(0xFF043825),
    tertiary = StudioCyan,
    onTertiary = Color.White,
    tertiaryContainer = StudioCyanContainer,
    onTertiaryContainer = Color(0xFF003250),
    background = PaperCanvas,
    onBackground = PaperInk,
    surface = PaperSurface,
    onSurface = PaperInk,
    surfaceVariant = PaperSurfaceContainer,
    onSurfaceVariant = PaperInkMuted,
    surfaceContainerLowest = PaperSurface,
    surfaceContainerLow = PaperCanvas,
    surfaceContainer = PaperSurfaceContainer,
    surfaceContainerHigh = PaperSurfaceElevated,
    surfaceContainerHighest = PaperBorder,
    outline = PaperInkMuted,
    outlineVariant = PaperBorder,
    error = StudioCrimson,
    onError = Color.White,
    errorContainer = StudioCrimsonContainer,
    onErrorContainer = Color(0xFF6B001C)
)

private val DshShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun DshFreeTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DshDarkColorScheme else DshLightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalDshColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DshTypography,
            shapes = DshShapes,
            content = content
        )
    }
}
