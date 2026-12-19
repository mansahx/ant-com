package com.senmay.antcom.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val AntComDarkColorScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = PureWhite,
    primaryContainer = ElectricBlueDim,
    onPrimaryContainer = PureWhite,
    secondary = CyanAccent,
    onSecondary = DeepBlack,
    secondaryContainer = ElevatedNavy,
    onSecondaryContainer = CyanAccent,
    tertiary = OperationalGreen,
    onTertiary = DeepBlack,
    background = DeepBlack,
    onBackground = PureWhite,
    surface = DarkNavy,
    onSurface = PureWhite,
    surfaceVariant = ElevatedNavy,
    onSurfaceVariant = SecondarySlate,
    surfaceContainer = DarkNavy,
    surfaceContainerHigh = ElevatedNavy,
    outline = SubtleBorder,
    outlineVariant = SubtleBorder,
    error = AlertRed,
    onError = PureWhite
)

@Composable
fun AntComTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AntComDarkColorScheme,
        typography = AntComTypography,
        shapes = AntComShapes,
        content = content
    )
}

