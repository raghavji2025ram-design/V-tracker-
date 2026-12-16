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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.CornerRadius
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
import com.example.models.AutoFrameSuggestion
import com.example.models.EngineSettings
import com.example.models.FramingAspect
import com.example.models.FramingSettings
import com.example.models.PlanarCorners
import com.example.models.TrackerInstance
import com.example.models.TrackingMode
import com.example.models.VideoMetadata
import com.example.ui.theme.AppleGlassBrushes
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.EditorTypography
import com.example.ui.theme.appleGlassPill
import com.example.ui.theme.appleGlassSurface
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
    framing: FramingSettings,
    autoFrameSuggestions: List<AutoFrameSuggestion> = emptyList(),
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
    val cornerHitPx = with(density) { 28.dp.toPx() }
    val centerHitPx = with(density) { 28.dp.toPx() }

    var loupeNormPos by remember { mutableStateOf<Offset?>(null) }
    var loupeOnRight by remember { mutableStateOf(true) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        val viewW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val viewH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val frameAspect = framing.aspect.ratio
            ?: (metadata.width.toFloat() / metadata.height.toFloat().coerceAtLeast(1f))
        val viewAspect = viewW / viewH

        val baseW: Float
        val baseH: Float
        if (frameAspect > viewAspect) {
            baseW = viewW
            baseH = viewW / frameAspect
        } else {
            baseH = viewH
            baseW = viewH * frameAspect
        }

        val dispW = baseW * zoomScale
        val dispH = baseH * zoomScale
        val left = (viewW - dispW) * 0.5f + panOffset.x
        val top = (viewH - dispH) * 0.5f + panOffset.y

        val viewport = remember(
            metadata.width,
            metadata.height,
            dispW,
            dispH,
            currentFrame,
            trackers,
            framing,
            settings.previewStabilized
        ) {
            LayerRenderer.computeCameraViewport(
                srcWidth = metadata.width,
                srcHeight = metadata.height,
                outWidth = dispW.roundToInt().coerceAtLeast(1),
                outHeight = dispH.roundToInt().coerceAtLeast(1),
                frameIndex = currentFrame,
                trackers = trackers,
                framing = framing,
                applyStabilization = settings.previewStabilized
            )
        }

        // Keep fresh references inside long-lived pointerInput so dragging NEVER cancels mid-gesture
        val latestTrackers by rememberUpdatedState(trackers)
        val latestSelectedId by rememberUpdatedState(selectedTrackerId)
        val latestFrame by rememberUpdatedState(currentFrame)
        val latestSettings by rememberUpdatedState(settings)
        val latestViewport by rememberUpdatedState(viewport)
        val latestZoom by rememberUpdatedState(zoomScale)
        val latestPan by rememberUpdatedState(panOffset)
        val latestLeft by rememberUpdatedState(left)
        val latestTop by rememberUpdatedState(top)
        val latestBaseW by rememberUpdatedState(baseW)
        val latestBaseH by rememberUpdatedState(baseH)
        val latestViewW by rememberUpdatedState(viewW)
        val latestViewH by rememberUpdatedState(viewH)

        val selectedTracker = trackers.firstOrNull { it.id == selectedTrackerId } ?: trackers.firstOrNull()
        val sortedTrailByTrackerId = remember(trackers) {
            trackers.associate { t -> t.id to t.keyframes.values.sortedBy { it.frameIndex } }
        }
        val rawTrailPath = remember { Path() }
        val smoothTrailPath = remember { Path() }
        val planarPath = remember { Path() }
        val trailDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 5f)) }
        val searchDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) }
        val autoFrameDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) }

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
                        val vp = latestViewport
                        val vLeft = latestLeft
                        val vTop = latestTop
                        val minDisp = (min(vp.srcWidth, vp.srcHeight) * vp.uniformScale).coerceAtLeast(1f)

                        fun toScreen(nx: Float, ny: Float): Offset {
                            val (cx, cy) = vp.sourceNormToCanvas(nx, ny)
                            return Offset(vLeft + cx, vTop + cy)
                        }

                        var matchedHandle = DragHandleTarget.NONE
                        var matchedTrackerId: String? = null
                        var startTargetNorm = Offset(0.5f, 0.5f)
                        var startCenterNorm = Offset(0.5f, 0.5f)
                        var startPatNorm = 0.05f
                        var startSearchNorm = 0.13f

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
                            val startScreen = toScreen(startTargetNorm.x, startTargetNorm.y)
                            loupeOnRight = downPos.x < latestViewW * 0.5f
                            loupeNormPos = startTargetNorm
                            firstDown.consume()

                            while (true) {
                                val event = awaitPointerEvent()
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
                                            val targetScreen = startScreen + deltaScreen
                                            val (nxRaw, nyRaw) = vp.canvasToSourceNorm(targetScreen.x - vLeft, targetScreen.y - vTop)
                                            val nx = nxRaw.coerceIn(0.02f, 0.98f)
                                            val ny = nyRaw.coerceIn(0.02f, 0.98f)
                                            loupeNormPos = Offset(nx, ny)
                                            onDragTrackerCenter(matchedTrackerId, nx, ny)
                                        }
                                        DragHandleTarget.PLANAR_TL,
                                        DragHandleTarget.PLANAR_TR,
                                        DragHandleTarget.PLANAR_BR,
                                        DragHandleTarget.PLANAR_BL -> {
                                            val targetScreen = startScreen + deltaScreen
                                            val (nxRaw, nyRaw) = vp.canvasToSourceNorm(targetScreen.x - vLeft, targetScreen.y - vTop)
                                            val nx = nxRaw.coerceIn(0.01f, 0.99f)
                                            val ny = nyRaw.coerceIn(0.01f, 0.99f)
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
                                            val cScreen = toScreen(startCenterNorm.x, startCenterNorm.y)
                                            val newHalfPx = max(abs(curPos.x - cScreen.x), abs(curPos.y - cScreen.y))
                                            val newPat = (newHalfPx / minDisp).coerceIn(0.025f, 0.24f)
                                            val newSearch = max(startSearchNorm, newPat + 0.03f)
                                            val (lx, ly) = vp.canvasToSourceNorm(curPos.x - vLeft, curPos.y - vTop)
                                            loupeNormPos = Offset(lx, ly)
                                            onResizeTrackerBoxes(matchedTrackerId, newPat, newSearch)
                                        }
                                        DragHandleTarget.SEARCH_CORNER -> {
                                            val cScreen = toScreen(startCenterNorm.x, startCenterNorm.y)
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
                                    val maxPanY = (latestBaseH * (currentZoom - 1f)) * 0.5f + latestViewH * 0.25f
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
                        framing = framing,
                        applyStabilization = settings.previewStabilized
                    )
                    nc.restore()
                }

                // Subtle rounded frame outline around active output aspect canvas
                drawRoundRect(
                    color = if (framing.aspect != FramingAspect.ORIGINAL) EditorColors.TrackGreen.copy(alpha = 0.72f) else EditorColors.BorderHairline,
                    topLeft = Offset(left, top),
                    size = Size(dispW, dispH),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                    style = Stroke(width = if (framing.aspect != FramingAspect.ORIGINAL) 1.5.dp.toPx() else 1.dp.toPx())
                )

                val minDisp = min(viewport.srcWidth, viewport.srcHeight) * viewport.uniformScale
                fun mapPt(nx: Float, ny: Float): Offset {
                    val (cx, cy) = viewport.sourceNormToCanvas(nx, ny)
                    return Offset(left + cx, top + cy)
                }

                // Bright green dashed Auto-Frame suggestion overlay when viewing Original frame
                if (framing.aspect == FramingAspect.ORIGINAL &&
                    (framing.autoFrameFollow || selectedTracker?.mode == TrackingMode.AUTO_FRAME || autoFrameSuggestions.isNotEmpty())
                ) {
                    val topSuggestion = autoFrameSuggestions.firstOrNull()
                    val previewAspect = topSuggestion?.suggestedAspect?.ratio ?: (9f / 16f)
                    val srcAspect = metadata.width.toFloat() / metadata.height.toFloat().coerceAtLeast(1f)
                    val selKf = selectedTracker?.let { LayerRenderer.interpolateOrGetKeyframe(it, currentFrame) }
                    val targetX = selKf?.smoothX ?: topSuggestion?.xNorm ?: 0.5f
                    val targetY = (selKf?.smoothY ?: topSuggestion?.yNorm ?: 0.45f) - framing.autoFrameHeadroomY
                    val z = framing.zoom.coerceIn(1f, 3f)
                    val cropW: Float
                    val cropH: Float
                    if (previewAspect < srcAspect) {
                        cropH = (1f / z).coerceIn(0.2f, 0.96f)
                        cropW = ((previewAspect / srcAspect) / z).coerceIn(0.15f, 0.96f)
                    } else {
                        cropW = (1f / z).coerceIn(0.2f, 0.96f)
                        cropH = ((srcAspect / previewAspect) / z).coerceIn(0.15f, 0.96f)
                    }
                    val cx = targetX.coerceIn(cropW * 0.5f, 1f - cropW * 0.5f)
                    val cy = targetY.coerceIn(cropH * 0.5f, 1f - cropH * 0.5f)
                    val pTl = mapPt(cx - cropW * 0.5f, cy - cropH * 0.5f)
                    val pBr = mapPt(cx + cropW * 0.5f, cy + cropH * 0.5f)
                    drawRect(
                        color = EditorColors.TrackGreen.copy(alpha = 0.92f),
                        topLeft = pTl,
                        size = Size((pBr.x - pTl.x).coerceAtLeast(1f), (pBr.y - pTl.y).coerceAtLeast(1f)),
                        style = Stroke(width = 2.dp.toPx(), pathEffect = autoFrameDashEffect)
                    )
                }

                trackers.forEach { t ->
                    if (!t.isEnabled) return@forEach
                    val isSelected = t.id == selectedTracker?.id

                    if (settings.showMotionTrail && t.keyframes.size > 1) {
                        val sorted = sortedTrailByTrackerId[t.id].orEmpty()
                        drawMotionTrail(
                            sortedKeyframes = sorted,
                            color = t.color,
                            rawPath = rawTrailPath,
                            smoothPath = smoothTrailPath,
                            dashEffect = trailDashEffect,
                            mapPoint = ::mapPt,
                            isSelected = isSelected
                        )
                    }

                    val kf = LayerRenderer.interpolateOrGetKeyframe(t, currentFrame)
                    val cx = kf?.x ?: 0.5f
                    val cy = kf?.y ?: 0.5f
                    val screenCenter = mapPt(cx, cy)

                    if (t.mode == TrackingMode.PLANAR && kf?.planarCorners != null) {
                        drawPlanarQuadOverlay(
                            corners = kf.planarCorners,
                            color = t.color,
                            path = planarPath,
                            mapPoint = ::mapPt,
                            isSelected = isSelected
                        )
                    } else {
                        drawPointTrackerReticle(
                            center = screenCenter,
                            patternHalfPx = t.patternRadiusNorm * minDisp,
                            searchHalfPx = t.searchRadiusNorm * minDisp,
                            color = t.color,
                            searchDashEffect = searchDashEffect,
                            showSearchBox = settings.showSearchBoxes,
                            isSelected = isSelected,
                            isLowConfidence = kf?.isLowConfidence == true
                        )
                    }
                }
            }

            // Floating Apple-style Glass Pill HUD overlay in top-left corner of viewer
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
                        .padding(10.dp)
                        .appleGlassPill()
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(selectedTracker.color, CircleShape)
                    )
                    Text(
                        text = String.format("X:%4.0f Y:%4.0f", xPx, yPx),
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
                    if (framing.aspect != FramingAspect.ORIGINAL || framing.autoFrameFollow) {
                        Text(
                            text = buildString {
                                append(framing.aspect.shortLabel)
                                if (framing.autoFrameFollow) append("·FOLLOW")
                            },
                            style = EditorMonoStyle.copy(fontSize = 9.5.sp),
                            color = EditorColors.Amber
                        )
                    }
                }
            }

            // Apple-style rounded Magnifier Loupe while dragging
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
    val loupePaint = remember { android.graphics.Paint().apply { isFilterBitmap = false } }
    val srcRect = remember { android.graphics.Rect() }
    val dstRect = remember { android.graphics.Rect() }

    Column(
        modifier = modifier
            .appleGlassSurface(
                shape = RoundedCornerShape(22.dp),
                borderBrush = AppleGlassBrushes.amberRim,
                borderWidth = 1.5.dp
            )
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(
            modifier = Modifier
                .size(106.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(Color.Black)
        ) {
            val cropHalf = (min(bitmap.width, bitmap.height) * 0.06f).roundToInt().coerceIn(16, 84)
            val cx = (targetNorm.x * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
            val cy = (targetNorm.y * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)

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
                dstRect.set(
                    dstLeft.roundToInt(),
                    dstTop.roundToInt(),
                    dstRight.roundToInt(),
                    dstBottom.roundToInt()
                )
                srcRect.set(srcLeft, srcTop, srcRight, srcBottom)
                composeCanvas.nativeCanvas.drawBitmap(bitmap, srcRect, dstRect, loupePaint)
            }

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
            modifier = Modifier.padding(top = 3.dp, bottom = 1.dp)
        )
    }
}

