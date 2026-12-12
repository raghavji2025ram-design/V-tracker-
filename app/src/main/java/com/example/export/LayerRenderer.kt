package com.example.export

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.example.models.AttachedLayer
import com.example.models.FramingAspect
import com.example.models.FramingSettings
import com.example.models.KeyframeData
import com.example.models.LayerType
import com.example.models.PlanarCorners
import com.example.models.TrackerInstance
import com.example.models.TrackingMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Computes and applies the unified camera viewport transform (Dynamic Auto-Framing,
 * Reels/Shorts aspect crop, Stabilization, and Zoom/Pan) and renders all attached layers
 * (Text, Image, Blur, Mosaic) onto an Android Canvas.
 */
object LayerRenderer {

    data class CameraViewport(
        val camCenterX: Float,
        val camCenterY: Float,
        val cropWNorm: Float,
        val cropHNorm: Float,
        val rotationDeg: Float,
        val srcWidth: Int,
        val srcHeight: Int,
        val outWidth: Int,
        val outHeight: Int
    ) {
        val uniformScale: Float
            get() = outWidth.toFloat() / (cropWNorm * srcWidth.toFloat()).coerceAtLeast(1f)

        fun sourceNormToCanvas(nx: Float, ny: Float): Pair<Float, Float> {
            val scale = uniformScale
            val dx = (nx - camCenterX) * srcWidth * scale
            val dy = (ny - camCenterY) * srcHeight * scale
            val rad = rotationDeg * (PI.toFloat() / 180f)
            val c = cos(rad)
            val s = sin(rad)
            val rx = dx * c - dy * s
            val ry = dx * s + dy * c
            return (outWidth * 0.5f + rx) to (outHeight * 0.5f + ry)
        }

        fun canvasToSourceNorm(ox: Float, oy: Float): Pair<Float, Float> {
            val scale = uniformScale.coerceAtLeast(1e-4f)
            val rx = ox - outWidth * 0.5f
            val ry = oy - outHeight * 0.5f
            val rad = -rotationDeg * (PI.toFloat() / 180f)
            val c = cos(rad)
            val s = sin(rad)
            val dx = rx * c - ry * s
            val dy = rx * s + ry * c
            val nx = camCenterX + dx / (srcWidth * scale)
            val ny = camCenterY + dy / (srcHeight * scale)
            return nx.coerceIn(0f, 1f) to ny.coerceIn(0f, 1f)
        }
    }

