package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Minimal High-Performance Pro-Editor Palette (100% opaque surfaces = zero alpha-blending overdraw)
object EditorColors {
    val BgCanvas = Color(0xFF0A0A0D)
    val BgPrimary = Color(0xFF0E0E12)

    val SurfacePanel = Color(0xFF141418)
    val SurfaceElevated = Color(0xFF1D1D23)
    val SurfaceHover = Color(0xFF26262E)
    val GlassTopFill = SurfacePanel
    val GlassBottomFill = SurfacePanel
    val GlassCapsuleFill = SurfaceElevated

    // Crisp opaque 1dp borders (no GPU blend pass)
    val BorderHairline = Color(0xFF26262F)
    val BorderStrong = Color(0xFF393946)
    val GlassSpecularTop = BorderStrong
    val GlassSpecularBottom = BorderHairline
    val GlassInnerSheen = Color.Transparent

    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFFA8A8B3)
    val TextMuted = Color(0xFF6E6E78)

    // Warm Amber primary accent
    val Amber = Color(0xFFF59E0B)
    val AmberDark = Color(0xFFD97706)
    val AmberTint = Color(0xFF2A2112)
    val AmberTextOn = Color(0xFF111113)

    // Vibrant Trackit-style neon green for tracking reticles, auto-frame crop & active tools
    val TrackGreen = Color(0xFF22E55E)
    val TrackGreenDark = Color(0xFF16A34A)
    val TrackGreenTint = Color(0xFF122619)

    // Semantic confidence & alert tones
    val ConfidenceHigh = Color(0xFF34D399)
    val ConfidenceMid = Color(0xFFF59E0B)
    val ConfidenceLow = Color(0xFFFF453A)
    val AlertRedBg = Color(0xFF2D1618)

    // Multi-tracker overlay colors (distinct, high-contrast on footage)
    val TrackerPalette = listOf(
        Color(0xFF22E55E), // Track Green
        Color(0xFF22D3EE), // Cyan
        Color(0xFFF59E0B), // Amber
        Color(0xFFFB7185), // Coral
        Color(0xFF38BDF8), // Sky
        Color(0xFFFBBF24)  // Gold
    )
}
