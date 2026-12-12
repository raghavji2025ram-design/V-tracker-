package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.TrackerInstance
import com.example.models.VideoMetadata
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
 * Roundy Apple-glass timeline scrubber featuring:
 * - Direct draggable IN / OUT trim bracket handles
 * - Swipe to scrub frame-by-frame
 * - Tap IN/OUT/FULL pill chips for fast cutting
 * - Live per-frame confidence waveform graph with red low-confidence markers
 */
@Composable
fun TimelineBar(
    metadata: VideoMetadata?,
    currentFrame: Int,
    inFrame: Int,
    outFrame: Int,
    activeTracker: TrackerInstance?,
    confidenceThreshold: Float,
    onSeekFrame: (Int) -> Unit,
    onSetInFrame: (Int) -> Unit,
    onSetOutFrame: (Int) -> Unit,
    onResetTrim: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val totalFrames = (metadata?.totalFrames ?: 1).coerceAtLeast(1)
    val maxIdx = (totalFrames - 1).coerceAtLeast(1)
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
    val threshDash = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 4f)) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .appleGlassSurface(shape = RoundedCornerShape(22.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Timeline header row: Pill chips for IN / OUT / FULL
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
                Text(
                    text = String.format("IN %04d", inFrame + 1),
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = EditorColors.Amber,
                    modifier = Modifier
                        .appleGlassPill(shape = CircleShape)
                        .clickable(enabled = metadata != null) { onSetInFrame(currentFrame) }
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                        .testTag("set_in_chip")
                )
                Text(
                    text = String.format("OUT %04d", outFrame + 1),
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = EditorColors.Amber,
                    modifier = Modifier
                        .appleGlassPill(shape = CircleShape)
                        .clickable(enabled = metadata != null) { onSetOutFrame(currentFrame) }
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                        .testTag("set_out_chip")
                )
                if (isTrimmed) {
                    Text(
                        text = "FULL",
                        style = EditorMonoStyle.copy(fontSize = 9.5.sp),
                        color = EditorColors.TextPrimary,
                        modifier = Modifier
                            .appleGlassPill(shape = CircleShape, highlighted = true)
                            .clickable(onClick = onResetTrim)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("reset_trim_chip")
                    )
                }
            }

            Text(
                text = dragHint ?: if (redCount > 0) {
                    "$redCount LOW CONF FRAMES"
                } else {
                    "DRAG [ ] TRIM · SWIPE SCRUB"
                },
                style = EditorMonoStyle.copy(fontSize = 9.5.sp),
                color = if (redCount > 0 && dragHint == null) EditorColors.ConfidenceLow else EditorColors.TextMuted
            )
        }

        // Rounded Inner Timeline Track + Draggable Trim Brackets + Confidence Graph Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(EditorColors.BgCanvas)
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
                                dragHint = "TRIM IN F ${f + 1}"
                            }
                            TimelineDragTarget.OUT_HANDLE -> {
                                val f = initialFrame.coerceAtLeast(latestIn)
                                onSetOutFrame(f)
                                onSeekFrame(f)
                                dragHint = "TRIM OUT F ${f + 1}"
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
                                        dragHint = "TRIM IN F ${clamped + 1}"
                                    }
                                    TimelineDragTarget.OUT_HANDLE -> {
                                        val clamped = f.coerceAtLeast(latestIn)
                                        onSetOutFrame(clamped)
                                        onSeekFrame(clamped)
                                        dragHint = "TRIM OUT F ${clamped + 1}"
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
                val graphTop = 14.dp.toPx()
                val graphH = (h - graphTop - 4.dp.toPx()).coerceAtLeast(10f)

                val inX = (inFrame.toFloat() / maxIdx.toFloat()) * w
                val outX = (outFrame.toFloat() / maxIdx.toFloat()) * w

                if (inX > 0f) {
                    drawRect(
                        color = Color.Black.copy(alpha = 0.56f),
                        topLeft = Offset.Zero,
                        size = Size(inX, h)
                    )
                }
                if (outX < w) {
                    drawRect(
                        color = Color.Black.copy(alpha = 0.56f),
                        topLeft = Offset(outX, 0f),
                        size = Size(w - outX, h)
                    )
                }

                val tickStep = (totalFrames / 24).coerceAtLeast(1)
                for (f in 0 until totalFrames step tickStep) {
                    val tx = (f.toFloat() / maxIdx.toFloat()) * w
                    val isMajor = f % (tickStep * 4) == 0
                    drawLine(
                        color = EditorColors.BorderStrong,
                        start = Offset(tx, 0f),
                        end = Offset(tx, if (isMajor) 9.dp.toPx() else 4.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                drawLine(
                    color = EditorColors.BorderHairline,
                    start = Offset(0f, graphTop),
                    end = Offset(w, graphTop),
                    strokeWidth = 1.dp.toPx()
                )

                val threshY = graphTop + (1f - confidenceThreshold) * graphH
                drawLine(
                    color = EditorColors.Amber.copy(alpha = 0.35f),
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

                        if (kf.isLowConfidence) {
                            drawLine(
                                color = EditorColors.ConfidenceLow,
                                start = Offset(kx, 0f),
                                end = Offset(kx, h),
                                strokeWidth = 2.dp.toPx()
                            )
                        } else if (kf.isManualKeyframe) {
                            drawCircle(
                                color = EditorColors.Amber,
                                radius = 2.5.dp.toPx(),
                                center = Offset(kx, 6.dp.toPx())
                            )
                        }
                    }

                    drawPath(
                        path = confPath,
                        color = EditorColors.ConfidenceHigh,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                // Rounded IN / OUT pill handles
                val handleW = 8.dp.toPx()
                val handleH = 18.dp.toPx()
                val cr = CornerRadius(10f, 10f)
                drawLine(EditorColors.Amber, Offset(inX, 0f), Offset(inX, h), 2.dp.toPx())
                drawRoundRect(
                    color = EditorColors.Amber,
                    topLeft = Offset(inX, (h - handleH) * 0.5f),
                    size = Size(handleW, handleH),
                    cornerRadius = cr
                )
                drawLine(EditorColors.Amber, Offset(outX, 0f), Offset(outX, h), 2.dp.toPx())
                drawRoundRect(
                    color = EditorColors.Amber,
                    topLeft = Offset((outX - handleW).coerceAtLeast(0f), (h - handleH) * 0.5f),
                    size = Size(handleW, handleH),
                    cornerRadius = cr
                )

                // Playhead needle with circular cap
                val playX = (currentFrame.toFloat() / maxIdx.toFloat()) * w
                drawLine(
                    color = EditorColors.TextPrimary,
                    start = Offset(playX, 0f),
                    end = Offset(playX, h),
                    strokeWidth = 2.dp.toPx()
                )
                drawCircle(EditorColors.Amber, radius = 4.dp.toPx(), center = Offset(playX, 4.dp.toPx()))
            }
        }
    }
}
