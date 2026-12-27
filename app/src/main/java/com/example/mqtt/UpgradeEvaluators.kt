package com.example.mqtt

import com.example.model.AlertPreferences
import com.example.model.AlertTier
import com.example.model.ClipboardHistoryItem
import com.example.model.ConnectionEventRecord
import com.example.model.ConnectionEventType
import com.example.model.GeofenceZone
import com.example.model.TargetPermissionSnapshot
import com.example.model.TelemetrySample
import com.example.model.UptimeDigestSummary
import kotlin.math.max

/**
 * Pure Kotlin evaluators for Alert Quiet Hours, Multi-Zone Geofences,
 * Permission Watchdog diffs, 24h Uptime/Battery Digest, and Clipboard History.
 */
object AlertPolicyEvaluator {

    data class DeliveryDecision(
        val shouldNotify: Boolean,
        val silent: Boolean,
        val vibrate: Boolean,
        val channelKey: String
    )

    fun evaluate(
        tier: AlertTier,
        prefs: AlertPreferences,
        nowHour: Int,
        nowMinute: Int
    ): DeliveryDecision {
        val inQuiet = prefs.quietHoursEnabled && isInTimeWindow(
            nowHour = nowHour,
            nowMinute = nowMinute,
            startHour = prefs.quietStartHour,
            startMinute = prefs.quietStartMinute,
            endHour = prefs.quietEndHour,
            endMinute = prefs.quietEndMinute
        )
        return when (tier) {
            AlertTier.CRITICAL -> DeliveryDecision(
                shouldNotify = true,
                silent = false,
                vibrate = prefs.vibrateOnCritical,
                channelKey = "CRITICAL"
            )
            AlertTier.WARNING -> DeliveryDecision(
                shouldNotify = true,
                silent = inQuiet && !prefs.soundOnWarning,
                vibrate = !inQuiet && prefs.vibrateOnWarning,
                channelKey = if (inQuiet) "QUIET" else "WARNING"
            )
            AlertTier.INFO -> DeliveryDecision(
                shouldNotify = !inQuiet || !prefs.suppressInfoInQuietHours,
                silent = inQuiet || !prefs.soundOnInfo,
                vibrate = false,
                channelKey = "INFO"
            )
        }
    }

    fun isInTimeWindow(
        nowHour: Int,
        nowMinute: Int,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ): Boolean {
        val now = nowHour.coerceIn(0, 23) * 60 + nowMinute.coerceIn(0, 59)
        val start = startHour.coerceIn(0, 23) * 60 + startMinute.coerceIn(0, 59)
        val end = endHour.coerceIn(0, 23) * 60 + endMinute.coerceIn(0, 59)
        if (start == end) return false
        return if (start < end) {
            now in start until end
        } else {
            now >= start || now < end
        }
    }
}

object GeofenceZoneEvaluator {

    enum class Transition {
        ENTERED,
        EXITED
    }

    data class ZoneEvent(
        val zone: GeofenceZone,
        val transition: Transition,
        val distanceMeters: Double
    )

    fun evaluate(
        zones: List<GeofenceZone>,
        previousInsideByZoneId: Map<String, Boolean>,
        lat: Double,
        lon: Double
    ): Pair<Map<String, Boolean>, List<ZoneEvent>> {
        val nextInside = previousInsideByZoneId.toMutableMap()
        val events = mutableListOf<ZoneEvent>()
        for (zone in zones) {
            if (!zone.enabled) continue
            val validCenter = zone.centerLat.isFinite() && zone.centerLon.isFinite() &&
                !(zone.centerLat == 0.0 && zone.centerLon == 0.0)
            if (!validCenter) continue
            val dist = RouteAnalytics.haversineMeters(zone.centerLat, zone.centerLon, lat, lon)
            val insideNow = dist <= zone.radiusMeters.toDouble()
            val wasInside = previousInsideByZoneId[zone.id]
            nextInside[zone.id] = insideNow
            if (wasInside != null && wasInside != insideNow) {
                if (insideNow && zone.alertOnEnter) {
                    events.add(ZoneEvent(zone, Transition.ENTERED, dist))
                } else if (!insideNow && zone.alertOnExit) {
                    events.add(ZoneEvent(zone, Transition.EXITED, dist))
                }
            }
        }
        return nextInside to events
    }
}

object PermissionHealthEvaluator {

    fun listRevoked(
        previous: TargetPermissionSnapshot?,
        current: TargetPermissionSnapshot
    ): List<String> {
        if (previous == null) return emptyList()
        return buildList {
            if (previous.cameraGranted && !current.cameraGranted) add("Camera")
            if (previous.micGranted && !current.micGranted) add("Microphone")
            if (previous.locationGranted && !current.locationGranted) add("Location")
            if (previous.accessibilityEnabled && !current.accessibilityEnabled) add("Accessibility")
            if (previous.notificationAccessEnabled && !current.notificationAccessEnabled) add("Notification Access")
        }
    }