private fun DrawScope.drawMotionTrail(
    sortedKeyframes: List<com.example.models.KeyframeData>,
    color: Color,
    rawPath: Path,
    smoothPath: Path,
    dashEffect: PathEffect,
    mapPoint: (Float, Float) -> Offset,
    isSelected: Boolean
) {
    if (sortedKeyframes.size < 2) return

    rawPath.reset()
    smoothPath.reset()

    for (i in sortedKeyframes.indices) {
        val kf = sortedKeyframes[i]
        val rawPt = mapPoint(kf.x, kf.y)
        val smoothPt = mapPoint(kf.smoothX, kf.smoothY)
        if (i == 0) {
            rawPath.moveTo(rawPt.x, rawPt.y)
            smoothPath.moveTo(smoothPt.x, smoothPt.y)
        } else {
            rawPath.lineTo(rawPt.x, rawPt.y)
            smoothPath.lineTo(smoothPt.x, smoothPt.y)
        }
    }

    drawPath(
        path = rawPath,
        color = color.copy(alpha = if (isSelected) 0.30f else 0.15f),
        style = Stroke(width = 1.dp.toPx(), pathEffect = dashEffect)
    )
    drawPath(
        path = smoothPath,
        color = color.copy(alpha = if (isSelected) 0.90f else 0.45f),
        style = Stroke(width = if (isSelected) 2.dp.toPx() else 1.2.dp.toPx())
    )

    for (i in sortedKeyframes.indices) {
        val kf = sortedKeyframes[i]
        if (kf.isLowConfidence) {
            drawCircle(EditorColors.ConfidenceLow, radius = 3.8.dp.toPx(), center = mapPoint(kf.smoothX, kf.smoothY))
        } else if (kf.isManualKeyframe) {
            drawCircle(EditorColors.Amber, radius = 3.2.dp.toPx(), center = mapPoint(kf.smoothX, kf.smoothY))
        }
    }
}

