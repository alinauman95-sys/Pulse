package com.example.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.model.CommandRecord
import com.example.model.ConnectionEventRecord
import com.example.model.IncidentClip
import com.example.model.PersistentStoreSnapshot
import com.example.model.RemoteLocationFix
import com.example.model.TelemetrySample
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Bundles incident clip JPEG frames, location trail CSV, redacted audit timeline JSON,
 * and a human-readable summary into a single shareable ZIP archive via FileProvider.
 */
object IncidentReportExporter {

    private const val EXPORTS_DIR = "exports"
    private const val MAX_RETAINED_ZIPS = 6

    fun exportToShareUri(
        context: Context,
        clip: IncidentClip?,
        trail: List<RemoteLocationFix>,
        snapshot: PersistentStoreSnapshot,
        events: List<ConnectionEventRecord>,
        commands: List<CommandRecord>,
        telemetryHistory: List<TelemetrySample>,
        activeBrokerUrl: String
    ): Result<Uri> = runCatching {
        val dir = File(context.filesDir, EXPORTS_DIR).apply { mkdirs() }
        dir.listFiles { f -> f.extension.equals("zip", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(MAX_RETAINED_ZIPS - 1)
            ?.forEach { runCatching { it.delete() } }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val tag = clip?.source?.let { sanitizeEntryName(it).take(16) }?.ifBlank { "report" } ?: "report"
        val outFile = File(dir, "pulselink_incident_${tag}_$stamp.zip")
        val bytes = buildZipBytes(
            clip = clip,
            trail = trail,
            snapshot = snapshot,
            events = events,
            commands = commands,
            telemetryHistory = telemetryHistory,
            activeBrokerUrl = activeBrokerUrl
        )
        FileOutputStream(outFile).use { it.write(bytes) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }

    internal fun buildZipBytes(
        clip: IncidentClip?,
        trail: List<RemoteLocationFix>,
        snapshot: PersistentStoreSnapshot,
        events: List<ConnectionEventRecord>,
        commands: List<CommandRecord>,
        telemetryHistory: List<TelemetrySample>,
        activeBrokerUrl: String,
        auditJsonProvider: () -> String = {
            AuditLogExporter.buildRedactedJson(
                snapshot = snapshot,
                events = events,
                commands = commands,
                telemetryHistory = telemetryHistory,
                activeBrokerUrl = activeBrokerUrl
            )
        }
    ): ByteArray {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            // 1. Summary text
            val summary = buildString {
                appendLine("PulseLink Incident Report")
                appendLine("Generated: ${fmt.format(Date())}")
                appendLine("Role: ${snapshot.role.name}")
                if (clip != null) {
                    appendLine("Clip ID: ${clip.clipId}")
                    appendLine("Source: ${clip.source}")
                    appendLine("Lens: ${clip.lens.label}")
                    appendLine("Reason: ${AuditLogExporter.redactSensitiveText(clip.reason)}")
                    appendLine("Captured: ${fmt.format(Date(clip.capturedAtMs))}")
                    appendLine("Frames Included: ${clip.frames.size}")
                } else {
                    appendLine("Clip: None selected (full timeline & route export)")
                }
                appendLine("Location Trail Points: ${trail.size}")
                appendLine("Timeline Events: ${events.size}")
                appendLine("Commands Logged: ${commands.size}")
                appendLine("Note: Secrets, PINs, and passwords are automatically redacted.")
            }
            writeZipEntry(zip, "summary.txt", summary.toByteArray(StandardCharsets.UTF_8))

            // 2. Redacted audit JSON
            val auditJson = auditJsonProvider()
            writeZipEntry(zip, "audit_timeline.json", auditJson.toByteArray(StandardCharsets.UTF_8))

            // 3. Location trail CSV (formula-injection safe)
            val trailCsv = buildString {
                append("timestamp,latitude,longitude,accuracy_m,provider\n")
                trail.forEach { fix ->
                    append(AuditLogExporter.escapeCsvCell(fmt.format(Date(fix.capturedAtMs))))
                    append(',')
                    append(String.format(Locale.US, "%.6f", fix.latitude))
                    append(',')
                    append(String.format(Locale.US, "%.6f", fix.longitude))
                    append(',')
                    append(String.format(Locale.US, "%.1f", fix.accuracyMeters))
                    append(',')
                    append(AuditLogExporter.escapeCsvCell(fix.provider))
                    append('\n')
                }
            }
            writeZipEntry(zip, "location_trail.csv", trailCsv.toByteArray(StandardCharsets.UTF_8))

            // 4. Incident clip JPEG frames
            clip?.frames?.forEachIndexed { idx, frame ->
                val name = sanitizeEntryName(String.format(Locale.US, "frame_%02d.jpg", idx + 1))
                writeZipEntry(zip, "frames/$name", frame.jpegBytes)
            }
        }
        return out.toByteArray()
    }

    private fun writeZipEntry(zip: ZipOutputStream, entryName: String, content: ByteArray) {
        zip.putNextEntry(ZipEntry(entryName))
        zip.write(content)
        zip.closeEntry()
    }

    internal fun sanitizeEntryName(raw: String): String {
        return raw
            .replace("\\", "_")
            .replace("/", "_")
            .replace("..", "_")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "item" }
    }
}
