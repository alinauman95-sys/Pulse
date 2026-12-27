package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.GeofenceConfig
import com.example.model.RemoteLocationFix
import com.example.mqtt.RouteAnalytics
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LocationTrailCard(
    trail: List<RemoteLocationFix>,
    totalMeters: Double,
    onLocateNow: () -> Unit,
    onClearTrail: () -> Unit,
    geofence: GeofenceConfig? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val distanceLabel = if (totalMeters >= 1000.0) {
        String.format(Locale.US, "%.2f km", totalMeters / 1000.0)
    } else {
        "${totalMeters.roundToInt()} m"
    }
    val metrics = remember(trail) { RouteAnalytics.analyzeTrail(trail) }
    val stopsCount = remember(metrics) { metrics.count { it.isStop } }
    var selectedIdx by remember(trail.size) {
        mutableIntStateOf((trail.size - 1).coerceAtLeast(0))
    }
    val inspected = metrics.getOrNull(selectedIdx.coerceIn(0, (metrics.size - 1).coerceAtLeast(0)))

    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val outlineColor = MaterialTheme.colorScheme.outline

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.45f)),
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Route, contentDescription = null, tint = ElectricCyan)
                    Column {
                        Text("Interactive Route Map", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${trail.size} pts • $distanceLabel" +
                                if (stopsCount > 0) " • $stopsCount stop${if (stopsCount == 1) "" else "s"}" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (trail.isNotEmpty() && (zoom != 1f || pan != Offset.Zero)) {
                        IconButton(
                            onClick = {
                                zoom = 1f
                                pan = Offset.Zero
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_trail_reset_zoom")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CenterFocusStrong,
                                contentDescription = "Reset map zoom",
                                tint = ElectricCyan
                            )
                        }
                    }
                    if (trail.isNotEmpty()) {
                        IconButton(
                            onClick = onClearTrail,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_trail_clear")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "Clear location trail",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = onLocateNow,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_trail_locate")
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Locate")
                    }
                }
            }

            if (trail.isEmpty()) {
                Text(
                    text = "No route points yet. Tap Locate or enable Periodic Location Trail on the Target phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(196.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .pointerInput(Unit) {
                            detectTransformGestures { _, panChange, zoomChange, _ ->
                                val nextZoom = (zoom * zoomChange).coerceIn(1f, 4f)
                                zoom = nextZoom
                                pan = if (nextZoom <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    Offset(
                                        x = (pan.x + panChange.x).coerceIn(-360f, 360f),
                                        y = (pan.y + panChange.y).coerceIn(-240f, 240f)
                                    )
                                }
                            }
                        }
                        .testTag("interactive_route_map")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val pad = 22.dp.toPx()
                        val plotW = (size.width - pad * 2f).coerceAtLeast(1f)
                        val plotH = (size.height - pad * 2f).coerceAtLeast(1f)
                        val cx = size.width / 2f
                        val cy = size.height / 2f

                        // Coordinate grid
                        val gridColor = outlineColor.copy(alpha = 0.22f)
                        for (step in 1..4) {
                            val y = size.height * (step / 5f)
                            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                            val x = size.width * (step / 5f)
                            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        }

                        val activeFence = geofence?.takeIf {
                            it.enabled && !(it.centerLat == 0.0 && it.centerLon == 0.0)
                        }
                        val allLats = trail.map { it.latitude } + if (activeFence != null) listOf(activeFence.centerLat) else emptyList()
                        val allLons = trail.map { it.longitude } + if (activeFence != null) listOf(activeFence.centerLon) else emptyList()
                        val minLat = allLats.minOrNull() ?: 0.0
                        val maxLat = allLats.maxOrNull() ?: 0.0
                        val minLon = allLons.minOrNull() ?: 0.0
                        val maxLon = allLons.maxOrNull() ?: 0.0
                        val latSpan = (maxLat - minLat).takeIf { it > 1e-6 } ?: 0.002
                        val lonSpan = (maxLon - minLon).takeIf { it > 1e-6 } ?: 0.002

                        fun project(lat: Double, lon: Double): Offset {
                            val xNorm = if (trail.size == 1 && activeFence == null) 0.5f
                            else ((lon - minLon) / lonSpan).toFloat().coerceIn(0f, 1f)
                            val yNorm = if (trail.size == 1 && activeFence == null) 0.5f
                            else ((lat - minLat) / latSpan).toFloat().coerceIn(0f, 1f)
                            val baseX = pad + xNorm * plotW
                            val baseY = size.height - pad - yNorm * plotH
                            return Offset(
                                x = cx + (baseX - cx) * zoom + pan.x,
                                y = cy + (baseY - cy) * zoom + pan.y
                            )
                        }

                        // Geofence overlay circle
                        if (activeFence != null) {
                            val center = project(activeFence.centerLat, activeFence.centerLon)
                            val metersPerDegLat = 111_320.0
                            val edgeLat = activeFence.centerLat + (activeFence.radiusMeters / metersPerDegLat)
                            val edgePt = project(edgeLat, activeFence.centerLon)
                            val radPx = kotlin.math.abs(center.y - edgePt.y).coerceIn(14.dp.toPx(), size.width * 0.9f)
                            drawCircle(
                                color = EmeraldSignal.copy(alpha = 0.08f),
                                radius = radPx,
                                center = center
                            )
                            drawCircle(
                                color = EmeraldSignal.copy(alpha = 0.55f),
                                radius = radPx,
                                center = center,
                                style = Stroke(
                                    width = 1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                                )
                            )
                        }

                        val points = metrics.map { m -> project(m.fix.latitude, m.fix.longitude) }
                        if (points.size > 1) {
                            val path = Path().apply {
                                moveTo(points.first().x, points.first().y)
                                points.drop(1).forEach { pt -> lineTo(pt.x, pt.y) }
                            }
                            drawPath(
                                path = path,
                                color = ElectricCyan,
                                style = Stroke(
                                    width = 3.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }

                        points.forEachIndexed { idx, pt ->
                            val isLast = idx == points.lastIndex
                            val isFirst = idx == 0
                            val isStop = metrics[idx].isStop
                            val isSelected = idx == inspected?.index

                            if (isSelected) {
                                drawCircle(
                                    color = ElectricCyan.copy(alpha = 0.28f),
                                    radius = 13.dp.toPx(),
                                    center = pt
                                )
                            }
                            when {
                                isLast -> {
                                    drawCircle(
                                        color = EmeraldSignal.copy(alpha = 0.28f),
                                        radius = 10.dp.toPx(),
                                        center = pt
                                    )
                                    drawCircle(
                                        color = EmeraldSignal,
                                        radius = 5.5.dp.toPx(),
                                        center = pt
                                    )
                                }
                                isStop -> {
                                    drawCircle(
                                        color = AmberReconnect,
                                        radius = 5.dp.toPx(),
                                        center = pt
                                    )
                                }
                                isFirst -> {
                                    drawCircle(
                                        color = ElectricCyan,
                                        radius = 5.dp.toPx(),
                                        center = pt,
                                        style = Stroke(width = 2.dp.toPx())
                                    )
                                }
                                else -> {
                                    drawCircle(
                                        color = ElectricCyan.copy(alpha = 0.85f),
                                        radius = 3.5.dp.toPx(),
                                        center = pt
                                    )
                                }
                            }
                        }
                    }

                    // Legend pill
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = "Pinch/Drag • ${String.format(Locale.US, "%.1fx", zoom)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                // Step through breadcrumbs to inspect speed, stop marker & timestamp
                if (inspected != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { selectedIdx = (selectedIdx - 1).coerceAtLeast(0) },
                            enabled = metrics.size > 1 && selectedIdx > 0,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_trail_prev_pt")
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous point")
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            onClick = {
                                val mapUrl = String.format(
                                    Locale.US,
                                    "https://maps.google.com/?q=%.6f,%.6f",
                                    inspected.fix.latitude,
                                    inspected.fix.longitude
                                )
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mapUrl)))
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("btn_trail_maps")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    val statusTag = when {
                                        inspected.index == metrics.lastIndex -> "LATEST"
                                        inspected.isStop -> "STOP"
                                        inspected.index == 0 -> "START"
                                        else -> "PT ${inspected.index + 1}/${metrics.size}"
                                    }
                                    val speedLabel = if (inspected.speedKmh >= 0.5) {
                                        String.format(Locale.US, " • %.1f km/h", inspected.speedKmh)
                                    } else ""
                                    Text(
                                        text = "$statusTag$speedLabel • ${formatTimestampShort(inspected.fix.capturedAtMs)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (inspected.isStop) AmberReconnect else EmeraldSignal
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "%.5f, %.5f (±%.0fm) • %s",
                                            inspected.fix.latitude,
                                            inspected.fix.longitude,
                                            inspected.fix.accuracyMeters,
                                            inspected.fix.provider.uppercase()
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Open inspected point in Maps",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { selectedIdx = (selectedIdx + 1).coerceAtMost(metrics.lastIndex) },
                            enabled = metrics.size > 1 && selectedIdx < metrics.lastIndex,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_trail_next_pt")
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Next point")
                        }
                    }
                }
            }
        }
    }
}
