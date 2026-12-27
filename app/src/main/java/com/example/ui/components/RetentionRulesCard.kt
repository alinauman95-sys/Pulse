package com.example.ui.components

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
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.RetentionConfig
import com.example.model.RetentionDays

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RetentionRulesCard(
    config: RetentionConfig,
    onUpdateConfig: (RetentionConfig) -> Unit,
    onCleanNow: () -> Unit,
    modifier: Modifier = Modifier
) {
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoDelete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text("Auto-Cleanup Retention Rules", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Keep storage lean by automatically expiring older logs and clips.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            RetentionRow(
                label = "Incident Clips",
                selected = config.clipsDays,
                tagPrefix = "retention_clips",
                onSelect = { onUpdateConfig(config.copy(clipsDays = it)) }
            )
            RetentionRow(
                label = "Location Trail",
                selected = config.trailDays,
                tagPrefix = "retention_trail",
                onSelect = { onUpdateConfig(config.copy(trailDays = it)) }
            )
            RetentionRow(
                label = "Timeline Events",
                selected = config.timelineDays,
                tagPrefix = "retention_timeline",
                onSelect = { onUpdateConfig(config.copy(timelineDays = it)) }
            )

            FilledTonalButton(
                onClick = onCleanNow,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("btn_retention_clean_now")
            ) {
                Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Run Cleanup Now")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RetentionRow(
    label: String,
    selected: RetentionDays,
    tagPrefix: String,
    onSelect: (RetentionDays) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RetentionDays.entries.forEach { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = { onSelect(option) },
                    label = { Text(option.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("${tagPrefix}_${option.name.lowercase()}")
                )
            }
        }
    }
}
