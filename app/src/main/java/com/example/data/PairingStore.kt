package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.model.CustomMacro
import com.example.model.CustomMacroStep
import com.example.model.DeviceRole
import com.example.model.PersistentStoreSnapshot
import com.example.model.RemoteAction
import com.example.model.SavedTargetDevice
import com.example.model.TargetLocalIdentity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class PairingStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _snapshot = MutableStateFlow(readSnapshotLocked())
    val snapshot: StateFlow<PersistentStoreSnapshot> = _snapshot.asStateFlow()

    init {
        ensureDefaults()
    }

    fun currentSnapshot(): PersistentStoreSnapshot = synchronized(this) {
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun ensureDefaults(): PersistentStoreSnapshot = synchronized(this) {
        val editor = prefs.edit()
        var changed = false
        if (prefs.getString(KEY_CONTROLLER_CLIENT_ID, null).isNullOrBlank()) {
            editor.putString(KEY_CONTROLLER_CLIENT_ID, "pl_ctrl_${UUID.randomUUID().toString().replace("-", "").take(12)}")
            changed = true
        }
        if (prefs.getString(KEY_TARGET_DEVICE_ID, null).isNullOrBlank()) {
            editor.putString(KEY_TARGET_DEVICE_ID, generateDeviceId())
            changed = true
        }
        if (prefs.getString(KEY_TARGET_SECRET_PIN, null).isNullOrBlank()) {
            editor.putString(KEY_TARGET_SECRET_PIN, encryptValue(generateSecretPin()))
            changed = true
        }
        if (prefs.getString(KEY_TARGET_DISPLAY_NAME, null).isNullOrBlank()) {
            editor.putString(KEY_TARGET_DISPLAY_NAME, defaultDeviceName())
            changed = true
        }
        if (!prefs.contains(KEY_AUTO_RECONNECT)) {
            editor.putBoolean(KEY_AUTO_RECONNECT, true)
            changed = true
        }
        if (changed) {
            editor.commit()
        }
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun updateTargetIdentity(
        customDeviceId: String,
        customSecretPin: String,
        customDisplayName: String
    ): Result<TargetLocalIdentity> = synchronized(this) {
        val cleanId = sanitizeDeviceId(customDeviceId)
        val cleanPin = customSecretPin.trim()
        val cleanName = customDisplayName.trim().take(48).ifBlank { defaultDeviceName() }

        if (cleanId.length < 4) {
            return Result.failure(IllegalArgumentException("Device_ID must be at least 4 characters (letters, digits, - or _)."))
        }
        if (cleanPin.length < MIN_PIN_LENGTH) {
            return Result.failure(IllegalArgumentException("Secret_PIN must be at least $MIN_PIN_LENGTH characters."))
        }

        prefs.edit()
            .putString(KEY_TARGET_DEVICE_ID, cleanId)
            .putString(KEY_TARGET_SECRET_PIN, encryptValue(cleanPin))
            .putString(KEY_TARGET_DISPLAY_NAME, cleanName)
            .commit()

        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(snap.targetIdentity)
    }

    fun regenerateTargetIdentity(): TargetLocalIdentity = synchronized(this) {
        val newId = generateDeviceId()
        val newPin = generateSecretPin()
        prefs.edit()
            .putString(KEY_TARGET_DEVICE_ID, newId)
            .putString(KEY_TARGET_SECRET_PIN, encryptValue(newPin))
            .commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap.targetIdentity
    }

    fun activateTargetMode(armed: Boolean = true): PersistentStoreSnapshot = synchronized(this) {
        ensureDefaults()
        prefs.edit()
            .putString(KEY_ROLE, DeviceRole.TARGET.name)
            .putBoolean(KEY_TARGET_ARMED, armed)
            .putBoolean(KEY_BOOT_RECOVERY_PENDING, false)
            .commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun saveAndActivateTarget(
        deviceId: String,
        secretPin: String,
        displayName: String
    ): Result<SavedTargetDevice> = synchronized(this) {
        val cleanId = sanitizeDeviceId(deviceId)
        val cleanPin = secretPin.trim()
        val cleanName = displayName.trim().take(48).ifBlank { cleanId }

        if (cleanId.length < 4) {
            return Result.failure(IllegalArgumentException("Device_ID must be at least 4 characters."))
        }
        if (cleanPin.length < MIN_PIN_LENGTH) {
            return Result.failure(IllegalArgumentException("Secret_PIN must be at least $MIN_PIN_LENGTH characters."))
        }

        val currentList = readSavedTargetsLocked().toMutableList()
        val newDevice = SavedTargetDevice(
            deviceId = cleanId,
            secretPin = cleanPin,
            displayName = cleanName,
            addedAtMs = System.currentTimeMillis()
        )
        val existingIdx = currentList.indexOfFirst { it.deviceId == cleanId }
        if (existingIdx >= 0) {
            currentList[existingIdx] = newDevice
        } else {
            currentList.add(0, newDevice)
        }

        prefs.edit()
            .putString(KEY_SAVED_TARGETS_JSON, encryptValue(encodeSavedTargets(currentList)))
            .putString(KEY_ACTIVE_TARGET_ID, cleanId)
            .putString(KEY_ROLE, DeviceRole.CONTROLLER.name)
            .putBoolean(KEY_TARGET_ARMED, false)
            .putBoolean(KEY_AUTO_RECONNECT, true)
            .commit()

        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(newDevice)
    }

    fun selectSavedTarget(deviceId: String): PersistentStoreSnapshot = synchronized(this) {
        prefs.edit()
            .putString(KEY_ACTIVE_TARGET_ID, deviceId)
            .putString(KEY_ROLE, DeviceRole.CONTROLLER.name)
            .putBoolean(KEY_TARGET_ARMED, false)
            .commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun removeSavedTarget(deviceId: String): PersistentStoreSnapshot = synchronized(this) {
        val updated = readSavedTargetsLocked().filterNot { it.deviceId == deviceId }
        val nextActive = updated.firstOrNull()?.deviceId.orEmpty()
        val nextRole = if (updated.isEmpty()) DeviceRole.UNSET else DeviceRole.CONTROLLER
        prefs.edit()
            .putString(KEY_SAVED_TARGETS_JSON, encryptValue(encodeSavedTargets(updated)))
            .putString(KEY_ACTIVE_TARGET_ID, nextActive)
            .putString(KEY_ROLE, nextRole.name)
            .commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun exitRoleToSetup(clearSavedDevices: Boolean = false): PersistentStoreSnapshot = synchronized(this) {
        val editor = prefs.edit()
            .putString(KEY_ROLE, DeviceRole.UNSET.name)
            .putBoolean(KEY_TARGET_ARMED, false)
            .putBoolean(KEY_BOOT_RECOVERY_PENDING, false)
        if (clearSavedDevices) {
            editor.remove(KEY_SAVED_TARGETS_JSON)
            editor.remove(KEY_ACTIVE_TARGET_ID)
        }
        editor.commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun setAutoReconnect(enabled: Boolean): PersistentStoreSnapshot = synchronized(this) {
        prefs.edit().putBoolean(KEY_AUTO_RECONNECT, enabled).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun setBootRecoveryPending(pending: Boolean) = synchronized(this) {
        prefs.edit().putBoolean(KEY_BOOT_RECOVERY_PENDING, pending).commit()
        _snapshot.value = readSnapshotLocked()
    }

    fun setTargetNotifOtpOnly(enabled: Boolean): PersistentStoreSnapshot = synchronized(this) {
        prefs.edit().putBoolean(KEY_TARGET_NOTIF_OTP_ONLY, enabled).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun setCustomBrokerUrl(rawUrl: String): Result<String> = synchronized(this) {
        val trimmed = rawUrl.trim()
        val normalized = if (trimmed.isEmpty()) {
            ""
        } else {
            normalizeWssBrokerUrl(trimmed)
                ?: return Result.failure(IllegalArgumentException("Broker URL must be a valid wss://host[:port][/path] endpoint."))
        }
        prefs.edit().putString(KEY_CUSTOM_BROKER_URL, normalized).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(snap.effectiveBrokerUrl)
    }

    fun saveCustomMacro(name: String, steps: List<CustomMacroStep>): Result<CustomMacro> = synchronized(this) {
        val cleanName = name.trim().take(32)
        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("Macro name must be at least 2 characters."))
        }
        val cleanSteps = steps.take(6).map {
            CustomMacroStep(action = it.action, payload = it.payload.trim().take(240))
        }
        if (cleanSteps.isEmpty()) {
            return Result.failure(IllegalArgumentException("Add at least 1 action step."))
        }
        val macro = CustomMacro(
            id = "macro_${UUID.randomUUID().toString().replace("-", "").take(10)}",
            name = cleanName,
            steps = cleanSteps
        )
        val updated = (listOf(macro) + readCustomMacrosLocked()).take(20)
        prefs.edit()
            .putString(KEY_CUSTOM_MACROS_JSON, encryptValue(encodeCustomMacros(updated)))
            .commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(macro)
    }

    fun deleteCustomMacro(macroId: String): PersistentStoreSnapshot = synchronized(this) {
        val updated = readCustomMacrosLocked().filterNot { it.id == macroId }
        prefs.edit()
            .putString(KEY_CUSTOM_MACROS_JSON, encryptValue(encodeCustomMacros(updated)))
            .commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    private fun readSnapshotLocked(): PersistentStoreSnapshot {
        val savedTargets = readSavedTargetsLocked()
        val customMacros = readCustomMacrosLocked()
        val role = DeviceRole.fromRaw(prefs.getString(KEY_ROLE, DeviceRole.UNSET.name))
        val activeTargetId = prefs.getString(KEY_ACTIVE_TARGET_ID, "").orEmpty()
        val targetIdentity = TargetLocalIdentity(
            deviceId = prefs.getString(KEY_TARGET_DEVICE_ID, "").orEmpty(),
            secretPin = decryptValue(prefs.getString(KEY_TARGET_SECRET_PIN, "").orEmpty()),
            displayName = prefs.getString(KEY_TARGET_DISPLAY_NAME, defaultDeviceName()).orEmpty(),
            armed = prefs.getBoolean(KEY_TARGET_ARMED, false),
            notifOtpOnly = prefs.getBoolean(KEY_TARGET_NOTIF_OTP_ONLY, false)
        )
        val rawBroker = prefs.getString(KEY_CUSTOM_BROKER_URL, "").orEmpty()
        val safeBroker = normalizeWssBrokerUrl(rawBroker).orEmpty()
        return PersistentStoreSnapshot(
            role = role,
            activeTargetId = activeTargetId,
            controllerClientId = prefs.getString(KEY_CONTROLLER_CLIENT_ID, "").orEmpty(),
            savedTargets = savedTargets,
            targetIdentity = targetIdentity,
            autoReconnectEnabled = prefs.getBoolean(KEY_AUTO_RECONNECT, true),
            bootRecoveryPending = prefs.getBoolean(KEY_BOOT_RECOVERY_PENDING, false),
            customMacros = customMacros,
            customBrokerUrl = safeBroker
        )
    }

    private fun readSavedTargetsLocked(): List<SavedTargetDevice> {
        val rawStored = prefs.getString(KEY_SAVED_TARGETS_JSON, null).orEmpty()
        val raw = decryptValue(rawStored)
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("deviceId").trim()
                    val pin = obj.optString("secretPin").trim()
                    if (id.isNotBlank() && pin.isNotBlank()) {
                        add(
                            SavedTargetDevice(
                                deviceId = id,
                                secretPin = pin,
                                displayName = obj.optString("displayName", id).ifBlank { id },
                                addedAtMs = obj.optLong("addedAtMs", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeSavedTargets(list: List<SavedTargetDevice>): String {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("deviceId", item.deviceId)
                    put("secretPin", item.secretPin)
                    put("displayName", item.displayName)
                    put("addedAtMs", item.addedAtMs)
                }
            )
        }
        return arr.toString()
    }

    private fun readCustomMacrosLocked(): List<CustomMacro> {
        val rawStored = prefs.getString(KEY_CUSTOM_MACROS_JSON, null).orEmpty()
        val raw = decryptValue(rawStored)
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim().take(32)
                    val stepsArr = obj.optJSONArray("steps") ?: continue
                    val steps = buildList {
                        for (j in 0 until minOf(stepsArr.length(), 6)) {
                            val stepObj = stepsArr.optJSONObject(j) ?: continue
                            val actionRaw = stepObj.optString("action").trim()
                            val action = RemoteAction.entries.firstOrNull { it.name == actionRaw } ?: continue
                            add(CustomMacroStep(action = action, payload = stepObj.optString("payload", "").take(240)))
                        }
                    }
                    if (id.isNotBlank() && name.isNotBlank() && steps.isNotEmpty()) {
                        add(CustomMacro(id = id, name = name, steps = steps))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeCustomMacros(list: List<CustomMacro>): String {
        val arr = JSONArray()
        list.take(20).forEach { macro ->
            val stepsArr = JSONArray()
            macro.steps.take(6).forEach { step ->
                stepsArr.put(
                    JSONObject().apply {
                        put("action", step.action.name)
                        put("payload", step.payload)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("id", macro.id)
                    put("name", macro.name)
                    put("steps", stepsArr)
                }
            )
        }
        return arr.toString()
    }

    private fun defaultDeviceName(): String {
        val mfg = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val name = when {
            mfg.isBlank() && model.isBlank() -> "Android Phone"
            model.startsWith(mfg, ignoreCase = true) -> model
            else -> "$mfg $model".trim()
        }
        return name.take(48).ifBlank { "Android Phone" }
    }

    private fun encryptValue(plaintext: String): String {
        if (plaintext.isBlank()) return ""
        return runCatching {
            val key = getOrCreateKeystoreKey() ?: return plaintext
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            ENC_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault(plaintext)
    }

    private fun decryptValue(stored: String): String {
        if (stored.isBlank()) return ""
        if (!stored.startsWith(ENC_PREFIX)) return stored
        return runCatching {
            val payload = Base64.decode(stored.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
            if (payload.size <= GCM_IV_LEN) return ""
            val iv = payload.copyOfRange(0, GCM_IV_LEN)
            val ciphertext = payload.copyOfRange(GCM_IV_LEN, payload.size)
            val key = getOrCreateKeystoreKey() ?: return ""
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        }.getOrDefault("")
    }

    private fun getOrCreateKeystoreKey(): SecretKey? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (keyStore.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        keyGenerator.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return keyGenerator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "pulselink_persistent_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "pulselink_prefs_aes_key"
        private const val ENC_PREFIX = "v1:"
        private const val GCM_IV_LEN = 12
        const val MIN_PIN_LENGTH = 8

        private const val KEY_ROLE = "active_role"
        private const val KEY_ACTIVE_TARGET_ID = "active_target_id"
        private const val KEY_CONTROLLER_CLIENT_ID = "controller_client_id"
        private const val KEY_SAVED_TARGETS_JSON = "saved_targets_json"
        private const val KEY_TARGET_DEVICE_ID = "target_device_id"
        private const val KEY_TARGET_SECRET_PIN = "target_secret_pin"
        private const val KEY_TARGET_DISPLAY_NAME = "target_display_name"
        private const val KEY_TARGET_ARMED = "target_armed"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect_enabled"
        private const val KEY_BOOT_RECOVERY_PENDING = "boot_recovery_pending"
        private const val KEY_CUSTOM_MACROS_JSON = "custom_macros_json"
        private const val KEY_TARGET_NOTIF_OTP_ONLY = "target_notif_otp_only"
        private const val KEY_CUSTOM_BROKER_URL = "custom_broker_url"

        fun sanitizeDeviceId(raw: String): String {
            return raw.trim()
                .replace(Regex("[^A-Za-z0-9_\\-]"), "")
                .take(48)
        }

        fun normalizeWssBrokerUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > 256) return null
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("wss", ignoreCase = true)) return null
            val host = uri.host?.trim().orEmpty()
            if (host.isEmpty() || !uri.userInfo.isNullOrEmpty()) return null
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val pathPart = uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/mqtt"
            return "wss://$host$portPart$pathPart"
        }

        fun generateDeviceId(): String {
            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            val rnd = SecureRandom()
            val suffix = buildString(8) {
                repeat(8) { append(chars[rnd.nextInt(chars.length)]) }
            }
            return "PL-$suffix"
        }

        fun generateSecretPin(): String {
            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            val rnd = SecureRandom()
            return buildString(12) {
                repeat(12) { append(chars[rnd.nextInt(chars.length)]) }
            }
        }

        fun buildQrPayload(deviceId: String, secretPin: String, displayName: String): String {
            return Uri.Builder()
                .scheme("pulselink")
                .authority("pair")
                .appendQueryParameter("id", deviceId)
                .appendQueryParameter("pin", secretPin)
                .appendQueryParameter("name", displayName.take(40))
                .build()
                .toString()
        }

        fun parseQrPayload(raw: String): Triple<String, String, String>? {
            val trimmed = raw.trim()
            if (trimmed.startsWith("pulselink://", ignoreCase = true)) {
                val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
                val id = sanitizeDeviceId(uri.getQueryParameter("id").orEmpty())
                val pin = uri.getQueryParameter("pin").orEmpty().trim()
                val name = uri.getQueryParameter("name").orEmpty().trim().ifBlank { id }
                if (id.length >= 4 && pin.length >= MIN_PIN_LENGTH) {
                    return Triple(id, pin, name)
                }
            }
            if (trimmed.startsWith("{")) {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
                val id = sanitizeDeviceId(obj.optString("deviceId", obj.optString("id")))
                val pin = obj.optString("secretPin", obj.optString("pin")).trim()
                val name = obj.optString("name", id).trim().ifBlank { id }
                if (id.length >= 4 && pin.length >= MIN_PIN_LENGTH) {
                    return Triple(id, pin, name)
                }
            }
            return null
        }
    }
}