    fun listMissing(snapshot: TargetPermissionSnapshot): List<String> = buildList {
        if (!snapshot.cameraGranted) add("Camera")
        if (!snapshot.micGranted) add("Microphone")
        if (!snapshot.locationGranted) add("Location")
        if (!snapshot.accessibilityEnabled) add("Accessibility")
        if (!snapshot.notificationAccessEnabled) add("Notification Access")
    }
}

object UptimeDigestCalculator {

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun compute(
        events: List<ConnectionEventRecord>,
        telemetry: List<TelemetrySample>,
        nowMs: Long = System.currentTimeMillis()
    ): UptimeDigestSummary {
        val cutoff = nowMs - DAY_MS
        val dayEvents = events.filter { it.timestampMs >= cutoff }.sortedBy { it.timestampMs }
        val daySamples = telemetry.filter { it.timestampMs >= cutoff }.sortedBy { it.timestampMs }

        val disconnectTypes = setOf(ConnectionEventType.LWT_OFFLINE, ConnectionEventType.NETWORK_DROP)
        val reconnectTypes = setOf(ConnectionEventType.TARGET_ONLINE, ConnectionEventType.RECONNECTED, ConnectionEventType.NETWORK_RESTORED)

        val disconnectCount = dayEvents.count { it.eventType in disconnectTypes }
        var offlineMs = 0L
        var offlineStart: Long? = null
        for (evt in dayEvents) {
            if (evt.eventType in disconnectTypes && offlineStart == null) {
                offlineStart = evt.timestampMs
            } else if (evt.eventType in reconnectTypes && offlineStart != null) {
                offlineMs += max(0L, evt.timestampMs - offlineStart)
                offlineStart = null
            }
        }
        if (offlineStart != null) {
            offlineMs += max(0L, nowMs - offlineStart)
        }
        val windowSpanMs = if (dayEvents.isNotEmpty()) {
            max(60_000L, nowMs - dayEvents.first().timestampMs)
        } else {
            DAY_MS
        }
        val uptimePct = (100.0 - (offlineMs.toDouble() / windowSpanMs.toDouble()) * 100.0)
            .coerceIn(0.0, 100.0)
            .toFloat()

        val peakTempC = daySamples.maxOfOrNull { it.tempC } ?: 0f
        val minBatteryPct = daySamples.minOfOrNull { it.batteryPct } ?: -1

        val drainRatePctPerHour = if (daySamples.size >= 2) {
            val first = daySamples.first()
            val last = daySamples.last()
            val hours = max(0.05, (last.timestampMs - first.timestampMs).toDouble() / 3_600_000.0)
            val dropped = first.batteryPct - last.batteryPct
            if (dropped > 0) (dropped.toDouble() / hours).toFloat().coerceAtMost(100f) else 0f
        } else {
            0f
        }

        val alertTypes = setOf(
            ConnectionEventType.SOS_TRIGGERED,
            ConnectionEventType.INTRUDER_ALERT,
            ConnectionEventType.MOTION_DETECTED,
            ConnectionEventType.SOUND_ALERT,
            ConnectionEventType.GEOFENCE_ALERT,
            ConnectionEventType.NETWORK_CHANGE,
            ConnectionEventType.PERMISSION_REVOKED,
            ConnectionEventType.LOW_BATTERY_PANIC
        )
        val topAlert = dayEvents
            .filter { it.eventType in alertTypes }
            .groupingBy { it.eventType }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?.label
            ?: "None"

        return UptimeDigestSummary(
            uptimePct = uptimePct,
            disconnectCount = disconnectCount,
            batteryDrainPctPerHour = drainRatePctPerHour,
            peakTempC = peakTempC,
            minBatteryPct = minBatteryPct,
            topAlertLabel = topAlert,
            sampleCount = daySamples.size
        )
    }
}

object ClipboardHistoryManager {

    private const val MAX_ITEMS = 10

    fun record(
        existing: List<ClipboardHistoryItem>,
        text: String,
        source: String,
        timestampMs: Long = System.currentTimeMillis()
    ): List<ClipboardHistoryItem> {
        val clean = text.trim().take(2_000)
        if (clean.isBlank()) return existing
        val deduped = existing.filterNot { it.text == clean }
        val item = ClipboardHistoryItem(
            id = "cb_${timestampMs}_${clean.hashCode().toUInt()}",
            text = clean,
            source = source,
            timestampMs = timestampMs
        )
        return (listOf(item) + deduped).take(MAX_ITEMS)
    }

    fun filter(
        items: List<ClipboardHistoryItem>,
        query: String
    ): List<ClipboardHistoryItem> {
        val q = query.trim()
        if (q.isBlank()) return items
        return items.filter {
            it.text.contains(q, ignoreCase = true) || it.source.contains(q, ignoreCase = true)
        }
    }
}
