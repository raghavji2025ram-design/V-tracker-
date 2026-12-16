package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
import com.example.models.TrackerInstance
import com.example.models.VideoMetadata
import com.example.models.formatTimecode
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.appleGlassPill
import com.example.ui.theme.appleGlassSurface
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class TimelineDragTarget {
    NONE,
    IN_HANDLE,
    OUT_HANDLE,
    SCRUB
}

/**
 * Trackit-inspired Filmstrip Timeline Scrubber:
 * - Timecode readout (`00:00:00 | 00:10:13`) & IN / OUT / FULL quick-trim pills
 * - Real video filmstrip thumbnail strip rendered inside the timeline bar
 * - Draggable [ ] trim bracket handles & swipe-to-scrub playhead needle
 * - Diamond keyframe markers (white manual, red low-confidence) + confidence trace
 */
@Composable
fun TimelineBar(
    metadata: VideoMetadata?,
    currentFrame: Int,
    inFrame: Int,
    outFrame: Int,
    activeTracker: TrackerInstance?,
    confidenceThreshold: Float,
    filmstripThumbnails: List<Bitmap>,
    onSeekFrame: (Int) -> Unit,
    onSetInFrame: (Int) -> Unit,
    onSetOutFrame: (Int) -> Unit,
    onResetTrim: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val totalFrames = (metadata?.totalFrames ?: 1).coerceAtLeast(1)
    val maxIdx = (totalFrames - 1).coerceAtLeast(1)
    val fps = metadata?.fps ?: 24f
    var dragHint by remember { mutableStateOf<String?>(null) }

    val density = LocalDensity.current
    val handleHitPx = with(density) { 20.dp.toPx() }

    val latestIn by rememberUpdatedState(inFrame)
    val latestOut by rememberUpdatedState(outFrame)
    val latestTotal by rememberUpdatedState(totalFrames)
    val latestMaxIdx by rememberUpdatedState(maxIdx)
    val isTrimmed = metadata != null && (inFrame > 0 || outFrame < totalFrames - 1)

    val sortedKeyframes = remember(activeTracker?.keyframes) {
        activeTracker?.keyframes?.values?.sortedBy { it.frameIndex } ?: emptyList()
    }
    val redCount = remember(sortedKeyframes) {
        sortedKeyframes.count { it.isLowConfidence }
    }
    val confPath = remember { Path() }
    val diamondPath = remember { Path() }
    val threshDash = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 4f)) }
    val thumbPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val srcRect = remember { Rect() }
    val dstRect = remember { Rect() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .appleGlassSurface(shape = RoundedCornerShape(18.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Row 1: Timecode (`00:00:00 | 00:10:13`) + Quick Trim Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val curTc = if (metadata != null) formatTimecode(currentFrame, fps) else "00:00:00:00"
                val totalTc = if (metadata != null) formatTimecode((totalFrames - 1).coerceAtLeast(0), fps) else "00:00:00:00"
                Text(
                    text = "$curTc  |  $totalTc",
                    style = EditorMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                    color = EditorColors.TextPrimary
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (dragHint != null) {
                    Text(
                        text = dragHint!!,
                        style = EditorMonoStyle.copy(fontSize = 9.5.sp),
                        color = EditorColors.TrackGreen
                    )
                } else if (redCount > 0) {
                    Text(
                        text = "$redCount LOW",
                        style = EditorMonoStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                        color = EditorColors.ConfidenceLow
                    )
                }

                Text(
                    text = "IN ${inFrame + 1}",
                    style = EditorMonoStyle.copy(fontSize = 9.sp),
                    color = if (inFrame > 0) EditorColors.TrackGreen else EditorColors.TextSecondary,
                    modifier = Modifier
                        .appleGlassPill(shape = CircleShape)
                        .clickable(enabled = metadata != null) { onSetInFrame(currentFrame) }
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                        .testTag("set_in_chip")
                )
                Text(
                    text = "OUT ${outFrame + 1}",
                    style = EditorMonoStyle.copy(fontSize = 9.sp),
                    color = if (metadata != null && outFrame < totalFrames - 1) EditorColors.TrackGreen else EditorColors.TextSecondary,
                    modifier = Modifier
                        .appleGlassPill(shape = CircleShape)
                        .clickable(enabled = metadata != null) { onSetOutFrame(currentFrame) }
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                        .testTag("set_out_chip")
                )
                if (isTrimmed) {
                    Text(
                        text = "FULL",
                        style = EditorMonoStyle.copy(fontSize = 9.sp),
                        color = EditorColors.TrackGreen,
                        modifier = Modifier
                            .appleGlassPill(shape = CircleShape, highlighted = true)
                            .clickable(onClick = onResetTrim)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                            .testTag("reset_trim_chip")
                    )
                }
            }
        }

        // Row 2: Filmstrip Track + Trim Brackets + Diamond Keyframes + White Playhead
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(EditorColors.BgCanvas)
                .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(12.dp))
                .testTag("timeline_scrubber")
                .pointerInput(metadata?.uri, totalFrames) {
                    if (metadata == null) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val mIdx = latestMaxIdx
                        val inX = (latestIn.toFloat() / mIdx.toFloat()) * w
                        val outX = (latestOut.toFloat() / mIdx.toFloat()) * w

                        val dIn = abs(down.position.x - inX)
                        val dOut = abs(down.position.x - outX)
                        val target = when {
                            dIn <= handleHitPx && dIn <= dOut -> TimelineDragTarget.IN_HANDLE
                            dOut <= handleHitPx -> TimelineDragTarget.OUT_HANDLE
                            else -> TimelineDragTarget.SCRUB
                        }

                        fun frameAtX(x: Float): Int {
                            val frac = (x / w).coerceIn(0f, 1f)
                            return (frac * mIdx).roundToInt().coerceIn(0, latestTotal - 1)
                        }

                        val initialFrame = frameAtX(down.position.x)
                        when (target) {
                            TimelineDragTarget.IN_HANDLE -> {
                                val f = initialFrame.coerceAtMost(latestOut)
                                onSetInFrame(f)
                                onSeekFrame(f)
                                dragHint = "IN F ${f + 1}"
                            }
                            TimelineDragTarget.OUT_HANDLE -> {
                                val f = initialFrame.coerceAtLeast(latestIn)
                                onSetOutFrame(f)
                                onSeekFrame(f)
                                dragHint = "OUT F ${f + 1}"
                            }
                            TimelineDragTarget.SCRUB -> {
                                onSeekFrame(initialFrame)
                            }
                            TimelineDragTarget.NONE -> Unit
                        }
                        down.consume()

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            if (change.positionChanged()) {
                                val f = frameAtX(change.position.x)
                                when (target) {
                                    TimelineDragTarget.IN_HANDLE -> {
                                        val clamped = f.coerceAtMost(latestOut)
                                        onSetInFrame(clamped)
                                        onSeekFrame(clamped)
                                        dragHint = "IN F ${clamped + 1}"
                                    }
                                    TimelineDragTarget.OUT_HANDLE -> {
                                        val clamped = f.coerceAtLeast(latestIn)
                                        onSetOutFrame(clamped)
                                        onSeekFrame(clamped)
                                        dragHint = "OUT F ${clamped + 1}"
                                    }
                                    TimelineDragTarget.SCRUB -> {
                                        dragHint = null
                                        onSeekFrame(f)
                                    }
                                    TimelineDragTarget.NONE -> Unit
                                }
                                change.consume()
                            }
                        }
                        dragHint = null
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                // 1. Filmstrip thumbnail strip background
                if (filmstripThumbnails.isNotEmpty()) {
                    val tileW = w / filmstripThumbnails.size.toFloat()
                    drawIntoCanvas { composeCanvas ->
                        val nc = composeCanvas.nativeCanvas
                        for (i in filmstripThumbnails.indices) {
                            val thumb = filmstripThumbnails[i]
                            if (thumb.isRecycled) continue
                            srcRect.set(0, 0, thumb.width, thumb.height)
                            dstRect.set(
                                (i * tileW).roundToInt(),
                                0,
                                ((i + 1) * tileW).roundToInt() + 1,
                                h.roundToInt()
                            )
                            nc.drawBitmap(thumb, srcRect, dstRect, thumbPaint)
                        }
                    }
                    // Subtle dark scrim for clear overlay contrast
                    drawRect(Color.Black.copy(alpha = 0.28f), Offset.Zero, Size(w, h))
                } else {
                    val tickStep = (totalFrames / 24).coerceAtLeast(1)
                    for (f in 0 until totalFrames step tickStep) {
                        val tx = (f.toFloat() / maxIdx.toFloat()) * w
                        val isMajor = f % (tickStep * 4) == 0
                        drawLine(
                            color = EditorColors.BorderStrong,
                            start = Offset(tx, 0f),
                            end = Offset(tx, if (isMajor) 10.dp.toPx() else 5.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                }

                val inX = (inFrame.toFloat() / maxIdx.toFloat()) * w
                val outX = (outFrame.toFloat() / maxIdx.toFloat()) * w

                if (inX > 0f) {
                    drawRect(
                        color = Color.Black.copy(alpha = 0.65f),
                        topLeft = Offset.Zero,
                        size = Size(inX, h)
                    )
                }
                if (outX < w) {
                    drawRect(
                        color = Color.Black.copy(alpha = 0.65f),
                        topLeft = Offset(outX, 0f),
                        size = Size(w - outX, h)
                    )
                }

                // 2. Confidence curve + threshold line
                val graphTop = 10.dp.toPx()
                val graphH = (h - graphTop - 6.dp.toPx()).coerceAtLeast(10f)
                val threshY = graphTop + (1f - confidenceThreshold) * graphH
                drawLine(
                    color = EditorColors.Amber.copy(alpha = 0.30f),
                    start = Offset(0f, threshY),
                    end = Offset(w, threshY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = threshDash
                )

                if (sortedKeyframes.isNotEmpty()) {
                    confPath.reset()
                    var prevF = -10
                    for (i in sortedKeyframes.indices) {
                        val kf = sortedKeyframes[i]
                        val kx = (kf.frameIndex.toFloat() / maxIdx.toFloat()) * w
                        val ky = graphTop + (1f - kf.confidence.coerceIn(0f, 1f)) * graphH
                        if (kf.frameIndex - prevF > 2) {
                            confPath.moveTo(kx, ky)
                        } else {
                            confPath.lineTo(kx, ky)
                        }
                        prevF = kf.frameIndex
                    }

                    drawPath(
                        path = confPath,
                        color = EditorColors.TrackGreen,
                        style = Stroke(width = 1.6.dp.toPx())
                    )

                    // Diamond keyframe markers matching screenshot
                    val dSize = 5.5.dp.toPx()
                    val midY = h * 0.5f
                    for (i in sortedKeyframes.indices) {
                        val kf = sortedKeyframes[i]
                        if (!kf.isLowConfidence && !kf.isManualKeyframe) continue
                        val kx = (kf.frameIndex.toFloat() / maxIdx.toFloat()) * w
                        diamondPath.reset()
                        diamondPath.moveTo(kx, midY - dSize)
                        diamondPath.lineTo(kx + dSize * 0.78f, midY)
                        diamondPath.lineTo(kx, midY + dSize)
                        diamondPath.lineTo(kx - dSize * 0.78f, midY)
                        diamondPath.close()

                        drawPath(
                            path = diamondPath,
                            color = if (kf.isLowConfidence) EditorColors.ConfidenceLow else Color.White
                        )
                        drawPath(
                            path = diamondPath,
                            color = Color.Black.copy(alpha = 0.6f),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }

                // 3. Trim IN / OUT bracket handles
                val handleW = 7.dp.toPx()
                val handleH = 22.dp.toPx()
                val cr = CornerRadius(8f, 8f)
                drawLine(Color.White, Offset(inX, 0f), Offset(inX, h), 2.dp.toPx())
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(inX, (h - handleH) * 0.5f),
                    size = Size(handleW, handleH),
                    cornerRadius = cr
                )
                drawLine(Color.White, Offset(outX, 0f), Offset(outX, h), 2.dp.toPx())
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset((outX - handleW).coerceAtLeast(0f), (h - handleH) * 0.5f),
                    size = Size(handleW, handleH),
                    cornerRadius = cr
                )

                // 4. Crisp white full-height Playhead Needle
                val playX = (currentFrame.toFloat() / maxIdx.toFloat()) * w
                drawLine(
                    color = Color.White,
                    start = Offset(playX, 0f),
                    end = Offset(playX, h),
                    strokeWidth = 2.2.dp.toPx()
                )
                drawCircle(EditorColors.TrackGreen, radius = 3.5.dp.toPx(), center = Offset(playX, 4.dp.toPx()))
            }

            // Duration / frame span pill badge in top-left of filmstrip
            if (metadata != null) {
                val durSec = metadata.durationMs / 1000f
                Text(
                    text = String.format("%.1fs", durSec),
                    style = EditorMonoStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 6.dp, top = 4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
    }
}
