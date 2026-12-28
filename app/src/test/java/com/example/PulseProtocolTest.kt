package com.example

import com.example.data.AuditLogExporter
import com.example.data.BackupCrypto
import com.example.data.PairingStore
import com.example.model.AccessScopeProfile
import com.example.model.CameraLensOption
import com.example.model.CommandRecord
import com.example.model.CommandStatus
import com.example.model.ConnectionEventRecord
import com.example.model.ConnectionEventType
import com.example.model.DeviceRole
import com.example.model.DndFilterMode
import com.example.model.GuardSensitivity
import com.example.model.GuestAccessConfig
import com.example.model.NetworkTransport
import com.example.model.PersistentStoreSnapshot
import com.example.model.RemoteAction
import com.example.model.RemoteLocationFix
import com.example.model.SavedTargetDevice
import com.example.model.StreamAudioState
import com.example.model.StreamAutoStopOption
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.model.TelemetrySample
import com.example.mqtt.CryptoAuth
import com.example.mqtt.G711UlawCodec
import com.example.mqtt.LiveAudioNoiseReducer
import com.example.mqtt.MqttTopicSubscription
import com.example.mqtt.MqttWebSocketClient
import com.example.mqtt.MqttWillConfig
import com.example.mqtt.PulseTopics
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class PulseProtocolTest {

    @Test
    fun mqttConnectPacket_setsPersistentSessionAndRetainedLwtFlags() {
        val client = MqttWebSocketClient()
        val packet = client.encodeConnectPacket(
            clientId = "pl_tgt_PL-12345678",
            cleanSession = false,
            keepAliveSec = 30,
            will = MqttWillConfig(
                topic = "pulselink/v1/PL-12345678/presence",
                message = "{\"status\":\"OFFLINE\"}",
                qos = 1,
                retain = true
            )
        )

        // Byte 0: CONNECT packet type (0x10)
        assertEquals(0x10.toByte(), packet[0])

        // Locate Variable Header ("MQTT" length-prefixed starts right after Remaining Length)
        var idx = 1
        while ((packet[idx].toInt() and 0x80) != 0) idx++
        idx++

        // Protocol Name "MQTT"
        assertEquals(0x00.toByte(), packet[idx])
        assertEquals(0x04.toByte(), packet[idx + 1])
        assertEquals('M'.code.toByte(), packet[idx + 2])
        assertEquals('Q'.code.toByte(), packet[idx + 3])
        assertEquals('T'.code.toByte(), packet[idx + 4])
        assertEquals('T'.code.toByte(), packet[idx + 5])

        // Protocol Level 4 (MQTT 3.1.1)
        assertEquals(0x04.toByte(), packet[idx + 6])

        // Connect Flags: cleanSession=false (0), willFlag=1 (0x04), willQoS=1 (0x08), willRetain=1 (0x20)
        val connectFlags = packet[idx + 7].toInt() and 0xFF
        assertEquals(0x04 or 0x08 or 0x20, connectFlags)
        assertEquals(0, connectFlags and 0x02)
    }

    @Test
    fun mqttSubscribeAndPublishPackets_encodeExpectedHeaders() {
        val client = MqttWebSocketClient()
        val sub = client.encodeSubscribePacket(
            packetId = 42,
            subscriptions = listOf(MqttTopicSubscription("pulselink/v1/PL-TEST/cmd", qos = 1))
        )
        assertEquals(0x82.toByte(), sub[0])

        val pub = client.encodePublishPacket(
            topic = "pulselink/v1/PL-TEST/presence",
            message = "{\"status\":\"ONLINE\"}",
            qos = 1,
            retain = true,
            packetId = 7
        )
        // 0x30 | QoS 1 (0x02) | Retain (0x01) = 0x33
        assertEquals(0x33.toByte(), pub[0])
    }

    @Test
    fun hmacAuth_verifiesValidSignatureAndRejectsTampering() {
        val pin = "492817"
        val sig = CryptoAuth.signCommand(pin, "cmd-1", "TORCH_ON", "", 1700000000L)
        assertTrue(CryptoAuth.verifyCommandSignature(pin, "cmd-1", "TORCH_ON", "", 1700000000L, sig))
        assertFalse(CryptoAuth.verifyCommandSignature("000000", "cmd-1", "TORCH_ON", "", 1700000000L, sig))
        assertFalse(CryptoAuth.verifyCommandSignature(pin, "cmd-1", "OPEN_URL", "https://evil.example", 1700000000L, sig))
    }

    @Test
    fun topicsAndCredentialGenerators_followExpectedFormat() {
        val id = PairingStore.generateDeviceId()
        val pin = PairingStore.generateSecretPin()
        assertTrue(id.startsWith("PL-"))
        assertEquals(11, id.length)
        assertEquals(12, pin.length)
        assertTrue(pin.all { it.isLetterOrDigit() })
        assertEquals("PL-ABC_12", PairingStore.sanitizeDeviceId(" PL-ABC_12!@# "))
        assertEquals("pulselink/v1/$id/presence", PulseTopics.presence(id))
        assertEquals("pulselink/v1/$id/cmd", PulseTopics.command(id))
        assertEquals("pulselink/v1/$id/ack", PulseTopics.ack(id))
        assertEquals("pulselink/v1/$id/telemetry", PulseTopics.telemetry(id))
        assertEquals("pulselink/v1/$id/media", PulseTopics.media(id))
        assertEquals(com.example.model.RingerModeOption.SILENT, com.example.model.RingerModeOption.fromRaw("silent"))
        assertEquals(com.example.model.RemoteAction.CAMERA_SNAP, com.example.model.RemoteAction.fromRaw("CAMERA_SNAP"))
        assertEquals(com.example.model.RemoteAction.LOCATE_PING, com.example.model.RemoteAction.fromRaw("LOCATE_PING"))
    }

    @Test
    fun signedLocationPayload_verifiesHmacAndRejectsTamperedCoords() {
        val pin = "A9K2M7P4R8T3"
        val now = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(pin, "cmd-loc-1|LOCATION|$now")
        assertTrue(CryptoAuth.verifyBody(pin, "cmd-loc-1|LOCATION|$now", sig))
        assertFalse(CryptoAuth.verifyBody("WRONGPIN1234", "cmd-loc-1|LOCATION|$now", sig))
        assertFalse(CryptoAuth.verifyBody(pin, "cmd-loc-1|PHOTO|$now", sig))
    }

    @Test
    fun replayTimestampWindow_blocksExpiredAndFutureCommands() {
        val now = 1_700_000_000_000L
        assertTrue(CryptoAuth.isTimestampFresh(now, nowMs = now))
        assertTrue(CryptoAuth.isTimestampFresh(now - 120_000L, nowMs = now))
        assertFalse(CryptoAuth.isTimestampFresh(now - 301_000L, nowMs = now))
        assertFalse(CryptoAuth.isTimestampFresh(now + 301_000L, nowMs = now))
        assertFalse(CryptoAuth.isTimestampFresh(0L, nowMs = now))
    }

    @Test
    fun g711UlawCodec_roundTripsPcm16WithinExpectedQuantizationError() {
        val input = shortArrayOf(0, 120, -120, 1500, -1500, 12000, -12000, 30000, -30000)
        val encoded = G711UlawCodec.encodePcm16ToUlaw(input)
        assertEquals(input.size, encoded.size)
        val decoded = G711UlawCodec.decodeUlawToPcm16(encoded)
        assertEquals(input.size, decoded.size)
        // G.711 mu-law quantization stays well within 3% on loud speech signals
        for (i in input.indices) {
            val orig = input[i].toInt()
            val tol = maxOf(64, (abs(orig) * 0.04).toInt())
            assertTrue("Sample $orig decoded as ${decoded[i]}", abs(orig - decoded[i].toInt()) <= tol)
        }
    }

    @Test
    fun liveStreamModelsAndHmacBodies_parseAndVerifyCleanly() {
        assertEquals(RemoteAction.STREAM_START, RemoteAction.fromRaw("start_live_stream"))
        assertEquals(RemoteAction.STREAM_STOP, RemoteAction.fromRaw("stop_live_stream"))
        assertEquals(RemoteAction.STREAM_START, RemoteAction.fromRaw("STREAM_START"))
        assertEquals(RemoteAction.STREAM_STOP, RemoteAction.fromRaw("STREAM_STOP"))
        assertEquals(CameraLensOption.FRONT, CameraLensOption.fromRaw("front"))
        assertEquals(CameraLensOption.BACK, CameraLensOption.fromRaw("unexpected"))
        assertEquals(StreamQuality.MEDIUM, StreamQuality.fromRaw("medium"))
        assertEquals(StreamQuality.LOW, StreamQuality.fromRaw(null))
        assertEquals(StreamVideoState.STREAMING, StreamVideoState.fromRaw("STREAMING"))
        assertEquals(StreamAudioState.DENIED, StreamAudioState.fromRaw("DENIED"))

        val pin = "A9K2M7P4R8T3"
        val ts = System.currentTimeMillis()
        val vfSig = CryptoAuth.signBody(pin, "vf_1|VIDEO_FRAME|$ts")
        val acSig = CryptoAuth.signBody(pin, "ac_1|AUDIO_CHUNK|$ts")
        val ssSig = CryptoAuth.signBody(pin, "ss_1|STREAM_STATUS|$ts")
        assertTrue(CryptoAuth.verifyBody(pin, "vf_1|VIDEO_FRAME|$ts", vfSig))
        assertTrue(CryptoAuth.verifyBody(pin, "ac_1|AUDIO_CHUNK|$ts", acSig))
        assertTrue(CryptoAuth.verifyBody(pin, "ss_1|STREAM_STATUS|$ts", ssSig))
        assertFalse(CryptoAuth.verifyBody("WRONGPIN1234", "ac_1|AUDIO_CHUNK|$ts", acSig))
    }

    @Test
    fun g711UlawCodec_handlesEmptyAndExtremePcmBoundariesCleanly() {
        assertEquals(0, G711UlawCodec.encodePcm16ToUlaw(shortArrayOf()).size)
        assertEquals(0, G711UlawCodec.decodeUlawToPcm16(byteArrayOf()).size)
        val extremes = shortArrayOf(Short.MIN_VALUE, Short.MAX_VALUE, -32767, 32767, 0)
        val encoded = G711UlawCodec.encodePcm16ToUlaw(extremes)
        assertEquals(extremes.size, encoded.size)
        val decoded = G711UlawCodec.decodeUlawToPcm16(encoded)
        assertEquals(extremes.size, decoded.size)
        assertTrue(decoded[0] < -30000)
        assertTrue(decoded[1] > 30000)
    }

    @Test
    fun mqttPublishPacket_encodesQos0MediaAndUnicodePayloadCleanly() {
        val client = MqttWebSocketClient()
        val msg = "{\"kind\":\"SHELL\",\"output\":\"✓ Connected\"}"
        val pkt = client.encodePublishPacket(
            topic = "pulselink/v1/PL-TEST1234/media",
            message = msg,
            qos = 0,
            retain = false,
            packetId = 0
        )
        // QoS 0, retain=false -> header byte 0x30
        assertEquals(0x30.toByte(), pkt[0])
        assertTrue(pkt.size > msg.toByteArray().size)
    }

    @Test
    fun mqttFrameValidation_rejectsOversizedAndMalformedVarIntFrames() {
        val client = MqttWebSocketClient()
        // Valid minimal PINGRESP (0xD0, 0x00)
        assertTrue(client.validateIncomingFrameForTest(byteArrayOf(0xD0.toByte(), 0x00)))
        // Oversized remainingLength (> 2 MB): 0x80 0x80 0x80 0x02 = 4,194,304 bytes
        assertFalse(
            client.validateIncomingFrameForTest(
                byteArrayOf(0x30, 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x02)
            )
        )
        // Malformed 4+ continuation bits varint
        assertFalse(
            client.validateIncomingFrameForTest(
                byteArrayOf(0x30, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x01)
            )
        )
    }

    @Test
    fun telemetryParser_enforcesDeviceIdAndHmacBinding() {
        val deviceId = "PL-AUDIT123"
        val pin = "A9K2M7P4R8T3"
        val ts = System.currentTimeMillis()
        val canonical = "$deviceId|TestPhone|88|false|WIFI|false|60|false|NORMAL|false|12400|42|345|$ts"
        val sig = CryptoAuth.signBody(pin, canonical)
        assertTrue(
            PulseTopics.verifyTelemetryFields(
                secretPin = pin,
                expectedDeviceId = deviceId,
                deviceId = deviceId,
                displayName = "TestPhone",
                batteryPct = 88,
                charging = false,
                network = "WIFI",
                torchOn = false,
                volumePct = 60,
                ringing = false,
                ringerModeRaw = "NORMAL",
                accessibilityEnabled = false,
                storageFreeMb = 12400,
                ramFreePct = 42,
                batteryTempTenthsC = 345,
                ts = ts,
                sig = sig
            )
        )
        assertFalse(
            PulseTopics.verifyTelemetryFields(
                secretPin = pin,
                expectedDeviceId = "PL-OTHER999",
                deviceId = deviceId,
                displayName = "TestPhone",
                batteryPct = 88,
                charging = false,
                network = "WIFI",
                torchOn = false,
                volumePct = 60,
                ringing = false,
                ringerModeRaw = "NORMAL",
                accessibilityEnabled = false,
                storageFreeMb = 12400,
                ramFreePct = 42,
                batteryTempTenthsC = 345,
                ts = ts,
                sig = sig
            )
        )
    }

    @Test
    fun pack2And3Models_autoStopCyclingActionsAndIntercomTopicWork() {
        val id = "PL-PACK23"
        assertEquals("pulselink/v1/$id/intercom", PulseTopics.intercom(id))

        assertEquals(StreamAutoStopOption.TEN_MIN, StreamAutoStopOption.FIVE_MIN.next())
        assertEquals(StreamAutoStopOption.THREE_MIN, StreamAutoStopOption.TEN_MIN.next())
        assertEquals(StreamAutoStopOption.OFF, StreamAutoStopOption.THREE_MIN.next())
        assertEquals(StreamAutoStopOption.FIVE_MIN, StreamAutoStopOption.OFF.next())
        assertEquals(StreamAutoStopOption.OFF, StreamAutoStopOption.fromMinutes(0))
        assertEquals(StreamAutoStopOption.FIVE_MIN, StreamAutoStopOption.fromMinutes(99))

        assertEquals(RemoteAction.GUARD_MODE, RemoteAction.fromRaw("GUARD_MODE"))
        assertEquals(RemoteAction.NOTIF_DISMISS, RemoteAction.fromRaw("notif_dismiss"))
        assertEquals(RemoteAction.WAKE_SCREEN, RemoteAction.fromRaw("WAKE_SCREEN"))
        assertEquals(RemoteAction.WAKE_SCREEN, RemoteAction.fromRaw("wake_screen"))
        val wakeSig = CryptoAuth.signCommand("A9K2M7P4R8T3", "cmd-wake-1", RemoteAction.WAKE_SCREEN.name, "", 1700000000L)
        assertTrue(CryptoAuth.verifyCommandSignature("A9K2M7P4R8T3", "cmd-wake-1", RemoteAction.WAKE_SCREEN.name, "", 1700000000L, wakeSig))
        assertEquals(ConnectionEventType.MOTION_DETECTED, ConnectionEventType.fromRaw("MOTION_DETECTED"))
    }

    @Test
    fun extractOtpCode_requiresKeywordAndExtracts4To8DigitCode() {
        assertEquals("482910", PulseTopics.extractOtpCode("Your verification code is 482910. Do not share."))
        assertEquals("9104", PulseTopics.extractOtpCode("OTP: 9104 valid for 5 minutes"))
        assertEquals("12345678", PulseTopics.extractOtpCode("Security token 12345678 requested"))
        assertNull(PulseTopics.extractOtpCode("Meeting at 2026 room 1042 tomorrow"))
        assertNull(PulseTopics.extractOtpCode("Code expires soon without digits"))
    }

    @Test
    fun pack2And3MediaHmacBodies_verifyAndRejectWrongPins() {
        val pin = "A9K2M7P4R8T3"
        val ts = System.currentTimeMillis()
        val icSig = CryptoAuth.signBody(pin, "ic_1|INTERCOM_CHUNK|$ts")
        val notifSig = CryptoAuth.signBody(pin, "nf_1|NOTIFICATION_EVENT|$ts")
        val motionSig = CryptoAuth.signBody(pin, "mg_1|MOTION_ALERT|$ts")
        val guardSig = CryptoAuth.signBody(pin, "gs_1|GUARD_STATUS|$ts")

        assertTrue(CryptoAuth.verifyBody(pin, "ic_1|INTERCOM_CHUNK|$ts", icSig))
        assertTrue(CryptoAuth.verifyBody(pin, "nf_1|NOTIFICATION_EVENT|$ts", notifSig))
        assertTrue(CryptoAuth.verifyBody(pin, "mg_1|MOTION_ALERT|$ts", motionSig))
        assertTrue(CryptoAuth.verifyBody(pin, "gs_1|GUARD_STATUS|$ts", guardSig))

        assertFalse(CryptoAuth.verifyBody("WRONGPIN1234", "ic_1|INTERCOM_CHUNK|$ts", icSig))
        assertFalse(CryptoAuth.verifyBody(pin, "mg_1|MOTION_ALERT|${ts + 1}", motionSig))
    }

    @Test
    fun signedPresence_verifiesHmacAndEnforcesLiveFreshness() {
        val deviceId = "PL-PRES123"
        val pin = "A9K2M7P4R8T3"
        val now = 1_700_000_000_000L
        val onlineSig = CryptoAuth.signBody(pin, "$deviceId|ONLINE|TARGET|$now")
        assertTrue(
            PulseTopics.verifyPresenceFields(
                secretPin = pin,
                expectedDeviceId = deviceId,
                deviceId = deviceId,
                status = "ONLINE",
                source = "TARGET",
                ts = now,
                sig = onlineSig,
                nowMs = now
            )
        )
        assertFalse(
            PulseTopics.verifyPresenceFields(
                secretPin = "WRONGPIN1234",
                expectedDeviceId = deviceId,
                deviceId = deviceId,
                status = "ONLINE",
                source = "TARGET",
                ts = now,
                sig = onlineSig,
                nowMs = now
            )
        )
        assertFalse(
            PulseTopics.verifyPresenceFields(
                secretPin = pin,
                expectedDeviceId = "PL-OTHER",
                deviceId = deviceId,
                status = "ONLINE",
                source = "TARGET",
                ts = now,
                sig = onlineSig,
                nowMs = now
            )
        )
        assertFalse(
            PulseTopics.verifyPresenceFields(
                secretPin = pin,
                expectedDeviceId = deviceId,
                deviceId = deviceId,
                status = "ONLINE",
                source = "TARGET",
                ts = now,
                sig = onlineSig,
                nowMs = now + 400_000L
            )
        )

        val lwtTs = now - 3_600_000L
        val lwtSig = CryptoAuth.signBody(pin, "$deviceId|OFFLINE|LWT|$lwtTs")
        assertTrue(
            PulseTopics.verifyPresenceFields(
                secretPin = pin,
                expectedDeviceId = deviceId,
                deviceId = deviceId,
                status = "OFFLINE",
                source = "LWT",
                ts = lwtTs,
                sig = lwtSig,
                nowMs = now
            )
        )
        assertFalse(
            PulseTopics.verifyPresenceFields(
                secretPin = pin,
                expectedDeviceId = deviceId,
                deviceId = deviceId,
                status = "ONLINE",
                source = "LWT",
                ts = lwtTs,
                sig = lwtSig,
                nowMs = now
            )
        )
    }

    @Test
    fun customWssBrokerValidator_blocksCleartextAndInvalidUris() {
        assertEquals(
            "wss://mqtt.example.com:8884/ws",
            PairingStore.normalizeWssBrokerUrl("  wss://mqtt.example.com:8884/ws ")
        )
        assertEquals(
            "wss://broker.example.org/mqtt",
            PairingStore.normalizeWssBrokerUrl("wss://broker.example.org")
        )
        assertNull(PairingStore.normalizeWssBrokerUrl("ws://broker.example.org:8083/mqtt"))
        assertNull(PairingStore.normalizeWssBrokerUrl("https://broker.example.org/mqtt"))
        assertNull(PairingStore.normalizeWssBrokerUrl("wss://user:pass@broker.example.org/mqtt"))
        assertNull(PairingStore.normalizeWssBrokerUrl("wss://bad host.org/mqtt"))
        assertNull(PairingStore.normalizeWssBrokerUrl(""))

        assertEquals(3, PairingStore.PUBLIC_BROKER_PRESETS.size)
        PairingStore.PUBLIC_BROKER_PRESETS.forEach { (_, url) ->
            assertEquals(url, PairingStore.normalizeWssBrokerUrl(url))
        }
    }

    @Test
    fun proGuardAndZoomActions_parseAndSignCleanly() {
        assertEquals(RemoteAction.STREAM_ZOOM, RemoteAction.fromRaw("STREAM_ZOOM"))
        assertEquals(RemoteAction.STREAM_ZOOM, RemoteAction.fromRaw("stream_zoom"))
        assertEquals(GuardSensitivity.HIGH, GuardSensitivity.fromRaw("high"))
        assertEquals(GuardSensitivity.LOW, GuardSensitivity.fromRaw("LOW"))
        assertEquals(GuardSensitivity.MEDIUM, GuardSensitivity.fromRaw("unknown"))
        assertTrue(GuardSensitivity.HIGH.pixelDeltaThreshold < GuardSensitivity.MEDIUM.pixelDeltaThreshold)
        assertTrue(GuardSensitivity.MEDIUM.pixelDeltaThreshold < GuardSensitivity.LOW.pixelDeltaThreshold)

        val pin = "A9K2M7P4R8T3"
        val ts = 1_700_000_000_000L
        val zoomPayload = "{\"zoom\":2.0}"
        val zoomSig = CryptoAuth.signCommand(pin, "cmd-z-1", RemoteAction.STREAM_ZOOM.name, zoomPayload, ts)
        assertTrue(CryptoAuth.verifyCommandSignature(pin, "cmd-z-1", RemoteAction.STREAM_ZOOM.name, zoomPayload, ts, zoomSig))

        val guardPayload = "{\"enabled\":true,\"lens\":\"BACK\",\"sensitivity\":\"HIGH\",\"siren\":true,\"nightFlash\":true}"
        val guardSig = CryptoAuth.signCommand(pin, "cmd-g-1", RemoteAction.GUARD_MODE.name, guardPayload, ts)
        assertTrue(CryptoAuth.verifyCommandSignature(pin, "cmd-g-1", RemoteAction.GUARD_MODE.name, guardPayload, ts, guardSig))
    }

    @Test
    fun encryptedBackup_roundTripsAndRejectsWrongPassphrase() {
        val sampleJson = "{\"v\":1,\"targets\":[{\"deviceId\":\"PL-BKUP12\",\"secretPin\":\"A9K2M7P4R8T3\"}]}"
        val enc = BackupCrypto.encryptJsonPayload(sampleJson, "StrongPass#2026")
        assertTrue(enc.isSuccess)
        val envelope = enc.getOrThrow()
        assertTrue(envelope.startsWith(BackupCrypto.BACKUP_PREFIX))

        val dec = BackupCrypto.decryptJsonPayload(envelope, "StrongPass#2026")
        assertTrue(dec.isSuccess)
        assertEquals(sampleJson, dec.getOrThrow())

        // Wrong passphrase must fail GCM authentication
        assertTrue(BackupCrypto.decryptJsonPayload(envelope, "WrongPass#2026").isFailure)

        // Short passphrase rejected
        assertTrue(BackupCrypto.encryptJsonPayload(sampleJson, "short").isFailure)

        // Tampered envelope rejected
        val tampered = envelope.dropLast(4) + "AAAA"
        assertTrue(BackupCrypto.decryptJsonPayload(tampered, "StrongPass#2026").isFailure)
    }

    @Test
    fun haversineAndNightSchedule_computeExpectedBounds() {
        // Same point = 0m
        assertEquals(0.0, BackupCrypto.haversineMeters(24.8607, 67.0011, 24.8607, 67.0011), 0.1)
        // ~1 degree latitude ~= 111.19 km
        val dist = BackupCrypto.haversineMeters(0.0, 0.0, 1.0, 0.0)
        assertTrue("Expected ~111km, got $dist", dist in 110_000.0..112_500.0)

        // Overnight window 23:00 -> 07:00
        assertTrue(BackupCrypto.isInNightWindow(23, 30, 23, 0, 7, 0))
        assertTrue(BackupCrypto.isInNightWindow(2, 15, 23, 0, 7, 0))
        assertFalse(BackupCrypto.isInNightWindow(7, 0, 23, 0, 7, 0))
        assertFalse(BackupCrypto.isInNightWindow(14, 0, 23, 0, 7, 0))

        // Same-day window 09:00 -> 17:00
        assertTrue(BackupCrypto.isInNightWindow(12, 0, 9, 0, 17, 0))
        assertFalse(BackupCrypto.isInNightWindow(18, 0, 9, 0, 17, 0))
    }

    @Test
    fun guardNightFlashAndNewTimelineEvents_parseCleanly() {
        assertEquals(ConnectionEventType.LOW_BATTERY_PANIC, ConnectionEventType.fromRaw("LOW_BATTERY_PANIC"))
        assertEquals(ConnectionEventType.GEOFENCE_ALERT, ConnectionEventType.fromRaw("GEOFENCE_ALERT"))
        val pin = "A9K2M7P4R8T3"
        val ts = 1_700_000_000_000L
        val payload = "{\"enabled\":true,\"lens\":\"BACK\",\"sensitivity\":\"MEDIUM\",\"siren\":false,\"nightFlash\":true}"
        val sig = CryptoAuth.signCommand(pin, "cmd-nf-1", RemoteAction.GUARD_MODE.name, payload, ts)
        assertTrue(CryptoAuth.verifyCommandSignature(pin, "cmd-nf-1", RemoteAction.GUARD_MODE.name, payload, ts, sig))
    }

    @Test
    fun pinGcmFileDrop_roundTripsBinaryAndTextAndRejectsWrongPin() {
        val pin = "A9K2M7P4R8T3"
        val secretPayload = byteArrayOf(0x01, 0x02, 0x7F, -1, 0x42, 0x55) + "Confidential Note".encodeToByteArray()
        val enc = BackupCrypto.encryptPinGcm(secretPayload, pin)
        assertTrue(enc.isSuccess)
        val env = enc.getOrThrow()
        assertTrue(env.startsWith(BackupCrypto.DROP_PREFIX))

        val dec = BackupCrypto.decryptPinGcm(env, pin)
        assertTrue(dec.isSuccess)
        assertArrayEquals(secretPayload, dec.getOrThrow())

        // Wrong PIN and tampered ciphertext must fail GCM authentication
        assertTrue(BackupCrypto.decryptPinGcm(env, "WRONGPIN9999").isFailure)
        val midIdx = env.length - 16
        val flippedChar = if (env[midIdx] == 'A') 'B' else 'A'
        val tampered = env.substring(0, midIdx) + flippedChar + env.substring(midIdx + 1)
        assertTrue(BackupCrypto.decryptPinGcm(tampered, pin).isFailure)
        assertTrue(BackupCrypto.encryptPinGcm(secretPayload, "12").isFailure)
    }

    @Test
    fun appLockPasscodeHash_verifiesConstantTimeAndRejectsWrongPin() {
        val saltA = BackupCrypto.generateSaltHex(16)
        val saltB = BackupCrypto.generateSaltHex(16)
        assertEquals(32, saltA.length)
        assertNotEquals(saltA, saltB)

        val digest = BackupCrypto.hashPasscode("4829", saltA)
        assertEquals(64, digest.length)
        assertTrue(BackupCrypto.verifyPasscode("4829", saltA, digest))
        assertFalse(BackupCrypto.verifyPasscode("4820", saltA, digest))
        assertFalse(BackupCrypto.verifyPasscode("4829", saltB, digest))
        assertFalse(BackupCrypto.verifyPasscode("", saltA, digest))
    }

    @Test
    fun proActionsEventsAndDropFileNameSanitizer_behaveSafely() {
        assertEquals(RemoteAction.INTRUDER_WATCH, RemoteAction.fromRaw("intruder_watch"))
        assertEquals(RemoteAction.APP_LIST, RemoteAction.fromRaw("APP_LIST"))
        assertEquals(RemoteAction.APP_LAUNCH, RemoteAction.fromRaw("app_launch"))
        assertEquals(RemoteAction.FILE_DROP, RemoteAction.fromRaw("FILE_DROP"))
        assertEquals(RemoteAction.PIN_ROTATE, RemoteAction.fromRaw("pin_rotate"))

        assertEquals(ConnectionEventType.INTRUDER_ALERT, ConnectionEventType.fromRaw("INTRUDER_ALERT"))
        assertEquals(ConnectionEventType.PIN_ROTATED, ConnectionEventType.fromRaw("PIN_ROTATED"))
        assertEquals(ConnectionEventType.FILE_DROP, ConnectionEventType.fromRaw("FILE_DROP"))

        assertEquals("passwd", PulseTopics.sanitizeDropFileName("../../etc/passwd"))
        assertEquals("my_report.pdf", PulseTopics.sanitizeDropFileName("C:\\temp\\my:report.pdf"))
        assertEquals("drop_file.bin", PulseTopics.sanitizeDropFileName(".."))
        assertEquals("drop_file.bin", PulseTopics.sanitizeDropFileName("   "))

        val pin = "A9K2M7P4R8T3"
        val ts = System.currentTimeMillis()
        val rotatePayload = "{\"newPin\":\"NEWPIN998877\"}"
        val rotSig = CryptoAuth.signCommand(pin, "cmd-rot-1", RemoteAction.PIN_ROTATE.name, rotatePayload, ts)
        assertTrue(CryptoAuth.verifyCommandSignature(pin, "cmd-rot-1", RemoteAction.PIN_ROTATE.name, rotatePayload, ts, rotSig))
    }

    @Test
    fun remoteScreenCastAndGestures_parseAndSignMediaBodiesCleanly() {
        assertEquals(RemoteAction.SCREEN_START, RemoteAction.fromRaw("SCREEN_START"))
        assertEquals(RemoteAction.SCREEN_STOP, RemoteAction.fromRaw("screen_stop"))
        assertEquals(RemoteAction.SCREEN_TOUCH, RemoteAction.fromRaw("screen_touch"))
        assertEquals(RemoteAction.SCREEN_SWIPE, RemoteAction.fromRaw("SCREEN_SWIPE"))
        assertEquals(ConnectionEventType.SCREEN_CAST, ConnectionEventType.fromRaw("SCREEN_CAST"))

        val pin = "A9K2M7P4R8T3"
        val ts = System.currentTimeMillis()
        val touchPayload = "{\"x\":0.52,\"y\":0.34,\"longPress\":false}"
        val touchSig = CryptoAuth.signCommand(pin, "cmd-touch-1", RemoteAction.SCREEN_TOUCH.name, touchPayload, ts)
        assertTrue(CryptoAuth.verifyCommandSignature(pin, "cmd-touch-1", RemoteAction.SCREEN_TOUCH.name, touchPayload, ts, touchSig))

        val swipePayload = "{\"x1\":0.5,\"y1\":0.75,\"x2\":0.5,\"y2\":0.25,\"durationMs\":280}"
        val swipeSig = CryptoAuth.signCommand(pin, "cmd-swipe-1", RemoteAction.SCREEN_SWIPE.name, swipePayload, ts)
        assertTrue(CryptoAuth.verifyCommandSignature(pin, "cmd-swipe-1", RemoteAction.SCREEN_SWIPE.name, swipePayload, ts, swipeSig))
        assertFalse(CryptoAuth.verifyCommandSignature("WRONGPIN9999", "cmd-swipe-1", RemoteAction.SCREEN_SWIPE.name, swipePayload, ts, swipeSig))

        val sfSig = CryptoAuth.signBody(pin, "sf_100|SCREEN_FRAME|$ts")
        val ssSig = CryptoAuth.signBody(pin, "ss_100|SCREEN_STATUS|$ts")
        assertTrue(CryptoAuth.verifyBody(pin, "sf_100|SCREEN_FRAME|$ts", sfSig))
        assertTrue(CryptoAuth.verifyBody(pin, "ss_100|SCREEN_STATUS|$ts", ssSig))
        assertFalse(CryptoAuth.verifyBody("WRONGPIN9999", "sf_100|SCREEN_FRAME|$ts", sfSig))

        val frame = com.example.model.RemoteScreenFrame(
            seq = 12L,
            quality = StreamQuality.MEDIUM,
            width = 450,
            height = 920,
            jpegBytes = byteArrayOf(1, 2, 3),
            capturedAtMs = ts
        )
        assertEquals(12L, frame.seq)
        assertEquals(StreamQuality.MEDIUM, frame.quality)
        assertEquals(450, frame.width)
        assertEquals(920, frame.height)
        assertArrayEquals(byteArrayOf(1, 2, 3), frame.jpegBytes)

        val status = com.example.model.RemoteScreenStatus(
            videoState = StreamVideoState.STARTING,
            quality = StreamQuality.LOW,
            needsConsent = true,
            message = "Tap Allow on Target phone",
            updatedAtMs = ts
        )
        assertEquals(StreamVideoState.STARTING, status.videoState)
        assertEquals(StreamQuality.LOW, status.quality)
        assertTrue(status.needsConsent)
        assertEquals("Tap Allow on Target phone", status.message)
    }

    @Test
    fun remoteKeyboardAndSmartRuleModels_parseAndEvaluateCleanly() {
        assertEquals(RemoteAction.SCREEN_TYPE, RemoteAction.fromRaw("SCREEN_TYPE"))
        assertEquals(RemoteAction.SCREEN_KEY, RemoteAction.fromRaw("screen_key"))
        assertEquals(RemoteAction.RULES_SYNC, RemoteAction.fromRaw("RULES_SYNC"))
        assertEquals(ConnectionEventType.AUTOMATION_TRIGGERED, ConnectionEventType.fromRaw("AUTOMATION_TRIGGERED"))

        assertEquals(com.example.model.RemoteKeyboardKey.ENTER, com.example.model.RemoteKeyboardKey.fromRaw("enter"))
        assertEquals(com.example.model.RemoteKeyboardKey.BACKSPACE, com.example.model.RemoteKeyboardKey.fromRaw("BACKSPACE"))
        assertEquals(com.example.model.RemoteKeyboardKey.SELECT_ALL, com.example.model.RemoteKeyboardKey.fromRaw("select_all"))
        assertEquals(com.example.model.RemoteKeyboardKey.CLEAR, com.example.model.RemoteKeyboardKey.fromRaw("CLEAR"))
        assertEquals(com.example.model.RemoteKeyboardKey.PASTE, com.example.model.RemoteKeyboardKey.fromRaw("paste"))

        assertEquals(com.example.model.AutomationTrigger.TEMP_ABOVE, com.example.model.AutomationTrigger.fromRaw("temp_above"))
        assertEquals(com.example.model.AutomationTrigger.SCHEDULE_WINDOW, com.example.model.AutomationTrigger.fromRaw("SCHEDULE_WINDOW"))
        assertEquals(com.example.model.AutomationThenAction.ARM_ANTI_THEFT, com.example.model.AutomationThenAction.fromRaw("arm_anti_theft"))

        // Schedule windows including overnight midnight wraparound and invalid strings
        assertTrue(PulseTopics.isScheduleWindowActive("23:00-07:00", 23, 30))
        assertTrue(PulseTopics.isScheduleWindowActive("23:00-07:00", 4, 15))
        assertFalse(PulseTopics.isScheduleWindowActive("23:00-07:00", 12, 0))
        assertTrue(PulseTopics.isScheduleWindowActive("09:00-17:30", 10, 45))
        assertFalse(PulseTopics.isScheduleWindowActive("invalid", 10, 45))
        assertFalse(PulseTopics.isScheduleWindowActive("25:00-07:00", 2, 0))

        val nowMs = 1_700_000_000_000L
        val batRule = com.example.model.SmartAutomationRule(
            id = "r1",
            name = "Low Bat",
            enabled = true,
            trigger = com.example.model.AutomationTrigger.BATTERY_BELOW,
            thresholdValue = 18,
            thenAction = com.example.model.AutomationThenAction.LOCATE_PING,
            cooldownMinutes = 5
        )
        assertTrue(
            PulseTopics.shouldTriggerAutomationRule(
                rule = batRule,
                batteryPct = 15,
                charging = false,
                wasCharging = false,
                tempC = 32f,
                nowHour = 12,
                nowMinute = 0,
                nowMs = nowMs,
                lastFiredMs = 0L
            )
        )
        // Blocked while charging
        assertFalse(
            PulseTopics.shouldTriggerAutomationRule(
                rule = batRule,
                batteryPct = 15,
                charging = true,
                wasCharging = true,
                tempC = 32f,
                nowHour = 12,
                nowMinute = 0,
                nowMs = nowMs,
                lastFiredMs = 0L
            )
        )
        // Blocked within 5m cooldown window
        assertFalse(
            PulseTopics.shouldTriggerAutomationRule(
                rule = batRule,
                batteryPct = 15,
                charging = false,
                wasCharging = false,
                tempC = 32f,
                nowHour = 12,
                nowMinute = 0,
                nowMs = nowMs,
                lastFiredMs = nowMs - 60_000L
            )
        )

        val unplugRule = com.example.model.SmartAutomationRule(
            id = "r2",
            name = "Unplug Watch",
            enabled = true,
            trigger = com.example.model.AutomationTrigger.CHARGER_UNPLUGGED,
            thenAction = com.example.model.AutomationThenAction.ARM_ANTI_THEFT
        )
        assertTrue(PulseTopics.shouldTriggerAutomationRule(unplugRule, 80, false, true, 30f, 10, 0, nowMs, 0L))
        assertFalse(PulseTopics.shouldTriggerAutomationRule(unplugRule, 80, false, false, 30f, 10, 0, nowMs, 0L))

        val thermalRule = com.example.model.SmartAutomationRule(
            id = "r3",
            name = "Heat Alert",
            enabled = true,
            trigger = com.example.model.AutomationTrigger.TEMP_ABOVE,
            thresholdValue = 42,
            thenAction = com.example.model.AutomationThenAction.SILENCE_RINGER
        )
        assertTrue(PulseTopics.shouldTriggerAutomationRule(thermalRule, 50, true, true, 43.2f, 10, 0, nowMs, 0L))
        assertFalse(PulseTopics.shouldTriggerAutomationRule(thermalRule, 50, true, true, 38.0f, 10, 0, nowMs, 0L))

        // Disabled rule must never trigger
        assertFalse(PulseTopics.shouldTriggerAutomationRule(thermalRule.copy(enabled = false), 50, true, true, 49.0f, 10, 0, nowMs, 0L))
    }

    @Test
    fun telemetryAlertsAndMultiTargetStatus_validateThresholdsAndDefaults() {
        val cfg = com.example.model.TelemetryAlertConfig(enabled = true, thermalThresholdC = 42.0f, lowBatteryThresholdPct = 15)
        val hotSample = com.example.model.TelemetrySample(1000L, batteryPct = 70, tempC = 43.5f, ramFreePct = 35)
        val lowSample = com.example.model.TelemetrySample(1000L, batteryPct = 12, tempC = 33.0f, ramFreePct = 45)
        val okSample = com.example.model.TelemetrySample(1000L, batteryPct = 75, tempC = 34.0f, ramFreePct = 50)

        assertTrue(PulseTopics.validateTelemetryAlert(hotSample, cfg)?.contains("Thermal Alert") == true)
        assertTrue(PulseTopics.validateTelemetryAlert(lowSample, cfg)?.contains("Low Battery Alert") == true)
        assertNull(PulseTopics.validateTelemetryAlert(okSample, cfg))
        assertNull(PulseTopics.validateTelemetryAlert(hotSample, cfg.copy(enabled = false)))

        val fleet = com.example.model.MultiTargetStatus(deviceId = "PL-MULTI1", displayName = "Desk")
        assertFalse(fleet.online)
        assertNull(fleet.batteryPct)
        assertEquals("UNKNOWN", fleet.presenceSource)
    }

    @Test
    fun dropMimeSanitizerAndPackageValidator_neutralizeActiveAndMalformedInputs() {
        // Active web/script MIME types downgraded to text/plain
        assertEquals("text/plain", PulseTopics.sanitizeDropMimeType("text/html; charset=utf-8"))
        assertEquals("text/plain", PulseTopics.sanitizeDropMimeType("image/svg+xml"))
        assertEquals("text/plain", PulseTopics.sanitizeDropMimeType("APPLICATION/JAVASCRIPT"))
        assertEquals("text/plain", PulseTopics.sanitizeDropMimeType("application/xhtml+xml"))

        // Executable/APK MIME types downgraded to application/octet-stream
        assertEquals("application/octet-stream", PulseTopics.sanitizeDropMimeType("application/vnd.android.package-archive"))
        assertEquals("application/octet-stream", PulseTopics.sanitizeDropMimeType("application/x-sh"))
        assertEquals("application/octet-stream", PulseTopics.sanitizeDropMimeType(""))
        assertEquals("application/octet-stream", PulseTopics.sanitizeDropMimeType("invalidmime"))

        // Safe document/image MIME types preserved cleanly without parameters
        assertEquals("application/pdf", PulseTopics.sanitizeDropMimeType("application/pdf; name=doc.pdf"))
        assertEquals("image/png", PulseTopics.sanitizeDropMimeType("image/png"))

        // Strict package name validation rejects dot-only or underscore-only spoofing
        assertTrue(PulseTopics.isValidPackageName("com.whatsapp"))
        assertTrue(PulseTopics.isValidPackageName("com.aistudio.pulselink.kxmvrt"))
        assertTrue(PulseTopics.isValidPackageName("org.termux_1.app"))
        assertFalse(PulseTopics.isValidPackageName("..."))
        assertFalse(PulseTopics.isValidPackageName("___.___"))
        assertFalse(PulseTopics.isValidPackageName("singleword"))
        assertFalse(PulseTopics.isValidPackageName("com..double"))
        assertFalse(PulseTopics.isValidPackageName("123.invalid.pkg"))
    }

    @Test
    fun multiBrokerNormalizeAndMqttAuthConnectFlags_encodeCorrectly() {
        val brokers = MqttWebSocketClient.normalizeBrokerList(
            primary = "wss://primary.example.com:8884/mqtt",
            backups = listOf(
                "wss://primary.example.com:8884/mqtt",
                "ws://insecure.example.com:8083/mqtt",
                "wss://backup1.example.com:8884/mqtt",
                "  wss://backup2.example.com:8884/mqtt  ",
                "invalid-url"
            )
        )
        assertEquals(
            listOf(
                "wss://primary.example.com:8884/mqtt",
                "wss://backup1.example.com:8884/mqtt",
                "wss://backup2.example.com:8884/mqtt"
            ),
            brokers
        )

        val client = MqttWebSocketClient()
        val authPkt = client.encodeConnectPacket(
            clientId = "pl_ctrl_auth",
            cleanSession = false,
            keepAliveSec = 30,
            will = null,
            username = "pulse_user",
            password = "secret_pw"
        )
        assertEquals(0x10.toByte(), authPkt[0])
        var idx = 1
        while ((authPkt[idx].toInt() and 0x80) != 0) idx++
        idx++
        // Connect flags sit after 2-byte len + "MQTT" (4 bytes) + protocol level (1 byte) = +7
        val connectFlags = authPkt[idx + 7].toInt() and 0xFF
        // Username (0x80) + Password (0x40) bits set, cleanSession (0x02) cleared
        assertEquals(0xC0, connectFlags)

        // Encoded UTF-8 username & password present in payload tail
        val pktText = String(authPkt, Charsets.UTF_8)
        assertTrue(pktText.contains("pulse_user"))
        assertTrue(pktText.contains("secret_pw"))

        // Password without username must NOT set password bit
        val noUserPkt = client.encodeConnectPacket(
            clientId = "pl_ctrl_nouser",
            cleanSession = true,
            keepAliveSec = 30,
            will = null,
            username = "",
            password = "orphan_password"
        )
        var nIdx = 1
        while ((noUserPkt[nIdx].toInt() and 0x80) != 0) nIdx++
        nIdx++
        assertEquals(0x02, noUserPkt[nIdx + 7].toInt() and 0xFF)
    }

    @Test
    fun scopedGuestAccessAndDualSignatures_enforcePermissionsAndExpiry() {
        val now = 1_700_000_000_000L
        assertFalse(GuestAccessConfig(enabled = false, guestPin = "GUEST12345").isCurrentlyActive(now))
        assertFalse(GuestAccessConfig(enabled = true, guestPin = "SHORT").isCurrentlyActive(now))
        assertFalse(GuestAccessConfig(enabled = true, guestPin = "GUEST12345", expiresAtMs = now - 1L).isCurrentlyActive(now))
        assertTrue(GuestAccessConfig(enabled = true, guestPin = "GUEST12345", expiresAtMs = now + 60_000L).isCurrentlyActive(now))
        assertTrue(GuestAccessConfig(enabled = true, guestPin = "GUEST12345", expiresAtMs = 0L).isCurrentlyActive(now))

        // MONITOR_ONLY scope
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.PING, AccessScopeProfile.MONITOR_ONLY))
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.LOCATE_PING, AccessScopeProfile.MONITOR_ONLY))
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.BROWSE_FILES, AccessScopeProfile.MONITOR_ONLY))
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.DISPLAY_STATUS, AccessScopeProfile.MONITOR_ONLY))
        assertFalse(PulseTopics.isActionAllowedForScope(RemoteAction.TORCH_ON, AccessScopeProfile.MONITOR_ONLY))
        assertFalse(PulseTopics.isActionAllowedForScope(RemoteAction.PIN_ROTATE, AccessScopeProfile.MONITOR_ONLY))
        assertFalse(PulseTopics.isActionAllowedForScope(RemoteAction.NAV_LOCK, AccessScopeProfile.MONITOR_ONLY))

        // STANDARD scope
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.TORCH_ON, AccessScopeProfile.STANDARD))
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.DISPLAY_BRIGHTNESS, AccessScopeProfile.STANDARD))
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.DND_MODE, AccessScopeProfile.STANDARD))
        assertFalse(PulseTopics.isActionAllowedForScope(RemoteAction.PIN_ROTATE, AccessScopeProfile.STANDARD))
        assertFalse(PulseTopics.isActionAllowedForScope(RemoteAction.NAV_LOCK, AccessScopeProfile.STANDARD))
        assertFalse(PulseTopics.isActionAllowedForScope(RemoteAction.CALL_DIAL, AccessScopeProfile.STANDARD))

        // ADMIN scope allows all
        RemoteAction.entries.forEach { action ->
            assertTrue(PulseTopics.isActionAllowedForScope(action, AccessScopeProfile.ADMIN))
        }

        // Dual gsig verification on Presence & Telemetry fields
        val adminPin = "ADMINPIN1234"
        val guestPin = "GUESTPIN5678"
        val pCanonical = "PL-DUAL1|ONLINE|TARGET|$now"
        val pSig = CryptoAuth.signBody(adminPin, pCanonical)
        val pGsig = CryptoAuth.signBody(guestPin, pCanonical)
        assertTrue(PulseTopics.verifyPresenceFields(adminPin, "PL-DUAL1", "PL-DUAL1", "ONLINE", "TARGET", now, pSig, now, pGsig))
        assertTrue(PulseTopics.verifyPresenceFields(guestPin, "PL-DUAL1", "PL-DUAL1", "ONLINE", "TARGET", now, pSig, now, pGsig))
        assertFalse(PulseTopics.verifyPresenceFields("BADPIN123456", "PL-DUAL1", "PL-DUAL1", "ONLINE", "TARGET", now, pSig, now, pGsig))

        val tCanonical = "PL-DUAL1|Desk|82|true|WIFI|false|60|false|NORMAL|true|4000|55|340|$now"
        val tSig = CryptoAuth.signBody(adminPin, tCanonical)
        val tGsig = CryptoAuth.signBody(guestPin, tCanonical)
        assertTrue(PulseTopics.verifyTelemetryFields(adminPin, "PL-DUAL1", "PL-DUAL1", "Desk", 82, true, "WIFI", false, 60, false, "NORMAL", true, 4000, 55, 340, now, tSig, tGsig))
        assertTrue(PulseTopics.verifyTelemetryFields(guestPin, "PL-DUAL1", "PL-DUAL1", "Desk", 82, true, "WIFI", false, 60, false, "NORMAL", true, 4000, 55, 340, now, tSig, tGsig))
        assertFalse(PulseTopics.verifyTelemetryFields("BADPIN123456", "PL-DUAL1", "PL-DUAL1", "Desk", 82, true, "WIFI", false, 60, false, "NORMAL", true, 4000, 55, 340, now, tSig, tGsig))
    }

    @Test
    fun locationTrailDistanceDisplayEnumsAndRemoteFileSanitizer_behaveCorrectly() {
        val fixes = listOf(
            RemoteLocationFix(0.0, 0.0, 10f, "gps", 1000L),
            RemoteLocationFix(0.0, 0.001, 10f, "gps", 2000L),
            RemoteLocationFix(0.001, 0.001, 10f, "gps", 3000L)
        )
        val totalDist = PulseTopics.computePathDistanceMeters(fixes)
        assertTrue("Expected ~222m path, got $totalDist", totalDist in 215.0..230.0)
        assertEquals(0.0, PulseTopics.computePathDistanceMeters(fixes.take(1)), 0.01)

        assertEquals(DndFilterMode.PRIORITY, DndFilterMode.fromRaw("priority"))
        assertEquals(DndFilterMode.ALARMS, DndFilterMode.fromInterruptionFilter(4))
        assertEquals(RemoteAction.DISPLAY_BRIGHTNESS, RemoteAction.fromRaw("DISPLAY_BRIGHTNESS"))
        assertEquals(RemoteAction.KEEP_AWAKE, RemoteAction.fromRaw("keep_awake"))
        assertEquals(RemoteAction.BROWSE_FILES, RemoteAction.fromRaw("BROWSE_FILES"))
        assertEquals(RemoteAction.FILE_PULL, RemoteAction.fromRaw("file_pull"))
        assertEquals(ConnectionEventType.ACCESS_DENIED, ConnectionEventType.fromRaw("ACCESS_DENIED"))
        assertEquals(ConnectionEventType.BROKER_FAILOVER, ConnectionEventType.fromRaw("BROKER_FAILOVER"))

        assertEquals("", PulseTopics.sanitizeRemoteFileId("drop:../../etc/passwd"))
        assertEquals("", PulseTopics.sanitizeRemoteFileId("bad\u0000id"))
        assertEquals("drop:report.pdf", PulseTopics.sanitizeRemoteFileId("  drop:report.pdf  "))
    }

    @Test
    fun auditCsvExporter_redactsSecretsAndNeutralizesCsvInjection() {
        assertEquals("\"'=CMD|'/C calc'!A0\"", AuditLogExporter.escapeCsvCell("=CMD|'/C calc'!A0"))
        assertEquals("\"'+1234\"", AuditLogExporter.escapeCsvCell("+1234"))
        assertEquals("\"'-1234\"", AuditLogExporter.escapeCsvCell("-1234"))
        assertEquals("\"'@SUM(A1)\"", AuditLogExporter.escapeCsvCell("@SUM(A1)"))

        val redacted = AuditLogExporter.redactSensitiveText("Auth failed pin=A9K2M7P4R8T3 token:XYZ12345 secret=topsecret")
        assertFalse(redacted.contains("A9K2M7P4R8T3"))
        assertFalse(redacted.contains("XYZ12345"))
        assertFalse(redacted.contains("topsecret"))

        val snap = PersistentStoreSnapshot(
            role = DeviceRole.CONTROLLER,
            activeTargetId = "PL-AUDIT1",
            savedTargets = listOf(SavedTargetDevice("PL-AUDIT1", "SUPERSECRET9", "Audit Phone")),
            brokerUsername = "secretuser",
            brokerPassword = "secretpassword",
            guestAccess = GuestAccessConfig(enabled = true, guestPin = "GUEST998877", scope = AccessScopeProfile.MONITOR_ONLY)
        )
        val csv = AuditLogExporter.buildRedactedCsv(
            snapshot = snap,
            events = listOf(
                ConnectionEventRecord("e1", ConnectionEventType.BROKER_FAILOVER, "Switched with pin=SUPERSECRET9", 1_700_000_000_000L)
            ),
            commands = listOf(
                CommandRecord("c1", RemoteAction.PING, null, CommandStatus.ACKED, "Pong password=secretpassword", 1_700_000_001_000L)
            ),
            telemetryHistory = listOf(TelemetrySample(1_700_000_002_000L, 84, 34.5f, 48)),
            activeBrokerUrl = "wss://u:pass@broker.example.com:8884/mqtt"
        )
        assertTrue(csv.contains("BROKER_FAILOVER"))
        assertTrue(csv.contains("BAT_84"))
        assertFalse(csv.contains("SUPERSECRET9"))
        assertFalse(csv.contains("secretpassword"))
        assertFalse(csv.contains("GUEST998877"))
        assertFalse(csv.contains("u:pass@"))
    }

    @Test
    fun liveAudioNoiseCancellation_protocolAndDspFilterWorkCorrectly() {
        assertEquals(RemoteAction.STREAM_NC, RemoteAction.fromRaw("STREAM_NC"))
        assertEquals(RemoteAction.STREAM_NC, RemoteAction.fromRaw("stream_nc"))
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.STREAM_NC, AccessScopeProfile.MONITOR_ONLY))
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.STREAM_NC, AccessScopeProfile.STANDARD))
        assertTrue(PulseTopics.isActionAllowedForScope(RemoteAction.STREAM_NC, AccessScopeProfile.ADMIN))

        val pin = "A9K2M7P4R8T3"
        val ts = 1_700_000_000_000L
        val ncSig = CryptoAuth.signCommand(pin, "cmd-nc-1", RemoteAction.STREAM_NC.name, "ON", ts)
        assertTrue(CryptoAuth.verifyCommandSignature(pin, "cmd-nc-1", RemoteAction.STREAM_NC.name, "ON", ts, ncSig))

        val defaultStatus = com.example.model.RemoteStreamStatus()
        assertTrue(defaultStatus.noiseCancellation)

        val sr = 8000
        val reducer = LiveAudioNoiseReducer(sampleRateHz = sr, highPassCutoffHz = 110f, enableLowPassDeHiss = true)

        fun rmsOf(samples: ShortArray, start: Int = 0): Double {
            var sum = 0.0
            val count = (samples.size - start).coerceAtLeast(1)
            for (i in start until samples.size) {
                val v = samples[i].toDouble()
                sum += v * v
            }
            return sqrt(sum / count)
        }

        // Low-level steady background hum (~180 amplitude) should be significantly attenuated
        val noise = ShortArray(sr / 2) { i ->
            (180.0 * sin(2.0 * PI * 320.0 * i / sr)).toInt().toShort()
        }
        val inputNoiseRms = rmsOf(noise, sr / 4)
        reducer.processInPlace(noise)
        val outputNoiseRms = rmsOf(noise, sr / 4)
        assertTrue("Expected noise RMS to drop sharply ($inputNoiseRms -> $outputNoiseRms)", outputNoiseRms < inputNoiseRms * 0.35)

        // Loud voice-band tone (800 Hz, ~9000 amplitude) should pass through strongly
        val speech = ShortArray(sr / 2) { i ->
            (9000.0 * sin(2.0 * PI * 800.0 * i / sr)).toInt().toShort()
        }
        val inputSpeechRms = rmsOf(speech, sr / 4)
        reducer.processInPlace(speech)
        val outputSpeechRms = rmsOf(speech, sr / 4)
        assertTrue("Expected speech RMS preserved ($inputSpeechRms -> $outputSpeechRms)", outputSpeechRms > inputSpeechRms * 0.7)

        // Reset should cleanly re-initialize filter state and handle empty buffer safely
        reducer.reset()
        reducer.processInPlace(shortArrayOf())
        val afterReset = ShortArray(sr / 2) { i ->
            (180.0 * sin(2.0 * PI * 320.0 * i / sr)).toInt().toShort()
        }
        reducer.processInPlace(afterReset)
        val resetNoiseRms = rmsOf(afterReset, sr / 4)
        assertTrue("Expected post-reset attenuation ($inputNoiseRms -> $resetNoiseRms)", resetNoiseRms < inputNoiseRms * 0.35)
    }

    @Test
    fun auditHardening_brokerUrlNormalizationEnforcesWssAndNoWhitespace() {
        val fallback = MqttWebSocketClient.normalizeBrokerList(
            primary = "ws://insecure.example.com/mqtt",
            backups = listOf("ws://bad.example.com/mqtt", "   ")
        )
        assertEquals(listOf(MqttWebSocketClient.DEFAULT_BROKER_URL), fallback)

        val cleaned = MqttWebSocketClient.normalizeBrokerList(
            primary = "  wss://primary.example.com:8884/mqtt  ",
            backups = listOf(
                "wss://bad host/mqtt",
                "http://example.com",
                "wss://backup.example.com:8884/mqtt",
                "wss://primary.example.com:8884/mqtt"
            )
        )
        assertEquals(
            listOf("wss://primary.example.com:8884/mqtt", "wss://backup.example.com:8884/mqtt"),
            cleaned
        )
    }

    @Test
    fun auditHardening_backupBase64RejectsMalformedPadding() {
        val sample = "PulseLink-Audit-Check".toByteArray()
        val encoded = BackupCrypto.encodeBase64(sample)
        assertArrayEquals(sample, BackupCrypto.decodeBase64(encoded))

        val pad1 = byteArrayOf(1, 2)
        val pad2 = byteArrayOf(1)
        assertArrayEquals(pad1, BackupCrypto.decodeBase64(BackupCrypto.encodeBase64(pad1)))
        assertArrayEquals(pad2, BackupCrypto.decodeBase64(BackupCrypto.encodeBase64(pad2)))

        listOf("AA=A", "====", "A===").forEach { invalid ->
            val threw = try {
                BackupCrypto.decodeBase64(invalid)
                false
            } catch (_: IllegalArgumentException) {
                true
            }
            assertTrue("Expected IllegalArgumentException for '$invalid'", threw)
        }
    }

    @Test
    fun upgradeSuite_adaptiveStreamingAndAudioMeterWorkCorrectly() {
        val throttled = com.example.mqtt.StreamAdaptiveController.decide(
            preferredQuality = StreamQuality.MEDIUM,
            adaptiveEnabled = true,
            batteryPct = 18,
            charging = false,
            lowBatteryThrottleEnabled = true,
            estimatedRttMs = 80L
        )
        assertEquals(StreamQuality.LOW, throttled.effectiveQuality)
        assertTrue(throttled.effectiveFrameIntervalMs >= 500L)

        val highLag = com.example.mqtt.StreamAdaptiveController.decide(
            preferredQuality = StreamQuality.MEDIUM,
            adaptiveEnabled = true,
            batteryPct = 85,
            charging = true,
            lowBatteryThrottleEnabled = true,
            estimatedRttMs = 800L
        )
        assertEquals(StreamQuality.LOW, highLag.effectiveQuality)
        assertTrue(highLag.effectiveFrameIntervalMs >= 500L)

        val fast = com.example.mqtt.StreamAdaptiveController.decide(
            preferredQuality = StreamQuality.MEDIUM,
            adaptiveEnabled = true,
            batteryPct = 85,
            charging = false,
            lowBatteryThrottleEnabled = true,
            estimatedRttMs = 95L
        )
        assertEquals(StreamQuality.MEDIUM, fast.effectiveQuality)

        assertEquals(0f, com.example.mqtt.StreamAdaptiveController.computeNormalizedRms(ShortArray(160)), 0.001f)
        val tone = ShortArray(800) { i -> (10000.0 * sin(2.0 * PI * 440.0 * i / 8000)).toInt().toShort() }
        val level = com.example.mqtt.StreamAdaptiveController.computeNormalizedRms(tone)
        assertTrue("Expected strong RMS level ($level)", level in 0.4f..1.0f)
    }

    @Test
    fun upgradeSuite_wavHeaderRouteAnalyticsRetentionAndQueueWorkCorrectly() {
        val header = com.example.system.AudioClipRecorder.buildWavHeader(dataSizeBytes = 3200, sampleRateHz = 8000)
        assertEquals(44, header.size)
        assertEquals("RIFF", String(header.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WAVE", String(header.copyOfRange(8, 12), Charsets.US_ASCII))
        assertEquals("data", String(header.copyOfRange(36, 40), Charsets.US_ASCII))

        val t0 = 1_700_000_000_000L
        val trail = listOf(
            RemoteLocationFix(37.7749, -122.4194, 10f, "gps", t0),
            RemoteLocationFix(37.77495, -122.41942, 10f, "gps", t0 + 180_000L), // stationary stop (3 min, ~6m)
            RemoteLocationFix(37.7849, -122.4194, 10f, "gps", t0 + 280_000L) // fast move (~1.1 km in 100s)
        )
        val analyzed = com.example.mqtt.RouteAnalytics.analyzeTrail(trail)
        assertEquals(3, analyzed.size)
        assertTrue(analyzed[1].isStop)
        assertFalse(analyzed[2].isStop)
        assertTrue(analyzed[2].distanceFromPrevMeters > 1000.0)
        assertTrue(analyzed[2].speedKmh > 30.0)

        val retention = com.example.model.RetentionConfig(
            clipsDays = com.example.model.RetentionDays.SEVEN,
            trailDays = com.example.model.RetentionDays.NEVER
        )
        val now = t0 + 10L * 86_400_000L
        assertTrue(retention.isExpired(t0, retention.clipsDays, now))
        assertFalse(retention.isExpired(t0, retention.trailDays, now))

        val freshCmd = com.example.model.QueuedCommand("q1", "PL-1", RemoteAction.TORCH_ON, null, t0, t0 + 60_000L)
        assertFalse(freshCmd.isExpired(t0 + 10_000L))
        assertTrue(freshCmd.isExpired(t0 + 120_000L))
    }

    @Test
    fun shakeSosDetector_triggersOnThreeFirmShakesAndRespectsCooldown() {
        val state = com.example.system.ShakeSosDetector.ShakeState(
            gThreshold = 2.45f,
            requiredHits = 3,
            windowMs = 1600L,
            minHitGapMs = 180L,
            cooldownMs = 25_000L
        )
        val g = 9.80665f
        val base = 100_000L

        // Weak motion (~1g) never triggers
        assertFalse(state.onSample(0f, g, 0f, base))
        assertFalse(state.onSample(0.5f * g, 0.8f * g, 0f, base + 250L))

        // 2 firm hits (~3g) do not trigger
        assertFalse(state.onSample(3.0f * g, 0f, 0f, base + 1_000L))
        // Hit inside 180ms debounce gap ignored
        assertFalse(state.onSample(3.0f * g, 0f, 0f, base + 1_100L))
        assertFalse(state.onSample(3.0f * g, 0f, 0f, base + 1_300L))

        // 3rd firm hit inside 1.6s window triggers SOS
        assertTrue(state.onSample(3.0f * g, 0f, 0f, base + 1_700L))

        // Immediate repeat shakes within 25s cooldown must NOT re-trigger
        assertFalse(state.onSample(3.2f * g, 0f, 0f, base + 5_000L))
        assertFalse(state.onSample(3.2f * g, 0f, 0f, base + 5_300L))
        assertFalse(state.onSample(3.2f * g, 0f, 0f, base + 5_600L))

        // After cooldown expires, 3 new shakes trigger again
        val afterCooldown = base + 30_000L
        assertFalse(state.onSample(3.0f * g, 0f, 0f, afterCooldown))
        assertFalse(state.onSample(3.0f * g, 0f, 0f, afterCooldown + 300L))
        assertTrue(state.onSample(3.0f * g, 0f, 0f, afterCooldown + 600L))
    }

    @Test
    fun networkAlertEvaluator_detectsSwitchAndPreventsFlapSpam() {
        val now = 200_000L
        // First observation or unchanged transport produces no alert
        assertNull(
            com.example.mqtt.NetworkAlertEvaluator.evaluate(
                targetName = "Home Phone",
                previous = null,
                current = NetworkTransport.WIFI,
                lastAlertAtMs = 0L,
                nowMs = now
            )
        )
        assertNull(
            com.example.mqtt.NetworkAlertEvaluator.evaluate(
                targetName = "Home Phone",
                previous = NetworkTransport.WIFI,
                current = NetworkTransport.WIFI,
                lastAlertAtMs = 0L,
                nowMs = now
            )
        )

        // Wi-Fi -> Cellular emits alert
        val switched = com.example.mqtt.NetworkAlertEvaluator.evaluate(
            targetName = "Home Phone",
            previous = NetworkTransport.WIFI,
            current = NetworkTransport.CELLULAR,
            lastAlertAtMs = 0L,
            nowMs = now
        )
        assertNotNull(switched)
        assertTrue(switched?.title?.contains("Mobile Data") == true)
        assertTrue(switched?.body?.contains("Wi-Fi → Mobile Data") == true)

        // Flap back inside 30s cooldown is suppressed
        assertNull(
            com.example.mqtt.NetworkAlertEvaluator.evaluate(
                targetName = "Home Phone",
                previous = NetworkTransport.CELLULAR,
                current = NetworkTransport.WIFI,
                lastAlertAtMs = now,
                nowMs = now + 10_000L
            )
        )

        // After cooldown, transition fires again
        val restored = com.example.mqtt.NetworkAlertEvaluator.evaluate(
            targetName = "Home Phone",
            previous = NetworkTransport.CELLULAR,
            current = NetworkTransport.WIFI,
            lastAlertAtMs = now,
            nowMs = now + 35_000L
        )
        assertNotNull(restored)
        assertTrue(restored?.title?.contains("Wi-Fi") == true)
    }

    @Test
    fun incidentReportExporter_bundlesRedactedZipAndSanitizesNames() {
        assertFalse(com.example.model.TargetAutomationRules().shakeSosEnabled)
        assertEquals(ConnectionEventType.SOS_TRIGGERED, ConnectionEventType.fromRaw("SOS_TRIGGERED"))
        assertEquals(ConnectionEventType.NETWORK_CHANGE, ConnectionEventType.fromRaw("NETWORK_CHANGE"))
        assertEquals("evil_a.jpg", com.example.data.IncidentReportExporter.sanitizeEntryName("../evil/a.jpg"))
        assertEquals("item", com.example.data.IncidentReportExporter.sanitizeEntryName("../../"))

        val rawPin = "9876543210"
        val snap = com.example.model.PersistentStoreSnapshot(
            role = DeviceRole.CONTROLLER,
            savedTargets = listOf(
                com.example.model.SavedTargetDevice(
                    deviceId = "PL-ZIP1",
                    secretPin = rawPin,
                    displayName = "Office Target"
                )
            )
        )
        val clip = com.example.model.IncidentClip(
            clipId = "c_1",
            source = "MOTION",
            reason = "Motion with pin=$rawPin",
            lens = CameraLensOption.FRONT,
            expectedFrames = 1,
            capturedAtMs = 1_700_000_000_000L,
            frames = listOf(
                com.example.model.IncidentClipFrame(
                    frameIndex = 0,
                    capturedAtMs = 1_700_000_000_000L,
                    jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02)
                )
            )
        )
        val trail = listOf(
            RemoteLocationFix(31.5204, 74.3587, 8.5f, "=cmd|' /C calc'!A0", 1_700_000_000_000L)
        )
        val events = listOf(
            ConnectionEventRecord(
                id = "e1",
                eventType = ConnectionEventType.SOS_TRIGGERED,
                detail = "SOS sent with secret=$rawPin",
                timestampMs = 1_700_000_000_000L
            )
        )
        val zipBytes = com.example.data.IncidentReportExporter.buildZipBytes(
            clip = clip,
            trail = trail,
            snapshot = snap,
            events = events,
            commands = emptyList(),
            telemetryHistory = emptyList(),
            activeBrokerUrl = "wss://broker.emqx.io:8084/mqtt",
            auditJsonProvider = {
                """{"events":[{"type":"SOS_TRIGGERED","detail":"${AuditLogExporter.redactSensitiveText(events.first().detail)}"}]}"""
            }
        )
        val entries = LinkedHashMap<String, ByteArray>()
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes()
                entry = zis.nextEntry
            }
        }
        assertTrue(entries.containsKey("summary.txt"))
        assertTrue(entries.containsKey("audit_timeline.json"))
        assertTrue(entries.containsKey("location_trail.csv"))
        assertTrue(entries.containsKey("frames/frame_01.jpg"))

        val summaryText = String(entries["summary.txt"] ?: ByteArray(0), Charsets.UTF_8)
        val auditJson = String(entries["audit_timeline.json"] ?: ByteArray(0), Charsets.UTF_8)
        val trailCsv = String(entries["location_trail.csv"] ?: ByteArray(0), Charsets.UTF_8)
        assertFalse("Summary must redact raw PIN", summaryText.contains(rawPin))
        assertFalse("Audit JSON must redact raw PIN", auditJson.contains(rawPin))
        assertTrue("CSV must neutralize spreadsheet formula prefix", trailCsv.contains("'=cmd"))
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02), entries["frames/frame_01.jpg"])
    }

    @Test
    fun alertPolicyEvaluator_handlesQuietHoursWraparoundAndCriticalBypass() {
        val prefs = com.example.model.AlertPreferences(
            quietHoursEnabled = true,
            quietStartHour = 23,
            quietStartMinute = 0,
            quietEndHour = 7,
            quietEndMinute = 0,
            vibrateOnCritical = true,
            soundOnWarning = false,
            vibrateOnWarning = true,
            soundOnInfo = false,
            suppressInfoInQuietHours = true
        )

        // Wraparound window check
        assertTrue(com.example.mqtt.AlertPolicyEvaluator.isInTimeWindow(23, 30, 23, 0, 7, 0))
        assertTrue(com.example.mqtt.AlertPolicyEvaluator.isInTimeWindow(2, 15, 23, 0, 7, 0))
        assertFalse(com.example.mqtt.AlertPolicyEvaluator.isInTimeWindow(12, 0, 23, 0, 7, 0))

        // Critical always breaks through Quiet Hours
        val crit = com.example.mqtt.AlertPolicyEvaluator.evaluate(
            com.example.model.AlertTier.CRITICAL,
            prefs,
            nowHour = 2,
            nowMinute = 0
        )
        assertTrue(crit.shouldNotify)
        assertFalse(crit.silent)
        assertTrue(crit.vibrate)
        assertEquals("CRITICAL", crit.channelKey)

        // Warning is silenced inside Quiet Hours when soundOnWarning=false
        val warnQuiet = com.example.mqtt.AlertPolicyEvaluator.evaluate(
            com.example.model.AlertTier.WARNING,
            prefs,
            nowHour = 1,
            nowMinute = 0
        )
        assertTrue(warnQuiet.shouldNotify)
        assertTrue(warnQuiet.silent)
        assertFalse(warnQuiet.vibrate)
        assertEquals("QUIET", warnQuiet.channelKey)

        // Info is suppressed inside Quiet Hours
        val infoQuiet = com.example.mqtt.AlertPolicyEvaluator.evaluate(
            com.example.model.AlertTier.INFO,
            prefs,
            nowHour = 23,
            nowMinute = 45
        )
        assertFalse(infoQuiet.shouldNotify)
        assertTrue(infoQuiet.silent)

        // Daytime allows Info
        val infoDay = com.example.mqtt.AlertPolicyEvaluator.evaluate(
            com.example.model.AlertTier.INFO,
            prefs,
            nowHour = 14,
            nowMinute = 0
        )
        assertTrue(infoDay.shouldNotify)
    }

    @Test
    fun geofenceZoneEvaluator_seedsAndDetectsEnterExitTransitions() {
        val home = com.example.model.GeofenceZone(
            id = "gz_home",
            name = "Home",
            centerLat = 31.5204,
            centerLon = 74.3587,
            radiusMeters = 200,
            enabled = true,
            alertOnEnter = true,
            alertOnExit = true
        )
        val disabled = home.copy(id = "gz_off", name = "Disabled", enabled = false)
        val zones = listOf(home, disabled)

        // First fix inside seeds silently without firing transition
        val (seeded, firstEvents) = com.example.mqtt.GeofenceZoneEvaluator.evaluate(
            zones = zones,
            previousInsideByZoneId = emptyMap(),
            lat = 31.5204,
            lon = 74.3587
        )
        assertEquals(true, seeded["gz_home"])
        assertFalse(seeded.containsKey("gz_off"))
        assertTrue(firstEvents.isEmpty())

        // Move ~1.1km away -> EXITED
        val (outsideMap, exitEvents) = com.example.mqtt.GeofenceZoneEvaluator.evaluate(
            zones = zones,
            previousInsideByZoneId = seeded,
            lat = 31.5304,
            lon = 74.3587
        )
        assertEquals(false, outsideMap["gz_home"])
        assertEquals(1, exitEvents.size)
        assertEquals(com.example.mqtt.GeofenceZoneEvaluator.Transition.EXITED, exitEvents.first().transition)

        // Return inside -> ENTERED
        val (backInMap, enterEvents) = com.example.mqtt.GeofenceZoneEvaluator.evaluate(
            zones = zones,
            previousInsideByZoneId = outsideMap,
            lat = 31.5205,
            lon = 74.3587
        )
        assertEquals(true, backInMap["gz_home"])
        assertEquals(1, enterEvents.size)
        assertEquals(com.example.mqtt.GeofenceZoneEvaluator.Transition.ENTERED, enterEvents.first().transition)
    }

    @Test
    fun permissionHealthAndUptimeDigest_computeAccurately() {
        val prev = com.example.model.TargetPermissionSnapshot(
            cameraGranted = true,
            micGranted = true,
            locationGranted = true,
            accessibilityEnabled = true,
            notificationAccessEnabled = true
        )
        val curr = prev.copy(cameraGranted = false, accessibilityEnabled = false)

        // Null previous yields no revoked alert
        assertTrue(com.example.mqtt.PermissionHealthEvaluator.listRevoked(null, curr).isEmpty())
        assertEquals(
            listOf("Camera", "Accessibility"),
            com.example.mqtt.PermissionHealthEvaluator.listRevoked(prev, curr)
        )
        assertEquals(
            listOf("Camera", "Accessibility"),
            com.example.mqtt.PermissionHealthEvaluator.listMissing(curr)
        )

        val now = 1_700_000_000_000L
        val hourMs = 3_600_000L
        val events = listOf(
            ConnectionEventRecord("e1", ConnectionEventType.TARGET_ONLINE, "Up", now - 10 * hourMs),
            ConnectionEventRecord("e2", ConnectionEventType.LWT_OFFLINE, "Drop", now - 5 * hourMs),
            ConnectionEventRecord("e3", ConnectionEventType.RECONNECTED, "Back", now - 4 * hourMs),
            ConnectionEventRecord("e4", ConnectionEventType.SOUND_ALERT, "Loud", now - 3 * hourMs),
            ConnectionEventRecord("e5", ConnectionEventType.SOUND_ALERT, "Loud 2", now - 2 * hourMs),
            ConnectionEventRecord("e6", ConnectionEventType.GEOFENCE_ALERT, "Exit", now - 1 * hourMs)
        )
        val samples = listOf(
            TelemetrySample(now - 2 * hourMs, batteryPct = 90, tempC = 35.0f, ramFreePct = 42),
            TelemetrySample(now - hourMs, batteryPct = 80, tempC = 42.5f, ramFreePct = 38),
            TelemetrySample(now, batteryPct = 70, tempC = 38.0f, ramFreePct = 35)
        )
        val digest = com.example.mqtt.UptimeDigestCalculator.compute(events, samples, nowMs = now)
        assertEquals(1, digest.disconnectCount)
        assertEquals(90f, digest.uptimePct, 0.5f)
        assertEquals(10f, digest.batteryDrainPctPerHour, 0.5f)
        assertEquals(42.5f, digest.peakTempC, 0.01f)
        assertEquals(70, digest.minBatteryPct)
        assertEquals(ConnectionEventType.SOUND_ALERT.label, digest.topAlertLabel)
        assertEquals(3, digest.sampleCount)
    }

    @Test
    fun clipboardHistoryManager_deduplicatesCapsAndFilters() {
        var list = emptyList<com.example.model.ClipboardHistoryItem>()
        for (i in 1..12) {
            list = com.example.mqtt.ClipboardHistoryManager.record(
                existing = list,
                text = "clip item $i",
                source = if (i % 2 == 0) "Target" else "Controller",
                timestampMs = 1_000L + i
            )
        }
        assertEquals(10, list.size)
        assertEquals("clip item 12", list.first().text)
        assertEquals("clip item 3", list.last().text)

        // Duplicate moves to top without growing list
        list = com.example.mqtt.ClipboardHistoryManager.record(
            existing = list,
            text = "clip item 5",
            source = "Controller",
            timestampMs = 2_000L
        )
        assertEquals(10, list.size)
        assertEquals("clip item 5", list.first().text)
        assertEquals(1, list.count { it.text == "clip item 5" })

        val matches = com.example.mqtt.ClipboardHistoryManager.filter(list, "item 12")
        assertEquals(1, matches.size)
        assertEquals("clip item 12", matches.first().text)
    }

    @Test
    fun soundGuardAndNewEnums_detectSustainedSpikeAndResolveActions() {
        val silent = ShortArray(400) { 0 }
        assertEquals(0, com.example.system.TargetSoundGuard.estimateDbSpl(silent))

        val loud = ShortArray(400) { i ->
            (18000.0 * sin(2.0 * PI * 600.0 * i / 8000.0)).toInt().toShort()
        }
        val loudDb = com.example.system.TargetSoundGuard.estimateDbSpl(loud)
        assertTrue("Expected loud sine >= 80 dB, got $loudDb", loudDb >= 80)

        val detector = com.example.system.TargetSoundGuard.SoundSpikeState(
            requiredHits = 2,
            hitWindowMs = 1_200L,
            cooldownMs = 20_000L
        )
        assertFalse(detector.onReading(82, 78, 1_000L))
        assertTrue(detector.onReading(85, 78, 1_500L))
        // Cooldown blocks immediate re-trigger
        assertFalse(detector.onReading(90, 78, 5_000L))
        assertFalse(detector.onReading(90, 78, 5_500L))
        // After cooldown, triggers again on 2 consecutive hits
        assertFalse(detector.onReading(86, 78, 25_000L))
        assertTrue(detector.onReading(88, 78, 25_400L))

        assertEquals(ConnectionEventType.SOUND_ALERT, ConnectionEventType.fromRaw("SOUND_ALERT"))
        assertEquals(ConnectionEventType.PERMISSION_REVOKED, ConnectionEventType.fromRaw("PERMISSION_REVOKED"))
        assertEquals(RemoteAction.SOUND_GUARD, RemoteAction.fromRaw("SOUND_GUARD"))
        assertEquals(RemoteAction.NOTIF_REPLY, RemoteAction.fromRaw("NOTIF_REPLY"))
        assertEquals(RemoteAction.NOTIF_ACTION, RemoteAction.fromRaw("NOTIF_ACTION"))
    }

    @Test
    fun imaAdpcmCodecAndRetentionPolicy_compressAndEnforceLoopExpiry() {
        val sr = 8000
        val sine = ShortArray(sr) { i ->
            (10000.0 * sin(2.0 * PI * 500.0 * i / sr)).toInt().toShort()
        }
        val encoded = com.example.mqtt.ImaAdpcmCodec.encode(sine)
        // 8000 samples * 2 bytes = 16000 PCM bytes -> ~4008 ADPCM bytes (~4:1 ratio)
        assertTrue("Expected ~4:1 compression, got ${encoded.size}", encoded.size in 4000..4020)

        val decoded = com.example.mqtt.ImaAdpcmCodec.decode(encoded)
        assertEquals(sine.size, decoded.size)

        // Verify reconstructed wave stays strongly correlated with input energy
        var origSq = 0.0
        var decSq = 0.0
        for (i in 200 until sine.size) {
            origSq += sine[i].toDouble() * sine[i].toDouble()
            decSq += decoded[i].toDouble() * decoded[i].toDouble()
        }
        val ratio = sqrt(decSq / origSq)
        assertTrue("Expected decoded RMS ratio near 1.0, got $ratio", ratio in 0.85..1.15)

        val silent = ShortArray(400) { 0 }
        assertFalse(com.example.mqtt.ImaAdpcmCodec.hasAudibleEnergy(silent))
        assertTrue(com.example.mqtt.ImaAdpcmCodec.hasAudibleEnergy(sine))
        assertEquals(0, com.example.mqtt.ImaAdpcmCodec.encode(ShortArray(0)).size)

        // Retention policy: 24h and 7d auto-delete + rolling cap
        val now = 1_700_000_000_000L
        val hour = 3_600_000L
        assertEquals(now + 24 * hour, com.example.mqtt.AudioLoopRetentionPolicy.expiresAtMs(now, 24))
        assertEquals(now + 168 * hour, com.example.mqtt.AudioLoopRetentionPolicy.expiresAtMs(now, 168))

        val metas = listOf(
            com.example.mqtt.AudioLoopRetentionPolicy.ClipMeta("old_exp", now - 25 * hour, now - hour),
            com.example.mqtt.AudioLoopRetentionPolicy.ClipMeta("c1", now - 6 * hour, now + 18 * hour),
            com.example.mqtt.AudioLoopRetentionPolicy.ClipMeta("c2", now - 5 * hour, now + 19 * hour),
            com.example.mqtt.AudioLoopRetentionPolicy.ClipMeta("c3", now - 4 * hour, now + 20 * hour),
            com.example.mqtt.AudioLoopRetentionPolicy.ClipMeta("c4", now - 3 * hour, now + 21 * hour),
            com.example.mqtt.AudioLoopRetentionPolicy.ClipMeta("c5", now - 2 * hour, now + 22 * hour),
            com.example.mqtt.AudioLoopRetentionPolicy.ClipMeta("c6", now - 1 * hour, now + 23 * hour)
        )
        val deleteIds = com.example.mqtt.AudioLoopRetentionPolicy.findExpiredOrOverflowIds(
            clips = metas,
            retentionHours = 24,
            maxClips = 5,
            nowMs = now
        )
        assertTrue(deleteIds.contains("old_exp"))
        assertTrue(deleteIds.contains("c1")) // oldest surviving over cap=5
        assertEquals(2, deleteIds.size)

        assertEquals(
            "Auto-del in 2d 0h",
            com.example.mqtt.AudioLoopRetentionPolicy.formatRemainingLabel(now + 48 * hour, now)
        )
        assertEquals(
            com.example.model.AudioLoopSource.LIVE_STREAM,
            com.example.model.AudioLoopSource.fromRaw("UNKNOWN")
        )
        assertEquals(
            com.example.model.AudioLoopSource.MIC_LOOP,
            com.example.model.AudioLoopSource.fromRaw("MIC_LOOP")
        )
    }

    @Test
    fun audioLoopClipFilterAndV24Config_filterAndSummarizeCorrectly() {
        val cfg = com.example.model.AudioLoopConfig()
        assertTrue(cfg.skipSilence)
        assertFalse(cfg.wifiOnly)
        assertFalse(cfg.autoStartWithStream)

        val clips = listOf(
            com.example.mqtt.AudioLoopClipFilter.FilterableClip("c1", "Office Phone", "LIVE_STREAM", 30L, 120_000L),
            com.example.mqtt.AudioLoopClipFilter.FilterableClip("c2", "Home Tablet", "MIC_LOOP", 60L, 240_000L),
            com.example.mqtt.AudioLoopClipFilter.FilterableClip("c3", "Office Backup", "MIC_LOOP", 45L, 1_100_000L)
        )

        assertEquals(3, com.example.mqtt.AudioLoopClipFilter.filter(clips, "ALL", "").size)
        assertEquals(
            listOf("c1"),
            com.example.mqtt.AudioLoopClipFilter.filter(clips, "LIVE_STREAM", "").map { it.id }
        )
        assertEquals(
            listOf("c2", "c3"),
            com.example.mqtt.AudioLoopClipFilter.filter(clips, "MIC_LOOP", "").map { it.id }
        )
        assertEquals(
            listOf("c1", "c3"),
            com.example.mqtt.AudioLoopClipFilter.filter(clips, "ALL", "office").map { it.id }
        )
        assertEquals(
            listOf("c3"),
            com.example.mqtt.AudioLoopClipFilter.filter(clips, "MIC_LOOP", "OFFICE").map { it.id }
        )

        assertEquals("500 B", com.example.mqtt.AudioLoopClipFilter.formatBytes(500L))
        assertEquals("117 KB", com.example.mqtt.AudioLoopClipFilter.formatBytes(120_000L))
        assertEquals("1.0 MB", com.example.mqtt.AudioLoopClipFilter.formatBytes(1_100_000L))
        assertEquals("45s", com.example.mqtt.AudioLoopClipFilter.formatDuration(45L))
        assertEquals("2m 15s", com.example.mqtt.AudioLoopClipFilter.formatDuration(135L))
        assertEquals("1h 5m", com.example.mqtt.AudioLoopClipFilter.formatDuration(3900L))
        assertEquals(
            "1 clip • 117 KB • 30s",
            com.example.mqtt.AudioLoopClipFilter.formatStorageSummary(120_000L, 30L, 1)
        )
        assertEquals(
            "3 clips • 1.3 MB • 2m 15s",
            com.example.mqtt.AudioLoopClipFilter.formatStorageSummary(1_460_000L, 135L, 3)
        )
    }
}


