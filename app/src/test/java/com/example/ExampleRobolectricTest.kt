package com.example

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.data.PairingStore
import com.example.mqtt.CryptoAuth
import com.example.mqtt.PulseTopics
import com.example.system.PulseControlWidgetProvider
import org.json.JSONObject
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
}