private fun DrawScope.drawCornerDot(
    center: Offset,
    outerRadius: Float,
    innerRadius: Float,
    strokeWidth: Float,
    color: Color,
    drawInnerDot: Boolean
) {
    drawCircle(EditorColors.BgCanvas, radius = outerRadius, center = center)
    drawCircle(color, radius = outerRadius, center = center, style = Stroke(strokeWidth))
    if (drawInnerDot) {
        drawCircle(color, radius = innerRadius, center = center)
    }
}

private fun DrawScope.drawPointTrackerReticle(
    center: Offset,
    patternHalfPx: Float,
    searchHalfPx: Float,
    color: Color,
    searchDashEffect: PathEffect,
    showSearchBox: Boolean,
    isSelected: Boolean,
    isLowConfidence: Boolean
) {
    val activeColor = if (isLowConfidence) EditorColors.ConfidenceLow else color
    val alpha = if (isSelected) 1f else 0.65f

    if (showSearchBox) {
        val searchRectTopLeft = Offset(center.x - searchHalfPx, center.y - searchHalfPx)
        val searchSize = Size(searchHalfPx * 2f, searchHalfPx * 2f)
        drawRoundRect(
            color = activeColor.copy(alpha = alpha * 0.40f),
            topLeft = searchRectTopLeft,
            size = searchSize,
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
            style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = searchDashEffect
            )
        )
        if (isSelected) {
            val sr = 4.5.dp.toPx()
            val sw = 1.3.dp.toPx()
            val sc = activeColor.copy(alpha = 0.85f)
            drawCornerDot(Offset(center.x - searchHalfPx, center.y - searchHalfPx), sr, 0f, sw, sc, false)
            drawCornerDot(Offset(center.x + searchHalfPx, center.y - searchHalfPx), sr, 0f, sw, sc, false)
            drawCornerDot(Offset(center.x + searchHalfPx, center.y + searchHalfPx), sr, 0f, sw, sc, false)
            drawCornerDot(Offset(center.x - searchHalfPx, center.y + searchHalfPx), sr, 0f, sw, sc, false)
        }
    }

    val patTopLeft = Offset(center.x - patternHalfPx, center.y - patternHalfPx)
    val patSize = Size(patternHalfPx * 2f, patternHalfPx * 2f)
    val patCorner = CornerRadius(8.dp.toPx(), 8.dp.toPx())
    drawRoundRect(
        color = activeColor.copy(alpha = if (isSelected) 0.06f else 0.02f),
        topLeft = patTopLeft,
        size = patSize,
        cornerRadius = patCorner
    )
    drawRoundRect(
        color = activeColor.copy(alpha = alpha * 0.72f),
        topLeft = patTopLeft,
        size = patSize,
        cornerRadius = patCorner,
        style = Stroke(width = if (isSelected) 1.4.dp.toPx() else 1.dp.toPx())
    )

    // Trackit-style 4-pill crosshair reticle + crisp white-rimmed center dot
    val pillLong = 10.dp.toPx()
    val pillShort = 4.5.dp.toPx()
    val pillOffset = 8.dp.toPx()
    val pillCorner = CornerRadius(pillShort * 0.5f, pillShort * 0.5f)
    val reticleColor = if (isLowConfidence) EditorColors.ConfidenceLow else EditorColors.TrackGreen

    fun drawReticlePill(topLeft: Offset, size: Size) {
        drawRoundRect(color = Color.White, topLeft = Offset(topLeft.x - 1f, topLeft.y - 1f), size = Size(size.width + 2f, size.height + 2f), cornerRadius = pillCorner)
        drawRoundRect(color = reticleColor.copy(alpha = alpha), topLeft = topLeft, size = size, cornerRadius = pillCorner)
    }

    // Top, Bottom, Left, Right pills
    drawReticlePill(Offset(center.x - pillShort * 0.5f, center.y - pillOffset - pillLong), Size(pillShort, pillLong))
    drawReticlePill(Offset(center.x - pillShort * 0.5f, center.y + pillOffset), Size(pillShort, pillLong))
    drawReticlePill(Offset(center.x - pillOffset - pillLong, center.y - pillShort * 0.5f), Size(pillLong, pillShort))
    drawReticlePill(Offset(center.x + pillOffset, center.y - pillShort * 0.5f), Size(pillLong, pillShort))

    // Center white-rimmed dot
    drawCircle(Color.White, radius = 4.2.dp.toPx(), center = center)
    drawCircle(reticleColor.copy(alpha = alpha), radius = 3.dp.toPx(), center = center)

    if (isSelected) {
        val pr = 5.5.dp.toPx()
        val ir = 2.dp.toPx()
        val pw = 1.8.dp.toPx()
        drawCornerDot(Offset(center.x - patternHalfPx, center.y - patternHalfPx), pr, ir, pw, activeColor, true)
        drawCornerDot(Offset(center.x + patternHalfPx, center.y - patternHalfPx), pr, ir, pw, activeColor, true)
        drawCornerDot(Offset(center.x + patternHalfPx, center.y + patternHalfPx), pr, ir, pw, activeColor, true)
        drawCornerDot(Offset(center.x - patternHalfPx, center.y + patternHalfPx), pr, ir, pw, activeColor, true)
    }
}

