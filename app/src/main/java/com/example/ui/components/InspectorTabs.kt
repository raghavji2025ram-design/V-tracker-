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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.AttachedLayer
import com.example.models.EngineSettings
import com.example.models.ExportStatus
import com.example.models.InspectorTab
import com.example.models.LayerType
import com.example.models.SmoothingMethod
import com.example.models.TrackerInstance
import com.example.models.TrackingMode
import com.example.models.VideoMetadata
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.EditorTypography
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun InspectorTabBar(
    selectedTab: InspectorTab,
    onSelectTab: (InspectorTab) -> Unit,
    applyNavPadding: Boolean = true,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(EditorColors.SurfacePanel)
            .border(1.dp, EditorColors.BorderHairline)
            .then(if (applyNavPadding) Modifier.navigationBarsPadding() else Modifier)
            .height(48.dp)
    ) {
        InspectorTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            val icon = when (tab) {
                InspectorTab.TRACKER -> Icons.Outlined.CenterFocusWeak
                InspectorTab.LAYERS -> Icons.Outlined.Layers
                InspectorTab.SMOOTH -> Icons.Outlined.Tune
                InspectorTab.EXPORT -> Icons.Outlined.FileDownload
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clickable { onSelectTab(tab) }
                    .background(if (selected) EditorColors.SurfaceElevated else EditorColors.SurfacePanel)
                    .testTag("tab_${tab.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(if (selected) EditorColors.Amber else Color.Transparent)
                )
                Icon(
                    imageVector = icon,
                    contentDescription = tab.label,
                    tint = if (selected) EditorColors.Amber else EditorColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = tab.label.uppercase(),
                    style = EditorMonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                    color = if (selected) EditorColors.Amber else EditorColors.TextSecondary,
                    modifier = Modifier.padding(bottom = 4.dp)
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
    settings: EngineSettings,
    exportStatus: ExportStatus,
    onAddTracker: () -> Unit,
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
    onExportVideo: () -> Unit,
    onCancelExport: () -> Unit,
    onExportJson: () -> Unit,
    onExportCsv: () -> Unit,
    onShareLastExport: (android.net.Uri, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTracker = trackers.firstOrNull { it.id == selectedTrackerId } ?: trackers.firstOrNull()
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(EditorColors.BgPrimary)
            .verticalScroll(scrollState)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (selectedTab) {
            InspectorTab.TRACKER -> TrackerTabContent(
                metadata = metadata,
                trackers = trackers,
                activeTracker = activeTracker,
                onAddTracker = onAddTracker,
                onSelectTracker = onSelectTracker,
                onDeleteTracker = onDeleteTracker,
                onToggleTrackerEnabled = onToggleTrackerEnabled,
                onChangeTrackerMode = onChangeTrackerMode,
                onResizeTrackerBoxes = onResizeTrackerBoxes,
                onClearTrackerPath = onClearTrackerPath,
                onJumpNextRedFrame = onJumpNextRedFrame,
                onRecenterTracker = onRecenterTracker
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

            InspectorTab.SMOOTH -> SmoothTabContent(
                metadata = metadata,
                activeTracker = activeTracker,
                previewStabilized = settings.previewStabilized,
                onChangeSmoothing = onChangeSmoothing,
                onTogglePreviewStabilized = onTogglePreviewStabilized
            )

            InspectorTab.EXPORT -> ExportTabContent(
                metadata = metadata,
                inFrame = inFrame,
                outFrame = outFrame,
                trackers = trackers,
                layers = layers,
                exportStatus = exportStatus,
                onExportVideo = onExportVideo,
                onCancelExport = onCancelExport,
                onExportJson = onExportJson,
                onExportCsv = onExportCsv,
                onShareLastExport = onShareLastExport
            )
        }
    }
}

@Composable
private fun TrackerTabContent(
    metadata: VideoMetadata?,
    trackers: List<TrackerInstance>,
    activeTracker: TrackerInstance?,
    onAddTracker: () -> Unit,
    onSelectTracker: (String) -> Unit,
    onDeleteTracker: (String) -> Unit,
    onToggleTrackerEnabled: (String) -> Unit,
    onChangeTrackerMode: (String, TrackingMode) -> Unit,
    onResizeTrackerBoxes: (String, Float, Float) -> Unit,
    onClearTrackerPath: (String) -> Unit,
    onJumpNextRedFrame: (String) -> Unit,
    onRecenterTracker: (String) -> Unit
) {
    // Tracker chips row
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(2.dp))
                .background(EditorColors.AmberTint)
                .border(1.dp, EditorColors.Amber, RoundedCornerShape(2.dp))
                .clickable(enabled = metadata != null, onClick = onAddTracker)
                .padding(horizontal = 8.dp, vertical = 5.dp)
                .testTag("add_tracker_button")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Add, contentDescription = "Add Tracker", tint = EditorColors.Amber, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
                Text("TRACKER", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.Amber)
            }
        }

        trackers.forEach { t ->
            val selected = t.id == activeTracker?.id
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (selected) EditorColors.SurfaceElevated else EditorColors.SurfacePanel)
                    .border(
                        1.dp,
                        if (selected) t.color else EditorColors.BorderHairline,
                        RoundedCornerShape(2.dp)
                    )
                    .clickable { onSelectTracker(t.id) }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(t.color, RoundedCornerShape(1.dp))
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

    // Mode segmented selector: POS | P+S+R | STAB | PLANAR
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp)),
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        TrackingMode.entries.forEach { mode ->
            val selected = mode == activeTracker.mode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(if (selected) EditorColors.Amber else EditorColors.SurfacePanel)
                    .clickable { onChangeTrackerMode(activeTracker.id, mode) }
                    .padding(vertical = 6.dp)
                    .testTag("mode_${mode.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mode.shortLabel,
                    style = EditorMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = if (selected) EditorColors.AmberTextOn else EditorColors.TextSecondary
                )
            }
        }
    }

    // Pattern Box & Search Box sizes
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

    // Path utility actions
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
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
    // Add Layer buttons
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

    // Layer selector chips
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        layers.forEach { l ->
            val selected = l.id == (selectedLayerId ?: layers.firstOrNull()?.id)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (selected) EditorColors.SurfaceElevated else EditorColors.SurfacePanel)
                    .border(1.dp, if (selected) EditorColors.Amber else EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                    .clickable { onSelectLayer(l.id) }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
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

    // Attached tracker binding selector
    if (trackers.size > 1) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("TRACKER:", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
            trackers.forEach { t ->
                val bound = selLayer.trackerId == t.id
                Text(
                    text = t.name,
                    style = EditorMonoStyle.copy(fontSize = 10.sp),
                    color = if (bound) EditorColors.AmberTextOn else EditorColors.TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (bound) EditorColors.Amber else EditorColors.SurfacePanel)
                        .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                        .clickable { onUpdateLayer(selLayer.copy(trackerId = t.id)) }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
    }

    // Type-specific controls
    when (selLayer.type) {
        LayerType.TEXT -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("TEXT", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(EditorColors.SurfaceElevated, RoundedCornerShape(2.dp))
                        .border(1.dp, EditorColors.BorderStrong, RoundedCornerShape(2.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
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
                            .size(20.dp)
                            .background(Color(argb), RoundedCornerShape(2.dp))
                            .border(
                                if (selLayer.textColorArgb == argb) 2.dp else 1.dp,
                                if (selLayer.textColorArgb == argb) EditorColors.TextPrimary else EditorColors.BorderHairline,
                                RoundedCornerShape(2.dp)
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
                        .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                        .clickable { onUpdateLayer(selLayer.copy(textBgEnabled = !selLayer.textBgEnabled)) }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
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
                shape = RoundedCornerShape(2.dp),
                border = BorderStroke(1.dp, EditorColors.BorderStrong),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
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

    // Shared Offset / Scale / Opacity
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
private fun SmoothTabContent(
    metadata: VideoMetadata?,
    activeTracker: TrackerInstance?,
    previewStabilized: Boolean,
    onChangeSmoothing: (String, SmoothingMethod, Float) -> Unit,
    onTogglePreviewStabilized: (Boolean) -> Unit
) {
    if (activeTracker == null) {
        Text("No active tracker.", style = EditorTypography.bodySmall, color = EditorColors.TextMuted)
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp)),
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        SmoothingMethod.entries.forEach { method ->
            val selected = method == activeTracker.smoothingMethod
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(if (selected) EditorColors.Amber else EditorColors.SurfacePanel)
                    .clickable { onChangeSmoothing(activeTracker.id, method, activeTracker.smoothingStrength) }
                    .padding(vertical = 7.dp)
                    .testTag("smooth_${method.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = method.label.uppercase(),
                    style = EditorMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = if (selected) EditorColors.AmberTextOn else EditorColors.TextSecondary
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

    // Compute live average raw-vs-smoothed jitter reduction in pixels
    val avgDeltaPx = if (metadata != null && activeTracker.keyframes.isNotEmpty()) {
        val sum = activeTracker.keyframes.values.sumOf { kf ->
            hypot((kf.x - kf.smoothX) * metadata.width.toDouble(), (kf.y - kf.smoothY) * metadata.height.toDouble())
        }
        (sum / activeTracker.keyframes.size.toDouble()).toFloat()
    } else 0f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(EditorColors.SurfacePanel, RoundedCornerShape(2.dp))
            .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("MEAN JITTER SUPPRESSED", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
        Text(String.format("%.2f px", avgDeltaPx), style = EditorMonoStyle, color = EditorColors.ConfidenceHigh)
    }

    if (activeTracker.mode == TrackingMode.STABILIZE) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EditorColors.SurfacePanel, RoundedCornerShape(2.dp))
                .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("PREVIEW STABILIZED FRAME", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextPrimary)
            Switch(
                checked = previewStabilized,
                onCheckedChange = onTogglePreviewStabilized,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = EditorColors.AmberTextOn,
                    checkedTrackColor = EditorColors.Amber
                )
            )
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
    exportStatus: ExportStatus,
    onExportVideo: () -> Unit,
    onCancelExport: () -> Unit,
    onExportJson: () -> Unit,
    onExportCsv: () -> Unit,
    onShareLastExport: (android.net.Uri, String) -> Unit
) {
    val enabled = metadata != null
    val frameSpan = if (metadata != null) (outFrame - inFrame + 1).coerceAtLeast(1) else 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(EditorColors.SurfacePanel, RoundedCornerShape(2.dp))
            .border(1.dp, EditorColors.BorderHairline, RoundedCornerShape(2.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = if (metadata != null) "${metadata.width}x${metadata.height} · ${frameSpan}F RANGE" else "NO CLIP",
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
                    .background(EditorColors.SurfacePanel, RoundedCornerShape(2.dp))
                    .border(1.dp, EditorColors.Amber, RoundedCornerShape(2.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = onCancelExport,
                    shape = RoundedCornerShape(2.dp),
                    border = BorderStroke(1.dp, EditorColors.ConfidenceLow),
                    modifier = Modifier.fillMaxWidth().height(32.dp)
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
                shape = RoundedCornerShape(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .testTag("export_video_button")
            ) {
                Text("EXPORT RENDERED VIDEO (MP4)", style = EditorMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold))
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(
            onClick = onExportJson,
            enabled = enabled && trackers.any { it.keyframes.isNotEmpty() },
            shape = RoundedCornerShape(2.dp),
            border = BorderStroke(1.dp, EditorColors.BorderStrong),
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .testTag("export_json_button")
        ) {
            Icon(Icons.Outlined.DataObject, contentDescription = null, tint = EditorColors.TextPrimary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("JSON", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextPrimary)
        }

        OutlinedButton(
            onClick = onExportCsv,
            enabled = enabled && trackers.any { it.keyframes.isNotEmpty() },
            shape = RoundedCornerShape(2.dp),
            border = BorderStroke(1.dp, EditorColors.BorderStrong),
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .testTag("export_csv_button")
        ) {
            Icon(Icons.Outlined.TableChart, contentDescription = null, tint = EditorColors.TextPrimary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("CSV", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextPrimary)
        }
    }

    if (exportStatus is ExportStatus.Completed) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EditorColors.SurfacePanel, RoundedCornerShape(2.dp))
                .border(1.dp, EditorColors.ConfidenceHigh, RoundedCornerShape(2.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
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
            .clip(RoundedCornerShape(2.dp))
            .background(EditorColors.SurfacePanel)
            .border(1.dp, if (enabled) EditorColors.BorderStrong else EditorColors.BorderHairline, RoundedCornerShape(2.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp)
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
            .clip(RoundedCornerShape(2.dp))
            .background(if (highlight) EditorColors.AlertRedBg else EditorColors.SurfacePanel)
            .border(
                1.dp,
                when {
                    !enabled -> EditorColors.BorderHairline
                    highlight -> EditorColors.ConfidenceLow
                    else -> EditorColors.BorderStrong
                },
                RoundedCornerShape(2.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 7.dp),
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
