package com.example.system

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import com.example.model.RemoteAction

class PulseAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive listener: only performs explicit user-initiated remote actions.
    }

    override fun onInterrupt() {
        // No continuous feedback active.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun executeNavigationAction(action: RemoteAction): Boolean {
        return when (action) {
            RemoteAction.NAV_BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            RemoteAction.NAV_HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            RemoteAction.NAV_RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            RemoteAction.NAV_NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            RemoteAction.NAV_LOCK -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                } else {
                    false
                }
            }
            else -> false
        }
    }

    companion object {
        @Volatile
        var instance: PulseAccessibilityService? = null
            private set

        fun isServiceEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabledServices.contains(PulseAccessibilityService::class.java.name)
        }
    }
}
