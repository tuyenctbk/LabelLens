package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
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
data class VerdictColors(
    val triggerText: Color,
    val triggerBg: Color,
    val triggerBorder: Color,
    val cautionText: Color,
    val cautionBg: Color,
    val cautionBorder: Color,
    val clearText: Color,
    val clearBg: Color,
    val clearBorder: Color
)

val LightVerdictColors = VerdictColors(
    triggerText = VerdictTriggerTextLight,
    triggerBg = VerdictTriggerBgLight,
    triggerBorder = VerdictTriggerBorderLight,
    cautionText = VerdictCautionTextLight,
    cautionBg = VerdictCautionBgLight,
    cautionBorder = VerdictCautionBorderLight,
    clearText = VerdictClearTextLight,
    clearBg = VerdictClearBgLight,
    clearBorder = VerdictClearBorderLight
)

val DarkVerdictColors = VerdictColors(
    triggerText = VerdictTriggerTextDark,
    triggerBg = VerdictTriggerBgDark,
    triggerBorder = VerdictTriggerBorderDark,
    cautionText = VerdictCautionTextDark,
    cautionBg = VerdictCautionBgDark,
    cautionBorder = VerdictCautionBorderDark,
    clearText = VerdictClearTextDark,
    clearBg = VerdictClearBgDark,
    clearBorder = VerdictClearBorderDark
)

val LocalVerdictColors = staticCompositionLocalOf { LightVerdictColors }

private val LightColorScheme = lightColorScheme(
    primary = DeepEmerald,
    onPrimary = Color.White,
    primaryContainer = MintSageContainer,
    onPrimaryContainer = OnMintSage,
    secondary = WarmTerracotta,
    onSecondary = Color.White,
    secondaryContainer = ApricotContainer,
    onSecondaryContainer = OnApricot,
    tertiary = AmberOchre,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = OnAmberContainer,
    background = AlabasterBg,
    onBackground = CharcoalInk,
    surface = PorcelainSurface,
    onSurface = CharcoalInk,
    surfaceVariant = SoftLinenSurface,
    onSurfaceVariant = MutedSlate,
    outline = WarmStoneOutline,
    outlineVariant = SoftLinenSurface,
    error = VerdictTriggerTextLight,
    onError = Color.White,
    errorContainer = VerdictTriggerBgLight,
    onErrorContainer = VerdictTriggerTextLight
)

private val DarkColorScheme = darkColorScheme(
    primary = MintEmeraldLight,
    onPrimary = OnMintEmeraldDark,
    primaryContainer = DeepEmeraldContainerDark,
    onPrimaryContainer = MintSageContainer,
    secondary = WarmCoralLight,
    onSecondary = OnApricot,
    secondaryContainer = Color(0xFF5A2718),
    onSecondaryContainer = ApricotContainer,
    tertiary = VerdictCautionTextDark,
    onTertiary = OnAmberContainer,
    tertiaryContainer = VerdictCautionBgDark,
    onTertiaryContainer = VerdictCautionTextDark,
    background = NightForestBg,
    onBackground = MistInk,
    surface = NightCardSurface,
    onSurface = MistInk,
    surfaceVariant = NightLinenVariant,
    onSurfaceVariant = MutedMist,
    outline = NightOutline,
    outlineVariant = NightLinenVariant,
    error = VerdictTriggerTextDark,
    onError = Color(0xFF690005),
    errorContainer = VerdictTriggerBgDark,
    onErrorContainer = VerdictTriggerTextDark
)

val LabelLensShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LabelLensTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val verdictColors = if (darkTheme) DarkVerdictColors else LightVerdictColors

    CompositionLocalProvider(LocalVerdictColors provides verdictColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = LabelLensShapes,
            content = content
        )
    }
}
