package com.example.ui.screens

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPasteGo
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.AudioLoopClipDocument
import com.example.data.CloudUserProfile
import com.example.model.AudioLoopConfig
import com.example.data.AudioLoopClipDocument
import com.example.data.CloudUserProfile
import com.example.model.AudioLoopConfig
import com.example.model.AutomationThenAction
import com.example.model.AutomationTrigger
import com.example.model.CameraLensOption
import com.example.model.CommandRecord
import com.example.model.ControllerSecurityConfig
import com.example.model.CustomMacro
import com.example.model.CustomMacroStep
import com.example.model.DndFilterMode
import com.example.model.GeofenceConfig
import com.example.model.GeofenceZone
import com.example.model.GuardSensitivity
import com.example.model.IncidentClip
import com.example.model.MirroredNotification
import com.example.model.MqttConnectionPhase
import com.example.model.MqttLinkStatus
import com.example.model.NetworkTransport
import com.example.model.RemoteAction
import com.example.model.RemoteFileItem
import com.example.model.RemoteKeyboardKey
import com.example.model.RingerModeOption
import com.example.model.SavedTargetDevice
import com.example.model.QueuedCommand
import com.example.model.SmartAutomationRule
import com.example.model.TelemetryAlertConfig
import com.example.system.ControllerAuthGate
import com.example.ui.components.AnimatedPulseBeacon
import com.example.ui.components.BatteryRingGauge
import com.example.ui.components.CommandStatusBadge
import com.example.ui.components.CustomMacroBuilderDialog
import com.example.ui.components.DashboardCategoryChip
import com.example.ui.components.DisplayKioskCard
import com.example.ui.components.EncryptedDropCard
import com.example.ui.components.GeofenceAlertCard
import com.example.ui.components.IncidentClipGalleryCard
import com.example.ui.components.IntruderWatchCard
import com.example.ui.components.LiveCameraStreamCard
import com.example.ui.components.LocationTrailCard
import com.example.ui.components.MirroredNotificationsCard
import com.example.ui.components.MotionGuardCard
import com.example.ui.components.MultiDeviceGridCard
import com.example.ui.components.OfflineCommandQueueCard
import com.example.ui.components.QuickActionDockTile
import com.example.ui.components.RemoteAppLauncherCard
import com.example.ui.components.RemoteDisplayCard
import com.example.ui.components.RemoteFilesCard
import com.example.ui.components.SmartRulesCard
import com.example.system.AudioLoopRuntimeState
import com.example.ui.components.AudioLoopSyncCard
import com.example.system.AudioLoopRuntimeState
import com.example.ui.components.AudioLoopSyncCard
import com.example.ui.components.ClipboardHistoryCard
import com.example.ui.components.MultiZoneGeofenceCard
import com.example.ui.components.PermissionWatchdogBanner
import com.example.ui.components.SoundGuardCard
import com.example.ui.components.TelemetryChartsCard
import com.example.ui.components.TelemetryChip
import com.example.ui.components.UptimeDigestCard
import com.example.ui.components.formatTimestampShort
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.TerminalSurfaceDark
import com.example.ui.theme.TerminalTextCyan
import com.example.viewmodel.ControllerLiveState
import com.example.viewmodel.RemoteMacro
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

private enum class DashboardCategory(val label: String) {
    ALL("All"),
    DISPLAY("Display & Remote"),
    CAMERA("Camera & Guard"),
    SECURITY("Security & Drops"),
    AUTOMATION("Automation & Logs")
}

private val SENSITIVE_ACTIONS = setOf(
    RemoteAction.SHELL_EXEC,
    RemoteAction.CALL_DIAL,
    RemoteAction.SMS_COMPOSE,
    RemoteAction.WAKE_SCREEN,
    RemoteAction.PIN_ROTATE
)

