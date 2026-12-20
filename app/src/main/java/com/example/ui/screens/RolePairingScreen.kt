package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPasteGo
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PairingStore
import com.example.model.PersistentStoreSnapshot
import com.example.ui.components.HeroTelemetryBanner
import com.example.ui.components.QrScannerDialog

@Composable
fun RolePairingScreen(
    snapshot: PersistentStoreSnapshot,
    onPairNewTarget: (deviceId: String, secretPin: String, displayName: String) -> Boolean,
    onPairFromQr: (String) -> Boolean,
    onSelectSavedTarget: (String) -> Unit,
    onActivateTargetMode: () -> Unit,
    onUpdateTargetIdentity: (deviceId: String, secretPin: String, displayName: String) -> Unit,
    onOpenTermuxGuide: () -> Unit,
    modifier: Modifier = Modifier
) {
    var deviceIdInput by remember { mutableStateOf("") }
    var secretPinInput by remember { mutableStateOf("") }
    var nicknameInput by remember { mutableStateOf("") }
    var pinVisible by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var showPasteUriDialog by remember { mutableStateOf(false) }
    var pasteUriDraft by remember { mutableStateOf("") }
    var showCustomizeTargetDialog by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            HeroTelemetryBanner(
                badgeText = "MQTT WSS • PERSISTENT SESSION",
                title = "Pair New Device",
                subtitle = "Enter Device_ID & Secret_PIN once or scan QR. Future launches open straight to Control Dashboard."
            )

            // 1. Controller Pairing Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.48f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.PhonelinkSetup,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.role_controller_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = stringResource(R.string.role_controller_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showQrScanner = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.25f)
                                .heightIn(min = 50.dp)
                                .testTag("scan_qr_button")
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Scan QR")
                        }
                        OutlinedButton(
                            onClick = {
                                pasteUriDraft = ""
                                showPasteUriDialog = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("paste_qr_uri_button")
                        ) {
                            Icon(Icons.Rounded.ContentPasteGo, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Paste URI")
                        }
                    }

                    OutlinedTextField(
                        value = deviceIdInput,
                        onValueChange = { deviceIdInput = it.trim().take(48) },
                        label = { Text("Target Device_ID") },
                        placeholder = { Text("e.g. PL-8F3A9C21") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pair_device_id_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = secretPinInput,
                            onValueChange = { secretPinInput = it.trim().take(32) },
                            label = { Text("Secret_PIN") },
                            placeholder = { Text("8+ chars") },
                            singleLine = true,
                            visualTransformation = if (pinVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                androidx.compose.material3.IconButton(onClick = { pinVisible = !pinVisible }) {
                                    Icon(
                                        imageVector = if (pinVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (pinVisible) "Hide Secret PIN" else "Show Secret PIN"
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pair_secret_pin_input")
                        )
                        OutlinedTextField(
                            value = nicknameInput,
                            onValueChange = { nicknameInput = it.take(40) },
                            label = { Text("Label (Optional)") },
                            placeholder = { Text("Desk Phone") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pair_nickname_input")
                        )
                    }

                    Button(
                        onClick = {
                            onPairNewTarget(
                                deviceIdInput,
                                secretPinInput,
                                nicknameInput.ifBlank { deviceIdInput }
                            )
                        },
                        enabled = deviceIdInput.trim().length >= 4 && secretPinInput.trim().length >= PairingStore.MIN_PIN_LENGTH,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("pair_submit_button")
                    ) {
                        Icon(Icons.Rounded.Link, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Save & Open Control Dashboard")
                    }
                }
            }

            // 2. Target Phone Card
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Radar,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.role_target_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = stringResource(R.string.role_target_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Device_ID: ${snapshot.targetIdentity.deviceId}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Text(
                                    text = "Secret_PIN: ${snapshot.targetIdentity.secretPin}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            TextButton(
                                onClick = { showCustomizeTargetDialog = true },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Customize")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onActivateTargetMode,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .testTag("start_target_button")
                        ) {
                            Icon(Icons.Rounded.Radar, contentDescription = null)
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Arm Target", fontWeight = FontWeight.SemiBold)
                        }

                        OutlinedButton(
                            onClick = onOpenTermuxGuide,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .heightIn(min = 52.dp)
                                .testTag("open_termux_setup_button")
                        ) {
                            Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Termux")
                        }
                    }
                }
            }

            // 3. Previously Saved Devices (if adding a second phone)
            if (snapshot.savedTargets.isNotEmpty()) {
                Text(
                    text = "Saved Target Devices",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                snapshot.savedTargets.forEach { device ->
                    OutlinedButton(
                        onClick = { onSelectSavedTarget(device.deviceId) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                    ) {
                        Text("Open Dashboard: ${device.displayName} (${device.deviceId})")
                    }
                }
            }
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onQrScanned = { raw ->
                showQrScanner = false
                onPairFromQr(raw)
            },
            onDismiss = { showQrScanner = false }
        )
    }

    if (showPasteUriDialog) {
        AlertDialog(
            onDismissRequest = { showPasteUriDialog = false },
            title = { Text("Paste Pairing URI") },
            text = {
                OutlinedTextField(
                    value = pasteUriDraft,
                    onValueChange = { pasteUriDraft = it.take(400) },
                    label = { Text("pulselink://pair?id=...&pin=...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_paste_qr_uri")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (onPairFromQr(pasteUriDraft.trim())) {
                            showPasteUriDialog = false
                        }
                    },
                    enabled = pasteUriDraft.trim().isNotEmpty(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_paste_qr_uri_button")
                ) {
                    Text("Pair Device")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPasteUriDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCustomizeTargetDialog) {
        CustomizeTargetCredentialsDialog(
            currentDeviceId = snapshot.targetIdentity.deviceId,
            currentPin = snapshot.targetIdentity.secretPin,
            currentName = snapshot.targetIdentity.displayName,
            onSave = { id, pin, name ->
                onUpdateTargetIdentity(id, pin, name)
                showCustomizeTargetDialog = false
            },
            onDismiss = { showCustomizeTargetDialog = false }
        )
    }
}

@Composable
fun CustomizeTargetCredentialsDialog(
    currentDeviceId: String,
    currentPin: String,
    currentName: String,
    onSave: (String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var draftId by remember(currentDeviceId) { mutableStateOf(currentDeviceId) }
    var draftPin by remember(currentPin) { mutableStateOf(currentPin) }
    var draftName by remember(currentName) { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Target Device_ID & Secret_PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = draftId,
                    onValueChange = { draftId = it.trim().take(48) },
                    label = { Text("Device_ID") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = draftPin,
                    onValueChange = { draftPin = it.trim().take(32) },
                    label = { Text("Secret_PIN") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(48) },
                    label = { Text("Device Display Name") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(draftId, draftPin, draftName) },
                enabled = draftId.trim().length >= 4 && draftPin.trim().length >= PairingStore.MIN_PIN_LENGTH,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Save Permanently")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}
