package com.example.mqtt

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object CryptoAuth {

    fun signCommand(
        secretPin: String,
        commandId: String,
        action: String,
        payload: String,
        timestampMs: Long
    ): String {
        val canonical = "$commandId|$action|$payload|$timestampMs"
        return hmacSha256Hex(secretPin, canonical)
    }

    fun verifyCommandSignature(
        secretPin: String,
        commandId: String,
        action: String,
        payload: String,
        timestampMs: Long,
        providedSignature: String
    ): Boolean {
        if (secretPin.isBlank() || providedSignature.isBlank()) return false
        val expected = signCommand(secretPin, commandId, action, payload, timestampMs)
        return constantTimeEquals(expected, providedSignature)
    }

    fun signBody(secretPin: String, body: String): String {
        return hmacSha256Hex(secretPin, body)
    }

    fun verifyBody(secretPin: String, body: String, providedSignature: String): Boolean {
        if (secretPin.isBlank() || providedSignature.isBlank()) return false
        return constantTimeEquals(signBody(secretPin, body), providedSignature)
    }

    fun isTimestampFresh(timestampMs: Long, nowMs: Long = System.currentTimeMillis(), maxSkewMs: Long = DEFAULT_REPLAY_WINDOW_MS): Boolean {
        if (timestampMs <= 0L) return false
        return kotlin.math.abs(nowMs - timestampMs) <= maxSkewMs
    }

    private fun hmacSha256Hex(secret: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        val raw = mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
        return raw.joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.lowercase().toByteArray(StandardCharsets.UTF_8),
            b.lowercase().toByteArray(StandardCharsets.UTF_8)
        )
    }

    private const val DEFAULT_REPLAY_WINDOW_MS = 300_000L
}
