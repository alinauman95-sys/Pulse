package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.model.AccessScopeProfile
import com.example.model.AlertPreferences
import com.example.model.AudioLoopConfig
import com.example.model.AudioLoopSource
import com.example.model.AutomationThenAction
import com.example.model.AutomationTrigger
import com.example.model.BackupImportSummary
import com.example.model.ControllerSecurityConfig
import com.example.model.CustomMacro
import com.example.model.CustomMacroStep
import com.example.model.DeviceRole
import com.example.model.GeofenceConfig
import com.example.model.GeofenceZone
import com.example.model.GuestAccessConfig
import com.example.model.IntruderWatchConfig
import com.example.model.PersistentStoreSnapshot
import com.example.model.QueuedCommand
import com.example.model.RemoteAction
import com.example.model.RetentionConfig
import com.example.model.RetentionDays
import com.example.model.SavedTargetDevice
import com.example.model.SmartAutomationRule
import com.example.model.TargetAutomationRules
import com.example.model.TargetLocalIdentity
import com.example.model.TelemetryAlertConfig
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

    fun updateTargetSecretPin(newPin: String): Result<TargetLocalIdentity> = synchronized(this) {
        val cleanPin = newPin.trim()
        if (cleanPin.length < MIN_PIN_LENGTH || cleanPin.length > 64 || cleanPin.any { it.isISOControl() }) {
            return Result.failure(IllegalArgumentException("Rotated Secret_PIN must be $MIN_PIN_LENGTH–64 valid characters."))
        }
        prefs.edit()
            .putString(KEY_TARGET_SECRET_PIN, encryptValue(cleanPin))
            .commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(snap.targetIdentity)
    }

    fun updateSavedTargetSecretPin(deviceId: String, newPin: String): Result<SavedTargetDevice> = synchronized(this) {
        val cleanId = sanitizeDeviceId(deviceId)
        val cleanPin = newPin.trim()
        if (cleanPin.length < MIN_PIN_LENGTH || cleanPin.length > 64) {
            return Result.failure(IllegalArgumentException("New Secret_PIN must be at least $MIN_PIN_LENGTH characters."))
        }
        val list = readSavedTargetsLocked().toMutableList()
        val idx = list.indexOfFirst { it.deviceId == cleanId }
        if (idx < 0) {
            return Result.failure(IllegalArgumentException("Saved target $cleanId not found."))
        }
        val updated = list[idx].copy(secretPin = cleanPin)
        list[idx] = updated
        prefs.edit()
            .putString(KEY_SAVED_TARGETS_JSON, encryptValue(encodeSavedTargets(list)))
            .commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(updated)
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

    fun updateBrokerConfig(
        primaryUrl: String,
        backupUrls: List<String>,
        username: String,
        password: String
    ): Result<PersistentStoreSnapshot> = synchronized(this) {
        val trimmedPrimary = primaryUrl.trim()
        val normalizedPrimary = if (trimmedPrimary.isEmpty()) {
            ""
        } else {
            normalizeWssBrokerUrl(trimmedPrimary)
                ?: return Result.failure(IllegalArgumentException("Primary broker URL must be a valid wss://host[:port][/path] endpoint."))
        }
        val normalizedBackups = buildList {
            for (raw in backupUrls.take(5)) {
                val clean = raw.trim()
                if (clean.isEmpty()) continue
                val norm = normalizeWssBrokerUrl(clean)
                    ?: return Result.failure(IllegalArgumentException("Invalid backup broker URL: $clean"))
                if (norm != normalizedPrimary.ifBlank { PUBLIC_BROKER_PRESETS.first().second } && !contains(norm)) {
                    add(norm)
                }
            }
        }
        val cleanUser = username.trim().take(128)
        val cleanPass = password.take(256)
        prefs.edit()
            .putString(KEY_CUSTOM_BROKER_URL, normalizedPrimary)
            .putString(KEY_BACKUP_BROKERS_JSON, JSONArray(normalizedBackups).toString())
            .putString(KEY_BROKER_USERNAME, encryptValue(cleanUser))
            .putString(KEY_BROKER_PASSWORD, encryptValue(cleanPass))
            .commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(snap)
    }

    fun updateGuestAccessConfig(config: GuestAccessConfig): Result<GuestAccessConfig> = synchronized(this) {
        val adminPin = decryptValue(prefs.getString(KEY_TARGET_SECRET_PIN, "").orEmpty())
        val cleanPin = config.guestPin.trim()
        val cleanLabel = config.label.trim().take(32).ifBlank { "Guest" }
        if (config.enabled) {
            if (cleanPin.length < MIN_PIN_LENGTH || cleanPin.length > 64 || cleanPin.any { it.isISOControl() }) {
                return Result.failure(IllegalArgumentException("Guest PIN must be $MIN_PIN_LENGTH–64 valid characters."))
            }
            if (cleanPin == adminPin) {
                return Result.failure(IllegalArgumentException("Guest PIN cannot be identical to Admin Secret PIN."))
            }
        }
        val clean = config.copy(
            guestPin = cleanPin,
            label = cleanLabel
        )
        val json = JSONObject().apply {
            put("enabled", clean.enabled)
            put("guestPin", clean.guestPin)
            put("scope", clean.scope.name)
            put("expiresAtMs", clean.expiresAtMs)
            put("label", clean.label)
        }.toString()
        prefs.edit().putString(KEY_GUEST_ACCESS_JSON, encryptValue(json)).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(clean)
    }

    fun setTargetSharedFolderUri(uriString: String): PersistentStoreSnapshot = synchronized(this) {
        prefs.edit().putString(KEY_TARGET_SHARED_TREE_URI, uriString.trim()).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun setLocationTrailMinutes(minutes: Int): PersistentStoreSnapshot = synchronized(this) {
        val safe = if (minutes in listOf(0, 2, 5, 15)) minutes else 0
        prefs.edit().putInt(KEY_LOCATION_TRAIL_MINUTES, safe).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun updateRetentionConfig(config: RetentionConfig): PersistentStoreSnapshot = synchronized(this) {
        val json = JSONObject().apply {
            put("clipsDays", config.clipsDays.days)
            put("trailDays", config.trailDays.days)
            put("timelineDays", config.timelineDays.days)
        }.toString()
        prefs.edit().putString(KEY_RETENTION_CONFIG_JSON, json).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun setAutoQueueWhenOffline(enabled: Boolean): PersistentStoreSnapshot = synchronized(this) {
        prefs.edit().putBoolean(KEY_AUTO_QUEUE_OFFLINE, enabled).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun saveQueuedCommands(list: List<QueuedCommand>): PersistentStoreSnapshot = synchronized(this) {
        val now = System.currentTimeMillis()
        val active = list.filterNot { it.isExpired(now) }.take(20)
        val arr = JSONArray()
        active.forEach { cmd ->
            arr.put(
                JSONObject().apply {
                    put("id", cmd.id)
                    put("targetDeviceId", cmd.targetDeviceId)
                    put("action", cmd.action.name)
                    put("payload", cmd.payload.orEmpty())
                    put("createdAtMs", cmd.createdAtMs)
                    put("expiresAtMs", cmd.expiresAtMs)
                }
            )
        }
        prefs.edit().putString(KEY_QUEUED_COMMANDS_JSON, arr.toString()).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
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

    fun updateTargetAutomationRules(rules: TargetAutomationRules): PersistentStoreSnapshot = synchronized(this) {
        val clean = rules.copy(
            lowBatteryThresholdPct = rules.lowBatteryThresholdPct.coerceIn(5, 35),
            nightStartHour = rules.nightStartHour.coerceIn(0, 23),
            nightStartMinute = rules.nightStartMinute.coerceIn(0, 59),
            nightEndHour = rules.nightEndHour.coerceIn(0, 23),
            nightEndMinute = rules.nightEndMinute.coerceIn(0, 59)
        )
        val json = JSONObject().apply {
            put("lowBatteryPanicEnabled", clean.lowBatteryPanicEnabled)
            put("lowBatteryThresholdPct", clean.lowBatteryThresholdPct)
            put("lowBatteryThrottleEnabled", clean.lowBatteryThrottleEnabled)
            put("shakeSosEnabled", clean.shakeSosEnabled)
            put("nightScheduleEnabled", clean.nightScheduleEnabled)
            put("nightStartHour", clean.nightStartHour)
            put("nightStartMinute", clean.nightStartMinute)
            put("nightEndHour", clean.nightEndHour)
            put("nightEndMinute", clean.nightEndMinute)
            put("nightArmGuard", clean.nightArmGuard)
            put("nightSilenceRinger", clean.nightSilenceRinger)
        }.toString()
        prefs.edit().putString(KEY_TARGET_RULES_JSON, json).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun updateGeofenceConfig(config: GeofenceConfig): PersistentStoreSnapshot = synchronized(this) {
        val validCoords = config.centerLat.isFinite() && config.centerLon.isFinite() &&
            config.centerLat in -90.0..90.0 && config.centerLon in -180.0..180.0
        val clean = config.copy(
            enabled = config.enabled && validCoords && !(config.centerLat == 0.0 && config.centerLon == 0.0),
            centerLat = if (validCoords) config.centerLat else 0.0,
            centerLon = if (validCoords) config.centerLon else 0.0,
            radiusMeters = config.radiusMeters.coerceIn(50, 50_000),
            autoPollMinutes = if (config.autoPollMinutes in listOf(0, 5, 15)) config.autoPollMinutes else 0
        )
        val json = JSONObject().apply {
            put("enabled", clean.enabled)
            put("centerLat", clean.centerLat)
            put("centerLon", clean.centerLon)
            put("radiusMeters", clean.radiusMeters)
            put("autoPollMinutes", clean.autoPollMinutes)
        }.toString()
        prefs.edit().putString(KEY_GEOFENCE_JSON, json).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun updateAlertPreferences(prefsConfig: AlertPreferences): PersistentStoreSnapshot = synchronized(this) {
        val json = JSONObject().apply {
            put("quietHoursEnabled", prefsConfig.quietHoursEnabled)
            put("quietStartHour", prefsConfig.quietStartHour.coerceIn(0, 23))
            put("quietStartMinute", prefsConfig.quietStartMinute.coerceIn(0, 59))
            put("quietEndHour", prefsConfig.quietEndHour.coerceIn(0, 23))
            put("quietEndMinute", prefsConfig.quietEndMinute.coerceIn(0, 59))
            put("vibrateOnCritical", prefsConfig.vibrateOnCritical)
            put("soundOnWarning", prefsConfig.soundOnWarning)
            put("vibrateOnWarning", prefsConfig.vibrateOnWarning)
            put("soundOnInfo", prefsConfig.soundOnInfo)
            put("suppressInfoInQuietHours", prefsConfig.suppressInfoInQuietHours)
        }.toString()
        prefs.edit().putString(KEY_ALERT_PREFS_JSON, json).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun updateGeofenceZones(zones: List<GeofenceZone>): PersistentStoreSnapshot = synchronized(this) {
        val arr = JSONArray()
        zones.take(8).forEach { z ->
            val valid = z.centerLat.isFinite() && z.centerLon.isFinite() &&
                z.centerLat in -90.0..90.0 && z.centerLon in -180.0..180.0 &&
                !(z.centerLat == 0.0 && z.centerLon == 0.0)
            if (valid && z.name.isNotBlank()) {
                arr.put(
                    JSONObject().apply {
                        put("id", z.id.take(40))
                        put("name", z.name.trim().take(28))
                        put("lat", z.centerLat)
                        put("lon", z.centerLon)
                        put("radius", z.radiusMeters.coerceIn(50, 50_000))
                        put("enabled", z.enabled)
                        put("enter", z.alertOnEnter)
                        put("exit", z.alertOnExit)
                    }
                )
            }
        }
        prefs.edit().putString(KEY_GEOFENCE_ZONES_JSON, arr.toString()).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun updateAudioLoopConfig(config: AudioLoopConfig): PersistentStoreSnapshot = synchronized(this) {
        val safeRetention = if (config.retentionHours >= 168) 168 else 24
        val safeSeg = if (config.segmentSeconds >= 60) 60 else 30
        val safeMax = config.maxClips.coerceIn(10, 300)
        val json = JSONObject().apply {
            put("retentionHours", safeRetention)
            put("segmentSeconds", safeSeg)
            put("maxClips", safeMax)
            put("source", config.source.name)
            put("skipSilence", config.skipSilence)
            put("wifiOnly", config.wifiOnly)
            put("autoStartWithStream", config.autoStartWithStream)
        }.toString()
        prefs.edit().putString(KEY_AUDIO_LOOP_CONFIG_JSON, json).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun updateIntruderWatchConfig(config: IntruderWatchConfig): PersistentStoreSnapshot = synchronized(this) {
        val json = JSONObject().apply {
            put("armed", config.armed)
            put("watchCharger", config.watchCharger)
            put("watchPickup", config.watchPickup)
            put("captureFrontSnap", config.captureFrontSnap)
            put("soundAlarm", config.soundAlarm)
        }.toString()
        prefs.edit().putString(KEY_INTRUDER_WATCH_JSON, json).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun updateControllerSecurityConfig(config: ControllerSecurityConfig): PersistentStoreSnapshot = synchronized(this) {
        val json = JSONObject().apply {
            put("appLockEnabled", config.appLockEnabled)
            put("confirmSensitiveCommands", config.confirmSensitiveCommands)
            put("autoPromptBiometric", config.autoPromptBiometric)
            put("passcodeHash", config.passcodeHash)
            put("passcodeSalt", config.passcodeSalt)
        }.toString()
        prefs.edit().putString(KEY_CONTROLLER_SECURITY_JSON, encryptValue(json)).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun saveSmartRule(
        name: String,
        trigger: AutomationTrigger,
        thresholdValue: Int,
        scheduleWindow: String,
        thenAction: AutomationThenAction,
        cooldownMinutes: Int = 5
    ): Result<SmartAutomationRule> = synchronized(this) {
        val cleanName = name.trim().take(40)
        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("Rule name must be at least 2 characters."))
        }
        val cleanWindow = scheduleWindow.trim().take(16).ifBlank { "23:00-07:00" }
        val rule = SmartAutomationRule(
            id = "rule_${UUID.randomUUID().toString().replace("-", "").take(10)}",
            name = cleanName,
            enabled = true,
            trigger = trigger,
            thresholdValue = thresholdValue.coerceIn(5, 85),
            scheduleWindow = cleanWindow,
            thenAction = thenAction,
            cooldownMinutes = cooldownMinutes.coerceIn(1, 180)
        )
        val updated = (listOf(rule) + readSmartRulesLocked()).take(20)
        prefs.edit().putString(KEY_SMART_RULES_JSON, encodeSmartRules(updated)).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(rule)
    }

    fun toggleSmartRule(ruleId: String): PersistentStoreSnapshot = synchronized(this) {
        val updated = readSmartRulesLocked().map { rule ->
            if (rule.id == ruleId) rule.copy(enabled = !rule.enabled) else rule
        }
        prefs.edit().putString(KEY_SMART_RULES_JSON, encodeSmartRules(updated)).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun deleteSmartRule(ruleId: String): PersistentStoreSnapshot = synchronized(this) {
        val updated = readSmartRulesLocked().filterNot { it.id == ruleId }
        prefs.edit().putString(KEY_SMART_RULES_JSON, encodeSmartRules(updated)).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun replaceSmartRulesFromRemote(rules: List<SmartAutomationRule>): PersistentStoreSnapshot = synchronized(this) {
        val clean = rules.take(20).map { rule ->
            rule.copy(
                name = rule.name.trim().take(40).ifBlank { "Rule" },
                thresholdValue = rule.thresholdValue.coerceIn(5, 85),
                scheduleWindow = rule.scheduleWindow.trim().take(16).ifBlank { "23:00-07:00" },
                cooldownMinutes = rule.cooldownMinutes.coerceIn(1, 180)
            )
        }
        prefs.edit().putString(KEY_SMART_RULES_JSON, encodeSmartRules(clean)).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun updateTelemetryAlertConfig(config: TelemetryAlertConfig): PersistentStoreSnapshot = synchronized(this) {
        val clean = config.copy(
            thermalThresholdC = config.thermalThresholdC.coerceIn(32.0f, 65.0f),
            lowBatteryThresholdPct = config.lowBatteryThresholdPct.coerceIn(5, 50)
        )
        val json = JSONObject().apply {
            put("enabled", clean.enabled)
            put("thermalThresholdC", clean.thermalThresholdC.toDouble())
            put("lowBatteryThresholdPct", clean.lowBatteryThresholdPct)
        }.toString()
        prefs.edit().putString(KEY_TELEMETRY_ALERTS_JSON, json).commit()
        val snap = readSnapshotLocked()
        _snapshot.value = snap
        snap
    }

    fun setAppLockPasscode(passcode: String): Result<ControllerSecurityConfig> = synchronized(this) {
        val clean = passcode.trim()
        if (clean.length !in 4..16) {
            return Result.failure(IllegalArgumentException("App Lock PIN must be 4–16 characters."))
        }
        val salt = BackupCrypto.generateSaltHex(16)
        val hash = BackupCrypto.hashPasscode(clean, salt)
        val current = readControllerSecurityLocked()
        val updated = current.copy(appLockEnabled = true, passcodeHash = hash, passcodeSalt = salt)
        updateControllerSecurityConfig(updated)
        Result.success(updated)
    }

    fun clearAppLockPasscode(): PersistentStoreSnapshot = synchronized(this) {
        val current = readControllerSecurityLocked()
        updateControllerSecurityConfig(current.copy(passcodeHash = "", passcodeSalt = ""))
    }

    fun verifyAppLockPasscode(passcode: String): Boolean = synchronized(this) {
        val current = readControllerSecurityLocked()
        if (!current.hasCustomPasscode) return false
        BackupCrypto.verifyPasscode(passcode.trim(), current.passcodeSalt, current.passcodeHash)
    }

    fun exportEncryptedBackup(passphrase: String): Result<String> = synchronized(this) {
        val snap = readSnapshotLocked()
        val targetsArr = JSONArray()
        snap.savedTargets.forEach { t ->
            targetsArr.put(
                JSONObject().apply {
                    put("deviceId", t.deviceId)
                    put("secretPin", t.secretPin)
                    put("displayName", t.displayName)
                    put("addedAtMs", t.addedAtMs)
                }
            )
        }
        val macrosArr = JSONArray()
        snap.customMacros.forEach { m ->
            val stepsArr = JSONArray()
            m.steps.forEach { s ->
                stepsArr.put(
                    JSONObject().apply {
                        put("action", s.action.name)
                        put("payload", s.payload)
                    }
                )
            }
            macrosArr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("name", m.name)
                    put("steps", stepsArr)
                }
            )
        }
        val rulesArr = JSONArray()
        snap.smartRules.take(20).forEach { r ->
            rulesArr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("enabled", r.enabled)
                    put("trigger", r.trigger.name)
                    put("thresholdValue", r.thresholdValue)
                    put("scheduleWindow", r.scheduleWindow)
                    put("thenAction", r.thenAction.name)
                    put("cooldownMinutes", r.cooldownMinutes)
                }
            )
        }
        val backupArr = JSONArray().apply { snap.backupBrokerUrls.forEach { put(it) } }
        val payloadJson = JSONObject().apply {
            put("format", "pulselink-backup-v1")
            put("exportedAtMs", System.currentTimeMillis())
            put("activeTargetId", snap.activeTargetId)
            put("customBrokerUrl", snap.customBrokerUrl)
            put("backupBrokerUrls", backupArr)
            put("brokerUsername", snap.brokerUsername)
            put("targets", targetsArr)
            put("macros", macrosArr)
            put("smartRules", rulesArr)
        }.toString()
        return@synchronized BackupCrypto.encryptJsonPayload(payloadJson, passphrase)
    }

    fun importEncryptedBackup(rawEnvelope: String, passphrase: String): Result<BackupImportSummary> = synchronized(this) {
        val decrypted = BackupCrypto.decryptJsonPayload(rawEnvelope, passphrase)
            .getOrElse { return@synchronized Result.failure(it) }

        val obj = runCatching { JSONObject(decrypted) }.getOrNull()
            ?: return@synchronized Result.failure(IllegalArgumentException("Decrypted backup is not valid JSON."))

        val existingTargets = readSavedTargetsLocked().toMutableList()
        val importedTargetsArr = obj.optJSONArray("targets") ?: JSONArray()
        var importedTargetCount = 0
        for (i in 0 until minOf(importedTargetsArr.length(), 25)) {
            val item = importedTargetsArr.optJSONObject(i) ?: continue
            val cleanId = sanitizeDeviceId(item.optString("deviceId", item.optString("id")))
            val cleanPin = item.optString("secretPin", item.optString("pin")).trim()
            val cleanName = item.optString("displayName", cleanId).trim().take(48).ifBlank { cleanId }
            if (cleanId.length >= 4 && cleanPin.length >= MIN_PIN_LENGTH) {
                val entry = SavedTargetDevice(
                    deviceId = cleanId,
                    secretPin = cleanPin,
                    displayName = cleanName,
                    addedAtMs = item.optLong("addedAtMs", System.currentTimeMillis())
                )
                val existingIdx = existingTargets.indexOfFirst { it.deviceId == cleanId }
                if (existingIdx >= 0) {
                    existingTargets[existingIdx] = entry
                } else {
                    existingTargets.add(0, entry)
                }
                importedTargetCount++
            }
        }

        val existingMacros = readCustomMacrosLocked().toMutableList()
        val importedMacrosArr = obj.optJSONArray("macros") ?: JSONArray()
        var importedMacroCount = 0
        for (i in 0 until minOf(importedMacrosArr.length(), 20)) {
            val mObj = importedMacrosArr.optJSONObject(i) ?: continue
            val name = mObj.optString("name").trim().take(32)
            if (name.length < 2) continue
            val stepsArr = mObj.optJSONArray("steps") ?: continue
            val steps = buildList {
                for (j in 0 until minOf(stepsArr.length(), 6)) {
                    val sObj = stepsArr.optJSONObject(j) ?: continue
                    val action = RemoteAction.entries.firstOrNull {
                        it.name.equals(sObj.optString("action").trim(), ignoreCase = true)
                    } ?: continue
                    add(CustomMacroStep(action = action, payload = sObj.optString("payload", "").trim().take(240)))
                }
            }
            if (steps.isEmpty()) continue
            val id = sanitizeDeviceId(mObj.optString("id")).ifBlank {
                "macro_${UUID.randomUUID().toString().replace("-", "").take(10)}"
            }
            val macro = CustomMacro(id = id, name = name, steps = steps)
            val existingIdx = existingMacros.indexOfFirst { it.id == id || it.name.equals(name, ignoreCase = true) }
            if (existingIdx >= 0) {
                existingMacros[existingIdx] = macro
            } else {
                existingMacros.add(0, macro)
            }
            importedMacroCount++
        }

        val existingRules = readSmartRulesLocked().toMutableList()
        val importedRulesArr = obj.optJSONArray("smartRules") ?: JSONArray()
        var importedRuleCount = 0
        for (i in 0 until minOf(importedRulesArr.length(), 20)) {
            val rObj = importedRulesArr.optJSONObject(i) ?: continue
            val name = rObj.optString("name").trim().take(40)
            if (name.length < 2) continue
            val id = sanitizeDeviceId(rObj.optString("id")).ifBlank {
                "rule_${UUID.randomUUID().toString().replace("-", "").take(10)}"
            }
            val rule = SmartAutomationRule(
                id = id,
                name = name,
                enabled = rObj.optBoolean("enabled", true),
                trigger = AutomationTrigger.fromRaw(rObj.optString("trigger")),
                thresholdValue = rObj.optInt("thresholdValue", 15).coerceIn(5, 85),
                scheduleWindow = rObj.optString("scheduleWindow", "23:00-07:00").trim().take(16).ifBlank { "23:00-07:00" },
                thenAction = AutomationThenAction.fromRaw(rObj.optString("thenAction")),
                cooldownMinutes = rObj.optInt("cooldownMinutes", 5).coerceIn(1, 180)
            )
            val existingIdx = existingRules.indexOfFirst { it.id == id || it.name.equals(name, ignoreCase = true) }
            if (existingIdx >= 0) {
                existingRules[existingIdx] = rule
            } else {
                existingRules.add(0, rule)
            }
            importedRuleCount++
        }

        val rawBroker = obj.optString("customBrokerUrl", "").trim()
        val safeBroker = if (rawBroker.isNotEmpty()) normalizeWssBrokerUrl(rawBroker) else null
        val importedBackups = buildList {
            val arr = obj.optJSONArray("backupBrokerUrls") ?: JSONArray()
            for (i in 0 until minOf(arr.length(), 5)) {
                normalizeWssBrokerUrl(arr.optString(i))?.let { add(it) }
            }
        }
        val importedUser = obj.optString("brokerUsername", "").trim().take(128)

        if (importedTargetCount == 0 && importedMacroCount == 0 && importedRuleCount == 0 && safeBroker == null && importedBackups.isEmpty()) {
            return@synchronized Result.failure(IllegalArgumentException("No valid devices, macros, rules, or broker URL found in backup."))
        }

        val finalTargets = existingTargets.take(25)
        val finalMacros = existingMacros.take(20)
        val finalRules = existingRules.take(20)
        val requestedActive = sanitizeDeviceId(obj.optString("activeTargetId"))
        val currentActive = prefs.getString(KEY_ACTIVE_TARGET_ID, "").orEmpty()
        val nextActive = when {
            requestedActive.isNotBlank() && finalTargets.any { it.deviceId == requestedActive } -> requestedActive
            currentActive.isNotBlank() && finalTargets.any { it.deviceId == currentActive } -> currentActive
            else -> finalTargets.firstOrNull()?.deviceId.orEmpty()
        }

        val editor = prefs.edit()
            .putString(KEY_SAVED_TARGETS_JSON, encryptValue(encodeSavedTargets(finalTargets)))
            .putString(KEY_CUSTOM_MACROS_JSON, encryptValue(encodeCustomMacros(finalMacros)))
            .putString(KEY_SMART_RULES_JSON, encodeSmartRules(finalRules))
        if (nextActive.isNotBlank()) {
            editor.putString(KEY_ACTIVE_TARGET_ID, nextActive)
            if (prefs.getString(KEY_ROLE, DeviceRole.UNSET.name) == DeviceRole.UNSET.name) {
                editor.putString(KEY_ROLE, DeviceRole.CONTROLLER.name)
            }
        }
        if (safeBroker != null) {
            editor.putString(KEY_CUSTOM_BROKER_URL, safeBroker)
        }
        if (importedBackups.isNotEmpty()) {
            editor.putString(KEY_BACKUP_BROKERS_JSON, JSONArray(importedBackups).toString())
        }
        if (importedUser.isNotEmpty()) {
            editor.putString(KEY_BROKER_USERNAME, encryptValue(importedUser))
        }
        editor.commit()

        val snap = readSnapshotLocked()
        _snapshot.value = snap
        Result.success(
            BackupImportSummary(
                importedTargets = importedTargetCount,
                importedMacros = importedMacroCount,
                updatedBroker = safeBroker != null || importedBackups.isNotEmpty(),
                importedRules = importedRuleCount
            )
        )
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
            customBrokerUrl = safeBroker,
            backupBrokerUrls = readBackupBrokersLocked(),
            brokerUsername = decryptValue(prefs.getString(KEY_BROKER_USERNAME, "").orEmpty()),
            brokerPassword = decryptValue(prefs.getString(KEY_BROKER_PASSWORD, "").orEmpty()),
            targetAutomationRules = readAutomationRulesLocked(),
            geofence = readGeofenceLocked(),
            intruderWatch = readIntruderWatchLocked(),
            controllerSecurity = readControllerSecurityLocked(),
            smartRules = readSmartRulesLocked(),
            telemetryAlertConfig = readTelemetryAlertConfigLocked(),
            guestAccess = readGuestAccessLocked(),
            targetSharedFolderUri = prefs.getString(KEY_TARGET_SHARED_TREE_URI, "").orEmpty(),
            locationTrailMinutes = prefs.getInt(KEY_LOCATION_TRAIL_MINUTES, 0),
            retentionConfig = readRetentionConfigLocked(),
            autoQueueWhenOffline = prefs.getBoolean(KEY_AUTO_QUEUE_OFFLINE, true),
            queuedCommands = readQueuedCommandsLocked(),
            alertPreferences = readAlertPreferencesLocked(),
            geofenceZones = readGeofenceZonesLocked(),
            audioLoopConfig = readAudioLoopConfigLocked()
        )
    }

    private fun readRetentionConfigLocked(): RetentionConfig {
        val raw = prefs.getString(KEY_RETENTION_CONFIG_JSON, null).orEmpty()
        if (raw.isBlank()) return RetentionConfig()
        return runCatching {
            val obj = JSONObject(raw)
            RetentionConfig(
                clipsDays = RetentionDays.fromDays(obj.optInt("clipsDays", RetentionDays.FOURTEEN.days)),
                trailDays = RetentionDays.fromDays(obj.optInt("trailDays", RetentionDays.THIRTY.days)),
                timelineDays = RetentionDays.fromDays(obj.optInt("timelineDays", RetentionDays.THIRTY.days))
            )
        }.getOrDefault(RetentionConfig())
    }

    private fun readQueuedCommandsLocked(): List<QueuedCommand> {
        val raw = prefs.getString(KEY_QUEUED_COMMANDS_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        val now = System.currentTimeMillis()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until minOf(arr.length(), 20)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val targetId = obj.optString("targetDeviceId").trim()
                    if (id.isBlank() || targetId.isBlank()) continue
                    val cmd = QueuedCommand(
                        id = id,
                        targetDeviceId = targetId,
                        action = RemoteAction.fromRaw(obj.optString("action")),
                        payload = obj.optString("payload").takeIf { it.isNotEmpty() },
                        createdAtMs = obj.optLong("createdAtMs", now),
                        expiresAtMs = obj.optLong("expiresAtMs", now + 30L * 60_000L)
                    )
                    if (!cmd.isExpired(now)) add(cmd)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun readBackupBrokersLocked(): List<String> {
        val raw = prefs.getString(KEY_BACKUP_BROKERS_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until minOf(arr.length(), 5)) {
                    normalizeWssBrokerUrl(arr.optString(i))?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun readGuestAccessLocked(): GuestAccessConfig {
        val stored = prefs.getString(KEY_GUEST_ACCESS_JSON, null).orEmpty()
        val raw = decryptValue(stored)
        if (raw.isBlank()) return GuestAccessConfig()
        return runCatching {
            val obj = JSONObject(raw)
            GuestAccessConfig(
                enabled = obj.optBoolean("enabled", false),
                guestPin = obj.optString("guestPin", "").trim(),
                scope = AccessScopeProfile.fromRaw(obj.optString("scope")),
                expiresAtMs = obj.optLong("expiresAtMs", 0L),
                label = obj.optString("label", "Guest").trim().take(32).ifBlank { "Guest" }
            )
        }.getOrDefault(GuestAccessConfig())
    }

    private fun readSmartRulesLocked(): List<SmartAutomationRule> {
        val raw = prefs.getString(KEY_SMART_RULES_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until minOf(arr.length(), 20)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim().take(40)
                    if (id.isBlank() || name.isBlank()) continue
                    add(
                        SmartAutomationRule(
                            id = id,
                            name = name,
                            enabled = obj.optBoolean("enabled", true),
                            trigger = AutomationTrigger.fromRaw(obj.optString("trigger")),
                            thresholdValue = obj.optInt("thresholdValue", 15).coerceIn(5, 85),
                            scheduleWindow = obj.optString("scheduleWindow", "23:00-07:00").trim().take(16).ifBlank { "23:00-07:00" },
                            thenAction = AutomationThenAction.fromRaw(obj.optString("thenAction")),
                            cooldownMinutes = obj.optInt("cooldownMinutes", 5).coerceIn(1, 180)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeSmartRules(list: List<SmartAutomationRule>): String {
        val arr = JSONArray()
        list.take(20).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("enabled", r.enabled)
                    put("trigger", r.trigger.name)
                    put("thresholdValue", r.thresholdValue)
                    put("scheduleWindow", r.scheduleWindow)
                    put("thenAction", r.thenAction.name)
                    put("cooldownMinutes", r.cooldownMinutes)
                }
            )
        }
        return arr.toString()
    }

    private fun readTelemetryAlertConfigLocked(): TelemetryAlertConfig {
        val raw = prefs.getString(KEY_TELEMETRY_ALERTS_JSON, null).orEmpty()
        if (raw.isBlank()) return TelemetryAlertConfig()
        return runCatching {
            val obj = JSONObject(raw)
            TelemetryAlertConfig(
                enabled = obj.optBoolean("enabled", true),
                thermalThresholdC = obj.optDouble("thermalThresholdC", 42.0).toFloat().coerceIn(32.0f, 65.0f),
                lowBatteryThresholdPct = obj.optInt("lowBatteryThresholdPct", 15).coerceIn(5, 50)
            )
        }.getOrDefault(TelemetryAlertConfig())
    }

    private fun readAutomationRulesLocked(): TargetAutomationRules {
        val raw = prefs.getString(KEY_TARGET_RULES_JSON, null).orEmpty()
        if (raw.isBlank()) return TargetAutomationRules()
        return runCatching {
            val obj = JSONObject(raw)
            TargetAutomationRules(
                lowBatteryPanicEnabled = obj.optBoolean("lowBatteryPanicEnabled", true),
                lowBatteryThresholdPct = obj.optInt("lowBatteryThresholdPct", 15).coerceIn(5, 35),
                lowBatteryThrottleEnabled = obj.optBoolean("lowBatteryThrottleEnabled", true),
                shakeSosEnabled = obj.optBoolean("shakeSosEnabled", false),
                nightScheduleEnabled = obj.optBoolean("nightScheduleEnabled", false),
                nightStartHour = obj.optInt("nightStartHour", 23).coerceIn(0, 23),
                nightStartMinute = obj.optInt("nightStartMinute", 0).coerceIn(0, 59),
                nightEndHour = obj.optInt("nightEndHour", 7).coerceIn(0, 23),
                nightEndMinute = obj.optInt("nightEndMinute", 0).coerceIn(0, 59),
                nightArmGuard = obj.optBoolean("nightArmGuard", true),
                nightSilenceRinger = obj.optBoolean("nightSilenceRinger", true)
            )
        }.getOrDefault(TargetAutomationRules())
    }

    private fun readGeofenceLocked(): GeofenceConfig {
        val raw = prefs.getString(KEY_GEOFENCE_JSON, null).orEmpty()
        if (raw.isBlank()) return GeofenceConfig()
        return runCatching {
            val obj = JSONObject(raw)
            val lat = obj.optDouble("centerLat", 0.0)
            val lon = obj.optDouble("centerLon", 0.0)
            val valid = lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0 &&
                !(lat == 0.0 && lon == 0.0)
            val poll = obj.optInt("autoPollMinutes", 0)
            GeofenceConfig(
                enabled = obj.optBoolean("enabled", false) && valid,
                centerLat = if (valid) lat else 0.0,
                centerLon = if (valid) lon else 0.0,
                radiusMeters = obj.optInt("radiusMeters", 500).coerceIn(50, 50_000),
                autoPollMinutes = if (poll in listOf(0, 5, 15)) poll else 0
            )
        }.getOrDefault(GeofenceConfig())
    }

    private fun readIntruderWatchLocked(): IntruderWatchConfig {
        val raw = prefs.getString(KEY_INTRUDER_WATCH_JSON, null).orEmpty()
        if (raw.isBlank()) return IntruderWatchConfig()
        return runCatching {
            val obj = JSONObject(raw)
            IntruderWatchConfig(
                armed = obj.optBoolean("armed", false),
                watchCharger = obj.optBoolean("watchCharger", true),
                watchPickup = obj.optBoolean("watchPickup", true),
                captureFrontSnap = obj.optBoolean("captureFrontSnap", true),
                soundAlarm = obj.optBoolean("soundAlarm", false)
            )
        }.getOrDefault(IntruderWatchConfig())
    }

    private fun readControllerSecurityLocked(): ControllerSecurityConfig {
        val stored = prefs.getString(KEY_CONTROLLER_SECURITY_JSON, null).orEmpty()
        val raw = decryptValue(stored)
        if (raw.isBlank()) return ControllerSecurityConfig()
        return runCatching {
            val obj = JSONObject(raw)
            ControllerSecurityConfig(
                appLockEnabled = obj.optBoolean("appLockEnabled", false),
                confirmSensitiveCommands = obj.optBoolean("confirmSensitiveCommands", true),
                autoPromptBiometric = obj.optBoolean("autoPromptBiometric", true),
                passcodeHash = obj.optString("passcodeHash", ""),
                passcodeSalt = obj.optString("passcodeSalt", "")
            )
        }.getOrDefault(ControllerSecurityConfig())
    }

    private fun readAlertPreferencesLocked(): AlertPreferences {
        val raw = prefs.getString(KEY_ALERT_PREFS_JSON, null).orEmpty()
        if (raw.isBlank()) return AlertPreferences()
        return runCatching {
            val obj = JSONObject(raw)
            AlertPreferences(
                quietHoursEnabled = obj.optBoolean("quietHoursEnabled", false),
                quietStartHour = obj.optInt("quietStartHour", 23).coerceIn(0, 23),
                quietStartMinute = obj.optInt("quietStartMinute", 0).coerceIn(0, 59),
                quietEndHour = obj.optInt("quietEndHour", 7).coerceIn(0, 23),
                quietEndMinute = obj.optInt("quietEndMinute", 0).coerceIn(0, 59),
                vibrateOnCritical = obj.optBoolean("vibrateOnCritical", true),
                soundOnWarning = obj.optBoolean("soundOnWarning", true),
                vibrateOnWarning = obj.optBoolean("vibrateOnWarning", true),
                soundOnInfo = obj.optBoolean("soundOnInfo", false),
                suppressInfoInQuietHours = obj.optBoolean("suppressInfoInQuietHours", true)
            )
        }.getOrDefault(AlertPreferences())
    }

    private fun readGeofenceZonesLocked(): List<GeofenceZone> {
        val raw = prefs.getString(KEY_GEOFENCE_ZONES_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until minOf(arr.length(), 8)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val lat = obj.optDouble("lat", Double.NaN)
                    val lon = obj.optDouble("lon", Double.NaN)
                    val name = obj.optString("name", "").trim().take(28)
                    if (name.isBlank() || !lat.isFinite() || !lon.isFinite() || (lat == 0.0 && lon == 0.0)) continue
                    add(
                        GeofenceZone(
                            id = obj.optString("id", "zone_$i").take(40),
                            name = name,
                            centerLat = lat.coerceIn(-90.0, 90.0),
                            centerLon = lon.coerceIn(-180.0, 180.0),
                            radiusMeters = obj.optInt("radius", 350).coerceIn(50, 50_000),
                            enabled = obj.optBoolean("enabled", true),
                            alertOnEnter = obj.optBoolean("enter", true),
                            alertOnExit = obj.optBoolean("exit", true)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun readAudioLoopConfigLocked(): AudioLoopConfig {
        val raw = prefs.getString(KEY_AUDIO_LOOP_CONFIG_JSON, null).orEmpty()
        if (raw.isBlank()) return AudioLoopConfig()
        return runCatching {
            val obj = JSONObject(raw)
            val ret = if (obj.optInt("retentionHours", 24) >= 168) 168 else 24
            val seg = if (obj.optInt("segmentSeconds", 30) >= 60) 60 else 30
            AudioLoopConfig(
                retentionHours = ret,
                segmentSeconds = seg,
                maxClips = obj.optInt("maxClips", if (ret >= 168) 200 else 120).coerceIn(10, 300),
                source = AudioLoopSource.fromRaw(obj.optString("source")),
                skipSilence = obj.optBoolean("skipSilence", true),
                wifiOnly = obj.optBoolean("wifiOnly", false),
                autoStartWithStream = obj.optBoolean("autoStartWithStream", false)
            )
        }.getOrDefault(AudioLoopConfig())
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
        private const val KEY_TARGET_RULES_JSON = "target_automation_rules_json"
        private const val KEY_GEOFENCE_JSON = "geofence_config_json"
        private const val KEY_INTRUDER_WATCH_JSON = "intruder_watch_config_json"
        private const val KEY_CONTROLLER_SECURITY_JSON = "controller_security_config_json"
        private const val KEY_SMART_RULES_JSON = "smart_rules_json"
        private const val KEY_TELEMETRY_ALERTS_JSON = "telemetry_alerts_json"
        private const val KEY_BACKUP_BROKERS_JSON = "backup_broker_urls_json"
        private const val KEY_BROKER_USERNAME = "broker_username"
        private const val KEY_BROKER_PASSWORD = "broker_password"
        private const val KEY_GUEST_ACCESS_JSON = "guest_access_json"
        private const val KEY_TARGET_SHARED_TREE_URI = "target_shared_tree_uri"
        private const val KEY_LOCATION_TRAIL_MINUTES = "location_trail_minutes"
        private const val KEY_RETENTION_CONFIG_JSON = "retention_config_json"
        private const val KEY_AUTO_QUEUE_OFFLINE = "auto_queue_when_offline"
        private const val KEY_QUEUED_COMMANDS_JSON = "queued_commands_json"
        private const val KEY_ALERT_PREFS_JSON = "alert_preferences_json"
        private const val KEY_GEOFENCE_ZONES_JSON = "geofence_zones_json"
        private const val KEY_AUDIO_LOOP_CONFIG_JSON = "audio_loop_config_json"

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

        data class ParsedQrPairing(
            val deviceId: String,
            val secretPin: String,
            val displayName: String,
            val brokerUrl: String? = null
        )

        val PUBLIC_BROKER_PRESETS: List<Pair<String, String>> = listOf(
            "HiveMQ WSS (:8884)" to "wss://broker.hivemq.com:8884/mqtt",
            "EMQX WSS (:8084)" to "wss://broker.emqx.io:8084/mqtt",
            "Mosquitto WSS (:8081)" to "wss://test.mosquitto.org:8081/mqtt"
        )

        fun buildQrPayload(
            deviceId: String,
            secretPin: String,
            displayName: String,
            customBrokerUrl: String = ""
        ): String {
            val builder = Uri.Builder()
                .scheme("pulselink")
                .authority("pair")
                .appendQueryParameter("id", deviceId)
                .appendQueryParameter("pin", secretPin)
                .appendQueryParameter("name", displayName.take(40))
            val normalizedBroker = normalizeWssBrokerUrl(customBrokerUrl)
            if (normalizedBroker != null && normalizedBroker != PUBLIC_BROKER_PRESETS.first().second) {
                builder.appendQueryParameter("broker", normalizedBroker)
            }
            return builder.build().toString()
        }

        fun parseQrPayloadWithBroker(raw: String): ParsedQrPairing? {
            val trimmed = raw.trim()
            if (trimmed.startsWith("pulselink://", ignoreCase = true)) {
                val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
                val id = sanitizeDeviceId(uri.getQueryParameter("id").orEmpty())
                val pin = uri.getQueryParameter("pin").orEmpty().trim()
                val name = uri.getQueryParameter("name").orEmpty().trim().ifBlank { id }
                val broker = normalizeWssBrokerUrl(uri.getQueryParameter("broker").orEmpty())
                if (id.length >= 4 && pin.length >= MIN_PIN_LENGTH) {
                    return ParsedQrPairing(id, pin, name, broker)
                }
            }
            if (trimmed.startsWith("{")) {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
                val id = sanitizeDeviceId(obj.optString("deviceId", obj.optString("id")))
                val pin = obj.optString("secretPin", obj.optString("pin")).trim()
                val name = obj.optString("name", id).trim().ifBlank { id }
                val broker = normalizeWssBrokerUrl(obj.optString("broker", obj.optString("brokerUrl")))
                if (id.length >= 4 && pin.length >= MIN_PIN_LENGTH) {
                    return ParsedQrPairing(id, pin, name, broker)
                }
            }
            return null
        }

        fun parseQrPayload(raw: String): Triple<String, String, String>? {
            return parseQrPayloadWithBroker(raw)?.let {
                Triple(it.deviceId, it.secretPin, it.displayName)
            }
        }
    }
}
