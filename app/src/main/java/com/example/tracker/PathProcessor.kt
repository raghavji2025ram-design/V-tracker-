package com.example.tracker

import com.example.models.KeyframeData
import com.example.models.PlanarCorners
import com.example.models.SmoothingMethod
import com.example.models.TrackerInstance
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Handles post-tracking path operations:
 * 1. Manual keyframe correction with smooth cubic-blend re-interpolation between adjacent keyframes.
 * 2. Gaussian & Constant-Velocity Kalman smoothing filters to remove handheld jitter.
 */
object PathProcessor {

    /**
     * Applies a manual keyframe adjustment at [editedFrame] and smoothly re-interpolates
     * neighboring tracked frames between the previous and next manual keyframes.
     */
    fun applyManualCorrectionAndReinterpolate(
        keyframes: Map<Int, KeyframeData>,
        editedFrame: Int,
        newX: Float,
        newY: Float,
        newPlanarCorners: PlanarCorners? = null
    ): Map<Int, KeyframeData> {
        val mutable = keyframes.toMutableMap()
        val existing = mutable[editedFrame]

        val clampedX = newX.coerceIn(0f, 1f)
        val clampedY = newY.coerceIn(0f, 1f)

        val deltaX = if (existing != null) clampedX - existing.x else 0f
        val deltaY = if (existing != null) clampedY - existing.y else 0f

        mutable[editedFrame] = (existing ?: KeyframeData(editedFrame, clampedX, clampedY)).copy(
            x = clampedX,
            y = clampedY,
            confidence = 1.0f,
            isManualKeyframe = true,
            isLowConfidence = false,
            planarCorners = newPlanarCorners ?: existing?.planarCorners
        )

        if (mutable.size <= 1 || (abs(deltaX) < 1e-5f && abs(deltaY) < 1e-5f)) {
            return mutable
        }

        val sortedFrames = mutable.keys.sorted()
        val editedPos = sortedFrames.indexOf(editedFrame)
        if (editedPos == -1) return mutable

        // Find left boundary (previous manual keyframe or start of tracked segment)
        var leftBoundIdx = 0
        for (i in (editedPos - 1) downTo 0) {
            if (mutable[sortedFrames[i]]?.isManualKeyframe == true) {
                leftBoundIdx = i
                break
            }
        }
        // Find right boundary (next manual keyframe or end of tracked segment)
        var rightBoundIdx = sortedFrames.lastIndex
        for (i in (editedPos + 1) until sortedFrames.size) {
            if (mutable[sortedFrames[i]]?.isManualKeyframe == true) {
                rightBoundIdx = i
                break
            }
        }

        // Propagate smooth cosine-eased offset to non-manual frames on left side
        val leftSpan = editedPos - leftBoundIdx
        if (leftSpan > 1) {
            for (i in (leftBoundIdx + 1) until editedPos) {
                val frame = sortedFrames[i]
                val kf = mutable[frame] ?: continue
                if (kf.isManualKeyframe) continue
                val t = (i - leftBoundIdx).toFloat() / leftSpan.toFloat()
                val weight = 0.5f * (1f - cos(PI.toFloat() * t))
                val updatedX = (kf.x + deltaX * weight).coerceIn(0f, 1f)
                val updatedY = (kf.y + deltaY * weight).coerceIn(0f, 1f)
                mutable[frame] = kf.copy(
                    x = updatedX,
                    y = updatedY,
                    planarCorners = kf.planarCorners?.offsetBy(deltaX * weight, deltaY * weight)
                )
            }
        }

        // Propagate smooth cosine-eased offset to non-manual frames on right side
        val rightSpan = rightBoundIdx - editedPos
        if (rightSpan > 1) {
            for (i in (editedPos + 1) until rightBoundIdx) {
                val frame = sortedFrames[i]
                val kf = mutable[frame] ?: continue
                if (kf.isManualKeyframe) continue
                val t = (rightBoundIdx - i).toFloat() / rightSpan.toFloat()
                val weight = 0.5f * (1f - cos(PI.toFloat() * t))
                val updatedX = (kf.x + deltaX * weight).coerceIn(0f, 1f)
                val updatedY = (kf.y + deltaY * weight).coerceIn(0f, 1f)
                mutable[frame] = kf.copy(
                    x = updatedX,
                    y = updatedY,
                    planarCorners = kf.planarCorners?.offsetBy(deltaX * weight, deltaY * weight)
                )
            }
        }

        return mutable
    }

