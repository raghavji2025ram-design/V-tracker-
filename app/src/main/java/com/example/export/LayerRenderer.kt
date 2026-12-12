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
import com.example.models.KeyframeData
import com.example.models.LayerType
import com.example.models.PlanarCorners
import com.example.models.TrackerInstance
import com.example.models.TrackingMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders video frames with optional stabilization transform and all attached layers
 * (Text, Image, Blur, Mosaic) onto an Android Canvas.
 * Shared identically between VideoExporter and offscreen frame previews.
 */
object LayerRenderer {

    fun renderFrameToCanvas(
        canvas: Canvas,
        sourceFrame: Bitmap,
        canvasWidth: Int,
        canvasHeight: Int,
        frameIndex: Int,
        trackers: List<TrackerInstance>,
        layers: List<AttachedLayer>,
        applyStabilization: Boolean
    ) {
        val dstRect = Rect(0, 0, canvasWidth, canvasHeight)
        val srcRect = Rect(0, 0, sourceFrame.width, sourceFrame.height)

        canvas.save()
        // Check if any enabled tracker is in STABILIZE mode
        val stabTracker = if (applyStabilization) {
            trackers.firstOrNull { it.isEnabled && it.mode == TrackingMode.STABILIZE && it.keyframes.isNotEmpty() }
        } else null

        if (stabTracker != null) {
            val anchorKf = stabTracker.keyframes[stabTracker.anchorFrame]
            val curKf = stabTracker.keyframes[frameIndex]
            if (anchorKf != null && curKf != null) {
                val dxPx = (anchorKf.x - curKf.smoothX) * canvasWidth
                val dyPx = (anchorKf.y - curKf.smoothY) * canvasHeight
                val dRot = anchorKf.rotationDeg - curKf.smoothRotationDeg
                val dScale = if (curKf.smoothScale > 0.05f) anchorKf.scale / curKf.smoothScale else 1f
                val pivotX = curKf.smoothX * canvasWidth
                val pivotY = curKf.smoothY * canvasHeight

                canvas.translate(pivotX + dxPx, pivotY + dyPx)
                canvas.rotate(dRot)
                canvas.scale(dScale, dScale)
                canvas.translate(-pivotX, -pivotY)
            }
        }

        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(sourceFrame, srcRect, dstRect, bitmapPaint)

        // Render attached layers on top of the video frame
        val trackerMap = trackers.associateBy { it.id }
        for (layer in layers) {
            if (!layer.isVisible) continue
            val tracker = trackerMap[layer.trackerId] ?: continue
            val kf = interpolateOrGetKeyframe(tracker, frameIndex) ?: continue

            drawSingleLayer(
                canvas = canvas,
                sourceFrame = sourceFrame,
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                tracker = tracker,
                kf = kf,
                layer = layer
            )
        }

        canvas.restore()
    }

