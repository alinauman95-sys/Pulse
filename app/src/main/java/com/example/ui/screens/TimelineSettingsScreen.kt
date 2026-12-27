package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SignalWifiOff
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.AudioLoopClipDocument
import com.example.data.CloudUserProfile
import com.example.data.VaultSnapshotDocument
import com.example.model.AlertPreferences
import com.example.model.AudioLoopConfig
import com.example.model.ConnectionEventRecord
import com.example.model.ConnectionEventType
import com.example.model.ControllerSecurityConfig
import com.example.model.DeviceRole
import com.example.model.DiagnosticCheckItem
import com.example.model.MqttLinkStatus
import com.example.model.PersistentStoreSnapshot
import com.example.model.RetentionConfig
import com.example.system.AudioLoopRuntimeState
import com.example.ui.components.AlertPreferencesCard
import com.example.ui.components.AudioLoopSyncCard
import com.example.ui.components.CloudVaultSyncCard
import com.example.ui.components.DiagnosticsCard
import com.example.ui.components.RetentionRulesCard
import com.example.ui.components.formatTimestampShort
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal

@Composable
fun TimelineSettingsScreen(
    snapshot: PersistentStoreSnapshot,
    mqttStatus: MqttLinkStatus,
    events: List<ConnectionEventRecord>,
    onToggleAutoReconnect: (Boolean) -> Unit,
    onForceReconnect: () -> Unit,
    onUpdateCustomBrokerUrl: (String) -> Boolean,
    onUpdateControllerSecurity: (ControllerSecurityConfig) -> Unit,
    onSetControllerPasscode: (String) -> Result<ControllerSecurityConfig>,
    onClearControllerPasscode: () -> Unit,
    onRotateTargetPin: (String?) -> Unit,
    onOpenEncryptedBackup: () -> Unit,
    onOpenTermuxGuide: () -> Unit,
    onResetOrUnpair: () -> Unit,
    cloudUser: CloudUserProfile? = null,
    cloudVaultMeta: VaultSnapshotDocument? = null,
    cloudBusy: Boolean = false,
    onCloudSignIn: () -> Unit = {},
    onCloudSignOut: () -> Unit = {},
    onUploadCloudVault: (String) -> Unit = {},
    onRestoreCloudVault: (String) -> Unit = {},
    onDeleteCloudVault: () -> Unit = {},
    onUpdateBrokerConfig: ((primary: String, backups: List<String>, username: String, password: String) -> Boolean)? = null,
    onExportAuditReport: ((asJson: Boolean) -> Result<Uri>)? = null,
    onExportIncidentZip: (() -> Result<Uri>)? = null,
    diagnosticChecks: List<DiagnosticCheckItem> = emptyList(),
    onRunDiagnostics: () -> Unit = {},
    onUpdateRetentionConfig: (RetentionConfig) -> Unit = {},
    onRunRetentionCleanupNow: () -> Unit = {},
    onUpdateAlertPreferences: ((AlertPreferences) -> Unit)? = null,
    audioLoopRuntime: AudioLoopRuntimeState = AudioLoopRuntimeState(),
    audioLoopClips: List<AudioLoopClipDocument> = emptyList(),
    onUpdateAudioLoopConfig: ((AudioLoopConfig) -> Unit)? = null,
    onToggleAudioLoop: () -> Unit = {},
    onPlayAudioLoopClip: (AudioLoopClipDocument) -> Unit = {},
    onSaveAudioLoopClip: (AudioLoopClipDocument) -> Unit = {},
    onDeleteAudioLoopClip: (String) -> Unit = {},
    onPurgeExpiredAudioLoop: () -> Unit = {},
    onDeleteAllAudioLoop: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showUnpairConfirm by remember { mutableStateOf(false) }
    var showBrokerDialog by remember { mutableStateOf(false) }
    var showPasscodeDialog by remember { mutableStateOf(false) }
    var showRotatePinDialog by remember { mutableStateOf(false) }
    var passcodeDraft by remember { mutableStateOf("") }
    var passcodeError by remember { mutableStateOf<String?>(null) }
    var customNewPinDraft by remember { mutableStateOf("") }
    var brokerDraft by remember(snapshot.customBrokerUrl) { mutableStateOf(snapshot.customBrokerUrl) }
    var backupBrokersDraft by remember(snapshot.backupBrokerUrls) {
        mutableStateOf(snapshot.backupBrokerUrls.joinToString("\n"))
    }
    var brokerUserDraft by remember(snapshot.brokerUsername) { mutableStateOf(snapshot.brokerUsername) }
    var brokerPassDraft by remember(snapshot.brokerPassword) { mutableStateOf(snapshot.brokerPassword) }
    val security = snapshot.controllerSecurity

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
                .padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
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
                    Text("MQTT Broker & Auto-Reconnect", style = MaterialTheme.typography.titleLarge)

                    InfoKeyValueRow(
                        "Active Host",
                        mqttStatus.activeBrokerUrl.ifBlank { snapshot.effectiveBrokerUrl }
                    )
                    InfoKeyValueRow(
                        "Failover Brokers",
                        if (snapshot.backupBrokerUrls.isEmpty()) "None" else "${snapshot.backupBrokerUrls.size} configured"
                    )
                    InfoKeyValueRow(
                        "Broker Auth",
                        if (snapshot.brokerUsername.isBlank()) "Anonymous TLS" else "User: ${snapshot.brokerUsername}"
                    )
                    InfoKeyValueRow("Session Mode", "clean_session = false (Persistent)")
                    InfoKeyValueRow("Last Will (LWT)", "Retained OFFLINE presence")
                    InfoKeyValueRow("APK Version", "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
                    InfoKeyValueRow("Active Role", snapshot.role.name)
                    InfoKeyValueRow(
                        "Device_ID",
                        if (snapshot.role == DeviceRole.TARGET) snapshot.targetIdentity.deviceId
                        else snapshot.activeTarget?.deviceId.orEmpty()
                    )
                    InfoKeyValueRow("Auto-Reconnects", mqttStatus.totalReconnects.toString())

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Infinite Auto-Reconnect", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Exponential backoff starting at 3s across Wi-Fi/Mobile drops & reboots.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = snapshot.autoReconnectEnabled,
                            onCheckedChange = onToggleAutoReconnect,
                            modifier = Modifier.testTag("auto_reconnect_switch")
                        )
                    }

                    Button(
                        onClick = onForceReconnect,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("force_reconnect_button")
                    ) {
                        Icon(Icons.Rounded.Autorenew, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Reconnect MQTT Session Now")
                    }

                    OutlinedButton(
                        onClick = {
                            brokerDraft = snapshot.customBrokerUrl
                            backupBrokersDraft = snapshot.backupBrokerUrls.joinToString("\n")
                            brokerUserDraft = snapshot.brokerUsername
                            brokerPassDraft = snapshot.brokerPassword
                            showBrokerDialog = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_edit_broker")
                    ) {
                        Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Brokers, Failover & Auth")
                    }

                    OutlinedButton(
                        onClick = onOpenEncryptedBackup,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_timeline_encrypted_backup")
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Encrypted Backup / Transfer")
                    }

                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Battery Optimization Settings")
                    }
                }
            }

            // Security, Biometric Lock & PIN Rotation Card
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Security, App Lock & PIN Rotation", style = MaterialTheme.typography.titleLarge)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Controller App Lock", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (security.hasCustomPasscode) {
                                    "Requires Biometric, device lock, or custom App Lock PIN on launch."
                                } else {
                                    "Requires Biometric or device lock on Controller dashboard."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Switch(
                            checked = security.appLockEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateControllerSecurity(security.copy(appLockEnabled = enabled))
                            },
                            modifier = Modifier.testTag("switch_app_lock")
                        )
                    }

                    if (security.appLockEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-Prompt Biometric", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Automatically open fingerprint / face unlock when the lock screen appears.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.size(8.dp))
                            Switch(
                                checked = security.autoPromptBiometric,
                                onCheckedChange = { enabled ->
                                    onUpdateControllerSecurity(security.copy(autoPromptBiometric = enabled))
                                },
                                modifier = Modifier.testTag("switch_auto_prompt_biometric")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                passcodeDraft = ""
                                passcodeError = null
                                showPasscodeDialog = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("btn_set_app_lock_pin")
                        ) {
                            Icon(Icons.Rounded.PhonelinkLock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(if (security.hasCustomPasscode) "Change App PIN" else "Set App PIN")
                        }
                        if (security.hasCustomPasscode) {
                            OutlinedButton(
                                onClick = onClearControllerPasscode,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_clear_app_lock_pin")
                            ) {
                                Text("Clear PIN")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Confirm High-Risk Commands", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Require confirmation before Shell, Call, SMS, Wake/Unlock, or PIN Rotation.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Switch(
                            checked = security.confirmSensitiveCommands,
                            onCheckedChange = { enabled ->
                                onUpdateControllerSecurity(security.copy(confirmSensitiveCommands = enabled))
                            },
                            modifier = Modifier.testTag("switch_confirm_sensitive")
                        )
                    }

                    if (snapshot.role == DeviceRole.CONTROLLER && snapshot.activeTarget != null) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        OutlinedButton(
                            onClick = {
                                customNewPinDraft = ""
                                showRotatePinDialog = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("btn_rotate_target_pin")
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Rotate Active Target Secret PIN")
                        }
                    }

                    if (onExportAuditReport != null) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        Text("Redacted Audit Log Export", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Exports redacted connection timeline, commands, and telemetry without PINs or passwords.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onExportAuditReport(false).fold(
                                        onSuccess = { shareUri ->
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/csv"
                                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                                putExtra(Intent.EXTRA_SUBJECT, "PulseLink Audit Report (CSV)")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(send, "Share Audit CSV"))
                                            }.onFailure {
                                                Toast.makeText(context, "Unable to open share sheet", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onFailure = { err ->
                                            Toast.makeText(context, err.localizedMessage ?: "Export failed", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_export_audit_csv")
                            ) {
                                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Export CSV")
                            }
                            OutlinedButton(
                                onClick = {
                                    onExportAuditReport(true).fold(
                                        onSuccess = { shareUri ->
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/json"
                                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                                putExtra(Intent.EXTRA_SUBJECT, "PulseLink Audit Report (JSON)")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(send, "Share Audit JSON"))
                                            }.onFailure {
                                                Toast.makeText(context, "Unable to open share sheet", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onFailure = { err ->
                                            Toast.makeText(context, err.localizedMessage ?: "Export failed", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_export_audit_json")
                            ) {
                                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Export JSON")
                            }
                        }
                        if (onExportIncidentZip != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    onExportIncidentZip().fold(
                                        onSuccess = { shareUri ->
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/zip"
                                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                                putExtra(Intent.EXTRA_SUBJECT, "PulseLink Incident Report (ZIP)")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(send, "Share Incident ZIP"))
                                            }.onFailure {
                                                Toast.makeText(context, "Unable to open share sheet", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onFailure = { err ->
                                            Toast.makeText(context, err.localizedMessage ?: "Incident ZIP export failed", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_export_incident_zip")
                            ) {
                                Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Export Incident Report ZIP")
                            }
                        }
                    }
                }
            }

            if (onUpdateAlertPreferences != null) {
                AlertPreferencesCard(
                    preferences = snapshot.alertPreferences,
                    onUpdate = onUpdateAlertPreferences
                )
            }

            DiagnosticsCard(
                checks = diagnosticChecks,
                onRunCheck = onRunDiagnostics,
                onReconnectBroker = onForceReconnect
            )

            RetentionRulesCard(
                config = snapshot.retentionConfig,
                onUpdateConfig = onUpdateRetentionConfig,
                onCleanNow = onRunRetentionCleanupNow
            )

            CloudVaultSyncCard(
                cloudUser = cloudUser,
                vaultMeta = cloudVaultMeta,
                cloudBusy = cloudBusy,
                onSignIn = onCloudSignIn,
                onSignOut = onCloudSignOut,
                onUploadVault = onUploadCloudVault,
                onRestoreVault = onRestoreCloudVault,
                onDeleteVault = onDeleteCloudVault
            )

            if (onUpdateAudioLoopConfig != null) {
                AudioLoopSyncCard(
                    cloudUser = cloudUser,
                    config = snapshot.audioLoopConfig,
                    runtime = audioLoopRuntime,
                    clips = audioLoopClips,
                    onSignIn = onCloudSignIn,
                    onUpdateConfig = onUpdateAudioLoopConfig,
                    onToggleRecording = onToggleAudioLoop,
                    onPlayClip = onPlayAudioLoopClip,
                    onSaveClip = onSaveAudioLoopClip,
                    onDeleteClip = onDeleteAudioLoopClip,
                    onPurgeExpired = onPurgeExpiredAudioLoop,
                    onDeleteAll = onDeleteAllAudioLoop
                )
            }

            if (onUpdateAudioLoopConfig != null) {
                AudioLoopSyncCard(
                    cloudUser = cloudUser,
                    config = snapshot.audioLoopConfig,
                    runtime = audioLoopRuntime,
                    clips = audioLoopClips,
                    onSignIn = onCloudSignIn,
                    onUpdateConfig = onUpdateAudioLoopConfig,
                    onToggleRecording = onToggleAudioLoop,
                    onPlayClip = onPlayAudioLoopClip,
                    onSaveClip = onSaveAudioLoopClip,
                    onDeleteClip = onDeleteAudioLoopClip,
                    onPurgeExpired = onPurgeExpiredAudioLoop,
                    onDeleteAll = onDeleteAllAudioLoop
                )
            }

            // Timeline
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Connection & Recovery Timeline", style = MaterialTheme.typography.titleLarge)
                    if (events.isEmpty()) {
                        Text(
                            text = "No connection events recorded yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        events.take(20).forEach { evt ->
                            TimelineEventRow(evt)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenTermuxGuide,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                ) {
                    Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Termux Script")
                }

                OutlinedButton(
                    onClick = { showUnpairConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonAlert),
                    border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("unpair_button")
                ) {
                    Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Unpair / Reset")
                }
            }
        }
    }

    if (showPasscodeDialog) {
        AlertDialog(
            onDismissRequest = { showPasscodeDialog = false },
            title = { Text("Set App Lock PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter 4–16 digits or characters for fallback unlock on the Controller dashboard.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = passcodeDraft,
                        onValueChange = {
                            passcodeDraft = it.take(16)
                            passcodeError = null
                        },
                        label = { Text("App Lock PIN (4+ chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_app_lock_pin")
                    )
                    passcodeError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = CrimsonAlert)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetControllerPasscode(passcodeDraft).fold(
                            onSuccess = {
                                onUpdateControllerSecurity(
                                    snapshot.controllerSecurity.copy(appLockEnabled = true)
                                )
                                showPasscodeDialog = false
                            },
                            onFailure = { err ->
                                passcodeError = err.localizedMessage ?: "Invalid PIN"
                            }
                        )
                    },
                    enabled = passcodeDraft.trim().length >= 4,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_save_app_lock_pin")
                ) {
                    Text("Save & Enable Lock")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPasscodeDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showRotatePinDialog) {
        val targetName = snapshot.activeTarget?.displayName ?: "Target"
        AlertDialog(
            onDismissRequest = { showRotatePinDialog = false },
            title = { Text("Rotate Secret PIN ($targetName)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Sends a signed PIN_ROTATE command to $targetName. Both devices switch cleanly once Target ACKs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = customNewPinDraft,
                        onValueChange = { customNewPinDraft = it.take(32) },
                        label = { Text("Optional Custom PIN (blank = auto 12-char)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_rotate_target_pin")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRotatePinDialog = false
                        onRotateTargetPin(customNewPinDraft.trim().ifBlank { null })
                    },
                    enabled = customNewPinDraft.isBlank() || customNewPinDraft.trim().length >= 8,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_confirm_rotate_pin")
                ) {
                    Text(if (customNewPinDraft.isBlank()) "Auto-Generate & Rotate" else "Rotate PIN")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRotatePinDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showBrokerDialog) {
        AlertDialog(
            onDismissRequest = { showBrokerDialog = false },
            title = { Text("WSS Brokers, Failover & Auth") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Configure primary WSS broker, optional failover backup URLs, and optional MQTT 3.1.1 username/password.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    com.example.data.PairingStore.PUBLIC_BROKER_PRESETS.forEach { (label, url) ->
                        OutlinedButton(
                            onClick = {
                                if (brokerDraft.isBlank()) {
                                    brokerDraft = url
                                } else if (!brokerDraft.equals(url, ignoreCase = true) && !backupBrokersDraft.contains(url)) {
                                    backupBrokersDraft = if (backupBrokersDraft.isBlank()) url else "$backupBrokersDraft\n$url"
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Add/Use $label", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    OutlinedTextField(
                        value = brokerDraft,
                        onValueChange = { brokerDraft = it.take(180) },
                        label = { Text("Primary wss:// URL (blank = HiveMQ)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_custom_broker_url")
                    )
                    OutlinedTextField(
                        value = backupBrokersDraft,
                        onValueChange = { backupBrokersDraft = it.take(400) },
                        label = { Text("Failover Backup URLs (comma or newline)") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_backup_brokers")
                    )
                    OutlinedTextField(
                        value = brokerUserDraft,
                        onValueChange = { brokerUserDraft = it.take(80) },
                        label = { Text("MQTT Username (optional)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_broker_user")
                    )
                    OutlinedTextField(
                        value = brokerPassDraft,
                        onValueChange = { brokerPassDraft = it.take(120) },
                        label = { Text("MQTT Password (optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_broker_pass")
                    )
                    TextButton(
                        onClick = {
                            val ok = if (onUpdateBrokerConfig != null) {
                                onUpdateBrokerConfig("", emptyList(), "", "")
                            } else {
                                onUpdateCustomBrokerUrl("")
                            }
                            if (ok) {
                                showBrokerDialog = false
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_reset_broker")
                    ) {
                        Text("Reset to HiveMQ Default")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val backups = backupBrokersDraft
                            .split(',', '\n', ';')
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                        val ok = if (onUpdateBrokerConfig != null) {
                            onUpdateBrokerConfig(brokerDraft, backups, brokerUserDraft, brokerPassDraft)
                        } else {
                            onUpdateCustomBrokerUrl(brokerDraft)
                        }
                        if (ok) {
                            showBrokerDialog = false
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_save_broker")
                ) {
                    Text("Save Broker Config")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showBrokerDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showUnpairConfirm) {
        AlertDialog(
            onDismissRequest = { showUnpairConfirm = false },
            title = { Text(stringResource(R.string.unpair_confirm_title)) },
            text = { Text(stringResource(R.string.unpair_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showUnpairConfirm = false
                        onResetOrUnpair()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Reset Pairing")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showUnpairConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Keep Paired")
                }
            }
        )
    }
}

@Composable
private fun InfoKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun TimelineEventRow(event: ConnectionEventRecord) {
    val (icon, tint) = when (event.eventType) {
        ConnectionEventType.PAIRED -> Icons.Rounded.CheckCircle to EmeraldSignal
        ConnectionEventType.TARGET_ONLINE -> Icons.Rounded.CheckCircle to EmeraldSignal
        ConnectionEventType.RECONNECTED -> Icons.Rounded.Autorenew to EmeraldSignal
        ConnectionEventType.NETWORK_RESTORED -> Icons.Rounded.Wifi to EmeraldSignal
        ConnectionEventType.BOOT_RECOVERY -> Icons.Rounded.PowerSettingsNew to ElectricCyan
        ConnectionEventType.LWT_OFFLINE -> Icons.Rounded.LinkOff to CrimsonAlert
        ConnectionEventType.NETWORK_DROP -> Icons.Rounded.SignalWifiOff to AmberReconnect
        ConnectionEventType.SERVICE_STARTED -> Icons.Rounded.Bolt to ElectricCyan
        ConnectionEventType.COMMAND_EXECUTED -> Icons.Rounded.CheckCircle to ElectricCyan
        ConnectionEventType.COMMAND_FAILED -> Icons.Rounded.LinkOff to CrimsonAlert
        ConnectionEventType.MOTION_DETECTED -> Icons.Rounded.Security to AmberReconnect
        ConnectionEventType.LOW_BATTERY_PANIC -> Icons.Rounded.BatteryAlert to CrimsonAlert
        ConnectionEventType.GEOFENCE_ALERT -> Icons.Rounded.GpsFixed to CrimsonAlert
        ConnectionEventType.INTRUDER_ALERT -> Icons.Rounded.Security to CrimsonAlert
        ConnectionEventType.PIN_ROTATED -> Icons.Rounded.Key to EmeraldSignal
        ConnectionEventType.FILE_DROP -> Icons.Rounded.Description to ElectricCyan
        ConnectionEventType.SCREEN_CAST -> Icons.AutoMirrored.Rounded.ScreenShare to ElectricCyan
        ConnectionEventType.AUTOMATION_TRIGGERED -> Icons.Rounded.Bolt to EmeraldSignal
        ConnectionEventType.ACCESS_DENIED -> Icons.Rounded.Security to CrimsonAlert
        ConnectionEventType.BROKER_FAILOVER -> Icons.Rounded.Dns to AmberReconnect
        ConnectionEventType.NETWORK_CHANGE -> Icons.Rounded.SwapHoriz to AmberReconnect
        ConnectionEventType.SOS_TRIGGERED -> Icons.Rounded.Warning to CrimsonAlert
        ConnectionEventType.SOUND_ALERT -> Icons.Rounded.GraphicEq to AmberReconnect
        ConnectionEventType.PERMISSION_REVOKED -> Icons.Rounded.Shield to CrimsonAlert
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = tint.copy(alpha = 0.14f),
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(event.eventType.label, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = formatTimestampShort(event.timestampMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = event.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
