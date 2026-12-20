package com.example.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.model.CommandRecord
import com.example.model.ConnectionEventRecord
import com.example.model.DeviceRole
import com.example.model.PersistentStoreSnapshot
import com.example.model.TelemetrySample
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AuditLogExporter {

    private const val EXPORTS_DIR = "exports"

    fun exportToShareUri(
        context: Context,
        asJson: Boolean,
        snapshot: PersistentStoreSnapshot,
        events: List<ConnectionEventRecord>,
        commands: List<CommandRecord>,
        telemetryHistory: List<TelemetrySample>,
        activeBrokerUrl: String
    ): Result<Uri> = runCatching {
        val dir = File(context.filesDir, EXPORTS_DIR).apply { mkdirs() }
        // Retain at most 8 recent exports to keep app-private storage tidy
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(8)?.forEach {
            runCatching { it.delete() }
        }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val ext = if (asJson) "json" else "csv"
        val outFile = File(dir, "pulselink_audit_$stamp.$ext")
        val content = if (asJson) {
            buildRedactedJson(snapshot, events, commands, telemetryHistory, activeBrokerUrl)
        } else {
            buildRedactedCsv(snapshot, events, commands, telemetryHistory, activeBrokerUrl)
        }
        outFile.writeText(content, StandardCharsets.UTF_8)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }

    fun buildRedactedCsv(
        snapshot: PersistentStoreSnapshot,
        events: List<ConnectionEventRecord>,
        commands: List<CommandRecord>,
        telemetryHistory: List<TelemetrySample>,
        activeBrokerUrl: String
    ): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        val deviceId = if (snapshot.role == DeviceRole.TARGET) {
            snapshot.targetIdentity.deviceId
        } else {
            snapshot.activeTarget?.deviceId.orEmpty()
        }
        val sb = StringBuilder()
        sb.append("section,timestamp,category,status_or_type,detail\n")
        sb.append(
            csvRow(
                "META",
                fmt.format(Date()),
                snapshot.role.name,
                redactBrokerCredentials(activeBrokerUrl.ifBlank { snapshot.effectiveBrokerUrl }),
                "deviceId=$deviceId;guestEnabled=${snapshot.guestAccess.enabled};guestScope=${snapshot.guestAccess.scope.name};backups=${snapshot.backupBrokerUrls.size}"
            )
        )
        events.forEach { evt ->
            sb.append(
                csvRow(
                    "EVENT",
                    fmt.format(Date(evt.timestampMs)),
                    evt.eventType.name,
                    evt.eventType.label,
                    redactSensitiveText(evt.detail)
                )
            )
        }
        commands.forEach { cmd ->
            sb.append(
                csvRow(
                    "COMMAND",
                    fmt.format(Date(cmd.timestampMs)),
                    cmd.action.name,
                    cmd.status.name,
                    redactSensitiveText(cmd.resultMessage)
                )
            )
        }
        telemetryHistory.forEach { sample ->
            sb.append(
                csvRow(
                    "TELEMETRY",
                    fmt.format(Date(sample.timestampMs)),
                    "VITALS",
                    "BAT_${sample.batteryPct}",
                    String.format(
                        Locale.US,
                        "battery=%d%%;temp=%.1fC;ramFree=%d%%",
                        sample.batteryPct,
                        sample.tempC,
                        sample.ramFreePct
                    )
                )
            )
        }
        return sb.toString()
    }

    fun buildRedactedJson(
        snapshot: PersistentStoreSnapshot,
        events: List<ConnectionEventRecord>,
        commands: List<CommandRecord>,
        telemetryHistory: List<TelemetrySample>,
        activeBrokerUrl: String
    ): String {
        val deviceId = if (snapshot.role == DeviceRole.TARGET) {
            snapshot.targetIdentity.deviceId
        } else {
            snapshot.activeTarget?.deviceId.orEmpty()
        }
        val root = JSONObject()
        root.put("format", "pulselink-audit-v1")
        root.put("exportedAtMs", System.currentTimeMillis())
        root.put(
            "meta",
            JSONObject().apply {
                put("role", snapshot.role.name)
                put("deviceId", deviceId)
                put("activeBroker", redactBrokerCredentials(activeBrokerUrl.ifBlank { snapshot.effectiveBrokerUrl }))
                put("backupBrokerCount", snapshot.backupBrokerUrls.size)
                put("brokerAuthConfigured", snapshot.brokerUsername.isNotBlank() || snapshot.brokerPassword.isNotBlank())
                put("guestAccessEnabled", snapshot.guestAccess.enabled)
                put("guestScope", snapshot.guestAccess.scope.name)
                put("locationTrailMinutes", snapshot.locationTrailMinutes)
            }
        )
        root.put(
            "events",
            JSONArray().apply {
                events.forEach { evt ->
                    put(
                        JSONObject().apply {
                            put("ts", evt.timestampMs)
                            put("type", evt.eventType.name)
                            put("label", evt.eventType.label)
                            put("detail", redactSensitiveText(evt.detail))
                        }
                    )
                }
            }
        )
        root.put(
            "commands",
            JSONArray().apply {
                commands.forEach { cmd ->
                    put(
                        JSONObject().apply {
                            put("ts", cmd.timestampMs)
                            put("action", cmd.action.name)
                            put("status", cmd.status.name)
                            put("message", redactSensitiveText(cmd.resultMessage))
                        }
                    )
                }
            }
        )
        root.put(
            "telemetry",
            JSONArray().apply {
                telemetryHistory.forEach { s ->
                    put(
                        JSONObject().apply {
                            put("ts", s.timestampMs)
                            put("batteryPct", s.batteryPct)
                            put("tempC", s.tempC.toDouble())
                            put("ramFreePct", s.ramFreePct)
                        }
                    )
                }
            }
        )
        return root.toString(2)
    }

    internal fun redactSensitiveText(raw: String): String {
        return raw
            .replace(Regex("(pin|password|passcode|token|secret)\\s*[:=]\\s*\\S+", RegexOption.IGNORE_CASE), "$1=[REDACTED]")
            .replace(Regex("\\b[A-Z2-9]{12}\\b"), "[REDACTED_CRED]")
            .take(300)
    }

    private fun redactBrokerCredentials(url: String): String {
        return url.replace(Regex("://[^/@]+@"), "://[REDACTED]@")
    }

    private fun csvRow(vararg cols: String): String {
        return cols.joinToString(",") { escapeCsvCell(it) } + "\n"
    }

    internal fun escapeCsvCell(raw: String): String {
        val clean = raw.replace("\r", " ").replace("\n", " ")
        val neutralized = if (clean.startsWith("=") || clean.startsWith("+") || clean.startsWith("-") || clean.startsWith("@")) {
            "'$clean"
        } else {
            clean
        }
        val escaped = neutralized.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
