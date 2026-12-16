package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.export.VideoExporter
import com.example.models.AttachedLayer
import com.example.models.AutoFrameSuggestion
import com.example.models.EngineSettings
import com.example.models.ExportStatus
import com.example.models.FramingAspect
import com.example.models.FramingSettings
import com.example.models.InspectorTab
import com.example.models.LayerType
import com.example.models.SmoothingMethod
import com.example.models.TrackerInstance
import com.example.models.TrackingMode
import com.example.models.VideoMetadata
import com.example.ui.theme.AppleGlassBrushes
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.EditorTypography
import com.example.ui.theme.appleGlassPill
import com.example.ui.theme.appleGlassSurface
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun InspectorTabBar(
    selectedTab: InspectorTab,
    isExpanded: Boolean,
    isCameraTrackActive: Boolean = false,
    isAutoFrameActive: Boolean = false,
    isStabilizeActive: Boolean = false,
    onCollapseClick: (() -> Unit)? = null,
    onSelectTab: (InspectorTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .appleGlassSurface(shape = RoundedCornerShape(22.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isExpanded && onCollapseClick != null) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(EditorColors.SurfaceElevated)
                    .border(1.dp, EditorColors.BorderHairline, CircleShape)
                    .clickable(onClick = onCollapseClick)
                    .testTag("dock_collapse_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChevronLeft,
                    contentDescription = "Collapse Tool Drawer",
                    tint = EditorColors.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        InspectorTab.entries.forEach { tab ->
            val selected = isExpanded && tab == selectedTab
            val featureEngaged = when (tab) {
                InspectorTab.TRACKER -> isCameraTrackActive
                InspectorTab.FRAMING -> isAutoFrameActive
                InspectorTab.SMOOTH -> isStabilizeActive
                else -> false
            }
            val icon = when (tab) {
                InspectorTab.TRACKER -> Icons.Outlined.CenterFocusWeak
                InspectorTab.FRAMING -> Icons.Outlined.CropFree
                InspectorTab.SMOOTH -> Icons.Outlined.Vibration
                InspectorTab.LAYERS -> Icons.Outlined.Layers
                InspectorTab.EXPORT -> Icons.Outlined.FileDownload
            }
            val shortLabel = when (tab) {
                InspectorTab.TRACKER -> "Track"
                InspectorTab.FRAMING -> "Auto-Frame"
                InspectorTab.SMOOTH -> "Stabilize"
                InspectorTab.LAYERS -> "Effects"
                InspectorTab.EXPORT -> "Export"
            }
            val tint = when {
                selected || featureEngaged -> EditorColors.TrackGreen
                else -> EditorColors.TextSecondary
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        when {
                            selected -> EditorColors.TrackGreenTint
                            else -> Color.Transparent
                        }
                    )
                    .then(
                        if (selected) {
                            Modifier.border(1.dp, EditorColors.TrackGreen.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                        } else Modifier
                    )
                    .clickable { onSelectTab(tab) }
                    .testTag("tab_${tab.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = tab.label,
                    tint = tint,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = shortLabel,
                    style = EditorTypography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = if (selected || featureEngaged) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun InspectorContentPanel(
    selectedTab: InspectorTab,
    metadata: VideoMetadata?,
    currentFrame: Int,
    inFrame: Int,
    outFrame: Int,
    trackers: List<TrackerInstance>,
    selectedTrackerId: String?,
    layers: List<AttachedLayer>,
    selectedLayerId: String?,
    framing: FramingSettings,
    settings: EngineSettings,
    autoFrameSuggestions: List<AutoFrameSuggestion>,
    exportStatus: ExportStatus,
    onCollapsePanel: (() -> Unit)? = null,
    onAddTracker: () -> Unit,
    onAutoDetectSubject: () -> Unit,
    onSelectTracker: (String) -> Unit,
    onDeleteTracker: (String) -> Unit,
    onToggleTrackerEnabled: (String) -> Unit,
    onChangeTrackerMode: (String, TrackingMode) -> Unit,
    onResizeTrackerBoxes: (String, Float, Float) -> Unit,
    onClearTrackerPath: (String) -> Unit,
    onJumpNextRedFrame: (String) -> Unit,
    onRecenterTracker: (String) -> Unit,
    onAddLayer: (LayerType) -> Unit,
    onPickImageForLayer: (String) -> Unit,
    onSelectLayer: (String) -> Unit,
    onUpdateLayer: (AttachedLayer) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onChangeSmoothing: (String, SmoothingMethod, Float) -> Unit,
    onTogglePreviewStabilized: (Boolean) -> Unit,
    onToggleStabilizeQuick: () -> Unit,
    onSetFramingAspect: (FramingAspect) -> Unit,
    onUpdateFraming: ((FramingSettings) -> FramingSettings) -> Unit,
    onResetFraming: () -> Unit,
    onApplyAutoFrameSuggestion: (AutoFrameSuggestion) -> Unit,
    onScanSuggestions: () -> Unit,
    onExportVideo: () -> Unit,
    onCancelExport: () -> Unit,
    onExportJson: () -> Unit,
    onExportCsv: () -> Unit,
    onShareLastExport: (android.net.Uri, String) -> Unit,
    onCopyConfig: () -> Unit,
    onShareConfig: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTracker = trackers.firstOrNull { it.id == selectedTrackerId } ?: trackers.firstOrNull()
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .appleGlassSurface(shape = RoundedCornerShape(22.dp))
    ) {
        if (onCollapsePanel != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onCollapsePanel)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .testTag("collapse_inspector_bar"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selectedTab.label.uppercase(),
                    style = EditorMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = EditorColors.TrackGreen
                )
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(EditorColors.BorderStrong)
                )
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = "Collapse Panel",
                    tint = EditorColors.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp, top = if (onCollapsePanel == null) 12.dp else 2.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            when (selectedTab) {
                InspectorTab.TRACKER -> TrackerTabContent(
                    metadata = metadata,
                    trackers = trackers,
                    activeTracker = activeTracker,
                    onAddTracker = onAddTracker,
                    onAutoDetectSubject = onAutoDetectSubject,
                    onSelectTracker = onSelectTracker,
                    onDeleteTracker = onDeleteTracker,
                    onToggleTrackerEnabled = onToggleTrackerEnabled,
                    onChangeTrackerMode = onChangeTrackerMode,
                    onResizeTrackerBoxes = onResizeTrackerBoxes,
                    onClearTrackerPath = onClearTrackerPath,
                    onJumpNextRedFrame = onJumpNextRedFrame,
                    onRecenterTracker = onRecenterTracker
                )

                InspectorTab.FRAMING -> AutoFrameTabContent(
                    metadata = metadata,
                    activeTracker = activeTracker,
                    framing = framing,
                    autoFrameSuggestions = autoFrameSuggestions,
                    onSetFramingAspect = onSetFramingAspect,
                    onUpdateFraming = onUpdateFraming,
                    onResetFraming = onResetFraming,
                    onApplyAutoFrameSuggestion = onApplyAutoFrameSuggestion,
                    onScanSuggestions = onScanSuggestions
                )

                InspectorTab.SMOOTH -> StabilizeAndSmoothTabContent(
                    metadata = metadata,
                    activeTracker = activeTracker,
                    framing = framing,
                    previewStabilized = settings.previewStabilized,
                    onChangeSmoothing = onChangeSmoothing,
                    onTogglePreviewStabilized = onTogglePreviewStabilized,
                    onToggleStabilizeQuick = onToggleStabilizeQuick,
                    onUpdateFraming = onUpdateFraming
                )

                InspectorTab.LAYERS -> LayersTabContent(
                    trackers = trackers,
                    activeTracker = activeTracker,
                    layers = layers,
                    selectedLayerId = selectedLayerId,
                    onAddLayer = onAddLayer,
                    onPickImageForLayer = onPickImageForLayer,
                    onSelectLayer = onSelectLayer,
                    onUpdateLayer = onUpdateLayer,
                    onDeleteLayer = onDeleteLayer
                )

                InspectorTab.EXPORT -> ExportTabContent(
                    metadata = metadata,
                    inFrame = inFrame,
                    outFrame = outFrame,
                    trackers = trackers,
                    layers = layers,
                    framing = framing,
                    exportStatus = exportStatus,
                    onExportVideo = onExportVideo,
                    onCancelExport = onCancelExport,
                    onExportJson = onExportJson,
                    onExportCsv = onExportCsv,
                    onShareLastExport = onShareLastExport,
                    onCopyConfig = onCopyConfig,
                    onShareConfig = onShareConfig
                )
            }
        }
    }
}

@Composable
private fun TrackerTabContent(
    metadata: VideoMetadata?,
    trackers: List<TrackerInstance>,
    activeTracker: TrackerInstance?,
    onAddTracker: () -> Unit,
    onAutoDetectSubject: () -> Unit,
    onSelectTracker: (String) -> Unit,
    onDeleteTracker: (String) -> Unit,
    onToggleTrackerEnabled: (String) -> Unit,
    onChangeTrackerMode: (String, TrackingMode) -> Unit,
    onResizeTrackerBoxes: (String, Float, Float) -> Unit,
    onClearTrackerPath: (String) -> Unit,
    onJumpNextRedFrame: (String) -> Unit,
    onRecenterTracker: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .appleGlassPill(shape = CircleShape, highlighted = true)
                .clickable(enabled = metadata != null, onClick = onAddTracker)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("add_tracker_button")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Add, contentDescription = "Add Tracker", tint = EditorColors.Amber, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
                Text("TRACKER", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.Amber)
            }
        }

        Box(
            modifier = Modifier
                .appleGlassPill(shape = CircleShape)
                .clickable(enabled = metadata != null, onClick = onAutoDetectSubject)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("tracker_auto_lock_button")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.FaceRetouchingNatural, contentDescription = "Auto Lock Face", tint = EditorColors.Amber, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("AUTO LOCK", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextPrimary)
            }
        }

        trackers.forEach { t ->
            val selected = t.id == activeTracker?.id
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) EditorColors.SurfaceHover else EditorColors.SurfaceElevated)
                    .border(
                        1.dp,
                        if (selected) t.color else EditorColors.BorderHairline,
                        CircleShape
                    )
                    .clickable { onSelectTracker(t.id) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(t.color, CircleShape)
                )
                Text(
                    text = t.name,
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = if (t.isEnabled) EditorColors.TextPrimary else EditorColors.TextMuted
                )
                Icon(
                    imageVector = if (t.isEnabled) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                    contentDescription = "Toggle tracker visibility",
                    tint = EditorColors.TextSecondary,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { onToggleTrackerEnabled(t.id) }
                )
                if (trackers.size > 1) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete tracker",
                        tint = EditorColors.TextMuted,
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { onDeleteTracker(t.id) }
                    )
                }
            }
        }
    }

    if (activeTracker == null) {
        Text(
            text = "Load a clip to place and track points.",
            style = EditorTypography.bodySmall,
            color = EditorColors.TextMuted
        )
        return
    }

    // Apple-style rounded segmented mode selector
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appleGlassPill(shape = CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        TrackingMode.entries.forEach { mode ->
            val selected = mode == activeTracker.mode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (selected) EditorColors.Amber else Color.Transparent)
                    .clickable { onChangeTrackerMode(activeTracker.id, mode) }
                    .padding(vertical = 6.dp)
                    .testTag("mode_${mode.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mode.shortLabel,
                    style = EditorMonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                    color = if (selected) EditorColors.AmberTextOn else EditorColors.TextSecondary
                )
            }
        }
    }

    CompactProSlider(
        label = "PATTERN BOX",
        valueText = "${(activeTracker.patternRadiusNorm * 200f).roundToInt()}%",
        value = activeTracker.patternRadiusNorm,
        range = 0.025f..0.24f,
        onValueChange = { pat ->
            val search = maxOf(activeTracker.searchRadiusNorm, pat + 0.03f)
            onResizeTrackerBoxes(activeTracker.id, pat, search)
        }
    )

    CompactProSlider(
        label = "SEARCH WINDOW",
        valueText = "${(activeTracker.searchRadiusNorm * 200f).roundToInt()}%",
        value = activeTracker.searchRadiusNorm,
        range = (activeTracker.patternRadiusNorm + 0.03f)..0.42f,
        onValueChange = { search ->
            onResizeTrackerBoxes(activeTracker.id, activeTracker.patternRadiusNorm, search)
        }
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val redCount = activeTracker.keyframes.values.count { it.isLowConfidence }
        SmallActionButton(
            label = "CENTER",
            enabled = true,
            onClick = { onRecenterTracker(activeTracker.id) },
            modifier = Modifier.weight(0.75f)
        )
        SmallActionButton(
            label = if (redCount > 0) "NEXT RED ($redCount)" else "0 RED",
            enabled = redCount > 0,
            highlight = redCount > 0,
            onClick = { onJumpNextRedFrame(activeTracker.id) },
            modifier = Modifier.weight(1f)
        )
        SmallActionButton(
            label = "CLEAR (${activeTracker.keyframes.size}F)",
            enabled = activeTracker.keyframes.size > 1,
            onClick = { onClearTrackerPath(activeTracker.id) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun LayersTabContent(
    trackers: List<TrackerInstance>,
    activeTracker: TrackerInstance?,
    layers: List<AttachedLayer>,
    selectedLayerId: String?,
    onAddLayer: (LayerType) -> Unit,
    onPickImageForLayer: (String) -> Unit,
    onSelectLayer: (String) -> Unit,
    onUpdateLayer: (AttachedLayer) -> Unit,
    onDeleteLayer: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        LayerAddChip("+ TEXT", Icons.Outlined.TextFields, enabled = activeTracker != null, Modifier.weight(1f), "add_text_layer") {
            onAddLayer(LayerType.TEXT)
        }
        LayerAddChip("+ IMAGE", Icons.Outlined.Image, enabled = activeTracker != null, Modifier.weight(1f), "add_image_layer") {
            onAddLayer(LayerType.IMAGE)
        }
        LayerAddChip("+ BLUR", Icons.Outlined.BlurOn, enabled = activeTracker != null, Modifier.weight(1f), "add_blur_layer") {
            onAddLayer(LayerType.BLUR)
        }
        LayerAddChip("+ MOSAIC", Icons.Outlined.GridView, enabled = activeTracker != null, Modifier.weight(1f), "add_mosaic_layer") {
            onAddLayer(LayerType.MOSAIC)
        }
    }

    if (layers.isEmpty()) {
        Text(
            text = "No attached layers yet. Add Text, Image, Blur, or Mosaic to lock onto the active tracker.",
            style = EditorTypography.bodySmall,
            color = EditorColors.TextMuted,
            modifier = Modifier.padding(vertical = 6.dp)
        )
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        layers.forEach { l ->
            val selected = l.id == (selectedLayerId ?: layers.firstOrNull()?.id)
            Row(
                modifier = Modifier
                    .appleGlassPill(shape = CircleShape, highlighted = selected)
                    .clickable { onSelectLayer(l.id) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = l.name,
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = if (l.isVisible) EditorColors.TextPrimary else EditorColors.TextMuted
                )
                Icon(
                    imageVector = if (l.isVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                    contentDescription = "Toggle layer visibility",
                    tint = EditorColors.TextSecondary,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { onUpdateLayer(l.copy(isVisible = !l.isVisible)) }
                )
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete layer",
                    tint = EditorColors.TextMuted,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { onDeleteLayer(l.id) }
                )
            }
        }
    }

    val selLayer = layers.firstOrNull { it.id == selectedLayerId } ?: layers.first()

    if (trackers.size > 1) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text("TRACKER:", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
            trackers.forEach { t ->
                val bound = selLayer.trackerId == t.id
                Text(
                    text = t.name,
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = if (bound) EditorColors.AmberTextOn else EditorColors.TextSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (bound) EditorColors.Amber else EditorColors.SurfaceElevated)
                        .border(1.dp, EditorColors.BorderHairline, CircleShape)
                        .clickable { onUpdateLayer(selLayer.copy(trackerId = t.id)) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }

    when (selLayer.type) {
        LayerType.TEXT -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("TEXT", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .appleGlassPill(shape = RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    BasicTextField(
                        value = selLayer.textContent,
                        onValueChange = { onUpdateLayer(selLayer.copy(textContent = it)) },
                        singleLine = true,
                        textStyle = EditorMonoStyle.copy(color = EditorColors.TextPrimary, fontSize = 12.sp),
                        cursorBrush = SolidColor(EditorColors.Amber),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("layer_text_input")
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("COLOR", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
                val swatches = listOf(0xFFF59E0B.toInt(), 0xFFFFFFFF.toInt(), 0xFF22D3EE.toInt(), 0xFFEF4444.toInt(), 0xFFA3E635.toInt())
                swatches.forEach { argb ->
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .background(Color(argb), CircleShape)
                            .border(
                                if (selLayer.textColorArgb == argb) 2.dp else 1.dp,
                                if (selLayer.textColorArgb == argb) EditorColors.TextPrimary else EditorColors.BorderHairline,
                                CircleShape
                            )
                            .clickable { onUpdateLayer(selLayer.copy(textColorArgb = argb)) }
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (selLayer.textBgEnabled) "BOX: ON" else "BOX: OFF",
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = if (selLayer.textBgEnabled) EditorColors.Amber else EditorColors.TextMuted,
                    modifier = Modifier
                        .appleGlassPill(shape = CircleShape, highlighted = selLayer.textBgEnabled)
                        .clickable { onUpdateLayer(selLayer.copy(textBgEnabled = !selLayer.textBgEnabled)) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
            CompactProSlider(
                label = "TEXT SIZE",
                valueText = "${selLayer.textSizeSp.roundToInt()}sp",
                value = selLayer.textSizeSp,
                range = 14f..64f,
                onValueChange = { onUpdateLayer(selLayer.copy(textSizeSp = it)) }
            )
        }

        LayerType.IMAGE -> {
            OutlinedButton(
                onClick = { onPickImageForLayer(selLayer.id) },
                shape = CircleShape,
                border = BorderStroke(1.dp, EditorColors.BorderStrong),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
            ) {
                Text(
                    text = if (selLayer.imageBitmap == null) "Select Overlay Image" else "Replace Overlay Image",
                    style = EditorMonoStyle.copy(fontSize = 11.sp),
                    color = EditorColors.Amber
                )
            }
        }

        LayerType.BLUR, LayerType.MOSAIC -> {
            CompactProSlider(
                label = "BOX WIDTH",
                valueText = "${(selLayer.effectWidthNorm * 100f).roundToInt()}%",
                value = selLayer.effectWidthNorm,
                range = 0.04f..0.45f,
                onValueChange = { onUpdateLayer(selLayer.copy(effectWidthNorm = it)) }
            )
            CompactProSlider(
                label = "BOX HEIGHT",
                valueText = "${(selLayer.effectHeightNorm * 100f).roundToInt()}%",
                value = selLayer.effectHeightNorm,
                range = 0.04f..0.45f,
                onValueChange = { onUpdateLayer(selLayer.copy(effectHeightNorm = it)) }
            )
            CompactProSlider(
                label = if (selLayer.type == LayerType.BLUR) "BLUR STRENGTH" else "BLOCK SIZE",
                valueText = "${(selLayer.effectIntensity * 100f).roundToInt()}%",
                value = selLayer.effectIntensity,
                range = 0.1f..1f,
                onValueChange = { onUpdateLayer(selLayer.copy(effectIntensity = it)) }
            )
        }
    }

    CompactProSlider(
        label = "OFFSET X",
        valueText = String.format("%+.2f", selLayer.offsetX),
        value = selLayer.offsetX,
        range = -0.45f..0.45f,
        onValueChange = { onUpdateLayer(selLayer.copy(offsetX = it)) }
    )
    CompactProSlider(
        label = "OFFSET Y",
        valueText = String.format("%+.2f", selLayer.offsetY),
        value = selLayer.offsetY,
        range = -0.45f..0.45f,
        onValueChange = { onUpdateLayer(selLayer.copy(offsetY = it)) }
    )
    CompactProSlider(
        label = "SCALE",
        valueText = String.format("%.2fx", selLayer.scale),
        value = selLayer.scale,
        range = 0.3f..2.5f,
        onValueChange = { onUpdateLayer(selLayer.copy(scale = it)) }
    )
    CompactProSlider(
        label = "OPACITY",
        valueText = "${(selLayer.opacity * 100f).roundToInt()}%",
        value = selLayer.opacity,
        range = 0.1f..1f,
        onValueChange = { onUpdateLayer(selLayer.copy(opacity = it)) }
    )
}

@Composable
private fun AutoFrameTabContent(
    metadata: VideoMetadata?,
    activeTracker: TrackerInstance?,
    framing: FramingSettings,
    autoFrameSuggestions: List<AutoFrameSuggestion>,
    onSetFramingAspect: (FramingAspect) -> Unit,
    onUpdateFraming: ((FramingSettings) -> FramingSettings) -> Unit,
    onResetFraming: () -> Unit,
    onApplyAutoFrameSuggestion: (AutoFrameSuggestion) -> Unit,
    onScanSuggestions: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("AUTO-FRAME SUGGESTIONS", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TrackGreen)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .appleGlassPill(shape = CircleShape, highlighted = true)
                    .clickable(enabled = metadata != null, onClick = onScanSuggestions)
                    .padding(horizontal = 9.dp, vertical = 3.dp)
                    .testTag("tab_scan_suggestions_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = EditorColors.TrackGreen, modifier = Modifier.size(12.dp))
                Text("SCAN", style = EditorMonoStyle.copy(fontSize = 9.5.sp), color = EditorColors.TrackGreen)
            }
            Text(
                text = "RESET",
                style = EditorMonoStyle.copy(fontSize = 9.5.sp),
                color = EditorColors.TextSecondary,
                modifier = Modifier
                    .appleGlassPill(shape = CircleShape)
                    .clickable(onClick = onResetFraming)
                    .padding(horizontal = 9.dp, vertical = 3.dp)
                    .testTag("reset_framing_button")
            )
        }
    }

    if (autoFrameSuggestions.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            autoFrameSuggestions.forEach { sug ->
                val isApplied = framing.autoFrameFollow && framing.aspect == sug.suggestedAspect
                Column(
                    modifier = Modifier
                        .width(142.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isApplied) EditorColors.TrackGreenTint else EditorColors.SurfaceElevated)
                        .border(
                            1.dp,
                            if (isApplied) EditorColors.TrackGreen else EditorColors.BorderHairline,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable(enabled = metadata != null) { onApplyAutoFrameSuggestion(sug) }
                        .padding(10.dp)
                        .testTag("card_suggestion_${sug.id}"),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sug.suggestedAspect.shortLabel,
                            style = EditorMonoStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = EditorColors.TrackGreen
                        )
                        Text(
                            text = "${(sug.confidence * 100).roundToInt()}%",
                            style = EditorMonoStyle.copy(fontSize = 9.sp),
                            color = EditorColors.TextSecondary
                        )
                    }
                    Text(
                        text = sug.title,
                        style = EditorTypography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = EditorColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = sug.subtitle,
                        style = EditorTypography.bodySmall.copy(fontSize = 10.sp),
                        color = EditorColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    } else {
        Text(
            text = "Tap SCAN to detect faces/subjects and generate smart crop suggestions.",
            style = EditorTypography.bodySmall,
            color = EditorColors.TextMuted
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appleGlassPill(shape = CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        FramingAspect.entries.forEach { aspect ->
            val selected = aspect == framing.aspect
            val chipText = if (aspect == FramingAspect.ORIGINAL) "ORIG" else aspect.shortLabel
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (selected) EditorColors.TrackGreen else Color.Transparent)
                    .clickable { onSetFramingAspect(aspect) }
                    .padding(vertical = 6.dp)
                    .testTag("aspect_${aspect.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = chipText,
                    style = EditorMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = if (selected) Color(0xFF071A0E) else EditorColors.TextSecondary
                )
            }
        }
    }

    CompactSwitchRow(
        label = "AUTO-FRAME SUBJECT FOLLOW",
        checked = framing.autoFrameFollow,
        testTag = "auto_frame_follow_switch",
        onCheckedChange = { enabled -> onUpdateFraming { it.copy(autoFrameFollow = enabled) } }
    )

    CompactProSlider(
        label = "FRAMING ZOOM",
        valueText = String.format("%.2fx", framing.zoom),
        value = framing.zoom,
        range = 1.0f..3.0f,
        onValueChange = { z -> onUpdateFraming { it.copy(zoom = z) } }
    )

    if (framing.autoFrameFollow || activeTracker?.mode == TrackingMode.AUTO_FRAME) {
        CompactProSlider(
            label = "CAMERA FOLLOW DAMPING",
            valueText = "${(framing.autoFrameDamping * 100f).roundToInt()}%",
            value = framing.autoFrameDamping,
            range = 0f..1f,
            onValueChange = { d -> onUpdateFraming { it.copy(autoFrameDamping = d) } }
        )
        CompactProSlider(
            label = "HEADROOM OFFSET",
            valueText = String.format("%+.2f", framing.autoFrameHeadroomY),
            value = framing.autoFrameHeadroomY,
            range = -0.15f..0.15f,
            onValueChange = { h -> onUpdateFraming { it.copy(autoFrameHeadroomY = h) } }
        )
    }
}

@Composable
private fun StabilizeAndSmoothTabContent(
    metadata: VideoMetadata?,
    activeTracker: TrackerInstance?,
    framing: FramingSettings,
    previewStabilized: Boolean,
    onChangeSmoothing: (String, SmoothingMethod, Float) -> Unit,
    onTogglePreviewStabilized: (Boolean) -> Unit,
    onToggleStabilizeQuick: () -> Unit,
    onUpdateFraming: ((FramingSettings) -> FramingSettings) -> Unit
) {
    val isStabilizeMode = activeTracker?.mode == TrackingMode.STABILIZE

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("STABILIZATION & SMOOTHING", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TrackGreen)
        Text(
            text = if (isStabilizeMode) "STABILIZE: ON" else "ENABLE STABILIZE",
            style = EditorMonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
            color = if (isStabilizeMode) Color(0xFF071A0E) else EditorColors.TrackGreen,
            modifier = Modifier
                .clip(CircleShape)
                .background(if (isStabilizeMode) EditorColors.TrackGreen else EditorColors.TrackGreenTint)
                .border(1.dp, EditorColors.TrackGreen, CircleShape)
                .clickable(enabled = activeTracker != null, onClick = onToggleStabilizeQuick)
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .testTag("toggle_stabilize_mode_button")
        )
    }

    CompactSwitchRow(
        label = "PREVIEW STABILIZE / FRAMING",
        checked = previewStabilized,
        testTag = "preview_stabilized_switch",
        onCheckedChange = onTogglePreviewStabilized
    )

    CompactProSlider(
        label = "STABILIZE STRENGTH",
        valueText = "${(framing.stabilizeStrength * 100f).roundToInt()}%",
        value = framing.stabilizeStrength,
        range = 0f..1f,
        onValueChange = { s -> onUpdateFraming { it.copy(stabilizeStrength = s) } }
    )

    CompactSwitchRow(
        label = "STABILIZE EDGE AUTO-ZOOM",
        checked = framing.stabilizeAutoZoom,
        testTag = "stabilize_auto_zoom_switch",
        onCheckedChange = { az -> onUpdateFraming { it.copy(stabilizeAutoZoom = az) } }
    )

    if (activeTracker != null) {
        Text("PATH SMOOTHING", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .appleGlassPill(shape = CircleShape)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            SmoothingMethod.entries.forEach { method ->
                val selected = method == activeTracker.smoothingMethod
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (selected) EditorColors.TrackGreen else Color.Transparent)
                        .clickable { onChangeSmoothing(activeTracker.id, method, activeTracker.smoothingStrength) }
                        .padding(vertical = 7.dp)
                        .testTag("smooth_${method.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = method.label.uppercase(),
                        style = EditorMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = if (selected) Color(0xFF071A0E) else EditorColors.TextSecondary
                    )
                }
            }
        }

        CompactProSlider(
            label = "FILTER STRENGTH",
            valueText = "${(activeTracker.smoothingStrength * 100f).roundToInt()}%",
            value = activeTracker.smoothingStrength,
            range = 0f..1f,
            onValueChange = { onChangeSmoothing(activeTracker.id, activeTracker.smoothingMethod, it) }
        )

        val avgDeltaPx = if (metadata != null && activeTracker.keyframes.isNotEmpty()) {
            val sum = activeTracker.keyframes.values.sumOf { kf ->
                hypot((kf.x - kf.smoothX) * metadata.width.toDouble(), (kf.y - kf.smoothY) * metadata.height.toDouble())
            }
            (sum / activeTracker.keyframes.size.toDouble()).toFloat()
        } else 0f

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .appleGlassPill(shape = RoundedCornerShape(18.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("MEAN JITTER SUPPRESSED", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
            Text(String.format("%.2f px", avgDeltaPx), style = EditorMonoStyle, color = EditorColors.TrackGreen)
        }
    }
}

@Composable
private fun ExportTabContent(
    metadata: VideoMetadata?,
    inFrame: Int,
    outFrame: Int,
    trackers: List<TrackerInstance>,
    layers: List<AttachedLayer>,
    framing: FramingSettings,
    exportStatus: ExportStatus,
    onExportVideo: () -> Unit,
    onCancelExport: () -> Unit,
    onExportJson: () -> Unit,
    onExportCsv: () -> Unit,
    onShareLastExport: (android.net.Uri, String) -> Unit,
    onCopyConfig: () -> Unit,
    onShareConfig: () -> Unit
) {
    val enabled = metadata != null
    val frameSpan = if (metadata != null) (outFrame - inFrame + 1).coerceAtLeast(1) else 0
    val outDims = metadata?.let { VideoExporter.computeExportDimensions(it.width, it.height, framing.aspect) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appleGlassPill(shape = RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = if (outDims != null) "${outDims.first}x${outDims.second} (${framing.aspect.shortLabel}) · ${frameSpan}F" else "NO CLIP",
            style = EditorMonoStyle.copy(fontSize = 10.sp),
            color = EditorColors.TextSecondary
        )
        Text(
            text = "${trackers.size} TRK · ${layers.count { it.isVisible }} LYR",
            style = EditorMonoStyle.copy(fontSize = 10.sp),
            color = EditorColors.Amber
        )
    }

    when (exportStatus) {
        is ExportStatus.Running -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .appleGlassSurface(shape = RoundedCornerShape(20.dp), borderBrush = AppleGlassBrushes.amberRim)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(exportStatus.progress.stageLabel, style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.Amber)
                    Text(
                        String.format(
                            "F %d/%d · %.1f fps",
                            exportStatus.progress.currentFrame,
                            exportStatus.progress.totalFrames,
                            exportStatus.progress.fps
                        ),
                        style = EditorMonoStyle.copy(fontSize = 10.sp),
                        color = EditorColors.TextPrimary
                    )
                }
                LinearProgressIndicator(
                    progress = {
                        (exportStatus.progress.currentFrame.toFloat() / exportStatus.progress.totalFrames.coerceAtLeast(1)).coerceIn(0f, 1f)
                    },
                    color = EditorColors.Amber,
                    trackColor = EditorColors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                )
                OutlinedButton(
                    onClick = onCancelExport,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, EditorColors.ConfidenceLow),
                    modifier = Modifier.fillMaxWidth().height(36.dp)
                ) {
                    Text("Cancel Export", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.ConfidenceLow)
                }
            }
        }

        else -> {
            Button(
                onClick = onExportVideo,
                enabled = enabled,
                colors = ButtonDefaults.buttonColors(
                    containerColor = EditorColors.Amber,
                    contentColor = EditorColors.AmberTextOn
                ),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .testTag("export_video_button")
            ) {
                Text("EXPORT RENDERED VIDEO (MP4)", style = EditorMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold))
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onExportJson,
            enabled = enabled && trackers.any { it.keyframes.isNotEmpty() },
            shape = CircleShape,
            border = BorderStroke(1.dp, EditorColors.BorderStrong),
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .testTag("export_json_button")
        ) {
            Icon(Icons.Outlined.DataObject, contentDescription = null, tint = EditorColors.TextPrimary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("JSON", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextPrimary)
        }

        OutlinedButton(
            onClick = onExportCsv,
            enabled = enabled && trackers.any { it.keyframes.isNotEmpty() },
            shape = CircleShape,
            border = BorderStroke(1.dp, EditorColors.BorderStrong),
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .testTag("export_csv_button")
        ) {
            Icon(Icons.Outlined.TableChart, contentDescription = null, tint = EditorColors.TextPrimary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("CSV", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextPrimary)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onCopyConfig,
            shape = CircleShape,
            border = BorderStroke(1.dp, EditorColors.BorderStrong),
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .testTag("copy_config_button")
        ) {
            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy Config", tint = EditorColors.Amber, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("COPY CONFIG", style = EditorMonoStyle.copy(fontSize = 9.5.sp), color = EditorColors.TextPrimary)
        }

        OutlinedButton(
            onClick = onShareConfig,
            shape = CircleShape,
            border = BorderStroke(1.dp, EditorColors.BorderStrong),
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .testTag("share_config_button")
        ) {
            Icon(Icons.Outlined.Share, contentDescription = "Share Config", tint = EditorColors.Amber, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("SHARE CONFIG", style = EditorMonoStyle.copy(fontSize = 9.5.sp), color = EditorColors.TextPrimary)
        }
    }

    if (exportStatus is ExportStatus.Completed) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF13261E))
                .border(1.dp, EditorColors.ConfidenceHigh, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = exportStatus.message,
                style = EditorMonoStyle.copy(fontSize = 10.sp),
                color = EditorColors.ConfidenceHigh,
                modifier = Modifier.weight(1f)
            )
            if (exportStatus.outputUri != null) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = "Share Exported File",
                    tint = EditorColors.Amber,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable { onShareLastExport(exportStatus.outputUri, exportStatus.mimeType) }
                )
            }
        }
    } else if (exportStatus is ExportStatus.Error) {
        Text(
            text = exportStatus.message,
            style = EditorMonoStyle.copy(fontSize = 10.sp),
            color = EditorColors.ConfidenceLow
        )
    }
}

