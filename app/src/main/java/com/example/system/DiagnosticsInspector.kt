package com.example.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.model.DiagnosticAction
import com.example.model.DiagnosticCheckItem
import com.example.model.DiagnosticSeverity
import com.example.model.MqttConnectionPhase
import com.example.model.MqttLinkStatus

/**
 * Performs real on-device diagnostics covering broker connectivity, latency,
 * battery optimization exemption, runtime permissions, and Android system services.
 */
object DiagnosticsInspector {

    fun runChecks(
        context: Context,
        mqttStatus: MqttLinkStatus,
        lastRttMs: Long?
    ): List<DiagnosticCheckItem> {
        val items = mutableListOf<DiagnosticCheckItem>()

        // 1. MQTT Broker Connectivity
        val brokerItem = when (mqttStatus.phase) {
            MqttConnectionPhase.CONNECTED -> DiagnosticCheckItem(
                id = "broker",
                title = "MQTT Broker Link",
                detail = if (lastRttMs != null && lastRttMs > 0L) {
                    "Connected • ${lastRttMs}ms latency"
                } else {
                    "Connected • ${mqttStatus.activeBrokerUrl.ifBlank { "TLS WebSocket" }}"
                },
                severity = if (lastRttMs != null && lastRttMs > 650L) DiagnosticSeverity.WARN else DiagnosticSeverity.OK,
                action = DiagnosticAction.NONE
            )
            MqttConnectionPhase.CONNECTING, MqttConnectionPhase.RECONNECTING -> DiagnosticCheckItem(
                id = "broker",
                title = "MQTT Broker Link",
                detail = mqttStatus.statusDetail.ifBlank { "Reconnecting..." },
                severity = DiagnosticSeverity.WARN,
                action = DiagnosticAction.RECONNECT
            )
            MqttConnectionPhase.DISCONNECTED -> DiagnosticCheckItem(
                id = "broker",
                title = "MQTT Broker Link",
                detail = "Disconnected — tap Reconnect or check internet",
                severity = DiagnosticSeverity.ERROR,
                action = DiagnosticAction.RECONNECT
            )
        }
        items.add(brokerItem)

        // 2. Battery Optimization Exemption
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        } else {
            true
        }
        items.add(
            DiagnosticCheckItem(
                id = "battery_opt",
                title = "Battery Optimization",
                detail = if (ignoringBattery) "Unrestricted (reliable background link)" else "Restricted — may pause background listening",
                severity = if (ignoringBattery) DiagnosticSeverity.OK else DiagnosticSeverity.WARN,
                action = if (ignoringBattery) DiagnosticAction.NONE else DiagnosticAction.BATTERY_SETTINGS
            )
        )

        // 3. Camera Permission
        val camOk = hasPermission(context, Manifest.permission.CAMERA)
        items.add(
            DiagnosticCheckItem(
                id = "perm_camera",
                title = "Camera Permission",
                detail = if (camOk) "Granted (live view, snapshots & QR)" else "Missing — open App Settings to allow",
                severity = if (camOk) DiagnosticSeverity.OK else DiagnosticSeverity.WARN,
                action = if (camOk) DiagnosticAction.NONE else DiagnosticAction.APP_SETTINGS
            )
        )

        // 4. Microphone Permission
        val micOk = hasPermission(context, Manifest.permission.RECORD_AUDIO)
        items.add(
            DiagnosticCheckItem(
                id = "perm_mic",
                title = "Microphone Permission",
                detail = if (micOk) "Granted (live audio & intercom)" else "Missing — open App Settings to allow",
                severity = if (micOk) DiagnosticSeverity.OK else DiagnosticSeverity.WARN,
                action = if (micOk) DiagnosticAction.NONE else DiagnosticAction.APP_SETTINGS
            )
        )

        // 5. Location Permission
        val locOk = hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
            hasPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        items.add(
            DiagnosticCheckItem(
                id = "perm_loc",
                title = "Location Permission",
                detail = if (locOk) "Granted (GPS trail & geofence)" else "Missing — required for Target location fixes",
                severity = if (locOk) DiagnosticSeverity.OK else DiagnosticSeverity.WARN,
                action = if (locOk) DiagnosticAction.NONE else DiagnosticAction.APP_SETTINGS
            )
        )

        // 6. Notification Permission (Android 13+)
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        items.add(
            DiagnosticCheckItem(
                id = "perm_notif",
                title = "Notifications Permission",
                detail = if (notifOk) "Granted (alerts & foreground service)" else "Missing — alerts may be hidden",
                severity = if (notifOk) DiagnosticSeverity.OK else DiagnosticSeverity.WARN,
                action = if (notifOk) DiagnosticAction.NONE else DiagnosticAction.APP_SETTINGS
            )
        )

        // 7. Notification Listener Service
        val enabledListeners = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        }.getOrDefault("")
        val notifListenerOk = enabledListeners.contains(context.packageName)
        items.add(
            DiagnosticCheckItem(
                id = "svc_notif",
                title = "Notification Relay Service",
                detail = if (notifListenerOk) "Enabled (OTP & alert mirroring)" else "Off — enable only if this phone is Target",
                severity = if (notifListenerOk) DiagnosticSeverity.OK else DiagnosticSeverity.WARN,
                action = if (notifListenerOk) DiagnosticAction.NONE else DiagnosticAction.NOTIFICATION_ACCESS
            )
        )

        // 8. Accessibility Service
        val enabledA11y = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        }.getOrDefault("")
        val a11yOk = enabledA11y.contains(context.packageName)
        items.add(
            DiagnosticCheckItem(
                id = "svc_a11y",
                title = "Remote Accessibility Service",
                detail = if (a11yOk) "Enabled (remote tap, swipe & nav)" else "Off — optional for remote touch control",
                severity = if (a11yOk) DiagnosticSeverity.OK else DiagnosticSeverity.WARN,
                action = if (a11yOk) DiagnosticAction.NONE else DiagnosticAction.ACCESSIBILITY_SETTINGS
            )
        )

        // 9. Free Storage Check
        val freeMb = runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            (stat.availableBytes / (1024L * 1024L)).toInt()
        }.getOrDefault(0)
        items.add(
            DiagnosticCheckItem(
                id = "storage",
                title = "Device Free Storage",
                detail = "${freeMb} MB available",
                severity = when {
                    freeMb in 1..250 -> DiagnosticSeverity.ERROR
                    freeMb in 251..750 -> DiagnosticSeverity.WARN
                    else -> DiagnosticSeverity.OK
                },
                action = DiagnosticAction.NONE
            )
        )

        return items
    }

    private fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
