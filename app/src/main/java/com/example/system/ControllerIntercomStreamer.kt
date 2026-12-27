package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import androidx.core.content.ContextCompat
import com.example.mqtt.G711UlawCodec
import com.example.mqtt.LiveAudioNoiseReducer
import com.example.mqtt.StreamAdaptiveController
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Captures Controller microphone audio (8 kHz mono PCM16 -> G.711 mu-law chunks)
 * with optional hardware NoiseSuppressor/AEC/AGC + software DSP noise reduction,
 * live mic level metering, and forwards Base64 packets to the paired Target speaker.
 */
class ControllerIntercomStreamer(
    private val context: Context,
    private val onMicLevel: ((Float) -> Unit)? = null,
    private val onAudioChunk: (seq: Long, sampleRateHz: Int, base64Ulaw: String) -> Unit
) {
    private val active = AtomicBoolean(false)
    private val seq = AtomicLong(0L)
    private val lock = Any()

    @Volatile
    private var noiseCancellationEnabled: Boolean = true

    private var audioRecord: AudioRecord? = null
    private var audioEffects: AudioNoiseEffectsHelper? = null
    private var noiseReducer: LiveAudioNoiseReducer? = null
    private var workerThread: Thread? = null

    val isStreaming: Boolean
        get() = active.get()

    fun setNoiseCancellationEnabled(enabled: Boolean) {
        noiseCancellationEnabled = enabled
        synchronized(lock) {
            audioEffects?.setEnabled(enabled)
            noiseReducer?.reset()
        }
    }

    @SuppressLint("MissingPermission")
    fun start(noiseCancellation: Boolean = noiseCancellationEnabled): Pair<Boolean, String> {
        synchronized(lock) {
            if (active.get()) return true to "Intercom active"
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return false to "Grant Microphone permission to talk over Intercom"
            }

            noiseCancellationEnabled = noiseCancellation
            val sampleRate = 8000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return false to "Microphone hardware unavailable"

            val chunkSamples = 1600 // ~200ms per packet
            val bufBytes = maxOf(minBuf * 2, chunkSamples * 2)

            var createdRecorder: AudioRecord? = null
            var createdEffects: AudioNoiseEffectsHelper? = null
            return try {
                var recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufBytes
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    runCatching { recorder.release() }
                    recorder = AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufBytes
                    )
                }
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    runCatching { recorder.release() }
                    return false to "Failed to initialize Controller microphone"
                }
                createdRecorder = recorder
                val effects = runCatching {
                    AudioNoiseEffectsHelper(recorder.audioSessionId, noiseCancellationEnabled)
                }.getOrNull()
                createdEffects = effects
                val reducer = LiveAudioNoiseReducer(sampleRateHz = sampleRate)
                audioEffects = effects
                noiseReducer = reducer
                seq.set(0L)
                active.set(true)
                recorder.startRecording()
                audioRecord = recorder

                workerThread = Thread({
                    val pcmBuf = ShortArray(chunkSamples)
                    while (active.get() && !Thread.currentThread().isInterrupted) {
                        val read = try {
                            recorder.read(pcmBuf, 0, chunkSamples)
                        } catch (_: Exception) {
                            -1
                        }
                        if (read > 0 && active.get()) {
                            if (noiseCancellationEnabled) {
                                reducer.processInPlace(pcmBuf, read)
                            }
                            onMicLevel?.invoke(StreamAdaptiveController.computeNormalizedRms(pcmBuf, read))
                            val ulaw = G711UlawCodec.encodePcm16ToUlaw(pcmBuf, read)
                            val b64 = Base64.encodeToString(ulaw, Base64.NO_WRAP)
                            val nextSeq = seq.incrementAndGet()
                            onAudioChunk(nextSeq, sampleRate, b64)
                        } else if (read < 0) {
                            break
                        }
                    }
                }, "PulseIntercomMic").apply {
                    isDaemon = true
                    start()
                }
                val ncNote = if (noiseCancellationEnabled && effects != null) " • ${effects.modeLabel}" else ""
                true to "Intercom live$ncNote • Speaking to Target"
            } catch (_: SecurityException) {
                active.set(false)
                runCatching { createdEffects?.release() }
                runCatching { createdRecorder?.release() }
                audioEffects = null
                noiseReducer = null
                audioRecord = null
                false to "Microphone permission denied"
            } catch (e: Exception) {
                active.set(false)
                runCatching { createdEffects?.release() }
                runCatching { createdRecorder?.stop() }
                runCatching { createdRecorder?.release() }
                audioEffects = null
                noiseReducer = null
                audioRecord = null
                false to (e.localizedMessage ?: "Unable to start Intercom")
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            active.set(false)
            onMicLevel?.invoke(0f)
            runCatching { audioEffects?.release() }
            audioEffects = null
            noiseReducer = null
            runCatching { audioRecord?.stop() }
            runCatching { audioRecord?.release() }
            audioRecord = null
            runCatching { workerThread?.interrupt() }
            runCatching { workerThread?.join(200L) }
            workerThread = null
        }
    }
}
