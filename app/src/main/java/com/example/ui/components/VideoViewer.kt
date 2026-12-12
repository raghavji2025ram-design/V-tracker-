package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.export.LayerRenderer
import com.example.models.AttachedLayer
import com.example.models.EngineSettings
import com.example.models.PlanarCorners
import com.example.models.TrackerInstance
import com.example.models.TrackingMode
import com.example.models.VideoMetadata
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.EditorTypography
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class DragHandleTarget {
    NONE,
    TRACKER_CENTER,
    PATTERN_RESIZE,
    SEARCH_RESIZE,
    PLANAR_TL,
    PLANAR_TR,
    PLANAR_BR,
    PLANAR_BL
}

@Composable
fun VideoViewer(
    metadata: VideoMetadata?,
    currentFrameBitmap: Bitmap?,
    currentFrame: Int,
    trackers: List<TrackerInstance>,
    selectedTrackerId: String?,
    layers: List<AttachedLayer>,
    settings: EngineSettings,
    zoomScale: Float,
    panOffset: Offset,
    onZoomPanChange: (Float, Offset) -> Unit,
    onSelectTracker: (String) -> Unit,
    onDragTrackerCenter: (trackerId: String, normX: Float, normY: Float) -> Unit,
    onDragPlanarCorner: (trackerId: String, cornerIndex: Int, normX: Float, normY: Float) -> Unit,
    onResizeTrackerBoxes: (trackerId: String, patternNorm: Float, searchNorm: Float) -> Unit,
    onImportClipClick: () -> Unit,
    onGenerateCalibrationClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (metadata == null || currentFrameBitmap == null) {
        EmptyViewerState(
            onImportClipClick = onImportClipClick,
            onGenerateCalibrationClick = onGenerateCalibrationClick,
            modifier = modifier
        )
        return
    }

    val density = LocalDensity.current
    val hitRadiusPx = with(density) { 26.dp.toPx() } // > 44px diameter touch hit area!

    var activeDrag by remember { mutableStateOf(DragHandleTarget.NONE) }
    var activeDragTrackerId by remember { mutableStateOf<String?>(null) }
    var loupeNormPos by remember { mutableStateOf<Offset?>(null) }
    var loupeOnRight by remember { mutableStateOf(true) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(EditorColors.BgCanvas)
            .clipToBounds()
    ) {
        val viewW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val viewH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val vidAspect = metadata.width.toFloat() / metadata.height.toFloat().coerceAtLeast(1f)
        val viewAspect = viewW / viewH

        val baseW: Float
        val baseH: Float
        if (vidAspect > viewAspect) {
            baseW = viewW
            baseH = viewW / vidAspect
        } else {
            baseH = viewH
            baseW = viewH * vidAspect
        }

        val dispW = baseW * zoomScale
        val dispH = baseH * zoomScale
        val left = (viewW - dispW) * 0.5f + panOffset.x
        val top = (viewH - dispH) * 0.5f + panOffset.y

        fun screenToNorm(pos: Offset): Offset {
            val nx = ((pos.x - left) / dispW).coerceIn(0f, 1f)
            val ny = ((pos.y - top) / dispH).coerceIn(0f, 1f)
            return Offset(nx, ny)
        }

        fun normToScreen(nx: Float, ny: Float): Offset {
            return Offset(left + nx * dispW, top + ny * dispH)
        }

        val selectedTracker = trackers.firstOrNull { it.id == selectedTrackerId } ?: trackers.firstOrNull()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("video_viewer_canvas")
                .pointerInput(trackers, selectedTrackerId, currentFrame, zoomScale, panOffset, dispW, dispH, left, top) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val downPos = firstDown.position

                        // Hit-test active tracker handles first (44px+ hit radius)
                        var matchedHandle = DragHandleTarget.NONE
                        var matchedTrackerId: String? = null

                        val orderedTrackers = if (selectedTracker != null) {
                            listOf(selectedTracker) + trackers.filter { it.id != selectedTracker.id }
                        } else trackers

                        for (t in orderedTrackers) {
                            if (!t.isEnabled) continue
                            val kf = LayerRenderer.interpolateOrGetKeyframe(t, currentFrame)
                            val cx = kf?.x ?: 0.5f
                            val cy = kf?.y ?: 0.5f

                            if (t.mode == TrackingMode.PLANAR && kf?.planarCorners != null) {
                                val pc = kf.planarCorners
                                val corners = listOf(
                                    DragHandleTarget.PLANAR_TL to normToScreen(pc.topLeftX, pc.topLeftY),
                                    DragHandleTarget.PLANAR_TR to normToScreen(pc.topRightX, pc.topRightY),
                                    DragHandleTarget.PLANAR_BR to normToScreen(pc.bottomRightX, pc.bottomRightY),
                                    DragHandleTarget.PLANAR_BL to normToScreen(pc.bottomLeftX, pc.bottomLeftY)
                                )
                                for ((hType, cPos) in corners) {
                                    if (hypot(downPos.x - cPos.x, downPos.y - cPos.y) <= hitRadiusPx) {
                                        matchedHandle = hType
                                        matchedTrackerId = t.id
                                        break
                                    }
                                }
                                if (matchedHandle != DragHandleTarget.NONE) break
                            }

                            val centerScreen = normToScreen(cx, cy)
                            val minDisp = min(dispW, dispH)
                            val patHalfPx = t.patternRadiusNorm * minDisp
                            val searchHalfPx = t.searchRadiusNorm * minDisp

                            val patCorner = Offset(centerScreen.x + patHalfPx, centerScreen.y + patHalfPx)
                            val searchCorner = Offset(centerScreen.x + searchHalfPx, centerScreen.y + searchHalfPx)

                            when {
                                hypot(downPos.x - centerScreen.x, downPos.y - centerScreen.y) <= hitRadiusPx -> {
                                    matchedHandle = DragHandleTarget.TRACKER_CENTER
                                    matchedTrackerId = t.id
                                }
                                hypot(downPos.x - patCorner.x, downPos.y - patCorner.y) <= hitRadiusPx -> {
                                    matchedHandle = DragHandleTarget.PATTERN_RESIZE
                                    matchedTrackerId = t.id
                                }
                                hypot(downPos.x - searchCorner.x, downPos.y - searchCorner.y) <= hitRadiusPx -> {
                                    matchedHandle = DragHandleTarget.SEARCH_RESIZE
                                    matchedTrackerId = t.id
                                }
                            }
                            if (matchedHandle != DragHandleTarget.NONE) break
                        }

                        if (matchedHandle != DragHandleTarget.NONE && matchedTrackerId != null) {
                            onSelectTracker(matchedTrackerId)
                            activeDrag = matchedHandle
                            activeDragTrackerId = matchedTrackerId
                            loupeOnRight = downPos.x < viewW * 0.5f
                            loupeNormPos = screenToNorm(downPos)
                            firstDown.consume()

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                if (change.positionChanged()) {
                                    val pos = change.position
                                    val norm = screenToNorm(pos)
                                    loupeOnRight = pos.x < viewW * 0.5f
                                    loupeNormPos = norm

                                    val tObj = trackers.firstOrNull { it.id == matchedTrackerId }
                                    when (matchedHandle) {
                                        DragHandleTarget.TRACKER_CENTER -> {
                                            onDragTrackerCenter(matchedTrackerId, norm.x, norm.y)
                                        }
                                        DragHandleTarget.PLANAR_TL -> onDragPlanarCorner(matchedTrackerId, 0, norm.x, norm.y)
                                        DragHandleTarget.PLANAR_TR -> onDragPlanarCorner(matchedTrackerId, 1, norm.x, norm.y)
                                        DragHandleTarget.PLANAR_BR -> onDragPlanarCorner(matchedTrackerId, 2, norm.x, norm.y)
                                        DragHandleTarget.PLANAR_BL -> onDragPlanarCorner(matchedTrackerId, 3, norm.x, norm.y)
                                        DragHandleTarget.PATTERN_RESIZE -> {
                                            if (tObj != null) {
                                                val kf = LayerRenderer.interpolateOrGetKeyframe(tObj, currentFrame)
                                                val c = normToScreen(kf?.x ?: 0.5f, kf?.y ?: 0.5f)
                                                val minDisp = min(dispW, dispH).coerceAtLeast(1f)
                                                val newPat = (max(abs(pos.x - c.x), abs(pos.y - c.y)) / minDisp)
                                                    .coerceIn(0.02f, 0.16f)
                                                val newSearch = max(tObj.searchRadiusNorm, newPat + 0.03f)
                                                onResizeTrackerBoxes(matchedTrackerId, newPat, newSearch)
                                            }
                                        }
                                        DragHandleTarget.SEARCH_RESIZE -> {
                                            if (tObj != null) {
                                                val kf = LayerRenderer.interpolateOrGetKeyframe(tObj, currentFrame)
                                                val c = normToScreen(kf?.x ?: 0.5f, kf?.y ?: 0.5f)
                                                val minDisp = min(dispW, dispH).coerceAtLeast(1f)
                                                val newSearch = (max(abs(pos.x - c.x), abs(pos.y - c.y)) / minDisp)
                                                    .coerceIn(tObj.patternRadiusNorm + 0.025f, 0.35f)
                                                onResizeTrackerBoxes(matchedTrackerId, tObj.patternRadiusNorm, newSearch)
                                            }
                                        }
                                        DragHandleTarget.NONE -> Unit
                                    }
                                    change.consume()
                                }
                            }
                            activeDrag = DragHandleTarget.NONE
                            activeDragTrackerId = null
                            loupeNormPos = null
                        } else {
                            // Pinch-zoom & pan gesture
                            var currentZoom = zoomScale
                            var currentPan = panOffset
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.none { it.pressed }) break
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                if (zoomChange != 1f || panChange != Offset.Zero) {
                                    currentZoom = (currentZoom * zoomChange).coerceIn(1.0f, 6.0f)
                                    val maxPanX = (baseW * (currentZoom - 1f)) * 0.5f + viewW * 0.25f
                                    val maxPanY = (baseH * (currentZoom - 1f)) * 0.5f + viewH * 0.25f
                                    currentPan = if (currentZoom <= 1.02f && panChange == Offset.Zero) {
                                        Offset.Zero
                                    } else {
                                        Offset(
                                            (currentPan.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                            (currentPan.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                        )
                                    }
                                    onZoomPanChange(currentZoom, currentPan)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Draw video frame + layers + stabilization using shared LayerRenderer for WYSIWYG parity
                drawIntoCanvas { composeCanvas ->
                    val nc = composeCanvas.nativeCanvas
                    nc.save()
                    nc.clipRect(left, top, left + dispW, top + dispH)
                    nc.translate(left, top)
                    LayerRenderer.renderFrameToCanvas(
                        canvas = nc,
                        sourceFrame = currentFrameBitmap,
                        canvasWidth = dispW.roundToInt().coerceAtLeast(1),
                        canvasHeight = dispH.roundToInt().coerceAtLeast(1),
                        frameIndex = currentFrame,
                        trackers = trackers,
                        layers = layers,
                        applyStabilization = settings.previewStabilized
                    )
                    nc.restore()
                }

                // Hairline frame border around video footage
                drawRect(
                    color = EditorColors.BorderHairline,
                    topLeft = Offset(left, top),
                    size = Size(dispW, dispH),
                    style = Stroke(width = 1.dp.toPx())
                )

                // Draw tracker motion trails, search boxes, pattern boxes, and planar quads
                val minDisp = min(dispW, dispH)
                trackers.forEach { t ->
                    if (!t.isEnabled) return@forEach
                    val isSelected = t.id == selectedTracker?.id

                    if (settings.showMotionTrail && t.keyframes.size > 1) {
                        drawMotionTrail(
                            tracker = t,
                            left = left,
                            top = top,
                            dispW = dispW,
                            dispH = dispH,
                            isSelected = isSelected
                        )
                    }

                    val kf = LayerRenderer.interpolateOrGetKeyframe(t, currentFrame)
                    val cx = kf?.x ?: 0.5f
                    val cy = kf?.y ?: 0.5f
                    val screenCenter = Offset(left + cx * dispW, top + cy * dispH)

                    if (t.mode == TrackingMode.PLANAR && kf?.planarCorners != null) {
                        drawPlanarQuadOverlay(
                            corners = kf.planarCorners,
                            color = t.color,
                            left = left,
                            top = top,
                            dispW = dispW,
                            dispH = dispH,
                            isSelected = isSelected
                        )
                    } else {
                        drawPointTrackerReticle(
                            center = screenCenter,
                            patternHalfPx = t.patternRadiusNorm * minDisp,
                            searchHalfPx = t.searchRadiusNorm * minDisp,
                            color = t.color,
                            showSearchBox = settings.showSearchBoxes,
                            isSelected = isSelected,
                            isLowConfidence = kf?.isLowConfidence == true
                        )
                    }
                }
            }

            // Compact HUD overlay in top-left corner of viewer
            if (settings.showHudMetrics && selectedTracker != null && loupeNormPos == null) {
                val kf = selectedTracker.keyframes[currentFrame]
                val xPx = ((kf?.smoothX ?: 0.5f) * metadata.width)
                val yPx = ((kf?.smoothY ?: 0.5f) * metadata.height)
                val conf = (kf?.confidence ?: 1f) * 100f
                val confColor = when {
                    kf == null -> EditorColors.TextSecondary
                    kf.isLowConfidence -> EditorColors.ConfidenceLow
                    conf >= 75f -> EditorColors.ConfidenceHigh
                    else -> EditorColors.Amber
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .background(EditorColors.BgCanvas.copy(alpha = 0.85f), RoundedCornerShape(2.dp))
                        .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(selectedTracker.color, RoundedCornerShape(1.dp))
                    )
                    Text(
                        text = String.format("X:%6.1f Y:%6.1f", xPx, yPx),
                        style = EditorMonoStyle,
                        color = EditorColors.TextPrimary
                    )
                    if (kf != null) {
                        Text(
                            text = String.format("CONF:%4.0f%%", conf),
                            style = EditorMonoStyle,
                            color = confColor
                        )
                    }
                }
            }

            // Magnifier Loupe while dragging a tracker point or corner so finger never hides target
            val activeNorm = loupeNormPos
            if (activeNorm != null && !currentFrameBitmap.isRecycled) {
                MagnifierLoupe(
                    bitmap = currentFrameBitmap,
                    targetNorm = activeNorm,
                    pixelWidth = metadata.width,
                    pixelHeight = metadata.height,
                    modifier = Modifier
                        .align(if (loupeOnRight) Alignment.TopEnd else Alignment.TopStart)
                        .padding(10.dp)
                )
            }
        }
    }
}