    /**
     * Recomputes smoothX/smoothY/smoothScale/smoothRotationDeg/smoothPlanarCorners
     * on every KeyframeData inside the TrackerInstance according to its smoothing method & strength.
     */
    fun applySmoothing(tracker: TrackerInstance): TrackerInstance {
        if (tracker.keyframes.isEmpty()) return tracker
        val sortedKeys = tracker.keyframes.keys.sorted()
        val ordered = sortedKeys.map { tracker.keyframes.getValue(it) }

        if (tracker.smoothingMethod == SmoothingMethod.NONE || tracker.smoothingStrength <= 0.01f || ordered.size < 3) {
            val resetMap = ordered.associate { kf ->
                kf.frameIndex to kf.copy(
                    smoothX = kf.x,
                    smoothY = kf.y,
                    smoothScale = kf.scale,
                    smoothRotationDeg = kf.rotationDeg,
                    smoothPlanarCorners = kf.planarCorners
                )
            }
            return tracker.copy(keyframes = resetMap)
        }

        val smoothedList = when (tracker.smoothingMethod) {
            SmoothingMethod.GAUSSIAN -> smoothGaussian(ordered, tracker.smoothingStrength)
            SmoothingMethod.KALMAN -> smoothKalmanBidirectional(ordered, tracker.smoothingStrength)
            SmoothingMethod.NONE -> ordered
        }

        return tracker.copy(keyframes = smoothedList.associateBy { it.frameIndex })
    }

    private fun smoothGaussian(frames: List<KeyframeData>, strength: Float): List<KeyframeData> {
        val radius = (strength * 10f).roundToInt().coerceIn(1, 12)
        val sigma = (strength * 4.5f).coerceAtLeast(0.6f)
        val twoSigmaSq = 2f * sigma * sigma

        return frames.mapIndexed { idx, kf ->
            if (kf.isManualKeyframe) {
                kf.copy(
                    smoothX = kf.x,
                    smoothY = kf.y,
                    smoothScale = kf.scale,
                    smoothRotationDeg = kf.rotationDeg,
                    smoothPlanarCorners = kf.planarCorners
                )
            } else {
                var wSum = 0f
                var sx = 0f
                var sy = 0f
                var ss = 0f
                var sr = 0f
                var tlX = 0f; var tlY = 0f
                var trX = 0f; var trY = 0f
                var brX = 0f; var brY = 0f
                var blX = 0f; var blY = 0f
                var hasPlanar = kf.planarCorners != null

                for (j in (idx - radius)..(idx + radius)) {
                    val sampleIdx = j.coerceIn(0, frames.lastIndex)
                    val sample = frames[sampleIdx]
                    val dist = (j - idx).toFloat()
                    val w = exp(-(dist * dist) / twoSigmaSq) * (0.4f + 0.6f * sample.confidence)
                    wSum += w
                    sx += sample.x * w
                    sy += sample.y * w
                    ss += sample.scale * w
                    sr += sample.rotationDeg * w
                    val pc = sample.planarCorners
                    if (hasPlanar && pc != null) {
                        tlX += pc.topLeftX * w; tlY += pc.topLeftY * w
                        trX += pc.topRightX * w; trY += pc.topRightY * w
                        brX += pc.bottomRightX * w; brY += pc.bottomRightY * w
                        blX += pc.bottomLeftX * w; blY += pc.bottomLeftY * w
                    } else {
                        hasPlanar = false
                    }
                }
                val inv = if (wSum > 1e-6f) 1f / wSum else 1f
                kf.copy(
                    smoothX = (sx * inv).coerceIn(0f, 1f),
                    smoothY = (sy * inv).coerceIn(0f, 1f),
                    smoothScale = ss * inv,
                    smoothRotationDeg = sr * inv,
                    smoothPlanarCorners = if (hasPlanar) {
                        PlanarCorners(
                            tlX * inv, tlY * inv,
                            trX * inv, trY * inv,
                            brX * inv, brY * inv,
                            blX * inv, blY * inv
                        )
                    } else kf.planarCorners
                )
            }
        }
    }