    // Reusable lazy Paints & geometry objects to avoid GC pressure during 60fps preview & MP4 export and keep pure-JVM tests runnable
    private val bitmapPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    private val textPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val bgPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val borderPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }
    private val fxPaint by lazy { Paint() }
    private val boldTypeface by lazy { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val scratchTextBounds by lazy { Rect() }
    private val scratchRect by lazy { Rect() }
    private val scratchDstRect by lazy { Rect() }
    private val scratchRectF by lazy { RectF() }
    private val scratchMatrix by lazy { Matrix() }
    private val scratchClipPath by lazy { Path() }
    private val scratchDownsampleCanvas by lazy { Canvas() }
    private var cachedBlurRadius = -1f
    private var cachedBlurFilter: BlurMaskFilter? = null

    fun computeCameraViewport(
        srcWidth: Int,
        srcHeight: Int,
        outWidth: Int,
        outHeight: Int,
        frameIndex: Int,
        trackers: List<TrackerInstance>,
        framing: FramingSettings,
        applyStabilization: Boolean
    ): CameraViewport {
        val sw = srcWidth.coerceAtLeast(1)
        val sh = srcHeight.coerceAtLeast(1)
        val ow = outWidth.coerceAtLeast(1)
        val oh = outHeight.coerceAtLeast(1)

        val srcAspect = sw.toFloat() / sh.toFloat()
        val outAspect = ow.toFloat() / oh.toFloat()

        val stabTracker = if (applyStabilization) {
            trackers.firstOrNull { it.isEnabled && it.mode == TrackingMode.STABILIZE && it.keyframes.isNotEmpty() }
        } else null

        val autoFrameTracker = trackers.firstOrNull {
            it.isEnabled && it.mode == TrackingMode.AUTO_FRAME && it.keyframes.isNotEmpty()
        } ?: if (framing.autoFrameFollow) {
            trackers.firstOrNull { it.isEnabled && it.keyframes.isNotEmpty() }
        } else null

        // Protective overscan zoom when stabilizing so edges stay filled
        val stabZoomBoost = if (stabTracker != null && framing.stabilizeAutoZoom) {
            1f + 0.14f * framing.stabilizeStrength
        } else 1f

        val autoFrameZoomBoost = if (autoFrameTracker != null && framing.aspect == FramingAspect.ORIGINAL && framing.zoom < 1.15f) {
            1.28f
        } else 1f

        val totalZoom = max(framing.zoom * stabZoomBoost, autoFrameZoomBoost).coerceIn(1f, 3.5f)

        val cropWNorm: Float
        val cropHNorm: Float
        if (outAspect < srcAspect) {
            cropHNorm = 1f / totalZoom
            cropWNorm = ((outAspect / srcAspect) / totalZoom).coerceIn(0.05f, 1f)
        } else {
            cropWNorm = 1f / totalZoom
            cropHNorm = ((srcAspect / outAspect) / totalZoom).coerceIn(0.05f, 1f)
        }

        var camX = 0.5f + framing.panOffsetX
        var camY = 0.5f + framing.panOffsetY
        var camRot = 0f

        if (autoFrameTracker != null) {
            val kf = interpolateOrGetKeyframe(autoFrameTracker, frameIndex)
            if (kf != null) {
                // Smoothly damped follow towards subject (with configurable headroom)
                val anchorKf = interpolateOrGetKeyframe(autoFrameTracker, autoFrameTracker.anchorFrame)
                val followMix = (1f - framing.autoFrameDamping * 0.25f).coerceIn(0.55f, 1f)
                val targetX = if (anchorKf != null) {
                    kf.smoothX * followMix + anchorKf.smoothX * (1f - followMix)
                } else kf.smoothX
                val targetY = if (anchorKf != null) {
                    kf.smoothY * followMix + anchorKf.smoothY * (1f - followMix)
                } else kf.smoothY

                camX = targetX + framing.panOffsetX
                camY = targetY - framing.autoFrameHeadroomY + framing.panOffsetY
            }
        } else if (stabTracker != null) {
            val anchorKf = stabTracker.keyframes[stabTracker.anchorFrame] ?: stabTracker.keyframes.values.firstOrNull()
            val curKf = interpolateOrGetKeyframe(stabTracker, frameIndex)
            if (anchorKf != null && curKf != null) {
                val strength = framing.stabilizeStrength.coerceIn(0f, 1f)
                // Shift camera opposite to tracked camera shake
                camX = 0.5f + (curKf.smoothX - anchorKf.x) * strength + framing.panOffsetX
                camY = 0.5f + (curKf.smoothY - anchorKf.y) * strength + framing.panOffsetY
                camRot = (anchorKf.rotationDeg - curKf.smoothRotationDeg) * strength
            }
        }

        // Clamp camera viewport strictly inside source footage unless intentionally unzoomed stabilization
        val halfW = (cropWNorm * 0.5f).coerceAtMost(0.5f)
        val halfH = (cropHNorm * 0.5f).coerceAtMost(0.5f)
        camX = camX.coerceIn(halfW, 1f - halfW)
        camY = camY.coerceIn(halfH, 1f - halfH)

        return CameraViewport(
            camCenterX = camX,
            camCenterY = camY,
            cropWNorm = cropWNorm,
            cropHNorm = cropHNorm,
            rotationDeg = camRot,
            srcWidth = sw,
            srcHeight = sh,
            outWidth = ow,
            outHeight = oh
        )
    }

    fun renderFrameToCanvas(
        canvas: Canvas,
        sourceFrame: Bitmap,
        canvasWidth: Int,
        canvasHeight: Int,
        frameIndex: Int,
        trackers: List<TrackerInstance>,
        layers: List<AttachedLayer>,
        framing: FramingSettings = FramingSettings(),
        applyStabilization: Boolean = true
    ): CameraViewport {
        val viewport = computeCameraViewport(
            srcWidth = sourceFrame.width,
            srcHeight = sourceFrame.height,
            outWidth = canvasWidth,
            outHeight = canvasHeight,
            frameIndex = frameIndex,
            trackers = trackers,
            framing = framing,
            applyStabilization = applyStabilization
        )

        canvas.save()
        canvas.clipRect(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat())

        // Transform from source pixel space into framed/stabilized output canvas space
        val scale = viewport.uniformScale
        canvas.translate(canvasWidth * 0.5f, canvasHeight * 0.5f)
        if (viewport.rotationDeg != 0f) {
            canvas.rotate(viewport.rotationDeg)
        }
        canvas.scale(scale, scale)
        canvas.translate(-viewport.camCenterX * sourceFrame.width, -viewport.camCenterY * sourceFrame.height)

        canvas.drawBitmap(sourceFrame, 0f, 0f, bitmapPaint)

        // Render attached layers directly in source pixel space so they move 1:1 with the footage & framing
        for (i in layers.indices) {
            val layer = layers[i]
            if (!layer.isVisible) continue
            val tracker = trackers.firstOrNull { it.id == layer.trackerId } ?: continue
            val kf = interpolateOrGetKeyframe(tracker, frameIndex) ?: continue

            drawSingleLayer(
                canvas = canvas,
                sourceFrame = sourceFrame,
                srcWidth = sourceFrame.width,
                srcHeight = sourceFrame.height,
                tracker = tracker,
                kf = kf,
                layer = layer
            )
        }

        canvas.restore()
        return viewport
    }

    fun interpolateOrGetKeyframe(tracker: TrackerInstance, frameIndex: Int): KeyframeData? {
        val kfs = tracker.keyframes
        kfs[frameIndex]?.let { return it }
        if (kfs.isEmpty()) return null

        var prevKey = Int.MIN_VALUE
        var nextKey = Int.MAX_VALUE
        var minKey = Int.MAX_VALUE
        var maxKey = Int.MIN_VALUE

        for (k in kfs.keys) {
            if (k < minKey) minKey = k
            if (k > maxKey) maxKey = k
            if (k < frameIndex && k > prevKey) prevKey = k
            if (k > frameIndex && k < nextKey) nextKey = k
        }

        if (frameIndex <= minKey) return kfs[minKey]
        if (frameIndex >= maxKey) return kfs[maxKey]
        if (prevKey == Int.MIN_VALUE) prevKey = minKey
        if (nextKey == Int.MAX_VALUE) nextKey = maxKey

        val a = kfs.getValue(prevKey)
        val b = kfs.getValue(nextKey)
        if (nextKey == prevKey) return a
        val t = (frameIndex - prevKey).toFloat() / (nextKey - prevKey).toFloat()
        return KeyframeData(
            frameIndex = frameIndex,
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t,
            scale = a.scale + (b.scale - a.scale) * t,
            rotationDeg = a.rotationDeg + (b.rotationDeg - a.rotationDeg) * t,
            confidence = min(a.confidence, b.confidence),
            smoothX = a.smoothX + (b.smoothX - a.smoothX) * t,
            smoothY = a.smoothY + (b.smoothY - a.smoothY) * t,
            smoothScale = a.smoothScale + (b.smoothScale - a.smoothScale) * t,
            smoothRotationDeg = a.smoothRotationDeg + (b.smoothRotationDeg - a.smoothRotationDeg) * t,
            planarCorners = a.planarCorners,
            smoothPlanarCorners = a.smoothPlanarCorners
        )
    }

    private fun drawSingleLayer(
        canvas: Canvas,
        sourceFrame: Bitmap,
        srcWidth: Int,
        srcHeight: Int,
        tracker: TrackerInstance,
        kf: KeyframeData,
        layer: AttachedLayer
    ) {
        val anchorX = kf.smoothX * srcWidth
        val anchorY = kf.smoothY * srcHeight
        val minDim = min(srcWidth, srcHeight).toFloat()
        val offX = layer.offsetX * srcWidth
        val offY = layer.offsetY * srcHeight

        val trackScale = if (tracker.mode == TrackingMode.POS_SCALE_ROT) kf.smoothScale else 1f
        val trackRot = if (tracker.mode == TrackingMode.POS_SCALE_ROT) kf.smoothRotationDeg else 0f

        canvas.save()

        val planar = kf.smoothPlanarCorners
        if (tracker.mode == TrackingMode.PLANAR && planar != null && (layer.type == LayerType.IMAGE || layer.type == LayerType.TEXT)) {
            drawPlanarMappedLayer(canvas, srcWidth, srcHeight, planar, layer)
            canvas.restore()
            return
        }

        canvas.translate(anchorX, anchorY)
        canvas.rotate(trackRot + layer.rotationDeg)
        canvas.scale(trackScale * layer.scale, trackScale * layer.scale)
        canvas.translate(offX, offY)

        val alpha = (layer.opacity * 255f).roundToInt().coerceIn(0, 255)

        when (layer.type) {
            LayerType.TEXT -> {
                textPaint.color = layer.textColorArgb
                textPaint.alpha = alpha
                textPaint.textSize = (layer.textSizeSp / 360f) * minDim
                textPaint.typeface = boldTypeface
                textPaint.textAlign = Paint.Align.CENTER

                val label = layer.textContent.ifBlank { "LABEL" }
                textPaint.getTextBounds(label, 0, label.length, scratchTextBounds)
                val padX = textPaint.textSize * 0.55f
                val padY = textPaint.textSize * 0.35f
                scratchRectF.set(
                    -scratchTextBounds.width() * 0.5f - padX,
                    -scratchTextBounds.height() * 0.5f - padY,
                    scratchTextBounds.width() * 0.5f + padX,
                    scratchTextBounds.height() * 0.5f + padY
                )
                if (layer.textBgEnabled) {
                    bgPaint.color = layer.textBgColorArgb
                    bgPaint.alpha = (android.graphics.Color.alpha(layer.textBgColorArgb) * layer.opacity).roundToInt()
                    canvas.drawRoundRect(scratchRectF, 6f, 6f, bgPaint)

                    borderPaint.color = layer.textColorArgb
                    borderPaint.strokeWidth = 2f
                    borderPaint.alpha = (alpha * 0.7f).roundToInt()
                    canvas.drawRoundRect(scratchRectF, 6f, 6f, borderPaint)
                }
                val fm = textPaint.fontMetrics
                val baseline = -(fm.ascent + fm.descent) * 0.5f
                canvas.drawText(label, 0f, baseline, textPaint)
            }

            LayerType.IMAGE -> {
                val bmp = layer.imageBitmap
                if (bmp != null && !bmp.isRecycled) {
                    val targetW = minDim * 0.24f
                    val aspect = bmp.height.toFloat() / bmp.width.toFloat().coerceAtLeast(1f)
                    val targetH = targetW * aspect
                    scratchRectF.set(-targetW * 0.5f, -targetH * 0.5f, targetW * 0.5f, targetH * 0.5f)
                    bitmapPaint.alpha = alpha
                    canvas.drawBitmap(bmp, null, scratchRectF, bitmapPaint)
                    bitmapPaint.alpha = 255
                }
            }

            LayerType.BLUR, LayerType.MOSAIC -> {
                val boxW = (layer.effectWidthNorm * srcWidth).coerceAtLeast(16f)
                val boxH = (layer.effectHeightNorm * srcHeight).coerceAtLeast(16f)
                val centerX = anchorX + offX
                val centerY = anchorY + offY

                val sLeft = (centerX - boxW * 0.5f).roundToInt().coerceIn(0, srcWidth - 2)
                val sTop = (centerY - boxH * 0.5f).roundToInt().coerceIn(0, srcHeight - 2)
                val sRight = (centerX + boxW * 0.5f).roundToInt().coerceIn(sLeft + 1, srcWidth)
                val sBottom = (centerY + boxH * 0.5f).roundToInt().coerceIn(sTop + 1, srcHeight)

                val cropW = (sRight - sLeft).coerceAtLeast(2)
                val cropH = (sBottom - sTop).coerceAtLeast(2)

                val factor = if (layer.type == LayerType.MOSAIC) {
                    (0.05f + (1f - layer.effectIntensity) * 0.14f).coerceIn(0.04f, 0.22f)
                } else {
                    (0.08f + (1f - layer.effectIntensity) * 0.16f).coerceIn(0.06f, 0.26f)
                }

                val tinyW = max(3, (cropW * factor).roundToInt())
                val tinyH = max(3, (cropH * factor).roundToInt())

                // Downsample ROI directly from sourceFrame into tiny bitmap (avoids intermediate full-size crop allocation)
                val tiny = Bitmap.createBitmap(tinyW, tinyH, Bitmap.Config.ARGB_8888)
                scratchRect.set(sLeft, sTop, sRight, sBottom)
                scratchDstRect.set(0, 0, tinyW, tinyH)
                scratchDownsampleCanvas.setBitmap(tiny)
                bitmapPaint.alpha = 255
                scratchDownsampleCanvas.drawBitmap(sourceFrame, scratchRect, scratchDstRect, bitmapPaint)

                scratchRectF.set(-boxW * 0.5f, -boxH * 0.5f, boxW * 0.5f, boxH * 0.5f)
                fxPaint.alpha = alpha
                fxPaint.isFilterBitmap = (layer.type == LayerType.BLUR)
                fxPaint.maskFilter = if (layer.type == LayerType.BLUR) {
                    val r = (8f + layer.effectIntensity * 14f).roundToInt().toFloat()
                    if (cachedBlurFilter == null || cachedBlurRadius != r) {
                        cachedBlurRadius = r
                        cachedBlurFilter = BlurMaskFilter(r, BlurMaskFilter.Blur.NORMAL)
                    }
                    cachedBlurFilter
                } else null

                scratchClipPath.rewind()
                scratchClipPath.addRoundRect(scratchRectF, 8f, 8f, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(scratchClipPath)
                canvas.drawBitmap(tiny, null, scratchRectF, fxPaint)
                canvas.restore()

                tiny.recycle()
            }
        }

        canvas.restore()
    }

    private fun drawPlanarMappedLayer(
        canvas: Canvas,
        srcWidth: Int,
        srcHeight: Int,
        planar: PlanarCorners,
        layer: AttachedLayer
    ) {
        val dstPts = floatArrayOf(
            planar.topLeftX * srcWidth, planar.topLeftY * srcHeight,
            planar.topRightX * srcWidth, planar.topRightY * srcHeight,
            planar.bottomRightX * srcWidth, planar.bottomRightY * srcHeight,
            planar.bottomLeftX * srcWidth, planar.bottomLeftY * srcHeight
        )
        val alpha = (layer.opacity * 255f).roundToInt().coerceIn(0, 255)

        if (layer.type == LayerType.IMAGE && layer.imageBitmap != null && !layer.imageBitmap.isRecycled) {
            val bmp = layer.imageBitmap
            val srcPts = floatArrayOf(
                0f, 0f,
                bmp.width.toFloat(), 0f,
                bmp.width.toFloat(), bmp.height.toFloat(),
                0f, bmp.height.toFloat()
            )
            scratchMatrix.reset()
            scratchMatrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
            bitmapPaint.alpha = alpha
            canvas.drawBitmap(bmp, scratchMatrix, bitmapPaint)
            bitmapPaint.alpha = 255
        } else if (layer.type == LayerType.TEXT) {
            val w = 320f
            val h = 120f
            val srcPts = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)
            scratchMatrix.reset()
            scratchMatrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
            canvas.save()
            canvas.concat(scratchMatrix)
            if (layer.textBgEnabled) {
                bgPaint.color = layer.textBgColorArgb
                bgPaint.alpha = (android.graphics.Color.alpha(layer.textBgColorArgb) * layer.opacity).roundToInt()
                scratchRectF.set(0f, 0f, w, h)
                canvas.drawRoundRect(scratchRectF, 8f, 8f, bgPaint)
            }
            textPaint.color = layer.textColorArgb
            textPaint.alpha = alpha
            textPaint.textSize = 42f
            textPaint.typeface = boldTypeface
            textPaint.textAlign = Paint.Align.CENTER
            val fm = textPaint.fontMetrics
            canvas.drawText(layer.textContent.ifBlank { "PLANAR" }, w * 0.5f, h * 0.5f - (fm.ascent + fm.descent) * 0.5f, textPaint)
            canvas.restore()
        }
    }
}
