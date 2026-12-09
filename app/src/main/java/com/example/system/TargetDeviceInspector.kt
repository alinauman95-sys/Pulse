package com.example.system

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import com.example.model.NetworkTransport
import com.example.model.RingerModeOption
import com.example.model.TargetTelemetrySnapshot
import kotlin.math.roundToInt

class TargetDeviceInspector(private val context: Context) {

    fun captureTelemetry(
        torchOn: Boolean,
        ringing: Boolean,
        includeClipboard: Boolean = false
    ): TargetTelemetrySnapshot {
        val (batteryPct, charging) = readBattery()
        val transport = readNetworkTransport()
        val volumePct = readMediaVolumePct()
        val ringerMode = readRingerMode()
        val accessibilityEnabled = PulseAccessibilityService.isServiceEnabled(context)
        val clip = if (includeClipboard) readClipboardText() else ""

        return TargetTelemetrySnapshot(
            batteryPct = batteryPct,
            charging = charging,
            networkTransport = transport,
            torchOn = torchOn,
            volumePct = volumePct,
            ringing = ringing,
            accessibilityEnabled = accessibilityEnabled,
            ringerMode = ringerMode,
            clipboardText = clip
        )
    }

    fun readNetworkTransport(): NetworkTransport {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkTransport.OFFLINE
        val network = cm.activeNetwork ?: return NetworkTransport.OFFLINE
        val caps = cm.getNetworkCapabilities(network) ?: return NetworkTransport.OFFLINE
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NetworkTransport.OFFLINE
        }
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransport.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransport.ETHERNET
            else -> NetworkTransport.WIFI
        }
    }

    fun readMediaVolumePct(): Int {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return 50
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return ((current.toFloat() / max.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
    }

    fun readRingerMode(): RingerModeOption {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return RingerModeOption.NORMAL
        return when (audioManager.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> RingerModeOption.SILENT
            AudioManager.RINGER_MODE_VIBRATE -> RingerModeOption.VIBRATE
            else -> RingerModeOption.NORMAL
        }
    }

    fun readClipboardText(): String {
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.take(1000).orEmpty()
        }.getOrDefault("")
    }

    private fun readBattery(): Pair<Int, Boolean> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent == null) return 100 to false
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val pct = ((level.toFloat() / scale.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to isCharging
    }
}
