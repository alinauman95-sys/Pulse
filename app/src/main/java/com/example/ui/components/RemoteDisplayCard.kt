package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.model.RemoteAction
import com.example.model.RemoteKeyboardKey
import com.example.model.StreamVideoState
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.TerminalSurfaceDark
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal
import com.example.viewmodel.ControllerLiveState
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteDisplayCard(
    liveState: ControllerLiveState,
    onStartMirror: () -> Unit,
    onStopMirror: () -> Unit,
    onToggleQuality: () -> Unit,
    onSendTouch: (nx: Float, ny: Float, longPress: Boolean) -> Unit,
    onSendSwipe: (nx1: Float, ny1: Float, nx2: Float, ny2: Float, durationMs: Long) -> Unit,
    onSendNavCommand: (RemoteAction, String?) -> Unit,
    onTypeText: (text: String, append: Boolean) -> Unit = { _, _ -> },
    onSendKey: (RemoteKeyboardKey) -> Unit = {},
    onEnterPip: (() -> Unit)? = null
) {
    val status = liveState.screenStatus
    val isLive = status.videoState == StreamVideoState.STREAMING || status.videoState == StreamVideoState.STARTING
    val frame = liveState.latestScreenFrame
    val bitmap = remember(frame?.seq, frame?.capturedAtMs) {
        frame?.jpegBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }
    var touchControlEnabled by remember { mutableStateOf(false) }
    var showFullScreen by remember { mutableStateOf(false) }
    var lastTapMarker by remember { mutableStateOf<Offset?>(null) }
    var keyboardDraft by remember { mutableStateOf("") }

    LaunchedEffect(lastTapMarker) {
        if (lastTapMarker != null) {
            delay(550L)
            lastTapMarker = null
        }
    }

    val borderColor = when {
        status.videoState == StreamVideoState.STREAMING -> EmeraldSignal.copy(alpha = 0.72f)
        status.needsConsent || status.videoState == StreamVideoState.STARTING -> AmberReconnect.copy(alpha = 0.75f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(if (isLive) 1.5.dp else 1.dp, borderColor)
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
                        imageVector = if (isLive) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                        contentDescription = null,
                        tint = if (isLive) EmeraldSignal else MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text("Remote Display & Touch", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = status.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.needsConsent) AmberReconnect else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = (if (status.videoState == StreamVideoState.STREAMING) EmeraldSignal
                    else if (status.needsConsent) AmberReconnect
                    else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.16f)
                ) {
                    Text(
                        text = when {
                            status.videoState == StreamVideoState.STREAMING -> "LIVE • ${liveState.screenFps} FPS"
                            status.needsConsent -> "CONSENT"
                            status.videoState == StreamVideoState.STARTING -> "WAIT"
                            else -> "STANDBY"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            status.videoState == StreamVideoState.STREAMING -> EmeraldSignal
                            status.needsConsent -> AmberReconnect
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = if (isLive) onStopMirror else onStartMirror,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLive) CrimsonAlert else MaterialTheme.colorScheme.primary,
                        contentColor = if (isLive) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_screen_mirror")
                ) {
                    Icon(
                        imageVector = if (isLive) Icons.Rounded.Stop else Icons.Rounded.Cast,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(if (isLive) "Stop Mirror" else "View Screen")
                }

                OutlinedButton(
                    onClick = onToggleQuality,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_screen_quality")
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(liveState.selectedScreenQuality.label, style = MaterialTheme.typography.labelSmall)
                }

                FilledTonalButton(
                    onClick = { touchControlEnabled = !touchControlEnabled },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (touchControlEnabled) {
                            EmeraldSignal.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (touchControlEnabled) {
                            EmeraldSignal
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_screen_touch")
                ) {
                    Icon(Icons.Rounded.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        if (touchControlEnabled) "Touch Control: ON" else "Touch Control: Off",
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                if (isLive && onEnterPip != null) {
                    OutlinedButton(
                        onClick = onEnterPip,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_screen_pip")
                    ) {
                        Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("PiP", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (isLive && bitmap != null) {
                    IconButton(
                        onClick = { showFullScreen = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_screen_fullscreen")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "Open screen mirror full screen"
                        )
                    }
                }
            }

            if (touchControlEnabled && !liveState.telemetry.accessibilityEnabled) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AmberReconnect.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, AmberReconnect.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Accessibility is OFF on Target phone — enable PulseLink Accessibility on Target to execute remote taps and swipes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberReconnect,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (bitmap != null || isLive) {
                val frameAspect = if (frame != null && frame.width > 0 && frame.height > 0) {
                    (frame.width.toFloat() / frame.height.toFloat()).coerceIn(0.42f, 2.2f)
                } else {
                    0.5f
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(TerminalSurfaceDark)
                        .padding(6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (bitmap != null) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth(if (frameAspect < 0.85f) 0.72f else 1f)
                                .aspectRatio(frameAspect)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black)
                                .pointerInput(touchControlEnabled) {
                                    if (!touchControlEnabled) return@pointerInput
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val startPos = down.position
                                        val startTime = System.currentTimeMillis()
                                        var lastPos = startPos
                                        var maxDist = 0f
                                        down.consume()

                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                                ?: event.changes.firstOrNull()
                                                ?: break
                                            lastPos = change.position
                                            val d = hypot(
                                                (lastPos.x - startPos.x).toDouble(),
                                                (lastPos.y - startPos.y).toDouble()
                                            ).toFloat()
                                            if (d > maxDist) maxDist = d
                                            change.consume()
                                            if (!change.pressed) break
                                        }

                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        val nx1 = (startPos.x / w).coerceIn(0.01f, 0.99f)
                                        val ny1 = (startPos.y / h).coerceIn(0.01f, 0.99f)
                                        val nx2 = (lastPos.x / w).coerceIn(0.01f, 0.99f)
                                        val ny2 = (lastPos.y / h).coerceIn(0.01f, 0.99f)
                                        val elapsed = System.currentTimeMillis() - startTime

                                        lastTapMarker = Offset(nx2, ny2)
                                        if (maxDist < 18f) {
                                            onSendTouch(nx1, ny1, elapsed >= 480L)
                                        } else {
                                            onSendSwipe(nx1, ny1, nx2, ny2, elapsed.coerceIn(140L, 900L))
                                        }
                                    }
                                }
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "Live mirrored Target phone display",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            lastTapMarker?.let { marker ->
                                val pxX = (marker.x * constraints.maxWidth).roundToInt()
                                val pxY = (marker.y * constraints.maxHeight).roundToInt()
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(pxX - 18, pxY - 18) }
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(EmeraldSignal.copy(alpha = 0.45f))
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CastConnected,
                                contentDescription = null,
                                tint = AmberReconnect,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = if (status.needsConsent) {
                                    "Tap 'Allow Screen Share' notification (or 'Share Display Now') on your Target phone."
                                } else {
                                    "Waiting for first display frame from Target..."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            if (touchControlEnabled) {
                Text(
                    text = "Touch Mode ON: Tap, hold (0.5s) to long-press, or drag across the mirrored screen to swipe.",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldSignal
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { onSendNavCommand(RemoteAction.NAV_BACK, null) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Back", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onSendNavCommand(RemoteAction.NAV_HOME, null) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Home", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onSendNavCommand(RemoteAction.NAV_RECENTS, null) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.ViewCarousel, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Recents", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onSendNavCommand(RemoteAction.NAV_NOTIFICATIONS, null) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Shade", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onSendSwipe(0.5f, 0.72f, 0.5f, 0.28f, 280L) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Scroll Down", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onSendSwipe(0.5f, 0.28f, 0.5f, 0.72f, 280L) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Scroll Up", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onSendNavCommand(RemoteAction.WAKE_SCREEN, null) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Wake", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onSendNavCommand(RemoteAction.NAV_LOCK, null) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Lock", style = MaterialTheme.typography.labelSmall)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Keyboard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Remote Keyboard", style = MaterialTheme.typography.titleMedium)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = keyboardDraft,
                    onValueChange = { keyboardDraft = it.take(500) },
                    label = { Text("Type text into Target input field") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("input_remote_keyboard_text")
                )
                FilledTonalButton(
                    onClick = {
                        if (keyboardDraft.isNotEmpty()) {
                            onTypeText(keyboardDraft, false)
                            keyboardDraft = ""
                        }
                    },
                    enabled = keyboardDraft.isNotEmpty(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_remote_type_send")
                ) {
                    Text("Type")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                RemoteKeyboardKey.entries.forEach { key ->
                    OutlinedButton(
                        onClick = { onSendKey(key) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_remote_key_${key.name.lowercase()}")
                    ) {
                        Text(key.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }

    if (showFullScreen) {
        FullScreenMediaViewer(
            title = "Remote Display • ${liveState.selectedScreenQuality.label}",
            bitmap = bitmap,
            isCameraMode = false,
            onDismiss = { showFullScreen = false },
            onStopStream = if (isLive) onStopMirror else null
        )
    }
}
