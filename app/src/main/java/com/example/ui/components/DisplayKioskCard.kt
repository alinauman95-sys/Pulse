package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.DisplayKioskState
import com.example.model.DndFilterMode
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.ElectricCyan
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DisplayKioskCard(
    state: DisplayKioskState,
    onRefresh: () -> Unit,
    onSetBrightness: (pct: Int, auto: Boolean) -> Unit,
    onSetDnd: (DndFilterMode) -> Unit,
    onToggleKeepAwake: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var sliderPct by remember(state.brightnessPct) {
        mutableFloatStateOf(state.brightnessPct.coerceIn(5, 100).toFloat())
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Brightness6, contentDescription = null, tint = ElectricCyan)
                    Text("Display, DND & Kiosk Controls", style = MaterialTheme.typography.titleLarge)
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_display_refresh")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Sync Target display status")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (state.autoBrightness) {
                        "Brightness: Auto Adaptive"
                    } else {
                        "Brightness: ${sliderPct.roundToInt()}%"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Auto",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Switch(
                        checked = state.autoBrightness,
                        onCheckedChange = { auto ->
                            onSetBrightness(sliderPct.roundToInt(), auto)
                        },
                        modifier = Modifier.testTag("switch_display_auto_brightness")
                    )
                }
            }

            Slider(
                value = sliderPct,
                onValueChange = { sliderPct = it },
                onValueChangeFinished = {
                    onSetBrightness(sliderPct.roundToInt(), false)
                },
                valueRange = 5f..100f,
                enabled = !state.autoBrightness,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("slider_display_brightness")
            )

            Text(
                text = "Do Not Disturb Mode",
                style = MaterialTheme.typography.titleMedium
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                DndFilterMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.dndMode == mode,
                        onClick = { onSetDnd(mode) },
                        label = {
                            Text(mode.label, style = MaterialTheme.typography.labelSmall)
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_dnd_${mode.name.lowercase()}")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Keep Target Screen Awake", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Holds a screen wake lock while Target service stays armed for kiosk monitoring.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.size(8.dp))
                Switch(
                    checked = state.keepAwake,
                    onCheckedChange = onToggleKeepAwake,
                    modifier = Modifier.testTag("switch_display_keep_awake")
                )
            }

            if (!state.canWriteSettings || !state.dndPolicyGranted) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AmberReconnect.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, AmberReconnect.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val missing = buildList {
                        if (!state.canWriteSettings) add("Modify System Settings")
                        if (!state.dndPolicyGranted) add("Do Not Disturb Access")
                    }.joinToString(" & ")
                    Text(
                        text = "Target needs $missing granted in Target Readiness to adjust those hardware settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberReconnect,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}
