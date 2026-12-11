package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.PairingStore
import com.example.model.DeviceRole
import com.example.system.TargetDeviceInspector
import com.example.ui.components.SavedDevicesManagerDialog
import com.example.ui.components.TermuxSetupDialog
import com.example.ui.screens.ControllerDashboardScreen
import com.example.ui.screens.RolePairingScreen
import com.example.ui.screens.TargetDashboardScreen
import com.example.ui.screens.TimelineSettingsScreen
import com.example.ui.theme.PulseLinkTheme
import com.example.viewmodel.PulseLinkViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PulseLinkTheme {
                PulseLinkApp()
            }
        }
    }
}

private enum class PulseTab {
    PRIMARY,
    TIMELINE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseLinkApp() {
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

    LaunchedEffect(viewModel) {
        viewModel.uiMessages.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    var showSavedDevicesDialog by remember { mutableStateOf(false) }
    var showTermuxDialog by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(PulseTab.PRIMARY) }

    val isSetupNeeded = snapshot.role == DeviceRole.UNSET ||
        (snapshot.role == DeviceRole.CONTROLLER && snapshot.activeTarget == null)

    if (isSetupNeeded) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text(stringResource(R.string.app_name)) },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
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

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 700.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = when (selectedTab) {
                                    PulseTab.PRIMARY -> if (snapshot.role == DeviceRole.CONTROLLER) {
                                        "Control Dashboard"
                                    } else {
                                        "Target Listener"
                                    }
                                    PulseTab.TIMELINE -> "MQTT & Recovery"
                                }
                            )
                        },
                        actions = {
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
                                Text("Devices / Unpair", style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        )
                    )
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            windowInsets = WindowInsets.navigationBars,
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            NavigationBarItem(
                                selected = selectedTab == PulseTab.PRIMARY,
                                onClick = { selectedTab = PulseTab.PRIMARY },
                                icon = { Icon(primaryTabIcon, contentDescription = primaryTabTitle) },
                                label = { Text(primaryTabTitle) },
                                modifier = Modifier.testTag("nav_primary_tab")
                            )
                            NavigationBarItem(
                                selected = selectedTab == PulseTab.TIMELINE,
                                onClick = { selectedTab = PulseTab.TIMELINE },
                                icon = { Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.nav_timeline)) },
                                label = { Text(stringResource(R.string.nav_timeline)) },
                                modifier = Modifier.testTag("nav_timeline_tab")
                            )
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
                                        onSendCommand = viewModel::sendRemoteCommand,
                                        onStartLiveStream = viewModel::startLiveStream,
                                        onStopLiveStream = viewModel::stopLiveStream,
                                        onToggleStreamLens = viewModel::toggleStreamLens,
                                        onToggleStreamMute = viewModel::toggleStreamMute,
                                        onToggleStreamQuality = viewModel::toggleStreamQuality,
                                        onToggleIntercom = viewModel::toggleIntercom,
                                        onCycleAutoStop = viewModel::cycleAutoStopOption,
                                        onCycleStreamZoom = viewModel::cycleStreamZoom,
                                        onToggleGuard = viewModel::toggleGuardMode,
                                        onSelectGuardLens = viewModel::selectGuardLens,
                                        onSelectGuardSensitivity = viewModel::selectGuardSensitivity,
                                        onToggleGuardSiren = viewModel::toggleGuardSiren,
                                        onDismissNotification = viewModel::dismissMirroredNotification,
                                        onClearNotifications = viewModel::clearMirroredNotifications,
                                        onRunMacro = viewModel::runMacro,
                                        onSaveCustomMacro = viewModel::saveCustomMacro,
                                        onDeleteCustomMacro = viewModel::deleteCustomMacro,
                                        onRunCustomMacro = viewModel::runCustomMacro,
                                        onForceReconnect = viewModel::forceReconnect
                                    )
                                } else {
                                    TargetDashboardScreen(
                                        identity = snapshot.targetIdentity,
                                        serviceRuntime = targetServiceRuntime,
                                        onForceReconnect = viewModel::forceReconnect,
                                        onUpdateTargetIdentity = viewModel::updateTargetIdentity,
                                        onRegenerateIdentity = viewModel::regenerateTargetIdentity,
                                        onToggleNotifOtpOnly = viewModel::setTargetNotifOtpOnly,
                                        onOpenTermuxGuide = { showTermuxDialog = true }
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
                                    onOpenTermuxGuide = { showTermuxDialog = true },
                                    onResetOrUnpair = viewModel::resetAllPairings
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
            onOpenTermuxGuide = { showTermuxDialog = true },
            onResetAll = viewModel::resetAllPairings,
            onDismiss = { showSavedDevicesDialog = false }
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