@Composable
fun ControllerDashboardScreen(
    activeTarget: SavedTargetDevice?,
    mqttStatus: MqttLinkStatus,
    liveState: ControllerLiveState,
    localNetwork: NetworkTransport,
    commands: List<CommandRecord>,
    customMacros: List<CustomMacro>,
    geofence: GeofenceConfig,
    controllerSecurity: ControllerSecurityConfig,
    onVerifyPasscode: (String) -> Boolean,
    onSendCommand: (RemoteAction, String?) -> Unit,
    onStartLiveStream: () -> Unit,
    onStopLiveStream: () -> Unit,
    onToggleStreamLens: () -> Unit,
    onToggleStreamMute: () -> Unit,
    onToggleStreamNoiseCancellation: () -> Unit = {},
    onToggleStreamQuality: () -> Unit,
    onToggleIntercom: () -> Unit,
    onCycleAutoStop: () -> Unit,
    onCycleStreamZoom: () -> Unit,
    onToggleGuard: () -> Unit,
    onSelectGuardLens: (CameraLensOption) -> Unit,
    onSelectGuardSensitivity: (GuardSensitivity) -> Unit,
    onToggleGuardSiren: () -> Unit,
    onToggleGuardNightFlash: () -> Unit,
    onSetGeofenceHere: () -> Unit,
    onToggleGeofence: (Boolean) -> Unit,
    onSelectGeofenceRadius: (Int) -> Unit,
    onCycleGeofenceAutoPoll: () -> Unit,
    onToggleIntruderWatch: () -> Unit,
    onUpdateIntruderWatchOptions: (watchCharger: Boolean?, watchPickup: Boolean?, captureFrontSnap: Boolean?, soundAlarm: Boolean?) -> Unit,
    onFetchRemoteApps: () -> Unit,
    onLaunchRemoteApp: (String) -> Unit,
    onSendNoteDrop: (String) -> Unit,
    onSendFileDrop: (Uri) -> Unit,
    onDismissNotification: (MirroredNotification) -> Unit,
    onClearNotifications: () -> Unit,
    onRunMacro: (RemoteMacro) -> Unit,
    onSaveCustomMacro: (String, List<CustomMacroStep>) -> Unit,
    onDeleteCustomMacro: (String) -> Unit,
    onRunCustomMacro: (CustomMacro) -> Unit,
    onStartScreenMirror: () -> Unit,
    onStopScreenMirror: () -> Unit,
    onToggleScreenQuality: () -> Unit,
    onSendRemoteTouch: (Float, Float, Boolean) -> Unit,
    onSendRemoteSwipe: (Float, Float, Float, Float, Long) -> Unit,
    onForceReconnect: () -> Unit,
    savedTargets: List<SavedTargetDevice> = emptyList(),
    smartRules: List<SmartAutomationRule> = emptyList(),
    telemetryAlertConfig: TelemetryAlertConfig = TelemetryAlertConfig(),
    onSelectTarget: (String) -> Unit = {},
    onBatchCommand: (RemoteAction, String?) -> Unit = { _, _ -> },
    onSaveSmartRule: (String, AutomationTrigger, Int, String, AutomationThenAction, Int) -> Unit = { _, _, _, _, _, _ -> },
    onToggleSmartRule: (String) -> Unit = {},
    onDeleteSmartRule: (String) -> Unit = {},
    onSyncSmartRules: () -> Unit = {},
    onUpdateTelemetryAlertConfig: (TelemetryAlertConfig) -> Unit = {},
    onDismissTelemetryAlert: () -> Unit = {},
    onSendRemoteTypeText: (String, Boolean) -> Unit = { _, _ -> },
    onSendRemoteKey: (RemoteKeyboardKey) -> Unit = {},
    onEnterScreenPip: (() -> Unit)? = null,
    onEnterCameraPip: (() -> Unit)? = null,
    onDeleteClip: (String) -> Unit = {},
    onClearTrail: () -> Unit = {},
    onRefreshDisplayStatus: () -> Unit = {},
    onSetRemoteBrightness: (Int, Boolean) -> Unit = { _, _ -> },
    onSetRemoteDnd: (DndFilterMode) -> Unit = {},
    onToggleRemoteKeepAwake: (Boolean) -> Unit = {},
    onBrowseRemoteFiles: () -> Unit = {},
    onPullRemoteFile: (RemoteFileItem) -> Unit = {},
    onUploadLargeFile: (Uri) -> Unit = {},
    onToggleAdaptiveStream: () -> Unit = {},
    onSetIntercomHeld: (Boolean) -> Unit = {},
    onToggleRecordAudioClip: () -> Unit = {},
    queuedCommands: List<QueuedCommand> = emptyList(),
    autoQueueWhenOffline: Boolean = true,
    onToggleAutoQueueOffline: (Boolean) -> Unit = {},
    onFlushOfflineQueue: () -> Unit = {},
    onRemoveQueuedCommand: (String) -> Unit = {},
    onClearOfflineQueue: () -> Unit = {},
    onExportIncidentZip: ((IncidentClip?) -> Result<Uri>)? = null,
    geofenceZones: List<GeofenceZone> = emptyList(),
    onToggleSoundGuard: (Boolean, Int) -> Unit = { _, _ -> },
    onPushClipboardHistory: (String) -> Unit = {},
    onReplyNotification: (MirroredNotification, String) -> Unit = { _, _ -> },
    onTriggerNotificationAction: (MirroredNotification, String) -> Unit = { _, _ -> },
    onAddGeofenceZone: (String, Int) -> Unit = { _, _ -> },
    onToggleGeofenceZone: (String) -> Unit = {},
    onDeleteGeofenceZone: (String) -> Unit = {},
    onRefreshUptimeDigest: () -> Unit = {},
    cloudUser: CloudUserProfile? = null,
    audioLoopConfig: AudioLoopConfig = AudioLoopConfig(),
    audioLoopRuntime: AudioLoopRuntimeState = AudioLoopRuntimeState(),
    audioLoopClips: List<AudioLoopClipDocument> = emptyList(),
    onCloudSignIn: () -> Unit = {},
    onUpdateAudioLoopConfig: ((AudioLoopConfig) -> Unit)? = null,
    onToggleAudioLoop: () -> Unit = {},
    onPlayAudioLoopClip: (AudioLoopClipDocument) -> Unit = {},
    onSaveAudioLoopClip: (AudioLoopClipDocument) -> Unit = {},
    onDeleteAudioLoopClip: (String) -> Unit = {},
    onPurgeExpiredAudioLoop: () -> Unit = {},
    onDeleteAllAudioLoop: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (activeTarget == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No saved Target selected")
        }
        return
    }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showMacroBuilder by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf(DashboardCategory.ALL) }
    var pendingSensitiveCmd by remember { mutableStateOf<Pair<RemoteAction, String?>?>(null) }
    var sensitivePinDraft by remember { mutableStateOf("") }
    var sensitivePinError by remember { mutableStateOf<String?>(null) }

    val dispatchCommand: (RemoteAction, String?) -> Unit = { action, payload ->
        if (controllerSecurity.confirmSensitiveCommands && action in SENSITIVE_ACTIONS) {
            sensitivePinDraft = ""
            sensitivePinError = null
            pendingSensitiveCmd = action to payload
        } else {
            onSendCommand(action, payload)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        val isWide = maxWidth >= 780.dp
        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.95f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    PermissionWatchdogBanner(
                        revokedPermissions = liveState.revokedPermissionsAlert,
                        snapshot = liveState.permissionSnapshot
                    )
                    TargetTelemetryCard(
                        target = activeTarget,
                        mqttStatus = mqttStatus,
                        liveState = liveState,
                        localNetwork = localNetwork,
                        onPing = { onSendCommand(RemoteAction.PING, null) },
                        onToggleTorch = {
                            onSendCommand(
                                if (liveState.telemetry.torchOn) RemoteAction.TORCH_OFF else RemoteAction.TORCH_ON,
                                null
                            )
                        },
                        onToggleAlarm = {
                            onSendCommand(
                                if (liveState.telemetry.ringing) RemoteAction.FIND_RING_STOP else RemoteAction.FIND_RING_START,
                                null
                            )
                        },
                        onLocate = { onSendCommand(RemoteAction.LOCATE_PING, null) },
                        onLockScreen = { dispatchCommand(RemoteAction.NAV_LOCK, null) },
                        onForceReconnect = onForceReconnect
                    )
                    MultiDeviceGridCard(
                        savedTargets = savedTargets,
                        activeTargetId = activeTarget.deviceId,
                        multiStatuses = liveState.multiTargetStatuses,
                        onSelectTarget = onSelectTarget,
                        onBatchCommand = onBatchCommand
                    )
                    TelemetryChartsCard(
                        telemetryHistory = liveState.telemetryHistory,
                        alertConfig = telemetryAlertConfig,
                        activeAlert = liveState.activeTelemetryAlert,
                        onDismissAlert = onDismissTelemetryAlert,
                        onUpdateAlertConfig = onUpdateTelemetryAlertConfig
                    )
                    MacrosAndLocationDeck(
                        liveState = liveState,
                        customMacros = customMacros,
                        onRunMacro = onRunMacro,
                        onRunCustomMacro = onRunCustomMacro,
                        onDeleteCustomMacro = onDeleteCustomMacro,
                        onOpenMacroBuilder = { showMacroBuilder = true },
                        onLocate = { onSendCommand(RemoteAction.LOCATE_PING, null) }
                    )
                    OfflineCommandQueueCard(
                        queuedCommands = queuedCommands,
                        autoQueueEnabled = autoQueueWhenOffline,
                        targetOnline = liveState.targetOnline,
                        onToggleAutoQueue = onToggleAutoQueueOffline,
                        onFlushNow = onFlushOfflineQueue,
                        onRemoveCommand = onRemoveQueuedCommand,
                        onClearAll = onClearOfflineQueue
                    )
                    LocationTrailCard(
                        trail = liveState.locationTrail,
                        totalMeters = liveState.trailTotalMeters,
                        onLocateNow = { onSendCommand(RemoteAction.LOCATE_PING, null) },
                        onClearTrail = onClearTrail,
                        geofence = geofence
                    )
                    SmartRulesCard(
                        rules = smartRules,
                        showSyncToTargetButton = true,
                        onSaveRule = onSaveSmartRule,
                        onToggleRule = onToggleSmartRule,
                        onDeleteRule = onDeleteSmartRule,
                        onSyncRulesToTarget = onSyncSmartRules
                    )
                    GeofenceAlertCard(
                        geofence = geofence,
                        liveState = liveState,
                        onToggleEnabled = onToggleGeofence,
                        onSetAnchorHere = onSetGeofenceHere,
                        onSelectRadius = onSelectGeofenceRadius,
                        onCycleAutoPoll = onCycleGeofenceAutoPoll
                    )
                    MultiZoneGeofenceCard(
                        zones = geofenceZones,
                        zoneStates = liveState.geofenceZoneStates,
                        hasLocationFix = liveState.lastLocation != null,
                        onAddZone = onAddGeofenceZone,
                        onToggleZone = onToggleGeofenceZone,
                        onDeleteZone = onDeleteGeofenceZone
                    )
                    MotionGuardCard(
                        liveState = liveState,
                        onToggleGuard = onToggleGuard,
                        onSelectLens = onSelectGuardLens,
                        onSelectSensitivity = onSelectGuardSensitivity,
                        onToggleSiren = onToggleGuardSiren,
                        onToggleNightFlash = onToggleGuardNightFlash
                    )
                    SoundGuardCard(
                        armed = liveState.soundGuardArmed,
                        statusMessage = liveState.soundGuardStatusMessage,
                        onToggleSoundGuard = onToggleSoundGuard
                    )
                    if (onUpdateAudioLoopConfig != null) {
                        AudioLoopSyncCard(
                            cloudUser = cloudUser,
                            config = audioLoopConfig,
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
                            config = audioLoopConfig,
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
                    IncidentClipGalleryCard(
                        clips = liveState.incidentClips,
                        onDeleteClip = onDeleteClip,
                        onSaveFrame = { bytes, label -> savePhotoToDevice(context, bytes, label) },
                        onExportZip = onExportIncidentZip?.let { exporter ->
                            { clip ->
                                exporter(clip).fold(
                                    onSuccess = { shareUri ->
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/zip"
                                            putExtra(Intent.EXTRA_STREAM, shareUri)
                                            putExtra(Intent.EXTRA_SUBJECT, "PulseLink Incident Report (${clip.source})")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(send, "Share Incident ZIP"))
                                        }.onFailure {
                                            Toast.makeText(context, "Unable to open share sheet", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onFailure = { err ->
                                        Toast.makeText(context, err.localizedMessage ?: "ZIP export failed", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    )
                    MirroredNotificationsCard(
                        notifications = liveState.mirroredNotifications,
                        onCopyOtp = { otp ->
                            clipboard.setText(AnnotatedString(otp))
                            Toast.makeText(context, "Copied OTP $otp", Toast.LENGTH_SHORT).show()
                        },
                        onDismissNotification = onDismissNotification,
                        onClearAll = onClearNotifications,
                        onReplyNotification = onReplyNotification,
                        onTriggerAction = onTriggerNotificationAction
                    )
                    IntruderWatchCard(
                        liveState = liveState,
                        onToggleWatch = onToggleIntruderWatch,
                        onToggleOption = onUpdateIntruderWatchOptions
                    )
                    CameraAndShellDeck(
                        liveState = liveState,
                        onStartLiveStream = onStartLiveStream,
                        onStopLiveStream = onStopLiveStream,
                        onToggleStreamLens = onToggleStreamLens,
                        onToggleStreamMute = onToggleStreamMute,
                        onToggleStreamNoiseCancellation = onToggleStreamNoiseCancellation,
                        onToggleStreamQuality = onToggleStreamQuality,
                        onToggleAdaptiveStream = onToggleAdaptiveStream,
                        onToggleIntercom = onToggleIntercom,
                        onSetIntercomHeld = onSetIntercomHeld,
                        onToggleRecordAudioClip = onToggleRecordAudioClip,
                        onCycleAutoStop = onCycleAutoStop,
                        onCycleStreamZoom = onCycleStreamZoom,
                        onSendCommand = dispatchCommand,
                        onEnterCameraPip = onEnterCameraPip
                    )
                    RecentCommandLogCard(commands = commands)
                }
                Column(
                    modifier = Modifier
                        .weight(1.05f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    RemoteDisplayCard(
                        liveState = liveState,
                        onStartMirror = onStartScreenMirror,
                        onStopMirror = onStopScreenMirror,
                        onToggleQuality = onToggleScreenQuality,
                        onSendTouch = onSendRemoteTouch,
                        onSendSwipe = onSendRemoteSwipe,
                        onSendNavCommand = dispatchCommand,
                        onTypeText = onSendRemoteTypeText,
                        onSendKey = onSendRemoteKey,
                        onEnterPip = onEnterScreenPip
                    )
                    DisplayKioskCard(
                        state = liveState.displayKioskState,
                        onRefresh = onRefreshDisplayStatus,
                        onSetBrightness = onSetRemoteBrightness,
                        onSetDnd = onSetRemoteDnd,
                        onToggleKeepAwake = onToggleRemoteKeepAwake
                    )
                    RemoteControlsDeck(
                        liveState = liveState,
                        onSendCommand = dispatchCommand
                    )
                    RemoteAppLauncherCard(
                        apps = liveState.remoteApps,
                        onFetchApps = onFetchRemoteApps,
                        onLaunchApp = onLaunchRemoteApp
                    )
                    RemoteFilesCard(
                        folderLabel = liveState.remoteFilesFolder,
                        files = liveState.remoteFiles,
                        lanEndpoint = liveState.lanEndpoint,
                        transferStatus = liveState.fileTransferStatus,
                        onBrowseFiles = onBrowseRemoteFiles,
                        onPullFile = onPullRemoteFile,
                        onUploadLargeFile = onUploadLargeFile
                    )
                    ClipboardHistoryCard(
                        pulledClipboard = liveState.pulledClipboard,
                        history = liveState.clipboardHistory,
                        onPushClipboard = onPushClipboardHistory,
                        onPullClipboard = { onSendCommand(RemoteAction.CLIPBOARD_PULL, null) },
                        onCopyLocal = { text ->
                            clipboard.setText(AnnotatedString(text))
                            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                        }
                    )
                    UptimeDigestCard(
                        digest = liveState.uptimeDigest,
                        onRefresh = onRefreshUptimeDigest
                    )
                    EncryptedDropCard(
                        title = "Encrypted File & Note Drop",
                        subtitle = "AES-256-GCM encrypted using ${activeTarget.displayName}'s Secret PIN.",
                        drops = liveState.dropEntries,
                        onSendNote = onSendNoteDrop,
                        onSendFileUri = onSendFileDrop
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    PermissionWatchdogBanner(
                        revokedPermissions = liveState.revokedPermissionsAlert,
                        snapshot = liveState.permissionSnapshot
                    )
                    TargetTelemetryCard(
                        target = activeTarget,
                        mqttStatus = mqttStatus,
                        liveState = liveState,
                        localNetwork = localNetwork,
                        onPing = { onSendCommand(RemoteAction.PING, null) },
                        onToggleTorch = {
                            onSendCommand(
                                if (liveState.telemetry.torchOn) RemoteAction.TORCH_OFF else RemoteAction.TORCH_ON,
                                null
                            )
                        },
                        onToggleAlarm = {
                            onSendCommand(
                                if (liveState.telemetry.ringing) RemoteAction.FIND_RING_STOP else RemoteAction.FIND_RING_START,
                                null
                            )
                        },
                        onLocate = { onSendCommand(RemoteAction.LOCATE_PING, null) },
                        onLockScreen = { dispatchCommand(RemoteAction.NAV_LOCK, null) },
                        onForceReconnect = onForceReconnect
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DashboardCategory.entries.forEach { cat ->
                            DashboardCategoryChip(
                                label = cat.label,
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                modifier = Modifier.testTag("cat_pill_${cat.name.lowercase()}")
                            )
                        }
                    }
                    if (selectedCategory == DashboardCategory.ALL) {
                        MultiDeviceGridCard(
                            savedTargets = savedTargets,
                            activeTargetId = activeTarget.deviceId,
                            multiStatuses = liveState.multiTargetStatuses,
                            onSelectTarget = onSelectTarget,
                            onBatchCommand = onBatchCommand
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.AUTOMATION) {
                        TelemetryChartsCard(
                            telemetryHistory = liveState.telemetryHistory,
                            alertConfig = telemetryAlertConfig,
                            activeAlert = liveState.activeTelemetryAlert,
                            onDismissAlert = onDismissTelemetryAlert,
                            onUpdateAlertConfig = onUpdateTelemetryAlertConfig
                        )
                        UptimeDigestCard(
                            digest = liveState.uptimeDigest,
                            onRefresh = onRefreshUptimeDigest
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.DISPLAY) {
                        RemoteDisplayCard(
                            liveState = liveState,
                            onStartMirror = onStartScreenMirror,
                            onStopMirror = onStopScreenMirror,
                            onToggleQuality = onToggleScreenQuality,
                            onSendTouch = onSendRemoteTouch,
                            onSendSwipe = onSendRemoteSwipe,
                            onSendNavCommand = dispatchCommand,
                            onTypeText = onSendRemoteTypeText,
                            onSendKey = onSendRemoteKey,
                            onEnterPip = onEnterScreenPip
                        )
                        DisplayKioskCard(
                            state = liveState.displayKioskState,
                            onRefresh = onRefreshDisplayStatus,
                            onSetBrightness = onSetRemoteBrightness,
                            onSetDnd = onSetRemoteDnd,
                            onToggleKeepAwake = onToggleRemoteKeepAwake
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.AUTOMATION) {
                        MacrosAndLocationDeck(
                            liveState = liveState,
                            customMacros = customMacros,
                            onRunMacro = onRunMacro,
                            onRunCustomMacro = onRunCustomMacro,
                            onDeleteCustomMacro = onDeleteCustomMacro,
                            onOpenMacroBuilder = { showMacroBuilder = true },
                            onLocate = { onSendCommand(RemoteAction.LOCATE_PING, null) }
                        )
                        if (queuedCommands.isNotEmpty() || selectedCategory == DashboardCategory.AUTOMATION) {
                            OfflineCommandQueueCard(
                                queuedCommands = queuedCommands,
                                autoQueueEnabled = autoQueueWhenOffline,
                                targetOnline = liveState.targetOnline,
                                onToggleAutoQueue = onToggleAutoQueueOffline,
                                onFlushNow = onFlushOfflineQueue,
                                onRemoveCommand = onRemoveQueuedCommand,
                                onClearAll = onClearOfflineQueue
                            )
                        }
                        LocationTrailCard(
                            trail = liveState.locationTrail,
                            totalMeters = liveState.trailTotalMeters,
                            onLocateNow = { onSendCommand(RemoteAction.LOCATE_PING, null) },
                            onClearTrail = onClearTrail,
                            geofence = geofence
                        )
                        SmartRulesCard(
                            rules = smartRules,
                            showSyncToTargetButton = true,
                            onSaveRule = onSaveSmartRule,
                            onToggleRule = onToggleSmartRule,
                            onDeleteRule = onDeleteSmartRule,
                            onSyncRulesToTarget = onSyncSmartRules
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.SECURITY) {
                        GeofenceAlertCard(
                            geofence = geofence,
                            liveState = liveState,
                            onToggleEnabled = onToggleGeofence,
                            onSetAnchorHere = onSetGeofenceHere,
                            onSelectRadius = onSelectGeofenceRadius,
                            onCycleAutoPoll = onCycleGeofenceAutoPoll
                        )
                        MultiZoneGeofenceCard(
                            zones = geofenceZones,
                            zoneStates = liveState.geofenceZoneStates,
                            hasLocationFix = liveState.lastLocation != null,
                            onAddZone = onAddGeofenceZone,
                            onToggleZone = onToggleGeofenceZone,
                            onDeleteZone = onDeleteGeofenceZone
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.CAMERA) {
                        MotionGuardCard(
                            liveState = liveState,
                            onToggleGuard = onToggleGuard,
                            onSelectLens = onSelectGuardLens,
                            onSelectSensitivity = onSelectGuardSensitivity,
                            onToggleSiren = onToggleGuardSiren,
                            onToggleNightFlash = onToggleGuardNightFlash
                        )
                        SoundGuardCard(
                            armed = liveState.soundGuardArmed,
                            statusMessage = liveState.soundGuardStatusMessage,
                            onToggleSoundGuard = onToggleSoundGuard
                        )
                        if (onUpdateAudioLoopConfig != null) {
                            AudioLoopSyncCard(
                                cloudUser = cloudUser,
                                config = audioLoopConfig,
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
                                config = audioLoopConfig,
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
                        IncidentClipGalleryCard(
                            clips = liveState.incidentClips,
                            onDeleteClip = onDeleteClip,
                            onSaveFrame = { bytes, label -> savePhotoToDevice(context, bytes, label) },
                            onExportZip = onExportIncidentZip?.let { exporter ->
                                { clip ->
                                    exporter(clip).fold(
                                        onSuccess = { shareUri ->
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/zip"
                                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                                putExtra(Intent.EXTRA_SUBJECT, "PulseLink Incident Report (${clip.source})")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(send, "Share Incident ZIP"))
                                            }.onFailure {
                                                Toast.makeText(context, "Unable to open share sheet", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onFailure = { err ->
                                            Toast.makeText(context, err.localizedMessage ?: "ZIP export failed", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.SECURITY) {
                        IntruderWatchCard(
                            liveState = liveState,
                            onToggleWatch = onToggleIntruderWatch,
                            onToggleOption = onUpdateIntruderWatchOptions
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.DISPLAY) {
                        RemoteAppLauncherCard(
                            apps = liveState.remoteApps,
                            onFetchApps = onFetchRemoteApps,
                            onLaunchApp = onLaunchRemoteApp
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.SECURITY) {
                        RemoteFilesCard(
                            folderLabel = liveState.remoteFilesFolder,
                            files = liveState.remoteFiles,
                            lanEndpoint = liveState.lanEndpoint,
                            transferStatus = liveState.fileTransferStatus,
                            onBrowseFiles = onBrowseRemoteFiles,
                            onPullFile = onPullRemoteFile,
                            onUploadLargeFile = onUploadLargeFile
                        )
                        EncryptedDropCard(
                            title = "Encrypted File & Note Drop",
                            subtitle = "AES-256-GCM encrypted using ${activeTarget.displayName}'s Secret PIN.",
                            drops = liveState.dropEntries,
                            onSendNote = onSendNoteDrop,
                            onSendFileUri = onSendFileDrop
                        )
                        ClipboardHistoryCard(
                            pulledClipboard = liveState.pulledClipboard,
                            history = liveState.clipboardHistory,
                            onPushClipboard = onPushClipboardHistory,
                            onPullClipboard = { onSendCommand(RemoteAction.CLIPBOARD_PULL, null) },
                            onCopyLocal = { text ->
                                clipboard.setText(AnnotatedString(text))
                                Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                            }
                        )
                        MirroredNotificationsCard(
                            notifications = liveState.mirroredNotifications,
                            onCopyOtp = { otp ->
                                clipboard.setText(AnnotatedString(otp))
                                Toast.makeText(context, "Copied OTP $otp", Toast.LENGTH_SHORT).show()
                            },
                            onDismissNotification = onDismissNotification,
                            onClearAll = onClearNotifications,
                            onReplyNotification = onReplyNotification,
                            onTriggerAction = onTriggerNotificationAction
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.DISPLAY) {
                        RemoteControlsDeck(
                            liveState = liveState,
                            onSendCommand = dispatchCommand
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.CAMERA) {
                        CameraAndShellDeck(
                            liveState = liveState,
                            onStartLiveStream = onStartLiveStream,
                            onStopLiveStream = onStopLiveStream,
                            onToggleStreamLens = onToggleStreamLens,
                            onToggleStreamMute = onToggleStreamMute,
                            onToggleStreamNoiseCancellation = onToggleStreamNoiseCancellation,
                            onToggleStreamQuality = onToggleStreamQuality,
                            onToggleAdaptiveStream = onToggleAdaptiveStream,
                            onToggleIntercom = onToggleIntercom,
                            onSetIntercomHeld = onSetIntercomHeld,
                            onToggleRecordAudioClip = onToggleRecordAudioClip,
                            onCycleAutoStop = onCycleAutoStop,
                            onCycleStreamZoom = onCycleStreamZoom,
                            onSendCommand = dispatchCommand,
                            onEnterCameraPip = onEnterCameraPip
                        )
                    }
                    if (selectedCategory == DashboardCategory.ALL || selectedCategory == DashboardCategory.AUTOMATION) {
                        RecentCommandLogCard(commands = commands)
                    }
                }
            }
        }
    }

    if (showMacroBuilder) {
        CustomMacroBuilderDialog(
            onSave = { name, steps ->
                onSaveCustomMacro(name, steps)
                showMacroBuilder = false
            },
            onDismiss = { showMacroBuilder = false }
        )
    }

    pendingSensitiveCmd?.let { (action, payload) ->
        val activity = context as? ComponentActivity
        val deviceLockAvailable = ControllerAuthGate.canUseDeviceLock(context)
        val preview = payload?.trim()?.take(80).orEmpty()
        AlertDialog(
            onDismissRequest = { pendingSensitiveCmd = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberReconnect)
                    Text("Confirm Sensitive Action")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Send ${action.title} to ${activeTarget.displayName}?",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (preview.isNotBlank()) {
                        Text(
                            text = "Payload: $preview",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (controllerSecurity.appLockEnabled && controllerSecurity.hasCustomPasscode) {
                        OutlinedTextField(
                            value = sensitivePinDraft,
                            onValueChange = {
                                sensitivePinDraft = it.take(16)
                                sensitivePinError = null
                            },
                            label = { Text("Enter App Lock PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_sensitive_pin")
                        )
                    }
                    sensitivePinError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = CrimsonAlert)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (controllerSecurity.appLockEnabled && controllerSecurity.hasCustomPasscode) {
                            if (onVerifyPasscode(sensitivePinDraft)) {
                                pendingSensitiveCmd = null
                                onSendCommand(action, payload)
                            } else {
                                sensitivePinError = "Incorrect App Lock PIN"
                            }
                        } else if (controllerSecurity.appLockEnabled && deviceLockAvailable && activity != null) {
                            ControllerAuthGate.promptDeviceUnlock(
                                activity = activity,
                                title = "Confirm ${action.title}",
                                subtitle = "Authenticate to send sensitive command",
                                onSuccess = {
                                    pendingSensitiveCmd = null
                                    onSendCommand(action, payload)
                                },
                                onError = { err ->
                                    sensitivePinError = err
                                }
                            )
                        } else {
                            pendingSensitiveCmd = null
                            onSendCommand(action, payload)
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_confirm_sensitive_cmd")
                ) {
                    Text("Confirm & Run")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (controllerSecurity.appLockEnabled &&
                        controllerSecurity.hasCustomPasscode &&
                        deviceLockAvailable &&
                        activity != null
                    ) {
                        OutlinedButton(
                            onClick = {
                                ControllerAuthGate.promptDeviceUnlock(
                                    activity = activity,
                                    title = "Confirm ${action.title}",
                                    subtitle = "Biometric verification",
                                    onSuccess = {
                                        pendingSensitiveCmd = null
                                        onSendCommand(action, payload)
                                    },
                                    onError = { err ->
                                        sensitivePinError = err
                                    }
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Biometric")
                        }
                    }
                    TextButton(
                        onClick = { pendingSensitiveCmd = null },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetTelemetryCard(
    target: SavedTargetDevice,
    mqttStatus: MqttLinkStatus,
    liveState: ControllerLiveState,
    localNetwork: NetworkTransport,
    onPing: () -> Unit,
    onToggleTorch: () -> Unit,
    onToggleAlarm: () -> Unit,
    onLocate: () -> Unit,
    onLockScreen: () -> Unit,
    onForceReconnect: () -> Unit
) {
    val brokerConnected = mqttStatus.phase == MqttConnectionPhase.CONNECTED
    val isReconnecting = !brokerConnected || localNetwork == NetworkTransport.OFFLINE
    val statusText = when {
        localNetwork == NetworkTransport.OFFLINE -> "No Network • Retrying every 3s"
        !brokerConnected -> mqttStatus.statusDetail
        liveState.targetOnline -> "Target ONLINE • 5s Heartbeat Active"
        else -> "Target OFFLINE (${liveState.presenceSource}) • QoS 1 Queuing"
    }
    val statusAccent = when {
        isReconnecting -> AmberReconnect
        liveState.targetOnline -> EmeraldSignal
        else -> CrimsonAlert
    }

    val telemetry = liveState.telemetry
    val titleName = liveState.targetDisplayNameOverride ?: target.displayName

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.25.dp, statusAccent.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            statusAccent.copy(alpha = 0.11f),
                            Color.Transparent
                        )
                    )
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AnimatedPulseBeacon(
                        isOnline = brokerConnected && liveState.targetOnline,
                        isReconnecting = isReconnecting
                    )
                    Column {
                        Text(
                            text = titleName,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "ID: ${target.deviceId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.size(6.dp))
                BatteryRingGauge(
                    percent = telemetry.batteryPct,
                    charging = telemetry.charging
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                FilledTonalButton(
                    onClick = onPing,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("ping_target_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NetworkPing,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Ping Link")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryChip(
                    icon = Icons.Rounded.CloudDone,
                    label = if (brokerConnected) "MQTT WSS OK" else "Retry #${mqttStatus.reconnectAttempt}",
                    accentColor = if (brokerConnected) EmeraldSignal else AmberReconnect
                )
                TelemetryChip(
                    icon = if (telemetry.charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                    label = "${telemetry.batteryPct}%${if (telemetry.charging) " Charging" else ""}",
                    accentColor = if (telemetry.batteryPct <= 20) CrimsonAlert else EmeraldSignal
                )
                TelemetryChip(
                    icon = when (telemetry.networkTransport) {
                        NetworkTransport.WIFI -> Icons.Rounded.Wifi
                        NetworkTransport.CELLULAR -> Icons.Rounded.CellTower
                        NetworkTransport.ETHERNET -> Icons.Rounded.Wifi
                        NetworkTransport.OFFLINE -> Icons.Rounded.WifiOff
                    },
                    label = "${telemetry.networkTransport.name} • ${telemetry.ringerMode.label}",
                    accentColor = MaterialTheme.colorScheme.primary
                )
                liveState.lastRttMs?.let { rtt ->
                    TelemetryChip(
                        icon = Icons.Rounded.Speed,
                        label = "RTT ${rtt}ms",
                        accentColor = if (rtt <= 600L) EmeraldSignal else AmberReconnect
                    )
                }
                if (telemetry.storageFreeMb > 0 || telemetry.ramFreePct > 0 || telemetry.batteryTempTenthsC > 0) {
                    val vitalsParts = buildList {
                        if (telemetry.storageFreeMb > 0) {
                            add("${String.format(Locale.US, "%.1f", telemetry.storageFreeMb / 1024f)}GB free")
                        }
                        if (telemetry.ramFreePct > 0) {
                            add("RAM ${telemetry.ramFreePct}%")
                        }
                        if (telemetry.batteryTempTenthsC > 0) {
                            add("${String.format(Locale.US, "%.1f", telemetry.batteryTempTenthsC / 10f)}°C")
                        }
                    }
                    TelemetryChip(
                        icon = Icons.Rounded.Memory,
                        label = vitalsParts.joinToString(" • "),
                        accentColor = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // 1-Tap Mobile Quick Emergency Action Dock
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickActionDockTile(
                    icon = if (telemetry.torchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                    label = if (telemetry.torchOn) "Flash ON" else "Flash",
                    active = telemetry.torchOn,
                    accentColor = AmberReconnect,
                    onClick = onToggleTorch,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_dock_torch")
                )
                QuickActionDockTile(
                    icon = if (telemetry.ringing) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
                    label = if (telemetry.ringing) "Stop" else "Alarm",
                    active = telemetry.ringing,
                    accentColor = CrimsonAlert,
                    onClick = onToggleAlarm,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_dock_alarm")
                )
                QuickActionDockTile(
                    icon = Icons.Rounded.LocationOn,
                    label = "Locate",
                    accentColor = EmeraldSignal,
                    onClick = onLocate,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_dock_locate")
                )
                QuickActionDockTile(
                    icon = Icons.Rounded.Lock,
                    label = "Lock",
                    accentColor = MaterialTheme.colorScheme.primary,
                    onClick = onLockScreen,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_dock_lock")
                )
            }

            val context = LocalContext.current
            var hasNotifPerm by remember {
                mutableStateOf(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                    } else true
                )
            }
            val notifLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { hasNotifPerm = it }

            if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                OutlinedButton(
                    onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("enable_alerts_button")
                ) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Enable Low-Battery & Offline Alerts")
                }
            }

            if (isReconnecting) {
                OutlinedButton(
                    onClick = onForceReconnect,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Autorenew, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Reconnect Now")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MacrosAndLocationDeck(
    liveState: ControllerLiveState,
    customMacros: List<CustomMacro>,
    onRunMacro: (RemoteMacro) -> Unit,
    onRunCustomMacro: (CustomMacro) -> Unit,
    onDeleteCustomMacro: (String) -> Unit,
    onOpenMacroBuilder: () -> Unit,
    onLocate: () -> Unit
) {
    val context = LocalContext.current
    val fix = liveState.lastLocation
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
                    Icon(Icons.Rounded.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Quick Macros & Locate", style = MaterialTheme.typography.titleLarge)
                }
                FilledTonalButton(
                    onClick = onLocate,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cmd_locate_ping")
                ) {
                    Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Locate")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RemoteMacro.entries.forEach { macro ->
                    OutlinedButton(
                        onClick = { onRunMacro(macro) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("macro_${macro.name.lowercase()}")
                    ) {
                        Text(macro.label, style = MaterialTheme.typography.labelMedium)
                    }
                }
                customMacros.forEach { macro ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = { onRunCustomMacro(macro) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("custom_macro_${macro.id}")
                        ) {
                            Text("${macro.name} (${macro.steps.size})", style = MaterialTheme.typography.labelMedium)
                        }
                        androidx.compose.material3.IconButton(
                            onClick = { onDeleteCustomMacro(macro.id) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete custom macro ${macro.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = onOpenMacroBuilder,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_new_custom_macro")
                ) {
                    Text("+ Custom Macro", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (fix != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.testTag("open_location_map"),
                    onClick = {
                        val mapUrl = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", fix.latitude, fix.longitude)
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mapUrl)))
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = String.format(Locale.US, "%.4f, %.4f (±%.0fm)", fix.latitude, fix.longitude, fix.accuracyMeters),
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldSignal
                            )
                            Text(
                                text = "${fix.provider.uppercase()} • ${formatTimestampShort(fix.capturedAtMs)} • Tap for Map",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open location in map", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteControlsDeck(
    liveState: ControllerLiveState,
    onSendCommand: (RemoteAction, String?) -> Unit
) {
    val telemetry = liveState.telemetry
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var volumeSliderValue by remember(telemetry.volumePct) {
        mutableFloatStateOf(telemetry.volumePct.toFloat())
    }
    var vibratePattern by remember { mutableStateOf("350,150,500") }
    var ttsInput by remember { mutableStateOf("") }
    var utilityInput by remember { mutableStateOf("") }
    var phoneNumberInput by remember { mutableStateOf("") }
    var smsBodyInput by remember { mutableStateOf("") }

    // 1. Hardware Controls (Torch, Find Alarm, Volume, Ringer Mode, Custom Vibration)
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
                Text("Hardware & Volume", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${volumeSliderValue.roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val torchActive = telemetry.torchOn
                Button(
                    onClick = {
                        onSendCommand(
                            if (torchActive) RemoteAction.TORCH_OFF else RemoteAction.TORCH_ON,
                            null
                        )
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (torchActive) AmberReconnect else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (torchActive) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .testTag("cmd_torch_toggle")
                ) {
                    Icon(
                        imageVector = if (torchActive) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(if (torchActive) "Flashlight ON" else "Flashlight", fontWeight = FontWeight.SemiBold)
                }

                val ringing = telemetry.ringing
                Button(
                    onClick = {
                        onSendCommand(
                            if (ringing) RemoteAction.FIND_RING_STOP else RemoteAction.FIND_RING_START,
                            null
                        )
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (ringing) CrimsonAlert else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (ringing) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .testTag("cmd_find_ring_toggle")
                ) {
                    Icon(
                        imageVector = if (ringing) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(if (ringing) "Stop Alarm" else "Loud Alarm", fontWeight = FontWeight.SemiBold)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalIconButton(
                    onClick = { onSendCommand(RemoteAction.VOLUME_DOWN, null) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("cmd_volume_down")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeDown, contentDescription = "Volume down")
                }
                Slider(
                    value = volumeSliderValue,
                    onValueChange = { volumeSliderValue = it },
                    onValueChangeFinished = {
                        onSendCommand(RemoteAction.VOLUME_SET, volumeSliderValue.roundToInt().toString())
                    },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalIconButton(
                    onClick = { onSendCommand(RemoteAction.VOLUME_UP, null) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("cmd_volume_up")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Volume up")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RingerModeOption.entries.forEach { option ->
                    val selected = telemetry.ringerMode == option
                    OutlinedButton(
                        onClick = { onSendCommand(RemoteAction.RINGER_MODE, option.name) },
                        shape = RoundedCornerShape(12.dp),
                        colors = if (selected) {
                            ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        } else ButtonDefaults.outlinedButtonColors(),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text(option.label)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = vibratePattern,
                    onValueChange = { vibratePattern = it.take(40) },
                    label = { Text("Vibration ms") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = { onSendCommand(RemoteAction.VIBRATE_PATTERN, vibratePattern) },
                    modifier = Modifier.height(52.dp)
                ) {
                    Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Pulse")
                }
            }
        }
    }

    // 2. Media, TTS, Two-Way Clipboard & Open URL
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
            Text("Media, TTS & Two-Way Clipboard", style = MaterialTheme.typography.titleLarge)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = { onSendCommand(RemoteAction.MEDIA_PREV, null) },
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous track")
                }
                FilledIconButton(
                    onClick = { onSendCommand(RemoteAction.MEDIA_PLAY_PAUSE, null) },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.size(58.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play or pause media")
                }
                FilledTonalIconButton(
                    onClick = { onSendCommand(RemoteAction.MEDIA_NEXT, null) },
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next track")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = ttsInput,
                    onValueChange = { ttsInput = it.take(300) },
                    label = { Text("Text-to-Speech") },
                    placeholder = { Text("Make Target phone speak...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = {
                        onSendCommand(RemoteAction.TTS_SPEAK, ttsInput)
                        ttsInput = ""
                    },
                    enabled = ttsInput.isNotBlank(),
                    modifier = Modifier.height(52.dp)
                ) {
                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Speak")
                }
            }

            OutlinedTextField(
                value = utilityInput,
                onValueChange = { utilityInput = it.take(400) },
                label = { Text("Clipboard Text or https:// YouTube URL") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("remote_payload_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        onSendCommand(RemoteAction.CLIPBOARD_PUSH, utilityInput)
                        utilityInput = ""
                    },
                    enabled = utilityInput.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("cmd_push_clipboard")
                ) {
                    Icon(Icons.Rounded.ContentPasteGo, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Push")
                }
                OutlinedButton(
                    onClick = { onSendCommand(RemoteAction.CLIPBOARD_PULL, null) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Pull Clip")
                }
                OutlinedButton(
                    onClick = {
                        onSendCommand(RemoteAction.OPEN_URL, utilityInput)
                        utilityInput = ""
                    },
                    enabled = utilityInput.trim().startsWith("https://", ignoreCase = true),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("cmd_open_url")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Open URL")
                }
            }

            if (liveState.pulledClipboard.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        clipboard.setText(AnnotatedString(liveState.pulledClipboard))
                        Toast.makeText(context, "Copied Target clipboard", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Target Clip: ${liveState.pulledClipboard}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy target clipboard", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    // 3. Phone Call / SMS & System Navigation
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
            Text("Phone Call, SMS & System Nav", style = MaterialTheme.typography.titleLarge)

            OutlinedTextField(
                value = phoneNumberInput,
                onValueChange = { phoneNumberInput = it.take(20) },
                label = { Text("Phone Number") },
                placeholder = { Text("+15551234567") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = smsBodyInput,
                onValueChange = { smsBodyInput = it.take(300) },
                label = { Text("SMS Message") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { onSendCommand(RemoteAction.CALL_DIAL, phoneNumberInput) },
                    enabled = phoneNumberInput.trim().length >= 3,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Call")
                }
                OutlinedButton(
                    onClick = {
                        val payload = JSONObject().apply {
                            put("to", phoneNumberInput.trim())
                            put("body", smsBodyInput.trim())
                        }.toString()
                        onSendCommand(RemoteAction.SMS_COMPOSE, payload)
                    },
                    enabled = phoneNumberInput.trim().length >= 3 && smsBodyInput.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Send SMS")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NavPadButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    label = "Back",
                    onClick = { onSendCommand(RemoteAction.NAV_BACK, null) },
                    modifier = Modifier.weight(1f)
                )
                NavPadButton(
                    icon = Icons.Rounded.Home,
                    label = "Home",
                    onClick = { onSendCommand(RemoteAction.NAV_HOME, null) },
                    modifier = Modifier.weight(1f)
                )
                NavPadButton(
                    icon = Icons.Rounded.ViewCarousel,
                    label = "Recents",
                    onClick = { onSendCommand(RemoteAction.NAV_RECENTS, null) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NavPadButton(
                    icon = Icons.Rounded.NotificationsActive,
                    label = "Shade",
                    onClick = { onSendCommand(RemoteAction.NAV_NOTIFICATIONS, null) },
                    modifier = Modifier.weight(1f)
                )
                NavPadButton(
                    icon = Icons.Rounded.Lock,
                    label = "Lock Screen",
                    onClick = { onSendCommand(RemoteAction.NAV_LOCK, null) },
                    modifier = Modifier.weight(1f)
                )
                NavPadButton(
                    icon = Icons.Rounded.LockOpen,
                    label = "Wake / Unlock",
                    onClick = { onSendCommand(RemoteAction.WAKE_SCREEN, null) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CameraAndShellDeck(
    liveState: ControllerLiveState,
    onStartLiveStream: () -> Unit,
    onStopLiveStream: () -> Unit,
    onToggleStreamLens: () -> Unit,
    onToggleStreamMute: () -> Unit,
    onToggleStreamNoiseCancellation: () -> Unit = {},
    onToggleStreamQuality: () -> Unit,
    onToggleAdaptiveStream: () -> Unit = {},
    onToggleIntercom: () -> Unit,
    onSetIntercomHeld: (Boolean) -> Unit = {},
    onToggleRecordAudioClip: () -> Unit = {},
    onCycleAutoStop: () -> Unit,
    onCycleStreamZoom: () -> Unit,
    onSendCommand: (RemoteAction, String?) -> Unit,
    onEnterCameraPip: (() -> Unit)? = null
) {
    var shellInput by remember { mutableStateOf("uname -a") }

    LiveCameraStreamCard(
        liveState = liveState,
        onStartStream = onStartLiveStream,
        onStopStream = onStopLiveStream,
        onToggleLens = onToggleStreamLens,
        onToggleMute = onToggleStreamMute,
        onToggleNoiseCancellation = onToggleStreamNoiseCancellation,
        onToggleQuality = onToggleStreamQuality,
        onToggleAdaptiveStream = onToggleAdaptiveStream,
        onToggleIntercom = onToggleIntercom,
        onSetIntercomHeld = onSetIntercomHeld,
        onToggleRecordAudioClip = onToggleRecordAudioClip,
        onCycleAutoStop = onCycleAutoStop,
        onCycleZoom = onCycleStreamZoom,
        onSendCommand = onSendCommand,
        onSavePhoto = { ctx, bytes, lens -> savePhotoToDevice(ctx, bytes, lens) },
        onEnterPip = onEnterCameraPip
    )

    // Termux / Shell Executor Card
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
                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Termux / Shell Executor", style = MaterialTheme.typography.titleLarge)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("uname -a", "uptime", "df -h", "battery").forEach { quickCmd ->
                    OutlinedButton(
                        onClick = {
                            shellInput = quickCmd
                            onSendCommand(RemoteAction.SHELL_EXEC, quickCmd)
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(quickCmd, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = shellInput,
                    onValueChange = { shellInput = it.take(240) },
                    label = { Text("Command") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilledIconButton(
                    onClick = { onSendCommand(RemoteAction.SHELL_EXEC, shellInput) },
                    enabled = shellInput.isNotBlank(),
                    modifier = Modifier.size(50.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Execute command")
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp, max = 180.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(TerminalSurfaceDark)
                    .padding(10.dp)
            ) {
                Text(
                    text = liveState.shellOutput,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = TerminalTextCyan
                )
            }
        }
    }
}

private fun savePhotoToDevice(context: Context, jpegBytes: ByteArray, lens: String) {
    val fileName = "PulseLink_${lens}_${System.currentTimeMillis()}.jpg"
    val saved = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/PulseLink")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(jpegBytes)
            }
            true
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return@runCatching false
            java.io.File(dir, fileName).writeBytes(jpegBytes)
            true
        }
    }.getOrDefault(false)

    Toast.makeText(
        context,
        if (saved) "Saved $fileName" else "Unable to save photo",
        Toast.LENGTH_SHORT
    ).show()
}

@Composable
private fun NavPadButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.height(50.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.size(6.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RecentCommandLogCard(commands: List<CommandRecord>) {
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
            Text("Live MQTT Command Acks", style = MaterialTheme.typography.titleLarge)
            if (commands.isEmpty()) {
                Text(
                    text = "No commands sent yet. Tap Ping or any control above.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                commands.take(8).forEach { cmd ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cmd.action.title,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = cmd.resultMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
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