    /**
     * Forward-backward Constant-Velocity Kalman filter (zero-phase lag).
     * Uses primitive FloatArrays with zero intermediate List allocations.
     */
    private fun smoothKalmanBidirectional(frames: List<KeyframeData>, strength: Float): List<KeyframeData> {
        val n = frames.size
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        val scales = FloatArray(n)
        val rots = FloatArray(n)
        val confs = FloatArray(n)
        val manuals = BooleanArray(n)

        for (i in 0 until n) {
            val kf = frames[i]
            xs[i] = kf.x
            ys[i] = kf.y
            scales[i] = kf.scale
            rots[i] = kf.rotationDeg
            confs[i] = kf.confidence
            manuals[i] = kf.isManualKeyframe
        }

        val fwdX = FloatArray(n); val bwdX = FloatArray(n)
        val fwdY = FloatArray(n); val bwdY = FloatArray(n)
        val fwdS = FloatArray(n); val bwdS = FloatArray(n)
        val fwdR = FloatArray(n); val bwdR = FloatArray(n)

        run1DKalman(xs, confs, manuals, strength, reverse = false, out = fwdX)
        run1DKalman(xs, confs, manuals, strength, reverse = true, out = bwdX)
        run1DKalman(ys, confs, manuals, strength, reverse = false, out = fwdY)
        run1DKalman(ys, confs, manuals, strength, reverse = true, out = bwdY)
        run1DKalman(scales, confs, manuals, strength, reverse = false, out = fwdS)
        run1DKalman(scales, confs, manuals, strength, reverse = true, out = bwdS)
        run1DKalman(rots, confs, manuals, strength, reverse = false, out = fwdR)
        run1DKalman(rots, confs, manuals, strength, reverse = true, out = bwdR)

        return frames.mapIndexed { i, kf ->
            if (kf.isManualKeyframe) {
                kf.copy(
                    smoothX = kf.x,
                    smoothY = kf.y,
                    smoothScale = kf.scale,
                    smoothRotationDeg = kf.rotationDeg,
                    smoothPlanarCorners = kf.planarCorners
                )
            } else {
                val sx = ((fwdX[i] + bwdX[i]) * 0.5f).coerceIn(0f, 1f)
                val sy = ((fwdY[i] + bwdY[i]) * 0.5f).coerceIn(0f, 1f)
                val dx = sx - kf.x
                val dy = sy - kf.y
                kf.copy(
                    smoothX = sx,
                    smoothY = sy,
                    smoothScale = (fwdS[i] + bwdS[i]) * 0.5f,
                    smoothRotationDeg = (fwdR[i] + bwdR[i]) * 0.5f,
                    smoothPlanarCorners = kf.planarCorners?.offsetBy(dx, dy)
                )
            }
        }
    }

    private fun run1DKalman(
        values: FloatArray,
        confidences: FloatArray,
        manualFlags: BooleanArray,
        strength: Float,
        reverse: Boolean,
        out: FloatArray
    ) {
        val n = values.size
        if (n == 0) return

        val firstIdx = if (reverse) n - 1 else 0
        var x = values[firstIdx]
        var v = 0f
        var p00 = 1e-3f
        var p01 = 0f
        var p11 = 1e-3f

        val clampedStrength = strength.coerceIn(0f, 0.98f)
        val qPos = 1e-5f * (1.2f - clampedStrength)
        val qVel = 5e-5f * (1.2f - clampedStrength)
        val baseR = 5e-5f + strength * strength * 0.008f

        for (step in 0 until n) {
            val i = if (reverse) n - 1 - step else step
            val xPred = x + v
            val p00Pred = p00 + 2f * p01 + p11 + qPos
            val p01Pred = p01 + p11
            val p11Pred = p11 + qVel

            val conf = confidences[i].coerceIn(0.15f, 1f)
            val r = if (manualFlags[i]) 1e-7f else baseR / (conf * conf)
            val s = p00Pred + r
            val k0 = p00Pred / s
            val k1 = p01Pred / s

            val innov = values[i] - xPred
            x = xPred + k0 * innov
            v = v + k1 * innov

            p00 = (1f - k0) * p00Pred
            p01 = (1f - k0) * p01Pred
            p11 = p11Pred - k1 * p01Pred

            out[i] = x
        }
    }
}
