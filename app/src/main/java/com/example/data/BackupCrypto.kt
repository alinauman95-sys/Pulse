package com.example.data

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cross-platform encrypted backup codec & geofence/schedule math helpers.
 *
 * Envelope format ("PLBACKUP1:" + base64(utf8(json))) is byte-for-byte compatible
 * with WebCrypto PBKDF2-HMAC-SHA256 (100,000 iterations) + AES-256-GCM in controller.html.
 */
object BackupCrypto {

    const val BACKUP_PREFIX = "PLBACKUP1:"
    const val DROP_PREFIX = "PLGCM1:"
    const val MIN_PASSPHRASE_LENGTH = 8
    const val PBKDF2_ITERATIONS = 100_000
    private const val PASSCODE_ITERATIONS = 50_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val MAX_ENVELOPE_CHARS = 524_288

    fun encryptJsonPayload(plaintextJson: String, passphrase: String): Result<String> {
        val cleanPass = passphrase
        if (cleanPass.length < MIN_PASSPHRASE_LENGTH) {
            return Result.failure(
                IllegalArgumentException("Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters.")
            )
        }
        return runCatching {
            val rnd = SecureRandom()
            val salt = ByteArray(SALT_BYTES).also { rnd.nextBytes(it) }
            val iv = ByteArray(IV_BYTES).also { rnd.nextBytes(it) }
            val key = deriveAesKey(cleanPass, salt, PBKDF2_ITERATIONS)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val ctBytes = cipher.doFinal(plaintextJson.toByteArray(StandardCharsets.UTF_8))

            val envelopeJson = buildString {
                append("{\"v\":1,\"kdf\":\"PBKDF2-SHA256\",\"iter\":")
                append(PBKDF2_ITERATIONS)
                append(",\"salt\":\"")
                append(encodeBase64(salt))
                append("\",\"iv\":\"")
                append(encodeBase64(iv))
                append("\",\"ct\":\"")
                append(encodeBase64(ctBytes))
                append("\"}")
            }
            BACKUP_PREFIX + encodeBase64(envelopeJson.toByteArray(StandardCharsets.UTF_8))
        }
    }

