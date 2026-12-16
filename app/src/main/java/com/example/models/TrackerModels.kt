package com.example.models

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.EditorColors
import java.util.UUID

enum class TrackingMode(val label: String, val shortLabel: String) {
    POSITION("Position", "POS"),
    POS_SCALE_ROT("Pos + Scale + Rot", "P+S+R"),
    STABILIZE("Stabilize", "STAB"),
    AUTO_FRAME("Auto-Frame", "FRAME"),
    PLANAR("Planar 4-Corner", "PLANAR")
}

enum class FramingAspect(val label: String, val shortLabel: String, val ratio: Float?) {
    ORIGINAL("Original", "Original", null),
    VERTICAL_9_16("Reels 9:16", "9:16", 9f / 16f),
    PORTRAIT_4_5("Portrait 4:5", "4:5", 4f / 5f),
    SQUARE_1_1("Square 1:1", "1:1", 1f),
    LANDSCAPE_16_9("Wide 16:9", "16:9", 16f / 9f)
}

enum class TrackDirection {
    FORWARD,
    BACKWARD,
    BIDIRECTIONAL
}

enum class SmoothingMethod(val label: String) {
    NONE("Raw (Off)"),
    GAUSSIAN("Gaussian"),
    KALMAN("Kalman")
}

enum class LayerType(val label: String) {
    TEXT("Text"),
    IMAGE("Image"),
    BLUR("Blur"),
    MOSAIC("Mosaic")
}

enum class InspectorTab(val label: String) {
    TRACKER("Camera Tracking"),
    FRAMING("Auto-Frame"),
    SMOOTH("Stabilization"),
    LAYERS("Effects"),
    EXPORT("Export")
}

data class PlanarCorners(
    val topLeftX: Float,
    val topLeftY: Float,
    val topRightX: Float,
    val topRightY: Float,
    val bottomRightX: Float,
    val bottomRightY: Float,
    val bottomLeftX: Float,
    val bottomLeftY: Float
) {
    fun center(): Pair<Float, Float> {
        val cx = (topLeftX + topRightX + bottomRightX + bottomLeftX) * 0.25f
        val cy = (topLeftY + topRightY + bottomRightY + bottomLeftY) * 0.25f
        return cx to cy
    }

    fun offsetBy(dx: Float, dy: Float): PlanarCorners = copy(
        topLeftX = topLeftX + dx,
        topLeftY = topLeftY + dy,
        topRightX = topRightX + dx,
        topRightY = topRightY + dy,
        bottomRightX = bottomRightX + dx,
        bottomRightY = bottomRightY + dy,
        bottomLeftX = bottomLeftX + dx,
        bottomLeftY = bottomLeftY + dy
    )
}

/**
 * Normalized coordinates [0..1] relative to video width/height for resolution-independent accuracy.
 */
data class KeyframeData(
    val frameIndex: Int,
    val x: Float,
    val y: Float,
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
    val confidence: Float = 1f,
    val isManualKeyframe: Boolean = false,
    val isLowConfidence: Boolean = false,
    val planarCorners: PlanarCorners? = null,
    // Smoothed values computed by PathProcessor
    val smoothX: Float = x,
    val smoothY: Float = y,
    val smoothScale: Float = scale,
    val smoothRotationDeg: Float = rotationDeg,
    val smoothPlanarCorners: PlanarCorners? = planarCorners
)

data class TrackerInstance(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val color: Color,
    val mode: TrackingMode = TrackingMode.POSITION,
    val anchorFrame: Int = 0,
    // Pattern box normalized half-width/half-height
    val patternRadiusNorm: Float = 0.05f,
    // Search box normalized half-width/half-height (larger than pattern box)
    val searchRadiusNorm: Float = 0.13f,
    val smoothingMethod: SmoothingMethod = SmoothingMethod.KALMAN,
    val smoothingStrength: Float = 0.40f,
    val keyframes: Map<Int, KeyframeData> = emptyMap(),
    val isEnabled: Boolean = true
) {
    fun colorHex(): String {
        val r = (color.red * 255).toInt().coerceIn(0, 255)
        val g = (color.green * 255).toInt().coerceIn(0, 255)
        val b = (color.blue * 255).toInt().coerceIn(0, 255)
        return String.format("#%02X%02X%02X", r, g, b)
    }
}

