package com.example

import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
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
import com.example.model.DisplayKioskState
import com.example.model.DndFilterMode
import com.example.model.GuestAccessConfig
import com.example.model.LanEndpointInfo
import com.example.model.PersistentStoreSnapshot
import com.example.model.RemoteAction
import com.example.model.RemoteFileItem
import com.example.model.SavedTargetDevice
import com.example.model.TelemetrySample
import com.example.mqtt.CryptoAuth
import com.example.mqtt.PulseTopics
import com.example.system.PulseControlWidgetProvider
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("PulseLink", appName)
  }

  @Test
  fun `qrPayload round trips custom broker and omits default`() {
    val defaultQr = PairingStore.buildQrPayload(
      deviceId = "PL-QRTEST1",
      secretPin = "PIN12345678",
      displayName = "Pixel Test",
      customBrokerUrl = "wss://broker.hivemq.com:8884/mqtt"
    )
    assertFalse(defaultQr.contains("broker="))
    val parsedDefault = PairingStore.parseQrPayloadWithBroker(defaultQr)
    assertNotNull(parsedDefault)
    assertEquals("PL-QRTEST1", parsedDefault?.deviceId)
    assertEquals("PIN12345678", parsedDefault?.secretPin)
    assertNull(parsedDefault?.brokerUrl)

    val customUrl = "wss://broker.emqx.io:8084/mqtt"
    val customQr = PairingStore.buildQrPayload(
      deviceId = "PL-QRTEST2",
      secretPin = "PIN87654321",
      displayName = "Galaxy Test",
      customBrokerUrl = customUrl
    )
    val parsedCustom = PairingStore.parseQrPayloadWithBroker(customQr)
    assertNotNull(parsedCustom)
    assertEquals(customUrl, parsedCustom?.brokerUrl)

    val jsonQr = """{"deviceId":"PL-JSON99","secretPin":"SECRET9988","name":"Deck","broker":"wss://test.mosquitto.org:8081/mqtt"}"""
    val parsedJson = PairingStore.parseQrPayloadWithBroker(jsonQr)
    assertEquals("PL-JSON99", parsedJson?.deviceId)
    assertEquals("wss://test.mosquitto.org:8081/mqtt", parsedJson?.brokerUrl)
  }

  @Test
  fun `widget broadcast requires per-install token and rejects forged intents`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val forgedMissing = Intent(PulseControlWidgetProvider.ACTION_WIDGET_LOCK)
    assertFalse(PulseControlWidgetProvider.isValidWidgetToken(context, forgedMissing))

    val forgedWrong = Intent(PulseControlWidgetProvider.ACTION_WIDGET_LOCK).apply {
      putExtra(PulseControlWidgetProvider.EXTRA_WIDGET_TOKEN, "00000000000000000000000000000000")
    }
    assertFalse(PulseControlWidgetProvider.isValidWidgetToken(context, forgedWrong))

    val validToken = PulseControlWidgetProvider.getOrCreateWidgetToken(context)
    assertTrue(validToken.length >= 32)
    val genuineIntent = Intent(PulseControlWidgetProvider.ACTION_WIDGET_LOCK).apply {
      putExtra(PulseControlWidgetProvider.EXTRA_WIDGET_TOKEN, validToken)
    }
    assertTrue(PulseControlWidgetProvider.isValidWidgetToken(context, genuineIntent))
  }

  @Test
  fun `parseMedia rejects blank media id even with valid HMAC`() {
    val pin = "A9K2M7P4R8T3"
    val ts = System.currentTimeMillis()
    val blankIdSig = CryptoAuth.signBody(pin, "|SHELL|$ts")
    val blankIdJson = JSONObject().apply {
      put("id", "   ")
      put("kind", "SHELL")
      put("output", "uid=0")
      put("ts", ts)
      put("sig", blankIdSig)
    }.toString()
    assertNull(PulseTopics.parseMedia(blankIdJson, pin))

    val validSig = CryptoAuth.signBody(pin, "sh-1|SHELL|$ts")
    val validJson = JSONObject().apply {
      put("id", "sh-1")
      put("kind", "SHELL")
      put("output", "Linux ok")
      put("ts", ts)
      put("sig", validSig)
    }.toString()
    assertNotNull(PulseTopics.parseMedia(validJson, pin))
  }

  @Test
  fun `new media envelopes clip display fileList fileChunk and guest gsig round trip`() {
    val adminPin = "ADMINKEY1234"
    val guestPin = "GUESTKEY5678"
    val jpegStub = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x42, 0xFF.toByte(), 0xD9.toByte())
    val b64 = Base64.encodeToString(jpegStub, Base64.NO_WRAP)

    val clipJson = PulseTopics.buildSignedClipFrameJson(
      frameId = "cf-1",
      clipId = "clip_01",
      frameIndex = 2,
      totalFrames = 4,
      source = "MOTION",
      reason = "Motion 32%",
      lens = CameraLensOption.FRONT,
      base64Jpeg = b64,
      secretPin = adminPin,
      guestPin = guestPin
    )
    val clipAsAdmin = PulseTopics.parseMedia(clipJson, adminPin) as? PulseTopics.ParsedMedia.ClipFrame
    val clipAsGuest = PulseTopics.parseMedia(clipJson, guestPin) as? PulseTopics.ParsedMedia.ClipFrame
    assertNotNull(clipAsAdmin)
    assertNotNull(clipAsGuest)
    assertEquals("clip_01", clipAsGuest?.clipId)
    assertEquals(2, clipAsGuest?.frameIndex)
    assertEquals(4, clipAsGuest?.totalFrames)
    assertArrayEquals(jpegStub, clipAsGuest?.jpegBytes)

    val displayJson = PulseTopics.buildSignedDisplayStatusJson(
      statusId = "ds-1",
      state = DisplayKioskState(
        brightnessPct = 72,
        autoBrightness = false,
        canWriteSettings = true,
        dndMode = DndFilterMode.PRIORITY,
        dndPolicyGranted = true,
        keepAwake = true
      ),
      secretPin = adminPin
    )
    val parsedDisplay = PulseTopics.parseMedia(displayJson, adminPin) as? PulseTopics.ParsedMedia.DisplayStatus
    assertNotNull(parsedDisplay)
    assertEquals(72, parsedDisplay?.state?.brightnessPct)
    assertEquals(DndFilterMode.PRIORITY, parsedDisplay?.state?.dndMode)
    assertTrue(parsedDisplay?.state?.keepAwake == true)

    val fileListJson = PulseTopics.buildSignedFileListJson(
      listId = "fl-1",
      folderLabel = "Downloads",
      items = listOf(
        RemoteFileItem("saf:doc1", "report.pdf", "application/pdf", 12_400L, 1_700_000_000_000L, "SAF"),
        RemoteFileItem("bad/../id", "evil.sh", "application/x-sh", 500L, 1_700_000_000_000L, "SAF")
      ),
      lanEndpoint = LanEndpointInfo("192.168.1.42", 42910, "tok_abc", 1_900_000_000_000L),
      secretPin = adminPin
    )
    val parsedList = PulseTopics.parseMedia(fileListJson, adminPin) as? PulseTopics.ParsedMedia.FileList
    assertNotNull(parsedList)
    assertEquals("Downloads", parsedList?.folderLabel)
    assertEquals(1, parsedList?.files?.size)
    assertEquals("saf:doc1", parsedList?.files?.first()?.id)
    assertEquals("192.168.1.42", parsedList?.lanEndpoint?.host)

    val chunkPayload = "chunk-bytes".toByteArray()
    val env = BackupCrypto.encryptPinGcm(chunkPayload, adminPin).getOrThrow()
    val chunkJson = PulseTopics.buildSignedFileChunkJson(
      chunkId = "fc-1",
      transferId = "tr-9",
      fileName = "archive.zip",
      mimeType = "application/zip",
      totalSizeBytes = 100L,
      chunkIndex = 1,
      totalChunks = 3,
      encryptedEnvelope = env,
      secretPin = adminPin
    )
    val parsedChunk = PulseTopics.parseMedia(chunkJson, adminPin) as? PulseTopics.ParsedMedia.FileChunk
    assertNotNull(parsedChunk)
    assertEquals("tr-9", parsedChunk?.transferId)
    assertEquals(1, parsedChunk?.chunkIndex)
    assertEquals(3, parsedChunk?.totalChunks)
    assertArrayEquals(chunkPayload, BackupCrypto.decryptPinGcm(parsedChunk!!.encryptedEnvelope, adminPin).getOrThrow())

    // Presence JSON signed with guestPin verifies for both Admin & Guest
    val presJson = PulseTopics.buildSignedPresenceJson("PL-G1", "ONLINE", "TARGET", adminPin, guestPin = guestPin)
    assertNotNull(PulseTopics.parseSignedPresence(presJson, adminPin, "PL-G1"))
    assertNotNull(PulseTopics.parseSignedPresence(presJson, guestPin, "PL-G1"))
    assertNull(PulseTopics.parseSignedPresence(presJson, "WRONGPIN99", "PL-G1"))
  }

  @Test
  fun `auditLogExporter builds redacted json and shares via FileProvider`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val snap = PersistentStoreSnapshot(
      role = DeviceRole.TARGET,
      savedTargets = listOf(SavedTargetDevice("PL-AUD2", "ADMINSECRET7", "Target")),
      brokerUsername = "mqttUser",
      brokerPassword = "mqttPassword",
      guestAccess = GuestAccessConfig(enabled = true, guestPin = "GUESTSECRET7", scope = AccessScopeProfile.STANDARD)
    )
    val json = AuditLogExporter.buildRedactedJson(
      snapshot = snap,
      events = listOf(ConnectionEventRecord("e1", ConnectionEventType.ACCESS_DENIED, "Blocked pin=ADMINSECRET7")),
      commands = listOf(CommandRecord("c1", RemoteAction.BROWSE_FILES, null, CommandStatus.ACKED, "Listed 3 files")),
      telemetryHistory = listOf(TelemetrySample(1_700_000_000_000L, 91, 31.2f, 62)),
      activeBrokerUrl = "wss://mqttUser:mqttPassword@broker.example.com:8884/mqtt"
    )
    assertFalse(json.contains("ADMINSECRET7"))
    assertFalse(json.contains("GUESTSECRET7"))
    assertFalse(json.contains("mqttPassword"))
    assertTrue(json.contains("pulselink-audit-v1"))

    val shareUri = AuditLogExporter.exportToShareUri(
      context = context,
      asJson = true,
      snapshot = snap,
      events = emptyList(),
      commands = emptyList(),
      telemetryHistory = emptyList(),
      activeBrokerUrl = "wss://broker.hivemq.com:8884/mqtt"
    ).getOrThrow()
    assertTrue(shareUri.toString().contains("fileprovider"))
  }
}
