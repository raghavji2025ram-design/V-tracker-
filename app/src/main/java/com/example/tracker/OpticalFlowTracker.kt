package com.example.tracker

import android.graphics.Bitmap
import com.example.models.KeyframeData
import com.example.models.PlanarCorners
import com.example.models.TrackingMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-device computer vision tracking engine implementing:
 * 1. Multi-scale Gaussian Pyramid (downscaled for speed & large-motion capture)
 * 2. Iterative Pyramidal Lucas-Kanade (LK) Optical Flow
 * 3. Full-resolution Normalized Cross-Correlation (NCC) sub-pixel refinement
 * 4. 2D Procrustes Scale + Rotation estimation & 4-corner Planar tracking
 * 5. Adaptive pattern template updates & out-of-frame / low-confidence detection
 */
class OpticalFlowTracker {

    data class GrayFrame(
        val width: Int,
        val height: Int,
        val data: FloatArray
    )

    data class GrayPyramid(
        val levels: List<GrayFrame>
    )

    data class PatternTemplate(
        val width: Int,
        val height: Int,
        val data: FloatArray,
        val mean: Float,
        val norm: Float
    )

    data class TrackStepResult(
        val keyframe: KeyframeData,
        val outOfFrame: Boolean
    )

    // Reusable scratch buffers to eliminate per-frame GC allocations during tracking
    private var pyrPixelsScratch = IntArray(0)
    private var templatePixelsScratch = IntArray(0)
    private var lkIxScratch = FloatArray(0)
    private var lkIyScratch = FloatArray(0)
    private var lkPrevValsScratch = FloatArray(0)
    private var nccPixelsScratch = IntArray(0)
    private var nccRoiLumaScratch = FloatArray(0)
    private var nccGridScratch = FloatArray(0)

