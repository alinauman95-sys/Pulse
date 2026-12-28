package com.example

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.PairingStore
import com.example.model.DeviceRole
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.system.ControllerAuthGate
import com.example.system.TargetDeviceInspector
import com.example.ui.components.EncryptedBackupDialog
import com.example.ui.components.SavedDevicesManagerDialog
import com.example.ui.components.pulseAmbientBackground
import com.example.ui.components.TermuxSetupDialog
import com.example.ui.screens.ControllerDashboardScreen
import com.example.ui.screens.RolePairingScreen
import com.example.ui.screens.TargetDashboardScreen
import com.example.ui.screens.TimelineSettingsScreen
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.PulseLinkTheme
import com.example.viewmodel.ControllerLiveState
import com.example.viewmodel.PulseLinkViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

enum class PipFeedKind {
    SCREEN,
    CAMERA
}

class MainActivity : ComponentActivity() {
    private var pendingScreenCastQuality by mutableStateOf<StreamQuality?>(null)
    private var isInPipMode by mutableStateOf(false)
    private var pipPreferredKind by mutableStateOf(PipFeedKind.SCREEN)
    private var canAutoEnterPip by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeIntentExtras(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            isInPipMode = isInPictureInPictureMode
        }
        setContent {
            PulseLinkTheme {
                PulseLinkApp(
                    pendingScreenCastQuality = pendingScreenCastQuality,
                    onConsumeScreenCastRequest = { pendingScreenCastQuality = null },
                    isInPipMode = isInPipMode,
                    pipPreferredKind = pipPreferredKind,
                    pipSupported = supportsPip(),
                    onUpdatePipAvailability = { available, kind ->
                        canAutoEnterPip = available
                        if (available) {
                            pipPreferredKind = kind
                        }
                    },
                    onEnterPip = { kind -> enterPipMode(kind) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntentExtras(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (canAutoEnterPip) {
            enterPipMode(pipPreferredKind)
        }
    }

    @Suppress("DEPRECATION")
    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    private fun supportsPip(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    private fun enterPipMode(kind: PipFeedKind) {
        if (!supportsPip() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        pipPreferredKind = kind
        val aspect = if (kind == PipFeedKind.SCREEN) Rational(9, 16) else Rational(4, 3)
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(aspect)
            .build()
        runCatching { enterPictureInPictureMode(params) }
    }

    private fun consumeIntentExtras(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_REQUEST_SCREEN_CAST, false) == true) {
            pendingScreenCastQuality = StreamQuality.fromRaw(
                intent.getStringExtra(EXTRA_SCREEN_CAST_QUALITY)
            )
            intent.removeExtra(EXTRA_REQUEST_SCREEN_CAST)
        }
    }

    companion object {
        const val EXTRA_REQUEST_SCREEN_CAST = "extra_request_screen_cast"
        const val EXTRA_SCREEN_CAST_QUALITY = "extra_screen_cast_quality"
    }
}

private enum class PulseTab {
    PRIMARY,
    TIMELINE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseLinkApp(
    pendingScreenCastQuality: StreamQuality? = null,
    onConsumeScreenCastRequest: () -> Unit = {},
    isInPipMode: Boolean = false,
    pipPreferredKind: PipFeedKind = PipFeedKind.SCREEN,
    pipSupported: Boolean = false,
    onUpdatePipAvailability: (Boolean, PipFeedKind) -> Unit = { _, _ -> },
    onEnterPip: (PipFeedKind) -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val viewModel: PulseLinkViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val appContext = app.applicationContext
                PulseLinkViewModel(
                    store = PairingStore(appContext),
                    inspector = TargetDeviceInspector(appContext),
                    appContext = appContext
                )
            }
        }
    )

    val snapshot by viewModel.storeSnapshot.collectAsStateWithLifecycle()
    val controllerMqttStatus by viewModel.controllerMqttStatus.collectAsStateWithLifecycle()
    val controllerLive by viewModel.controllerLive.collectAsStateWithLifecycle()
    val controllerCommands by viewModel.controllerCommands.collectAsStateWithLifecycle()
    val controllerEvents by viewModel.controllerEvents.collectAsStateWithLifecycle()
    val targetServiceRuntime by viewModel.targetServiceRuntime.collectAsStateWithLifecycle()
    val localNetwork by viewModel.localNetwork.collectAsStateWithLifecycle()
    val cloudUser by viewModel.cloudUser.collectAsStateWithLifecycle()
    val cloudVaultMeta by viewModel.cloudVaultMeta.collectAsStateWithLifecycle()
    val cloudBusy by viewModel.cloudBusy.collectAsStateWithLifecycle()
    val cloudAudioLoopClips by viewModel.cloudAudioLoopClips.collectAsStateWithLifecycle()
    val audioLoopRuntime by viewModel.audioLoopRuntime.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.uiMessages.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    var showSavedDevicesDialog by remember { mutableStateOf(false) }
    var showTermuxDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(PulseTab.PRIMARY) }
    var isControllerUnlocked by remember {
        mutableStateOf(!snapshot.controllerSecurity.appLockEnabled)
    }

    LaunchedEffect(snapshot.controllerSecurity.appLockEnabled) {
        if (!snapshot.controllerSecurity.appLockEnabled) {
            isControllerUnlocked = true
        }
    }

    val screenLive = controllerLive.screenStatus.videoState == StreamVideoState.STREAMING ||
        controllerLive.latestScreenFrame != null && controllerLive.screenStatus.videoState == StreamVideoState.STARTING
    val cameraLive = controllerLive.streamStatus.videoState == StreamVideoState.STREAMING ||
        controllerLive.latestStreamFrame != null && controllerLive.streamStatus.videoState == StreamVideoState.STARTING
    LaunchedEffect(snapshot.role, screenLive, cameraLive, isControllerUnlocked) {
        val eligible = snapshot.role == DeviceRole.CONTROLLER && isControllerUnlocked && (screenLive || cameraLive)
        val kind = if (screenLive) PipFeedKind.SCREEN else PipFeedKind.CAMERA
        onUpdatePipAvailability(eligible, kind)
    }

    val isSetupNeeded = snapshot.role == DeviceRole.UNSET ||
        (snapshot.role == DeviceRole.CONTROLLER && snapshot.activeTarget == null)

    if (isInPipMode && snapshot.role == DeviceRole.CONTROLLER && isControllerUnlocked && !isSetupNeeded) {
        PipLiveFeedOverlay(
            liveState = controllerLive,
            preferredKind = pipPreferredKind
        )
        return
    }

    if (isSetupNeeded) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .pulseAmbientBackground(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(stringResource(R.string.app_name))
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = Color.Transparent
                    )
                )
            }
        ) { innerPadding ->
            RolePairingScreen(
                snapshot = snapshot,
                onPairNewTarget = viewModel::pairNewTarget,
                onPairFromQr = viewModel::pairFromQrPayload,
                onSelectSavedTarget = viewModel::selectSavedTarget,
                onActivateTargetMode = viewModel::activateTargetMode,
                onUpdateTargetIdentity = viewModel::updateTargetIdentity,
                onOpenTermuxGuide = { showTermuxDialog = true },
                modifier = Modifier.padding(innerPadding)
            )
        }
    } else if (snapshot.role == DeviceRole.CONTROLLER &&
        snapshot.controllerSecurity.appLockEnabled &&
        !isControllerUnlocked
    ) {
        ControllerLockOverlay(
            hasCustomPasscode = snapshot.controllerSecurity.hasCustomPasscode,
            canUseDeviceLock = ControllerAuthGate.canUseDeviceLock(context),
            autoPromptBiometric = snapshot.controllerSecurity.autoPromptBiometric,
            onTriggerBiometric = { onErr ->
                if (activity != null) {
                    ControllerAuthGate.promptDeviceUnlock(
                        activity = activity,
                        title = "Unlock PulseLink Controller",
                        subtitle = "Verify biometric or device credential",
                        onSuccess = { isControllerUnlocked = true },
                        onError = onErr
                    )
                } else {
                    onErr("Biometric prompt unavailable")
                }
            },
            onVerifyPasscode = { pin ->
                if (viewModel.verifyControllerPasscode(pin)) {
                    isControllerUnlocked = true
                    true
                } else {
                    false
                }
            },
            onFallbackSkipIfNoLock = {
                isControllerUnlocked = true
            }
        )
    } else {
        if (selectedTab == PulseTab.TIMELINE) {
            BackHandler {
                selectedTab = PulseTab.PRIMARY
            }
        }

        val primaryTabTitle = if (snapshot.role == DeviceRole.CONTROLLER) {
            stringResource(R.string.nav_remote)
        } else {
            stringResource(R.string.nav_target)
        }
        val primaryTabIcon = if (snapshot.role == DeviceRole.CONTROLLER) {
            Icons.Rounded.PhonelinkSetup
        } else {
            Icons.Rounded.Radar
        }
        val activeMqttStatus = if (snapshot.role == DeviceRole.CONTROLLER) {
            controllerMqttStatus
        } else {
            targetServiceRuntime.mqttStatus
        }
        val activeEvents = if (snapshot.role == DeviceRole.CONTROLLER) {
            controllerEvents
        } else {
            targetServiceRuntime.recentEvents
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pulseAmbientBackground()
        ) {
            val useRail = maxWidth >= 700.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    Column {
                        CenterAlignedTopAppBar(
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = when (selectedTab) {
                                            PulseTab.PRIMARY -> if (snapshot.role == DeviceRole.CONTROLLER) {
                                                "Control"
                                            } else {
                                                "Target Listener"
                                            }
                                            PulseTab.TIMELINE -> "Recovery & Logs"
                                        }
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                        )
                                    ) {
                                        Text(
                                            text = "v${BuildConfig.VERSION_NAME}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            },
                            actions = {
                                if (snapshot.role == DeviceRole.CONTROLLER && snapshot.controllerSecurity.appLockEnabled) {
                                    IconButton(
                                        onClick = { isControllerUnlocked = false },
                                        modifier = Modifier.testTag("btn_lock_controller")
                                    ) {
                                        Icon(Icons.Rounded.Lock, contentDescription = "Lock Controller Dashboard")
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { showSavedDevicesDialog = true },
                                    modifier = Modifier
                                        .padding(end = 8.dp)
                                        .testTag("devices_unpair_menu_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Devices,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Devices", style = MaterialTheme.typography.labelSmall)
                                }
                            },
                            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                                containerColor = Color.Transparent
                            )
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            thickness = 0.5.dp
                        )
                    }
                },
                bottomBar = {
                    if (!useRail) {
                        Column {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                                thickness = 0.75.dp
                            )
                            NavigationBar(
                                windowInsets = WindowInsets.navigationBars,
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                                tonalElevation = 0.dp
                            ) {
                                val navColors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                )
                                NavigationBarItem(
                                    selected = selectedTab == PulseTab.PRIMARY,
                                    onClick = { selectedTab = PulseTab.PRIMARY },
                                    icon = { Icon(primaryTabIcon, contentDescription = primaryTabTitle) },
                                    label = { Text(primaryTabTitle) },
                                    colors = navColors,
                                    modifier = Modifier.testTag("nav_primary_tab")
                                )
                                NavigationBarItem(
                                    selected = selectedTab == PulseTab.TIMELINE,
                                    onClick = { selectedTab = PulseTab.TIMELINE },
                                    icon = { Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.nav_timeline)) },
                                    label = { Text(stringResource(R.string.nav_timeline)) },
                                    colors = navColors,
                                    modifier = Modifier.testTag("nav_timeline_tab")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                            NavigationRailItem(
                                selected = selectedTab == PulseTab.PRIMARY,
                                onClick = { selectedTab = PulseTab.PRIMARY },
                                icon = { Icon(primaryTabIcon, contentDescription = primaryTabTitle) },
                                label = { Text(primaryTabTitle) }
                            )
                            NavigationRailItem(
                                selected = selectedTab == PulseTab.TIMELINE,
                                onClick = { selectedTab = PulseTab.TIMELINE },
                                icon = { Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.nav_timeline)) },
                                label = { Text(stringResource(R.string.nav_timeline)) }
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (selectedTab) {
                            PulseTab.PRIMARY -> {
                                if (snapshot.role == DeviceRole.CONTROLLER) {
                                    ControllerDashboardScreen(
                                        activeTarget = snapshot.activeTarget,
                                        mqttStatus = controllerMqttStatus,
                                        liveState = controllerLive,
                                        localNetwork = localNetwork,
                                        commands = controllerCommands,
                                        customMacros = snapshot.customMacros,
                                        geofence = snapshot.geofence,
                                        controllerSecurity = snapshot.controllerSecurity,
                                        onVerifyPasscode = viewModel::verifyControllerPasscode,
                                        onSendCommand = viewModel::sendRemoteCommand,
                                        onStartLiveStream = viewModel::startLiveStream,
                                        onStopLiveStream = viewModel::stopLiveStream,
                                        onToggleStreamLens = viewModel::toggleStreamLens,
                                        onToggleStreamMute = viewModel::toggleStreamMute,
                                        onToggleStreamNoiseCancellation = viewModel::toggleStreamNoiseCancellation,
                                        onToggleStreamQuality = viewModel::toggleStreamQuality,
                                        onToggleIntercom = viewModel::toggleIntercom,
                                        onCycleAutoStop = viewModel::cycleAutoStopOption,
                                        onCycleStreamZoom = viewModel::cycleStreamZoom,
                                        onToggleGuard = viewModel::toggleGuardMode,
                                        onSelectGuardLens = viewModel::selectGuardLens,
                                        onSelectGuardSensitivity = viewModel::selectGuardSensitivity,
                                        onToggleGuardSiren = viewModel::toggleGuardSiren,
                                        onToggleGuardNightFlash = viewModel::toggleGuardNightFlash,
                                        onSetGeofenceHere = viewModel::setGeofenceHere,
                                        onToggleGeofence = viewModel::toggleGeofenceEnabled,
                                        onSelectGeofenceRadius = viewModel::updateGeofenceRadius,
                                        onCycleGeofenceAutoPoll = viewModel::cycleGeofenceAutoPoll,
                                        onToggleIntruderWatch = viewModel::toggleIntruderWatch,
                                        onUpdateIntruderWatchOptions = viewModel::updateIntruderWatchOptions,
                                        onFetchRemoteApps = viewModel::fetchRemoteApps,
                                        onLaunchRemoteApp = viewModel::launchRemoteApp,
                                        onSendNoteDrop = viewModel::sendEncryptedNoteDrop,
                                        onSendFileDrop = viewModel::sendEncryptedFileDrop,
                                        onDismissNotification = viewModel::dismissMirroredNotification,
                                        onClearNotifications = viewModel::clearMirroredNotifications,
                                        onRunMacro = viewModel::runMacro,
                                        onSaveCustomMacro = viewModel::saveCustomMacro,
                                        onDeleteCustomMacro = viewModel::deleteCustomMacro,
                                        onRunCustomMacro = viewModel::runCustomMacro,
                                        onStartScreenMirror = viewModel::startScreenMirror,
                                        onStopScreenMirror = viewModel::stopScreenMirror,
                                        onToggleScreenQuality = viewModel::toggleScreenQuality,
                                        onSendRemoteTouch = viewModel::sendRemoteTouch,
                                        onSendRemoteSwipe = viewModel::sendRemoteSwipe,
                                        onForceReconnect = viewModel::forceReconnect,
                                        savedTargets = snapshot.savedTargets,
                                        smartRules = snapshot.smartRules,
                                        telemetryAlertConfig = snapshot.telemetryAlertConfig,
                                        onSelectTarget = viewModel::selectSavedTarget,
                                        onBatchCommand = viewModel::sendBatchCommand,
                                        onSaveSmartRule = viewModel::saveSmartRule,
                                        onToggleSmartRule = viewModel::toggleSmartRule,
                                        onDeleteSmartRule = viewModel::deleteSmartRule,
                                        onSyncSmartRules = viewModel::syncSmartRulesToTarget,
                                        onUpdateTelemetryAlertConfig = viewModel::updateTelemetryAlertConfig,
                                        onDismissTelemetryAlert = viewModel::dismissTelemetryAlert,
                                        onSendRemoteTypeText = viewModel::sendRemoteTypeText,
                                        onSendRemoteKey = viewModel::sendRemoteKey,
                                        onEnterScreenPip = if (pipSupported) ({ onEnterPip(PipFeedKind.SCREEN) }) else null,
                                        onEnterCameraPip = if (pipSupported) ({ onEnterPip(PipFeedKind.CAMERA) }) else null,
                                        onDeleteClip = viewModel::deleteIncidentClip,
                                        onClearTrail = viewModel::clearLocationTrail,
                                        onRefreshDisplayStatus = viewModel::refreshDisplayKioskStatus,
                                        onSetRemoteBrightness = viewModel::setRemoteBrightness,
                                        onSetRemoteDnd = viewModel::setRemoteDndMode,
                                        onToggleRemoteKeepAwake = viewModel::toggleRemoteKeepAwake,
                                        onBrowseRemoteFiles = viewModel::browseRemoteFiles,
                                        onPullRemoteFile = viewModel::pullRemoteFile,
                                        onUploadLargeFile = viewModel::uploadLargeFileToTarget,
                                        onToggleAdaptiveStream = viewModel::toggleAdaptiveStream,
                                        onSetIntercomHeld = viewModel::setIntercomHeld,
                                        onToggleRecordAudioClip = viewModel::toggleRecordAudioClip,
                                        queuedCommands = snapshot.queuedCommands,
                                        autoQueueWhenOffline = snapshot.autoQueueWhenOffline,
                                        onToggleAutoQueueOffline = viewModel::setAutoQueueWhenOffline,
                                        onFlushOfflineQueue = { viewModel.flushQueuedCommands() },
                                        onRemoveQueuedCommand = viewModel::removeQueuedCommand,
                                        onClearOfflineQueue = viewModel::clearQueuedCommands,
                                        onExportIncidentZip = viewModel::exportIncidentReportZip,
                                        geofenceZones = snapshot.geofenceZones,
                                        onToggleSoundGuard = viewModel::toggleSoundGuard,
                                        onPushClipboardHistory = viewModel::pushClipboardWithHistory,
                                        onReplyNotification = viewModel::replyToMirroredNotification,
                                        onTriggerNotificationAction = viewModel::triggerMirroredNotificationAction,
                                        onAddGeofenceZone = viewModel::addGeofenceZoneAtCurrentLocation,
                                        onToggleGeofenceZone = viewModel::toggleGeofenceZone,
                                        onDeleteGeofenceZone = viewModel::deleteGeofenceZone,
                                        onRefreshUptimeDigest = viewModel::refreshUptimeDigest,
                                        cloudUser = cloudUser,
                                        audioLoopConfig = snapshot.audioLoopConfig,
                                        audioLoopRuntime = audioLoopRuntime,
                                        audioLoopClips = cloudAudioLoopClips,
                                        onCloudSignIn = { viewModel.signInCloud(context) },
                                        onUpdateAudioLoopConfig = viewModel::updateAudioLoopConfig,
                                        onToggleAudioLoop = viewModel::toggleCloudAudioLoop,
                                        onPlayAudioLoopClip = viewModel::playCloudAudioClip,
                                        onSaveAudioLoopClip = viewModel::saveCloudAudioClip,
                                        onShareAudioLoopClip = viewModel::shareCloudAudioClip,
                                        onDeleteAudioLoopClip = viewModel::deleteCloudAudioClip,
                                        onPurgeExpiredAudioLoop = viewModel::purgeExpiredCloudAudioClips,
                                        onDeleteAllAudioLoop = viewModel::deleteAllCloudAudioClips
                                    )
                                } else {
                                    TargetDashboardScreen(
                                        identity = snapshot.targetIdentity,
                                        automationRules = snapshot.targetAutomationRules,
                                        intruderWatch = snapshot.intruderWatch,
                                        serviceRuntime = targetServiceRuntime,
                                        onForceReconnect = viewModel::forceReconnect,
                                        onUpdateTargetIdentity = viewModel::updateTargetIdentity,
                                        onRegenerateIdentity = viewModel::regenerateTargetIdentity,
                                        onToggleNotifOtpOnly = viewModel::setTargetNotifOtpOnly,
                                        onUpdateAutomationRules = viewModel::updateTargetAutomationRules,
                                        onToggleIntruderWatch = viewModel::toggleTargetIntruderWatchLocal,
                                        onSendTargetNoteDrop = viewModel::sendTargetNoteDrop,
                                        onSendTargetFileDrop = viewModel::sendTargetFileDrop,
                                        onOpenTermuxGuide = { showTermuxDialog = true },
                                        smartRules = snapshot.smartRules,
                                        onSaveSmartRule = viewModel::saveSmartRule,
                                        onToggleSmartRule = viewModel::toggleSmartRule,
                                        onDeleteSmartRule = viewModel::deleteSmartRule,
                                        onApplySmartRulesLocally = viewModel::syncSmartRulesToTarget,
                                        customBrokerUrl = snapshot.customBrokerUrl,
                                        pendingScreenCastQuality = pendingScreenCastQuality,
                                        onConsumeScreenCastRequest = onConsumeScreenCastRequest,
                                        guestAccess = snapshot.guestAccess,
                                        sharedFolderUri = snapshot.targetSharedFolderUri,
                                        locationTrailMinutes = snapshot.locationTrailMinutes,
                                        onUpdateGuestAccess = viewModel::updateGuestAccessConfig,
                                        onSetSharedFolderUri = viewModel::setTargetSharedFolderUri,
                                        onSetLocationTrailMinutes = viewModel::setTargetLocationTrailMinutes,
                                        onCopyTextMessage = { msg ->
                                            scope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    )
                                }
                            }
                            PulseTab.TIMELINE -> {
                                TimelineSettingsScreen(
                                    snapshot = snapshot,
                                    mqttStatus = activeMqttStatus,
                                    events = activeEvents,
                                    onToggleAutoReconnect = viewModel::setAutoReconnect,
                                    onForceReconnect = viewModel::forceReconnect,
                                    onUpdateCustomBrokerUrl = viewModel::updateCustomBrokerUrl,
                                    onUpdateControllerSecurity = viewModel::updateControllerSecurity,
                                    onSetControllerPasscode = viewModel::setControllerPasscode,
                                    onClearControllerPasscode = viewModel::clearControllerPasscode,
                                    onRotateTargetPin = viewModel::rotateTargetSecretPin,
                                    onOpenEncryptedBackup = { showBackupDialog = true },
                                    onOpenTermuxGuide = { showTermuxDialog = true },
                                    onResetOrUnpair = viewModel::resetAllPairings,
                                    cloudUser = cloudUser,
                                    cloudVaultMeta = cloudVaultMeta,
                                    cloudBusy = cloudBusy,
                                    onCloudSignIn = { viewModel.signInCloud(context) },
                                    onCloudSignOut = { viewModel.signOutCloud(context) },
                                    onUploadCloudVault = viewModel::uploadCloudVault,
                                    onRestoreCloudVault = viewModel::restoreCloudVault,
                                    onDeleteCloudVault = viewModel::deleteCloudVault,
                                    onUpdateBrokerConfig = viewModel::updateBrokerConfig,
                                    onExportAuditReport = viewModel::exportAuditReport,
                                    onExportIncidentZip = { viewModel.exportIncidentReportZip(null) },
                                    diagnosticChecks = controllerLive.diagnosticChecks,
                                    onRunDiagnostics = viewModel::runDiagnostics,
                                    onUpdateRetentionConfig = viewModel::updateRetentionConfig,
                                    onRunRetentionCleanupNow = viewModel::runRetentionCleanupNow,
                                    onUpdateAlertPreferences = viewModel::updateAlertPreferences,
                                    audioLoopRuntime = audioLoopRuntime,
                                    audioLoopClips = cloudAudioLoopClips,
                                    onUpdateAudioLoopConfig = viewModel::updateAudioLoopConfig,
                                    onToggleAudioLoop = viewModel::toggleCloudAudioLoop,
                                    onPlayAudioLoopClip = viewModel::playCloudAudioClip,
                                    onSaveAudioLoopClip = viewModel::saveCloudAudioClip,
                                    onShareAudioLoopClip = viewModel::shareCloudAudioClip,
                                    onDeleteAudioLoopClip = viewModel::deleteCloudAudioClip,
                                    onPurgeExpiredAudioLoop = viewModel::purgeExpiredCloudAudioClips,
                                    onDeleteAllAudioLoop = viewModel::deleteAllCloudAudioClips
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSavedDevicesDialog) {
        SavedDevicesManagerDialog(
            savedTargets = snapshot.savedTargets,
            activeTargetId = snapshot.activeTargetId,
            onSelectTarget = viewModel::selectSavedTarget,
            onRemoveTarget = viewModel::removeSavedTarget,
            onPairSecondPhone = viewModel::switchToPairNewScreen,
            onSwitchToTargetMode = viewModel::activateTargetMode,
            onOpenEncryptedBackup = { showBackupDialog = true },
            onOpenTermuxGuide = { showTermuxDialog = true },
            onResetAll = viewModel::resetAllPairings,
            onDismiss = { showSavedDevicesDialog = false }
        )
    }

    if (showBackupDialog) {
        EncryptedBackupDialog(
            onExportBackup = viewModel::exportEncryptedBackup,
            onImportBackup = viewModel::importEncryptedBackup,
            onDismiss = { showBackupDialog = false }
        )
    }

    if (showTermuxDialog) {
        TermuxSetupDialog(
            deviceId = snapshot.targetIdentity.deviceId,
            secretPin = snapshot.targetIdentity.secretPin,
            displayName = snapshot.targetIdentity.displayName,
            brokerUrl = snapshot.effectiveBrokerUrl,
            onCopied = { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            },
            onDismiss = { showTermuxDialog = false }
        )
    }
}

@Composable
private fun ControllerLockOverlay(
    hasCustomPasscode: Boolean,
    canUseDeviceLock: Boolean,
    autoPromptBiometric: Boolean = true,
    onTriggerBiometric: ((String) -> Unit) -> Unit,
    onVerifyPasscode: (String) -> Boolean,
    onFallbackSkipIfNoLock: () -> Unit
) {
    var pinDraft by remember { mutableStateOf("") }
    var authError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(canUseDeviceLock, autoPromptBiometric) {
        if (canUseDeviceLock && autoPromptBiometric) {
            onTriggerBiometric { err -> authError = err }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            modifier = Modifier.widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(42.dp)
                )
                Text("Controller Locked", style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = "Verify biometric, device lock, or App Lock PIN to access paired targets.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (canUseDeviceLock) {
                    Button(
                        onClick = { onTriggerBiometric { err -> authError = err } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_biometric_unlock")
                    ) {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Unlock with Biometric")
                    }
                }

                if (hasCustomPasscode) {
                    OutlinedTextField(
                        value = pinDraft,
                        onValueChange = {
                            pinDraft = it.take(16)
                            authError = null
                        },
                        label = { Text("App Lock PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_unlock_passcode")
                    )
                    OutlinedButton(
                        onClick = {
                            if (!onVerifyPasscode(pinDraft)) {
                                authError = "Incorrect App Lock PIN"
                            }
                        },
                        enabled = pinDraft.length >= 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_unlock_passcode")
                    ) {
                        Text("Unlock with PIN")
                    }
                }

                if (!canUseDeviceLock && !hasCustomPasscode) {
                    Text(
                        text = "No device screen lock or App PIN is configured.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onFallbackSkipIfNoLock,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Continue to Dashboard")
                    }
                }

                authError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonAlert
                    )
                }
            }
        }
    }
}

@Composable
private fun PipLiveFeedOverlay(
    liveState: ControllerLiveState,
    preferredKind: PipFeedKind
) {
    val screenFrame = liveState.latestScreenFrame
    val camFrame = liveState.latestStreamFrame
    val useScreen = (preferredKind == PipFeedKind.SCREEN && screenFrame != null) || camFrame == null
    val bytes = if (useScreen) screenFrame?.jpegBytes else camFrame.jpegBytes
    val bitmap = remember(useScreen, screenFrame?.seq, camFrame?.seq) {
        bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = if (useScreen) "PiP remote display stream" else "PiP live camera stream",
                contentScale = if (useScreen) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = if (useScreen) "Waiting for Display Mirror..." else "Waiting for Camera Feed...",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White
            )
        }
        Text(
            text = if (useScreen) "DISPLAY LIVE" else "CAM LIVE",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .background(CrimsonAlert.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

