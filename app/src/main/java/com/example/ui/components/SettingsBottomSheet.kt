package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.EngineSettings
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.EditorTypography
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    settings: EngineSettings,
    onUpdateSettings: (EngineSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = EditorColors.SurfacePanel,
        contentColor = EditorColors.TextPrimary,
        shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, EditorColors.BorderHairline)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ENGINE & VIEWPORT SETTINGS",
                    style = EditorTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = EditorColors.TextPrimary
                )
                Text(
                    text = "DONE",
                    style = EditorMonoStyle.copy(fontSize = 11.sp),
                    color = EditorColors.Amber,
                    modifier = Modifier
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("settings_done_button")
                )
            }

            HorizontalDivider(color = EditorColors.BorderHairline)

            // Pattern auto-update interval
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("PATTERN AUTO-UPDATE", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
                    Text(
                        text = if (settings.autoUpdateIntervalFrames == 0) "OFF (LOCKED)" else "EVERY ${settings.autoUpdateIntervalFrames}F",
                        style = EditorMonoStyle.copy(fontSize = 10.sp),
                        color = EditorColors.Amber
                    )
                }
                Slider(
                    value = settings.autoUpdateIntervalFrames.toFloat(),
                    onValueChange = { onUpdateSettings(settings.copy(autoUpdateIntervalFrames = it.roundToInt())) },
                    valueRange = 0f..30f,
                    colors = SliderDefaults.colors(
                        thumbColor = EditorColors.Amber,
                        activeTrackColor = EditorColors.Amber,
                        inactiveTrackColor = EditorColors.SurfaceElevated
                    ),
                    modifier = Modifier.height(28.dp)
                )
            }

            // Confidence Threshold
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("CONFIDENCE PAUSE THRESHOLD", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
                    Text("${(settings.confidenceThreshold * 100f).roundToInt()}%", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.Amber)
                }
                Slider(
                    value = settings.confidenceThreshold,
                    onValueChange = { onUpdateSettings(settings.copy(confidenceThreshold = it)) },
                    valueRange = 0.30f..0.90f,
                    colors = SliderDefaults.colors(
                        thumbColor = EditorColors.Amber,
                        activeTrackColor = EditorColors.Amber,
                        inactiveTrackColor = EditorColors.SurfaceElevated
                    ),
                    modifier = Modifier.height(28.dp)
                )
            }

            // Pyramid Downscale Width
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("OPTICAL FLOW PYRAMID WIDTH", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(320, 480, 640, 960).forEach { w ->
                        val selected = settings.downscaleWidth == w
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (selected) EditorColors.Amber else EditorColors.SurfaceElevated)
                                .border(1.dp, if (selected) EditorColors.Amber else EditorColors.BorderHairline, RoundedCornerShape(2.dp))
                                .clickable { onUpdateSettings(settings.copy(downscaleWidth = w)) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${w}px",
                                style = EditorMonoStyle.copy(fontSize = 10.sp),
                                color = if (selected) EditorColors.AmberTextOn else EditorColors.TextPrimary
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = EditorColors.BorderHairline)

            SettingSwitchRow(
                label = "THERMAL & BATTERY THROTTLING",
                checked = settings.thermalThrottleEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(thermalThrottleEnabled = it)) }
            )
            SettingSwitchRow(
                label = "SHOW MOTION PATH TRAIL",
                checked = settings.showMotionTrail,
                onCheckedChange = { onUpdateSettings(settings.copy(showMotionTrail = it)) }
            )
            SettingSwitchRow(
                label = "SHOW SEARCH WINDOW BOX",
                checked = settings.showSearchBoxes,
                onCheckedChange = { onUpdateSettings(settings.copy(showSearchBoxes = it)) }
            )
            SettingSwitchRow(
                label = "SHOW VIEWPORT TELEMETRY HUD",
                checked = settings.showHudMetrics,
                onCheckedChange = { onUpdateSettings(settings.copy(showHudMetrics = it)) }
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = EditorMonoStyle.copy(fontSize = 10.5.sp), color = EditorColors.TextPrimary)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = EditorColors.AmberTextOn,
                checkedTrackColor = EditorColors.Amber,
                uncheckedThumbColor = EditorColors.TextSecondary,
                uncheckedTrackColor = EditorColors.SurfaceElevated
            )
        )
    }
}
