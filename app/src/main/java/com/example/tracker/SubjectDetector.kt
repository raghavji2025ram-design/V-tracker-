package com.example.tracker

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.media.FaceDetector
import com.example.models.AutoFrameSuggestion
import com.example.models.FramingAspect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Automatic subject/face target lock & smart Auto-Frame suggestions for Reels/TikTok/Shorts.
 * 1. Uses Android FaceDetector on a downscaled RGB_565 frame to detect up to 3 faces.
 * 2. Falls back to strongest gradient corner clusters when no face is present.
 * 3. Generates actionable AutoFrameSuggestion presets tailored to the detected targets.
 */
object SubjectDetector {

    data class DetectedTarget(
        val xNorm: Float,
        val yNorm: Float,
        val suggestedRadiusNorm: Float,
        val label: String
    )

    fun detectPrimarySubject(bitmap: Bitmap): DetectedTarget {
        val suggestions = generateAutoFrameSuggestions(bitmap)
        val top = suggestions.firstOrNull()
        return if (top != null) {
            DetectedTarget(
                xNorm = top.xNorm,
                yNorm = top.yNorm,
                suggestedRadiusNorm = top.radiusNorm,
                label = if (top.isFace) "Face Locked" else "Subject Locked"
            )
        } else {
            DetectedTarget(0.5f, 0.5f, 0.06f, "Center Target")
        }
    }