@Composable
private fun MagnifierLoupe(
    bitmap: Bitmap,
    targetNorm: Offset,
    pixelWidth: Int,
    pixelHeight: Int,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(EditorColors.BgCanvas, RoundedCornerShape(3.dp))
            .border(1.5.dp, EditorColors.Amber, RoundedCornerShape(3.dp))
            .padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(
            modifier = Modifier
                .size(108.dp)
                .clip(RoundedCornerShape(2.dp))
        ) {
            val cropHalf = (min(bitmap.width, bitmap.height) * 0.065f).roundToInt().coerceIn(18, 90)
            val cx = (targetNorm.x * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
            val cy = (targetNorm.y * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)

            val srcLeft = (cx - cropHalf).coerceIn(0, max(0, bitmap.width - cropHalf * 2))
            val srcTop = (cy - cropHalf).coerceIn(0, max(0, bitmap.height - cropHalf * 2))
            val srcW = min(cropHalf * 2, bitmap.width - srcLeft).coerceAtLeast(1)
            val srcH = min(cropHalf * 2, bitmap.height - srcTop).coerceAtLeast(1)

            drawIntoCanvas { composeCanvas ->
                val dst = android.graphics.Rect(0, 0, size.width.roundToInt(), size.height.roundToInt())
                val src = android.graphics.Rect(srcLeft, srcTop, srcLeft + srcW, srcTop + srcH)
                val paint = android.graphics.Paint().apply { isFilterBitmap = false }
                composeCanvas.nativeCanvas.drawBitmap(bitmap, src, dst, paint)
            }

            // Crisp reticle crosshair inside loupe
            val midX = size.width * 0.5f
            val midY = size.height * 0.5f
            drawLine(EditorColors.Amber, Offset(midX, 0f), Offset(midX, midY - 7f), strokeWidth = 1.dp.toPx())
            drawLine(EditorColors.Amber, Offset(midX, midY + 7f), Offset(midX, size.height), strokeWidth = 1.dp.toPx())
            drawLine(EditorColors.Amber, Offset(0f, midY), Offset(midX - 7f, midY), strokeWidth = 1.dp.toPx())
            drawLine(EditorColors.Amber, Offset(midX + 7f, midY), Offset(size.width, midY), strokeWidth = 1.dp.toPx())
            drawCircle(EditorColors.Amber, radius = 5.dp.toPx(), center = Offset(midX, midY), style = Stroke(1.2.dp.toPx()))
        }
        Text(
            text = String.format("%4.0f, %4.0f", targetNorm.x * pixelWidth, targetNorm.y * pixelHeight),
            style = EditorMonoStyle.copy(fontSize = 10.sp),
            color = EditorColors.Amber,
            modifier = Modifier.padding(vertical = 2.dp)
        )
    }
}

