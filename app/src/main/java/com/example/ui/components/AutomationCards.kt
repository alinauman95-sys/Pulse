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
import androidx.compose.material.icons.automirrored.rounded.Send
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
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Switch
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.FileProvider
import com.example.data.BackupCrypto
import com.example.model.BackupImportSummary
import com.example.model.CameraLensOption
import com.example.model.CustomMacroStep
import com.example.model.EncryptedDropEntry
import com.example.model.GeofenceConfig
import com.example.model.GuardSensitivity
import com.example.model.MirroredNotification
import com.example.model.RemoteAction
import com.example.model.RemoteAppInfo
import com.example.model.RingerModeOption
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal
import com.example.viewmodel.ControllerLiveState
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MotionGuardCard(
    liveState: ControllerLiveState,
    onToggleGuard: () -> Unit,
    onSelectLens: (CameraLensOption) -> Unit,
    onSelectSensitivity: (GuardSensitivity) -> Unit,
    onToggleSiren: () -> Unit,
    onToggleNightFlash: () -> Unit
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
                val flashSupported = liveState.guardLens == CameraLensOption.BACK
                FilledTonalButton(
                    onClick = onToggleNightFlash,
                    enabled = flashSupported,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (liveState.guardNightFlash && flashSupported) {
                            AmberReconnect.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (liveState.guardNightFlash && flashSupported) {
                            AmberReconnect
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_guard_night_flash")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FlashlightOn,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        if (!flashSupported) "Night Flash (Back)"
                        else if (liveState.guardNightFlash) "Night Flash ON"
                        else "Night Flash Off",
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MirroredNotificationsCard(
    notifications: List<MirroredNotification>,
    onCopyOtp: (String) -> Unit,
    onDismissNotification: (MirroredNotification) -> Unit,
    onClearAll: () -> Unit,
    onReplyNotification: (MirroredNotification, String) -> Unit = { _, _ -> },
    onTriggerAction: (MirroredNotification, String) -> Unit = { _, _ -> }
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
                            if (item.quickActions.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    item.quickActions.take(3).forEachIndexed { idx, actionLabel ->
                                        OutlinedButton(
                                            onClick = { onTriggerAction(item, actionLabel) },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("btn_notif_action_${item.id}_$idx")
                                        ) {
                                            Text(actionLabel, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                            if (item.canReply) {
                                var replyDraft by remember(item.id) { mutableStateOf("") }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = replyDraft,
                                        onValueChange = { replyDraft = it.take(300) },
                                        placeholder = { Text("Inline reply...") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("input_notif_reply_${item.id}")
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            val text = replyDraft.trim()
                                            if (text.isNotEmpty()) {
                                                onReplyNotification(item, text)
                                                replyDraft = ""
                                            }
                                        },
                                        enabled = replyDraft.isNotBlank(),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("btn_notif_reply_send_${item.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = "Send inline reply",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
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

                var appPkgLine by remember { mutableStateOf("") }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = appPkgLine,
                        onValueChange = { appPkgLine = it.take(120) },
                        label = { Text("Optional Launch App Package") },
                        placeholder = { Text("com.whatsapp") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = {
                            val pkg = appPkgLine.trim()
                            if (steps.size < 6 && pkg.isNotBlank()) {
                                val json = "{\"pkg\":\"${pkg.replace("\"", "")}\"}"
                                steps.add("Open: ${pkg.substringAfterLast('.')}" to CustomMacroStep(RemoteAction.APP_LAUNCH, json))
                                appPkgLine = ""
                            }
                        },
                        enabled = steps.size < 6 && appPkgLine.isNotBlank(),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GeofenceAlertCard(
    geofence: GeofenceConfig,
    liveState: ControllerLiveState,
    onToggleEnabled: (Boolean) -> Unit,
    onSetAnchorHere: () -> Unit,
    onSelectRadius: (Int) -> Unit,
    onCycleAutoPoll: () -> Unit
) {
    val hasAnchor = !(geofence.centerLat == 0.0 && geofence.centerLon == 0.0)
    val breached = geofence.enabled && liveState.geofenceAlertActive
    val borderTint = when {
        breached -> CrimsonAlert.copy(alpha = 0.78f)
        geofence.enabled -> EmeraldSignal.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(if (breached) 1.5.dp else 1.dp, borderTint)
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
                        imageVector = Icons.Rounded.GpsFixed,
                        contentDescription = null,
                        tint = if (breached) CrimsonAlert else MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text("Geofence & Distance Alert", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (hasAnchor) {
                                String.format(
                                    Locale.US,
                                    "Zone: %.4f, %.4f (%s radius)",
                                    geofence.centerLat,
                                    geofence.centerLon,
                                    formatRadiusLabel(geofence.radiusMeters)
                                )
                            } else {
                                "Locate Target first, then tap Anchor Here to set safe zone."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = geofence.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("switch_geofence_enabled")
                )
            }

            if (breached && liveState.geofenceDistanceMeters != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CrimsonAlert.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "BREACH ALERT: Target is ${liveState.geofenceDistanceMeters.roundToInt()}m from zone (limit ${formatRadiusLabel(geofence.radiusMeters)})",
                        style = MaterialTheme.typography.labelMedium,
                        color = CrimsonAlert,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else if (geofence.enabled && liveState.geofenceDistanceMeters != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldSignal.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Inside Safe Zone • ${liveState.geofenceDistanceMeters.roundToInt()}m from anchor",
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldSignal,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilledTonalButton(
                    onClick = onSetAnchorHere,
                    enabled = liveState.lastLocation != null,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_geofence_set_here")
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Anchor Here", style = MaterialTheme.typography.labelSmall)
                }

                listOf(100, 500, 1000, 5000).forEach { radius ->
                    val selected = geofence.radiusMeters == radius
                    OutlinedButton(
                        onClick = { onSelectRadius(radius) },
                        colors = if (selected) {
                            ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        } else ButtonDefaults.outlinedButtonColors(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_geofence_radius_$radius")
                    ) {
                        Text(formatRadiusLabel(radius), style = MaterialTheme.typography.labelSmall)
                    }
                }

                OutlinedButton(
                    onClick = onCycleAutoPoll,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_geofence_autopoll")
                ) {
                    Icon(Icons.Rounded.Autorenew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        if (geofence.autoPollMinutes == 0) "Auto-Check: Off"
                        else "Auto-Check: ${geofence.autoPollMinutes}m",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

private fun formatRadiusLabel(meters: Int): String =
    if (meters >= 1000) "${meters / 1000}km" else "${meters}m"

@Composable
fun EncryptedBackupDialog(
    onExportBackup: (passphrase: String) -> Result<String>,
    onImportBackup: (payload: String, passphrase: String) -> Result<BackupImportSummary>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var importTab by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var generatedEnvelope by remember { mutableStateOf("") }
    var importPayload by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Encrypted Backup & Transfer")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "PBKDF2-SHA256 + AES-256-GCM encrypted bundle compatible with Android APK and Web Controller.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            importTab = false
                            statusMsg = null
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (!importTab) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("tab_backup_export")
                    ) {
                        Text("Export")
                    }
                    FilledTonalButton(
                        onClick = {
                            importTab = true
                            statusMsg = null
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (importTab) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("tab_backup_import")
                    ) {
                        Text("Import")
                    }
                }

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it.take(64) },
                    label = { Text("Backup Passphrase (min ${BackupCrypto.MIN_PASSPHRASE_LENGTH} chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_backup_passphrase")
                )

                if (!importTab) {
                    Button(
                        onClick = {
                            onExportBackup(passphrase).fold(
                                onSuccess = { env ->
                                    generatedEnvelope = env
                                    isError = false
                                    statusMsg = "Encrypted backup ready (${env.length} chars)."
                                },
                                onFailure = { err ->
                                    isError = true
                                    statusMsg = err.localizedMessage ?: "Export failed"
                                }
                            )
                        },
                        enabled = passphrase.length >= BackupCrypto.MIN_PASSPHRASE_LENGTH,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_generate_backup")
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Encrypt Targets & Macros")
                    }

                    if (generatedEnvelope.isNotBlank()) {
                        OutlinedTextField(
                            value = generatedEnvelope,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Encrypted PLBACKUP1 Bundle") },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(generatedEnvelope))
                                    isError = false
                                    statusMsg = "Copied encrypted bundle to clipboard."
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_copy_backup")
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Copy")
                            }
                            FilledTonalButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "PulseLink Encrypted Backup")
                                        putExtra(Intent.EXTRA_TEXT, generatedEnvelope)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share Encrypted Backup"))
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_share_backup")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Share")
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = importPayload,
                        onValueChange = { importPayload = it },
                        label = { Text("Paste PLBACKUP1:... Bundle") },
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_import_backup_payload")
                    )
                    Button(
                        onClick = {
                            onImportBackup(importPayload, passphrase).fold(
                                onSuccess = { summary ->
                                    isError = false
                                    statusMsg = "Restored ${summary.importedTargets} device(s), ${summary.importedMacros} macro(s)" +
                                        if (summary.updatedBroker) " + custom broker" else ""
                                    importPayload = ""
                                },
                                onFailure = { err ->
                                    isError = true
                                    statusMsg = err.localizedMessage ?: "Decrypt failed"
                                }
                            )
                        },
                        enabled = passphrase.length >= BackupCrypto.MIN_PASSPHRASE_LENGTH && importPayload.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_import_backup")
                    ) {
                        Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Decrypt & Restore")
                    }
                }

                statusMsg?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) CrimsonAlert else EmeraldSignal
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Done")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IntruderWatchCard(
    liveState: ControllerLiveState,
    onToggleWatch: () -> Unit,
    onToggleOption: (watchCharger: Boolean?, watchPickup: Boolean?, captureFrontSnap: Boolean?, soundAlarm: Boolean?) -> Unit
) {
    val cfg = liveState.intruderWatch
    val alert = liveState.latestIntruderAlert
    val alertBitmap = remember(alert?.id) {
        alert?.jpegBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (cfg.armed) 1.5.dp else 1.dp,
            color = if (cfg.armed) CrimsonAlert.copy(alpha = 0.72f)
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
                        imageVector = if (cfg.armed) Icons.Rounded.PowerOff else Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = if (cfg.armed) CrimsonAlert else MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text("Anti-Theft Intruder Watch", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = liveState.intruderStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Button(
                    onClick = onToggleWatch,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (cfg.armed) CrimsonAlert else MaterialTheme.colorScheme.primary,
                        contentColor = if (cfg.armed) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_intruder_watch")
                ) {
                    Text(if (cfg.armed) "Disarm" else "Arm Watch")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { onToggleOption(!cfg.watchCharger, null, null, null) },
                    colors = if (cfg.watchCharger) ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    ) else ButtonDefaults.outlinedButtonColors(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_intruder_charger")
                ) {
                    Text(
                        if (cfg.watchCharger) "Charger Unplug: ON" else "Charger Unplug: Off",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                OutlinedButton(
                    onClick = { onToggleOption(null, !cfg.watchPickup, null, null) },
                    colors = if (cfg.watchPickup) ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    ) else ButtonDefaults.outlinedButtonColors(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_intruder_pickup")
                ) {
                    Text(
                        if (cfg.watchPickup) "Pickup Move: ON" else "Pickup Move: Off",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                OutlinedButton(
                    onClick = { onToggleOption(null, null, !cfg.captureFrontSnap, null) },
                    colors = if (cfg.captureFrontSnap) ButtonDefaults.outlinedButtonColors(
                        containerColor = AmberReconnect.copy(alpha = 0.16f)
                    ) else ButtonDefaults.outlinedButtonColors(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_intruder_snap")
                ) {
                    Text(
                        if (cfg.captureFrontSnap) "Front Snap: ON" else "Front Snap: Off",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                OutlinedButton(
                    onClick = { onToggleOption(null, null, null, !cfg.soundAlarm) },
                    colors = if (cfg.soundAlarm) ButtonDefaults.outlinedButtonColors(
                        containerColor = CrimsonAlert.copy(alpha = 0.16f)
                    ) else ButtonDefaults.outlinedButtonColors(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_intruder_alarm")
                ) {
                    Text(
                        if (cfg.soundAlarm) "Loud Alarm: ON" else "Loud Alarm: Off",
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
                            text = "${alert.reason} • ${formatTimestampShort(alert.capturedAtMs)} — ${alert.message}",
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
                                    contentDescription = "Captured intruder front snap",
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
fun RemoteAppLauncherCard(
    apps: List<RemoteAppInfo>,
    onFetchApps: () -> Unit,
    onLaunchApp: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) apps.take(10)
        else apps.filter {
            it.label.lowercase(Locale.ROOT).contains(q) ||
                it.packageName.lowercase(Locale.ROOT).contains(q)
        }.take(12)
    }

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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Remote App Launcher", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (apps.isEmpty()) "Fetch Target launcher apps and open remotely."
                            else "${apps.size} launchable apps ready",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onFetchApps,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_fetch_remote_apps")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Load Apps")
                }
            }

            if (apps.isNotEmpty()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(48) },
                    label = { Text("Filter apps by name or package") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_filter_remote_apps")
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    filtered.forEach { app ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { onLaunchApp(app.packageName) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("btn_launch_app_${app.packageName}")
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.size(4.dp))
                                    Text("Launch")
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
fun EncryptedDropCard(
    title: String,
    subtitle: String,
    drops: List<EncryptedDropEntry>,
    onSendNote: (String) -> Unit,
    onSendFileUri: (Uri) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var noteDraft by remember { mutableStateOf("") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onSendFileUri(uri)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onSendFileUri(uri)
    }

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
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it.take(4000) },
                    label = { Text("Secret AES-256 Note") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("input_encrypted_drop_note")
                )
                FilledTonalButton(
                    onClick = {
                        onSendNote(noteDraft)
                        noteDraft = ""
                    },
                    enabled = noteDraft.isNotBlank(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_send_drop_note")
                ) {
                    Text("Send")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_send_drop_photo")
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Drop Photo")
                }
                OutlinedButton(
                    onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_send_drop_file")
                ) {
                    Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Drop File (≤220KB)")
                }
            }

            if (drops.isNotEmpty()) {
                drops.take(6).forEach { entry ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                    Icon(
                                        imageVector = Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = if (entry.direction == "INBOUND") EmeraldSignal else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "${entry.direction} • ${entry.name} (${entry.sizeBytes} B) • ${formatTimestampShort(entry.timestampMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (!entry.textContent.isNullOrBlank()) {
                                Text(
                                    text = entry.textContent,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!entry.textContent.isNullOrBlank()) {
                                    FilledTonalButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(entry.textContent))
                                            Toast.makeText(context, "Copied decrypted note", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.size(4.dp))
                                        Text("Copy Note")
                                    }
                                }
                                if (!entry.savedLocalPath.isNullOrBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            val file = File(entry.savedLocalPath)
                                            if (file.exists()) {
                                                runCatching {
                                                    val uri = FileProvider.getUriForFile(
                                                        context,
                                                        "${context.packageName}.fileprovider",
                                                        file
                                                    )
                                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                                        setDataAndType(uri, entry.mimeType.ifBlank { "*/*" })
                                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    }
                                                    context.startActivity(Intent.createChooser(intent, "Open ${entry.name}"))
                                                }.onFailure {
                                                    Toast.makeText(context, "No viewer installed for ${entry.mimeType}", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.size(4.dp))
                                        Text("Open File")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

