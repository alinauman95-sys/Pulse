package com.example.system

import android.app.ActivityManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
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
        val (batteryPct, charging, tempTenthsC) = readBattery()
        val transport = readNetworkTransport()
        val volumePct = readMediaVolumePct()
        val ringerMode = readRingerMode()
        val accessibilityEnabled = PulseAccessibilityService.isServiceEnabled(context)
        val clip = if (includeClipboard) readClipboardText() else ""
        val storageFreeMb = readStorageFreeMb()
        val ramFreePct = readRamFreePct()

        return TargetTelemetrySnapshot(
            batteryPct = batteryPct,
            charging = charging,
            networkTransport = transport,
            torchOn = torchOn,
            volumePct = volumePct,
            ringing = ringing,
            accessibilityEnabled = accessibilityEnabled,
            ringerMode = ringerMode,
            clipboardText = clip,
            storageFreeMb = storageFreeMb,
            ramFreePct = ramFreePct,
            batteryTempTenthsC = tempTenthsC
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

    private fun readStorageFreeMb(): Int {
        return runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            (stat.availableBytes / (1024L * 1024L)).toInt().coerceAtLeast(0)
        }.getOrDefault(0)
    }

    private fun readRamFreePct(): Int {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val total = mi.totalMem.coerceAtLeast(1L)
            ((mi.availMem.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        }.getOrDefault(0)
    }

    private fun readBattery(): Triple<Int, Boolean, Int> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return Triple(100, false, 0)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0).coerceIn(0, 1200)
        val pct = ((level.toFloat() / scale.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return Triple(pct, isCharging, temp)
    }
}