private fun DrawScope.drawMotionTrail(
    tracker: TrackerInstance,
    left: Float,
    top: Float,
    dispW: Float,
    dispH: Float,
    isSelected: Boolean
) {
    val sorted = tracker.keyframes.values.sortedBy { it.frameIndex }
    if (sorted.size < 2) return

    // Raw path (subtle dashed) when smoothing is active
    val rawPath = Path()
    val smoothPath = Path()

    sorted.forEachIndexed { i, kf ->
        val rx = left + kf.x * dispW
        val ry = top + kf.y * dispH
        val sx = left + kf.smoothX * dispW
        val sy = top + kf.smoothY * dispH
        if (i == 0) {
            rawPath.moveTo(rx, ry)
            smoothPath.moveTo(sx, sy)
        } else {
            rawPath.lineTo(rx, ry)
            smoothPath.lineTo(sx, sy)
        }
    }

    drawPath(
        path = rawPath,
        color = tracker.color.copy(alpha = if (isSelected) 0.30f else 0.15f),
        style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)))
    )
    drawPath(
        path = smoothPath,
        color = tracker.color.copy(alpha = if (isSelected) 0.90f else 0.45f),
        style = Stroke(width = if (isSelected) 1.8.dp.toPx() else 1.2.dp.toPx())
    )

    // Keyframe & low-confidence nodes along trail
    sorted.forEach { kf ->
        val sx = left + kf.smoothX * dispW
        val sy = top + kf.smoothY * dispH
        when {
            kf.isLowConfidence -> {
                drawCircle(EditorColors.ConfidenceLow, radius = 3.5.dp.toPx(), center = Offset(sx, sy))
            }
            kf.isManualKeyframe -> {
                drawRect(
                    color = EditorColors.Amber,
                    topLeft = Offset(sx - 3.dp.toPx(), sy - 3.dp.toPx()),
                    size = Size(6.dp.toPx(), 6.dp.toPx())
                )
            }
        }
    }
}

