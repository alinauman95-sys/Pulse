package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CameraLensOption
import com.example.model.CustomMacroStep
import com.example.model.GuardSensitivity
import com.example.model.MirroredNotification
import com.example.model.RemoteAction
import com.example.model.RingerModeOption
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal
import com.example.viewmodel.ControllerLiveState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MotionGuardCard(
    liveState: ControllerLiveState,
    onToggleGuard: () -> Unit,
    onSelectLens: (CameraLensOption) -> Unit,
    onSelectSensitivity: (GuardSensitivity) -> Unit,
    onToggleSiren: () -> Unit
) {
    val armed = liveState.guardArmed
    val alert = liveState.latestMotionAlert
    val alertBitmap = remember(alert?.id) {
        alert?.jpegBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (armed) 1.5.dp else 1.dp,
            color = if (armed) AmberReconnect.copy(alpha = 0.75f)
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (armed) Icons.Rounded.Security else Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = if (armed) AmberReconnect else MaterialTheme.colorScheme.primary
                    )
                    Text("Security Guard Mode", style = MaterialTheme.typography.titleLarge)
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = (if (armed) AmberReconnect else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (armed) "ARMED" else "STANDBY",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (armed) AmberReconnect else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = liveState.guardStatusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CameraLensOption.entries.forEach { lens ->
                    val selected = liveState.guardLens == lens
                    OutlinedButton(
                        onClick = { onSelectLens(lens) },
                        colors = if (selected) {
                            ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        } else ButtonDefaults.outlinedButtonColors(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                    ) {
                        Text(lens.label, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Button(
                    onClick = onToggleGuard,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (armed) CrimsonAlert else MaterialTheme.colorScheme.primary,
                        contentColor = if (armed) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_guard")
                ) {
                    Text(if (armed) "Disarm Guard" else "Arm Guard")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                GuardSensitivity.entries.forEach { sensitivity ->
                    val selected = liveState.guardSensitivity == sensitivity
                    OutlinedButton(
                        onClick = { onSelectSensitivity(sensitivity) },
                        colors = if (selected) {
                            ButtonDefaults.outlinedButtonColors(
                                containerColor = AmberReconnect.copy(alpha = 0.16f),
                                contentColor = AmberReconnect
                            )
                        } else ButtonDefaults.outlinedButtonColors(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_guard_sensitivity_${sensitivity.name.lowercase()}")
                    ) {
                        Text("Sens: ${sensitivity.label}", style = MaterialTheme.typography.labelSmall)
                    }
                }
                FilledTonalButton(
                    onClick = onToggleSiren,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (liveState.guardSirenOnMotion) {
                            CrimsonAlert.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (liveState.guardSirenOnMotion) {
                            CrimsonAlert
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_guard_siren")
                ) {
                    Icon(
                        imageVector = if (liveState.guardSirenOnMotion) {
                            Icons.Rounded.NotificationsActive
                        } else {
                            Icons.Rounded.NotificationsOff
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        if (liveState.guardSirenOnMotion) "Siren + Strobe ON" else "Silent Alert",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            if (alert != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CrimsonAlert.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Motion Alert (${alert.scorePct}% change • ${alert.lens.label} • ${formatTimestampShort(alert.capturedAtMs)})",
                            style = MaterialTheme.typography.labelMedium,
                            color = CrimsonAlert,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (alertBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Image(
                                    bitmap = alertBitmap.asImageBitmap(),
                                    contentDescription = "Captured motion alert frame",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MirroredNotificationsCard(
    notifications: List<MirroredNotification>,
    onCopyOtp: (String) -> Unit,
    onDismissNotification: (MirroredNotification) -> Unit,
    onClearAll: () -> Unit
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Mirrored Notifications", style = MaterialTheme.typography.titleLarge)
                }
                if (notifications.isNotEmpty()) {
                    TextButton(
                        onClick = onClearAll,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Clear")
                    }
                }
            }

            if (notifications.isEmpty()) {
                Text(
                    text = "Enable Notification Access on Target phone to mirror incoming alerts & OTP codes here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                notifications.take(6).forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${item.appName} • ${formatTimestampShort(item.postedAtMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(
                                    onClick = { onDismissNotification(item) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("btn_dismiss_notif_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MarkEmailRead,
                                        contentDescription = "Dismiss notification on Target"
                                    )
                                }
                            }
                            if (item.title.isNotBlank()) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (item.text.isNotBlank()) {
                                Text(
                                    text = item.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!item.otpCode.isNullOrBlank()) {
                                FilledTonalButton(
                                    onClick = { onCopyOtp(item.otpCode) },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = EmeraldSignal.copy(alpha = 0.2f),
                                        contentColor = EmeraldSignal
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("btn_copy_otp_${item.id}")
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Copy OTP: ${item.otpCode}", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class MacroPresetOption(
    val label: String,
    val action: RemoteAction,
    val payload: String = ""
)

private val MACRO_PRESET_OPTIONS = listOf(
    MacroPresetOption("Flashlight On", RemoteAction.TORCH_ON),
    MacroPresetOption("Flashlight Off", RemoteAction.TORCH_OFF),
    MacroPresetOption("Ring Silent", RemoteAction.RINGER_MODE, RingerModeOption.SILENT.name),
    MacroPresetOption("Ring Vibrate", RemoteAction.RINGER_MODE, RingerModeOption.VIBRATE.name),
    MacroPresetOption("Ring Normal", RemoteAction.RINGER_MODE, RingerModeOption.NORMAL.name),
    MacroPresetOption("Volume 0%", RemoteAction.VOLUME_SET, "0"),
    MacroPresetOption("Volume 50%", RemoteAction.VOLUME_SET, "50"),
    MacroPresetOption("Volume 90%", RemoteAction.VOLUME_SET, "90"),
    MacroPresetOption("Loud Alarm", RemoteAction.FIND_RING_START),
    MacroPresetOption("Stop Alarm", RemoteAction.FIND_RING_STOP),
    MacroPresetOption("Locate Target", RemoteAction.LOCATE_PING),
    MacroPresetOption("Lock Screen", RemoteAction.NAV_LOCK),
    MacroPresetOption("Wake / Unlock", RemoteAction.WAKE_SCREEN),
    MacroPresetOption("Play / Pause", RemoteAction.MEDIA_PLAY_PAUSE),
    MacroPresetOption("Arm Guard", RemoteAction.GUARD_MODE, "{\"enabled\":true,\"lens\":\"BACK\"}")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomMacroBuilderDialog(
    onSave: (name: String, steps: List<CustomMacroStep>) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var ttsLine by remember { mutableStateOf("") }
    val steps = remember { mutableStateListOf<Pair<String, CustomMacroStep>>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Custom Macro") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(32) },
                    label = { Text("Macro Name") },
                    placeholder = { Text("e.g. Work Mode") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_custom_macro_name")
                )

                Text(
                    text = "Tap actions to append (${steps.size}/6 steps):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MACRO_PRESET_OPTIONS.forEach { opt ->
                        OutlinedButton(
                            onClick = {
                                if (steps.size < 6) {
                                    steps.add(opt.label to CustomMacroStep(opt.action, opt.payload))
                                }
                            },
                            enabled = steps.size < 6,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(opt.label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = ttsLine,
                        onValueChange = { ttsLine = it.take(180) },
                        label = { Text("Optional TTS Speech Step") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = {
                            if (steps.size < 6 && ttsLine.isNotBlank()) {
                                val text = ttsLine.trim()
                                steps.add("Speak: ${text.take(16)}" to CustomMacroStep(RemoteAction.TTS_SPEAK, text))
                                ttsLine = ""
                            }
                        },
                        enabled = steps.size < 6 && ttsLine.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Add")
                    }
                }

                if (steps.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        steps.forEachIndexed { idx, (label, _) ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${idx + 1}. $label",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { steps.removeAt(idx) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove step")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(name, steps.map { it.second })
                },
                enabled = name.trim().length >= 2 && steps.isNotEmpty(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("btn_save_custom_macro")
            ) {
                Text("Save Macro")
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
