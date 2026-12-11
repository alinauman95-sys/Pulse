package com.example

import com.example.data.PairingStore
import com.example.model.CameraLensOption
import com.example.model.ConnectionEventType
import com.example.model.GuardSensitivity
import com.example.model.RemoteAction
import com.example.model.StreamAudioState
import com.example.model.StreamAutoStopOption
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.mqtt.CryptoAuth
import com.example.mqtt.G711UlawCodec
import com.example.mqtt.MqttTopicSubscription
import com.example.mqtt.MqttWebSocketClient
import com.example.mqtt.MqttWillConfig
import com.example.mqtt.PulseTopics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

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

        val guardPayload = "{\"enabled\":true,\"lens\":\"BACK\",\"sensitivity\":\"HIGH\",\"siren\":true}"
        val guardSig = CryptoAuth.signCommand(pin, "cmd-g-1", RemoteAction.GUARD_MODE.name, guardPayload, ts)
        assertTrue(CryptoAuth.verifyCommandSignature(pin, "cmd-g-1", RemoteAction.GUARD_MODE.name, guardPayload, ts, guardSig))
    }
}
