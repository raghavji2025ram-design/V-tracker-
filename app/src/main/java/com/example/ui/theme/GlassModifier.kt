package com.example.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Minimal high-performance dark surface helpers.
 * Uses solid opaque fills + 1dp solid hairline borders (zero Blur/RenderEffect, zero drawWithContent,
 * zero gradient brush passes) for zero-lag 60fps UI responsiveness.
 */
object AppleGlassBrushes {
    val panelSurface: Brush = SolidColor(EditorColors.SurfacePanel)
    val elevatedCapsule: Brush = SolidColor(EditorColors.SurfaceElevated)
    val subtleRim: Brush = SolidColor(EditorColors.BorderHairline)
    val amberRim: Brush = SolidColor(EditorColors.Amber)
}

fun Modifier.appleGlassSurface(
    shape: Shape = RoundedCornerShape(18.dp),
    borderBrush: Brush = AppleGlassBrushes.subtleRim,
    borderWidth: Dp = 1.dp,
    @Suppress("UNUSED_PARAMETER") surfaceBrush: Brush = AppleGlassBrushes.panelSurface
): Modifier {
    val borderColor = if (borderBrush === AppleGlassBrushes.amberRim) {
        EditorColors.Amber
    } else {
        EditorColors.BorderHairline
    }
    return this
        .clip(shape)
        .background(EditorColors.SurfacePanel, shape)
        .border(borderWidth, borderColor, shape)
}

fun Modifier.appleGlassPill(
    shape: Shape = RoundedCornerShape(50),
    highlighted: Boolean = false
): Modifier = this
    .clip(shape)
    .background(
        color = if (highlighted) EditorColors.AmberTint else EditorColors.SurfaceElevated,
        shape = shape
    )
    .border(
        width = 1.dp,
        color = if (highlighted) EditorColors.Amber else EditorColors.BorderHairline,
        shape = shape
    )
