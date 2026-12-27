package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.PairingStore
import com.example.model.AutomationThenAction
import com.example.model.AutomationTrigger
import com.example.model.GuestAccessConfig
import com.example.model.IntruderWatchConfig
import com.example.model.MqttConnectionPhase
import com.example.model.SmartAutomationRule
import com.example.model.StreamQuality
import com.example.model.TargetAutomationRules
import com.example.model.TargetLocalIdentity
import com.example.system.PulseAccessibilityService
import com.example.system.PulseNotificationListenerService
import com.example.system.RemoteTargetService
import com.example.system.ScreenCastService
import com.example.system.TargetServiceRuntimeState
import java.util.Locale
import com.example.ui.components.AnimatedPulseBeacon
import com.example.ui.components.CommandStatusBadge
import com.example.ui.components.EncryptedDropCard
import com.example.ui.components.GuestAccessCard
import com.example.ui.components.QrCodeMatrixCard
import com.example.ui.components.SmartRulesCard
import com.example.ui.components.TelemetryChip
import com.example.ui.components.formatTimestampShort
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TargetDashboardScreen(
    identity: TargetLocalIdentity,
    automationRules: TargetAutomationRules,
    intruderWatch: IntruderWatchConfig,
    serviceRuntime: TargetServiceRuntimeState,
    onForceReconnect: () -> Unit,
    onUpdateTargetIdentity: (deviceId: String, secretPin: String, displayName: String) -> Unit,
    onRegenerateIdentity: () -> Unit,
    onToggleNotifOtpOnly: (Boolean) -> Unit,
    onUpdateAutomationRules: (TargetAutomationRules) -> Unit,
    onToggleIntruderWatch: (IntruderWatchConfig) -> Unit,
    onSendTargetNoteDrop: (String) -> Unit,
    onSendTargetFileDrop: (Uri) -> Unit,
    onOpenTermuxGuide: () -> Unit,
    smartRules: List<SmartAutomationRule> = emptyList(),
    onSaveSmartRule: (String, AutomationTrigger, Int, String, AutomationThenAction, Int) -> Unit = { _, _, _, _, _, _ -> },
    onToggleSmartRule: (String) -> Unit = {},
    onDeleteSmartRule: (String) -> Unit = {},
    onApplySmartRulesLocally: () -> Unit = {},
    customBrokerUrl: String = "",
    pendingScreenCastQuality: StreamQuality? = null,
    onConsumeScreenCastRequest: () -> Unit = {},
    guestAccess: GuestAccessConfig = GuestAccessConfig(),
    sharedFolderUri: String = "",
    locationTrailMinutes: Int = 0,
    onUpdateGuestAccess: (GuestAccessConfig) -> Result<GuestAccessConfig> = { Result.success(it) },
    onSetSharedFolderUri: (String) -> Unit = {},
    onSetLocationTrailMinutes: (Int) -> Unit = {},
    onCopyTextMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copiedText by remember { mutableStateOf(false) }
    var showCustomizeDialog by remember { mutableStateOf(false) }
    val screenCastState by ScreenCastService.runtimeState.collectAsStateWithLifecycle()
    var requestedCastQuality by remember { mutableStateOf(StreamQuality.LOW) }

    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) onForceReconnect()
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) onForceReconnect()
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasLocationPermission = granted
    }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ContextCompat.startForegroundService(
                context,
                ScreenCastService.createStartIntent(
                    context = context,
                    resultCode = result.resultCode,
                    data = data,
                    quality = requestedCastQuality
                )
            )
        }
    }

    val launchScreenShareConsent: (StreamQuality) -> Unit = { quality ->
        requestedCastQuality = quality
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mpm != null) {
            runCatching { screenCaptureLauncher.launch(mpm.createScreenCaptureIntent()) }
        }
    }

    LaunchedEffect(pendingScreenCastQuality) {
        if (pendingScreenCastQuality != null) {
            val q = pendingScreenCastQuality
            onConsumeScreenCastRequest()
            launchScreenShareConsent(q)
        }
    }

    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    val dndGranted = nm?.isNotificationPolicyAccessGranted ?: false
    val canWriteSettings = Settings.System.canWrite(context)
    val accessibilityEnabled = PulseAccessibilityService.isServiceEnabled(context)
    val notificationMirrorEnabled = PulseNotificationListenerService.isListenerEnabled(context)
    val mqttConnected = serviceRuntime.mqttStatus.phase == MqttConnectionPhase.CONNECTED
    val qrPayload = remember(identity.deviceId, identity.secretPin, identity.displayName, customBrokerUrl) {
        PairingStore.buildQrPayload(identity.deviceId, identity.secretPin, identity.displayName, customBrokerUrl)
    }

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
            // 1. Target QR & Permanent Credentials Card
            val headerAccent = if (mqttConnected) EmeraldSignal else AmberReconnect
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.25.dp, headerAccent.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    headerAccent.copy(alpha = 0.11f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AnimatedPulseBeacon(
                                isOnline = mqttConnected,
                                isReconnecting = !mqttConnected
                            )
                            Column {
                                Text(
                                    text = if (mqttConnected) "Target Online & Armed" else "Auto-Reconnecting...",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = serviceRuntime.mqttStatus.statusDetail,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (mqttConnected) EmeraldSignal else AmberReconnect
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = onForceReconnect,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Autorenew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Sync")
                        }
                    }

                    QrCodeMatrixCard(payload = qrPayload)

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Device_ID", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = identity.deviceId,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("target_device_id_value")
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Secret_PIN", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = identity.secretPin,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.testTag("target_secret_pin_value")
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                clipboard.setText(
                                    AnnotatedString("Device_ID: ${identity.deviceId}\nSecret_PIN: ${identity.secretPin}")
                                )
                                copiedText = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(if (copiedText) "Copied" else "Copy")
                        }
                        OutlinedButton(
                            onClick = { showCustomizeDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Edit ID/PIN")
                        }
                        OutlinedButton(
                            onClick = onRegenerateIdentity,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Regenerate ID and PIN", modifier = Modifier.size(18.dp))
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TelemetryChip(
                            icon = Icons.Rounded.CheckCircle,
                            label = if (serviceRuntime.running) "START_STICKY • 5s Heartbeat" else "Starting FGS",
                            accentColor = EmeraldSignal
                        )
                        TelemetryChip(
                            icon = Icons.Rounded.PowerSettingsNew,
                            label = "BOOT_COMPLETED Armed",
                            accentColor = MaterialTheme.colorScheme.primary
                        )
                        TelemetryChip(
                            icon = Icons.Rounded.Wifi,
                            label = serviceRuntime.networkTransport.name,
                            accentColor = MaterialTheme.colorScheme.secondary
                        )
                        if (serviceRuntime.liveStreaming) {
                            TelemetryChip(
                                icon = Icons.Rounded.Videocam,
                                label = if (serviceRuntime.streamAudioActive) {
                                    "LIVE ${serviceRuntime.streamLens.label} + Mic"
                                } else {
                                    "LIVE ${serviceRuntime.streamLens.label}"
                                },
                                accentColor = CrimsonAlert
                            )
                        }
                        if (serviceRuntime.guardArmed) {
                            TelemetryChip(
                                icon = Icons.Rounded.Security,
                                label = "GUARD ${serviceRuntime.guardLens.label}",
                                accentColor = AmberReconnect
                            )
                        }
                        if (serviceRuntime.soundGuardArmed) {
                            TelemetryChip(
                                icon = Icons.Rounded.Security,
                                label = "SOUND GUARD ACTIVE",
                                accentColor = AmberReconnect
                            )
                        }
                        if (serviceRuntime.intruderWatchArmed) {
                            TelemetryChip(
                                icon = Icons.Rounded.Security,
                                label = "ANTI-THEFT ARMED",
                                accentColor = CrimsonAlert
                            )
                        }
                        if (screenCastState.active || serviceRuntime.screenCasting) {
                            TelemetryChip(
                                icon = Icons.Rounded.CastConnected,
                                label = "DISPLAY SHARED",
                                accentColor = EmeraldSignal
                            )
                        }
                    }
                }
            }

            // 2. Readiness, Permissions & Termux Card
            var showConfiguredItems by remember { mutableStateOf(true) }
            val readyCount = listOf(
                hasNotificationPermission,
                hasCameraPermission,
                hasMicPermission,
                hasLocationPermission,
                dndGranted,
                canWriteSettings,
                accessibilityEnabled,
                notificationMirrorEnabled
            ).count { it }
            val totalCapabilities = 8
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Target Capabilities & Survival", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "$readyCount of $totalCapabilities permissions & services ready",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (readyCount == totalCapabilities) EmeraldSignal else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (accessibilityEnabled || notificationMirrorEnabled) {
                            TextButton(
                                onClick = { showConfiguredItems = !showConfiguredItems },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(if (showConfiguredItems) "Compact" else "Show All")
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = { readyCount.toFloat() / totalCapabilities.toFloat() },
                        color = if (readyCount == totalCapabilities) EmeraldSignal else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                    )

                    if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        PermissionActionRow(
                            title = "Silent Service Notification",
                            subtitle = "Keeps ForegroundService alive on Android 13+.",
                            buttonText = "Allow",
                            icon = Icons.Rounded.NotificationsActive,
                            onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                        )
                    }

                    if (!hasCameraPermission) {
                        PermissionActionRow(
                            title = "Camera Snapshots & Live Stream",
                            subtitle = "Allow Camera access to stream live video or capture Front/Back snaps.",
                            buttonText = "Grant",
                            icon = Icons.Rounded.CameraAlt,
                            onClick = { cameraLauncher.launch(Manifest.permission.CAMERA) }
                        )
                    }

                    if (!hasMicPermission) {
                        PermissionActionRow(
                            title = "Live Stream Microphone Audio",
                            subtitle = "Optional • Allow Microphone access to stream live audio with camera.",
                            buttonText = "Grant",
                            icon = Icons.Rounded.Mic,
                            onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                        )
                    }

                    if (!hasLocationPermission) {
                        PermissionActionRow(
                            title = "On-Demand Lost-Phone Location",
                            subtitle = "Optional • Coarse location reported only when Locate is tapped.",
                            buttonText = "Allow",
                            icon = Icons.Rounded.LocationOn,
                            onClick = { locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
                        )
                    }

                    if (!dndGranted) {
                        PermissionActionRow(
                            title = "Ring / Vibrate / Silent & DND",
                            subtitle = "Optional • Grant Do Not Disturb access to switch Silent/Priority modes.",
                            buttonText = "Enable",
                            icon = Icons.Rounded.DoNotDisturbOn,
                            onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        )
                    }

                    if (!canWriteSettings) {
                        PermissionActionRow(
                            title = "Modify System Settings (Brightness)",
                            subtitle = "Optional • Allow adjusting screen brightness & adaptive mode remotely.",
                            buttonText = "Allow",
                            icon = Icons.Rounded.Brightness6,
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        ).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            }
                        )
                    }

                    PermissionActionRow(
                        title = "Live Display Share (Screen Mirror)",
                        subtitle = if (screenCastState.active) {
                            screenCastState.statusMessage
                        } else {
                            "Grant one-time screen-share consent so your Controller can view this display."
                        },
                        buttonText = if (screenCastState.active) "Stop Share" else "Share Display",
                        icon = if (screenCastState.active) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                        onClick = {
                            if (screenCastState.active) {
                                ScreenCastService.stopCastIfRunning("Display share stopped on Target phone")
                            } else {
                                launchScreenShareConsent(StreamQuality.LOW)
                            }
                        }
                    )

                    if (!accessibilityEnabled || showConfiguredItems) {
                        PermissionActionRow(
                            title = "Remote Navigation & Touch Control",
                            subtitle = if (accessibilityEnabled) {
                                "Enabled • Back, Home, Recents, Lock & Touch/Swipe ready."
                            } else {
                                "Optional • Enable in Accessibility Settings for Back/Home/Lock and remote touch."
                            },
                            buttonText = if (accessibilityEnabled) "Manage" else "Enable",
                            icon = Icons.Rounded.AccessibilityNew,
                            onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        )
                    }

                    if (!notificationMirrorEnabled || showConfiguredItems) {
                        PermissionActionRow(
                            title = "Notification Mirroring & OTP",
                            subtitle = if (notificationMirrorEnabled) {
                                "Enabled • Notifications & OTP codes mirror to Controller."
                            } else {
                                "Optional • Grant Notification Access to mirror alerts & OTP codes."
                            },
                            buttonText = if (notificationMirrorEnabled) "Manage" else "Enable",
                            icon = Icons.Rounded.NotificationsActive,
                            onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("OTP-Only Privacy Filter", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Only forward notifications that contain 4–8 digit verification codes.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Switch(
                            checked = identity.notifOtpOnly,
                            onCheckedChange = onToggleNotifOtpOnly,
                            modifier = Modifier.testTag("target_otp_only_switch")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Low-Battery Panic Auto-Locate", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Automatically capture & push a signed location fix once battery drops to ≤${automationRules.lowBatteryThresholdPct}% while unplugged.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Switch(
                            checked = automationRules.lowBatteryPanicEnabled,
                            onCheckedChange = {
                                onUpdateAutomationRules(automationRules.copy(lowBatteryPanicEnabled = it))
                            },
                            modifier = Modifier.testTag("target_low_batt_panic_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Battery-Aware Smart Throttling", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Automatically lower GPS trail frequency (≥15m) and stream frame rate when unplugged at ≤20% battery.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Switch(
                            checked = automationRules.lowBatteryThrottleEnabled,
                            onCheckedChange = {
                                onUpdateAutomationRules(automationRules.copy(lowBatteryThrottleEnabled = it))
                            },
                            modifier = Modifier.testTag("target_low_batt_throttle_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Shake-to-SOS Emergency Trigger", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Shake this Target phone 3 times firmly to send an urgent signed SOS alert with GPS location and front snapshot.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Switch(
                            checked = automationRules.shakeSosEnabled,
                            onCheckedChange = {
                                onUpdateAutomationRules(automationRules.copy(shakeSosEnabled = it))
                            },
                            modifier = Modifier.testTag("target_shake_sos_switch")
                        )
                    }

                    Button(
                        onClick = {
                            val sent = RemoteTargetService.triggerManualSos(context)
                            Toast.makeText(
                                context,
                                if (sent) "Emergency SOS alert dispatched!" else "Arm Target listener first to send SOS",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CrimsonAlert,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("target_manual_sos_button")
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Send SOS Alert Now")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Night Watch Schedule", style = MaterialTheme.typography.titleMedium)
                            val winLabel = String.format(
                                Locale.US,
                                "%02d:%02d – %02d:%02d",
                                automationRules.nightStartHour,
                                automationRules.nightStartMinute,
                                automationRules.nightEndHour,
                                automationRules.nightEndMinute
                            )
                            Text(
                                text = "During $winLabel: auto-arm Motion Guard (with Night Flash) & set Vibrate ringer.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Switch(
                            checked = automationRules.nightScheduleEnabled,
                            onCheckedChange = {
                                onUpdateAutomationRules(automationRules.copy(nightScheduleEnabled = it))
                            },
                            modifier = Modifier.testTag("target_night_schedule_switch")
                        )
                    }

                    if (automationRules.nightScheduleEnabled) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val nextStart = when (automationRules.nightStartHour) {
                                        23 -> 22
                                        22 -> 0
                                        else -> 23
                                    }
                                    val nextEnd = if (nextStart == 23) 7 else 6
                                    onUpdateAutomationRules(
                                        automationRules.copy(nightStartHour = nextStart, nightEndHour = nextEnd)
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_cycle_night_window")
                            ) {
                                Text(
                                    String.format(
                                        Locale.US,
                                        "Window: %02d:00–%02d:00",
                                        automationRules.nightStartHour,
                                        automationRules.nightEndHour
                                    ),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    onUpdateAutomationRules(
                                        automationRules.copy(nightArmGuard = !automationRules.nightArmGuard)
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    if (automationRules.nightArmGuard) "Auto-Guard: ON" else "Auto-Guard: OFF",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    onUpdateAutomationRules(
                                        automationRules.copy(nightSilenceRinger = !automationRules.nightSilenceRinger)
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    if (automationRules.nightSilenceRinger) "Auto-Vibrate: ON" else "Auto-Vibrate: OFF",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Anti-Theft Intruder Watch", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = serviceRuntime.intruderStatusMessage.ifBlank {
                                    "Alerts Controller with front snap if charger unplugs or phone is picked up."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Switch(
                            checked = intruderWatch.armed,
                            onCheckedChange = {
                                onToggleIntruderWatch(intruderWatch.copy(armed = it))
                            },
                            modifier = Modifier.testTag("target_intruder_watch_switch")
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = {
                                onToggleIntruderWatch(intruderWatch.copy(watchCharger = !intruderWatch.watchCharger))
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                if (intruderWatch.watchCharger) "Charger: ON" else "Charger: Off",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onToggleIntruderWatch(intruderWatch.copy(watchPickup = !intruderWatch.watchPickup))
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                if (intruderWatch.watchPickup) "Pickup: ON" else "Pickup: Off",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onToggleIntruderWatch(intruderWatch.copy(captureFrontSnap = !intruderWatch.captureFrontSnap))
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                if (intruderWatch.captureFrontSnap) "Snap: ON" else "Snap: Off",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onToggleIntruderWatch(intruderWatch.copy(soundAlarm = !intruderWatch.soundAlarm))
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                if (intruderWatch.soundAlarm) "Alarm: ON" else "Alarm: Off",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenTermuxGuide,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Termux:Boot Script & config.json")
                    }
                }
            }

            // 2.3 Scoped Guest Access, Shared SAF Folder & Location Trail
            GuestAccessCard(
                guestAccess = guestAccess,
                deviceId = identity.deviceId,
                customBrokerUrl = customBrokerUrl,
                sharedFolderUri = sharedFolderUri,
                locationTrailMinutes = locationTrailMinutes,
                onUpdateGuestConfig = onUpdateGuestAccess,
                onSelectSharedFolderUri = onSetSharedFolderUri,
                onSelectTrailMinutes = onSetLocationTrailMinutes,
                onCopyGuestCreds = { creds ->
                    clipboard.setText(AnnotatedString(creds))
                    onCopyTextMessage("Copied Guest QR credentials")
                }
            )

            // 2.4 Custom Smart "If -> Then" Rules on Target
            SmartRulesCard(
                rules = smartRules,
                showSyncToTargetButton = false,
                onSaveRule = onSaveSmartRule,
                onToggleRule = onToggleSmartRule,
                onDeleteRule = onDeleteSmartRule,
                onSyncRulesToTarget = onApplySmartRulesLocally
            )

            // 2.5 Two-Way Encrypted Drop (Target <-> Controller)
            EncryptedDropCard(
                title = "Encrypted File & Note Drop",
                subtitle = "AES-256-GCM encrypted using your Secret PIN. Send notes/files directly to Controller.",
                drops = serviceRuntime.receivedDrops,
                onSendNote = onSendTargetNoteDrop,
                onSendFileUri = onSendTargetFileDrop
            )

            // 3. Incoming Command Feed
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
                    Text("Incoming Commands", style = MaterialTheme.typography.titleLarge)
                    if (serviceRuntime.recentCommands.isEmpty()) {
                        Text(
                            text = "Listening on pulselink/v1/${identity.deviceId}/cmd",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        serviceRuntime.recentCommands.take(10).forEach { cmd ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cmd.action.title, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = cmd.resultMessage,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    CommandStatusBadge(cmd.status)
                                    Text(
                                        text = formatTimestampShort(cmd.timestampMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomizeDialog) {
        CustomizeTargetCredentialsDialog(
            currentDeviceId = identity.deviceId,
            currentPin = identity.secretPin,
            currentName = identity.displayName,
            onSave = { id, pin, name ->
                onUpdateTargetIdentity(id, pin, name)
                showCustomizeDialog = false
            },
            onDismiss = { showCustomizeDialog = false }
        )
    }
}

@Composable
private fun PermissionActionRow(
    title: String,
    subtitle: String,
    buttonText: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.size(8.dp))
        Button(
            onClick = onClick,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text(buttonText)
        }
    }
}
