package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Neutral Dark Pro-Editor Palette (DaVinci Resolve-inspired)
object EditorColors {
    val BgCanvas = Color(0xFF111113)
    val BgPrimary = Color(0xFF161618)
    val SurfacePanel = Color(0xFF1C1C1F)
    val SurfaceElevated = Color(0xFF232327)
    val SurfaceHover = Color(0xFF2B2B30)

    val BorderHairline = Color(0xFF2E2E34)
    val BorderStrong = Color(0xFF3E3E46)

    val TextPrimary = Color(0xFFE6E6EA)
    val TextSecondary = Color(0xFF9C9CA6)
    val TextMuted = Color(0xFF666670)

    // Single primary accent: Amber, used sparingly
    val Amber = Color(0xFFF59E0B)
    val AmberDark = Color(0xFFD97706)
    val AmberTint = Color(0x26F59E0B)
    val AmberTextOn = Color(0xFF111113)

    // Semantic confidence & alert tones
    val ConfidenceHigh = Color(0xFF34D399)
    val ConfidenceMid = Color(0xFFF59E0B)
    val ConfidenceLow = Color(0xFFEF4444)
    val AlertRedBg = Color(0x29EF4444)

    // Multi-tracker overlay colors (distinct, high-contrast on footage)
    val TrackerPalette = listOf(
        Color(0xFFF59E0B), // Amber
        Color(0xFF22D3EE), // Cyan
        Color(0xFFFB7185), // Coral
        Color(0xFFA3E635), // Lime
        Color(0xFF38BDF8), // Sky
        Color(0xFFFBBF24)  // Gold
    )
}
