package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.AutomationThenAction
import com.example.model.AutomationTrigger
import com.example.model.SmartAutomationRule
import com.example.ui.theme.EmeraldSignal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartRulesCard(
    rules: List<SmartAutomationRule>,
    showSyncToTargetButton: Boolean,
    onSaveRule: (
        name: String,
        trigger: AutomationTrigger,
        thresholdValue: Int,
        scheduleWindow: String,
        thenAction: AutomationThenAction,
        cooldownMinutes: Int
    ) -> Unit,
    onToggleRule: (String) -> Unit,
    onDeleteRule: (String) -> Unit,
    onSyncRulesToTarget: () -> Unit
) {
    var showBuilder by remember { mutableStateOf(false) }
    var ruleName by remember { mutableStateOf("") }
    var selectedTrigger by remember { mutableStateOf(AutomationTrigger.BATTERY_BELOW) }
    var thresholdDraft by remember { mutableStateOf("15") }
    var windowDraft by remember { mutableStateOf("23:00-07:00") }
    var selectedAction by remember { mutableStateOf(AutomationThenAction.LOCATE_PING) }
    var cooldownMinutes by remember { mutableIntStateOf(5) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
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
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Smart \"If -> Then\" Rules", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (rules.isEmpty()) "Run autonomous triggers on Target (battery, temp, charger, schedule)."
                            else "${rules.count { it.enabled }}/${rules.size} automation rule(s) active",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showBuilder = !showBuilder },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_toggle_rule_builder")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(if (showBuilder) "Close" else "New Rule")
                }
            }

            AnimatedVisibility(visible = showBuilder) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = ruleName,
                            onValueChange = { ruleName = it.take(40) },
                            label = { Text("Rule Name") },
                            placeholder = { Text("e.g. Low Battery Panic") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_smart_rule_name")
                        )

                        Text("IF Trigger:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AutomationTrigger.entries.forEach { trig ->
                                val selected = selectedTrigger == trig
                                OutlinedButton(
                                    onClick = {
                                        selectedTrigger = trig
                                        if (trig == AutomationTrigger.TEMP_ABOVE && thresholdDraft == "15") {
                                            thresholdDraft = "42"
                                        } else if (trig == AutomationTrigger.BATTERY_BELOW && thresholdDraft == "42") {
                                            thresholdDraft = "15"
                                        }
                                    },
                                    colors = if (selected) {
                                        ButtonDefaults.outlinedButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                            contentColor = MaterialTheme.colorScheme.primary
                                        )
                                    } else ButtonDefaults.outlinedButtonColors(),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(trig.label, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        when (selectedTrigger) {
                            AutomationTrigger.BATTERY_BELOW, AutomationTrigger.TEMP_ABOVE -> {
                                OutlinedTextField(
                                    value = thresholdDraft,
                                    onValueChange = { thresholdDraft = it.filter { ch -> ch.isDigit() }.take(3) },
                                    label = { Text("Threshold (${selectedTrigger.unitHint})") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("input_smart_rule_threshold")
                                )
                            }
                            AutomationTrigger.SCHEDULE_WINDOW -> {
                                OutlinedTextField(
                                    value = windowDraft,
                                    onValueChange = { windowDraft = it.take(16) },
                                    label = { Text("Active Window (HH:MM-HH:MM)") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("input_smart_rule_window")
                                )
                            }
                            else -> Unit
                        }

                        Text("THEN Action:", style = MaterialTheme.typography.labelMedium, color = EmeraldSignal)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AutomationThenAction.entries.forEach { act ->
                                val selected = selectedAction == act
                                OutlinedButton(
                                    onClick = { selectedAction = act },
                                    colors = if (selected) {
                                        ButtonDefaults.outlinedButtonColors(
                                            containerColor = EmeraldSignal.copy(alpha = 0.16f),
                                            contentColor = EmeraldSignal
                                        )
                                    } else ButtonDefaults.outlinedButtonColors(),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(act.label, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(1, 5, 15, 30).forEach { mins ->
                                OutlinedButton(
                                    onClick = { cooldownMinutes = mins },
                                    colors = if (cooldownMinutes == mins) {
                                        ButtonDefaults.outlinedButtonColors(
                                            containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)
                                        )
                                    } else ButtonDefaults.outlinedButtonColors(),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Cooldown ${mins}m", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        Button(
                            onClick = {
                                val numeric = thresholdDraft.toIntOrNull()
                                    ?: if (selectedTrigger == AutomationTrigger.TEMP_ABOVE) 42 else 15
                                val effectiveName = ruleName.trim().ifBlank {
                                    "${selectedTrigger.label} -> ${selectedAction.label}"
                                }
                                onSaveRule(
                                    effectiveName,
                                    selectedTrigger,
                                    numeric,
                                    windowDraft,
                                    selectedAction,
                                    cooldownMinutes
                                )
                                ruleName = ""
                                showBuilder = false
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("btn_save_smart_rule")
                        ) {
                            Text("Save Automation Rule")
                        }
                    }
                }
            }

            if (rules.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rules.forEach { rule ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rule.name, style = MaterialTheme.typography.titleSmall)
                                    val condText = when (rule.trigger) {
                                        AutomationTrigger.BATTERY_BELOW -> "If Battery ≤ ${rule.thresholdValue}%"
                                        AutomationTrigger.TEMP_ABOVE -> "If Temp ≥ ${rule.thresholdValue}°C"
                                        AutomationTrigger.SCHEDULE_WINDOW -> "During ${rule.scheduleWindow}"
                                        else -> "If ${rule.trigger.label}"
                                    }
                                    Text(
                                        text = "$condText -> ${rule.thenAction.label} (${rule.cooldownMinutes}m cooldown)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { onToggleRule(rule.id) },
                                    modifier = Modifier.testTag("switch_rule_${rule.id}")
                                )
                                IconButton(
                                    onClick = { onDeleteRule(rule.id) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("btn_delete_rule_${rule.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete smart rule ${rule.name}"
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showSyncToTargetButton) {
                FilledTonalButton(
                    onClick = onSyncRulesToTarget,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("btn_sync_smart_rules")
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Sync Rules to Active Target")
                }
            } else if (rules.isNotEmpty()) {
                FilledTonalButton(
                    onClick = onSyncRulesToTarget,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("btn_apply_target_rules")
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Apply Rules to Target Engine")
                }
            }
        }
    }
}
