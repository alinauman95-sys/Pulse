package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SignalWifiOff
import androidx.compose.material.icons.rounded.Terminal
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.model.ConnectionEventRecord
import com.example.model.ConnectionEventType
import com.example.model.DeviceRole
import com.example.model.MqttLinkStatus
import com.example.model.PersistentStoreSnapshot
import com.example.ui.components.formatTimestampShort
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal

@Composable
fun TimelineSettingsScreen(
    snapshot: PersistentStoreSnapshot,
    mqttStatus: MqttLinkStatus,
    events: List<ConnectionEventRecord>,
    onToggleAutoReconnect: (Boolean) -> Unit,
    onForceReconnect: () -> Unit,
    onUpdateCustomBrokerUrl: (String) -> Boolean,
    onOpenTermuxGuide: () -> Unit,
    onResetOrUnpair: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showUnpairConfirm by remember { mutableStateOf(false) }
    var showBrokerDialog by remember { mutableStateOf(false) }
    var brokerDraft by remember(snapshot.customBrokerUrl) { mutableStateOf(snapshot.customBrokerUrl) }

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

                    InfoKeyValueRow("Broker", snapshot.effectiveBrokerUrl)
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
                        Text("Custom WSS Broker URL")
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

    if (showBrokerDialog) {
        AlertDialog(
            onDismissRequest = { showBrokerDialog = false },
            title = { Text("Custom Private WSS Broker") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter an encrypted wss:// endpoint (leave blank to use HiveMQ default). Both Controller & Target must share the same broker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = brokerDraft,
                        onValueChange = { brokerDraft = it.take(180) },
                        label = { Text("wss://broker.example.com:8884/mqtt") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_custom_broker_url")
                    )
                    TextButton(
                        onClick = {
                            if (onUpdateCustomBrokerUrl("")) {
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
                        if (onUpdateCustomBrokerUrl(brokerDraft)) {
                            showBrokerDialog = false
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_save_broker")
                ) {
                    Text("Save Broker")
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
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert)
                ) {
                    Text("Reset Pairing")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairConfirm = false }) {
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
        ConnectionEventType.BOOT_RECOVERY -> Icons.Rounded.PowerSettingsNew to Color(0xFF00E5FF)
        ConnectionEventType.LWT_OFFLINE -> Icons.Rounded.LinkOff to CrimsonAlert
        ConnectionEventType.NETWORK_DROP -> Icons.Rounded.SignalWifiOff to AmberReconnect
        ConnectionEventType.SERVICE_STARTED -> Icons.Rounded.Bolt to Color(0xFF00E5FF)
        ConnectionEventType.COMMAND_EXECUTED -> Icons.Rounded.CheckCircle to Color(0xFF00E5FF)
        ConnectionEventType.COMMAND_FAILED -> Icons.Rounded.LinkOff to CrimsonAlert
        ConnectionEventType.MOTION_DETECTED -> Icons.Rounded.Security to AmberReconnect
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