private fun DrawScope.drawPointTrackerReticle(
    center: Offset,
    patternHalfPx: Float,
    searchHalfPx: Float,
    color: Color,
    showSearchBox: Boolean,
    isSelected: Boolean,
    isLowConfidence: Boolean
) {
    val activeColor = if (isLowConfidence) EditorColors.ConfidenceLow else color
    val alpha = if (isSelected) 1f else 0.6f

    if (showSearchBox) {
        val searchRectTopLeft = Offset(center.x - searchHalfPx, center.y - searchHalfPx)
        val searchSize = Size(searchHalfPx * 2f, searchHalfPx * 2f)
        drawRect(
            color = activeColor.copy(alpha = alpha * 0.55f),
            topLeft = searchRectTopLeft,
            size = searchSize,
            style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
            )
        )
        if (isSelected) {
            // Search resize handle at bottom-right corner
            val sh = Offset(center.x + searchHalfPx, center.y + searchHalfPx)
            drawRect(
                color = EditorColors.BgCanvas,
                topLeft = Offset(sh.x - 4.dp.toPx(), sh.y - 4.dp.toPx()),
                size = Size(8.dp.toPx(), 8.dp.toPx())
            )
            drawRect(
                color = activeColor,
                topLeft = Offset(sh.x - 4.dp.toPx(), sh.y - 4.dp.toPx()),
                size = Size(8.dp.toPx(), 8.dp.toPx()),
                style = Stroke(1.2.dp.toPx())
            )
        }
    }

    // Pattern box
    val patTopLeft = Offset(center.x - patternHalfPx, center.y - patternHalfPx)
    val patSize = Size(patternHalfPx * 2f, patternHalfPx * 2f)
    drawRect(
        color = activeColor.copy(alpha = alpha),
        topLeft = patTopLeft,
        size = patSize,
        style = Stroke(width = if (isSelected) 1.6.dp.toPx() else 1.dp.toPx())
    )

    // Crosshair inside pattern box
    val arm = 8.dp.toPx()
    drawLine(activeColor.copy(alpha = alpha), Offset(center.x - arm, center.y), Offset(center.x + arm, center.y), 1.2.dp.toPx())
    drawLine(activeColor.copy(alpha = alpha), Offset(center.x, center.y - arm), Offset(center.x, center.y + arm), 1.2.dp.toPx())
    drawCircle(activeColor.copy(alpha = alpha), radius = 2.5.dp.toPx(), center = center)

    if (isSelected) {
        // Pattern resize handle at bottom-right corner
        val ph = Offset(center.x + patternHalfPx, center.y + patternHalfPx)
        drawCircle(EditorColors.BgCanvas, radius = 4.dp.toPx(), center = ph)
        drawCircle(activeColor, radius = 4.dp.toPx(), center = ph, style = Stroke(1.4.dp.toPx()))
    }
}