@Composable
private fun CompactSwitchRow(
    label: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appleGlassPill(shape = RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextPrimary)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = EditorColors.AmberTextOn,
                checkedTrackColor = EditorColors.Amber
            )
        )
    }
}

@Composable
private fun CompactProSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
            Text(valueText, style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.Amber)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = EditorColors.Amber,
                activeTrackColor = EditorColors.Amber,
                inactiveTrackColor = EditorColors.SurfaceElevated
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
        )
    }
}

@Composable
private fun LayerAddChip(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .appleGlassPill(shape = CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 7.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) EditorColors.Amber else EditorColors.TextMuted, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(3.dp))
        Text(label, style = EditorMonoStyle.copy(fontSize = 9.5.sp), color = if (enabled) EditorColors.TextPrimary else EditorColors.TextMuted)
    }
}

@Composable
private fun SmallActionButton(
    label: String,
    enabled: Boolean,
    highlight: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (highlight) EditorColors.AlertRedBg else EditorColors.SurfaceElevated)
            .border(
                1.dp,
                when {
                    !enabled -> EditorColors.BorderHairline
                    highlight -> EditorColors.ConfidenceLow
                    else -> EditorColors.BorderStrong
                },
                CircleShape
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = EditorMonoStyle.copy(fontSize = 9.5.sp),
            color = when {
                !enabled -> EditorColors.TextMuted
                highlight -> EditorColors.ConfidenceLow
                else -> EditorColors.TextPrimary
            }
        )
    }
}
