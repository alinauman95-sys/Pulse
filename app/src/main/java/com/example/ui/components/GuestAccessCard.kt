package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.SupervisorAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PairingStore
import com.example.model.AccessScopeProfile
import com.example.model.GuestAccessConfig
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuestAccessCard(
    guestAccess: GuestAccessConfig,
    deviceId: String,
    customBrokerUrl: String,
    sharedFolderUri: String,
    locationTrailMinutes: Int,
    onUpdateGuestConfig: (GuestAccessConfig) -> Result<GuestAccessConfig>,
    onSelectSharedFolderUri: (String) -> Unit,
    onSelectTrailMinutes: (Int) -> Unit,
    onCopyGuestCreds: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var enabledDraft by remember(guestAccess) { mutableStateOf(guestAccess.enabled) }
    var labelDraft by remember(guestAccess) { mutableStateOf(guestAccess.label.ifBlank { "Guest" }) }
    var pinDraft by remember(guestAccess) { mutableStateOf(guestAccess.guestPin) }
    var scopeDraft by remember(guestAccess) { mutableStateOf(guestAccess.scope) }
    var expiresAtDraft by remember(guestAccess) { mutableLongStateOf(guestAccess.expiresAtMs) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showGuestQrDialog by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            onSelectSharedFolderUri(uri.toString())
        }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                    Icon(Icons.Rounded.SupervisorAccount, contentDescription = null, tint = ElectricCyan)
                    Column {
                        Text("Scoped Guest Access", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (guestAccess.isCurrentlyActive()) {
                                "Active (${guestAccess.scope.label})"
                            } else {
                                "Issue a restricted secondary Guest PIN"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (guestAccess.isCurrentlyActive()) EmeraldSignal else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = enabledDraft,
                    onCheckedChange = { enabled ->
                        enabledDraft = enabled
                        if (enabled && pinDraft.length < 8) {
                            pinDraft = PairingStore.generateSecretPin()
                        }
                    },
                    modifier = Modifier.testTag("switch_guest_access")
                )
            }

            if (enabledDraft) {
                OutlinedTextField(
                    value = labelDraft,
                    onValueChange = { labelDraft = it.take(24) },
                    label = { Text("Guest Label") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_guest_label")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = pinDraft,
                        onValueChange = {
                            pinDraft = it.take(32)
                            errorMessage = null
                        },
                        label = { Text("Guest PIN (8+ chars)") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("input_guest_pin")
                    )
                    OutlinedButton(
                        onClick = {
                            pinDraft = PairingStore.generateSecretPin()
                            errorMessage = null
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_generate_guest_pin")
                    ) {
                        Text("Generate")
                    }
                }

                Text("Access Scope", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf(AccessScopeProfile.MONITOR_ONLY, AccessScopeProfile.STANDARD).forEach { profile ->
                        FilterChip(
                            selected = scopeDraft == profile,
                            onClick = { scopeDraft = profile },
                            label = { Text(profile.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("chip_guest_scope_${profile.name.lowercase()}")
                        )
                    }
                }
                Text(
                    text = scopeDraft.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text("Expiry Window", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val now = System.currentTimeMillis()
                    FilterChip(
                        selected = expiresAtDraft > now && (expiresAtDraft - now) <= 2 * 3600_000L,
                        onClick = { expiresAtDraft = System.currentTimeMillis() + 3600_000L },
                        label = { Text("1 Hour", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = expiresAtDraft > now && (expiresAtDraft - now) > 2 * 3600_000L,
                        onClick = { expiresAtDraft = System.currentTimeMillis() + 24 * 3600_000L },
                        label = { Text("24 Hours", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = expiresAtDraft <= 0L,
                        onClick = { expiresAtDraft = 0L },
                        label = { Text("No Expiry", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }

                errorMessage?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = CrimsonAlert)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val next = GuestAccessConfig(
                                enabled = enabledDraft,
                                guestPin = pinDraft.trim(),
                                scope = scopeDraft,
                                expiresAtMs = expiresAtDraft,
                                label = labelDraft.trim().ifBlank { "Guest" }
                            )
                            onUpdateGuestConfig(next).onFailure { err ->
                                errorMessage = err.localizedMessage ?: "Invalid guest settings"
                            }.onSuccess {
                                errorMessage = null
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("btn_save_guest_access")
                    ) {
                        Text("Save Guest Access")
                    }

                    if (guestAccess.isCurrentlyActive()) {
                        OutlinedButton(
                            onClick = { showGuestQrDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("btn_show_guest_qr")
                        ) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Guest QR")
                        }
                    }
                }
            } else if (guestAccess.enabled) {
                Button(
                    onClick = {
                        onUpdateGuestConfig(guestAccess.copy(enabled = false))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("btn_save_guest_access")
                ) {
                    Text("Disable Guest Access")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            // Play-compliant SAF Shared Folder selector
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.FolderShared, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Shared SAF Folder (LAN & Browse)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (sharedFolderUri.isBlank()) {
                            "Default: App Drops & Incident Clips only"
                        } else {
                            "Shared: ${Uri.parse(sharedFolderUri).lastPathSegment ?: sharedFolderUri}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { folderPicker.launch(null) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_pick_shared_folder")
                ) {
                    Text(if (sharedFolderUri.isBlank()) "Select Folder" else "Change Folder")
                }
                if (sharedFolderUri.isNotBlank()) {
                    OutlinedButton(
                        onClick = { onSelectSharedFolderUri("") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_clear_shared_folder")
                    ) {
                        Text("Clear")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            // Target Background Location Trail Interval
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Route, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text("Periodic Location Trail", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (locationTrailMinutes <= 0) {
                            "Off — location is fetched only on demand or panic"
                        } else {
                            "Reports signed fix every $locationTrailMinutes min while armed"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(0 to "Off", 5 to "5 min", 15 to "15 min", 30 to "30 min").forEach { (mins, label) ->
                    FilterChip(
                        selected = locationTrailMinutes == mins,
                        onClick = { onSelectTrailMinutes(mins) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_trail_interval_$mins")
                    )
                }
            }
        }
    }

    if (showGuestQrDialog && guestAccess.isCurrentlyActive()) {
        val guestName = "${guestAccess.label.ifBlank { "Guest" }}@Target"
        val guestQrPayload = remember(deviceId, guestAccess.guestPin, guestName, customBrokerUrl) {
            PairingStore.buildQrPayload(deviceId, guestAccess.guestPin, guestName, customBrokerUrl)
        }
        AlertDialog(
            onDismissRequest = { showGuestQrDialog = false },
            title = { Text("Guest Pairing QR (${guestAccess.scope.label})") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    QrCodeMatrixCard(payload = guestQrPayload)
                    Text(
                        text = "Device_ID: $deviceId\nGuest PIN: ${guestAccess.guestPin}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCopyGuestCreds("Device_ID: $deviceId\nGuest_PIN: ${guestAccess.guestPin}")
                        showGuestQrDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Copy Guest Credentials")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showGuestQrDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Close")
                }
            }
        )
    }
}
