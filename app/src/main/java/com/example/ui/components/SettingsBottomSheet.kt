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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.EngineSettings
import com.example.ui.theme.EditorColors
import com.example.ui.theme.EditorMonoStyle
import com.example.ui.theme.EditorTypography
import com.example.ui.theme.appleGlassPill
import com.example.ui.theme.appleGlassSurface
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    settings: EngineSettings,
    onUpdateSettings: (EngineSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = EditorColors.SurfacePanel,
        contentColor = EditorColors.TextPrimary,
        shape = sheetShape,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Classic Apple sheet grab pill
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(EditorColors.BorderStrong)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Engine & Viewport",
                    style = EditorTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = EditorColors.TextPrimary
                )
                Text(
                    text = "DONE",
                    style = EditorMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                    color = EditorColors.Amber,
                    modifier = Modifier
                        .appleGlassPill(shape = CircleShape, highlighted = true)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("settings_done_button")
                )
            }

            HorizontalDivider(color = EditorColors.BorderHairline)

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

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("OPTICAL FLOW PYRAMID WIDTH", style = EditorMonoStyle.copy(fontSize = 10.sp), color = EditorColors.TextSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .appleGlassPill(shape = CircleShape)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    listOf(320, 480, 640, 960).forEach { w ->
                        val selected = settings.downscaleWidth == w
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(if (selected) EditorColors.Amber else Color.Transparent)
                                .clickable { onUpdateSettings(settings.copy(downscaleWidth = w)) }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${w}px",
                                style = EditorMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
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
            colors = SwitchDefaults.colors(
                checkedThumbColor = EditorColors.AmberTextOn,
                checkedTrackColor = EditorColors.Amber,
                uncheckedThumbColor = EditorColors.TextSecondary,
                uncheckedTrackColor = EditorColors.SurfaceElevated
            )
        )
    }
}
