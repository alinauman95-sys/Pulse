package com.example.mqtt

import com.example.model.RemoteLocationFix
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin route math helpers for the interactive location trail map
 * (Haversine distances, segment speeds, and stationary stop detection).
 */
object RouteAnalytics {

    data class RoutePointMetrics(
        val index: Int,
        val fix: RemoteLocationFix,
        val distanceFromPrevMeters: Double,
        val speedKmh: Double,
        val isStop: Boolean
    )

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusMeters = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val h = sin(dLat / 2.0).pow(2) + cos(rLat1) * cos(rLat2) * sin(dLon / 2.0).pow(2)
        return 2.0 * earthRadiusMeters * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    fun analyzeTrail(trail: List<RemoteLocationFix>): List<RoutePointMetrics> {
        if (trail.isEmpty()) return emptyList()
        val result = ArrayList<RoutePointMetrics>(trail.size)
        trail.forEachIndexed { idx, fix ->
            if (idx == 0) {
                result.add(RoutePointMetrics(idx, fix, 0.0, 0.0, isStop = false))
            } else {
                val prev = trail[idx - 1]
                val dist = haversineMeters(prev.latitude, prev.longitude, fix.latitude, fix.longitude)
                val dtSec = ((fix.capturedAtMs - prev.capturedAtMs) / 1000.0).coerceAtLeast(0.0)
                val speedKmh = if (dtSec >= 2.0) (dist / dtSec) * 3.6 else 0.0
                val isStop = dist < 35.0 && dtSec >= 90.0
                result.add(RoutePointMetrics(idx, fix, dist, speedKmh, isStop))
            }
        }
        return result
    }
}