    fun decryptJsonPayload(rawEnvelope: String, passphrase: String): Result<String> {
        val cleanPass = passphrase
        if (cleanPass.length < MIN_PASSPHRASE_LENGTH) {
            return Result.failure(
                IllegalArgumentException("Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters.")
            )
        }
        val trimmed = rawEnvelope.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_ENVELOPE_CHARS) {
            return Result.failure(IllegalArgumentException("Backup payload is empty or exceeds size limit."))
        }
        return runCatching {
            val envelopeJson = if (trimmed.startsWith(BACKUP_PREFIX)) {
                val b64Body = trimmed.removePrefix(BACKUP_PREFIX).trim()
                String(decodeBase64(b64Body), StandardCharsets.UTF_8)
            } else if (trimmed.startsWith("{")) {
                trimmed
            } else {
                throw IllegalArgumentException("Unrecognized backup format (expected PLBACKUP1: header).")
            }

            val version = extractJsonInt(envelopeJson, "v")
            val iter = extractJsonInt(envelopeJson, "iter")
            val kdf = extractJsonString(envelopeJson, "kdf")
            val saltB64 = extractJsonString(envelopeJson, "salt")
            val ivB64 = extractJsonString(envelopeJson, "iv")
            val ctB64 = extractJsonString(envelopeJson, "ct")

            if (version != 1 || kdf != "PBKDF2-SHA256") {
                throw IllegalArgumentException("Unsupported backup version or KDF.")
            }
            if (iter !in 50_000..500_000) {
                throw IllegalArgumentException("Invalid key derivation iteration count.")
            }
            val salt = decodeBase64(saltB64)
            val iv = decodeBase64(ivB64)
            val ct = decodeBase64(ctB64)
            if (salt.size != SALT_BYTES || iv.size != IV_BYTES || ct.size <= 16) {
                throw IllegalArgumentException("Corrupted backup salt, IV, or ciphertext.")
            }

            val key = deriveAesKey(cleanPass, salt, iter)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val ptBytes = cipher.doFinal(ct)
            String(ptBytes, StandardCharsets.UTF_8)
        }.recoverCatching { err ->
            if (err is javax.crypto.AEADBadTagException) {
                throw IllegalArgumentException("Incorrect passphrase or tampered backup data.")
            }
            throw err
        }
    }

    fun encryptPinGcm(plaintextBytes: ByteArray, secretPin: String): Result<String> {
        val cleanPin = secretPin.trim()
        if (cleanPin.length < 4) {
            return Result.failure(IllegalArgumentException("Secret PIN too short for drop encryption."))
        }
        return runCatching {
            val rnd = SecureRandom()
            val salt = ByteArray(SALT_BYTES).also { rnd.nextBytes(it) }
            val iv = ByteArray(IV_BYTES).also { rnd.nextBytes(it) }
            val key = deriveFastPinKey(cleanPin, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val ctBytes = cipher.doFinal(plaintextBytes)
            val json = buildString {
                append("{\"v\":1,\"kdf\":\"SHA256-SALT\",\"salt\":\"")
                append(encodeBase64(salt))
                append("\",\"iv\":\"")
                append(encodeBase64(iv))
                append("\",\"ct\":\"")
                append(encodeBase64(ctBytes))
                append("\"}")
            }
            DROP_PREFIX + encodeBase64(json.toByteArray(StandardCharsets.UTF_8))
        }
    }

    fun decryptPinGcm(rawEnvelope: String, secretPin: String): Result<ByteArray> {
        val cleanPin = secretPin.trim()
        if (cleanPin.length < 4) {
            return Result.failure(IllegalArgumentException("Secret PIN too short for drop decryption."))
        }
        val trimmed = rawEnvelope.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_ENVELOPE_CHARS) {
            return Result.failure(IllegalArgumentException("Encrypted drop payload exceeds limit or is empty."))
        }
        return runCatching {
            val json = if (trimmed.startsWith(DROP_PREFIX)) {
                String(decodeBase64(trimmed.removePrefix(DROP_PREFIX).trim()), StandardCharsets.UTF_8)
            } else if (trimmed.startsWith("{")) {
                trimmed
            } else {
                throw IllegalArgumentException("Unrecognized drop encryption header.")
            }
            val version = extractJsonInt(json, "v")
            val kdf = extractJsonString(json, "kdf")
            val salt = decodeBase64(extractJsonString(json, "salt"))
            val iv = decodeBase64(extractJsonString(json, "iv"))
            val ct = decodeBase64(extractJsonString(json, "ct"))
            if (version != 1 || kdf != "SHA256-SALT" || salt.size != SALT_BYTES || iv.size != IV_BYTES || ct.size <= 16) {
                throw IllegalArgumentException("Corrupted encrypted drop envelope.")
            }
            val key = deriveFastPinKey(cleanPin, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ct)
        }.recoverCatching { err ->
            if (err is javax.crypto.AEADBadTagException) {
                throw IllegalArgumentException("Drop authentication failed (wrong PIN or tampered data).")
            }
            throw err
        }
    }

    fun generateSaltHex(numBytes: Int = 16): String {
        val bytes = ByteArray(numBytes.coerceIn(8, 32))
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hashPasscode(passcode: String, saltHex: String): String {
        val salt = saltHex.toByteArray(StandardCharsets.UTF_8)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passcode.toCharArray(), salt, PASSCODE_ITERATIONS, KEY_BITS)
        val raw = try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return raw.joinToString("") { "%02x".format(it) }
    }

    fun verifyPasscode(passcode: String, saltHex: String, expectedHex: String): Boolean {
        if (passcode.isEmpty() || saltHex.isBlank() || expectedHex.isBlank()) return false
        val actual = hashPasscode(passcode, saltHex)
        if (actual.length != expectedHex.length) return false
        var diff = 0
        for (i in actual.indices) {
            diff = diff or (actual[i].code xor expectedHex[i].code)
        }
        return diff == 0
    }

    private fun deriveFastPinKey(secretPin: String, salt: ByteArray): SecretKeySpec {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        md.update(secretPin.toByteArray(StandardCharsets.UTF_8))
        return SecretKeySpec(md.digest(), "AES")
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val raw = try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return SecretKeySpec(raw, "AES")
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite()) return Double.NaN
        val earthRadiusM = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2.0).pow(2) + cos(radLat1) * cos(radLat2) * sin(dLon / 2.0).pow(2)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return earthRadiusM * c
    }

    fun isInNightWindow(
        nowHour: Int,
        nowMinute: Int,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ): Boolean {
        val nowTotal = nowHour.coerceIn(0, 23) * 60 + nowMinute.coerceIn(0, 59)
        val startTotal = startHour.coerceIn(0, 23) * 60 + startMinute.coerceIn(0, 59)
        val endTotal = endHour.coerceIn(0, 23) * 60 + endMinute.coerceIn(0, 59)
        return when {
            startTotal == endTotal -> false
            startTotal < endTotal -> nowTotal in startTotal until endTotal
            else -> nowTotal >= startTotal || nowTotal < endTotal
        }
    }

    private fun extractJsonString(json: String, key: String): String {
        val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"([^\"]*)\"")
        return regex.find(json)?.groupValues?.get(1) ?: ""
    }

    private fun extractJsonInt(json: String, key: String): Int {
        val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*(\\d+)")
        return regex.find(json)?.groupValues?.get(1)?.toIntOrNull() ?: -1
    }

    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    internal fun encodeBase64(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val hasB1 = i + 1 < data.size
            val hasB2 = i + 2 < data.size
            val b1 = if (hasB1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) data[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(B64_ALPHABET[(triple ushr 18) and 0x3F])
            out.append(B64_ALPHABET[(triple ushr 12) and 0x3F])
            out.append(if (hasB1) B64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
            out.append(if (hasB2) B64_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    internal fun decodeBase64(input: String): ByteArray {
        val clean = input.trim().filterNot { it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        if (clean.length % 4 != 0) throw IllegalArgumentException("Invalid Base64 length.")
        val firstPad = clean.indexOf('=')
        if (firstPad >= 0 && (firstPad < clean.length - 2 || (firstPad == clean.length - 2 && clean.last() != '='))) {
            throw IllegalArgumentException("Invalid Base64 padding.")
        }
        val padding = if (firstPad >= 0) clean.length - firstPad else 0
        val outLen = (clean.length / 4) * 3 - padding
        val out = ByteArray(outLen.coerceAtLeast(0))
        var outIdx = 0
        var i = 0
        while (i < clean.length) {
            val c0 = decodeChar(clean[i])
            val c1 = decodeChar(clean[i + 1])
            val c2 = if (clean[i + 2] == '=') 0 else decodeChar(clean[i + 2])
            val c3 = if (clean[i + 3] == '=') 0 else decodeChar(clean[i + 3])
            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIdx < out.size) out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (clean[i + 2] != '=' && outIdx < out.size) out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (clean[i + 3] != '=' && outIdx < out.size) out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }

    private fun decodeChar(c: Char): Int {
        val idx = B64_ALPHABET.indexOf(c)
        if (idx < 0) throw IllegalArgumentException("Invalid Base64 character.")
        return idx
    }
}
