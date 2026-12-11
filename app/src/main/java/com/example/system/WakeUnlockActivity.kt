package com.example.system

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager

class WakeUnlockActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setTurnScreenOn(true)
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
            )
        }

        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            km != null &&
            km.isKeyguardLocked &&
            !km.isKeyguardSecure
        ) {
            val safetyHandler = Handler(Looper.getMainLooper())
            val finishIfOpen = Runnable { if (!isFinishing) finish() }
            safetyHandler.postDelayed(finishIfOpen, 900L)
            runCatching {
                km.requestDismissKeyguard(
                    this,
                    object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() {
                            safetyHandler.removeCallbacks(finishIfOpen)
                            finish()
                        }

                        override fun onDismissCancelled() {
                            safetyHandler.removeCallbacks(finishIfOpen)
                            finish()
                        }

                        override fun onDismissError() {
                            safetyHandler.removeCallbacks(finishIfOpen)
                            finish()
                        }
                    }
                )
            }.onFailure {
                safetyHandler.removeCallbacks(finishIfOpen)
                finish()
            }
        } else {
            finish()
        }
    }
}
