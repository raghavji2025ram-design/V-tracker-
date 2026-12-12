package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ProEditorDarkScheme = darkColorScheme(
    primary = EditorColors.Amber,
    onPrimary = EditorColors.AmberTextOn,
    primaryContainer = EditorColors.AmberTint,
    onPrimaryContainer = EditorColors.Amber,
    secondary = EditorColors.TextSecondary,
    onSecondary = EditorColors.BgPrimary,
    secondaryContainer = EditorColors.SurfaceElevated,
    onSecondaryContainer = EditorColors.TextPrimary,
    tertiary = EditorColors.ConfidenceHigh,
    onTertiary = EditorColors.BgPrimary,
    background = EditorColors.BgPrimary,
    onBackground = EditorColors.TextPrimary,
    surface = EditorColors.SurfacePanel,
    onSurface = EditorColors.TextPrimary,
    surfaceVariant = EditorColors.SurfaceElevated,
    onSurfaceVariant = EditorColors.TextSecondary,
    outline = EditorColors.BorderHairline,
    outlineVariant = EditorColors.BorderStrong,
    error = EditorColors.ConfidenceLow,
    onError = EditorColors.TextPrimary,
    errorContainer = EditorColors.AlertRedBg,
    onErrorContainer = EditorColors.ConfidenceLow
)

// Minimal rounded shape scale
private val ProEditorShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun TrackLabTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ProEditorDarkScheme,
        typography = EditorTypography,
        shapes = ProEditorShapes,
        content = content
    )
}
