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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
    PATTERN_CORNER,
    SEARCH_CORNER,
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
    val cornerHitPx = with(density) { 28.dp.toPx() } // 56dp mobile touch diameter
    val centerHitPx = with(density) { 28.dp.toPx() }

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

        // Keep fresh references inside long-lived pointerInput so dragging NEVER cancels mid-gesture!
        val latestTrackers by rememberUpdatedState(trackers)
        val latestSelectedId by rememberUpdatedState(selectedTrackerId)
        val latestFrame by rememberUpdatedState(currentFrame)
        val latestSettings by rememberUpdatedState(settings)
        val latestZoom by rememberUpdatedState(zoomScale)
        val latestPan by rememberUpdatedState(panOffset)
        val latestDispW by rememberUpdatedState(dispW)
        val latestDispH by rememberUpdatedState(dispH)
        val latestLeft by rememberUpdatedState(left)
        val latestTop by rememberUpdatedState(top)
        val latestBaseW by rememberUpdatedState(baseW)
        val latestViewW by rememberUpdatedState(viewW)
        val latestViewH by rememberUpdatedState(viewH)

        val selectedTracker = trackers.firstOrNull { it.id == selectedTrackerId } ?: trackers.firstOrNull()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("video_viewer_canvas")
                .pointerInput(metadata.uri) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val downPos = firstDown.position

                        val curTrackers = latestTrackers
                        val curSelected = curTrackers.firstOrNull { it.id == latestSelectedId } ?: curTrackers.firstOrNull()
                        val curFrame = latestFrame
                        val dW = latestDispW.coerceAtLeast(1f)
                        val dH = latestDispH.coerceAtLeast(1f)
                        val vLeft = latestLeft
                        val vTop = latestTop
                        val minDisp = min(dW, dH).coerceAtLeast(1f)

                        fun toScreen(nx: Float, ny: Float) = Offset(vLeft + nx * dW, vTop + ny * dH)

                        var matchedHandle = DragHandleTarget.NONE
                        var matchedTrackerId: String? = null
                        var startTargetNorm = Offset(0.5f, 0.5f)
                        var startCenterNorm = Offset(0.5f, 0.5f)
                        var startPatNorm = 0.045f
                        var startSearchNorm = 0.12f

                        val orderedTrackers = if (curSelected != null) {
                            listOf(curSelected) + curTrackers.filter { it.id != curSelected.id }
                        } else curTrackers

                        for (t in orderedTrackers) {
                            if (!t.isEnabled) continue
                            val kf = LayerRenderer.interpolateOrGetKeyframe(t, curFrame)
                            val cx = kf?.x ?: 0.5f
                            val cy = kf?.y ?: 0.5f

                            if (t.mode == TrackingMode.PLANAR && kf?.planarCorners != null) {
                                val pc = kf.planarCorners
                                val corners = listOf(
                                    Triple(DragHandleTarget.PLANAR_TL, Offset(pc.topLeftX, pc.topLeftY), toScreen(pc.topLeftX, pc.topLeftY)),
                                    Triple(DragHandleTarget.PLANAR_TR, Offset(pc.topRightX, pc.topRightY), toScreen(pc.topRightX, pc.topRightY)),
                                    Triple(DragHandleTarget.PLANAR_BR, Offset(pc.bottomRightX, pc.bottomRightY), toScreen(pc.bottomRightX, pc.bottomRightY)),
                                    Triple(DragHandleTarget.PLANAR_BL, Offset(pc.bottomLeftX, pc.bottomLeftY), toScreen(pc.bottomLeftX, pc.bottomLeftY))
                                )
                                var bestDist = Float.MAX_VALUE
                                for ((hType, cNorm, cPos) in corners) {
                                    val d = hypot(downPos.x - cPos.x, downPos.y - cPos.y)
                                    if (d <= cornerHitPx && d < bestDist) {
                                        bestDist = d
                                        matchedHandle = hType
                                        matchedTrackerId = t.id
                                        startTargetNorm = cNorm
                                    }
                                }
                                if (matchedHandle != DragHandleTarget.NONE) break

                                // Allow dragging anywhere inside the 4-corner quad to move the whole quad
                                val screenPts = corners.map { it.third }
                                if (isPointInQuad(downPos, screenPts)) {
                                    matchedHandle = DragHandleTarget.TRACKER_CENTER
                                    matchedTrackerId = t.id
                                    startTargetNorm = Offset(cx, cy)
                                    startCenterNorm = Offset(cx, cy)
                                    break
                                }
                            } else {
                                val centerScreen = toScreen(cx, cy)
                                val patHalfPx = t.patternRadiusNorm * minDisp
                                val searchHalfPx = t.searchRadiusNorm * minDisp

                                // Check all 4 pattern box corners first
                                val patCorners = listOf(
                                    Offset(centerScreen.x - patHalfPx, centerScreen.y - patHalfPx),
                                    Offset(centerScreen.x + patHalfPx, centerScreen.y - patHalfPx),
                                    Offset(centerScreen.x + patHalfPx, centerScreen.y + patHalfPx),
                                    Offset(centerScreen.x - patHalfPx, centerScreen.y + patHalfPx)
                                )
                                val patCornerDist = patCorners.minOf { hypot(downPos.x - it.x, downPos.y - it.y) }
                                if (patCornerDist <= cornerHitPx) {
                                    matchedHandle = DragHandleTarget.PATTERN_CORNER
                                    matchedTrackerId = t.id
                                    startCenterNorm = Offset(cx, cy)
                                    startPatNorm = t.patternRadiusNorm
                                    startSearchNorm = t.searchRadiusNorm
                                    break
                                }

                                // Check all 4 search box corners if visible
                                if (latestSettings.showSearchBoxes) {
                                    val searchCorners = listOf(
                                        Offset(centerScreen.x - searchHalfPx, centerScreen.y - searchHalfPx),
                                        Offset(centerScreen.x + searchHalfPx, centerScreen.y - searchHalfPx),
                                        Offset(centerScreen.x + searchHalfPx, centerScreen.y + searchHalfPx),
                                        Offset(centerScreen.x - searchHalfPx, centerScreen.y + searchHalfPx)
                                    )
                                    val searchCornerDist = searchCorners.minOf { hypot(downPos.x - it.x, downPos.y - it.y) }
                                    if (searchCornerDist <= cornerHitPx) {
                                        matchedHandle = DragHandleTarget.SEARCH_CORNER
                                        matchedTrackerId = t.id
                                        startCenterNorm = Offset(cx, cy)
                                        startPatNorm = t.patternRadiusNorm
                                        startSearchNorm = t.searchRadiusNorm
                                        break
                                    }
                                }

                                // Touch anywhere inside the pattern box OR within centerHitPx moves the tracker box!
                                val insidePatternBox = abs(downPos.x - centerScreen.x) <= max(patHalfPx, centerHitPx) &&
                                    abs(downPos.y - centerScreen.y) <= max(patHalfPx, centerHitPx)
                                if (insidePatternBox) {
                                    matchedHandle = DragHandleTarget.TRACKER_CENTER
                                    matchedTrackerId = t.id
                                    startTargetNorm = Offset(cx, cy)
                                    startCenterNorm = Offset(cx, cy)
                                    break
                                }
                            }
                        }

                        if (matchedHandle != DragHandleTarget.NONE && matchedTrackerId != null) {
                            onSelectTracker(matchedTrackerId)
                            loupeOnRight = downPos.x < latestViewW * 0.5f
                            loupeNormPos = startTargetNorm
                            firstDown.consume()

                            while (true) {
                                val event = awaitPointerEvent()
                                // If user places a second finger while dragging, keep single-pointer tracking cleanly
                                val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                if (change.positionChanged()) {
                                    val curPos = change.position
                                    val deltaScreen = curPos - downPos
                                    loupeOnRight = curPos.x < latestViewW * 0.5f

                                    when (matchedHandle) {
                                        DragHandleTarget.TRACKER_CENTER -> {
                                            val nx = (startTargetNorm.x + deltaScreen.x / dW).coerceIn(0.02f, 0.98f)
                                            val ny = (startTargetNorm.y + deltaScreen.y / dH).coerceIn(0.02f, 0.98f)
                                            loupeNormPos = Offset(nx, ny)
                                            onDragTrackerCenter(matchedTrackerId, nx, ny)
                                        }
                                        DragHandleTarget.PLANAR_TL,
                                        DragHandleTarget.PLANAR_TR,
                                        DragHandleTarget.PLANAR_BR,
                                        DragHandleTarget.PLANAR_BL -> {
                                            val nx = (startTargetNorm.x + deltaScreen.x / dW).coerceIn(0.01f, 0.99f)
                                            val ny = (startTargetNorm.y + deltaScreen.y / dH).coerceIn(0.01f, 0.99f)
                                            loupeNormPos = Offset(nx, ny)
                                            val cornerIdx = when (matchedHandle) {
                                                DragHandleTarget.PLANAR_TL -> 0
                                                DragHandleTarget.PLANAR_TR -> 1
                                                DragHandleTarget.PLANAR_BR -> 2
                                                else -> 3
                                            }
                                            onDragPlanarCorner(matchedTrackerId, cornerIdx, nx, ny)
                                        }
                                        DragHandleTarget.PATTERN_CORNER -> {
                                            val cScreen = Offset(vLeft + startCenterNorm.x * dW, vTop + startCenterNorm.y * dH)
                                            val newHalfPx = max(abs(curPos.x - cScreen.x), abs(curPos.y - cScreen.y))
                                            val newPat = (newHalfPx / minDisp).coerceIn(0.025f, 0.24f)
                                            val newSearch = max(startSearchNorm, newPat + 0.03f)
                                            loupeNormPos = Offset(
                                                ((curPos.x - vLeft) / dW).coerceIn(0f, 1f),
                                                ((curPos.y - vTop) / dH).coerceIn(0f, 1f)
                                            )
                                            onResizeTrackerBoxes(matchedTrackerId, newPat, newSearch)
                                        }
                                        DragHandleTarget.SEARCH_CORNER -> {
                                            val cScreen = Offset(vLeft + startCenterNorm.x * dW, vTop + startCenterNorm.y * dH)
                                            val newHalfPx = max(abs(curPos.x - cScreen.x), abs(curPos.y - cScreen.y))
                                            val newSearch = (newHalfPx / minDisp).coerceIn(startPatNorm + 0.03f, 0.42f)
                                            loupeNormPos = null
                                            onResizeTrackerBoxes(matchedTrackerId, startPatNorm, newSearch)
                                        }
                                        DragHandleTarget.NONE -> Unit
                                    }
                                    change.consume()
                                }
                            }
                            loupeNormPos = null
                        } else {
                            // Pinch-zoom & pan gesture using latestZoom / latestPan
                            var currentZoom = latestZoom
                            var currentPan = latestPan
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.none { it.pressed }) break
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                if (zoomChange != 1f || panChange != Offset.Zero) {
                                    currentZoom = (currentZoom * zoomChange).coerceIn(1.0f, 6.0f)
                                    val maxPanX = (latestBaseW * (currentZoom - 1f)) * 0.5f + latestViewW * 0.25f
                                    val maxPanY = (latestBaseW / vidAspect * (currentZoom - 1f)) * 0.5f + latestViewH * 0.25f
                                    currentPan = if (currentZoom <= 1.02f && zoomChange < 1f) {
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
                        .background(EditorColors.BgCanvas.copy(alpha = 0.86f), RoundedCornerShape(2.dp))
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
                        text = String.format("X:%5.0f Y:%5.0f", xPx, yPx),
                        style = EditorMonoStyle,
                        color = EditorColors.TextPrimary
                    )
                    if (kf != null) {
                        Text(
                            text = String.format("%.0f%%", conf),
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

private fun isPointInQuad(p: Offset, quad: List<Offset>): Boolean {
    if (quad.size != 4) return false
    var inside = false
    var j = 3
    for (i in 0 until 4) {
        val xi = quad[i].x
        val yi = quad[i].y
        val xj = quad[j].x
        val yj = quad[j].y
        val intersect = ((yi > p.y) != (yj > p.y)) &&
            (p.x < (xj - xi) * (p.y - yi) / ((yj - yi).let { if (abs(it) < 1e-5f) 1e-5f else it }) + xi)
        if (intersect) inside = !inside
        j = i
    }
    return inside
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
                .size(110.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.Black)
        ) {
            val cropHalf = (min(bitmap.width, bitmap.height) * 0.06f).roundToInt().coerceIn(16, 84)
            val cx = (targetNorm.x * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
            val cy = (targetNorm.y * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)

            // Unclamped source window centered strictly on (cx, cy) so crosshair is always pixel-exact
            val reqLeft = cx - cropHalf
            val reqTop = cy - cropHalf
            val reqSpan = (cropHalf * 2).coerceAtLeast(1)

            val srcLeft = reqLeft.coerceIn(0, bitmap.width - 1)
            val srcTop = reqTop.coerceIn(0, bitmap.height - 1)
            val srcRight = (reqLeft + reqSpan).coerceIn(srcLeft + 1, bitmap.width)
            val srcBottom = (reqTop + reqSpan).coerceIn(srcTop + 1, bitmap.height)

            val dstLeft = ((srcLeft - reqLeft).toFloat() / reqSpan) * size.width
            val dstTop = ((srcTop - reqTop).toFloat() / reqSpan) * size.height
            val dstRight = ((srcRight - reqLeft).toFloat() / reqSpan) * size.width
            val dstBottom = ((srcBottom - reqTop).toFloat() / reqSpan) * size.height

            drawIntoCanvas { composeCanvas ->
                val dst = android.graphics.Rect(
                    dstLeft.roundToInt(),
                    dstTop.roundToInt(),
                    dstRight.roundToInt(),
                    dstBottom.roundToInt()
                )
                val src = android.graphics.Rect(srcLeft, srcTop, srcRight, srcBottom)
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
            color = activeColor.copy(alpha = alpha * 0.50f),
            topLeft = searchRectTopLeft,
            size = searchSize,
            style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
            )
        )
        if (isSelected) {
            val sCorners = listOf(
                Offset(center.x - searchHalfPx, center.y - searchHalfPx),
                Offset(center.x + searchHalfPx, center.y - searchHalfPx),
                Offset(center.x + searchHalfPx, center.y + searchHalfPx),
                Offset(center.x - searchHalfPx, center.y + searchHalfPx)
            )
            sCorners.forEach { sc ->
                drawRect(
                    color = EditorColors.BgCanvas,
                    topLeft = Offset(sc.x - 4.dp.toPx(), sc.y - 4.dp.toPx()),
                    size = Size(8.dp.toPx(), 8.dp.toPx())
                )
                drawRect(
                    color = activeColor.copy(alpha = 0.85f),
                    topLeft = Offset(sc.x - 4.dp.toPx(), sc.y - 4.dp.toPx()),
                    size = Size(8.dp.toPx(), 8.dp.toPx()),
                    style = Stroke(1.2.dp.toPx())
                )
            }
        }
    }

    // Pattern box with subtle interior fill so mobile users immediately see the draggable zone
    val patTopLeft = Offset(center.x - patternHalfPx, center.y - patternHalfPx)
    val patSize = Size(patternHalfPx * 2f, patternHalfPx * 2f)
    drawRect(
        color = activeColor.copy(alpha = if (isSelected) 0.08f else 0.03f),
        topLeft = patTopLeft,
        size = patSize
    )
    drawRect(
        color = activeColor.copy(alpha = alpha),
        topLeft = patTopLeft,
        size = patSize,
        style = Stroke(width = if (isSelected) 1.8.dp.toPx() else 1.dp.toPx())
    )

    // Crosshair inside pattern box
    val arm = 8.dp.toPx()
    drawLine(activeColor.copy(alpha = alpha), Offset(center.x - arm, center.y), Offset(center.x + arm, center.y), 1.4.dp.toPx())
    drawLine(activeColor.copy(alpha = alpha), Offset(center.x, center.y - arm), Offset(center.x, center.y + arm), 1.4.dp.toPx())
    drawCircle(activeColor.copy(alpha = alpha), radius = 3.dp.toPx(), center = center)

    if (isSelected) {
        // High-visibility mobile corner handles on all 4 corners of Pattern Box
        val pCorners = listOf(
            Offset(center.x - patternHalfPx, center.y - patternHalfPx),
            Offset(center.x + patternHalfPx, center.y - patternHalfPx),
            Offset(center.x + patternHalfPx, center.y + patternHalfPx),
            Offset(center.x - patternHalfPx, center.y + patternHalfPx)
        )
        pCorners.forEach { pc ->
            drawCircle(EditorColors.BgCanvas, radius = 5.5.dp.toPx(), center = pc)
            drawCircle(activeColor, radius = 5.5.dp.toPx(), center = pc, style = Stroke(1.8.dp.toPx()))
            drawCircle(activeColor, radius = 2.dp.toPx(), center = pc)
        }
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
        color = color.copy(alpha = 0.11f)
    )
    drawPath(
        path = path,
        color = color.copy(alpha = if (isSelected) 0.95f else 0.55f),
        style = Stroke(width = if (isSelected) 2.dp.toPx() else 1.2.dp.toPx())
    )
    // Diagonals + center dot
    drawLine(color.copy(alpha = 0.40f), pts[0], pts[2], 1.dp.toPx())
    drawLine(color.copy(alpha = 0.40f), pts[1], pts[3], 1.dp.toPx())
    val (cx, cy) = corners.center()
    drawCircle(color, radius = 3.dp.toPx(), center = Offset(left + cx * dispW, top + cy * dispH))

    if (isSelected) {
        pts.forEach { p ->
            drawCircle(EditorColors.BgCanvas, radius = 7.dp.toPx(), center = p)
            drawCircle(color, radius = 7.dp.toPx(), center = p, style = Stroke(2.2.dp.toPx()))
            drawCircle(color, radius = 2.5.dp.toPx(), center = p)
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
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = "IMPORT VIDEO TO TRACK",
                style = EditorTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = EditorColors.TextPrimary
            )
            Text(
                text = "Select a video from your gallery, place the tracking box on any subject, and tap Start Tracking.",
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
                    Text("Select Video", style = EditorTypography.labelLarge)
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
                    Text("Demo Clip", style = EditorTypography.labelMedium, color = EditorColors.TextPrimary)
                }
            }
        }
    }
}
