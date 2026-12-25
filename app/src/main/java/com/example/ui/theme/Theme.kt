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
data class RadioColors(
    val mesh: Color,
    val meshSoft: Color,
    val bridge: Color,
    val bridgeSoft: Color,
    val gateway: Color,
    val gatewaySoft: Color,
    val transmit: Color,
    val transmitSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val fault: Color,
    val faultSoft: Color,
    val divider: Color,
    val isDark: Boolean
)

private val LightRadioColors = RadioColors(
    mesh = GGreen,
    meshSoft = GGreenSoft,
    bridge = GBlue,
    bridgeSoft = GBlueSoft,
    gateway = GAmber,
    gatewaySoft = GAmberSoft,
    transmit = GRed,
    transmitSoft = GRedSoft,
    warning = GAmberDarkInk,
    warningSoft = GAmberSoft,
    fault = GRed,
    faultSoft = GRedSoft,
    divider = GOutlineSubtleLight,
    isDark = false
)

private val DarkRadioColors = RadioColors(
    mesh = GGreenDark,
    meshSoft = GGreenSoftDark,
    bridge = GBlueDark,
    bridgeSoft = GBlueSoftDark,
    gateway = GAmberDark,
    gatewaySoft = GAmberSoftDark,
    transmit = GRedDark,
    transmitSoft = GRedSoftDark,
    warning = GAmberDark,
    warningSoft = GAmberSoftDark,
    fault = GRedDark,
    faultSoft = GRedSoftDark,
    divider = GOutlineSubtleDark,
    isDark = true
)

val LocalRadioColors = staticCompositionLocalOf { LightRadioColors }

private val LightColorScheme = lightColorScheme(
    primary = GBlue,
    onPrimary = Color.White,
    primaryContainer = GBlueSoft,
    onPrimaryContainer = GBlueDarkInk,
    secondary = GGreen,
    onSecondary = Color.White,
    secondaryContainer = GGreenSoft,
    onSecondaryContainer = GGreenDarkInk,
    tertiary = GAmber,
    onTertiary = Color.White,
    tertiaryContainer = GAmberSoft,
    onTertiaryContainer = GAmberDarkInk,
    error = GRed,
    onError = Color.White,
    errorContainer = GRedSoft,
    onErrorContainer = GRedDarkInk,
    background = GCanvasLight,
    onBackground = GInkLight,
    surface = GSurfaceLight,
    onSurface = GInkLight,
    surfaceVariant = GSurfaceAltLight,
    onSurfaceVariant = GMutedLight,
    surfaceContainerLowest = GSurfaceLight,
    surfaceContainerLow = GCanvasLight,
    surfaceContainer = GSurfaceAltLight,
    surfaceContainerHigh = GSurfaceHighLight,
    surfaceContainerHighest = Color(0xFFDADCE0),
    outline = GOutlineLight,
    outlineVariant = GOutlineSubtleLight
)

private val DarkColorScheme = darkColorScheme(
    primary = GBlueDark,
    onPrimary = Color(0xFF0A244D),
    primaryContainer = GBlueSoftDark,
    onPrimaryContainer = GBlueDark,
    secondary = GGreenDark,
    onSecondary = Color(0xFF062E17),
    secondaryContainer = GGreenSoftDark,
    onSecondaryContainer = GGreenDark,
    tertiary = GAmberDark,
    onTertiary = Color(0xFF332600),
    tertiaryContainer = GAmberSoftDark,
    onTertiaryContainer = GAmberDark,
    error = GRedDark,
    onError = Color(0xFF420908),
    errorContainer = GRedSoftDark,
    onErrorContainer = GRedDark,
    background = GCanvasDark,
    onBackground = GInkDark,
    surface = GSurfaceDark,
    onSurface = GInkDark,
    surfaceVariant = GSurfaceAltDark,
    onSurfaceVariant = GMutedDark,
    surfaceContainerLowest = GCanvasDark,
    surfaceContainerLow = GSurfaceDark,
    surfaceContainer = GSurfaceAltDark,
    surfaceContainerHigh = GSurfaceHighDark,
    surfaceContainerHighest = Color(0xFF3A4049),
    outline = GOutlineDark,
    outlineVariant = GOutlineSubtleDark
)

val RelayTalkShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

@Composable
fun RelayTalkTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) DarkColorScheme else LightColorScheme
    val radioColors = if (useDark) DarkRadioColors else LightRadioColors

    CompositionLocalProvider(LocalRadioColors provides radioColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RelayTalkTypography,
            shapes = RelayTalkShapes,
            content = content
        )
    }
}

object RadioTheme {
    val colors: RadioColors
        @Composable
        get() = LocalRadioColors.current
}
