package com.example.system

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.MainActivity
import com.example.data.PairingStore
import com.example.model.DeviceRole

/**
 * Android Quick Settings shade tile giving one-tap access to PulseLink
 * with live active Target summary and battery/online label.
 */
class PulseQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                4201,
                launchIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(launchIntent)
        }
    }

    private fun refreshTileState() {
        val tile = qsTile ?: return
        val store = PairingStore(applicationContext)
        val snap = store.currentSnapshot()
        val widgetSummary = PulseControlWidgetProvider.readLastTelemetrySummary(applicationContext)

        when (snap.role) {
            DeviceRole.CONTROLLER -> {
                val target = snap.activeTarget
                if (target != null) {
                    tile.label = target.displayName.take(18)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = widgetSummary.ifBlank { "Tap to control" }
                    }
                    tile.state = Tile.STATE_ACTIVE
                } else {
                    tile.label = "PulseLink"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = "Pair Target"
                    }
                    tile.state = Tile.STATE_INACTIVE
                }
            }
            DeviceRole.TARGET -> {
                val armed = snap.targetIdentity.armed
                tile.label = if (armed) "Pulse Target ON" else "Pulse Target"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = snap.targetIdentity.deviceId.ifBlank { "Standby" }
                }
                tile.state = if (armed) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            }
            DeviceRole.UNSET -> {
                tile.label = "PulseLink"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Setup"
                }
                tile.state = Tile.STATE_INACTIVE
            }
        }
        tile.updateTile()
    }
}
