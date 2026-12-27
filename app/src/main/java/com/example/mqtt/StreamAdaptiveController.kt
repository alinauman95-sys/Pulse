package com.example.mqtt

import com.example.model.StreamQuality
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pure Kotlin helpers for adaptive video quality/frame pacing and real-time audio level metering.
 */
object StreamAdaptiveController {

    data class AdaptiveDecision(
        val effectiveQuality: StreamQuality,
        val effectiveFrameIntervalMs: Long,
        val reason: String
    )

    /**
     * Computes adaptive stream quality and frame spacing based on RTT latency,
     * battery level, and whether the device is unplugged.
     */
    fun decide(
        preferredQuality: StreamQuality,
        adaptiveEnabled: Boolean,
        batteryPct: Int,
        charging: Boolean,
        lowBatteryThrottleEnabled: Boolean,
        estimatedRttMs: Long
    ): AdaptiveDecision {
        // Low-battery smart throttle always protects battery below 20% when unplugged
        if (lowBatteryThrottleEnabled && !charging && batteryPct in 1..20) {
            return AdaptiveDecision(
                effectiveQuality = StreamQuality.LOW,
                effectiveFrameIntervalMs = 500L,
                reason = "Battery saver (${batteryPct}%)"
            )
        }
        if (!adaptiveEnabled) {
            return AdaptiveDecision(
                effectiveQuality = preferredQuality,
                effectiveFrameIntervalMs = preferredQuality.frameIntervalMs,
                reason = preferredQuality.label
            )
        }
        return when {
            estimatedRttMs >= 650L -> AdaptiveDecision(
                effectiveQuality = StreamQuality.LOW,
                effectiveFrameIntervalMs = 550L,
                reason = "Auto • High latency (${estimatedRttMs}ms)"
            )
            estimatedRttMs >= 320L -> AdaptiveDecision(
                effectiveQuality = StreamQuality.LOW,
                effectiveFrameIntervalMs = 300L,
                reason = "Auto • Moderate (${estimatedRttMs}ms)"
            )
            estimatedRttMs in 1L..160L && preferredQuality == StreamQuality.MEDIUM -> AdaptiveDecision(
                effectiveQuality = StreamQuality.MEDIUM,
                effectiveFrameIntervalMs = 120L,
                reason = "Auto • Fast (${estimatedRttMs}ms)"
            )
            else -> AdaptiveDecision(
                effectiveQuality = preferredQuality,
                effectiveFrameIntervalMs = preferredQuality.frameIntervalMs.coerceAtLeast(150L),
                reason = "Auto • Balanced"
            )
        }
    }

    /**
     * Computes a perceptual normalized RMS level in [0f, 1f] for driving live audio level meters.
     */
    fun computeNormalizedRms(samples: ShortArray, length: Int = samples.size): Float {
        val count = length.coerceIn(0, samples.size)
        if (count == 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble() / 32768.0
            sumSq += s * s
        }
        val rms = sqrt(sumSq / count)
        // Boost quiet speech slightly so normal conversation reads cleanly in 0.2..0.85
        val boosted = (rms * 3.2).coerceIn(0.0, 1.0)
        return boosted.toFloat()
    }

    /**
     * Computes peak amplitude ratio in [0f, 1f] for quick silence gating checks.
     */
    fun computePeakRatio(samples: ShortArray, length: Int = samples.size): Float {
        val count = length.coerceIn(0, samples.size)
        if (count == 0) return 0f
        var peak = 0
        for (i in 0 until count) {
            val mag = abs(samples[i].toInt())
            if (mag > peak) peak = mag
        }
        return (peak / 32768f).coerceIn(0f, 1f)
    }
}
