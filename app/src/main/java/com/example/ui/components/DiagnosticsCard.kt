package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DiagnosticAction
import com.example.model.DiagnosticCheckItem
import com.example.model.DiagnosticSeverity
import com.example.ui.theme.AmberReconnect
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSignal

@Composable
fun DiagnosticsCard(
    checks: List<DiagnosticCheckItem>,
    onRunCheck: () -> Unit,
    onReconnectBroker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val okCount = checks.count { it.severity == DiagnosticSeverity.OK }
    val scoreColor = when {
        checks.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
        checks.any { it.severity == DiagnosticSeverity.ERROR } -> CrimsonAlert
        okCount == checks.size -> EmeraldSignal
        else -> AmberReconnect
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, tint = scoreColor)
                    Column {
                        Text("System Diagnostics", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (checks.isEmpty()) "Tap Run Check to inspect broker, battery & permissions."
                            else "$okCount/${checks.size} checks healthy",
                            style = MaterialTheme.typography.labelMedium,
                            color = scoreColor
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onRunCheck,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_run_diagnostics")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Run Check")
                }
            }

            if (checks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    checks.forEach { item ->
                        val tint = when (item.severity) {
                            DiagnosticSeverity.OK -> EmeraldSignal
                            DiagnosticSeverity.WARN -> AmberReconnect
                            DiagnosticSeverity.ERROR -> CrimsonAlert
                        }
                        val icon = when (item.severity) {
                            DiagnosticSeverity.OK -> Icons.Rounded.CheckCircle
                            DiagnosticSeverity.WARN -> Icons.Rounded.WarningAmber
                            DiagnosticSeverity.ERROR -> Icons.Rounded.ErrorOutline
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(tint.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                                    }
                                    Column {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = item.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (item.action != DiagnosticAction.NONE) {
                                    OutlinedButton(
                                        onClick = {
                                            when (item.action) {
                                                DiagnosticAction.RECONNECT -> onReconnectBroker()
                                                DiagnosticAction.BATTERY_SETTINGS -> runCatching {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        }
                                                    )
                                                }
                                                DiagnosticAction.APP_SETTINGS -> runCatching {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                            Uri.parse("package:${context.packageName}")
                                                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                                    )
                                                }
                                                DiagnosticAction.NOTIFICATION_ACCESS -> runCatching {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        }
                                                    )
                                                }
                                                DiagnosticAction.ACCESSIBILITY_SETTINGS -> runCatching {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        }
                                                    )
                                                }
                                                DiagnosticAction.NONE -> Unit
                                            }
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("btn_diag_fix_${item.id}")
                                    ) {
                                        Text("Fix", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
