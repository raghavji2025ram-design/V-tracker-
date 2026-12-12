package com.example.tracker

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.media.FaceDetector
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Automatic subject/face target lock for one-tap Reels/TikTok/Shorts framing and tracking.
 * 1. Uses Android FaceDetector on a downscaled RGB_565 frame to lock onto faces first.
 * 2. Falls back to strongest central gradient corner energy cluster when no face is present.
 */
object SubjectDetector {

    data class DetectedTarget(
        val xNorm: Float,
        val yNorm: Float,
        val suggestedRadiusNorm: Float,
        val label: String
    )

    fun detectPrimarySubject(bitmap: Bitmap): DetectedTarget {
        if (bitmap.width <= 0 || bitmap.height <= 0) {
            return DetectedTarget(0.5f, 0.5f, 0.06f, "Center Target")
        }

        // 1. Face Detection on scaled RGB_565 frame (FaceDetector requires even width)
        val targetW = 360
        val scale = (targetW.toFloat() / bitmap.width.toFloat()).coerceIn(0.1f, 1f)
        val w = (((bitmap.width * scale).roundToInt()).coerceAtLeast(64) / 2) * 2
        val h = (bitmap.height * (w.toFloat() / bitmap.width.toFloat())).roundToInt().coerceAtLeast(64)

        val small = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val rgb565 = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        Canvas(rgb565).drawBitmap(small, 0f, 0f, null)

        val faces = arrayOfNulls<FaceDetector.Face>(3)
        val detector = FaceDetector(w, h, 3)
        val count = detector.findFaces(rgb565, faces)

        if (count > 0) {
            var bestFace: FaceDetector.Face? = null
            var bestScore = -1f
            for (i in 0 until count) {
                val f = faces[i] ?: continue
                val score = f.confidence() * f.eyesDistance()
                if (score > bestScore) {
                    bestScore = score
                    bestFace = f
                }
            }
            if (bestFace != null) {
                val mid = PointF()
                bestFace.getMidPoint(mid)
                val cxNorm = (mid.x / w.toFloat()).coerceIn(0.08f, 0.92f)
                val cyNorm = (mid.y / h.toFloat()).coerceIn(0.08f, 0.92f)
                val eyeDistNorm = bestFace.eyesDistance() / min(w, h).toFloat()
                val radius = (eyeDistNorm * 1.45f).coerceIn(0.045f, 0.16f)
                small.recycle()
                rgb565.recycle()
                return DetectedTarget(cxNorm, cyNorm, radius, "Face Locked")
            }
        }

        // 2. Fallback: find highest-gradient trackable corner cluster near center
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        small.recycle()
        rgb565.recycle()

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
                // Slight center bias so edge HUDs don't steal lock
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

        return DetectedTarget(bestCx.coerceIn(0.1f, 0.9f), bestCy.coerceIn(0.1f, 0.9f), 0.06f, "Subject Locked")
    }
}
