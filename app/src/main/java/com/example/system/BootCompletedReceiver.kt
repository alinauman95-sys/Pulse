package com.example.system

import android.app.ForegroundServiceStartNotAllowedException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.PairingStore
import com.example.model.DeviceRole

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val appContext = context.applicationContext
        val store = PairingStore(appContext)
        val snap = store.currentSnapshot()
        if (snap.role == DeviceRole.TARGET &&
            snap.targetIdentity.armed &&
            snap.autoReconnectEnabled &&
            snap.targetIdentity.deviceId.isNotBlank()
        ) {
            val startIntent = RemoteTargetService.createStartIntent(appContext, fromBoot = true)
            try {
                ContextCompat.startForegroundService(appContext, startIntent)
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    Log.w(TAG, "OS deferred boot foreground service start; flagging bootRecoveryPending", e)
                    store.setBootRecoveryPending(true)
                } else {
                    Log.e(TAG, "Failed to auto-start Target service after boot", e)
                }
            }
        }
    }

    companion object {
        private const val TAG = "BootCompletedReceiver"
    }
}
