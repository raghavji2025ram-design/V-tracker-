package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.TrackDirection
import com.example.models.VideoMetadata
import com.example.models.formatTimecode
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle

@Composable
fun TransportBar(
    metadata: VideoMetadata?,
    currentFrame: Int,
    isPlaying: Boolean,
    isTracking: Boolean,
    hasActiveTracker: Boolean,
    onJumpStart: () -> Unit,
    onStepBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onStepForward: () -> Unit,
    onJumpEnd: () -> Unit,
    onTrackDirection: (TrackDirection) -> Unit,
    onStopTracking: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalFrames = metadata?.totalFrames ?: 0
    val fps = metadata?.fps ?: 24f
    val enabled = metadata != null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(EditorColors.SurfacePanel)
            .border(1.dp, EditorColors.BorderHairline)
    ) {
        // Row 1: Timecode readout + Playback Transport
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.width(106.dp)) {
                Text(
                    text = if (enabled) formatTimecode(currentFrame, fps) else "00:00:00:00",
                    style = EditorMonoStyle.copy(fontSize = 12.sp),
                    color = EditorColors.Amber
                )
                Text(
                    text = if (enabled) String.format("F %04d/%04d", currentFrame + 1, totalFrames) else "NO CLIP",
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = EditorColors.TextSecondary
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                TransportIconButton(
                    icon = Icons.Outlined.FirstPage,
                    contentDescription = "Jump to In / Start",
                    enabled = enabled && !isTracking,
                    testTag = "transport_start",
                    onClick = onJumpStart
                )
                TransportIconButton(
                    icon = Icons.Outlined.ChevronLeft,
                    contentDescription = "Step Back 1 Frame",
                    enabled = enabled && !isTracking,
                    testTag = "transport_step_back",
                    onClick = onStepBack
                )
                TransportIconButton(
                    icon = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    enabled = enabled && !isTracking,
                    tint = if (isPlaying) EditorColors.Amber else EditorColors.TextPrimary,
                    testTag = "transport_play_pause",
                    onClick = onTogglePlay
                )
                TransportIconButton(
                    icon = Icons.Outlined.ChevronRight,
                    contentDescription = "Step Forward 1 Frame",
                    enabled = enabled && !isTracking,
                    testTag = "transport_step_forward",
                    onClick = onStepForward
                )
                TransportIconButton(
                    icon = Icons.Outlined.LastPage,
                    contentDescription = "Jump to Out / End",
                    enabled = enabled && !isTracking,
                    testTag = "transport_end",
                    onClick = onJumpEnd
                )
            }

            // Right side: Tracking Direction Controls (Backward, Both Ways, Forward, Stop)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (isTracking) {
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(EditorColors.AlertRedBg)
                            .border(1.dp, EditorColors.ConfidenceLow, RoundedCornerShape(2.dp))
                            .clickable(onClick = onStopTracking)
                            .padding(horizontal = 10.dp)
                            .testTag("track_stop_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.Stop,
                                contentDescription = "Stop Tracking",
                                tint = EditorColors.ConfidenceLow,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "STOP",
                                style = EditorMonoStyle.copy(fontSize = 10.sp),
                                color = EditorColors.ConfidenceLow
                            )
                        }
                    }
                } else {
                    TrackActionChip(
                        icon = Icons.Outlined.FastRewind,
                        contentDescription = "Track Backward",
                        enabled = enabled && hasActiveTracker,
                        testTag = "track_backward_button",
                        onClick = { onTrackDirection(TrackDirection.BACKWARD) }
                    )
                    TrackActionChip(
                        icon = Icons.Outlined.SyncAlt,
                        contentDescription = "Track Both Ways",
                        enabled = enabled && hasActiveTracker,
                        testTag = "track_bidirectional_button",
                        onClick = { onTrackDirection(TrackDirection.BIDIRECTIONAL) }
                    )
                    TrackActionChip(
                        icon = Icons.Outlined.FastForward,
                        contentDescription = "Track Forward",
                        enabled = enabled && hasActiveTracker,
                        accent = true,
                        testTag = "track_forward_button",
                        onClick = { onTrackDirection(TrackDirection.FORWARD) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TransportIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    testTag: String,
    tint: Color = EditorColors.TextPrimary,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(36.dp)
            .clip(RoundedCornerShape(2.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else EditorColors.TextMuted,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun TrackActionChip(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    testTag: String,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        !enabled -> EditorColors.SurfaceElevated.copy(alpha = 0.5f)
        accent -> EditorColors.Amber
        else -> EditorColors.SurfaceElevated
    }
    val fg = when {
        !enabled -> EditorColors.TextMuted
        accent -> EditorColors.AmberTextOn
        else -> EditorColors.TextPrimary
    }
    val border = if (accent && enabled) EditorColors.Amber else EditorColors.BorderStrong

    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(width = 34.dp, height = 30.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(2.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fg,
            modifier = Modifier.size(16.dp)
        )
    }
}
