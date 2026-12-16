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
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CropPortrait
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.HapticCue
import com.example.TrackerViewModel
import com.example.models.FramingAspect
import com.example.models.InspectorTab
import com.example.models.TrackingMode
import com.example.models.TrackingStatus
import com.example.ui.components.InspectorContentPanel
import com.example.ui.components.InspectorTabBar
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.components.TimelineBar
import com.example.ui.components.TransportBar
import com.example.ui.components.VideoViewer
import com.example.ui.theme.AppleGlassBrushes
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.EditorTypography
import com.example.ui.theme.appleGlassPill
import com.example.ui.theme.appleGlassSurface

@Composable
fun MainScreen(viewModel: TrackerViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    var pendingImageLayerId by remember { mutableStateOf<String?>(null) }
    var landscapeInspectorOpen by remember { mutableStateOf(true) }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.loadVideoUri(uri)
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        val layerId = pendingImageLayerId
        if (uri != null && layerId != null) {
            viewModel.attachImageToLayer(layerId, uri)
        }
        pendingImageLayerId = null
    }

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

    BackHandler(enabled = state.showSettingsSheet || state.isInspectorExpanded) {
        if (state.showSettingsSheet) {
            viewModel.setShowSettingsSheet(false)
        } else if (state.isInspectorExpanded) {
            viewModel.setInspectorExpanded(false)
        }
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

    fun copyConfigToClipboard() {
        val text = viewModel.buildShareableConfigText()
        clipboard.setText(AnnotatedString(text))
        viewModel.showBanner("Project config copied to clipboard")
    }

    fun shareConfigText() {
        val text = viewModel.buildShareableConfigText()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "TrackLab Project Config")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Share TrackLab Config"))
    }

    val activeTracker = state.trackers.firstOrNull { it.id == state.selectedTrackerId } ?: state.trackers.firstOrNull()
    val isTracking = state.trackingStatus is TrackingStatus.Running

    // Zero-overdraw solid dark canvas backdrop
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(EditorColors.BgCanvas)
    ) {
        val isLandscape = maxWidth >= 600.dp && maxWidth > maxHeight

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TopEditorHeader(
                        selectedAspect = state.framing.aspect,
                        hasClip = state.metadata != null,
                        isZoomed = state.zoomScale > 1.02f,
                        onSelectAspect = viewModel::setFramingAspect,
                        onResetZoom = viewModel::resetZoomPan,
                        onImportClick = ::launchVideoImport,
                        onExportShortcut = {
                            viewModel.setInspectorExpanded(true)
                            if (state.selectedTab != InspectorTab.EXPORT) {
                                viewModel.selectTab(InspectorTab.EXPORT)
                            }
                        },
                        onSettingsClick = { viewModel.setShowSettingsSheet(true) },
                        extraTrailing = {
                            Box(
                                modifier = Modifier
                                    .appleGlassPill(shape = CircleShape)
                                    .clickable { landscapeInspectorOpen = !landscapeInspectorOpen }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = if (landscapeInspectorOpen) Icons.Outlined.ChevronRight else Icons.Outlined.ChevronLeft,
                                    contentDescription = "Toggle Inspector Panel",
                                    tint = EditorColors.TrackGreen,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                    ) {
                        VideoViewer(
                            metadata = state.metadata,
                            currentFrameBitmap = state.currentFrameBitmap,
                            currentFrame = state.currentFrame,
                            trackers = state.trackers,
                            selectedTrackerId = state.selectedTrackerId,
                            layers = state.layers,
                            settings = state.settings,
                            framing = state.framing,
                            autoFrameSuggestions = state.autoFrameSuggestions,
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
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(8.dp)
                        )
                    }

                    TransportBar(
                        metadata = state.metadata,
                        currentFrame = state.currentFrame,
                        isPlaying = state.isPlaying,
                        isTracking = isTracking,
                        hasActiveTracker = activeTracker != null,
                        selectedDirection = state.selectedTrackDirection,
                        previewStabilized = state.settings.previewStabilized,
                        framing = state.framing,
                        autoFrameSuggestions = state.autoFrameSuggestions,
                        canUndo = state.canUndo,
                        canRedo = state.canRedo,
                        onSelectDirection = viewModel::setTrackDirection,
                        onAutoDetectSubject = viewModel::autoDetectSubject,
                        onTogglePreviewStabilized = viewModel::togglePreviewStabilized,
                        onApplyAutoFrameSuggestion = viewModel::applyAutoFrameSuggestion,
                        onScanSuggestions = viewModel::scanAutoFrameSuggestions,
                        onUndo = viewModel::undo,
                        onRedo = viewModel::redo,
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
                        filmstripThumbnails = state.filmstripThumbnails,
                        onSeekFrame = { viewModel.seekToFrame(it, emitHaptic = true) },
                        onSetInFrame = viewModel::setInFrame,
                        onSetOutFrame = viewModel::setOutFrame,
                        onResetTrim = viewModel::resetTrimRange
                    )
                }

                AnimatedVisibility(
                    visible = landscapeInspectorOpen,
                    enter = slideInHorizontally(initialOffsetX = { it }),
                    exit = slideOutHorizontally(targetOffsetX = { it })
                ) {
                    Column(
                        modifier = Modifier
                            .width(326.dp)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        InspectorTabBar(
                            selectedTab = state.selectedTab,
                            isExpanded = true,
                            isCameraTrackActive = (activeTracker?.keyframes?.size ?: 0) > 1,
                            isAutoFrameActive = state.framing.autoFrameFollow || state.framing.aspect != FramingAspect.ORIGINAL,
                            isStabilizeActive = activeTracker?.mode == TrackingMode.STABILIZE,
                            onSelectTab = { tab ->
                                viewModel.setInspectorExpanded(true)
                                if (state.selectedTab != tab) viewModel.selectTab(tab)
                            }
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
                            framing = state.framing,
                            settings = state.settings,
                            autoFrameSuggestions = state.autoFrameSuggestions,
                            exportStatus = state.exportStatus,
                            onAddTracker = viewModel::addTracker,
                            onAutoDetectSubject = viewModel::autoDetectSubject,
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
                            onToggleStabilizeQuick = viewModel::toggleStabilizeQuick,
                            onSetFramingAspect = viewModel::setFramingAspect,
                            onUpdateFraming = viewModel::updateFraming,
                            onResetFraming = viewModel::resetFraming,
                            onApplyAutoFrameSuggestion = viewModel::applyAutoFrameSuggestion,
                            onScanSuggestions = viewModel::scanAutoFrameSuggestions,
                            onExportVideo = viewModel::exportRenderedVideo,
                            onCancelExport = viewModel::cancelExport,
                            onExportJson = viewModel::exportTrackingJson,
                            onExportCsv = viewModel::exportTrackingCsv,
                            onShareLastExport = ::shareFile,
                            onCopyConfig = ::copyConfigToClipboard,
                            onShareConfig = ::shareConfigText,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        } else {
            // PORTRAIT TRACKIT-STYLE MOBILE LAYOUT
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TopEditorHeader(
                    selectedAspect = state.framing.aspect,
                    hasClip = state.metadata != null,
                    isZoomed = state.zoomScale > 1.02f,
                    onSelectAspect = viewModel::setFramingAspect,
                    onResetZoom = viewModel::resetZoomPan,
                    onImportClick = ::launchVideoImport,
                    onExportShortcut = {
                        viewModel.setInspectorExpanded(true)
                        if (state.selectedTab != InspectorTab.EXPORT) {
                            viewModel.selectTab(InspectorTab.EXPORT)
                        }
                    },
                    onSettingsClick = { viewModel.setShowSettingsSheet(true) }
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                ) {
                    VideoViewer(
                        metadata = state.metadata,
                        currentFrameBitmap = state.currentFrameBitmap,
                        currentFrame = state.currentFrame,
                        trackers = state.trackers,
                        selectedTrackerId = state.selectedTrackerId,
                        layers = state.layers,
                        settings = state.settings,
                        framing = state.framing,
                        autoFrameSuggestions = state.autoFrameSuggestions,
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
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(8.dp)
                    )
                }

                TransportBar(
                    metadata = state.metadata,
                    currentFrame = state.currentFrame,
                    isPlaying = state.isPlaying,
                    isTracking = isTracking,
                    hasActiveTracker = activeTracker != null,
                    selectedDirection = state.selectedTrackDirection,
                    previewStabilized = state.settings.previewStabilized,
                    framing = state.framing,
                    autoFrameSuggestions = state.autoFrameSuggestions,
                    canUndo = state.canUndo,
                    canRedo = state.canRedo,
                    onSelectDirection = viewModel::setTrackDirection,
                    onAutoDetectSubject = viewModel::autoDetectSubject,
                    onTogglePreviewStabilized = viewModel::togglePreviewStabilized,
                    onApplyAutoFrameSuggestion = viewModel::applyAutoFrameSuggestion,
                    onScanSuggestions = viewModel::scanAutoFrameSuggestions,
                    onUndo = viewModel::undo,
                    onRedo = viewModel::redo,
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
                    filmstripThumbnails = state.filmstripThumbnails,
                    onSeekFrame = { viewModel.seekToFrame(it, emitHaptic = true) },
                    onSetInFrame = viewModel::setInFrame,
                    onSetOutFrame = viewModel::setOutFrame,
                    onResetTrim = viewModel::resetTrimRange
                )

                AnimatedVisibility(
                    visible = state.isInspectorExpanded,
                    enter = expandVertically(
                        animationSpec = tween(140),
                        expandFrom = Alignment.Bottom
                    ),
                    exit = shrinkVertically(
                        animationSpec = tween(120),
                        shrinkTowards = Alignment.Bottom
                    )
                ) {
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
                        framing = state.framing,
                        settings = state.settings,
                        autoFrameSuggestions = state.autoFrameSuggestions,
                        exportStatus = state.exportStatus,
                        onCollapsePanel = { viewModel.setInspectorExpanded(false) },
                        onAddTracker = viewModel::addTracker,
                        onAutoDetectSubject = viewModel::autoDetectSubject,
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
                        onToggleStabilizeQuick = viewModel::toggleStabilizeQuick,
                        onSetFramingAspect = viewModel::setFramingAspect,
                        onUpdateFraming = viewModel::updateFraming,
                        onResetFraming = viewModel::resetFraming,
                        onApplyAutoFrameSuggestion = viewModel::applyAutoFrameSuggestion,
                        onScanSuggestions = viewModel::scanAutoFrameSuggestions,
                        onExportVideo = viewModel::exportRenderedVideo,
                        onCancelExport = viewModel::cancelExport,
                        onExportJson = viewModel::exportTrackingJson,
                        onExportCsv = viewModel::exportTrackingCsv,
                        onShareLastExport = ::shareFile,
                        onCopyConfig = ::copyConfigToClipboard,
                        onShareConfig = ::shareConfigText,
                        modifier = Modifier.heightIn(max = 240.dp)
                    )
                }

                InspectorTabBar(
                    selectedTab = state.selectedTab,
                    isExpanded = state.isInspectorExpanded,
                    isCameraTrackActive = (activeTracker?.keyframes?.size ?: 0) > 1,
                    isAutoFrameActive = state.framing.autoFrameFollow || state.framing.aspect != FramingAspect.ORIGINAL,
                    isStabilizeActive = activeTracker?.mode == TrackingMode.STABILIZE,
                    onCollapseClick = { viewModel.setInspectorExpanded(false) },
                    onSelectTab = viewModel::selectTab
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
    selectedAspect: FramingAspect,
    hasClip: Boolean,
    isZoomed: Boolean,
    onSelectAspect: (FramingAspect) -> Unit,
    onResetZoom: () -> Unit,
    onImportClick: () -> Unit,
    onExportShortcut: () -> Unit,
    onSettingsClick: () -> Unit,
    extraTrailing: (@Composable () -> Unit)? = null
) {
    var aspectMenuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .appleGlassSurface(shape = CircleShape)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Left: Import / Switch Clip button
        Row(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .appleGlassPill(shape = CircleShape)
                .clickable(onClick = onImportClick)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("header_import_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.UploadFile,
                contentDescription = "Import Clip",
                tint = EditorColors.TextPrimary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "CLIP",
                style = EditorMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = EditorColors.TextPrimary
            )
        }

        // Center: Trackit-style Aspect Ratio Dropdown Pill ("[ ] Original v")
        Box {
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(if (selectedAspect != FramingAspect.ORIGINAL) EditorColors.TrackGreenTint else EditorColors.SurfaceElevated)
                    .border(
                        1.dp,
                        if (selectedAspect != FramingAspect.ORIGINAL) EditorColors.TrackGreen.copy(alpha = 0.65f) else EditorColors.BorderHairline,
                        CircleShape
                    )
                    .clickable(enabled = hasClip) { aspectMenuOpen = true }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("aspect_dropdown_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CropPortrait,
                    contentDescription = "Aspect Ratio",
                    tint = if (selectedAspect != FramingAspect.ORIGINAL) EditorColors.TrackGreen else EditorColors.TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = selectedAspect.shortLabel,
                    style = EditorTypography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = if (selectedAspect != FramingAspect.ORIGINAL) EditorColors.TrackGreen else EditorColors.TextPrimary
                )
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = "Choose Aspect Ratio",
                    tint = EditorColors.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }

            DropdownMenu(
                expanded = aspectMenuOpen,
                onDismissRequest = { aspectMenuOpen = false },
                containerColor = EditorColors.SurfaceElevated
            ) {
                FramingAspect.entries.forEach { aspect ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = aspect.label,
                                style = EditorTypography.bodyMedium,
                                color = if (aspect == selectedAspect) EditorColors.TrackGreen else EditorColors.TextPrimary
                            )
                        },
                        onClick = {
                            aspectMenuOpen = false
                            onSelectAspect(aspect)
                        }
                    )
                }
            }
        }

        // Right: Reset Zoom (if zoomed), Export Shortcut [↑], Settings
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isZoomed) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .appleGlassPill(shape = CircleShape, highlighted = true)
                        .clickable(onClick = onResetZoom)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .testTag("reset_zoom_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ZoomOutMap,
                        contentDescription = "Reset Zoom",
                        tint = EditorColors.TrackGreen,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .appleGlassPill(shape = CircleShape)
                    .clickable(enabled = hasClip, onClick = onExportShortcut)
                    .padding(horizontal = 9.dp, vertical = 6.dp)
                    .testTag("header_export_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.FileUpload,
                    contentDescription = "Export Video",
                    tint = if (hasClip) EditorColors.TextPrimary else EditorColors.TextMuted,
                    modifier = Modifier.size(16.dp)
                )
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .appleGlassPill(shape = CircleShape)
                    .clickable(onClick = onSettingsClick)
                    .padding(horizontal = 9.dp, vertical = 6.dp)
                    .testTag("settings_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "Engine Settings",
                    tint = EditorColors.TextPrimary,
                    modifier = Modifier.size(16.dp)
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
                .appleGlassSurface(shape = RoundedCornerShape(22.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                    .appleGlassSurface(shape = RoundedCornerShape(22.dp), borderBrush = AppleGlassBrushes.amberRim)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            .clip(CircleShape)
                            .border(1.dp, EditorColors.ConfidenceLow, CircleShape)
                            .clickable(onClick = onCancelTracking)
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                            .testTag("tracking_cancel_banner")
                    )
                }
                LinearProgressIndicator(
                    progress = { (p.processedCount.toFloat() / p.totalToProcess.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    color = EditorColors.Amber,
                    trackColor = EditorColors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                )
            }
        }

        is TrackingStatus.PausedLowConfidence -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .appleGlassSurface(shape = RoundedCornerShape(22.dp))
                    .border(1.dp, EditorColors.ConfidenceLow, RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "RESUME",
                        style = EditorMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = EditorColors.AmberTextOn,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(EditorColors.Amber, CircleShape)
                            .clickable(onClick = onResumeTracking)
                            .padding(horizontal = 11.dp, vertical = 6.dp)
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
                    .clip(RoundedCornerShape(22.dp))
                    .background(EditorColors.AlertRedBg)
                    .border(1.dp, EditorColors.ConfidenceLow, RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
                        .appleGlassPill(shape = CircleShape)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(statusBannerMessage, style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextPrimary, modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = EditorColors.TextSecondary, modifier = Modifier.size(15.dp).clickable(onClick = onDismiss))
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
