package com.example.mqtt

import android.util.Base64
import com.example.data.BackupCrypto
import com.example.model.AccessScopeProfile
import com.example.model.AutomationThenAction
import com.example.model.AutomationTrigger
import com.example.model.CameraLensOption
import com.example.model.CommandStatus
import com.example.model.DisplayKioskState
import com.example.model.DndFilterMode
import com.example.model.IntruderAlertEvent
import com.example.model.IntruderWatchConfig
import com.example.model.LanEndpointInfo
import com.example.model.MirroredNotification
import com.example.model.MotionAlertEvent
import com.example.model.NetworkTransport
import com.example.model.RemoteAction
import com.example.model.RemoteAppInfo
import com.example.model.RemoteAudioChunk
import com.example.model.RemoteCapturedPhoto
import com.example.model.RemoteFileItem
import com.example.model.RemoteLocationFix
import com.example.model.RemoteScreenFrame
import com.example.model.RemoteScreenStatus
import com.example.model.RemoteStreamStatus
import com.example.model.RemoteVideoFrame
import com.example.model.RingerModeOption
import com.example.model.SmartAutomationRule
import com.example.model.StreamAudioState
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.model.TargetPermissionSnapshot
import com.example.model.TargetTelemetrySnapshot
import com.example.model.TelemetryAlertConfig
import com.example.model.TelemetrySample
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object PulseTopics {
    private const val PREFIX = "pulselink/v1"

    fun presence(deviceId: String): String = "$PREFIX/$deviceId/presence"
    fun command(deviceId: String): String = "$PREFIX/$deviceId/cmd"
    fun ack(deviceId: String): String = "$PREFIX/$deviceId/ack"
    fun telemetry(deviceId: String): String = "$PREFIX/$deviceId/telemetry"
    fun media(deviceId: String): String = "$PREFIX/$deviceId/media"
    fun intercom(deviceId: String): String = "$PREFIX/$deviceId/intercom"

    data class ParsedPresence(
        val deviceId: String,
        val status: String,
        val source: String,
        val timestampMs: Long
    )

    fun buildSignedPresenceJson(
        deviceId: String,
        status: String,
        source: String,
        secretPin: String,
        timestampMs: Long = System.currentTimeMillis(),
        guestPin: String? = null
    ): String {
        val cleanStatus = status.trim().uppercase()
        val cleanSource = source.trim()
        val canonical = "$deviceId|$cleanStatus|$cleanSource|$timestampMs"
        val sig = CryptoAuth.signBody(secretPin, canonical)
        val gsig = guestPin?.takeIf { it.length >= 8 }?.let { CryptoAuth.signBody(it, canonical) }
        return JSONObject().apply {
            put("deviceId", deviceId)
            put("status", cleanStatus)
            put("source", cleanSource)
            put("ts", timestampMs)
            put("sig", sig)
            if (!gsig.isNullOrBlank()) put("gsig", gsig)
        }.toString()
    }

    internal fun verifyPresenceFields(
        secretPin: String,
        expectedDeviceId: String?,
        deviceId: String,
        status: String,
        source: String,
        ts: Long,
        sig: String,
        nowMs: Long = System.currentTimeMillis(),
        gsig: String = ""
    ): Boolean {
        if (deviceId.isBlank() || status.isBlank() || source.isBlank() || ts <= 0L) return false
        if (expectedDeviceId != null && deviceId != expectedDeviceId) return false
        if (!source.equals("LWT", ignoreCase = true) && !CryptoAuth.isTimestampFresh(ts, nowMs = nowMs)) {
            return false
        }
        val cleanStatus = status.trim().uppercase()
        val canonical = "$deviceId|$cleanStatus|$source|$ts"
        if (CryptoAuth.verifyBody(secretPin, canonical, sig)) return true
        return gsig.isNotBlank() && CryptoAuth.verifyBody(secretPin, canonical, gsig)
    }

    fun parseSignedPresence(
        jsonRaw: String,
        secretPin: String,
        expectedDeviceId: String? = null
    ): ParsedPresence? {
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val deviceId = obj.optString("deviceId").trim()
        val status = obj.optString("status", "OFFLINE").trim().uppercase()
        val source = obj.optString("source", "LWT").trim()
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")
        val gsig = obj.optString("gsig", "")
        if (!verifyPresenceFields(
                secretPin = secretPin,
                expectedDeviceId = expectedDeviceId,
                deviceId = deviceId,
                status = status,
                source = source,
                ts = ts,
                sig = sig,
                gsig = gsig
            )
        ) {
            return null
        }
        return ParsedPresence(
            deviceId = deviceId,
            status = status,
            source = source,
            timestampMs = ts
        )
    }

    fun buildSignedCommandJson(
        commandId: String,
        action: RemoteAction,
        payload: String?,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val safePayload = payload.orEmpty()
        val sig = CryptoAuth.signCommand(
            secretPin = secretPin,
            commandId = commandId,
            action = action.name,
            payload = safePayload,
            timestampMs = ts
        )
        return JSONObject().apply {
            put("id", commandId)
            put("action", action.name)
            put("payload", safePayload)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedAckJson(
        commandId: String,
        action: RemoteAction,
        status: CommandStatus,
        message: String,
        secretPin: String,
        extra: String = ""
    ): String {
        val ts = System.currentTimeMillis()
        val canonical = "$commandId|${action.name}|${status.name}|$message|$ts"
        val sig = CryptoAuth.signBody(secretPin, canonical)
        return JSONObject().apply {
            put("id", commandId)
            put("action", action.name)
            put("status", status.name)
            put("message", message)
            if (extra.isNotEmpty()) put("extra", extra)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedPhotoMediaJson(
        commandId: String,
        lens: String,
        base64Jpeg: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$commandId|PHOTO|$ts")
        return JSONObject().apply {
            put("id", commandId)
            put("kind", "PHOTO")
            put("lens", lens)
            put("base64", base64Jpeg)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedShellMediaJson(
        commandId: String,
        output: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$commandId|SHELL|$ts")
        return JSONObject().apply {
            put("id", commandId)
            put("kind", "SHELL")
            put("output", output)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedLocationMediaJson(
        commandId: String,
        location: RemoteLocationFix,
        secretPin: String,
        guestPin: String? = null
    ): String {
        val ts = System.currentTimeMillis()
        val canonical = "$commandId|LOCATION|$ts"
        val sig = CryptoAuth.signBody(secretPin, canonical)
        val gsig = guestPin?.takeIf { it.length >= 8 }?.let { CryptoAuth.signBody(it, canonical) }
        return JSONObject().apply {
            put("id", commandId)
            put("kind", "LOCATION")
            put("lat", location.latitude)
            put("lon", location.longitude)
            put("acc", location.accuracyMeters.toDouble())
            put("provider", location.provider)
            put("ts", ts)
            put("sig", sig)
            if (!gsig.isNullOrBlank()) put("gsig", gsig)
        }.toString()
    }

    fun buildSignedVideoFrameJson(
        frameId: String,
        seq: Long,
        lens: CameraLensOption,
        quality: StreamQuality,
        base64Jpeg: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$frameId|VIDEO_FRAME|$ts")
        return JSONObject().apply {
            put("id", frameId)
            put("kind", "VIDEO_FRAME")
            put("seq", seq)
            put("lens", lens.name)
            put("quality", quality.name)
            put("w", quality.width)
            put("h", quality.height)
            put("base64", base64Jpeg)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedAudioChunkJson(
        chunkId: String,
        seq: Long,
        sampleRateHz: Int,
        base64Ulaw: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$chunkId|AUDIO_CHUNK|$ts")
        return JSONObject().apply {
            put("id", chunkId)
            put("kind", "AUDIO_CHUNK")
            put("seq", seq)
            put("codec", "ULAW8")
            put("sampleRate", sampleRateHz)
            put("channels", 1)
            put("base64", base64Ulaw)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedStreamStatusJson(
        statusId: String,
        status: RemoteStreamStatus,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$statusId|STREAM_STATUS|$ts")
        return JSONObject().apply {
            put("id", statusId)
            put("kind", "STREAM_STATUS")
            put("videoState", status.videoState.name)
            put("audioState", status.audioState.name)
            put("lens", status.lens.name)
            put("quality", status.quality.name)
            put("autoStopMin", status.autoStopMin)
            put("zoom", status.zoomRatio.toDouble())
            put("nc", status.noiseCancellation)
            put("message", status.message.take(200))
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedScreenFrameJson(
        frameId: String,
        seq: Long,
        quality: StreamQuality,
        width: Int,
        height: Int,
        base64Jpeg: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$frameId|SCREEN_FRAME|$ts")
        return JSONObject().apply {
            put("id", frameId)
            put("kind", "SCREEN_FRAME")
            put("seq", seq)
            put("quality", quality.name)
            put("w", width.coerceIn(64, 2160))
            put("h", height.coerceIn(64, 2160))
            put("base64", base64Jpeg)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedScreenStatusJson(
        statusId: String,
        status: RemoteScreenStatus,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$statusId|SCREEN_STATUS|$ts")
        return JSONObject().apply {
            put("id", statusId)
            put("kind", "SCREEN_STATUS")
            put("videoState", status.videoState.name)
            put("quality", status.quality.name)
            put("needsConsent", status.needsConsent)
            put("message", status.message.take(220))
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedIntercomChunkJson(
        chunkId: String,
        seq: Long,
        sampleRateHz: Int,
        base64Ulaw: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$chunkId|INTERCOM_CHUNK|$ts")
        return JSONObject().apply {
            put("id", chunkId)
            put("kind", "INTERCOM_CHUNK")
            put("seq", seq)
            put("codec", "ULAW8")
            put("sampleRate", sampleRateHz)
            put("channels", 1)
            put("base64", base64Ulaw)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedNotificationMediaJson(
        notifId: String,
        key: String,
        packageName: String,
        appName: String,
        title: String,
        text: String,
        postedAtMs: Long,
        secretPin: String,
        canReply: Boolean = false,
        quickActions: List<String> = emptyList()
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$notifId|NOTIFICATION_EVENT|$ts")
        return JSONObject().apply {
            put("id", notifId)
            put("kind", "NOTIFICATION_EVENT")
            put("key", key.take(180))
            put("pkg", packageName.take(120))
            put("app", appName.take(48))
            put("title", title.take(120))
            put("text", text.take(260))
            put("postedAt", postedAtMs)
            put("canReply", canReply)
            if (quickActions.isNotEmpty()) {
                put("actions", JSONArray().apply { quickActions.take(3).forEach { put(it.take(24)) } })
            }
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedSoundAlertJson(
        alertId: String,
        dbLevel: Int,
        thresholdDb: Int,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$alertId|SOUND_ALERT|$ts")
        return JSONObject().apply {
            put("id", alertId)
            put("kind", "SOUND_ALERT")
            put("db", dbLevel.coerceIn(0, 120))
            put("threshold", thresholdDb.coerceIn(40, 110))
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedPermissionStatusJson(
        statusId: String,
        snapshot: TargetPermissionSnapshot,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$statusId|PERMISSION_STATUS|$ts")
        return JSONObject().apply {
            put("id", statusId)
            put("kind", "PERMISSION_STATUS")
            put("cam", snapshot.cameraGranted)
            put("mic", snapshot.micGranted)
            put("loc", snapshot.locationGranted)
            put("a11y", snapshot.accessibilityEnabled)
            put("notif", snapshot.notificationAccessEnabled)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedMotionAlertJson(
        alertId: String,
        scorePct: Int,
        lens: CameraLensOption,
        base64Jpeg: String?,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$alertId|MOTION_ALERT|$ts")
        return JSONObject().apply {
            put("id", alertId)
            put("kind", "MOTION_ALERT")
            put("score", scorePct.coerceIn(0, 100))
            put("lens", lens.name)
            if (!base64Jpeg.isNullOrBlank()) put("base64", base64Jpeg)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedGuardStatusJson(
        statusId: String,
        armed: Boolean,
        lens: CameraLensOption,
        message: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$statusId|GUARD_STATUS|$ts")
        return JSONObject().apply {
            put("id", statusId)
            put("kind", "GUARD_STATUS")
            put("armed", armed)
            put("lens", lens.name)
            put("message", message.take(200))
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedIntruderAlertJson(
        alertId: String,
        reason: String,
        message: String,
        base64Jpeg: String?,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$alertId|INTRUDER_ALERT|$ts")
        return JSONObject().apply {
            put("id", alertId)
            put("kind", "INTRUDER_ALERT")
            put("reason", reason.take(64))
            put("message", message.take(220))
            if (!base64Jpeg.isNullOrBlank()) put("base64", base64Jpeg)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedIntruderStatusJson(
        statusId: String,
        config: IntruderWatchConfig,
        message: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$statusId|INTRUDER_STATUS|$ts")
        return JSONObject().apply {
            put("id", statusId)
            put("kind", "INTRUDER_STATUS")
            put("armed", config.armed)
            put("charger", config.watchCharger)
            put("pickup", config.watchPickup)
            put("snap", config.captureFrontSnap)
            put("alarm", config.soundAlarm)
            put("message", message.take(200))
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedAppListJson(
        listId: String,
        apps: List<RemoteAppInfo>,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$listId|APP_LIST|$ts")
        val arr = JSONArray()
        apps.take(80).forEach { app ->
            arr.put(
                JSONObject().apply {
                    put("label", app.label.take(48))
                    put("pkg", app.packageName.take(120))
                }
            )
        }
        return JSONObject().apply {
            put("id", listId)
            put("kind", "APP_LIST")
            put("apps", arr)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedFileDropJson(
        dropId: String,
        encryptedEnvelope: String,
        name: String,
        mimeType: String,
        isNote: Boolean,
        sizeBytes: Int,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$dropId|FILE_DROP|$ts")
        return JSONObject().apply {
            put("id", dropId)
            put("kind", "FILE_DROP")
            put("name", sanitizeDropFileName(name))
            put("mime", sanitizeDropMimeType(mimeType))
            put("isNote", isNote)
            put("size", sizeBytes.coerceAtLeast(0))
            put("envelope", encryptedEnvelope)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedClipFrameJson(
        frameId: String,
        clipId: String,
        frameIndex: Int,
        totalFrames: Int,
        source: String,
        reason: String,
        lens: CameraLensOption,
        base64Jpeg: String,
        secretPin: String,
        guestPin: String? = null
    ): String {
        val ts = System.currentTimeMillis()
        val canonical = "$frameId|CLIP_FRAME|$ts"
        val sig = CryptoAuth.signBody(secretPin, canonical)
        val gsig = guestPin?.takeIf { it.length >= 8 }?.let { CryptoAuth.signBody(it, canonical) }
        return JSONObject().apply {
            put("id", frameId)
            put("kind", "CLIP_FRAME")
            put("clipId", clipId.take(40))
            put("idx", frameIndex.coerceIn(0, 10))
            put("total", totalFrames.coerceIn(1, 10))
            put("source", source.take(24))
            put("reason", reason.take(80))
            put("lens", lens.name)
            put("base64", base64Jpeg)
            put("ts", ts)
            put("sig", sig)
            if (!gsig.isNullOrBlank()) put("gsig", gsig)
        }.toString()
    }

    fun buildSignedDisplayStatusJson(
        statusId: String,
        state: DisplayKioskState,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$statusId|DISPLAY_STATUS|$ts")
        return JSONObject().apply {
            put("id", statusId)
            put("kind", "DISPLAY_STATUS")
            put("brightnessPct", state.brightnessPct.coerceIn(0, 100))
            put("autoBrightness", state.autoBrightness)
            put("canWriteSettings", state.canWriteSettings)
            put("dndMode", state.dndMode.name)
            put("dndGranted", state.dndPolicyGranted)
            put("keepAwake", state.keepAwake)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedFileListJson(
        listId: String,
        folderLabel: String,
        items: List<RemoteFileItem>,
        lanEndpoint: LanEndpointInfo?,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$listId|FILE_LIST|$ts")
        val arr = JSONArray()
        items.take(80).forEach { f ->
            arr.put(
                JSONObject().apply {
                    put("id", f.id.take(256))
                    put("name", sanitizeDropFileName(f.name))
                    put("mime", sanitizeDropMimeType(f.mimeType))
                    put("size", f.sizeBytes.coerceAtLeast(0L))
                    put("mod", f.modifiedAtMs)
                    put("src", f.source.take(16))
                }
            )
        }
        return JSONObject().apply {
            put("id", listId)
            put("kind", "FILE_LIST")
            put("folder", folderLabel.take(64))
            put("files", arr)
            if (lanEndpoint != null) {
                put("lan", JSONObject().apply {
                    put("host", lanEndpoint.host)
                    put("port", lanEndpoint.port)
                    put("token", lanEndpoint.sessionToken)
                    put("exp", lanEndpoint.expiresAtMs)
                })
            }
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedFileChunkJson(
        chunkId: String,
        transferId: String,
        fileName: String,
        mimeType: String,
        totalSizeBytes: Long,
        chunkIndex: Int,
        totalChunks: Int,
        encryptedEnvelope: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$chunkId|FILE_CHUNK|$ts")
        return JSONObject().apply {
            put("id", chunkId)
            put("kind", "FILE_CHUNK")
            put("transferId", transferId.take(40))
            put("name", sanitizeDropFileName(fileName))
            put("mime", sanitizeDropMimeType(mimeType))
            put("totalSize", totalSizeBytes.coerceAtLeast(0L))
            put("idx", chunkIndex.coerceAtLeast(0))
            put("total", totalChunks.coerceAtLeast(1))
            put("envelope", encryptedEnvelope)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun sanitizeRemoteFileId(raw: String): String {
        val trimmed = raw.trim().take(256)
        if (trimmed.contains("..") || trimmed.any { it.isISOControl() }) return ""
        return trimmed
    }

    fun sanitizeDropFileName(raw: String): String {
        val leaf = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = leaf.replace(Regex("[^A-Za-z0-9._\\- ]"), "_").take(80).trim()
        return if (cleaned.isBlank() || cleaned == "." || cleaned == "..") "drop_file.bin" else cleaned
    }

    fun sanitizeDropMimeType(raw: String?): String {
        val base = raw.orEmpty()
            .substringBefore(';')
            .trim()
            .lowercase(Locale.US)
            .take(80)
        if (base.isBlank() || !base.contains('/')) return "application/octet-stream"
        return when (base) {
            "text/html",
            "application/xhtml+xml",
            "application/javascript",
            "text/javascript",
            "image/svg+xml" -> "text/plain"
            "application/vnd.android.package-archive",
            "application/x-msdownload",
            "application/x-sh",
            "application/x-shellscript",
            "application/x-executable",
            "application/java-archive" -> "application/octet-stream"
            else -> base
        }
    }

    private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    fun isValidPackageName(pkg: String): Boolean {
        return pkg.length in 3..120 && PACKAGE_NAME_REGEX.matches(pkg)
    }

    fun buildSignedTelemetryJson(
        deviceId: String,
        displayName: String,
        snapshot: TargetTelemetrySnapshot,
        secretPin: String,
        guestPin: String? = null
    ): String {
        val ts = System.currentTimeMillis()
        val canonical = "$deviceId|$displayName|${snapshot.batteryPct}|${snapshot.charging}|${snapshot.networkTransport.name}|${snapshot.torchOn}|${snapshot.volumePct}|${snapshot.ringing}|${snapshot.ringerMode.name}|${snapshot.accessibilityEnabled}|${snapshot.storageFreeMb}|${snapshot.ramFreePct}|${snapshot.batteryTempTenthsC}|$ts"
        val sig = CryptoAuth.signBody(secretPin, canonical)
        val gsig = guestPin?.takeIf { it.length >= 8 }?.let { CryptoAuth.signBody(it, canonical) }
        return JSONObject().apply {
            put("deviceId", deviceId)
            put("displayName", displayName)
            put("batteryPct", snapshot.batteryPct)
            put("charging", snapshot.charging)
            put("network", snapshot.networkTransport.name)
            put("torchOn", snapshot.torchOn)
            put("volumePct", snapshot.volumePct)
            put("ringing", snapshot.ringing)
            put("ringerMode", snapshot.ringerMode.name)
            put("accessibilityEnabled", snapshot.accessibilityEnabled)
            put("storageFreeMb", snapshot.storageFreeMb)
            put("ramFreePct", snapshot.ramFreePct)
            put("batteryTempTenthsC", snapshot.batteryTempTenthsC)
            put("ts", ts)
            put("sig", sig)
            if (!gsig.isNullOrBlank()) put("gsig", gsig)
        }.toString()
    }

    internal fun verifyTelemetryFields(
        secretPin: String,
        expectedDeviceId: String?,
        deviceId: String,
        displayName: String,
        batteryPct: Int,
        charging: Boolean,
        network: String,
        torchOn: Boolean,
        volumePct: Int,
        ringing: Boolean,
        ringerModeRaw: String,
        accessibilityEnabled: Boolean,
        storageFreeMb: Int = 0,
        ramFreePct: Int = 0,
        batteryTempTenthsC: Int = 0,
        ts: Long,
        sig: String,
        gsig: String = ""
    ): Boolean {
        if (expectedDeviceId != null && deviceId != expectedDeviceId) return false
        val canonical = "$deviceId|$displayName|$batteryPct|$charging|$network|$torchOn|$volumePct|$ringing|$ringerModeRaw|$accessibilityEnabled|$storageFreeMb|$ramFreePct|$batteryTempTenthsC|$ts"
        if (CryptoAuth.verifyBody(secretPin, canonical, sig)) return true
        return gsig.isNotBlank() && CryptoAuth.verifyBody(secretPin, canonical, gsig)
    }

    fun parseTelemetry(
        jsonRaw: String,
        secretPin: String,
        expectedDeviceId: String? = null
    ): Pair<String?, TargetTelemetrySnapshot>? {
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val deviceId = obj.optString("deviceId")
        val displayName = obj.optString("displayName")
        val batteryPct = obj.optInt("batteryPct", 100)
        val charging = obj.optBoolean("charging", false)
        val network = obj.optString("network", NetworkTransport.WIFI.name)
        val torchOn = obj.optBoolean("torchOn", false)
        val volumePct = obj.optInt("volumePct", 50)
        val ringing = obj.optBoolean("ringing", false)
        val ringerModeRaw = obj.optString("ringerMode", RingerModeOption.NORMAL.name)
        val a11y = obj.optBoolean("accessibilityEnabled", false)
        val storageFreeMb = obj.optInt("storageFreeMb", 0)
        val ramFreePct = obj.optInt("ramFreePct", 0)
        val batteryTempTenthsC = obj.optInt("batteryTempTenthsC", 0)
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")
        val gsig = obj.optString("gsig", "")

        if (!verifyTelemetryFields(
                secretPin = secretPin,
                expectedDeviceId = expectedDeviceId,
                deviceId = deviceId,
                displayName = displayName,
                batteryPct = batteryPct,
                charging = charging,
                network = network,
                torchOn = torchOn,
                volumePct = volumePct,
                ringing = ringing,
                ringerModeRaw = ringerModeRaw,
                accessibilityEnabled = a11y,
                storageFreeMb = storageFreeMb,
                ramFreePct = ramFreePct,
                batteryTempTenthsC = batteryTempTenthsC,
                ts = ts,
                sig = sig,
                gsig = gsig
            )
        ) {
            return null
        }
        val safeDisplayName = displayName.takeIf { it.isNotBlank() }
        return safeDisplayName to TargetTelemetrySnapshot(
            batteryPct = batteryPct.coerceIn(0, 100),
            charging = charging,
            networkTransport = NetworkTransport.fromRaw(network),
            torchOn = torchOn,
            volumePct = volumePct.coerceIn(0, 100),
            ringing = ringing,
            accessibilityEnabled = a11y,
            ringerMode = RingerModeOption.fromRaw(ringerModeRaw),
            clipboardText = "",
            updatedAtMs = ts,
            storageFreeMb = storageFreeMb.coerceAtLeast(0),
            ramFreePct = ramFreePct.coerceIn(0, 100),
            batteryTempTenthsC = batteryTempTenthsC.coerceIn(0, 1200)
        )
    }

    sealed class ParsedMedia {
        data class Photo(val photo: RemoteCapturedPhoto) : ParsedMedia()
        data class Shell(val commandId: String, val output: String) : ParsedMedia()
        data class Location(val fix: RemoteLocationFix) : ParsedMedia()
        data class VideoFrame(val frame: RemoteVideoFrame) : ParsedMedia()
        data class AudioChunk(val chunk: RemoteAudioChunk) : ParsedMedia()
        data class StreamStatus(val status: RemoteStreamStatus) : ParsedMedia()
        data class ScreenFrame(val frame: RemoteScreenFrame) : ParsedMedia()
        data class ScreenStatus(val status: RemoteScreenStatus) : ParsedMedia()
        data class Notification(val notification: MirroredNotification) : ParsedMedia()
        data class MotionAlert(val alert: MotionAlertEvent) : ParsedMedia()
        data class GuardStatus(
            val armed: Boolean,
            val lens: CameraLensOption,
            val message: String
        ) : ParsedMedia()
        data class IntruderAlert(val alert: IntruderAlertEvent) : ParsedMedia()
        data class IntruderStatus(val config: IntruderWatchConfig, val message: String) : ParsedMedia()
        data class AppList(val apps: List<RemoteAppInfo>) : ParsedMedia()
        data class FileDrop(
            val dropId: String,
            val name: String,
            val mimeType: String,
            val isNote: Boolean,
            val sizeBytes: Int,
            val encryptedEnvelope: String,
            val timestampMs: Long
        ) : ParsedMedia()
        data class ClipFrame(
            val clipId: String,
            val frameIndex: Int,
            val totalFrames: Int,
            val source: String,
            val reason: String,
            val lens: CameraLensOption,
            val jpegBytes: ByteArray,
            val capturedAtMs: Long
        ) : ParsedMedia()
        data class DisplayStatus(val state: DisplayKioskState) : ParsedMedia()
        data class FileList(
            val folderLabel: String,
            val files: List<RemoteFileItem>,
            val lanEndpoint: LanEndpointInfo?
        ) : ParsedMedia()
        data class FileChunk(
            val transferId: String,
            val fileName: String,
            val mimeType: String,
            val totalSizeBytes: Long,
            val chunkIndex: Int,
            val totalChunks: Int,
            val encryptedEnvelope: String,
            val timestampMs: Long
        ) : ParsedMedia()
        data class SoundAlert(
            val alertId: String,
            val dbLevel: Int,
            val thresholdDb: Int,
            val capturedAtMs: Long
        ) : ParsedMedia()
        data class PermissionStatus(
            val snapshot: TargetPermissionSnapshot
        ) : ParsedMedia()
    }

    fun parseIntercomChunk(jsonRaw: String, secretPin: String): Pair<String, RemoteAudioChunk>? {
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val id = obj.optString("id").trim()
        val kind = obj.optString("kind")
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")
        if (id.isBlank() || kind != "INTERCOM_CHUNK") return null
        if (!CryptoAuth.isTimestampFresh(ts)) return null
        if (!CryptoAuth.verifyBody(secretPin, "$id|INTERCOM_CHUNK|$ts", sig)) return null
        if (obj.optString("codec", "ULAW8") != "ULAW8") return null
        val rate = obj.optInt("sampleRate", 8000).coerceIn(8000, 16000)
        val b64 = obj.optString("base64")
        if (b64.isBlank() || b64.length > 64_000) return null
        val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
        return id to RemoteAudioChunk(
            seq = obj.optLong("seq", 0L),
            sampleRateHz = rate,
            ulawBytes = bytes,
            capturedAtMs = ts
        )
    }

    fun extractOtpCode(text: String): String? {
        val lower = text.lowercase()
        val hasOtpHint = listOf("code", "otp", "pin", "verify", "verification", "passcode", "token")
            .any { lower.contains(it) }
        if (!hasOtpHint) return null
        val match = Regex("\\b(\\d{4,8})\\b").find(text) ?: return null
        return match.groupValues[1]
    }

    fun parseMedia(jsonRaw: String, secretPin: String): ParsedMedia? {
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val id = obj.optString("id").trim()
        val kind = obj.optString("kind").trim()
        if (id.isBlank() || kind.isBlank()) return null
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")
        val gsig = obj.optString("gsig", "")
        if (!CryptoAuth.isTimestampFresh(ts)) return null
        val verified = CryptoAuth.verifyBody(secretPin, "$id|$kind|$ts", sig) ||
            (gsig.isNotBlank() && CryptoAuth.verifyBody(secretPin, "$id|$kind|$ts", gsig))
        if (!verified) return null

        return when (kind) {
            "PHOTO" -> {
                val b64 = obj.optString("base64")
                if (b64.isBlank()) return null
                val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
                ParsedMedia.Photo(
                    RemoteCapturedPhoto(
                        commandId = id,
                        lens = obj.optString("lens", "BACK"),
                        jpegBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "SHELL" -> ParsedMedia.Shell(
                commandId = id,
                output = obj.optString("output", "")
            )
            "LOCATION" -> {
                val lat = obj.optDouble("lat", Double.NaN)
                val lon = obj.optDouble("lon", Double.NaN)
                val acc = obj.optDouble("acc", 0.0)
                if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                    return null
                }
                val safeAcc = if (acc.isFinite() && acc >= 0.0) acc.toFloat() else 0f
                ParsedMedia.Location(
                    RemoteLocationFix(
                        latitude = lat,
                        longitude = lon,
                        accuracyMeters = safeAcc,
                        provider = obj.optString("provider", "network").take(24),
                        capturedAtMs = ts
                    )
                )
            }
            "VIDEO_FRAME" -> {
                val b64 = obj.optString("base64")
                if (b64.isBlank() || b64.length > 600_000) return null
                val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
                ParsedMedia.VideoFrame(
                    RemoteVideoFrame(
                        seq = obj.optLong("seq", 0L),
                        lens = CameraLensOption.fromRaw(obj.optString("lens", "BACK")),
                        quality = StreamQuality.fromRaw(obj.optString("quality", "LOW")),
                        jpegBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "AUDIO_CHUNK" -> {
                if (obj.optString("codec", "ULAW8") != "ULAW8") return null
                val rate = obj.optInt("sampleRate", 8000).coerceIn(8000, 16000)
                val b64 = obj.optString("base64")
                if (b64.isBlank() || b64.length > 64_000) return null
                val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
                ParsedMedia.AudioChunk(
                    RemoteAudioChunk(
                        seq = obj.optLong("seq", 0L),
                        sampleRateHz = rate,
                        ulawBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "STREAM_STATUS" -> ParsedMedia.StreamStatus(
                RemoteStreamStatus(
                    videoState = StreamVideoState.fromRaw(obj.optString("videoState")),
                    audioState = StreamAudioState.fromRaw(obj.optString("audioState")),
                    lens = CameraLensOption.fromRaw(obj.optString("lens", "BACK")),
                    quality = StreamQuality.fromRaw(obj.optString("quality", "LOW")),
                    message = obj.optString("message", "").take(200),
                    updatedAtMs = ts,
                    autoStopMin = obj.optInt("autoStopMin", 5).coerceIn(0, 60),
                    zoomRatio = obj.optDouble("zoom", 1.0).toFloat().coerceIn(1.0f, 3.0f),
                    noiseCancellation = obj.optBoolean("nc", true)
                )
            )
            "SCREEN_FRAME" -> {
                val b64 = obj.optString("base64")
                if (b64.isBlank() || b64.length > 620_000) return null
                val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
                ParsedMedia.ScreenFrame(
                    RemoteScreenFrame(
                        seq = obj.optLong("seq", 0L),
                        quality = StreamQuality.fromRaw(obj.optString("quality", "LOW")),
                        width = obj.optInt("w", 360).coerceIn(64, 2160),
                        height = obj.optInt("h", 720).coerceIn(64, 2160),
                        jpegBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "SCREEN_STATUS" -> ParsedMedia.ScreenStatus(
                RemoteScreenStatus(
                    videoState = StreamVideoState.fromRaw(obj.optString("videoState")),
                    quality = StreamQuality.fromRaw(obj.optString("quality", "LOW")),
                    needsConsent = obj.optBoolean("needsConsent", false),
                    message = obj.optString("message", "").take(220),
                    updatedAtMs = ts
                )
            )
            "NOTIFICATION_EVENT" -> {
                val title = obj.optString("title", "").take(120)
                val text = obj.optString("text", "").take(260)
                val app = obj.optString("app", obj.optString("pkg", "App")).take(48)
                val key = obj.optString("key", id).take(180)
                val combined = "$title $text"
                val actionsArr = obj.optJSONArray("actions")
                val quickActions = if (actionsArr != null) {
                    buildList {
                        for (i in 0 until minOf(actionsArr.length(), 3)) {
                            val label = actionsArr.optString(i, "").trim().take(24)
                            if (label.isNotBlank()) add(label)
                        }
                    }
                } else emptyList()
                ParsedMedia.Notification(
                    MirroredNotification(
                        id = id,
                        key = key,
                        packageName = obj.optString("pkg", "").take(120),
                        appName = app,
                        title = title,
                        text = text,
                        otpCode = extractOtpCode(combined),
                        postedAtMs = obj.optLong("postedAt", ts),
                        canReply = obj.optBoolean("canReply", false),
                        quickActions = quickActions
                    )
                )
            }
            "SOUND_ALERT" -> ParsedMedia.SoundAlert(
                alertId = id,
                dbLevel = obj.optInt("db", 0).coerceIn(0, 120),
                thresholdDb = obj.optInt("threshold", 78).coerceIn(40, 110),
                capturedAtMs = ts
            )
            "PERMISSION_STATUS" -> ParsedMedia.PermissionStatus(
                TargetPermissionSnapshot(
                    cameraGranted = obj.optBoolean("cam", true),
                    micGranted = obj.optBoolean("mic", true),
                    locationGranted = obj.optBoolean("loc", true),
                    accessibilityEnabled = obj.optBoolean("a11y", false),
                    notificationAccessEnabled = obj.optBoolean("notif", false),
                    updatedAtMs = ts
                )
            )
            "MOTION_ALERT" -> {
                val b64 = obj.optString("base64")
                val bytes = if (b64.isNotBlank() && b64.length <= 600_000) {
                    runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                } else null
                ParsedMedia.MotionAlert(
                    MotionAlertEvent(
                        id = id,
                        scorePct = obj.optInt("score", 0).coerceIn(0, 100),
                        lens = CameraLensOption.fromRaw(obj.optString("lens", "BACK")),
                        jpegBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "GUARD_STATUS" -> ParsedMedia.GuardStatus(
                armed = obj.optBoolean("armed", false),
                lens = CameraLensOption.fromRaw(obj.optString("lens", "BACK")),
                message = obj.optString("message", "").take(200)
            )
            "INTRUDER_ALERT" -> {
                val b64 = obj.optString("base64")
                val bytes = if (b64.isNotBlank() && b64.length <= 600_000) {
                    runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                } else null
                ParsedMedia.IntruderAlert(
                    IntruderAlertEvent(
                        id = id,
                        reason = obj.optString("reason", "INTRUDER").take(64),
                        message = obj.optString("message", "Anti-Theft Watch triggered!").take(220),
                        jpegBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "INTRUDER_STATUS" -> ParsedMedia.IntruderStatus(
                config = IntruderWatchConfig(
                    armed = obj.optBoolean("armed", false),
                    watchCharger = obj.optBoolean("charger", true),
                    watchPickup = obj.optBoolean("pickup", true),
                    captureFrontSnap = obj.optBoolean("snap", true),
                    soundAlarm = obj.optBoolean("alarm", false)
                ),
                message = obj.optString("message", "").take(200)
            )
            "APP_LIST" -> {
                val arr = obj.optJSONArray("apps") ?: return null
                val list = buildList {
                    for (i in 0 until minOf(arr.length(), 80)) {
                        val item = arr.optJSONObject(i) ?: continue
                        val pkg = item.optString("pkg").trim()
                        if (!isValidPackageName(pkg)) continue
                        val label = item.optString("label", pkg).trim().take(48).ifBlank { pkg }
                        add(RemoteAppInfo(label = label, packageName = pkg))
                    }
                }
                ParsedMedia.AppList(list)
            }
            "FILE_DROP" -> {
                val env = obj.optString("envelope", "").trim()
                if (env.isBlank() || env.length > 524_288) return null
                ParsedMedia.FileDrop(
                    dropId = id,
                    name = sanitizeDropFileName(obj.optString("name", "drop.bin")),
                    mimeType = sanitizeDropMimeType(obj.optString("mime", "application/octet-stream")),
                    isNote = obj.optBoolean("isNote", false),
                    sizeBytes = obj.optInt("size", 0).coerceAtLeast(0),
                    encryptedEnvelope = env,
                    timestampMs = ts
                )
            }
            "CLIP_FRAME" -> {
                val clipId = obj.optString("clipId").trim().take(40)
                val b64 = obj.optString("base64")
                if (clipId.isBlank() || b64.isBlank() || b64.length > 600_000) return null
                val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
                ParsedMedia.ClipFrame(
                    clipId = clipId,
                    frameIndex = obj.optInt("idx", 0).coerceIn(0, 10),
                    totalFrames = obj.optInt("total", 4).coerceIn(1, 10),
                    source = obj.optString("source", "MOTION").take(24),
                    reason = obj.optString("reason", "Incident frame").take(80),
                    lens = CameraLensOption.fromRaw(obj.optString("lens", "BACK")),
                    jpegBytes = bytes,
                    capturedAtMs = ts
                )
            }
            "DISPLAY_STATUS" -> ParsedMedia.DisplayStatus(
                DisplayKioskState(
                    brightnessPct = obj.optInt("brightnessPct", 50).coerceIn(0, 100),
                    autoBrightness = obj.optBoolean("autoBrightness", false),
                    canWriteSettings = obj.optBoolean("canWriteSettings", false),
                    dndMode = DndFilterMode.fromRaw(obj.optString("dndMode")),
                    dndPolicyGranted = obj.optBoolean("dndGranted", false),
                    keepAwake = obj.optBoolean("keepAwake", false),
                    updatedAtMs = ts
                )
            )
            "FILE_LIST" -> {
                val arr = obj.optJSONArray("files") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until minOf(arr.length(), 80)) {
                        val f = arr.optJSONObject(i) ?: continue
                        val fid = sanitizeRemoteFileId(f.optString("id"))
                        if (fid.isBlank()) continue
                        add(
                            RemoteFileItem(
                                id = fid,
                                name = sanitizeDropFileName(f.optString("name", "file.bin")),
                                mimeType = sanitizeDropMimeType(f.optString("mime")),
                                sizeBytes = f.optLong("size", 0L).coerceAtLeast(0L),
                                modifiedAtMs = f.optLong("mod", 0L),
                                source = f.optString("src", "SAF").take(16)
                            )
                        )
                    }
                }
                val lanObj = obj.optJSONObject("lan")
                val lan = if (lanObj != null) {
                    val host = lanObj.optString("host").trim()
                    val port = lanObj.optInt("port", 0)
                    val token = lanObj.optString("token").trim()
                    if (host.isNotBlank() && port in 1024..65535 && token.isNotBlank()) {
                        LanEndpointInfo(
                            host = host,
                            port = port,
                            sessionToken = token,
                            expiresAtMs = lanObj.optLong("exp", 0L)
                        )
                    } else null
                } else null
                ParsedMedia.FileList(
                    folderLabel = obj.optString("folder", "Shared Folder").take(64),
                    files = items,
                    lanEndpoint = lan
                )
            }
            "FILE_CHUNK" -> {
                val transferId = obj.optString("transferId").trim().take(40)
                val env = obj.optString("envelope", "").trim()
                if (transferId.isBlank() || env.isBlank() || env.length > 524_288) return null
                val totalChunks = obj.optInt("total", 1).coerceIn(1, 200)
                val idx = obj.optInt("idx", 0).coerceIn(0, totalChunks - 1)
                ParsedMedia.FileChunk(
                    transferId = transferId,
                    fileName = sanitizeDropFileName(obj.optString("name", "transfer.bin")),
                    mimeType = sanitizeDropMimeType(obj.optString("mime")),
                    totalSizeBytes = obj.optLong("totalSize", 0L).coerceAtLeast(0L),
                    chunkIndex = idx,
                    totalChunks = totalChunks,
                    encryptedEnvelope = env,
                    timestampMs = ts
                )
            }
            else -> null
        }
    }

    fun buildRulesSyncPayload(rules: List<SmartAutomationRule>): String {
        val arr = JSONArray()
        rules.take(20).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name.take(40))
                    put("enabled", r.enabled)
                    put("trigger", r.trigger.name)
                    put("threshold", r.thresholdValue)
                    put("window", r.scheduleWindow.take(16))
                    put("thenAction", r.thenAction.name)
                    put("cooldownMin", r.cooldownMinutes.coerceIn(1, 180))
                }
            )
        }
        return JSONObject().apply {
            put("rules", arr)
        }.toString()
    }

    fun parseRulesSyncPayload(raw: String?): List<SmartAutomationRule>? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        val arr = runCatching {
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONObject(trimmed).optJSONArray("rules")
            }
        }.getOrNull() ?: return null
        return buildList {
            for (i in 0 until minOf(arr.length(), 20)) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim().take(40)
                if (name.length < 2) continue
                val id = obj.optString("id").trim().take(32).ifBlank { "rule_${i + 1}" }
                val trigger = AutomationTrigger.fromRaw(obj.optString("trigger"))
                val thenAction = AutomationThenAction.fromRaw(obj.optString("thenAction"))
                val threshold = obj.optInt("threshold", 15).coerceIn(1, 95)
                val window = obj.optString("window", "23:00-07:00").trim().take(16)
                    .ifBlank { "23:00-07:00" }
                val cooldown = obj.optInt("cooldownMin", 5).coerceIn(1, 180)
                add(
                    SmartAutomationRule(
                        id = id,
                        name = name,
                        enabled = obj.optBoolean("enabled", true),
                        trigger = trigger,
                        thresholdValue = threshold,
                        scheduleWindow = window,
                        thenAction = thenAction,
                        cooldownMinutes = cooldown
                    )
                )
            }
        }
    }

    internal fun isScheduleWindowActive(window: String, nowHour: Int, nowMinute: Int): Boolean {
        val parts = window.trim().split("-")
        if (parts.size != 2) return false
        val start = parts[0].trim().split(":")
        val end = parts[1].trim().split(":")
        if (start.size != 2 || end.size != 2) return false
        val sh = start[0].toIntOrNull() ?: return false
        val sm = start[1].toIntOrNull() ?: return false
        val eh = end[0].toIntOrNull() ?: return false
        val em = end[1].toIntOrNull() ?: return false
        if (sh !in 0..23 || eh !in 0..23 || sm !in 0..59 || em !in 0..59) return false
        return BackupCrypto.isInNightWindow(nowHour, nowMinute, sh, sm, eh, em)
    }

    internal fun shouldTriggerAutomationRule(
        rule: SmartAutomationRule,
        batteryPct: Int,
        charging: Boolean,
        wasCharging: Boolean?,
        tempC: Float,
        nowHour: Int,
        nowMinute: Int,
        nowMs: Long,
        lastFiredMs: Long
    ): Boolean {
        if (!rule.enabled) return false
        val cooldownMs = rule.cooldownMinutes.coerceIn(1, 180) * 60_000L
        if (lastFiredMs > 0L && (nowMs - lastFiredMs) < cooldownMs) return false
        return when (rule.trigger) {
            AutomationTrigger.BATTERY_BELOW -> !charging && batteryPct in 1..rule.thresholdValue.coerceIn(5, 95)
            AutomationTrigger.CHARGER_UNPLUGGED -> wasCharging == true && !charging
            AutomationTrigger.CHARGER_PLUGGED -> wasCharging == false && charging
            AutomationTrigger.TEMP_ABOVE -> tempC > 0f && tempC >= rule.thresholdValue.coerceIn(30, 80).toFloat()
            AutomationTrigger.SCHEDULE_WINDOW -> isScheduleWindowActive(rule.scheduleWindow, nowHour, nowMinute)
        }
    }

    internal fun validateTelemetryAlert(
        sample: TelemetrySample,
        config: TelemetryAlertConfig
    ): String? {
        if (!config.enabled) return null
        if (sample.tempC > 0f && sample.tempC >= config.thermalThresholdC) {
            return String.format(
                Locale.US,
                "Thermal Alert: %.1f°C (≥ %.1f°C threshold)",
                sample.tempC,
                config.thermalThresholdC
            )
        }
        if (sample.batteryPct in 1..config.lowBatteryThresholdPct.coerceIn(5, 50)) {
            return "Low Battery Alert: ${sample.batteryPct}% (≤ ${config.lowBatteryThresholdPct}% threshold)"
        }
        return null
    }

    fun isActionAllowedForScope(action: RemoteAction, scope: AccessScopeProfile): Boolean {
        return when (scope) {
            AccessScopeProfile.ADMIN -> true
            AccessScopeProfile.MONITOR_ONLY -> action in MONITOR_ONLY_ACTIONS
            AccessScopeProfile.STANDARD -> action !in STANDARD_RESTRICTED_ACTIONS
        }
    }

    fun computePathDistanceMeters(fixes: List<RemoteLocationFix>): Double {
        if (fixes.size < 2) return 0.0
        var total = 0.0
        for (i in 1 until fixes.size) {
            val prev = fixes[i - 1]
            val curr = fixes[i]
            total += haversineMeters(prev.latitude, prev.longitude, curr.latitude, curr.longitude)
        }
        return total
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1.0 - a))
        return r * c
    }

    private val MONITOR_ONLY_ACTIONS = setOf(
        RemoteAction.PING,
        RemoteAction.LOCATE_PING,
        RemoteAction.CAMERA_SNAP,
        RemoteAction.STREAM_START,
        RemoteAction.STREAM_STOP,
        RemoteAction.STREAM_ZOOM,
        RemoteAction.STREAM_NC,
        RemoteAction.CLIPBOARD_PULL,
        RemoteAction.APP_LIST,
        RemoteAction.BROWSE_FILES,
        RemoteAction.FILE_PULL,
        RemoteAction.DISPLAY_STATUS,
        RemoteAction.SCREEN_START,
        RemoteAction.SCREEN_STOP,
        RemoteAction.SHELL_EXEC
    )

    private val STANDARD_RESTRICTED_ACTIONS = setOf(
        RemoteAction.PIN_ROTATE,
        RemoteAction.NAV_LOCK,
        RemoteAction.CALL_DIAL,
        RemoteAction.SMS_COMPOSE,
        RemoteAction.OPEN_URL,
        RemoteAction.APP_LAUNCH,
        RemoteAction.RULES_SYNC,
        RemoteAction.SCREEN_TOUCH,
        RemoteAction.SCREEN_SWIPE,
        RemoteAction.SCREEN_TYPE,
        RemoteAction.SCREEN_KEY,
        RemoteAction.NOTIF_REPLY,
        RemoteAction.NOTIF_ACTION,
        RemoteAction.SOUND_GUARD
    )
}
