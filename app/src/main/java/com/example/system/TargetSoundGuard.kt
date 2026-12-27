package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Lightweight ambient sound / decibel spike monitor using AudioRecord.
 * Detects sustained loud peaks (bangs, alarms, glass break) with anti-spam cooldown.
 */
class TargetSoundGuard(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onSoundSpike: (dbEstimate: Int) -> Unit,
    private val onStatusChanged: (armed: Boolean, message: String) -> Unit
) {
    @Volatile
    var isArmed: Boolean = false
        private set

    @Volatile
    private var thresholdDb: Int = DEFAULT_THRESHOLD_DB

    private var monitorJob: Job? = null
    private val spikeState = SoundSpikeState()

    @SuppressLint("MissingPermission")
    fun start(thresholdDb: Int = DEFAULT_THRESHOLD_DB): Pair<Boolean, String> {
        stop("Restarting Sound Guard", emitStatus = false)
        this.thresholdDb = thresholdDb.coerceIn(55, 95)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            val msg = "Microphone permission required on Target for Sound Guard"
            onStatusChanged(false, msg)
            return false to msg
        }

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            val msg = "Audio hardware unavailable for Sound Guard"
            onStatusChanged(false, msg)
            return false to msg
        }

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, SAMPLE_RATE)
            )
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder?.release() }
            val msg = "Microphone busy or unavailable for Sound Guard"
            onStatusChanged(false, msg)
            return false to msg
        }

        isArmed = true
        spikeState.reset()
        onStatusChanged(true, "Sound Guard armed (≥${this.thresholdDb} dB)")

        monitorJob = scope.launch(Dispatchers.IO) {
            val buf = ShortArray(FRAME_SAMPLES)
            try {
                recorder.startRecording()
                while (isActive && isArmed) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read <= 0) continue
                    val db = estimateDbSpl(buf, read)
                    if (spikeState.onReading(db, this@TargetSoundGuard.thresholdDb, System.currentTimeMillis())) {
                        onSoundSpike(db)
                    }
                }
            } catch (_: Throwable) {
                if (isArmed) {
                    isArmed = false
                    onStatusChanged(false, "Sound Guard stopped due to mic interruption")
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
        return true to "Sound Guard armed (≥${this.thresholdDb} dB)"
    }

    fun stop(reason: String = "Sound Guard disarmed", emitStatus: Boolean = true) {
        val wasArmed = isArmed
        isArmed = false
        monitorJob?.cancel()
        monitorJob = null
        spikeState.reset()
        if (emitStatus && wasArmed) {
            onStatusChanged(false, reason)
        }
    }

    /**
     * Pure Kotlin RMS -> approximate dB SPL mapper (calibrates quiet room ~35 dB, loud clap ~85+ dB).
     */
    companion object {
        private const val SAMPLE_RATE = 8_000
        private const val FRAME_SAMPLES = 1_600 // 200ms
        const val DEFAULT_THRESHOLD_DB = 78

        fun estimateDbSpl(samples: ShortArray, count: Int = samples.size): Int {
            if (count <= 0) return 0
            var sumSq = 0.0
            for (i in 0 until count) {
                val s = samples[i].toDouble()
                sumSq += s * s
            }
            val rms = sqrt(sumSq / count)
            if (rms < 1.0) return 0
            val dbfs = 20.0 * log10(rms / 32768.0)
            return (dbfs + 96.0).toInt().coerceIn(0, 110)
        }
    }

    /**
     * Pure Kotlin spike detector requiring 2 consecutive readings above threshold with cooldown.
     */
    class SoundSpikeState(
        private val requiredHits: Int = 2,
        private val hitWindowMs: Long = 1_200L,
        private val cooldownMs: Long = 20_000L
    ) {
        private var hits = 0
        private var firstHitMs = 0L
        private var lastTriggerMs = 0L

        fun reset() {
            hits = 0
            firstHitMs = 0L
        }

        fun onReading(dbEstimate: Int, thresholdDb: Int, nowMs: Long): Boolean {
            if (dbEstimate < thresholdDb) {
                if (firstHitMs > 0L && nowMs - firstHitMs > hitWindowMs) {
                    reset()
                }
                return false
            }
            if (lastTriggerMs > 0L && nowMs - lastTriggerMs < cooldownMs) return false

            if (firstHitMs == 0L || nowMs - firstHitMs > hitWindowMs) {
                firstHitMs = nowMs
                hits = 1
            } else {
                hits += 1
            }

            if (hits >= requiredHits) {
                lastTriggerMs = nowMs
                reset()
                return true
            }
            return false
        }
    }
}