private fun DrawScope.drawPlanarQuadOverlay(
    corners: PlanarCorners,
    color: Color,
    left: Float,
    top: Float,
    dispW: Float,
    dispH: Float,
    isSelected: Boolean
) {
    val pts = listOf(
        Offset(left + corners.topLeftX * dispW, top + corners.topLeftY * dispH),
        Offset(left + corners.topRightX * dispW, top + corners.topRightY * dispH),
        Offset(left + corners.bottomRightX * dispW, top + corners.bottomRightY * dispH),
        Offset(left + corners.bottomLeftX * dispW, top + corners.bottomLeftY * dispH)
    )
    val path = Path().apply {
        moveTo(pts[0].x, pts[0].y)
        lineTo(pts[1].x, pts[1].y)
        lineTo(pts[2].x, pts[2].y)
        lineTo(pts[3].x, pts[3].y)
        close()
    }
    drawPath(
        path = path,
        color = color.copy(alpha = 0.08f)
    )
    drawPath(
        path = path,
        color = color.copy(alpha = if (isSelected) 0.95f else 0.55f),
        style = Stroke(width = if (isSelected) 1.8.dp.toPx() else 1.2.dp.toPx())
    )
    // Diagonals
    drawLine(color.copy(alpha = 0.35f), pts[0], pts[2], 1.dp.toPx())
    drawLine(color.copy(alpha = 0.35f), pts[1], pts[3], 1.dp.toPx())

    if (isSelected) {
        pts.forEach { p ->
            drawCircle(EditorColors.BgCanvas, radius = 5.5.dp.toPx(), center = p)
            drawCircle(color, radius = 5.5.dp.toPx(), center = p, style = Stroke(1.6.dp.toPx()))
        }
    }
}

