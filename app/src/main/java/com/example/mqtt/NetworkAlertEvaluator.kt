package com.example.mqtt

import com.example.model.NetworkTransport

/**
 * Pure Kotlin detector for meaningful Target network/transport switches
 * (e.g., Wi-Fi -> Cellular) with anti-flap cooldown.
 */
object NetworkAlertEvaluator {

    data class TransitionResult(
        val shouldAlert: Boolean,
        val title: String,
        val body: String
    )

    fun evaluate(
        targetName: String,
        previous: NetworkTransport?,
        current: NetworkTransport,
        lastAlertAtMs: Long,
        nowMs: Long,
        cooldownMs: Long = 30_000L
    ): TransitionResult? {
        if (previous == null || previous == current) return null
        if (lastAlertAtMs > 0L && nowMs - lastAlertAtMs < cooldownMs) return null

        val prevLabel = transportLabel(previous)
        val currLabel = transportLabel(current)
        val title = when (current) {
            NetworkTransport.OFFLINE -> "$targetName lost connection"
            NetworkTransport.CELLULAR -> "$targetName switched to Mobile Data"
            NetworkTransport.WIFI -> "$targetName switched to Wi-Fi"
            NetworkTransport.ETHERNET -> "$targetName switched to Ethernet"
        }
        val body = "Network changed from $prevLabel → $currLabel."
        return TransitionResult(shouldAlert = true, title = title, body = body)
    }

    fun transportLabel(transport: NetworkTransport): String = when (transport) {
        NetworkTransport.WIFI -> "Wi-Fi"
        NetworkTransport.CELLULAR -> "Mobile Data"
        NetworkTransport.ETHERNET -> "Ethernet"
        NetworkTransport.OFFLINE -> "Offline"
    }
}
