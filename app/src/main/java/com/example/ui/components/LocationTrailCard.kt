package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.RemoteLocationFix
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val distanceLabel = if (totalMeters >= 1000.0) {
        String.format(Locale.US, "%.2f km", totalMeters / 1000.0)
    } else {
        "${totalMeters.roundToInt()} m"
    }
    val latest = trail.lastOrNull()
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Route, contentDescription = null, tint = ElectricCyan)
                    Column {
                        Text("Location Trail & Breadcrumbs", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${trail.size} pts • $distanceLabel path",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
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
                    text = "No trail breadcrumbs yet. Tap Locate or enable Periodic Location Trail on the Target phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    val pad = 18.dp.toPx()
                    val plotW = (size.width - pad * 2f).coerceAtLeast(1f)
                    val plotH = (size.height - pad * 2f).coerceAtLeast(1f)

                    // Subtle coordinate grid lines
                    val gridColor = outlineColor.copy(alpha = 0.2f)
                    for (step in 1..3) {
                        val y = size.height * (step / 4f)
                        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        val x = size.width * (step / 4f)
                        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    }

                    val minLat = trail.minOf { it.latitude }
                    val maxLat = trail.maxOf { it.latitude }
                    val minLon = trail.minOf { it.longitude }
                    val maxLon = trail.maxOf { it.longitude }
                    val latSpan = (maxLat - minLat).takeIf { it > 1e-6 } ?: 0.001
                    val lonSpan = (maxLon - minLon).takeIf { it > 1e-6 } ?: 0.001

                    val points = if (trail.size == 1) {
                        listOf(Offset(size.width / 2f, size.height / 2f))
                    } else {
                        trail.map { fix ->
                            val xNorm = ((fix.longitude - minLon) / lonSpan).toFloat().coerceIn(0f, 1f)
                            val yNorm = ((fix.latitude - minLat) / latSpan).toFloat().coerceIn(0f, 1f)
                            Offset(
                                x = pad + xNorm * plotW,
                                y = size.height - pad - yNorm * plotH
                            )
                        }
                    }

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

                    points.dropLast(1).forEach { pt ->
                        drawCircle(
                            color = ElectricCyan.copy(alpha = 0.85f),
                            radius = 3.5.dp.toPx(),
                            center = pt
                        )
                    }
                    val lastPt = points.last()
                    drawCircle(
                        color = EmeraldSignal.copy(alpha = 0.30f),
                        radius = 10.dp.toPx(),
                        center = lastPt
                    )
                    drawCircle(
                        color = EmeraldSignal,
                        radius = 5.dp.toPx(),
                        center = lastPt
                    )
                }

                if (latest != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        onClick = {
                            val mapUrl = String.format(
                                Locale.US,
                                "https://maps.google.com/?q=%.6f,%.6f",
                                latest.latitude,
                                latest.longitude
                            )
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mapUrl)))
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_trail_maps")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Latest: %.5f, %.5f (±%.0fm)",
                                        latest.latitude,
                                        latest.longitude,
                                        latest.accuracyMeters
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldSignal
                                )
                                Text(
                                    text = "${latest.provider.uppercase()} • ${formatTimestampShort(latest.capturedAtMs)} • Open in Maps",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Open latest trail point in Maps",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
