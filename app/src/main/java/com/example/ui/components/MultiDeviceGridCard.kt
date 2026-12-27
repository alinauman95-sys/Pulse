package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.MultiTargetStatus
import com.example.model.RemoteAction
import com.example.model.SavedTargetDevice
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiDeviceGridCard(
    savedTargets: List<SavedTargetDevice>,
    activeTargetId: String,
    multiStatuses: Map<String, MultiTargetStatus>,
    onSelectTarget: (String) -> Unit,
    onBatchCommand: (RemoteAction, String?) -> Unit
) {
    if (savedTargets.isEmpty()) return
    val onlineCount = savedTargets.count { multiStatuses[it.deviceId]?.online == true }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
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
                    Icon(Icons.Rounded.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Fleet Status & Batch Actions", style = MaterialTheme.typography.titleLarge)
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = (if (onlineCount > 0) EmeraldSignal else AmberReconnect).copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "$onlineCount/${savedTargets.size} ONLINE",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (onlineCount > 0) EmeraldSignal else AmberReconnect,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            androidx.compose.foundation.layout.BoxWithConstraints(
                modifier = Modifier.fillMaxWidth()
            ) {
                val columns = if (maxWidth >= 560.dp) 3 else 2
                val nowMs = System.currentTimeMillis()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    savedTargets.chunked(columns).forEach { rowTargets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowTargets.forEach { target ->
                                val status = multiStatuses[target.deviceId]
                                val isActive = target.deviceId == activeTargetId
                                val online = status?.online == true
                                val battPct = status?.batteryPct
                                val freshness = status?.lastSeenMs?.takeIf { it > 0L }?.let { ts ->
                                    val sec = ((nowMs - ts) / 1000L).coerceAtLeast(0L)
                                    when {
                                        sec < 10L -> "now"
                                        sec < 60L -> "${sec}s ago"
                                        sec < 3600L -> "${sec / 60L}m ago"
                                        else -> "${sec / 3600L}h ago"
                                    }
                                }
                                Surface(
                                    onClick = { onSelectTarget(target.deviceId) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    },
                                    border = BorderStroke(
                                        width = if (isActive) 1.5.dp else 1.dp,
                                        color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 76.dp)
                                        .testTag("fleet_device_${target.deviceId}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(if (online) EmeraldSignal else CrimsonAlert.copy(alpha = 0.75f))
                                                )
                                                Text(
                                                    text = status?.displayName?.ifBlank { target.displayName } ?: target.displayName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (isActive) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = "Active target",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }

                                        if (battPct != null) {
                                            val barTint = when {
                                                status.charging -> EmeraldSignal
                                                battPct <= 20 -> CrimsonAlert
                                                battPct <= 45 -> AmberReconnect
                                                else -> EmeraldSignal
                                            }
                                            androidx.compose.material3.LinearProgressIndicator(
                                                progress = { (battPct / 100f).coerceIn(0f, 1f) },
                                                color = barTint,
                                                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 4.dp)
                                                    .clip(RoundedCornerShape(99.dp))
                                            )
                                        }

                                        val summary = if (battPct != null) {
                                            val tempPart = if (status.tempC > 0f) {
                                                String.format(Locale.US, " • %.0f°C", status.tempC)
                                            } else ""
                                            val seenPart = if (freshness != null) " • $freshness" else ""
                                            "$battPct%${if (status.charging) "+" else ""}$tempPart$seenPart"
                                        } else if (online) {
                                            "Online${if (freshness != null) " • $freshness" else ""}"
                                        } else {
                                            "Offline${if (freshness != null) " • $freshness" else ""}"
                                        }
                                        Text(
                                            text = summary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            repeat(columns - rowTargets.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilledTonalButton(
                    onClick = { onBatchCommand(RemoteAction.PING, null) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_batch_ping")
                ) {
                    Icon(Icons.Rounded.NetworkPing, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Ping All", style = MaterialTheme.typography.labelSmall)
                }
                FilledTonalButton(
                    onClick = { onBatchCommand(RemoteAction.LOCATE_PING, null) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_batch_locate")
                ) {
                    Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Locate All", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onBatchCommand(RemoteAction.NAV_LOCK, null) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_batch_lock")
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Lock All", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onBatchCommand(RemoteAction.GUARD_MODE, "{\"enabled\":true,\"lens\":\"BACK\"}") },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_batch_guard")
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Guard All", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
