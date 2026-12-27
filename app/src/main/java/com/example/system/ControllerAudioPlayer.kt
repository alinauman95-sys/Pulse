package com.example.system

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.mqtt.G711UlawCodec
import com.example.mqtt.LiveAudioNoiseReducer
import com.example.mqtt.StreamAdaptiveController
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Streams incoming G.711 mu-law audio chunks cleanly through the Controller device speaker
 * on a dedicated single-thread executor with bounded low-latency backpressure, instant mute/unmute,
 * optional DSP noise reduction, live RMS metering, and PCM recording hook.
 */
class ControllerAudioPlayer(
    private val onAudioLevel: ((Float) -> Unit)? = null,
    private val onPcmChunk: ((samples: ShortArray, length: Int, sampleRateHz: Int) -> Unit)? = null
) {
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "PulseControllerAudio").apply { isDaemon = true }
    }
    private val pendingChunks = AtomicInteger(0)

    @Volatile
    private var muted: Boolean = false

    @Volatile
    private var noiseCancellationEnabled: Boolean = true

    @Volatile
    private var released: Boolean = false

    private var audioTrack: AudioTrack? = null
    private var activeSampleRateHz: Int = 0
    private var noiseReducer: LiveAudioNoiseReducer? = null
    private var reducerRateHz: Int = 0

    private fun runOnAudioThread(task: () -> Unit) {
        if (released || executor.isShutdown) return
        runCatching {
            executor.execute {
                if (!released) task()
            }
        }
    }

    fun setNoiseCancellationEnabled(enabled: Boolean) {
        if (noiseCancellationEnabled == enabled) return
        noiseCancellationEnabled = enabled
        runOnAudioThread {
            noiseReducer?.reset()
        }
    }

    fun setMuted(isMuted: Boolean) {
        muted = isMuted
        if (isMuted) {
            pendingChunks.set(0)
            onAudioLevel?.invoke(0f)
            runOnAudioThread {
                runCatching {
                    noiseReducer?.reset()
                    audioTrack?.pause()
                    audioTrack?.flush()
                }
            }
        } else {
            runOnAudioThread {
                runCatching {
                    val track = audioTrack
                    if (track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                        track.play()
                    }
                }
            }
        }
    }

    fun enqueueUlawChunk(sampleRateHz: Int, ulawBytes: ByteArray) {
        if (muted || released || ulawBytes.isEmpty()) return
        if (pendingChunks.incrementAndGet() > MAX_QUEUED_CHUNKS) {
            pendingChunks.decrementAndGet()
            return
        }
        val rate = sampleRateHz.coerceIn(8000, 16000)
        val pcmSamples = G711UlawCodec.decodeUlawToPcm16(ulawBytes)
        if (released || executor.isShutdown) {
            pendingChunks.decrementAndGet()
            return
        }
        val submitted = runCatching {
            executor.execute {
                try {
                    if (muted || released) return@execute
                    ensureTrack(rate)
                    if (noiseCancellationEnabled) {
                        val existing = noiseReducer
                        val reducer = if (existing != null && reducerRateHz == rate) {
                            existing
                        } else {
                            LiveAudioNoiseReducer(
                                sampleRateHz = rate,
                                highPassCutoffHz = 110f,
                                enableLowPassDeHiss = true
                            ).also {
                                noiseReducer = it
                                reducerRateHz = rate
                            }
                        }
                        reducer.processInPlace(pcmSamples)
                    }
                    onAudioLevel?.invoke(StreamAdaptiveController.computeNormalizedRms(pcmSamples))
                    onPcmChunk?.invoke(pcmSamples, pcmSamples.size, rate)
                    val track = audioTrack ?: return@execute
                    if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        runCatching { track.play() }
                    }
                    runCatching {
                        track.write(pcmSamples, 0, pcmSamples.size, AudioTrack.WRITE_BLOCKING)
                    }
                } finally {
                    pendingChunks.decrementAndGet()
                }
            }
        }.isSuccess
        if (!submitted) {
            pendingChunks.decrementAndGet()
        }
    }

    fun stopPlayback() {
        pendingChunks.set(0)
        onAudioLevel?.invoke(0f)
        runOnAudioThread {
            releaseTrackLocked()
        }
    }

    fun release() {
        released = true
        pendingChunks.set(0)
        onAudioLevel?.invoke(0f)
        runCatching {
            if (!executor.isShutdown) {
                executor.execute { releaseTrackLocked() }
                executor.shutdown()
            }
        }
    }

    private fun ensureTrack(sampleRateHz: Int) {
        if (audioTrack != null && activeSampleRateHz == sampleRateHz) return
        releaseTrackLocked()
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRateHz)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBufBytes * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        if (track.state == AudioTrack.STATE_INITIALIZED) {
            track.play()
            audioTrack = track
            activeSampleRateHz = sampleRateHz
        } else {
            runCatching { track.release() }
        }
    }

    private fun releaseTrackLocked() {
        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
        activeSampleRateHz = 0
        noiseReducer?.reset()
    }

    companion object {
        // Keep max ~1.2s of queued 200ms voice packets so live audio stays synchronized
        private const val MAX_QUEUED_CHUNKS = 6
    }
}