@Composable
private fun EmptyViewerState(
    onImportClipClick: () -> Unit,
    onGenerateCalibrationClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EditorColors.BgCanvas)
            .border(1.dp, EditorColors.BorderHairline),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(24.dp)
                .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(3.dp))
                .background(EditorColors.SurfacePanel, RoundedCornerShape(3.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.CenterFocusStrong,
                contentDescription = "No clip loaded",
                tint = EditorColors.Amber,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = "NO FOOTAGE LOADED",
                style = EditorTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = EditorColors.TextPrimary
            )
            Text(
                text = "Import a video clip from your device or generate a 24fps handheld calibration clip to begin optical flow tracking.",
                style = EditorTypography.bodySmall,
                color = EditorColors.TextSecondary
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Button(
                    onClick = onImportClipClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EditorColors.Amber,
                        contentColor = EditorColors.AmberTextOn
                    ),
                    shape = RoundedCornerShape(3.dp),
                    modifier = Modifier.testTag("empty_import_video_button")
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import Clip", style = EditorTypography.labelLarge)
                }

                OutlinedButton(
                    onClick = onGenerateCalibrationClick,
                    shape = RoundedCornerShape(3.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, EditorColors.BorderStrong),
                    modifier = Modifier.testTag("generate_calibration_button")
                ) {
                    Icon(
                        Icons.Outlined.MovieCreation,
                        contentDescription = null,
                        tint = EditorColors.TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Calibration Clip", style = EditorTypography.labelMedium, color = EditorColors.TextPrimary)
                }
            }
        }
    }
}