    /**
     * Converts a full-res Bitmap into a downscaled grayscale Gaussian pyramid.
     * Memory-safe for 4K video because only the downscaled pyramid is retained in float buffers.
     */
    fun buildDownscaledPyramid(bitmap: Bitmap, targetWidth: Int, numLevels: Int = 4): GrayPyramid {
        val effectiveLevels = if (targetWidth >= 480) numLevels else 3
        val srcW = bitmap.width.coerceAtLeast(1)
        val srcH = bitmap.height.coerceAtLeast(1)
        val scale = (targetWidth.toFloat() / srcW.toFloat()).coerceIn(0.1f, 1.0f)
        val dstW = (srcW * scale).roundToInt().coerceAtLeast(64)
        val dstH = (srcH * scale).roundToInt().coerceAtLeast(64)

        val scaled = if (dstW == srcW && dstH == srcH) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, dstW, dstH, true)
        }

        val count = dstW * dstH
        if (pyrPixelsScratch.size < count) {
            pyrPixelsScratch = IntArray(count)
        }
        val pixels = pyrPixelsScratch
        scaled.getPixels(pixels, 0, dstW, 0, 0, dstW, dstH)
        if (scaled !== bitmap) {
            scaled.recycle()
        }

        val luma = FloatArray(count)
        for (i in 0 until count) {
            val p = pixels[i]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        return buildPyramidFromLuma(luma, dstW, dstH, effectiveLevels)
    }

    fun buildPyramidFromLuma(
        luma: FloatArray,
        width: Int,
        height: Int,
        numLevels: Int = 3
    ): GrayPyramid {
        val levels = mutableListOf(GrayFrame(width, height, luma))
        for (lvl in 1 until numLevels) {
            val prev = levels.last()
            if (prev.width < 32 || prev.height < 32) break
            levels.add(downsampleHalf(prev))
        }
        return GrayPyramid(levels)
    }

    private fun downsampleHalf(src: GrayFrame): GrayFrame {
        val nw = (src.width / 2).coerceAtLeast(16)
        val nh = (src.height / 2).coerceAtLeast(16)
        val dst = FloatArray(nw * nh)
        val w = src.width
        val h = src.height
        val s = src.data

        for (y in 0 until nh) {
            val sy = (y * 2).coerceAtMost(h - 1)
            val sy0 = (sy - 1).coerceAtLeast(0)
            val sy1 = (sy + 1).coerceAtMost(h - 1)
            for (x in 0 until nw) {
                val sx = (x * 2).coerceAtMost(w - 1)
                val sx0 = (sx - 1).coerceAtLeast(0)
                val sx1 = (sx + 1).coerceAtMost(w - 1)
                // 3x3 Gaussian-like smoothing downsample
                val sum =
                    s[sy0 * w + sx0] + 2f * s[sy0 * w + sx] + s[sy0 * w + sx1] +
                    2f * s[sy * w + sx0] + 4f * s[sy * w + sx] + 2f * s[sy * w + sx1] +
                    s[sy1 * w + sx0] + 2f * s[sy1 * w + sx] + s[sy1 * w + sx1]
                dst[y * nw + x] = sum / 16f
            }
        }
        return GrayFrame(nw, nh, dst)
    }

    /**
     * Extracts a normalized full-resolution grayscale pattern template from the Bitmap ROI.
     */
    fun extractFullResPattern(
        bitmap: Bitmap,
        centerXNorm: Float,
        centerYNorm: Float,
        patternRadiusNorm: Float,
        maxPatchDim: Int = 29
    ): PatternTemplate? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null

        val minDim = min(w, h).toFloat()
        val rawHalf = (patternRadiusNorm * minDim).roundToInt().coerceAtLeast(8)
        // Cap template processing size while keeping full-res sampling stride = 1 when small, or step when 4K
        val step = max(1, (rawHalf * 2) / maxPatchDim)
        val patchHalf = (rawHalf / step).coerceIn(6, maxPatchDim / 2)
        val patchSize = patchHalf * 2 + 1

        val cx = (centerXNorm * w).roundToInt()
        val cy = (centerYNorm * h).roundToInt()

        val roiHalfPx = patchHalf * step
        val left = (cx - roiHalfPx).coerceIn(0, w - 1)
        val top = (cy - roiHalfPx).coerceIn(0, h - 1)
        val right = (cx + roiHalfPx).coerceIn(0, w - 1)
        val bottom = (cy + roiHalfPx).coerceIn(0, h - 1)
        val roiW = (right - left + 1).coerceAtLeast(1)
        val roiH = (bottom - top + 1).coerceAtLeast(1)

        val roiCount = roiW * roiH
        if (templatePixelsScratch.size < roiCount) {
            templatePixelsScratch = IntArray(roiCount)
        }
        val pixels = templatePixelsScratch
        bitmap.getPixels(pixels, 0, roiW, left, top, roiW, roiH)

        val patch = FloatArray(patchSize * patchSize)
        var sum = 0.0
        for (py in 0 until patchSize) {
            val sampleY = (cy + (py - patchHalf) * step - top).coerceIn(0, roiH - 1)
            for (px in 0 until patchSize) {
                val sampleX = (cx + (px - patchHalf) * step - left).coerceIn(0, roiW - 1)
                val p = pixels[sampleY * roiW + sampleX]
                val luma = 0.299f * ((p ushr 16) and 0xFF) +
                    0.587f * ((p ushr 8) and 0xFF) +
                    0.114f * (p and 0xFF)
                patch[py * patchSize + px] = luma
                sum += luma
            }
        }
        val mean = (sum / patch.size).toFloat()
        var sqSum = 0.0
        for (i in patch.indices) {
            val d = patch[i] - mean
            sqSum += d * d
        }
        val norm = sqrt(sqSum).toFloat()
        return PatternTemplate(patchSize, patchSize, patch, mean, norm)
    }

    /**
     * Tracks one frame forward/backward from prevState using:
     * - Pyramidal Lucas-Kanade optical flow (downscaled frames)
     * - Full-res ROI Normalized Cross-Correlation + 2D parabolic sub-pixel refinement
     */
    fun trackFrame(
        prevPyramid: GrayPyramid,
        currPyramid: GrayPyramid,
        currFullBitmap: Bitmap,
        prevKeyframe: KeyframeData,
        mode: TrackingMode,
        patternRadiusNorm: Float,
        searchRadiusNorm: Float,
        template: PatternTemplate?,
        cornerTemplates: List<PatternTemplate?>? = null
    ): TrackStepResult {
        if (mode == TrackingMode.PLANAR && prevKeyframe.planarCorners != null) {
            return trackPlanarQuad(
                prevPyramid = prevPyramid,
                currPyramid = currPyramid,
                currFullBitmap = currFullBitmap,
                prevKeyframe = prevKeyframe,
                patternRadiusNorm = patternRadiusNorm * 0.7f,
                searchRadiusNorm = searchRadiusNorm,
                cornerTemplates = cornerTemplates
            )
        }

        val baseW = currPyramid.levels[0].width.toFloat()
        val baseH = currPyramid.levels[0].height.toFloat()

        val (lkXNorm, lkYNorm, lkValid) = trackPointPyramidalLK(
            prevPyramid = prevPyramid,
            currPyramid = currPyramid,
            xNorm = prevKeyframe.x,
            yNorm = prevKeyframe.y,
            winRadiusPx = ((patternRadiusNorm * min(baseW, baseH)).roundToInt()).coerceIn(6, 22)
        )

        val outOfBounds = lkXNorm < 0.01f || lkXNorm > 0.99f || lkYNorm < 0.01f || lkYNorm > 0.99f

        // Full-res NCC refinement within the search box around the LK prediction
        val nccResult = if (template != null && !outOfBounds) {
            refineWithFullResNCC(
                bitmap = currFullBitmap,
                predXNorm = lkXNorm,
                predYNorm = lkYNorm,
                patternRadiusNorm = patternRadiusNorm,
                searchRadiusNorm = searchRadiusNorm,
                template = template
            )
        } else {
            NccResult(lkXNorm, lkYNorm, if (lkValid && !outOfBounds) 0.65f else 0.1f)
        }

        // Blend LK + NCC when NCC confidence is solid, otherwise penalize confidence
        val finalX = nccResult.xNorm.coerceIn(0f, 1f)
        val finalY = nccResult.yNorm.coerceIn(0f, 1f)

        var newScale = prevKeyframe.scale
        var newRotDeg = prevKeyframe.rotationDeg
        var modeConfidenceFactor = 1f

        if (mode == TrackingMode.POS_SCALE_ROT || mode == TrackingMode.STABILIZE) {
            val sr = estimateScaleAndRotation(
                prevPyramid = prevPyramid,
                currPyramid = currPyramid,
                prevX = prevKeyframe.x,
                prevY = prevKeyframe.y,
                currX = finalX,
                currY = finalY,
                probeRadiusNorm = (patternRadiusNorm * 1.15f).coerceIn(0.03f, 0.14f)
            )
            if (sr != null) {
                newScale = (prevKeyframe.scale * sr.first).coerceIn(0.25f, 4.0f)
                newRotDeg = normalizeAngleDeg(prevKeyframe.rotationDeg + sr.second)
                modeConfidenceFactor = sr.third
            }
        }

        val edgeMargin = min(
            min(finalX, 1f - finalX),
            min(finalY, 1f - finalY)
        )
        val boundaryPenalty = if (edgeMargin < 0.015f) 0.35f else 1f
        val lkBonus = if (lkValid) 1f else 0.72f
        val rawConfidence = (nccResult.score * lkBonus * modeConfidenceFactor * boundaryPenalty)
            .coerceIn(0f, 1f)

        return TrackStepResult(
            keyframe = KeyframeData(
                frameIndex = prevKeyframe.frameIndex, // Caller overrides with target frameIndex
                x = finalX,
                y = finalY,
                scale = newScale,
                rotationDeg = newRotDeg,
                confidence = rawConfidence,
                isManualKeyframe = false,
                isLowConfidence = false,
                planarCorners = prevKeyframe.planarCorners
            ),
            outOfFrame = edgeMargin < 0.01f
        )
    }

    private fun trackPlanarQuad(
        prevPyramid: GrayPyramid,
        currPyramid: GrayPyramid,
        currFullBitmap: Bitmap,
        prevKeyframe: KeyframeData,
        patternRadiusNorm: Float,
        searchRadiusNorm: Float,
        cornerTemplates: List<PatternTemplate?>?
    ): TrackStepResult {
        val corners = prevKeyframe.planarCorners!!
        val pts = listOf(
            corners.topLeftX to corners.topLeftY,
            corners.topRightX to corners.topRightY,
            corners.bottomRightX to corners.bottomRightY,
            corners.bottomLeftX to corners.bottomLeftY
        )

        val baseW = currPyramid.levels[0].width.toFloat()
        val baseH = currPyramid.levels[0].height.toFloat()
        val winPx = ((patternRadiusNorm * min(baseW, baseH)).roundToInt()).coerceIn(5, 18)

        val trackedPts = mutableListOf<Pair<Float, Float>>()
        var minConf = 1f
        var sumConf = 0f
        var anyOut = false

        for (i in 0 until 4) {
            val (px, py) = pts[i]
            val (lkX, lkY, lkOk) = trackPointPyramidalLK(prevPyramid, currPyramid, px, py, winPx)
            val tmpl = cornerTemplates?.getOrNull(i)
            val ncc = if (tmpl != null) {
                refineWithFullResNCC(currFullBitmap, lkX, lkY, patternRadiusNorm, searchRadiusNorm * 0.75f, tmpl)
            } else {
                NccResult(lkX, lkY, if (lkOk) 0.68f else 0.2f)
            }
            val cx = ncc.xNorm.coerceIn(0f, 1f)
            val cy = ncc.yNorm.coerceIn(0f, 1f)
            if (cx < 0.01f || cx > 0.99f || cy < 0.01f || cy > 0.99f) anyOut = true
            trackedPts.add(cx to cy)
            minConf = min(minConf, ncc.score)
            sumConf += ncc.score
        }

        val updatedQuad = PlanarCorners(
            topLeftX = trackedPts[0].first, topLeftY = trackedPts[0].second,
            topRightX = trackedPts[1].first, topRightY = trackedPts[1].second,
            bottomRightX = trackedPts[2].first, bottomRightY = trackedPts[2].second,
            bottomLeftX = trackedPts[3].first, bottomLeftY = trackedPts[3].second
        )
        val (centerX, centerY) = updatedQuad.center()
        val quadConsistent = isConvexQuad(trackedPts)
        val avgConf = (sumConf / 4f) * (if (quadConsistent) 1f else 0.45f)

        return TrackStepResult(
            keyframe = KeyframeData(
                frameIndex = prevKeyframe.frameIndex,
                x = centerX,
                y = centerY,
                scale = prevKeyframe.scale,
                rotationDeg = prevKeyframe.rotationDeg,
                confidence = ((avgConf + minConf) * 0.5f).coerceIn(0f, 1f),
                planarCorners = updatedQuad
            ),
            outOfFrame = anyOut
        )
    }

    private fun isConvexQuad(pts: List<Pair<Float, Float>>): Boolean {
        if (pts.size != 4) return false
        var sign = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.first - a.first) * (c.second - b.second) -
                (b.second - a.second) * (c.first - b.first)
            if (abs(cross) < 1e-6f) return false
            val curSign = if (cross > 0f) 1 else -1
            if (sign == 0) sign = curSign else if (sign != curSign) return false
        }
        return true
    }

    /**
     * Multi-scale Pyramidal Lucas-Kanade optical flow solver.
     */
    internal fun trackPointPyramidalLK(
        prevPyramid: GrayPyramid,
        currPyramid: GrayPyramid,
        xNorm: Float,
        yNorm: Float,
        winRadiusPx: Int
    ): Triple<Float, Float, Boolean> {
        val levels = min(prevPyramid.levels.size, currPyramid.levels.size)
        if (levels == 0) return Triple(xNorm, yNorm, false)

        val baseW = prevPyramid.levels[0].width.toFloat()
        val baseH = prevPyramid.levels[0].height.toFloat()

        // Guess displacement at coarsest level
        var gx = 0f
        var gy = 0f
        var validOverall = true

        for (lvl in (levels - 1) downTo 0) {
            val prevImg = prevPyramid.levels[lvl]
            val currImg = currPyramid.levels[lvl]
            val scaleFactor = prevImg.width.toFloat() / baseW
            val px = xNorm * prevImg.width
            val py = yNorm * prevImg.height

            val winR = max(4, (winRadiusPx * scaleFactor).roundToInt().coerceAtLeast(4))
            val result = solveLucasKanadeLevel(
                prevImg = prevImg,
                currImg = currImg,
                px = px,
                py = py,
                initDx = gx,
                initDy = gy,
                winRadius = winR
            )

            gx = result.dx
            gy = result.dy
            if (lvl == 0) validOverall = result.converged

            if (lvl > 0) {
                gx *= 2f
                gy *= 2f
            }
        }

        val outX = ((xNorm * baseW + gx) / baseW).coerceIn(0f, 1f)
        val outY = ((yNorm * baseH + gy) / baseH).coerceIn(0f, 1f)
        return Triple(outX, outY, validOverall)
    }

    private data class LkLevelResult(val dx: Float, val dy: Float, val converged: Boolean)

    private fun solveLucasKanadeLevel(
        prevImg: GrayFrame,
        currImg: GrayFrame,
        px: Float,
        py: Float,
        initDx: Float,
        initDy: Float,
        winRadius: Int
    ): LkLevelResult {
        val w = prevImg.width
        val h = prevImg.height

        var gxx = 0.0
        var gxy = 0.0
        var gyy = 0.0

        val patchSize = (winRadius * 2 + 1)
        val patchCount = patchSize * patchSize
        if (lkIxScratch.size < patchCount) lkIxScratch = FloatArray(patchCount)
        if (lkIyScratch.size < patchCount) lkIyScratch = FloatArray(patchCount)
        if (lkPrevValsScratch.size < patchCount) lkPrevValsScratch = FloatArray(patchCount)
        val ixArr = lkIxScratch
        val iyArr = lkIyScratch
        val prevVals = lkPrevValsScratch

        var idx = 0
        for (wy in -winRadius..winRadius) {
            val sy = py + wy
            for (wx in -winRadius..winRadius) {
                val sx = px + wx
                val v = sampleBilinear(prevImg, sx, sy)
                // Central spatial derivatives
                val ix = 0.5f * (sampleBilinear(prevImg, sx + 1f, sy) - sampleBilinear(prevImg, sx - 1f, sy))
                val iy = 0.5f * (sampleBilinear(prevImg, sx, sy + 1f) - sampleBilinear(prevImg, sx, sy - 1f))
                prevVals[idx] = v
                ixArr[idx] = ix
                iyArr[idx] = iy
                gxx += ix * ix
                gxy += ix * iy
                gyy += iy * iy
                idx++
            }
        }

        val det = gxx * gyy - gxy * gxy
        val trace = gxx + gyy
        val minEigen = 0.5 * (trace - sqrt(max(0.0, trace * trace - 4.0 * det)))
        if (det < 1e-3 || minEigen < 2.0) {
            return LkLevelResult(initDx, initDy, false)
        }

        var dx = initDx
        var dy = initDy
        var converged = false

        for (iter in 0 until 12) {
            var bx = 0.0
            var by = 0.0
            var k = 0
            for (wy in -winRadius..winRadius) {
                val cy = py + wy + dy
                for (wx in -winRadius..winRadius) {
                    val cx = px + wx + dx
                    if (cx >= 1f && cx < w - 1f && cy >= 1f && cy < h - 1f) {
                        val itDiff = sampleBilinear(currImg, cx, cy) - prevVals[k]
                        bx += ixArr[k] * itDiff
                        by += iyArr[k] * itDiff
                    }
                    k++
                }
            }

            // Solve G * [vx, vy]^T = -[bx, by]^T
            val vx = (-(gyy * bx - gxy * by) / det).toFloat()
            val vy = (-(-gxy * bx + gxx * by) / det).toFloat()

            // Clamp aberrant step
            val stepMag = hypot(vx, vy)
            if (stepMag > winRadius * 1.5f) {
                break
            }
            dx += vx
            dy += vy

            if (stepMag < 0.03f) {
                converged = true
                break
            }
        }

        return LkLevelResult(dx, dy, converged)
    }

    private data class NccResult(val xNorm: Float, val yNorm: Float, val score: Float)

    /**
     * Full-resolution Normalized Cross-Correlation (NCC) search within the user's Search Box
     * around the LK prediction, followed by 2D parabolic sub-pixel refinement.
     */
    private fun refineWithFullResNCC(
        bitmap: Bitmap,
        predXNorm: Float,
        predYNorm: Float,
        patternRadiusNorm: Float,
        searchRadiusNorm: Float,
        template: PatternTemplate
    ): NccResult {
        val w = bitmap.width
        val h = bitmap.height
        val minDim = min(w, h).toFloat()

        val rawHalf = (patternRadiusNorm * minDim).roundToInt().coerceAtLeast(8)
        val patchHalf = (template.width - 1) / 2
        val step = max(1, rawHalf / patchHalf)

        val searchHalfPx = (searchRadiusNorm * minDim).roundToInt().coerceAtLeast(rawHalf + 8)
        // Cover the full user-drawn Search Box rather than truncating large search windows
        val rawSearchSteps = ((searchHalfPx - rawHalf) / step).coerceIn(4, 36)
        val coarseStride = when {
            rawSearchSteps >= 24 -> 3
            rawSearchSteps >= 6 -> 2
            else -> 1
        }
        val searchSteps = rawSearchSteps

        val predCx = (predXNorm * w).roundToInt()
        val predCy = (predYNorm * h).roundToInt()

        val maxOffsetPx = (searchSteps + patchHalf + 2) * step
        val left = (predCx - maxOffsetPx).coerceIn(0, w - 1)
        val top = (predCy - maxOffsetPx).coerceIn(0, h - 1)
        val right = (predCx + maxOffsetPx).coerceIn(0, w - 1)
        val bottom = (predCy + maxOffsetPx).coerceIn(0, h - 1)
        val roiW = (right - left + 1).coerceAtLeast(1)
        val roiH = (bottom - top + 1).coerceAtLeast(1)

        val roiCount = roiW * roiH
        if (nccPixelsScratch.size < roiCount) nccPixelsScratch = IntArray(roiCount)
        if (nccRoiLumaScratch.size < roiCount) nccRoiLumaScratch = FloatArray(roiCount)
        val pixels = nccPixelsScratch
        val roiLuma = nccRoiLumaScratch
        bitmap.getPixels(pixels, 0, roiW, left, top, roiW, roiH)

        // Convert search ROI to float luma once
        for (i in 0 until roiCount) {
            val p = pixels[i]
            roiLuma[i] = 0.299f * ((p ushr 16) and 0xFF) +
                0.587f * ((p ushr 8) and 0xFF) +
                0.114f * (p and 0xFF)
        }

        if (template.norm < 1e-3f) {
            return NccResult(predXNorm, predYNorm, 0.25f)
        }

        val gridSize = searchSteps * 2 + 1
        val gridCount = gridSize * gridSize
        if (nccGridScratch.size < gridCount) nccGridScratch = FloatArray(gridCount)
        val nccGrid = nccGridScratch
        for (i in 0 until gridCount) nccGrid[i] = -2f

        var bestScore = -2f
        var bestGx = searchSteps
        var bestGy = searchSteps

        val tData = template.data
        val tMean = template.mean
        val tNorm = template.norm
        val tSize = template.width
        val n = tSize * tSize

        fun evalCell(sxIdx: Int, syIdx: Int): Float {
            val cellIdx = syIdx * gridSize + sxIdx
            val cached = nccGrid[cellIdx]
            if (cached > -1.5f) return cached

            val candCx = predCx + (sxIdx - searchSteps) * step
            val candCy = predCy + (syIdx - searchSteps) * step

            var sum = 0.0
            for (py in 0 until tSize) {
                val ry = (candCy + (py - patchHalf) * step - top).coerceIn(0, roiH - 1)
                val rowOff = ry * roiW
                for (px in 0 until tSize) {
                    val rx = (candCx + (px - patchHalf) * step - left).coerceIn(0, roiW - 1)
                    sum += roiLuma[rowOff + rx]
                }
            }
            val candMean = (sum / n).toFloat()

            var cross = 0.0
            var candSq = 0.0
            var ti = 0
            for (py in 0 until tSize) {
                val ry = (candCy + (py - patchHalf) * step - top).coerceIn(0, roiH - 1)
                val rowOff = ry * roiW
                for (px in 0 until tSize) {
                    val rx = (candCx + (px - patchHalf) * step - left).coerceIn(0, roiW - 1)
                    val diff = roiLuma[rowOff + rx] - candMean
                    cross += diff * (tData[ti] - tMean)
                    candSq += diff * diff
                    ti++
                }
            }

            val denom = sqrt(candSq) * tNorm
            val ncc = if (denom > 1e-4) (cross / denom).toFloat() else 0f
            nccGrid[cellIdx] = ncc
            return ncc
        }

        // Stage 1: Coarse scan across the entire Search Window
        var sy = 0
        while (sy < gridSize) {
            var sx = 0
            while (sx < gridSize) {
                val ncc = evalCell(sx, sy)
                if (ncc > bestScore) {
                    bestScore = ncc
                    bestGx = sx
                    bestGy = sy
                }
                sx += coarseStride
            }
            sy += coarseStride
        }

        // Stage 2: Fine local neighborhood scan around coarse peak + 4-neighbor fill for sub-pixel peak
        if (coarseStride > 1) {
            val yStart = (bestGy - coarseStride).coerceAtLeast(0)
            val yEnd = (bestGy + coarseStride).coerceAtMost(gridSize - 1)
            val xStart = (bestGx - coarseStride).coerceAtLeast(0)
            val xEnd = (bestGx + coarseStride).coerceAtMost(gridSize - 1)
            for (fy in yStart..yEnd) {
                for (fx in xStart..xEnd) {
                    val ncc = evalCell(fx, fy)
                    if (ncc > bestScore) {
                        bestScore = ncc
                        bestGx = fx
                        bestGy = fy
                    }
                }
            }
            if (bestGx > 0) evalCell(bestGx - 1, bestGy)
            if (bestGx < gridSize - 1) evalCell(bestGx + 1, bestGy)
            if (bestGy > 0) evalCell(bestGx, bestGy - 1)
            if (bestGy < gridSize - 1) evalCell(bestGx, bestGy + 1)
        }

        // 2D Parabolic sub-pixel peak interpolation
        var subDx = 0f
        var subDy = 0f
        if (bestGx in 1 until (gridSize - 1)) {
            val cLeft = nccGrid[bestGy * gridSize + (bestGx - 1)]
            val cCenter = nccGrid[bestGy * gridSize + bestGx]
            val cRight = nccGrid[bestGy * gridSize + (bestGx + 1)]
            val denom = 2f * (cLeft - 2f * cCenter + cRight)
            if (abs(denom) > 1e-5f) {
                subDx = ((cLeft - cRight) / denom).coerceIn(-0.5f, 0.5f)
            }
        }
        if (bestGy in 1 until (gridSize - 1)) {
            val cUp = nccGrid[(bestGy - 1) * gridSize + bestGx]
            val cCenter = nccGrid[bestGy * gridSize + bestGx]
            val cDown = nccGrid[(bestGy + 1) * gridSize + bestGx]
            val denom = 2f * (cUp - 2f * cCenter + cDown)
            if (abs(denom) > 1e-5f) {
                subDy = ((cUp - cDown) / denom).coerceIn(-0.5f, 0.5f)
            }
        }

        val refinedPxX = predCx + (bestGx - searchSteps + subDx) * step
        val refinedPxY = predCy + (bestGy - searchSteps + subDy) * step

        val confidenceScore = ((bestScore + 1f) * 0.5f).coerceIn(0f, 1f)
        // Emphasize high correlation peaks: NCC 0.85 -> ~0.92, NCC 0.2 -> ~0.35
        val mappedConfidence = if (bestScore >= 0f) {
            (0.25f + 0.75f * bestScore).coerceIn(0f, 1f)
        } else {
            (0.25f * confidenceScore).coerceIn(0f, 0.25f)
        }

        return NccResult(
            xNorm = (refinedPxX / w.toFloat()).coerceIn(0f, 1f),
            yNorm = (refinedPxY / h.toFloat()).coerceIn(0f, 1f),
            score = mappedConfidence
        )
    }

    /**
     * Estimates incremental Scale & Rotation between prev and curr frames using 4 symmetric
     * probe points around the tracker center (2D similarity fit).
     */
    private fun estimateScaleAndRotation(
        prevPyramid: GrayPyramid,
        currPyramid: GrayPyramid,
        prevX: Float,
        prevY: Float,
        currX: Float,
        currY: Float,
        probeRadiusNorm: Float
    ): Triple<Float, Float, Float>? {
        val baseW = prevPyramid.levels[0].width.toFloat()
        val baseH = prevPyramid.levels[0].height.toFloat()
        val aspect = baseW / baseH

        val offsets = listOf(
            -probeRadiusNorm to -probeRadiusNorm * aspect,
            probeRadiusNorm to -probeRadiusNorm * aspect,
            probeRadiusNorm to probeRadiusNorm * aspect,
            -probeRadiusNorm to probeRadiusNorm * aspect
        )

        val winPx = ((probeRadiusNorm * 0.65f * min(baseW, baseH)).roundToInt()).coerceIn(5, 16)
        val prevRel = mutableListOf<Pair<Float, Float>>()
        val currRel = mutableListOf<Pair<Float, Float>>()
        var validCount = 0

        for ((ox, oy) in offsets) {
            val sx = (prevX + ox).coerceIn(0.02f, 0.98f)
            val sy = (prevY + oy).coerceIn(0.02f, 0.98f)
            val (tx, ty, ok) = trackPointPyramidalLK(prevPyramid, currPyramid, sx, sy, winPx)
            if (ok) {
                validCount++
                prevRel.add((sx - prevX) * baseW to (sy - prevY) * baseH)
                currRel.add((tx - currX) * baseW to (ty - currY) * baseH)
            }
        }

        if (validCount < 3) return null

        // 2D Procrustes similarity transform: s * R * p_i = q_i
        var numSin = 0.0
        var numCos = 0.0
        var denomPrev = 0.0
        for (i in prevRel.indices) {
            val (px, py) = prevRel[i]
            val (qx, qy) = currRel[i]
            numCos += px * qx + py * qy
            numSin += px * qy - py * qx
            denomPrev += px * px + py * py
        }

        if (denomPrev < 1e-4) return null
        val angleRad = atan2(numSin, numCos)
        val angleDeg = (angleRad * 180.0 / PI).toFloat().coerceIn(-25f, 25f)
        val scale = (sqrt(numCos * numCos + numSin * numSin) / denomPrev).toFloat().coerceIn(0.85f, 1.18f)
        val fitFactor = (validCount / 4f).coerceIn(0.75f, 1f)
        return Triple(scale, angleDeg, fitFactor)
    }

    private fun sampleBilinear(img: GrayFrame, x: Float, y: Float): Float {
        val cx = x.coerceIn(0f, (img.width - 1).toFloat())
        val cy = y.coerceIn(0f, (img.height - 1).toFloat())
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val x1 = min(x0 + 1, img.width - 1)
        val y1 = min(y0 + 1, img.height - 1)
        val fx = cx - x0
        val fy = cy - y0

        val w = img.width
        val d = img.data
        val v00 = d[y0 * w + x0]
        val v10 = d[y0 * w + x1]
        val v01 = d[y1 * w + x0]
        val v11 = d[y1 * w + x1]

        val top = v00 + fx * (v10 - v00)
        val bot = v01 + fx * (v11 - v01)
        return top + fy * (bot - top)
    }

    private fun normalizeAngleDeg(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }
}
