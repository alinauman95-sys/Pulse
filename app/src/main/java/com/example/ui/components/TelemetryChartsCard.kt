package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.TelemetryAlertConfig
import com.example.model.TelemetrySample
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal
import java.util.Locale

private val CyanTelemetry = Color(0xFF22D3EE)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TelemetryChartsCard(
    telemetryHistory: List<TelemetrySample>,
    alertConfig: TelemetryAlertConfig,
    activeAlert: String?,
    onDismissAlert: () -> Unit,
    onUpdateAlertConfig: (TelemetryAlertConfig) -> Unit
) {
    var showAlertConfig by remember { mutableStateOf(false) }
    val latest = telemetryHistory.lastOrNull()
    val hasAlert = activeAlert != null

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (hasAlert) 1.5.dp else 1.dp,
            color = if (hasAlert) CrimsonAlert.copy(alpha = 0.72f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        )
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ShowChart,
                        contentDescription = null,
                        tint = if (hasAlert) CrimsonAlert else MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text("Live Vitals & Thermal Trends", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (latest != null) {
                                "${telemetryHistory.size} samples • Batt ${latest.batteryPct}% • ${String.format(Locale.US, "%.1f°C", latest.tempC)} • RAM ${latest.ramFreePct}%"
                            } else {
                                "Waiting for live Target telemetry samples (up to 40 points)..."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = { showAlertConfig = !showAlertConfig },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_toggle_telemetry_config")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Configure thermal and battery alert thresholds",
                        tint = if (showAlertConfig) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = activeAlert != null) {
                activeAlert?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = CrimsonAlert.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = CrimsonAlert)
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CrimsonAlert,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            IconButton(
                                onClick = onDismissAlert,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("btn_dismiss_telemetry_alert")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss vitals alert", tint = CrimsonAlert)
                            }
                        }
                    }
                }
            }

            if (telemetryHistory.size >= 2) {
                val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .padding(12.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        if (w <= 0f || h <= 0f) return@Canvas

                        // Horizontal reference grid lines (0%, 25%, 50%, 75%, 100%)
                        for (step in 0..4) {
                            val y = h * (step / 4f)
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        // Thermal alert threshold horizontal dashed line (mapped 20°C..65°C -> 0..100%)
                        if (alertConfig.enabled) {
                            val threshNorm = ((alertConfig.thermalThresholdC - 20f) / 45f).coerceIn(0f, 1f)
                            val threshY = h * (1f - threshNorm)
                            drawLine(
                                color = CrimsonAlert.copy(alpha = 0.65f),
                                start = Offset(0f, threshY),
                                end = Offset(w, threshY),
                                strokeWidth = 1.2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                            )
                        }

                        fun drawSeries(values: List<Float>, color: Color) {
                            if (values.size < 2) return
                            val path = Path()
                            values.forEachIndexed { idx, norm ->
                                val x = (idx.toFloat() / (values.size - 1).coerceAtLeast(1)) * w
                                val y = h * (1f - norm.coerceIn(0f, 1f))
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = color,
                                style = Stroke(
                                    width = 2.4.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }

                        drawSeries(telemetryHistory.map { it.batteryPct / 100f }, EmeraldSignal)
                        drawSeries(telemetryHistory.map { ((it.tempC - 20f) / 45f) }, AmberReconnect)
                        drawSeries(telemetryHistory.map { it.ramFreePct / 100f }, CyanTelemetry)
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LegendDot("Battery %", EmeraldSignal)
                    LegendDot("Thermal (${String.format(Locale.US, "%.0f°C", alertConfig.thermalThresholdC)} limit)", AmberReconnect)
                    LegendDot("Free RAM %", CyanTelemetry)
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Telemetry chart populates automatically after 2 Target heartbeats (every 5s).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            AnimatedVisibility(visible = showAlertConfig) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Thermal & Low-Battery Alerts", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Notify Controller when Target exceeds thresholds.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = alertConfig.enabled,
                                onCheckedChange = { onUpdateAlertConfig(alertConfig.copy(enabled = it)) },
                                modifier = Modifier.testTag("switch_telemetry_alerts")
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(38f, 42f, 46f).forEach { tempLimit ->
                                val selected = kotlin.math.abs(alertConfig.thermalThresholdC - tempLimit) < 0.5f
                                OutlinedButton(
                                    onClick = { onUpdateAlertConfig(alertConfig.copy(thermalThresholdC = tempLimit)) },
                                    border = if (selected) BorderStroke(1.5.dp, AmberReconnect) else null,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Max ${tempLimit.toInt()}°C", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            listOf(10, 15, 25).forEach { battLimit ->
                                val selected = alertConfig.lowBatteryThresholdPct == battLimit
                                OutlinedButton(
                                    onClick = { onUpdateAlertConfig(alertConfig.copy(lowBatteryThresholdPct = battLimit)) },
                                    border = if (selected) BorderStroke(1.5.dp, EmeraldSignal) else null,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Low ≤$battLimit%", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
