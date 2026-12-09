package com.example.mqtt

import android.util.Base64
import com.example.model.CameraLensOption
import com.example.model.CommandStatus
import com.example.model.NetworkTransport
import com.example.model.RemoteAction
import com.example.model.RemoteAudioChunk
import com.example.model.RemoteCapturedPhoto
import com.example.model.RemoteLocationFix
import com.example.model.RemoteStreamStatus
import com.example.model.RemoteVideoFrame
import com.example.model.RingerModeOption
import com.example.model.StreamAudioState
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.model.TargetTelemetrySnapshot
import org.json.JSONObject

object PulseTopics {
    private const val PREFIX = "pulselink/v1"

    fun presence(deviceId: String): String = "$PREFIX/$deviceId/presence"
    fun command(deviceId: String): String = "$PREFIX/$deviceId/cmd"
    fun ack(deviceId: String): String = "$PREFIX/$deviceId/ack"
    fun telemetry(deviceId: String): String = "$PREFIX/$deviceId/telemetry"
    fun media(deviceId: String): String = "$PREFIX/$deviceId/media"

    fun buildPresenceJson(deviceId: String, status: String, source: String): String {
        return JSONObject().apply {
            put("deviceId", deviceId)
            put("status", status)
            put("source", source)
            put("ts", System.currentTimeMillis())
        }.toString()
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
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$commandId|LOCATION|$ts")
        return JSONObject().apply {
            put("id", commandId)
            put("kind", "LOCATION")
            put("lat", location.latitude)
            put("lon", location.longitude)
            put("acc", location.accuracyMeters.toDouble())
            put("provider", location.provider)
            put("ts", ts)
            put("sig", sig)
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
            put("message", status.message.take(200))
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedTelemetryJson(
        deviceId: String,
        displayName: String,
        snapshot: TargetTelemetrySnapshot,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val canonical = "$deviceId|$displayName|${snapshot.batteryPct}|${snapshot.charging}|${snapshot.networkTransport.name}|${snapshot.torchOn}|${snapshot.volumePct}|${snapshot.ringing}|${snapshot.ringerMode.name}|${snapshot.accessibilityEnabled}|$ts"
        val sig = CryptoAuth.signBody(secretPin, canonical)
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
            put("ts", ts)
            put("sig", sig)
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
        ts: Long,
        sig: String
    ): Boolean {
        if (expectedDeviceId != null && deviceId != expectedDeviceId) return false
        val canonical = "$deviceId|$displayName|$batteryPct|$charging|$network|$torchOn|$volumePct|$ringing|$ringerModeRaw|$accessibilityEnabled|$ts"
        return CryptoAuth.verifyBody(secretPin, canonical, sig)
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
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")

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
                ts = ts,
                sig = sig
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
            updatedAtMs = ts
        )
    }

    sealed class ParsedMedia {
        data class Photo(val photo: RemoteCapturedPhoto) : ParsedMedia()
        data class Shell(val commandId: String, val output: String) : ParsedMedia()
        data class Location(val fix: RemoteLocationFix) : ParsedMedia()
        data class VideoFrame(val frame: RemoteVideoFrame) : ParsedMedia()
        data class AudioChunk(val chunk: RemoteAudioChunk) : ParsedMedia()
        data class StreamStatus(val status: RemoteStreamStatus) : ParsedMedia()
    }

    fun parseMedia(jsonRaw: String, secretPin: String): ParsedMedia? {
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val id = obj.optString("id")
        val kind = obj.optString("kind")
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")
        if (!CryptoAuth.isTimestampFresh(ts)) return null
        if (!CryptoAuth.verifyBody(secretPin, "$id|$kind|$ts", sig)) return null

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
                    updatedAtMs = ts
                )
            )
            else -> null
        }
    }
}
