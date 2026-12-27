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
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPasteGo
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AlertPreferences
import com.example.model.ClipboardHistoryItem
import com.example.model.GeofenceZone
import com.example.model.TargetPermissionSnapshot
import com.example.model.UptimeDigestSummary
import com.example.mqtt.ClipboardHistoryManager
import com.example.mqtt.PermissionHealthEvaluator
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.util.Locale

@Composable
fun PermissionWatchdogBanner(
    revokedPermissions: List<String>,
    snapshot: TargetPermissionSnapshot?,
    modifier: Modifier = Modifier
) {
    val missingNow = remember(snapshot) {
        snapshot?.let { PermissionHealthEvaluator.listMissing(it) }.orEmpty()
    }
    if (revokedPermissions.isEmpty() && missingNow.isEmpty()) return

    val isRevoked = revokedPermissions.isNotEmpty()
    val accent = if (isRevoked) CrimsonAlert else AmberReconnect
    val title = if (isRevoked) {
        "Permission Revoked on Target"
    } else {
        "Target Permission Watchdog"
    }
    val detail = if (isRevoked) {
        "Revoked since last check: ${revokedPermissions.joinToString(", ")}. Some guards or remote controls may pause."
    } else {
        "Not currently granted: ${missingNow.joinToString(", ")}."
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.12f)),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("card_permission_watchdog")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = title,
                tint = accent,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundGuardCard(
    armed: Boolean,
    statusMessage: String,
    onToggleSoundGuard: (enabled: Boolean, thresholdDb: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var thresholdDb by remember { mutableIntStateOf(78) }
    val accent = if (armed) AmberReconnect else MaterialTheme.colorScheme.primary

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (armed) 1.5.dp else 1.dp,
            color = if (armed) AmberReconnect.copy(alpha = 0.72f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = modifier.fillMaxWidth()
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
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = accent)
                    Text("Ambient Sound Guard", style = MaterialTheme.typography.titleLarge)
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = (if (armed) AmberReconnect else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (armed) "LISTENING" else "STANDBY",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (armed) AmberReconnect else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(65 to "Sensitive (65 dB)", 78 to "Balanced (78 dB)", 88 to "Loud (88 dB)").forEach { (db, label) ->
                    val selected = thresholdDb == db
                    OutlinedButton(
                        onClick = {
                            thresholdDb = db
                            if (armed) {
                                onToggleSoundGuard(true, db)
                            }
                        },
                        colors = if (selected) {
                            ButtonDefaults.outlinedButtonColors(
                                containerColor = AmberReconnect.copy(alpha = 0.16f),
                                contentColor = AmberReconnect
                            )
                        } else ButtonDefaults.outlinedButtonColors(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_sound_guard_db_$db")
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Button(
                onClick = { onToggleSoundGuard(!armed, thresholdDb) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (armed) CrimsonAlert else MaterialTheme.colorScheme.primary,
                    contentColor = if (armed) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("btn_toggle_sound_guard")
            ) {
                Text(if (armed) "Disarm Sound Guard" else "Arm Sound Guard (≥$thresholdDb dB)")
            }
        }
    }
}

@Composable
fun ClipboardHistoryCard(
    pulledClipboard: String,
    history: List<ClipboardHistoryItem>,
    onPushClipboard: (String) -> Unit,
    onPullClipboard: () -> Unit,
    onCopyLocal: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var pushDraft by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    val filtered = remember(history, searchQuery) {
        ClipboardHistoryManager.filter(history, searchQuery)
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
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
                    Icon(Icons.Rounded.ContentPasteGo, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Clipboard Sync & History", style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    text = "${history.size}/10",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (pulledClipboard.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ElectricCyan.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Latest Target: $pulledClipboard",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onCopyLocal(pulledClipboard) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_copy_latest_clipboard")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Target clipboard")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = pushDraft,
                onValueChange = { pushDraft = it.take(1_000) },
                label = { Text("Text to send to Target clipboard") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input_clipboard_push")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (pushDraft.isNotBlank()) {
                            onPushClipboard(pushDraft)
                            pushDraft = ""
                        }
                    },
                    enabled = pushDraft.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_clipboard_push_send")
                ) {
                    Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Push")
                }
                FilledTonalButton(
                    onClick = onPullClipboard,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_clipboard_pull_sync")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Pull Target")
                }
            }

            if (history.size >= 2) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it.take(60) },
                    label = { Text("Search history") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_clipboard_search")
                )
            }

            if (filtered.isEmpty()) {
                Text(
                    text = if (history.isEmpty()) "No clipboard items synced yet." else "No matching clipboard entries.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                filtered.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.source} • ${formatTimestampShort(item.timestampMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onCopyLocal(item.text) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy item locally")
                            }
                            IconButton(
                                onClick = { onPushClipboard(item.text) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.Upload, contentDescription = "Push item to Target")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiZoneGeofenceCard(
    zones: List<GeofenceZone>,
    zoneStates: Map<String, Boolean>,
    hasLocationFix: Boolean,
    onAddZone: (name: String, radiusMeters: Int) -> Unit,
    onToggleZone: (String) -> Unit,
    onDeleteZone: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var nameDraft by remember { mutableStateOf("") }
    var radiusDraft by remember { mutableIntStateOf(500) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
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
                    Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Multi-Zone Geofences", style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    text = "${zones.size}/8",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedTextField(
                value = nameDraft,
                onValueChange = { nameDraft = it.take(28) },
                label = { Text("Zone name (Home, Office, School...)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input_geofence_zone_name")
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(200 to "200m", 500 to "500m", 1000 to "1km").forEach { (meters, label) ->
                    val selected = radiusDraft == meters
                    OutlinedButton(
                        onClick = { radiusDraft = meters },
                        colors = if (selected) {
                            ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        } else ButtonDefaults.outlinedButtonColors(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_zone_radius_$meters")
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
                FilledTonalButton(
                    onClick = {
                        onAddZone(nameDraft, radiusDraft)
                        nameDraft = ""
                    },
                    enabled = hasLocationFix && nameDraft.trim().isNotEmpty() && zones.size < 8,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_add_geofence_zone")
                ) {
                    Icon(Icons.Rounded.AddLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Save Here", style = MaterialTheme.typography.labelSmall)
                }
            }

            if (!hasLocationFix && zones.isEmpty()) {
                Text(
                    text = "Tap Locate Target first to capture coordinates for a new safe zone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            zones.forEach { zone ->
                val inside = zoneStates[zone.id]
                val pillColor = when (inside) {
                    true -> EmeraldSignal
                    false -> CrimsonAlert
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val pillLabel = when (inside) {
                    true -> "INSIDE"
                    false -> "OUTSIDE"
                    null -> "PENDING"
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = zone.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    shape = RoundedCornerShape(99.dp),
                                    color = pillColor.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = pillLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pillColor,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.4f, %.4f • %dm radius",
                                    zone.centerLat,
                                    zone.centerLon,
                                    zone.radiusMeters
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = zone.enabled,
                            onCheckedChange = { onToggleZone(zone.id) },
                            modifier = Modifier.testTag("switch_zone_${zone.id}")
                        )
                        IconButton(
                            onClick = { onDeleteZone(zone.id) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_delete_zone_${zone.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete zone ${zone.name}"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AlertPreferencesCard(
    preferences: AlertPreferences,
    onUpdate: (AlertPreferences) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Alert Priority & Quiet Hours", style = MaterialTheme.typography.titleLarge)
            }

            Text(
                text = "Critical SOS & Intruder alerts always break through Quiet Hours.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Quiet Hours", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = String.format(
                            Locale.US,
                            "Active %02d:%02d – %02d:%02d",
                            preferences.quietStartHour,
                            preferences.quietStartMinute,
                            preferences.quietEndHour,
                            preferences.quietEndMinute
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = preferences.quietHoursEnabled,
                    onCheckedChange = { onUpdate(preferences.copy(quietHoursEnabled = it)) },
                    modifier = Modifier.testTag("switch_quiet_hours")
                )
            }

            if (preferences.quietHoursEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HourStepper(
                        label = "Start",
                        hour = preferences.quietStartHour,
                        onChange = { onUpdate(preferences.copy(quietStartHour = (it + 24) % 24)) },
                        modifier = Modifier.weight(1f),
                        tagPrefix = "quiet_start"
                    )
                    HourStepper(
                        label = "End",
                        hour = preferences.quietEndHour,
                        onChange = { onUpdate(preferences.copy(quietEndHour = (it + 24) % 24)) },
                        modifier = Modifier.weight(1f),
                        tagPrefix = "quiet_end"
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            AlertToggleRow(
                title = "Vibrate on Critical (SOS / Intruder)",
                checked = preferences.vibrateOnCritical,
                onCheckedChange = { onUpdate(preferences.copy(vibrateOnCritical = it)) },
                testTag = "switch_alert_crit_vibrate"
            )
            AlertToggleRow(
                title = "Sound on Warning (Motion / Sound / Fence)",
                checked = preferences.soundOnWarning,
                onCheckedChange = { onUpdate(preferences.copy(soundOnWarning = it)) },
                testTag = "switch_alert_warn_sound"
            )
            AlertToggleRow(
                title = "Vibrate on Warning",
                checked = preferences.vibrateOnWarning,
                onCheckedChange = { onUpdate(preferences.copy(vibrateOnWarning = it)) },
                testTag = "switch_alert_warn_vibrate"
            )
            AlertToggleRow(
                title = "Sound on Info (Network / Status)",
                checked = preferences.soundOnInfo,
                onCheckedChange = { onUpdate(preferences.copy(soundOnInfo = it)) },
                testTag = "switch_alert_info_sound"
            )
            AlertToggleRow(
                title = "Suppress Info during Quiet Hours",
                checked = preferences.suppressInfoInQuietHours,
                onCheckedChange = { onUpdate(preferences.copy(suppressInfoInQuietHours = it)) },
                testTag = "switch_alert_suppress_info"
            )
        }
    }
}

@Composable
private fun HourStepper(
    label: String,
    hour: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    tagPrefix: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = { onChange(hour - 1) },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("btn_${tagPrefix}_minus")
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label hour")
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    String.format(Locale.US, "%02d:00", hour),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            IconButton(
                onClick = { onChange(hour + 1) },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("btn_${tagPrefix}_plus")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase $label hour")
            }
        }
    }
}

@Composable
private fun AlertToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UptimeDigestCard(
    digest: UptimeDigestSummary,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uptimeTint = when {
        digest.uptimePct >= 98f -> EmeraldSignal
        digest.uptimePct >= 90f -> AmberReconnect
        else -> CrimsonAlert
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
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
                    Icon(Icons.Rounded.Insights, contentDescription = null, tint = uptimeTint)
                    Text("24h Uptime & Drain Digest", style = MaterialTheme.typography.titleLarge)
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_refresh_uptime_digest")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh 24h digest")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                DigestStatTile(
                    label = "Uptime",
                    value = String.format(Locale.US, "%.1f%%", digest.uptimePct),
                    accent = uptimeTint
                )
                DigestStatTile(
                    label = "Drops",
                    value = digest.disconnectCount.toString(),
                    accent = if (digest.disconnectCount == 0) EmeraldSignal else AmberReconnect
                )
                DigestStatTile(
                    label = "Drain Rate",
                    value = String.format(Locale.US, "%.1f%%/hr", digest.batteryDrainPctPerHour),
                    accent = ElectricCyan
                )
                DigestStatTile(
                    label = "Peak Temp",
                    value = if (digest.peakTempC > 0f) String.format(Locale.US, "%.1f°C", digest.peakTempC) else "—",
                    accent = if (digest.peakTempC >= 43f) CrimsonAlert else ElectricCyan
                )
                DigestStatTile(
                    label = "Min Battery",
                    value = if (digest.minBatteryPct >= 0) "${digest.minBatteryPct}%" else "—",
                    accent = if (digest.minBatteryPct in 0..15) CrimsonAlert else EmeraldSignal
                )
                DigestStatTile(
                    label = "Top Alert",
                    value = digest.topAlertLabel,
                    accent = if (digest.topAlertLabel == "None") EmeraldSignal else AmberReconnect
                )
            }

            Text(
                text = "Computed from ${digest.sampleCount} telemetry samples in the last 24 hours.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DigestStatTile(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
