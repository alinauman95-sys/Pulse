package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.IncidentClip
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import kotlinx.coroutines.delay

@Composable
fun IncidentClipGalleryCard(
    clips: List<IncidentClip>,
    onDeleteClip: (String) -> Unit,
    onSaveFrame: (jpegBytes: ByteArray, label: String) -> Unit = { _, _ -> },
    onExportZip: ((IncidentClip) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var selectedClipId by remember(clips) {
        mutableStateOf(clips.firstOrNull()?.clipId ?: "")
    }
    val activeClip = remember(clips, selectedClipId) {
        clips.firstOrNull { it.clipId == selectedClipId } ?: clips.firstOrNull()
    }
    var frameIdx by remember(activeClip?.clipId) { mutableIntStateOf(0) }
    var isPlaying by remember(activeClip?.clipId) { mutableStateOf(false) }

    val frameCount = activeClip?.frames?.size ?: 0
    val safeIndex = if (frameCount > 0) frameIdx.coerceIn(0, frameCount - 1) else 0

    LaunchedEffect(isPlaying, activeClip?.clipId, frameCount) {
        if (isPlaying && frameCount > 1) {
            while (true) {
                delay(650L)
                frameIdx = (frameIdx + 1) % frameCount
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = modifier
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
                        imageVector = Icons.Rounded.BurstMode,
                        contentDescription = null,
                        tint = AmberReconnect
                    )
                    Text("Incident Clip Gallery", style = MaterialTheme.typography.titleLarge)
                }
                if (clips.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${clips.size} clip${if (clips.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (activeClip == null) {
                Text(
                    text = "No burst clips yet. Motion Guard or Anti-Theft Intruder triggers automatically stream 4-frame incident clips here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                clips.forEachIndexed { idx, clip ->
                    val selected = clip.clipId == activeClip.clipId
                    FilterChip(
                        selected = selected,
                        onClick = {
                            selectedClipId = clip.clipId
                            frameIdx = 0
                            isPlaying = false
                        },
                        label = {
                            Text(
                                text = "${clip.source} • ${clip.frames.size}/${clip.expectedFrames}f",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clip_pill_$idx")
                    )
                }
            }

            val currentFrame = activeClip.frames.getOrNull(safeIndex)
            val bitmap = remember(currentFrame?.frameIndex, currentFrame?.capturedAtMs, activeClip.clipId) {
                currentFrame?.jpegBytes?.let { bytes ->
                    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Incident clip frame ${safeIndex + 1} of $frameCount",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = "Decoding burst frame...",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = CrimsonAlert.copy(alpha = 0.88f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "${activeClip.source} • ${activeClip.lens.label}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "Frame ${safeIndex + 1}/$frameCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = "${activeClip.reason} • ${formatTimestampShort(currentFrame?.capturedAtMs ?: activeClip.capturedAtMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (frameCount > 1) {
                Slider(
                    value = safeIndex.toFloat(),
                    onValueChange = {
                        isPlaying = false
                        frameIdx = it.toInt().coerceIn(0, frameCount - 1)
                    },
                    valueRange = 0f..(frameCount - 1).toFloat(),
                    steps = (frameCount - 2).coerceAtLeast(0),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("clip_frame_slider")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        isPlaying = false
                        if (frameCount > 0) {
                            frameIdx = (safeIndex - 1 + frameCount) % frameCount
                        }
                    },
                    enabled = frameCount > 1,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("clip_prev_button")
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous clip frame")
                }

                FilledTonalIconButton(
                    onClick = { isPlaying = !isPlaying },
                    enabled = frameCount > 1,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("clip_play_toggle")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause burst playback" else "Play burst clip"
                    )
                }

                IconButton(
                    onClick = {
                        isPlaying = false
                        if (frameCount > 0) {
                            frameIdx = (safeIndex + 1) % frameCount
                        }
                    },
                    enabled = frameCount > 1,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("clip_next_button")
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next clip frame")
                }

                Spacer(modifier = Modifier.weight(1f))

                if (currentFrame != null) {
                    FilledTonalButton(
                        onClick = {
                            onSaveFrame(currentFrame.jpegBytes, "${activeClip.source}_f${safeIndex + 1}")
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clip_save_frame_button")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Save", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (onExportZip != null) {
                    IconButton(
                        onClick = { onExportZip(activeClip) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("clip_export_zip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Archive,
                            contentDescription = "Export incident report ZIP"
                        )
                    }
                }

                IconButton(
                    onClick = {
                        isPlaying = false
                        onDeleteClip(activeClip.clipId)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("clip_delete_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete clip",
                        tint = CrimsonAlert
                    )
                }
            }
        }
    }
}
