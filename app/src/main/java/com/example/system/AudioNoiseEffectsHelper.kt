package com.example.system

import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor

/**
 * Safely attaches Android hardware/platform voice cleanup effects (NoiseSuppressor,
 * AcousticEchoCanceler, AutomaticGainControl) to an AudioRecord session ID.
 * Falls back cleanly on devices/emulators that don't expose hardware effects.
 */
class AudioNoiseEffectsHelper(audioSessionId: Int, initialEnabled: Boolean) {
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var gainControl: AutomaticGainControl? = null

    val hasHardwareNoiseSuppressor: Boolean
        get() = noiseSuppressor != null

    val modeLabel: String
        get() = if (hasHardwareNoiseSuppressor) "HW+DSP NC" else "DSP NC"

    init {
        if (audioSessionId > 0) {
            if (runCatching { NoiseSuppressor.isAvailable() }.getOrDefault(false)) {
                noiseSuppressor = runCatching {
                    NoiseSuppressor.create(audioSessionId)?.apply {
                        enabled = initialEnabled
                    }
                }.getOrNull()
            }
            if (runCatching { AcousticEchoCanceler.isAvailable() }.getOrDefault(false)) {
                echoCanceler = runCatching {
                    AcousticEchoCanceler.create(audioSessionId)?.apply {
                        enabled = initialEnabled
                    }
                }.getOrNull()
            }
            if (runCatching { AutomaticGainControl.isAvailable() }.getOrDefault(false)) {
                gainControl = runCatching {
                    AutomaticGainControl.create(audioSessionId)?.apply {
                        enabled = initialEnabled
                    }
                }.getOrNull()
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        runCatching { noiseSuppressor?.enabled = enabled }
        runCatching { echoCanceler?.enabled = enabled }
        runCatching { gainControl?.enabled = enabled }
    }

    fun release() {
        runCatching { noiseSuppressor?.release() }
        runCatching { echoCanceler?.release() }
        runCatching { gainControl?.release() }
        noiseSuppressor = null
        echoCanceler = null
        gainControl = null
    }
}
