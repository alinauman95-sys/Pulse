package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SpatialAudioOff
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.CameraLensOption
import com.example.model.RemoteAction
import com.example.model.StreamAudioState
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal
import com.example.viewmodel.ControllerLiveState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveCameraStreamCard(
    liveState: ControllerLiveState,
    onStartStream: () -> Unit,
    onStopStream: () -> Unit,
    onToggleLens: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleNoiseCancellation: () -> Unit = {},
    onToggleQuality: () -> Unit,
    onToggleAdaptiveStream: () -> Unit = {},
    onToggleIntercom: () -> Unit,
    onSetIntercomHeld: (Boolean) -> Unit = {},
    onToggleRecordAudioClip: () -> Unit = {},
    onCycleAutoStop: () -> Unit,
    onCycleZoom: () -> Unit,
    onSendCommand: (RemoteAction, String?) -> Unit,
    onSavePhoto: (Context, ByteArray, String) -> Unit,
    onEnterPip: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val streamStatus = liveState.streamStatus
    val isLive = streamStatus.videoState == StreamVideoState.STREAMING ||
        streamStatus.videoState == StreamVideoState.STARTING
    var showFullScreen by remember { mutableStateOf(false) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleIntercom()
        } else {
            Toast.makeText(context, "Microphone permission is required for Intercom", Toast.LENGTH_SHORT).show()
        }
    }

    val streamBitmap = remember(liveState.latestStreamFrame?.seq, liveState.latestStreamFrame?.capturedAtMs) {
        liveState.latestStreamFrame?.jpegBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }

    val photo = liveState.capturedPhoto
    val photoBitmap = remember(photo?.commandId) {
        photo?.jpegBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }
    val activeBitmap = when {
        isLive && streamBitmap != null -> streamBitmap
        streamBitmap != null && photoBitmap == null -> streamBitmap
        else -> photoBitmap ?: streamBitmap
    }

    val videoBadgeColor = when (streamStatus.videoState) {
        StreamVideoState.STREAMING -> EmeraldSignal
        StreamVideoState.STARTING -> AmberReconnect
        StreamVideoState.ERROR -> CrimsonAlert
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val videoBadgeText = when (streamStatus.videoState) {
        StreamVideoState.STREAMING -> if (liveState.streamFps > 0) "VIDEO LIVE • ${liveState.streamFps} FPS" else "VIDEO LIVE"
        StreamVideoState.STARTING -> "CONNECTING..."
        StreamVideoState.ERROR -> "VIDEO ERROR"
        StreamVideoState.STOPPED -> "VIDEO STOPPED"
        StreamVideoState.IDLE -> "VIDEO IDLE"
    }

    val effectiveAudioLabel = when {
        liveState.streamMuted -> "AUDIO MUTED"
        !isLive && streamStatus.audioState != StreamAudioState.DENIED -> {
            if (liveState.noiseCancellationEnabled) "AUDIO READY • NC" else "AUDIO READY"
        }
        streamStatus.audioState == StreamAudioState.STREAMING -> {
            if (liveState.noiseCancellationEnabled) "AUDIO LIVE • NC" else "AUDIO LIVE"
        }
        streamStatus.audioState == StreamAudioState.DENIED -> "MIC DENIED"
        streamStatus.audioState == StreamAudioState.UNAVAILABLE -> "AUDIO UNAVAILABLE"
        streamStatus.audioState == StreamAudioState.MUTED -> "AUDIO MUTED"
        else -> "AUDIO ${streamStatus.audioState.label.uppercase()}"
    }
    val audioBadgeColor = when {
        liveState.streamMuted -> AmberReconnect
        isLive && streamStatus.audioState == StreamAudioState.STREAMING -> EmeraldSignal
        streamStatus.audioState == StreamAudioState.DENIED || streamStatus.audioState == StreamAudioState.UNAVAILABLE -> CrimsonAlert
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isLive) 1.5.dp else 1.dp,
            color = if (isLive) EmeraldSignal.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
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
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = if (isLive) EmeraldSignal else MaterialTheme.colorScheme.primary
                    )
                    Text("Live Camera & Audio", style = MaterialTheme.typography.titleLarge)
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = videoBadgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, videoBadgeColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = videoBadgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = videoBadgeColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = audioBadgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, audioBadgeColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = effectiveAudioLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = audioBadgeColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Start / Stop Live Stream Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onStartStream,
                    enabled = !isLive,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_start_live_stream")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Start Live Stream", maxLines = 1)
                }

                Button(
                    onClick = onStopStream,
                    enabled = isLive,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrimsonAlert,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_stop_live_stream")
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Stop Live Stream", maxLines = 1)
                }
            }

            // Front/Back, Mute/Unmute, Quality Toggles
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilledTonalButton(
                    onClick = onToggleLens,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_stream_lens")
                ) {
                    Icon(Icons.Rounded.FlipCameraAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        if (liveState.selectedStreamLens == CameraLensOption.FRONT) "Cam: Front" else "Cam: Back",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                FilledTonalButton(
                    onClick = onToggleMute,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (liveState.streamMuted) AmberReconnect.copy(alpha = 0.22f)
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_stream_audio")
                ) {
                    Icon(
                        imageVector = if (liveState.streamMuted) {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        if (liveState.streamMuted) "Audio Muted" else "Audio On",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                val ncOn = liveState.noiseCancellationEnabled
                FilledTonalButton(
                    onClick = onToggleNoiseCancellation,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (ncOn) EmeraldSignal.copy(alpha = 0.2f)
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_stream_nc")
                ) {
                    Icon(
                        imageVector = if (ncOn) Icons.Rounded.GraphicEq else Icons.Rounded.SpatialAudioOff,
                        contentDescription = null,
                        tint = if (ncOn) EmeraldSignal else MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        if (ncOn) "NC On" else "NC Off",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                OutlinedButton(
                    onClick = onToggleQuality,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_stream_quality")
                ) {
                    Icon(Icons.Rounded.HighQuality, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        if (liveState.selectedStreamQuality == StreamQuality.MEDIUM) "Medium Data" else "Low Data",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                FilledTonalButton(
                    onClick = onToggleAdaptiveStream,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (liveState.adaptiveStreamEnabled) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                        } else MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_stream_adaptive")
                ) {
                    Icon(Icons.Rounded.AutoMode, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        if (liveState.adaptiveStreamEnabled) "Auto FPS: On" else "Auto FPS",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                val torchOn = liveState.telemetry.torchOn
                FilledTonalButton(
                    onClick = {
                        onSendCommand(
                            if (torchOn) RemoteAction.TORCH_OFF else RemoteAction.TORCH_ON,
                            null
                        )
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (torchOn) AmberReconnect.copy(alpha = 0.25f)
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_stream_torch")
                ) {
                    Icon(
                        imageVector = if (torchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(if (torchOn) "Torch ON" else "Torch", style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = onCycleAutoStop,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_stream_timer")
                ) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(liveState.selectedAutoStopOption.label, style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = onCycleZoom,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_stream_zoom")
                ) {
                    Icon(Icons.Rounded.ZoomIn, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        String.format(java.util.Locale.US, "Zoom %.1fx", liveState.selectedStreamZoom),
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Button(
                    onClick = {
                        if (liveState.intercomActive) {
                            onToggleIntercom()
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                onToggleIntercom()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (liveState.intercomActive) CrimsonAlert else MaterialTheme.colorScheme.tertiary,
                        contentColor = if (liveState.intercomActive) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onTertiary
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_intercom")
                ) {
                    Icon(
                        imageVector = if (liveState.intercomActive) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        if (liveState.intercomActive) "Stop Intercom" else "Talk (Intercom)",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                // Hold-to-Talk Push-to-Talk (PTT)
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = if (liveState.intercomActive) CrimsonAlert.copy(alpha = 0.22f)
                    else MaterialTheme.colorScheme.tertiaryContainer,
                    border = BorderStroke(
                        1.dp,
                        if (liveState.intercomActive) CrimsonAlert.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .pointerInput(context) {
                            detectTapGestures(
                                onPress = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (!granted) {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        return@detectTapGestures
                                    }
                                    onSetIntercomHeld(true)
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        onSetIntercomHeld(false)
                                    }
                                }
                            )
                        }
                        .testTag("btn_ptt_hold")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = "Hold to talk push-to-talk",
                            tint = if (liveState.intercomActive) CrimsonAlert else MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (liveState.intercomActive) "Talking..." else "Hold to Talk",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (liveState.intercomActive) CrimsonAlert else MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }

                if (isLive) {
                    FilledTonalButton(
                        onClick = onToggleRecordAudioClip,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (liveState.isRecordingAudioClip) CrimsonAlert.copy(alpha = 0.2f)
                            else MaterialTheme.colorScheme.secondaryContainer
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_record_audio_clip")
                    ) {
                        Icon(
                            imageVector = if (liveState.isRecordingAudioClip) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                            contentDescription = null,
                            tint = if (liveState.isRecordingAudioClip) CrimsonAlert else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            if (liveState.isRecordingAudioClip) "Stop Rec (${liveState.recordingDurationSec}s)"
                            else "Rec Audio",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                if (isLive && onEnterPip != null) {
                    OutlinedButton(
                        onClick = onEnterPip,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_camera_pip")
                    ) {
                        Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("PiP", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (isLive || streamBitmap != null || photoBitmap != null) {
                    IconButton(
                        onClick = { showFullScreen = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_camera_fullscreen")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "Open camera feed full screen"
                        )
                    }
                }
            }

            // Live Audio / Intercom RMS Level Meter
            if (isLive || liveState.intercomActive) {
                val activeLevel = if (liveState.intercomActive) liveState.intercomLevel else liveState.audioLevel
                val meterLabel = if (liveState.intercomActive) "MIC TX" else "AUDIO RX"
                val meterColor = if (liveState.intercomActive) CrimsonAlert else EmeraldSignal
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = meterLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = meterColor,
                        fontWeight = FontWeight.SemiBold
                    )
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { activeLevel.coerceIn(0f, 1f) },
                        color = meterColor,
                        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f),
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .testTag("live_audio_level_meter")
                    )
                    Text(
                        text = "${(activeLevel * 100f).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (streamStatus.message.isNotBlank() && streamStatus.videoState != StreamVideoState.IDLE) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (streamStatus.videoState == StreamVideoState.ERROR) {
                        CrimsonAlert.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = streamStatus.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (streamStatus.videoState == StreamVideoState.ERROR) {
                            CrimsonAlert
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            // Live Stream Frame OR Still Photo Preview
            if (activeBitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(236.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            width = if (isLive) 1.5.dp else 1.dp,
                            color = if (isLive) EmeraldSignal.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(16.dp)
                        )
                ) {
                    Image(
                        bitmap = activeBitmap.asImageBitmap(),
                        contentDescription = if (isLive) "Live camera feed from Target device" else "Captured Target camera image",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isLive && streamBitmap != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CrimsonAlert.copy(alpha = 0.92f),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "LIVE • ${liveState.selectedStreamLens.label.uppercase()} • ${liveState.selectedStreamQuality.width}p",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        if (!liveState.streamMuted && liveState.noiseCancellationEnabled) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = EmeraldSignal.copy(alpha = 0.88f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "NC",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondary
                                    )
                                }
                            }
                        }
                    } else if (photo != null && photoBitmap != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${photo.lens} Snapshot • ${formatTimestampShort(photo.capturedAtMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            FilledTonalButton(
                                onClick = { onSavePhoto(context, photo.jpegBytes, photo.lens) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_save_photo")
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Save", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Tap Start Live Stream for continuous camera & audio, or use Back/Front Cam below for a single snapshot.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            // Single Photo Snapshot Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { onSendCommand(RemoteAction.CAMERA_SNAP, "BACK") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_snap_back")
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Back Snap")
                }
                OutlinedButton(
                    onClick = { onSendCommand(RemoteAction.CAMERA_SNAP, "FRONT") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_snap_front")
                ) {
                    Icon(Icons.Rounded.CameraFront, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Front Snap")
                }
            }
        }
    }

    if (showFullScreen) {
        val torchOn = liveState.telemetry.torchOn
        FullScreenMediaViewer(
            title = if (isLive) "Live Camera • ${liveState.selectedStreamLens.label}" else "Camera Snapshot",
            bitmap = activeBitmap,
            isCameraMode = true,
            muted = liveState.streamMuted,
            torchOn = torchOn,
            isRecording = liveState.isRecordingAudioClip,
            recordingSec = liveState.recordingDurationSec,
            onDismiss = { showFullScreen = false },
            onSwitchLens = onToggleLens,
            onToggleTorch = {
                onSendCommand(if (torchOn) RemoteAction.TORCH_OFF else RemoteAction.TORCH_ON, null)
            },
            onToggleMute = onToggleMute,
            onSnap = {
                val lensArg = if (liveState.selectedStreamLens == CameraLensOption.FRONT) "FRONT" else "BACK"
                onSendCommand(RemoteAction.CAMERA_SNAP, lensArg)
            },
            onToggleRecord = if (isLive) onToggleRecordAudioClip else null,
            onStopStream = if (isLive) onStopStream else null
        )
    }
}