data class AttachedLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: LayerType,
    val trackerId: String,
    val offsetX: Float = 0f, // Normalized [-0.5..0.5]
    val offsetY: Float = -0.08f,
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
    val opacity: Float = 1f,
    // Text specific
    val textContent: String = "TRACKED LABEL",
    val textColorArgb: Int = 0xFFF59E0B.toInt(),
    val textBgEnabled: Boolean = true,
    val textBgColorArgb: Int = 0xCC111113.toInt(),
    val textSizeSp: Float = 28f,
    // Image specific
    val imageUri: Uri? = null,
    val imageBitmap: Bitmap? = null,
    // Blur / Mosaic specific
    val effectWidthNorm: Float = 0.14f,
    val effectHeightNorm: Float = 0.10f,
    val effectIntensity: Float = 0.65f,
    val isVisible: Boolean = true
)

data class FramingSettings(
    val aspect: FramingAspect = FramingAspect.ORIGINAL,
    val zoom: Float = 1.0f, // 1.0x..3.0x camera zoom / framing crop
    val panOffsetX: Float = 0f, // Manual framing offset [-0.4..0.4]
    val panOffsetY: Float = 0f,
    val autoFrameFollow: Boolean = false, // Reels/Shorts/TikTok dynamic subject follow
    val autoFrameDamping: Float = 0.65f, // 0..1 smoothness of camera follow
    val autoFrameHeadroomY: Float = -0.04f, // Slightly upper-center for faces
    val stabilizeStrength: Float = 0.85f,
    val stabilizeAutoZoom: Boolean = true
)

data class AutoFrameSuggestion(
    val id: String,
    val title: String,
    val subtitle: String,
    val xNorm: Float,
    val yNorm: Float,
    val radiusNorm: Float,
    val suggestedAspect: FramingAspect,
    val suggestedZoom: Float,
    val suggestedHeadroomY: Float,
    val confidence: Float,
    val isFace: Boolean
)

data class EngineSettings(
    val autoUpdateIntervalFrames: Int = 5, // Pattern auto-update every N frames (0 = disabled)
    val confidenceThreshold: Float = 0.58f,
    val downscaleWidth: Int = 480, // Process downscaled frames for LK speed, then full-res NCC refine
    val thermalThrottleEnabled: Boolean = true,
    val showMotionTrail: Boolean = true,
    val showSearchBoxes: Boolean = true,
    val showHudMetrics: Boolean = true,
    val previewStabilized: Boolean = true
)

data class VideoMetadata(
    val uri: Uri,
    val displayName: String,
    val width: Int,
    val height: Int,
    val fps: Float,
    val durationMs: Long,
    val totalFrames: Int,
    val rotationDegrees: Int = 0
)

data class TrackingProgress(
    val currentFrame: Int,
    val processedCount: Int,
    val totalToProcess: Int,
    val fps: Float,
    val direction: TrackDirection,
    val activeTrackerName: String
)

data class ExportProgress(
    val currentFrame: Int,
    val totalFrames: Int,
    val fps: Float,
    val stageLabel: String
)

sealed class TrackingStatus {
    data object Idle : TrackingStatus()
    data class Running(val progress: TrackingProgress) : TrackingStatus()
    data class PausedLowConfidence(
        val frameIndex: Int,
        val confidence: Float,
        val trackerId: String,
        val direction: TrackDirection,
        val reason: String
    ) : TrackingStatus()
    data class Completed(val trackedFrames: Int, val avgConfidence: Float) : TrackingStatus()
    data class Error(val message: String) : TrackingStatus()
}

sealed class ExportStatus {
    data object Idle : ExportStatus()
    data class Running(val progress: ExportProgress) : ExportStatus()
    data class Completed(val message: String, val outputUri: Uri?, val mimeType: String) : ExportStatus()
    data class Error(val message: String) : ExportStatus()
}

fun formatTimecode(frameIndex: Int, fps: Float): String {
    val safeFps = fps.coerceAtLeast(1f)
    val fpsInt = safeFps.toInt().coerceAtLeast(1)
    val totalSeconds = frameIndex / fpsInt
    val frames = frameIndex % fpsInt
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d:%02d:%02d", hours, minutes, seconds, frames)
}

fun nextTrackerColor(existingCount: Int): Color {
    return EditorColors.TrackerPalette[existingCount % EditorColors.TrackerPalette.size]
}
