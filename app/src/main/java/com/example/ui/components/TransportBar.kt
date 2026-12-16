package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoAwesome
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
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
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
import com.example.models.AutoFrameSuggestion
import com.example.models.FramingSettings
import com.example.models.TrackDirection
import com.example.models.VideoMetadata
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
    previewStabilized: Boolean,
    framing: FramingSettings,
    autoFrameSuggestions: List<AutoFrameSuggestion>,
    canUndo: Boolean,
    canRedo: Boolean,
    onSelectDirection: (TrackDirection) -> Unit,
    onAutoDetectSubject: () -> Unit,
    onTogglePreviewStabilized: (Boolean) -> Unit,
    onApplyAutoFrameSuggestion: (AutoFrameSuggestion) -> Unit,
    onScanSuggestions: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onJumpStart: () -> Unit,
    onStepBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onStepForward: () -> Unit,
    onJumpEnd: () -> Unit,
    onStartTracking: (TrackDirection) -> Unit,
    onStopTracking: () -> Unit,
    modifier: Modifier = Modifier
) {
    val enabled = metadata != null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .appleGlassSurface(shape = RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1 (Trackit-style transport bar): [Lock] [PreviewEye]   |<  <  Play  >  >|   [Undo] [Redo]
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ActionIconButton(
                    icon = Icons.Outlined.FaceRetouchingNatural,
                    contentDescription = "Auto-Lock Face or Subject",
                    enabled = enabled && !isTracking,
                    tint = if (enabled) EditorColors.TrackGreen else EditorColors.TextMuted,
                    testTag = "auto_detect_subject_button",
                    onClick = onAutoDetectSubject
                )
                ActionIconButton(
                    icon = if (previewStabilized) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                    contentDescription = "Toggle Framing / Stabilize Preview",
                    enabled = enabled,
                    tint = if (previewStabilized) EditorColors.TrackGreen else EditorColors.TextSecondary,
                    testTag = "quick_preview_toggle",
                    onClick = { onTogglePreviewStabilized(!previewStabilized) }
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ActionIconButton(
                    icon = Icons.Outlined.FirstPage,
                    contentDescription = "Jump to In / Start",
                    enabled = enabled && !isTracking,
                    testTag = "transport_start",
                    onClick = onJumpStart
                )
                ActionIconButton(
                    icon = Icons.Outlined.ChevronLeft,
                    contentDescription = "Step Back 1 Frame",
                    enabled = enabled && !isTracking,
                    testTag = "transport_step_back",
                    onClick = onStepBack
                )
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (isPlaying) EditorColors.TrackGreenTint else EditorColors.SurfaceElevated)
                        .border(
                            1.dp,
                            if (isPlaying) EditorColors.TrackGreen else EditorColors.BorderStrong,
                            CircleShape
                        )
                        .clickable(enabled = enabled && !isTracking, onClick = onTogglePlay)
                        .testTag("transport_play_pause"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = when {
                            !enabled || isTracking -> EditorColors.TextMuted
                            isPlaying -> EditorColors.TrackGreen
                            else -> EditorColors.TextPrimary
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
                ActionIconButton(
                    icon = Icons.Outlined.ChevronRight,
                    contentDescription = "Step Forward 1 Frame",
                    enabled = enabled && !isTracking,
                    testTag = "transport_step_forward",
                    onClick = onStepForward
                )
                ActionIconButton(
                    icon = Icons.Outlined.LastPage,
                    contentDescription = "Jump to Out / End",
                    enabled = enabled && !isTracking,
                    testTag = "transport_end",
                    onClick = onJumpEnd
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ActionIconButton(
                    icon = Icons.AutoMirrored.Outlined.Undo,
                    contentDescription = "Undo",
                    enabled = canUndo && !isTracking,
                    tint = if (canUndo && !isTracking) EditorColors.TextPrimary else EditorColors.TextMuted,
                    testTag = "undo_button",
                    onClick = onUndo
                )
                ActionIconButton(
                    icon = Icons.AutoMirrored.Outlined.Redo,
                    contentDescription = "Redo",
                    enabled = canRedo && !isTracking,
                    tint = if (canRedo && !isTracking) EditorColors.TextPrimary else EditorColors.TextMuted,
                    testTag = "redo_button",
                    onClick = onRedo
                )
            }
        }

        // Row 2: One-tap Auto-Frame Suggestions strip (when clip is loaded)
        if (enabled) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(EditorColors.SurfaceElevated)
                        .border(1.dp, EditorColors.BorderHairline, CircleShape)
                        .clickable(enabled = !isTracking, onClick = onScanSuggestions)
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                        .testTag("scan_suggestions_chip"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = "Scan Auto-Frame Suggestions",
                        tint = EditorColors.TrackGreen,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (autoFrameSuggestions.isEmpty()) "SCAN AUTO-FRAME" else "SUGGEST",
                        style = EditorMonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                        color = EditorColors.TrackGreen
                    )
                }

                autoFrameSuggestions.forEach { sug ->
                    val isApplied = framing.autoFrameFollow && framing.aspect == sug.suggestedAspect
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (isApplied) EditorColors.TrackGreenTint else EditorColors.SurfaceElevated)
                            .border(
                                1.dp,
                                if (isApplied) EditorColors.TrackGreen else EditorColors.BorderHairline,
                                CircleShape
                            )
                            .clickable(enabled = !isTracking) { onApplyAutoFrameSuggestion(sug) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("suggestion_chip_${sug.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(
                                    if (sug.isFace) EditorColors.TrackGreen else EditorColors.Amber,
                                    CircleShape
                                )
                        )
                        Text(
                            text = sug.title,
                            style = EditorMonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
                            color = if (isApplied) EditorColors.TrackGreen else EditorColors.TextPrimary
                        )
                    }
                }
            }
        }

        // Row 3: Direction Pill + Primary Start/Stop Tracking CTA
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .height(38.dp)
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

            if (isTracking) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(EditorColors.AlertRedBg)
                        .border(1.dp, EditorColors.ConfidenceLow.copy(alpha = 0.85f), CircleShape)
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
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(
                            color = if (canTrack) EditorColors.TrackGreen else EditorColors.SurfaceElevated,
                            shape = CircleShape
                        )
                        .border(
                            1.dp,
                            if (canTrack) EditorColors.TrackGreen else EditorColors.BorderHairline,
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
                            tint = if (canTrack) Color(0xFF071A0E) else EditorColors.TextMuted,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "START TRACKING",
                            style = EditorMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            color = if (canTrack) Color(0xFF071A0E) else EditorColors.TextMuted
                        )
                    }
                }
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
        selected -> EditorColors.TrackGreen
        else -> EditorColors.TextSecondary
    }
    Column(
        modifier = Modifier
            .width(36.dp)
            .height(34.dp)
            .clip(CircleShape)
            .background(if (selected && enabled) EditorColors.TrackGreenTint else Color.Transparent)
            .then(
                if (selected && enabled) Modifier.border(1.dp, EditorColors.TrackGreen.copy(alpha = 0.55f), CircleShape) else Modifier
            )
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(12.dp))
        Text(label, style = EditorMonoStyle.copy(fontSize = 7.sp), color = fg)
    }
}

@Composable
private fun ActionIconButton(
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
            .size(34.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else EditorColors.TextMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}