    fun generateAutoFrameSuggestions(bitmap: Bitmap): List<AutoFrameSuggestion> {
        if (bitmap.width <= 0 || bitmap.height <= 0) return emptyList()

        val targetW = 320
        val scale = (targetW.toFloat() / bitmap.width.toFloat()).coerceIn(0.1f, 1f)
        val w = (((bitmap.width * scale).roundToInt()).coerceAtLeast(64) / 2) * 2
        val h = (bitmap.height * (w.toFloat() / bitmap.width.toFloat())).roundToInt().coerceAtLeast(64)

        val small = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val rgb565 = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        Canvas(rgb565).drawBitmap(small, 0f, 0f, null)

        val faces = arrayOfNulls<FaceDetector.Face>(3)
        val detector = FaceDetector(w, h, 3)
        val count = detector.findFaces(rgb565, faces)

        val suggestions = mutableListOf<AutoFrameSuggestion>()
        val detectedFaces = mutableListOf<Triple<Float, Float, Float>>() // x, y, radius

        if (count > 0) {
            val ranked = (0 until count).mapNotNull { i -> faces[i] }
                .sortedByDescending { it.confidence() * it.eyesDistance() }

            ranked.forEachIndexed { idx, face ->
                val mid = PointF()
                face.getMidPoint(mid)
                val cx = (mid.x / w.toFloat()).coerceIn(0.08f, 0.92f)
                val cy = (mid.y / h.toFloat()).coerceIn(0.08f, 0.92f)
                val eyeDistNorm = face.eyesDistance() / min(w, h).toFloat()
                val radius = (eyeDistNorm * 1.45f).coerceIn(0.045f, 0.16f)
                val conf = face.confidence().coerceIn(0.5f, 1f)
                detectedFaces.add(Triple(cx, cy, radius))

                if (idx == 0) {
                    suggestions.add(
                        AutoFrameSuggestion(
                            id = "face_reels_0",
                            title = "Face · 9:16 Reels",
                            subtitle = "Auto-follow face",
                            xNorm = cx,
                            yNorm = cy,
                            radiusNorm = radius,
                            suggestedAspect = FramingAspect.VERTICAL_9_16,
                            suggestedZoom = 1.20f,
                            suggestedHeadroomY = -0.05f,
                            confidence = conf,
                            isFace = true
                        )
                    )
                    suggestions.add(
                        AutoFrameSuggestion(
                            id = "face_tight_0",
                            title = "Tight · 1:1 Close-Up",
                            subtitle = "1.65x portrait crop",
                            xNorm = cx,
                            yNorm = cy,
                            radiusNorm = radius,
                            suggestedAspect = FramingAspect.SQUARE_1_1,
                            suggestedZoom = 1.65f,
                            suggestedHeadroomY = -0.04f,
                            confidence = conf,
                            isFace = true
                        )
                    )
                    suggestions.add(
                        AutoFrameSuggestion(
                            id = "face_4_5_0",
                            title = "Feed · 4:5 Portrait",
                            subtitle = "Balanced framing",
                            xNorm = cx,
                            yNorm = cy,
                            radiusNorm = radius,
                            suggestedAspect = FramingAspect.PORTRAIT_4_5,
                            suggestedZoom = 1.15f,
                            suggestedHeadroomY = -0.04f,
                            confidence = conf,
                            isFace = true
                        )
                    )
                } else {
                    suggestions.add(
                        AutoFrameSuggestion(
                            id = "face_reels_$idx",
                            title = "Face #${idx + 1} · 9:16",
                            subtitle = "Secondary face",
                            xNorm = cx,
                            yNorm = cy,
                            radiusNorm = radius,
                            suggestedAspect = FramingAspect.VERTICAL_9_16,
                            suggestedZoom = 1.25f,
                            suggestedHeadroomY = -0.05f,
                            confidence = conf,
                            isFace = true
                        )
                    )
                }
            }
        }

        // Gradient saliency cluster fallback / secondary option
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        small.recycle()
        rgb565.recycle()

        if (detectedFaces.isEmpty()) {
            val luma = FloatArray(w * h)
            for (i in pixels.indices) {
                val p = pixels[i]
                luma[i] = 0.299f * ((p ushr 16) and 0xFF) +
                    0.587f * ((p ushr 8) and 0xFF) +
                    0.114f * (p and 0xFF)
            }

            val cell = 16
            val gxCount = (w / cell).coerceAtLeast(3)
            val gyCount = (h / cell).coerceAtLeast(3)
            var bestEnergy = -1f
            var bestCx = 0.5f
            var bestCy = 0.5f

            for (cy in 1 until gyCount - 1) {
                for (cx in 1 until gxCount - 1) {
                    val px0 = cx * cell
                    val py0 = cy * cell
                    var energy = 0f
                    for (y in py0 + 1 until min(h - 1, py0 + cell - 1) step 2) {
                        for (x in px0 + 1 until min(w - 1, px0 + cell - 1) step 2) {
                            val dx = abs(luma[y * w + x + 1] - luma[y * w + x - 1])
                            val dy = abs(luma[(y + 1) * w + x] - luma[(y - 1) * w + x])
                            energy += min(dx, dy) + 0.25f * max(dx, dy)
                        }
                    }
                    val nx = (px0 + cell * 0.5f) / w.toFloat()
                    val ny = (py0 + cell * 0.5f) / h.toFloat()
                    val centerWeight = 1f - 0.35f * (abs(nx - 0.5f) + abs(ny - 0.5f))
                    val score = energy * centerWeight
                    if (score > bestEnergy) {
                        bestEnergy = score
                        bestCx = nx
                        bestCy = ny
                    }
                }
            }

            val sx = bestCx.coerceIn(0.12f, 0.88f)
            val sy = bestCy.coerceIn(0.12f, 0.88f)
            suggestions.add(
                AutoFrameSuggestion(
                    id = "subj_reels",
                    title = "Subject · 9:16 Reels",
                    subtitle = "Lock & track target",
                    xNorm = sx,
                    yNorm = sy,
                    radiusNorm = 0.065f,
                    suggestedAspect = FramingAspect.VERTICAL_9_16,
                    suggestedZoom = 1.25f,
                    suggestedHeadroomY = 0f,
                    confidence = 0.82f,
                    isFace = false
                )
            )
            suggestions.add(
                AutoFrameSuggestion(
                    id = "subj_square",
                    title = "Focus · 1:1 Square",
                    subtitle = "1.45x subject punch",
                    xNorm = sx,
                    yNorm = sy,
                    radiusNorm = 0.065f,
                    suggestedAspect = FramingAspect.SQUARE_1_1,
                    suggestedZoom = 1.45f,
                    suggestedHeadroomY = 0f,
                    confidence = 0.82f,
                    isFace = false
                )
            )
            suggestions.add(
                AutoFrameSuggestion(
                    id = "subj_tight_orig",
                    title = "Zoom · 1.8x Follow",
                    subtitle = "Keep original frame",
                    xNorm = sx,
                    yNorm = sy,
                    radiusNorm = 0.065f,
                    suggestedAspect = FramingAspect.ORIGINAL,
                    suggestedZoom = 1.80f,
                    suggestedHeadroomY = 0f,
                    confidence = 0.80f,
                    isFace = false
                )
            )
        }

        return suggestions
    }
}
