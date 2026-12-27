package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal
import java.util.Locale

@Composable
fun FullScreenMediaViewer(
    title: String,
    bitmap: Bitmap?,
    isCameraMode: Boolean,
    muted: Boolean = false,
    torchOn: Boolean = false,
    isRecording: Boolean = false,
    recordingSec: Int = 0,
    onDismiss: () -> Unit,
    onSwitchLens: (() -> Unit)? = null,
    onToggleTorch: (() -> Unit)? = null,
    onToggleMute: (() -> Unit)? = null,
    onSnap: (() -> Unit)? = null,
    onToggleRecord: (() -> Unit)? = null,
    onStopStream: (() -> Unit)? = null
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .safeDrawingPadding()
                .pointerInput(isCameraMode) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else if (isCameraMode && onSwitchLens != null) {
                                onSwitchLens()
                            } else {
                                scale = 2.2f
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale <= 1.01f) {
                            Offset.Zero
                        } else {
                            Offset(
                                x = (offset.x + pan.x).coerceIn(-600f, 600f),
                                y = (offset.y + pan.y).coerceIn(-600f, 600f)
                            )
                        }
                    }
                }
                .testTag("fullscreen_media_viewer")
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            } else {
                Text(
                    text = "Waiting for live frame...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            // Top overlay bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "$title • ${String.format(Locale.US, "%.1fx", scale)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                        .testTag("btn_fullscreen_close")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Exit full-screen view",
                        tint = Color.White
                    )
                }
            }

            // Bottom overlay controls bar
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = Color.Black.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp, start = 12.dp, end = 12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isCameraMode && onSwitchLens != null) {
                        IconButton(
                            onClick = onSwitchLens,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_fs_switch_lens")
                        ) {
                            Icon(Icons.Rounded.FlipCameraAndroid, contentDescription = "Switch camera lens", tint = Color.White)
                        }
                    }
                    if (isCameraMode && onToggleTorch != null) {
                        IconButton(
                            onClick = onToggleTorch,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_fs_torch")
                        ) {
                            Icon(
                                imageVector = if (torchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                                contentDescription = "Toggle flashlight",
                                tint = if (torchOn) AmberReconnect else Color.White
                            )
                        }
                    }
                    if (isCameraMode && onToggleMute != null) {
                        IconButton(
                            onClick = onToggleMute,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_fs_mute")
                        ) {
                            Icon(
                                imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (muted) "Unmute stream audio" else "Mute stream audio",
                                tint = if (muted) AmberReconnect else EmeraldSignal
                            )
                        }
                    }
                    if (isCameraMode && onSnap != null) {
                        IconButton(
                            onClick = onSnap,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_fs_snap")
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = "Take snapshot", tint = Color.White)
                        }
                    }
                    if (isCameraMode && onToggleRecord != null) {
                        IconButton(
                            onClick = onToggleRecord,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_fs_record")
                        ) {
                            Icon(
                                imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                                contentDescription = if (isRecording) "Stop audio recording (${recordingSec}s)" else "Record audio clip",
                                tint = if (isRecording) CrimsonAlert else Color.White
                            )
                        }
                    }
                    if (onStopStream != null) {
                        IconButton(
                            onClick = {
                                onStopStream()
                                onDismiss()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_fs_stop")
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop live stream", tint = CrimsonAlert)
                        }
                    }
                }
            }
        }
    }
}
