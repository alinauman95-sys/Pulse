package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.AudioLoopClipDocument
import com.example.data.CloudUserProfile
import com.example.model.AudioLoopConfig
import com.example.model.AudioLoopSource
import com.example.mqtt.AudioLoopClipFilter
import com.example.mqtt.AudioLoopRetentionPolicy
import com.example.system.AudioLoopRuntimeState
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioLoopSyncCard(
    cloudUser: CloudUserProfile?,
    config: AudioLoopConfig,
    runtime: AudioLoopRuntimeState,
    clips: List<AudioLoopClipDocument>,
    onSignIn: () -> Unit,
    onUpdateConfig: (AudioLoopConfig) -> Unit,
    onToggleRecording: () -> Unit,
    onPlayClip: (AudioLoopClipDocument) -> Unit,
    onSaveClip: (AudioLoopClipDocument) -> Unit,
    onShareClip: (AudioLoopClipDocument) -> Unit = {},
    onDeleteClip: (String) -> Unit,
    onPurgeExpired: () -> Unit,
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showClearConfirm by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf("ALL") }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleRecording()
        }
    }

    val totalBytes = remember(clips) { clips.sumOf { it.byteSize.coerceAtLeast(0L) } }
    val totalDurationSec = remember(clips) { clips.sumOf { it.durationSec.coerceAtLeast(0L) } }
    val storageSummary = remember(totalBytes, totalDurationSec, clips.size) {
        AudioLoopClipFilter.formatStorageSummary(totalBytes, totalDurationSec, clips.size)
    }
    val filteredClips = remember(clips, sourceFilter, searchQuery) {
        val matchingIds = AudioLoopClipFilter.filter(
            clips = clips.map {
                AudioLoopClipFilter.FilterableClip(
                    id = it.id,
                    deviceLabel = it.deviceLabel,
                    source = it.source,
                    durationSec = it.durationSec,
                    byteSize = it.byteSize
                )
            },
            sourceFilter = sourceFilter,
            query = searchQuery
        ).mapTo(HashSet()) { it.id }
        clips.filter { it.id in matchingIds }
    }

    val active = runtime.active
    val accent = if (active) CrimsonAlert else ElectricCyan

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) CrimsonAlert.copy(alpha = 0.7f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = modifier.fillMaxWidth()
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
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = accent
                    )
                    Column {
                        Text("Cloud Audio Loop Sync", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Rolling clips synced to your Google/Gmail account with auto-delete.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = accent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (active) "REC ${runtime.elapsedSec}/${runtime.segmentSec}s" else "IDLE",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            if (cloudUser == null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmberReconnect.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, AmberReconnect.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Sign in with your Gmail / Google account to enable private rolling audio cloud sync.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Button(
                            onClick = onSignIn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("btn_audio_loop_signin")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Sign in with Google")
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldSignal.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Synced to ${cloudUser.email}",
                            style = MaterialTheme.typography.labelMedium,
                            color = EmeraldSignal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = storageSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldSignal.copy(alpha = 0.9f),
                            modifier = Modifier.testTag("audio_loop_storage_summary")
                        )
                    }
                }

                // Retention loop chips (24h / 7d)
                Text(
                    text = "Auto-Delete Loop Window",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf(24 to "24 Hours Loop", 168 to "7 Days Loop").forEach { (hours, label) ->
                        val selected = config.retentionHours == hours
                        OutlinedButton(
                            onClick = { onUpdateConfig(config.copy(retentionHours = hours)) },
                            colors = if (selected) {
                                ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    contentColor = MaterialTheme.colorScheme.primary
                                )
                            } else ButtonDefaults.outlinedButtonColors(),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("btn_loop_retention_$hours")
                        ) {
                            Icon(Icons.Rounded.AutoDelete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                // Segment length & capture source chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf(30 to "30s Clips", 60 to "60s Clips").forEach { (sec, label) ->
                        val selected = config.segmentSeconds == sec
                        OutlinedButton(
                            onClick = { onUpdateConfig(config.copy(segmentSeconds = sec)) },
                            enabled = !active,
                            colors = if (selected) {
                                ButtonDefaults.outlinedButtonColors(
                                    containerColor = ElectricCyan.copy(alpha = 0.16f),
                                    contentColor = ElectricCyan
                                )
                            } else ButtonDefaults.outlinedButtonColors(),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("btn_loop_segment_$sec")
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    AudioLoopSource.entries.forEach { src ->
                        val selected = config.source == src
                        OutlinedButton(
                            onClick = { onUpdateConfig(config.copy(source = src)) },
                            enabled = !active,
                            colors = if (selected) {
                                ButtonDefaults.outlinedButtonColors(
                                    containerColor = AmberReconnect.copy(alpha = 0.16f),
                                    contentColor = AmberReconnect
                                )
                            } else ButtonDefaults.outlinedButtonColors(),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("btn_loop_source_${src.name.lowercase()}")
                        ) {
                            Text(src.label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                // v2.4 smart sync controls (client-side, zero Target re-pairing required)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilterChip(
                        selected = config.wifiOnly,
                        onClick = { onUpdateConfig(config.copy(wifiOnly = !config.wifiOnly)) },
                        label = { Text("Wi-Fi Only", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("chip_loop_wifi_only")
                    )
                    FilterChip(
                        selected = config.skipSilence,
                        onClick = { onUpdateConfig(config.copy(skipSilence = !config.skipSilence)) },
                        label = { Text("Skip Silence", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Hearing, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("chip_loop_skip_silence")
                    )
                    FilterChip(
                        selected = config.autoStartWithStream,
                        onClick = { onUpdateConfig(config.copy(autoStartWithStream = !config.autoStartWithStream)) },
                        label = { Text("Auto w/ Stream", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("chip_loop_auto_stream")
                    )
                }

                Button(
                    onClick = {
                        if (!active && config.source == AudioLoopSource.MIC_LOOP) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                return@Button
                            }
                        }
                        onToggleRecording()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (active) CrimsonAlert else MaterialTheme.colorScheme.primary,
                        contentColor = if (active) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_audio_loop")
                ) {
                    Icon(
                        imageVector = if (active) Icons.Rounded.Stop else Icons.Rounded.CloudUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        if (active) "Stop & Sync Final Clip"
                        else "Start ${if (config.retentionHours >= 168) "7-Day" else "24h"} Audio Loop Sync"
                    )
                }

                val statsParts = buildList {
                    if (runtime.uploadedCount > 0) add("Synced: ${runtime.uploadedCount}")
                    if (runtime.purgedCount > 0) add("Auto-deleted: ${runtime.purgedCount}")
                    if (runtime.skippedSilentCount > 0) add("Silence skipped: ${runtime.skippedSilentCount}")
                }
                Text(
                    text = runtime.statusMessage +
                        if (statsParts.isNotEmpty()) " • ${statsParts.joinToString(", ")}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onPurgeExpired,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("btn_purge_audio_loop")
                    ) {
                        Icon(Icons.Rounded.AutoDelete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Purge Expired", style = MaterialTheme.typography.labelSmall)
                    }
                    if (clips.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showClearConfirm = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonAlert),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("btn_clear_audio_loop")
                        ) {
                            Text("Clear All", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                if (clips.isEmpty()) {
                    Text(
                        text = "No cloud audio loop clips yet. Start recording above — older clips delete automatically after ${if (config.retentionHours >= 168) "7 days" else "24 hours"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        } else null,
                        placeholder = { Text("Search device or source...", style = MaterialTheme.typography.bodySmall) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_audio_loop_search")
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf("ALL" to "All", "LIVE_STREAM" to "Live Stream", "MIC_LOOP" to "Mic Loop").forEach { (key, label) ->
                            FilterChip(
                                selected = sourceFilter == key,
                                onClick = { sourceFilter = key },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("chip_loop_filter_${key.lowercase()}")
                            )
                        }
                    }

                    if (filteredClips.isEmpty()) {
                        Text(
                            text = "No clips match your current filter.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        filteredClips.take(15).forEach { clip ->
                            val isPlaying = runtime.playingClipId == clip.id
                            val kb = (clip.byteSize / 1024L).coerceAtLeast(1L)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                                ) {
                                    IconButton(
                                        onClick = { onPlayClip(clip) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("btn_play_loop_${clip.id}")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPlaying) "Stop playback" else "Play synced clip",
                                            tint = if (isPlaying) CrimsonAlert else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${clip.deviceLabel} • ${clip.durationSec}s (${kb} KB)",
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${if (clip.source == "MIC_LOOP") "Mic" else "Stream"} • ${
                                                formatTimestampShort(clip.recordedAtMs)
                                            } • ${
                                                AudioLoopRetentionPolicy.formatRemainingLabel(clip.expiresAtMs)
                                            }",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onShareClip(clip) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("btn_share_loop_${clip.id}")
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = "Share WAV clip")
                                    }
                                    IconButton(
                                        onClick = { onSaveClip(clip) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("btn_save_loop_${clip.id}")
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = "Save WAV to Downloads")
                                    }
                                    IconButton(
                                        onClick = { onDeleteClip(clip.id) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("btn_delete_loop_${clip.id}")
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete clip")
                                    }
                                }
                            }
                        }
                        if (filteredClips.size > 15) {
                            Text(
                                text = "Showing newest 15 of ${filteredClips.size} matching cloud clips.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Delete All Cloud Loop Clips?") },
            text = {
                Text("This permanently removes all ${clips.size} synced audio loop recordings from your Google account.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onDeleteAll()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Delete All")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
