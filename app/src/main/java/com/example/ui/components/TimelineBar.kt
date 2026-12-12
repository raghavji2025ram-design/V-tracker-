package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.TrackerInstance
import com.example.models.VideoMetadata
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pro timeline scrubber featuring:
 * - Swipe to scrub frame-by-frame
 * - Long-press to set In or Out range marker
 * - Live per-frame confidence waveform graph
 * - Red alert markers on low-confidence frames & amber diamonds on manual keyframes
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
    modifier: Modifier = Modifier
) {
    val totalFrames = (metadata?.totalFrames ?: 1).coerceAtLeast(1)
    val maxIdx = (totalFrames - 1).coerceAtLeast(1)
    var longPressHint by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(EditorColors.BgPrimary)
            .border(1.dp, EditorColors.BorderHairline)
    ) {
        // Timeline header row: IN / OUT range + hint
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EditorColors.SurfacePanel)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = String.format("IN %04d", inFrame + 1),
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = EditorColors.Amber,
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(EditorColors.SurfaceElevated)
                        .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                        .clickable(enabled = metadata != null) { onSetInFrame(currentFrame) }
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                        .testTag("set_in_chip")
                )
                Text(
                    text = String.format("OUT %04d", outFrame + 1),
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = EditorColors.Amber,
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(EditorColors.SurfaceElevated)
                        .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                        .clickable(enabled = metadata != null) { onSetOutFrame(currentFrame) }
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                        .testTag("set_out_chip")
                )
            }

            val redCount = activeTracker?.keyframes?.values?.count { it.isLowConfidence } ?: 0
            Text(
                text = longPressHint ?: if (redCount > 0) {
                    "$redCount LOW CONF FRAMES"
                } else {
                    "SWIPE SCRUB · LONG-PRESS IN/OUT"
                },
                style = EditorMonoStyle.copy(fontSize = 9.5.sp),
                color = if (redCount > 0 && longPressHint == null) EditorColors.ConfidenceLow else EditorColors.TextMuted
            )
        }

        // Timeline + Confidence Graph Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .background(EditorColors.BgCanvas)
                .testTag("timeline_scrubber")
                .pointerInput(totalFrames, inFrame, outFrame, metadata) {
                    if (metadata == null) return@pointerInput
                    detectTapGestures(
                        onTap = { offset ->
                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val frame = (frac * maxIdx).roundToInt().coerceIn(0, totalFrames - 1)
                            onSeekFrame(frame)
                        },
                        onLongPress = { offset ->
                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val frame = (frac * maxIdx).roundToInt().coerceIn(0, totalFrames - 1)
                            // Set nearest of IN or OUT point
                            val distToIn = abs(frame - inFrame)
                            val distToOut = abs(frame - outFrame)
                            if (distToIn <= distToOut && frame < outFrame) {
                                onSetInFrame(frame)
                                longPressHint = "IN SET TO F ${frame + 1}"
                            } else {
                                onSetOutFrame(frame)
                                longPressHint = "OUT SET TO F ${frame + 1}"
                            }
                        }
                    )
                }
                .pointerInput(totalFrames, metadata) {
                    if (metadata == null) return@pointerInput
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        longPressHint = null
                        val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val frame = (frac * maxIdx).roundToInt().coerceIn(0, totalFrames - 1)
                        onSeekFrame(frame)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val graphTop = 16.dp.toPx()
                val graphH = (h - graphTop - 4.dp.toPx()).coerceAtLeast(10f)

                val inX = (inFrame.toFloat() / maxIdx.toFloat()) * w
                val outX = (outFrame.toFloat() / maxIdx.toFloat()) * w

                // Dim out-of-range areas outside [inFrame..outFrame]
                if (inX > 0f) {
                    drawRect(
                        color = Color.Black.copy(alpha = 0.52f),
                        topLeft = Offset.Zero,
                        size = Size(inX, h)
                    )
                }
                if (outX < w) {
                    drawRect(
                        color = Color.Black.copy(alpha = 0.52f),
                        topLeft = Offset(outX, 0f),
                        size = Size(w - outX, h)
                    )
                }

                // Frame ruler ticks along top 14dp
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

                // Separator line between ruler and confidence graph
                drawLine(
                    color = EditorColors.BorderHairline,
                    start = Offset(0f, graphTop),
                    end = Offset(w, graphTop),
                    strokeWidth = 1.dp.toPx()
                )

                // Threshold line inside confidence graph
                val threshY = graphTop + (1f - confidenceThreshold) * graphH
                drawLine(
                    color = EditorColors.Amber.copy(alpha = 0.35f),
                    start = Offset(0f, threshY),
                    end = Offset(w, threshY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))
                )

                // Per-frame confidence graph + red markers + manual keyframe diamonds
                val kfs = activeTracker?.keyframes?.values?.sortedBy { it.frameIndex } ?: emptyList()
                if (kfs.isNotEmpty()) {
                    val path = Path()
                    var prevF = -10
                    kfs.forEach { kf ->
                        val kx = (kf.frameIndex.toFloat() / maxIdx.toFloat()) * w
                        val ky = graphTop + (1f - kf.confidence.coerceIn(0f, 1f)) * graphH
                        if (kf.frameIndex - prevF > 2) {
                            path.moveTo(kx, ky)
                        } else {
                            path.lineTo(kx, ky)
                        }
                        prevF = kf.frameIndex

                        if (kf.isLowConfidence) {
                            // Mark low-confidence frames RED on the timeline!
                            drawLine(
                                color = EditorColors.ConfidenceLow,
                                start = Offset(kx, 0f),
                                end = Offset(kx, h),
                                strokeWidth = 2.dp.toPx()
                            )
                        } else if (kf.isManualKeyframe) {
                            drawRect(
                                color = EditorColors.Amber,
                                topLeft = Offset(kx - 2.5.dp.toPx(), 4.dp.toPx()),
                                size = Size(5.dp.toPx(), 5.dp.toPx())
                            )
                        }
                    }

                    drawPath(
                        path = path,
                        color = EditorColors.ConfidenceHigh,
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                }

                // IN / OUT brackets
                drawLine(EditorColors.Amber, Offset(inX, 0f), Offset(inX, h), 2.dp.toPx())
                drawLine(EditorColors.Amber, Offset(inX, 0f), Offset(inX + 6.dp.toPx(), 0f), 2.dp.toPx())
                drawLine(EditorColors.Amber, Offset(outX, 0f), Offset(outX, h), 2.dp.toPx())
                drawLine(EditorColors.Amber, Offset(outX - 6.dp.toPx(), 0f), Offset(outX, 0f), 2.dp.toPx())

                // Playhead needle
                val playX = (currentFrame.toFloat() / maxIdx.toFloat()) * w
                drawLine(
                    color = EditorColors.Amber,
                    start = Offset(playX, 0f),
                    end = Offset(playX, h),
                    strokeWidth = 2.dp.toPx()
                )
                val headPath = Path().apply {
                    moveTo(playX - 5.dp.toPx(), 0f)
                    lineTo(playX + 5.dp.toPx(), 0f)
                    lineTo(playX, 7.dp.toPx())
                    close()
                }
                drawPath(headPath, EditorColors.Amber)
            }
        }
    }
}
