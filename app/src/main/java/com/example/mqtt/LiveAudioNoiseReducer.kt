package com.example.mqtt

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lightweight, zero-dependency real-time DSP noise reducer for 8 kHz / 16 kHz mono PCM16 voice.
 *
 * Combines:
 * 1. A first-order high-pass filter (~110 Hz) to cut fan rumble, wind, AC hum, and handling thumps.
 * 2. An adaptive noise-floor estimator with a smooth soft-knee expander/gate (prevents harsh clipping).
 * 3. Optional gentle high-frequency hiss smoothing for noisy remote playback.
 */
class LiveAudioNoiseReducer(
    private val sampleRateHz: Int = 8000,
    private val highPassCutoffHz: Float = 110f,
    private val enableLowPassDeHiss: Boolean = false
) {
    private val lock = Any()

    private val hpAlpha: Float = run {
        val sr = sampleRateHz.coerceIn(8000, 48000).toFloat()
        val dt = 1f / sr
        val rc = 1f / (2f * PI.toFloat() * highPassCutoffHz.coerceIn(40f, 300f))
        (rc / (rc + dt)).coerceIn(0.5f, 0.99f)
    }

    private val lpAlpha: Float = run {
        // Gentle ~3.4 kHz cutoff at 8 kHz+ to tame sharp G.711 hiss without muffling speech
        val sr = sampleRateHz.coerceIn(8000, 48000).toFloat()
        val cutoff = min(3400f, sr * 0.42f)
        val dt = 1f / sr
        val rc = 1f / (2f * PI.toFloat() * cutoff)
        (dt / (rc + dt)).coerceIn(0.25f, 0.95f)
    }

    private var prevIn = 0f
    private var prevHpOut = 0f
    private var prevLpOut = 0f

    // Adaptive RMS noise floor tracked in PCM16 amplitude units
    private var noiseFloorRms = 140f
    private var currentGain = 1f
    private var initialized = false

    fun reset() {
        synchronized(lock) {
            prevIn = 0f
            prevHpOut = 0f
            prevLpOut = 0f
            noiseFloorRms = 140f
            currentGain = 1f
            initialized = false
        }
    }

    /**
     * Filters [pcm] in-place for the first [count] samples.
     */
    fun processInPlace(pcm: ShortArray, count: Int = pcm.size) {
        val len = count.coerceIn(0, pcm.size)
        if (len == 0) return

        synchronized(lock) {
            // 1. High-pass filter (+ optional low-pass hiss smoothing)
            val temp = FloatArray(len)
            for (i in 0 until len) {
                val x = pcm[i].toFloat()
                val hp = hpAlpha * (prevHpOut + x - prevIn)
                prevIn = x
                prevHpOut = hp
                val filtered = if (enableLowPassDeHiss) {
                    val lp = prevLpOut + lpAlpha * (hp - prevLpOut)
                    prevLpOut = lp
                    lp
                } else {
                    hp
                }
                temp[i] = filtered
            }

            // 2. Process adaptive noise gate in ~20ms subframes for smooth response
            val frameSize = (sampleRateHz / 50).coerceIn(64, 512)
            var offset = 0
            while (offset < len) {
                val end = min(offset + frameSize, len)
                val n = end - offset
                var sumSq = 0.0
                for (i in offset until end) {
                    val s = temp[i].toDouble()
                    sumSq += s * s
                }
                val rms = sqrt(sumSq / n).toFloat()

                if (!initialized) {
                    noiseFloorRms = rms.coerceIn(60f, 900f)
                    initialized = true
                } else if (rms < noiseFloorRms * 1.45f) {
                    // Track downward quickly, upward slowly when stationary background shifts
                    val alpha = if (rms < noiseFloorRms) 0.22f else 0.04f
                    noiseFloorRms = (noiseFloorRms * (1f - alpha) + rms * alpha).coerceIn(45f, 1400f)
                }

                // Soft-knee speech threshold relative to tracked noise floor
                val openThreshold = max(noiseFloorRms * 2.1f, 260f)
                val floorThreshold = max(noiseFloorRms * 1.25f, 110f)
                val targetGain = when {
                    rms >= openThreshold -> 1.0f
                    rms <= floorThreshold -> MIN_ATTENUATION_GAIN
                    else -> {
                        val ratio = ((rms - floorThreshold) / (openThreshold - floorThreshold)).coerceIn(0f, 1f)
                        MIN_ATTENUATION_GAIN + ratio * ratio * (1.0f - MIN_ATTENUATION_GAIN)
                    }
                }

                // Smooth gain per sample: fast attack so speech starts cleanly, gentle release so tails fade naturally
                val attackCoeff = 0.14f
                val releaseCoeff = 0.008f
                for (i in offset until end) {
                    val coeff = if (targetGain > currentGain) attackCoeff else releaseCoeff
                    currentGain += (targetGain - currentGain) * coeff
                    val out = (temp[i] * currentGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    pcm[i] = out.toShort()
                }
                offset = end
            }
        }
    }

    companion object {
        // Attenuate background noise to ~14% (-17 dB) instead of hard digital zero so room feels natural
        internal const val MIN_ATTENUATION_GAIN = 0.14f
    }
}
