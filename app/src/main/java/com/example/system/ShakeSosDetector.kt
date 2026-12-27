package com.example.system

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Battery-conscious accelerometer shake detector for emergency Shake-to-SOS.
 * Cleanly unregisters its listener whenever disabled or when the host service stops.
 */
class ShakeSosDetector(
    context: Context,
    private val onShakeTriggered: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    @Volatile
    private var registered = false
    private val state = ShakeState()

    fun setEnabled(enabled: Boolean) {
        if (enabled) {
            if (registered || sensorManager == null || accelerometer == null) return
            registered = sensorManager.registerListener(
                this,
                accelerometer,
                SensorManager.SENSOR_DELAY_NORMAL
            )
            state.reset()
        } else {
            release()
        }
    }

    fun release() {
        if (!registered) return
        registered = false
        runCatching { sensorManager?.unregisterListener(this) }
        state.reset()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.values.size < 3) return
        val nowMs = System.currentTimeMillis()
        if (state.onSample(event.values[0], event.values[1], event.values[2], nowMs)) {
            onShakeTriggered()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /**
     * Pure Kotlin shake state machine so threshold/window/cooldown logic is unit-testable on JVM.
     */
    class ShakeState(
        private val gThreshold: Float = 2.45f,
        private val requiredHits: Int = 3,
        private val windowMs: Long = 1600L,
        private val minHitGapMs: Long = 180L,
        private val cooldownMs: Long = 25_000L
    ) {
        private var hitCount = 0
        private var firstHitAtMs = 0L
        private var lastHitAtMs = 0L
        private var lastTriggerAtMs = 0L

        fun reset() {
            hitCount = 0
            firstHitAtMs = 0L
            lastHitAtMs = 0L
        }

        fun onSample(x: Float, y: Float, z: Float, nowMs: Long): Boolean {
            val gX = x / SensorManager.GRAVITY_EARTH
            val gY = y / SensorManager.GRAVITY_EARTH
            val gZ = z / SensorManager.GRAVITY_EARTH
            val gForce = sqrt(gX * gX + gY * gY + gZ * gZ)
            if (gForce < gThreshold) return false
            if (nowMs - lastTriggerAtMs < cooldownMs) return false
            if (lastHitAtMs > 0L && nowMs - lastHitAtMs < minHitGapMs) return false

            if (firstHitAtMs == 0L || nowMs - firstHitAtMs > windowMs) {
                firstHitAtMs = nowMs
                hitCount = 1
            } else {
                hitCount += 1
            }
            lastHitAtMs = nowMs

            if (hitCount >= requiredHits) {
                lastTriggerAtMs = nowMs
                reset()
                return true
            }
            return false
        }
    }
}
