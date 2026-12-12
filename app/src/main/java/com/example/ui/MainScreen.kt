package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.HapticCue
import com.example.TrackerViewModel
import com.example.models.TrackingStatus
import com.example.ui.components.InspectorContentPanel
import com.example.ui.components.InspectorTabBar
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.components.TimelineBar
import com.example.ui.components.TransportBar
import com.example.ui.components.VideoViewer
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.EditorTypography

@Composable
fun MainScreen(viewModel: TrackerViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var pendingImageLayerId by remember { mutableStateOf<String?>(null) }
    var landscapeInspectorOpen by remember { mutableStateOf(true) }

    // Zero-permission Android Photo Picker for Video import
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.loadVideoUri(uri)
        }
    }

    // Zero-permission Android Photo Picker for Image overlay import
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        val layerId = pendingImageLayerId
        if (uri != null && layerId != null) {
            viewModel.attachImageToLayer(layerId, uri)
        }
        pendingImageLayerId = null
    }

    // Haptic feedback collector
    LaunchedEffect(Unit) {
        viewModel.haptics.collect { cue ->
            when (cue) {
                HapticCue.FRAME_STEP -> haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                HapticCue.MARKER_SET -> haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                HapticCue.TRACKING_DONE -> performPulseVibration(context, doublePulse = false)
                HapticCue.LOW_CONFIDENCE -> performPulseVibration(context, doublePulse = true)
            }
        }
    }

    // Handle back button when Settings bottom sheet is open
    BackHandler(enabled = state.showSettingsSheet) {
        viewModel.setShowSettingsSheet(false)
    }

    fun launchVideoImport() {
        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }

    fun shareFile(uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Export"))
    }

    val activeTracker = state.trackers.firstOrNull { it.id == state.selectedTrackerId } ?: state.trackers.firstOrNull()
    val isTracking = state.trackingStatus is TrackingStatus.Running

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(EditorColors.BgPrimary)
    ) {
        val isLandscape = maxWidth >= 600.dp && maxWidth > maxHeight

        if (isLandscape) {
            // LANDSCAPE PRO LAYOUT: Large Viewer + Bottom Transport/Timeline on left, Slide-in Side Panel on right
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    TopEditorHeader(
                        clipName = state.metadata?.displayName,
                        resolutionInfo = state.metadata?.let { "${it.width}x${it.height} · ${it.fps.toInt()}fps" },
                        isZoomed = state.zoomScale > 1.02f,
                        onResetZoom = viewModel::resetZoomPan,
                        onImportClick = ::launchVideoImport,
                        onSettingsClick = { viewModel.setShowSettingsSheet(true) },
                        extraTrailing = {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(EditorColors.SurfaceElevated)
                                    .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                                    .clickable { landscapeInspectorOpen = !landscapeInspectorOpen }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = if (landscapeInspectorOpen) Icons.Outlined.ChevronRight else Icons.Outlined.ChevronLeft,
                                    contentDescription = "Toggle Inspector Panel",
                                    tint = EditorColors.Amber,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    )

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        VideoViewer(
                            metadata = state.metadata,
                            currentFrameBitmap = state.currentFrameBitmap,
                            currentFrame = state.currentFrame,
                            trackers = state.trackers,
                            selectedTrackerId = state.selectedTrackerId,
                            layers = state.layers,
                            settings = state.settings,
                            zoomScale = state.zoomScale,
                            panOffset = state.panOffset,
                            onZoomPanChange = viewModel::updateZoomPan,
                            onSelectTracker = viewModel::selectTracker,
                            onDragTrackerCenter = viewModel::dragTrackerCenter,
                            onDragPlanarCorner = viewModel::dragPlanarCorner,
                            onResizeTrackerBoxes = viewModel::resizeTrackerBoxes,
                            onImportClipClick = ::launchVideoImport,
                            onGenerateCalibrationClick = viewModel::generateAndLoadCalibrationClip
                        )
                        TrackingOverlayBanner(
                            trackingStatus = state.trackingStatus,
                            statusBannerMessage = state.statusBannerMessage,
                            isLoadingClip = state.isLoadingClip,
                            onCancelTracking = viewModel::cancelTracking,
                            onResumeTracking = viewModel::resumeAfterLowConfidence,
                            onDismiss = viewModel::dismissTrackingBanner,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }

                    TransportBar(
                        metadata = state.metadata,
                        currentFrame = state.currentFrame,
                        isPlaying = state.isPlaying,
                        isTracking = isTracking,
                        hasActiveTracker = activeTracker != null,
                        selectedDirection = state.selectedTrackDirection,
                        onSelectDirection = viewModel::setTrackDirection,
                        onJumpStart = viewModel::jumpToStart,
                        onStepBack = { viewModel.stepFrame(-1) },
                        onTogglePlay = viewModel::togglePlayback,
                        onStepForward = { viewModel.stepFrame(1) },
                        onJumpEnd = viewModel::jumpToEnd,
                        onStartTracking = { viewModel.startTracking(it) },
                        onStopTracking = viewModel::cancelTracking
                    )

                    TimelineBar(
                        metadata = state.metadata,
                        currentFrame = state.currentFrame,
                        inFrame = state.inFrame,
                        outFrame = state.outFrame,
                        activeTracker = activeTracker,
                        confidenceThreshold = state.settings.confidenceThreshold,
                        onSeekFrame = { viewModel.seekToFrame(it, emitHaptic = true) },
                        onSetInFrame = viewModel::setInFrame,
                        onSetOutFrame = viewModel::setOutFrame
                    )
                }

                AnimatedVisibility(
                    visible = landscapeInspectorOpen,
                    enter = slideInHorizontally(initialOffsetX = { it }),
                    exit = slideOutHorizontally(targetOffsetX = { it })
                ) {
                    Column(
                        modifier = Modifier
                            .width(310.dp)
                            .fillMaxHeight()
                            .background(EditorColors.BgPrimary)
                            .border(1.dp, EditorColors.BorderHairline)
                    ) {
                        InspectorTabBar(
                            selectedTab = state.selectedTab,
                            onSelectTab = viewModel::selectTab,
                            applyNavPadding = false
                        )
                        InspectorContentPanel(
                            selectedTab = state.selectedTab,
                            metadata = state.metadata,
                            currentFrame = state.currentFrame,
                            inFrame = state.inFrame,
                            outFrame = state.outFrame,
                            trackers = state.trackers,
                            selectedTrackerId = state.selectedTrackerId,
                            layers = state.layers,
                            selectedLayerId = state.selectedLayerId,
                            settings = state.settings,
                            exportStatus = state.exportStatus,
                            onAddTracker = viewModel::addTracker,
                            onSelectTracker = viewModel::selectTracker,
                            onDeleteTracker = viewModel::deleteTracker,
                            onToggleTrackerEnabled = viewModel::toggleTrackerEnabled,
                            onChangeTrackerMode = viewModel::changeTrackerMode,
                            onResizeTrackerBoxes = viewModel::resizeTrackerBoxes,
                            onClearTrackerPath = viewModel::clearTrackerPath,
                            onJumpNextRedFrame = viewModel::jumpToNextRedFrame,
                            onRecenterTracker = viewModel::recenterTracker,
                            onAddLayer = viewModel::addLayer,
                            onPickImageForLayer = { lid ->
                                pendingImageLayerId = lid
                                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onSelectLayer = viewModel::selectLayer,
                            onUpdateLayer = viewModel::updateLayer,
                            onDeleteLayer = viewModel::deleteLayer,
                            onChangeSmoothing = viewModel::changeSmoothing,
                            onTogglePreviewStabilized = viewModel::togglePreviewStabilized,
                            onExportVideo = viewModel::exportRenderedVideo,
                            onCancelExport = viewModel::cancelExport,
                            onExportJson = viewModel::exportTrackingJson,
                            onExportCsv = viewModel::exportTrackingCsv,
                            onShareLastExport = ::shareFile,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        } else {
            // PORTRAIT PRO LAYOUT: Header -> Viewer -> Transport -> Timeline -> Inspector -> Bottom Tab Bar
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                TopEditorHeader(
                    clipName = state.metadata?.displayName,
                    resolutionInfo = state.metadata?.let { "${it.width}x${it.height} · ${it.fps.toInt()}fps" },
                    isZoomed = state.zoomScale > 1.02f,
                    onResetZoom = viewModel::resetZoomPan,
                    onImportClick = ::launchVideoImport,
                    onSettingsClick = { viewModel.setShowSettingsSheet(true) }
                )

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    VideoViewer(
                        metadata = state.metadata,
                        currentFrameBitmap = state.currentFrameBitmap,
                        currentFrame = state.currentFrame,
                        trackers = state.trackers,
                        selectedTrackerId = state.selectedTrackerId,
                        layers = state.layers,
                        settings = state.settings,
                        zoomScale = state.zoomScale,
                        panOffset = state.panOffset,
                        onZoomPanChange = viewModel::updateZoomPan,
                        onSelectTracker = viewModel::selectTracker,
                        onDragTrackerCenter = viewModel::dragTrackerCenter,
                        onDragPlanarCorner = viewModel::dragPlanarCorner,
                        onResizeTrackerBoxes = viewModel::resizeTrackerBoxes,
                        onImportClipClick = ::launchVideoImport,
                        onGenerateCalibrationClick = viewModel::generateAndLoadCalibrationClip
                    )
                    TrackingOverlayBanner(
                        trackingStatus = state.trackingStatus,
                        statusBannerMessage = state.statusBannerMessage,
                        isLoadingClip = state.isLoadingClip,
                        onCancelTracking = viewModel::cancelTracking,
                        onResumeTracking = viewModel::resumeAfterLowConfidence,
                        onDismiss = viewModel::dismissTrackingBanner,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }

                TransportBar(
                    metadata = state.metadata,
                    currentFrame = state.currentFrame,
                    isPlaying = state.isPlaying,
                    isTracking = isTracking,
                    hasActiveTracker = activeTracker != null,
                    selectedDirection = state.selectedTrackDirection,
                    onSelectDirection = viewModel::setTrackDirection,
                    onJumpStart = viewModel::jumpToStart,
                    onStepBack = { viewModel.stepFrame(-1) },
                    onTogglePlay = viewModel::togglePlayback,
                    onStepForward = { viewModel.stepFrame(1) },
                    onJumpEnd = viewModel::jumpToEnd,
                    onStartTracking = { viewModel.startTracking(it) },
                    onStopTracking = viewModel::cancelTracking
                )

                TimelineBar(
                    metadata = state.metadata,
                    currentFrame = state.currentFrame,
                    inFrame = state.inFrame,
                    outFrame = state.outFrame,
                    activeTracker = activeTracker,
                    confidenceThreshold = state.settings.confidenceThreshold,
                    onSeekFrame = { viewModel.seekToFrame(it, emitHaptic = true) },
                    onSetInFrame = viewModel::setInFrame,
                    onSetOutFrame = viewModel::setOutFrame
                )

                InspectorContentPanel(
                    selectedTab = state.selectedTab,
                    metadata = state.metadata,
                    currentFrame = state.currentFrame,
                    inFrame = state.inFrame,
                    outFrame = state.outFrame,
                    trackers = state.trackers,
                    selectedTrackerId = state.selectedTrackerId,
                    layers = state.layers,
                    selectedLayerId = state.selectedLayerId,
                    settings = state.settings,
                    exportStatus = state.exportStatus,
                    onAddTracker = viewModel::addTracker,
                    onSelectTracker = viewModel::selectTracker,
                    onDeleteTracker = viewModel::deleteTracker,
                    onToggleTrackerEnabled = viewModel::toggleTrackerEnabled,
                    onChangeTrackerMode = viewModel::changeTrackerMode,
                    onResizeTrackerBoxes = viewModel::resizeTrackerBoxes,
                    onClearTrackerPath = viewModel::clearTrackerPath,
                    onJumpNextRedFrame = viewModel::jumpToNextRedFrame,
                    onRecenterTracker = viewModel::recenterTracker,
                    onAddLayer = viewModel::addLayer,
                    onPickImageForLayer = { lid ->
                        pendingImageLayerId = lid
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onSelectLayer = viewModel::selectLayer,
                    onUpdateLayer = viewModel::updateLayer,
                    onDeleteLayer = viewModel::deleteLayer,
                    onChangeSmoothing = viewModel::changeSmoothing,
                    onTogglePreviewStabilized = viewModel::togglePreviewStabilized,
                    onExportVideo = viewModel::exportRenderedVideo,
                    onCancelExport = viewModel::cancelExport,
                    onExportJson = viewModel::exportTrackingJson,
                    onExportCsv = viewModel::exportTrackingCsv,
                    onShareLastExport = ::shareFile,
                    modifier = Modifier.height(185.dp)
                )

                InspectorTabBar(
                    selectedTab = state.selectedTab,
                    onSelectTab = viewModel::selectTab,
                    applyNavPadding = true
                )
            }
        }

        if (state.showSettingsSheet) {
            SettingsBottomSheet(
                settings = state.settings,
                onUpdateSettings = viewModel::updateSettings,
                onDismiss = { viewModel.setShowSettingsSheet(false) }
            )
        }
    }
}

@Composable
private fun TopEditorHeader(
    clipName: String?,
    resolutionInfo: String?,
    isZoomed: Boolean,
    onResetZoom: () -> Unit,
    onImportClick: () -> Unit,
    onSettingsClick: () -> Unit,
    extraTrailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(EditorColors.SurfacePanel)
            .border(1.dp, EditorColors.BorderHairline)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = "TRACKLAB",
                style = EditorMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = EditorColors.Amber
            )
            if (clipName != null) {
                Text(
                    text = clipName,
                    style = EditorTypography.bodySmall,
                    color = EditorColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (resolutionInfo != null) {
                    Text(
                        text = resolutionInfo,
                        style = EditorMonoStyle.copy(fontSize = 9.5.sp),
                        color = EditorColors.TextSecondary,
                        modifier = Modifier
                            .background(EditorColors.SurfaceElevated, RoundedCornerShape(2.dp))
                            .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isZoomed) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(EditorColors.SurfaceElevated)
                        .border(1.dp, EditorColors.Amber, RoundedCornerShape(2.dp))
                        .clickable(onClick = onResetZoom)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("reset_zoom_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ZoomOutMap,
                        contentDescription = "Reset Zoom",
                        tint = EditorColors.Amber,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(EditorColors.SurfaceElevated)
                    .border(1.dp, EditorColors.BorderStrong, RoundedCornerShape(2.dp))
                    .clickable(onClick = onImportClick)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
                    .testTag("header_import_button")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.UploadFile,
                        contentDescription = "Import Clip",
                        tint = EditorColors.TextPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("CLIP", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextPrimary)
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(EditorColors.SurfaceElevated)
                    .border(1.dp, EditorColors.BorderStrong, RoundedCornerShape(2.dp))
                    .clickable(onClick = onSettingsClick)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .testTag("settings_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "Engine Settings",
                    tint = EditorColors.TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
            }

            extraTrailing?.invoke()
        }
    }
}

@Composable
private fun TrackingOverlayBanner(
    trackingStatus: TrackingStatus,
    statusBannerMessage: String?,
    isLoadingClip: Boolean,
    onCancelTracking: () -> Unit,
    onResumeTracking: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isLoadingClip) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .background(EditorColors.SurfacePanel.copy(alpha = 0.94f))
                .border(1.dp, EditorColors.BorderHairline)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = EditorColors.Amber)
            Text(statusBannerMessage ?: "Decoding video...", style = EditorMonoStyle, color = EditorColors.TextPrimary)
        }
        return
    }

    when (trackingStatus) {
        is TrackingStatus.Running -> {
            val p = trackingStatus.progress
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .background(EditorColors.BgCanvas.copy(alpha = 0.94f))
                    .border(1.dp, EditorColors.Amber)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = String.format(
                            "TRACKING %s · F %d/%d · %.1f fps",
                            p.activeTrackerName,
                            p.processedCount,
                            p.totalToProcess,
                            p.fps
                        ),
                        style = EditorMonoStyle.copy(fontSize = 10.5.sp),
                        color = EditorColors.Amber
                    )
                    Text(
                        text = "CANCEL",
                        style = EditorMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = EditorColors.ConfidenceLow,
                        modifier = Modifier
                            .border(1.dp, EditorColors.ConfidenceLow, RoundedCornerShape(2.dp))
                            .clickable(onClick = onCancelTracking)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("tracking_cancel_banner")
                    )
                }
                LinearProgressIndicator(
                    progress = { (p.processedCount.toFloat() / p.totalToProcess.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    color = EditorColors.Amber,
                    trackColor = EditorColors.SurfaceElevated,
                    modifier = Modifier.fillMaxWidth().height(3.dp)
                )
            }
        }

        is TrackingStatus.PausedLowConfidence -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .background(EditorColors.BgCanvas.copy(alpha = 0.96f))
                    .border(1.dp, EditorColors.ConfidenceLow)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = trackingStatus.reason.uppercase(),
                        style = EditorMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = EditorColors.ConfidenceLow
                    )
                    Text(
                        text = "Drag target reticle to correct, then tap RESUME.",
                        style = EditorTypography.bodySmall,
                        color = EditorColors.TextSecondary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "RESUME",
                        style = EditorMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = EditorColors.AmberTextOn,
                        modifier = Modifier
                            .background(EditorColors.Amber, RoundedCornerShape(2.dp))
                            .clickable(onClick = onResumeTracking)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .testTag("resume_tracking_button")
                    )
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss warning",
                        tint = EditorColors.TextSecondary,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable(onClick = onDismiss)
                    )
                }
            }
        }

        is TrackingStatus.Error -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .background(EditorColors.AlertRedBg)
                    .border(1.dp, EditorColors.ConfidenceLow)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(trackingStatus.message, style = EditorMonoStyle, color = EditorColors.ConfidenceLow, modifier = Modifier.weight(1f))
                Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = EditorColors.ConfidenceLow, modifier = Modifier.size(16.dp).clickable(onClick = onDismiss))
            }
        }

        else -> {
            if (statusBannerMessage != null) {
                Row(
                    modifier = modifier
                        .fillMaxWidth()
                        .background(EditorColors.SurfacePanel.copy(alpha = 0.92f))
                        .border(1.dp, EditorColors.BorderHairline)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(statusBannerMessage, style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary, modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = EditorColors.TextMuted, modifier = Modifier.size(15.dp).clickable(onClick = onDismiss))
                }
            }
        }
    }
}

private fun performPulseVibration(context: Context, doublePulse: Boolean) {
    runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (doublePulse) {
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 35, 55, 55), -1))
            } else {
                vibrator.vibrate(VibrationEffect.createOneShot(28, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(if (doublePulse) 90L else 30L)
        }
    }
}
