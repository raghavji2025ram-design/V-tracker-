package com.example

import androidx.compose.ui.graphics.Color as ComposeColor
import com.example.export.DataExporter
import com.example.export.LayerRenderer
import com.example.models.EngineSettings
import com.example.models.FramingAspect
import com.example.models.FramingSettings
import com.example.models.KeyframeData
import com.example.models.SmoothingMethod
import com.example.models.TrackerInstance
import com.example.models.TrackingMode
import com.example.tracker.OpticalFlowTracker
import com.example.tracker.PathProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp

class OpticalFlowTrackerTest {

    private fun renderGaussianTargetLuma(width: Int, height: Int, cx: Float, cy: Float): FloatArray {
        val luma = FloatArray(width * height) { 28f }
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x - cx
                val dy = y - cy
                val ring = exp(-(dx * dx + dy * dy) / (2f * 14f * 14f)) * 180f
                val corner = if (dx > 0f && dy > 0f) 45f else if (dx < 0f && dy < 0f) 45f else 0f
                luma[y * width + x] = (28f + ring + corner).coerceIn(0f, 255f)
            }
        }
        return luma
    }

    @Test
    fun `pyramidal LK tracks fast multi-pixel displacement accurately`() {
        val w = 320
        val h = 180
        val tracker = OpticalFlowTracker()

        val startX = 110f
        val startY = 85f
        val endX = 128.4f
        val endY = 94.2f

        val luma0 = renderGaussianTargetLuma(w, h, startX, startY)
        val luma1 = renderGaussianTargetLuma(w, h, endX, endY)

        val pyr0 = tracker.buildPyramidFromLuma(luma0, w, h, numLevels = 3)
        val pyr1 = tracker.buildPyramidFromLuma(luma1, w, h, numLevels = 3)

        val (outXNorm, outYNorm, valid) = tracker.trackPointPyramidalLK(
            prevPyramid = pyr0,
            currPyramid = pyr1,
            xNorm = startX / w,
            yNorm = startY / h,
            winRadiusPx = 14
        )

        val trackedPxX = outXNorm * w
        val trackedPxY = outYNorm * h

        assertTrue("Expected LK convergence", valid)
        assertTrue("X error too large: expected $endX got $trackedPxX", abs(trackedPxX - endX) < 1.2f)
        assertTrue("Y error too large: expected $endY got $trackedPxY", abs(trackedPxY - endY) < 1.2f)
    }

    @Test
    fun `kalman smoothing reduces jitter while preserving manual keyframes`() {
        val raw = mutableMapOf<Int, KeyframeData>()
        for (f in 0 until 20) {
            val jitter = if (f % 2 == 0) 0.015f else -0.015f
            val isManual = (f == 0 || f == 19)
            raw[f] = KeyframeData(
                frameIndex = f,
                x = 0.2f + f * 0.02f + (if (isManual) 0f else jitter),
                y = 0.5f + (if (isManual) 0f else jitter),
                confidence = 0.85f,
                isManualKeyframe = isManual
            )
        }
        val instance = TrackerInstance(
            name = "TRK-1",
            color = ComposeColor(0xFFF59E0B),
            smoothingMethod = SmoothingMethod.KALMAN,
            smoothingStrength = 0.75f,
            keyframes = raw
        )

        val smoothed = PathProcessor.applySmoothing(instance)
        assertEquals(0.2f, smoothed.keyframes[0]!!.smoothX, 1e-4f)
        assertEquals(0.5f, smoothed.keyframes[19]!!.smoothY, 1e-4f)

        val midRawErr = abs(smoothed.keyframes[10]!!.y - 0.5f)
        val midSmoothErr = abs(smoothed.keyframes[10]!!.smoothY - 0.5f)
        assertTrue("Expected smoothing to reduce jitter ($midSmoothErr < $midRawErr)", midSmoothErr < midRawErr)
    }

    @Test
    fun `gaussian smoothing reduces high-frequency oscillation`() {
        val raw = (0 until 15).associateWith { f ->
            val spike = if (f == 7) 0.04f else 0f
            KeyframeData(frameIndex = f, x = 0.5f, y = 0.5f + spike, confidence = 0.9f)
        }
        val instance = TrackerInstance(
            name = "TRK-1",
            color = ComposeColor(0xFFF59E0B),
            smoothingMethod = SmoothingMethod.GAUSSIAN,
            smoothingStrength = 0.8f,
            keyframes = raw
        )
        val smoothed = PathProcessor.applySmoothing(instance)
        assertTrue(smoothed.keyframes[7]!!.smoothY < 0.525f)
    }

    @Test
    fun `manual keyframe edit re-interpolates neighbor frames smoothly`() {
        val kfs = (0..10).associateWith { f ->
            KeyframeData(
                frameIndex = f,
                x = 0.5f,
                y = 0.5f,
                isManualKeyframe = (f == 0)
            )
        }
        val updated = PathProcessor.applyManualCorrectionAndReinterpolate(
            keyframes = kfs,
            editedFrame = 10,
            newX = 0.7f,
            newY = 0.5f
        )
        assertEquals(0.7f, updated[10]!!.x, 1e-4f)
        assertTrue(updated[10]!!.isManualKeyframe)
        assertEquals(0.5f, updated[0]!!.x, 1e-4f)
        assertEquals(0.6f, updated[5]!!.x, 0.02f)
    }

    @Test
    fun `auto framing follows subject inside 9_16 viewport with invertible transforms`() {
        val tracker = TrackerInstance(
            name = "TRK-1",
            color = ComposeColor(0xFFF59E0B),
            mode = TrackingMode.AUTO_FRAME,
            anchorFrame = 0,
            keyframes = mapOf(
                0 to KeyframeData(frameIndex = 0, x = 0.72f, y = 0.45f, smoothX = 0.72f, smoothY = 0.45f)
            )
        )
        val framing = FramingSettings(
            aspect = FramingAspect.VERTICAL_9_16,
            zoom = 1.2f,
            autoFrameFollow = true,
            autoFrameDamping = 0f,
            autoFrameHeadroomY = 0f
        )
        val vp = LayerRenderer.computeCameraViewport(
            srcWidth = 1920,
            srcHeight = 1080,
            outWidth = 720,
            outHeight = 1280,
            frameIndex = 0,
            trackers = listOf(tracker),
            framing = framing,
            applyStabilization = true
        )

        assertTrue("Expected camera to follow subject rightward", vp.camCenterX > 0.65f)
        assertTrue("Expected camera crop clamped within bounds", vp.camCenterX + vp.cropWNorm * 0.5f <= 1.0001f)

        val (cx, cy) = vp.sourceNormToCanvas(0.72f, 0.45f)
        val (rx, ry) = vp.canvasToSourceNorm(cx, cy)
        assertEquals(0.72f, rx, 1e-3f)
        assertEquals(0.45f, ry, 1e-3f)
    }

    @Test
    fun `shareable config text summarizes framing and trackers cleanly`() {
        val tracker = TrackerInstance(
            name = "TRK-1",
            color = ComposeColor(0xFFF59E0B),
            mode = TrackingMode.AUTO_FRAME
        )
        val summary = DataExporter.buildShareableConfigText(
            metadata = null,
            trackers = listOf(tracker),
            layers = emptyList(),
            framing = FramingSettings(aspect = FramingAspect.VERTICAL_9_16, autoFrameFollow = true),
            settings = EngineSettings(),
            inFrame = 0,
            outFrame = 100
        )
        assertTrue(summary.contains("Reels 9:16"))
        assertTrue(summary.contains("Auto-Follow: ON"))
        assertTrue(summary.contains("TRK-1"))
    }
}