    fun interpolateOrGetKeyframe(tracker: TrackerInstance, frameIndex: Int): KeyframeData? {
        tracker.keyframes[frameIndex]?.let { return it }
        if (tracker.keyframes.isEmpty()) return null
        val keys = tracker.keyframes.keys.sorted()
        if (frameIndex <= keys.first()) return tracker.keyframes[keys.first()]
        if (frameIndex >= keys.last()) return tracker.keyframes[keys.last()]

        val prevKey = keys.lastOrNull { it < frameIndex } ?: keys.first()
        val nextKey = keys.firstOrNull { it > frameIndex } ?: keys.last()
        val a = tracker.keyframes.getValue(prevKey)
        val b = tracker.keyframes.getValue(nextKey)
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
        canvasWidth: Int,
        canvasHeight: Int,
        tracker: TrackerInstance,
        kf: KeyframeData,
        layer: AttachedLayer
    ) {
        val anchorX = kf.smoothX * canvasWidth
        val anchorY = kf.smoothY * canvasHeight
        val minDim = min(canvasWidth, canvasHeight).toFloat()
        val offX = layer.offsetX * canvasWidth
        val offY = layer.offsetY * canvasHeight

        val trackScale = if (tracker.mode == TrackingMode.POS_SCALE_ROT) kf.smoothScale else 1f
        val trackRot = if (tracker.mode == TrackingMode.POS_SCALE_ROT) kf.smoothRotationDeg else 0f

        canvas.save()

        val planar = kf.smoothPlanarCorners
        if (tracker.mode == TrackingMode.PLANAR && planar != null && (layer.type == LayerType.IMAGE || layer.type == LayerType.TEXT)) {
            drawPlanarMappedLayer(canvas, canvasWidth, canvasHeight, planar, layer)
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
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = layer.textColorArgb
                    this.alpha = alpha
                    textSize = (layer.textSizeSp / 360f) * minDim
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val textBounds = Rect()
                val label = layer.textContent.ifBlank { "LABEL" }
                textPaint.getTextBounds(label, 0, label.length, textBounds)
                val padX = textPaint.textSize * 0.55f
                val padY = textPaint.textSize * 0.35f
                val boxRect = RectF(
                    -textBounds.width() * 0.5f - padX,
                    -textBounds.height() * 0.5f - padY,
                    textBounds.width() * 0.5f + padX,
                    textBounds.height() * 0.5f + padY
                )
                if (layer.textBgEnabled) {
                    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = layer.textBgColorArgb
                        this.alpha = (android.graphics.Color.alpha(layer.textBgColorArgb) * layer.opacity).roundToInt()
                    }
                    canvas.drawRoundRect(boxRect, 6f, 6f, bgPaint)
                    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = layer.textColorArgb
                        style = Paint.Style.STROKE
                        strokeWidth = 2f
                        this.alpha = (alpha * 0.7f).roundToInt()
                    }
                    canvas.drawRoundRect(boxRect, 6f, 6f, borderPaint)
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
                    val dst = RectF(-targetW * 0.5f, -targetH * 0.5f, targetW * 0.5f, targetH * 0.5f)
                    val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        this.alpha = alpha
                    }
                    canvas.drawBitmap(bmp, null, dst, imgPaint)
                }
            }

            LayerType.BLUR, LayerType.MOSAIC -> {
                val boxW = (layer.effectWidthNorm * canvasWidth).coerceAtLeast(16f)
                val boxH = (layer.effectHeightNorm * canvasHeight).coerceAtLeast(16f)
                val centerX = anchorX + offX
                val centerY = anchorY + offY

                // Sample local region from sourceFrame and pixelate / blur it back into the canvas
                val srcCenterX = (centerX / canvasWidth.toFloat()) * sourceFrame.width
                val srcCenterY = (centerY / canvasHeight.toFloat()) * sourceFrame.height
                val srcHalfW = ((boxW * 0.5f) / canvasWidth.toFloat()) * sourceFrame.width
                val srcHalfH = ((boxH * 0.5f) / canvasHeight.toFloat()) * sourceFrame.height

                val sLeft = (srcCenterX - srcHalfW).roundToInt().coerceIn(0, sourceFrame.width - 2)
                val sTop = (srcCenterY - srcHalfH).roundToInt().coerceIn(0, sourceFrame.height - 2)
                val sRight = (srcCenterX + srcHalfW).roundToInt().coerceIn(sLeft + 1, sourceFrame.width)
                val sBottom = (srcCenterY + srcHalfH).roundToInt().coerceIn(sTop + 1, sourceFrame.height)

                val cropW = (sRight - sLeft).coerceAtLeast(2)
                val cropH = (sBottom - sTop).coerceAtLeast(2)
                val crop = Bitmap.createBitmap(sourceFrame, sLeft, sTop, cropW, cropH)

                val factor = if (layer.type == LayerType.MOSAIC) {
                    (0.05f + (1f - layer.effectIntensity) * 0.14f).coerceIn(0.04f, 0.22f)
                } else {
                    (0.08f + (1f - layer.effectIntensity) * 0.16f).coerceIn(0.06f, 0.26f)
                }

                val tinyW = max(3, (cropW * factor).roundToInt())
                val tinyH = max(3, (cropH * factor).roundToInt())
                val tiny = Bitmap.createScaledBitmap(crop, tinyW, tinyH, layer.type == LayerType.BLUR)

                val dst = RectF(-boxW * 0.5f, -boxH * 0.5f, boxW * 0.5f, boxH * 0.5f)
                val fxPaint = Paint().apply {
                    this.alpha = alpha
                    isFilterBitmap = (layer.type == LayerType.BLUR)
                    if (layer.type == LayerType.BLUR) {
                        maskFilter = BlurMaskFilter(8f + layer.effectIntensity * 14f, BlurMaskFilter.Blur.NORMAL)
                    }
                }
                val clipPath = Path().apply { addRoundRect(dst, 8f, 8f, Path.Direction.CW) }
                canvas.save()
                canvas.clipPath(clipPath)
                canvas.drawBitmap(tiny, null, dst, fxPaint)
                canvas.restore()

                crop.recycle()
                tiny.recycle()
            }
        }

        canvas.restore()
    }

    private fun drawPlanarMappedLayer(
        canvas: Canvas,
        canvasWidth: Int,
        canvasHeight: Int,
        planar: PlanarCorners,
        layer: AttachedLayer
    ) {
        val dstPts = floatArrayOf(
            planar.topLeftX * canvasWidth, planar.topLeftY * canvasHeight,
            planar.topRightX * canvasWidth, planar.topRightY * canvasHeight,
            planar.bottomRightX * canvasWidth, planar.bottomRightY * canvasHeight,
            planar.bottomLeftX * canvasWidth, planar.bottomLeftY * canvasHeight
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
            val m = Matrix()
            m.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha }
            canvas.drawBitmap(bmp, m, p)
        } else if (layer.type == LayerType.TEXT) {
            val w = 320f
            val h = 120f
            val srcPts = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)
            val m = Matrix()
            m.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
            canvas.save()
            canvas.concat(m)
            if (layer.textBgEnabled) {
                val bgP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = layer.textBgColorArgb }
                canvas.drawRoundRect(RectF(0f, 0f, w, h), 8f, 8f, bgP)
            }
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = layer.textColorArgb
                this.alpha = alpha
                textSize = 42f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val fm = tp.fontMetrics
            canvas.drawText(layer.textContent.ifBlank { "PLANAR" }, w * 0.5f, h * 0.5f - (fm.ascent + fm.descent) * 0.5f, tp)
            canvas.restore()
        }
    }
}
