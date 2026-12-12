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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.TrackDirection
import com.example.models.VideoMetadata
import com.example.models.formatTimecode
import com.example.ui.theme.AppleGlassBrushes
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.appleGlassPill
import com.example.ui.theme.appleGlassSurface

@Composable
fun TransportBar(
    metadata: VideoMetadata?,
    currentFrame: Int,
    isPlaying: Boolean,
    isTracking: Boolean,
    hasActiveTracker: Boolean,
    selectedDirection: TrackDirection,
    onSelectDirection: (TrackDirection) -> Unit,
    onAutoDetectSubject: () -> Unit,
    onJumpStart: () -> Unit,
    onStepBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onStepForward: () -> Unit,
    onJumpEnd: () -> Unit,
    onStartTracking: (TrackDirection) -> Unit,
    onStopTracking: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalFrames = metadata?.totalFrames ?: 0
    val fps = metadata?.fps ?: 24f
    val enabled = metadata != null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .appleGlassSurface(shape = RoundedCornerShape(24.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1: Roundy Direction Capsule + Auto-Lock Pill + Primary Liquid-Amber Start/Stop CTA
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .appleGlassPill(shape = RoundedCornerShape(50))
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DirectionPill(
                    icon = Icons.Outlined.FastRewind,
                    label = "BWD",
                    selected = selectedDirection == TrackDirection.BACKWARD,
                    enabled = enabled && !isTracking,
                    testTag = "dir_backward",
                    onClick = { onSelectDirection(TrackDirection.BACKWARD) }
                )
                DirectionPill(
                    icon = Icons.Outlined.SyncAlt,
                    label = "BOTH",
                    selected = selectedDirection == TrackDirection.BIDIRECTIONAL,
                    enabled = enabled && !isTracking,
                    testTag = "dir_bidirectional",
                    onClick = { onSelectDirection(TrackDirection.BIDIRECTIONAL) }
                )
                DirectionPill(
                    icon = Icons.Outlined.FastForward,
                    label = "FWD",
                    selected = selectedDirection == TrackDirection.FORWARD,
                    enabled = enabled && !isTracking,
                    testTag = "dir_forward",
                    onClick = { onSelectDirection(TrackDirection.FORWARD) }
                )
            }

            // One-tap Auto-Lock Face/Subject Pill
            Column(
                modifier = Modifier
                    .width(48.dp)
                    .height(40.dp)
                    .appleGlassPill(shape = RoundedCornerShape(50), highlighted = false)
                    .clickable(enabled = enabled && !isTracking, onClick = onAutoDetectSubject)
                    .testTag("auto_detect_subject_button"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.FaceRetouchingNatural,
                    contentDescription = "Auto-Lock Face or Subject",
                    tint = if (enabled && !isTracking) EditorColors.Amber else EditorColors.TextMuted,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "LOCK",
                    style = EditorMonoStyle.copy(fontSize = 8.sp),
                    color = if (enabled && !isTracking) EditorColors.TextPrimary else EditorColors.TextMuted
                )
            }

            // Primary Start / Stop Tracking Capsule CTA
            if (isTracking) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(CircleShape)
                        .background(EditorColors.AlertRedBg)
                        .border(1.dp, EditorColors.ConfidenceLow.copy(alpha = 0.8f), CircleShape)
                        .clickable(onClick = onStopTracking)
                        .testTag("track_stop_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Stop,
                            contentDescription = "Stop Tracking",
                            tint = EditorColors.ConfidenceLow,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "STOP TRACK",
                            style = EditorMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = EditorColors.ConfidenceLow
                        )
                    }
                }
            } else {
                val canTrack = enabled && hasActiveTracker
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(CircleShape)
                        .background(
                            color = if (canTrack) EditorColors.Amber else EditorColors.SurfaceElevated,
                            shape = CircleShape
                        )
                        .border(
                            1.dp,
                            if (canTrack) EditorColors.Amber else EditorColors.BorderHairline,
                            CircleShape
                        )
                        .clickable(enabled = canTrack) { onStartTracking(selectedDirection) }
                        .testTag("start_tracking_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.CenterFocusStrong,
                            contentDescription = "Start Tracking",
                            tint = if (canTrack) EditorColors.AmberTextOn else EditorColors.TextMuted,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "START TRACKING",
                            style = EditorMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = if (canTrack) EditorColors.AmberTextOn else EditorColors.TextMuted
                        )
                    }
                }
            }
        }

        // Subtle glass divider line
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(EditorColors.BorderHairline)
        )

        // Row 2: Timecode readout + Circular Glass Playback Transport
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.width(114.dp)) {
                Text(
                    text = if (enabled) formatTimecode(currentFrame, fps) else "00:00:00:00",
                    style = EditorMonoStyle.copy(fontSize = 12.sp),
                    color = EditorColors.Amber
                )
                Text(
                    text = if (enabled) String.format("F %04d / %04d", currentFrame + 1, totalFrames) else "NO CLIP",
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = EditorColors.TextSecondary
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                    highlighted = isPlaying,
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
        }
    }
}

@Composable
private fun DirectionPill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val fg = when {
        !enabled -> EditorColors.TextMuted
        selected -> EditorColors.Amber
        else -> EditorColors.TextSecondary
    }
    Column(
        modifier = Modifier
            .width(36.dp)
            .height(36.dp)
            .clip(CircleShape)
            .background(if (selected && enabled) EditorColors.AmberTint else Color.Transparent)
            .then(
                if (selected && enabled) Modifier.border(1.dp, EditorColors.Amber.copy(alpha = 0.55f), CircleShape) else Modifier
            )
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(13.dp))
        Text(label, style = EditorMonoStyle.copy(fontSize = 7.5.sp), color = fg)
    }
}

@Composable
private fun TransportIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    testTag: String,
    highlighted: Boolean = false,
    tint: Color = EditorColors.TextPrimary,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(38.dp)
            .appleGlassPill(shape = CircleShape, highlighted = highlighted)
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