private fun DrawScope.drawPlanarQuadOverlay(
    corners: PlanarCorners,
    color: Color,
    path: Path,
    mapPoint: (Float, Float) -> Offset,
    isSelected: Boolean
) {
    val p0 = mapPoint(corners.topLeftX, corners.topLeftY)
    val p1 = mapPoint(corners.topRightX, corners.topRightY)
    val p2 = mapPoint(corners.bottomRightX, corners.bottomRightY)
    val p3 = mapPoint(corners.bottomLeftX, corners.bottomLeftY)

    path.reset()
    path.moveTo(p0.x, p0.y)
    path.lineTo(p1.x, p1.y)
    path.lineTo(p2.x, p2.y)
    path.lineTo(p3.x, p3.y)
    path.close()

    drawPath(
        path = path,
        color = color.copy(alpha = 0.11f)
    )
    drawPath(
        path = path,
        color = color.copy(alpha = if (isSelected) 0.95f else 0.55f),
        style = Stroke(width = if (isSelected) 2.dp.toPx() else 1.2.dp.toPx())
    )
    drawLine(color.copy(alpha = 0.40f), p0, p2, 1.dp.toPx())
    drawLine(color.copy(alpha = 0.40f), p1, p3, 1.dp.toPx())
    val (cx, cy) = corners.center()
    drawCircle(color, radius = 3.dp.toPx(), center = mapPoint(cx, cy))

    if (isSelected) {
        val qr = 7.dp.toPx()
        val ir = 2.5.dp.toPx()
        val qw = 2.2.dp.toPx()
        drawCornerDot(p0, qr, ir, qw, color, true)
        drawCornerDot(p1, qr, ir, qw, color, true)
        drawCornerDot(p2, qr, ir, qw, color, true)
        drawCornerDot(p3, qr, ir, qw, color, true)
    }
}

@Composable
private fun EmptyViewerState(
    onImportClipClick: () -> Unit,
    onGenerateCalibrationClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(22.dp)
                .appleGlassSurface(shape = RoundedCornerShape(28.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .appleGlassPill(shape = CircleShape, highlighted = true),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.CenterFocusStrong,
                    contentDescription = "No clip loaded",
                    tint = EditorColors.Amber,
                    modifier = Modifier.size(28.dp)
                )
            }
            Text(
                text = "Import Video to Track",
                style = EditorTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = EditorColors.TextPrimary
            )
            Text(
                text = "Select a clip from your gallery, lock onto any face or object, and track effortlessly.",
                style = EditorTypography.bodySmall,
                color = EditorColors.TextSecondary
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Button(
                    onClick = onImportClipClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EditorColors.Amber,
                        contentColor = EditorColors.AmberTextOn
                    ),
                    shape = CircleShape,
                    modifier = Modifier.testTag("empty_import_video_button")
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Select Video", style = EditorTypography.labelLarge)
                }

                OutlinedButton(
                    onClick = onGenerateCalibrationClick,
                    shape = CircleShape,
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
