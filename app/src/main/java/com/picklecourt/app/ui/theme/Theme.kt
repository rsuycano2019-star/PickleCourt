package com.picklecourt.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val PickleDarkScheme = darkColorScheme(
    primary = Volt,
    onPrimary = Charcoal,
    primaryContainer = VoltDim,
    onPrimaryContainer = Volt,
    secondary = Emerald,
    onSecondary = Charcoal,
    tertiary = Amber,
    onTertiary = Charcoal,
    background = Charcoal,
    onBackground = TextPrimary,
    surface = Slate,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = Charcoal,
    surfaceContainerLow = Slate,
    surfaceContainer = Slate,
    surfaceContainerHigh = SurfaceElevated,
    surfaceContainerHighest = SurfaceHigh,
    outline = OutlineGray,
    outlineVariant = OutlineSoft,
    error = Danger,
    onError = TextPrimary
)

private val PickleShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun PickleCourtTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PickleDarkScheme,
        typography = PickleTypography,
        shapes = PickleShapes,
        content = content
    )
}
