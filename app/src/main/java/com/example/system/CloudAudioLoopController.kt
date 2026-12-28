package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.example.data.CloudAudioLoopRepository
import com.example.data.AudioLoopClipDocument
import com.example.model.AudioLoopSource
import com.example.mqtt.ImaAdpcmCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

data class AudioLoopRuntimeState(
    val active: Boolean = false,
    val source: AudioLoopSource = AudioLoopSource.LIVE_STREAM,
    val elapsedSec: Int = 0,
    val segmentSec: Int = 30,
    val uploadedCount: Int = 0,
    val purgedCount: Int = 0,
    val skippedSilentCount: Int = 0,
    val lastSyncAtMs: Long = 0L,
    val statusMessage: String = "Cloud Loop idle",
    val playingClipId: String? = null
)

data class EncodedAudioSegment(
    val adpcmBytes: ByteArray,
    val sampleRateHz: Int,
    val durationSec: Int,
    val recordedAtMs: Long,
    val source: AudioLoopSource
)

/**
 * Continuous rolling audio recorder that encodes 30s / 60s segments into compact
 * IMA-ADPCM payloads and emits them for automatic cloud sync + 24h/7d loop deletion.
 * Supports both live decoded stream audio and explicit local microphone capture.
 */
class CloudAudioLoopController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onSegmentReady: suspend (EncodedAudioSegment) -> Unit
) {
    private val _state = MutableStateFlow(AudioLoopRuntimeState())
    val state: StateFlow<AudioLoopRuntimeState> = _state.asStateFlow()

    private val lock = Any()
    private var samplesBuffer = ShortArray(MAX_SEGMENT_SAMPLES)
    private var sampleWriteIdx = 0
    private var currentSampleRate = TARGET_SAMPLE_RATE
    private var segmentStartMs = 0L
    private var activeSource = AudioLoopSource.LIVE_STREAM
    private var segmentSeconds = 30
    private var skipSilenceEnabled = true

    private var tickerJob: Job? = null
    private var micJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var activeTempWav: File? = null

    fun start(
        source: AudioLoopSource,
        segmentSec: Int,
        skipSilence: Boolean = true
    ): Pair<Boolean, String> {
        stop(emitIdle = false)
        val safeSeg = if (segmentSec >= 60) 60 else 30
        if (source == AudioLoopSource.MIC_LOOP) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                val msg = "Microphone permission required for Local Mic loop"
                _state.value = _state.value.copy(active = false, statusMessage = msg)
                return false to msg
            }
        }

        synchronized(lock) {
            activeSource = source
            segmentSeconds = safeSeg
            skipSilenceEnabled = skipSilence
            currentSampleRate = TARGET_SAMPLE_RATE
            sampleWriteIdx = 0
            segmentStartMs = System.currentTimeMillis()
        }

        val initialMsg = if (source == AudioLoopSource.MIC_LOOP) {
            "Recording Local Mic loop (${safeSeg}s segments)..."
        } else {
            "Listening to Live Stream audio (${safeSeg}s segments)..."
        }
        _state.value = _state.value.copy(
            active = true,
            source = source,
            elapsedSec = 0,
            segmentSec = safeSeg,
            statusMessage = initialMsg
        )

        if (source == AudioLoopSource.MIC_LOOP) {
            startMicLoop()
        }

        tickerJob = scope.launch(Dispatchers.Default) {
            while (isActive && _state.value.active) {
                delay(1000L)
                val elapsed: Int
                val shouldFlush: Boolean
                synchronized(lock) {
                    elapsed = ((System.currentTimeMillis() - segmentStartMs) / 1000L).toInt().coerceAtLeast(0)
                    shouldFlush = elapsed >= segmentSeconds && sampleWriteIdx >= MIN_SEGMENT_SAMPLES
                }
                _state.value = _state.value.copy(elapsedSec = elapsed.coerceAtMost(segmentSeconds))
                if (shouldFlush) {
                    flushCurrentSegment()
                }
            }
        }
        return true to initialMsg
    }

    fun stop(emitIdle: Boolean = true) {
        val wasActive = _state.value.active
        tickerJob?.cancel()
        tickerJob = null
        micJob?.cancel()
        micJob = null

        if (wasActive) {
            scope.launch(Dispatchers.IO) {
                flushCurrentSegment()
            }
        }
        if (emitIdle) {
            _state.value = _state.value.copy(
                active = false,
                elapsedSec = 0,
                statusMessage = "Cloud Loop stopped"
            )
        }
    }

    fun appendStreamPcm(samples: ShortArray, length: Int, rateHz: Int) {
        if (!_state.value.active) return
        synchronized(lock) {
            if (activeSource != AudioLoopSource.LIVE_STREAM) return
            val count = length.coerceIn(0, samples.size)
            if (count == 0) return
            // Downsample 16 kHz -> 8 kHz simply by taking every other sample so 30s stays compact
            val step = if (rateHz >= 14000) 2 else 1
            var i = 0
            while (i < count && sampleWriteIdx < samplesBuffer.size) {
                samplesBuffer[sampleWriteIdx++] = samples[i]
                i += step
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicLoop() {
        val minBuf = AudioRecord.getMinBufferSize(
            TARGET_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            _state.value = _state.value.copy(
                active = false,
                statusMessage = "Audio hardware unavailable for Mic loop"
            )
            return
        }
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                TARGET_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, TARGET_SAMPLE_RATE)
            )
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder?.release() }
            _state.value = _state.value.copy(
                active = false,
                statusMessage = "Microphone busy — stop Live Stream or Sound Guard first"
            )
            return
        }

        micJob = scope.launch(Dispatchers.IO) {
            val chunk = ShortArray(1600) // 200ms @ 8kHz
            try {
                recorder.startRecording()
                while (isActive && _state.value.active && activeSource == AudioLoopSource.MIC_LOOP) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read <= 0) continue
                    synchronized(lock) {
                        var i = 0
                        while (i < read && sampleWriteIdx < samplesBuffer.size) {
                            samplesBuffer[sampleWriteIdx++] = chunk[i]
                            i++
                        }
                    }
                }
            } catch (_: Throwable) {
                if (_state.value.active) {
                    _state.value = _state.value.copy(
                        active = false,
                        statusMessage = "Mic loop interrupted"
                    )
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
    }

    private suspend fun flushCurrentSegment() {
        val rawSamples: ShortArray
        val rate: Int
        val startMs: Long
        val src: AudioLoopSource
        synchronized(lock) {
            val count = sampleWriteIdx
            if (count < MIN_SEGMENT_SAMPLES) {
                segmentStartMs = System.currentTimeMillis()
                sampleWriteIdx = 0
                return
            }
            rawSamples = samplesBuffer.copyOf(count)
            rate = currentSampleRate
            startMs = segmentStartMs
            src = activeSource
            sampleWriteIdx = 0
            segmentStartMs = System.currentTimeMillis()
        }

        val shouldSkipSilence: Boolean
        synchronized(lock) {
            shouldSkipSilence = skipSilenceEnabled
        }
        if (shouldSkipSilence && !ImaAdpcmCodec.hasAudibleEnergy(rawSamples, rawSamples.size, minPeak = 100)) {
            val cur = _state.value
            _state.value = cur.copy(
                skippedSilentCount = cur.skippedSilentCount + 1,
                statusMessage = "Skipped silent segment — listening..."
            )
            return
        }

        val adpcm = ImaAdpcmCodec.encode(rawSamples)
        if (adpcm.size < 16) return
        val durationSec = (rawSamples.size / rate).coerceIn(1, 120)
        onSegmentReady(
            EncodedAudioSegment(
                adpcmBytes = adpcm,
                sampleRateHz = rate,
                durationSec = durationSec,
                recordedAtMs = startMs,
                source = src
            )
        )
    }

    fun recordSyncResult(uploaded: Boolean, purged: Int, message: String) {
        val cur = _state.value
        _state.value = cur.copy(
            uploadedCount = if (uploaded) cur.uploadedCount + 1 else cur.uploadedCount,
            purgedCount = cur.purgedCount + purged,
            lastSyncAtMs = if (uploaded) System.currentTimeMillis() else cur.lastSyncAtMs,
            statusMessage = message
        )
    }

    fun playClip(clip: AudioLoopClipDocument, onError: (String) -> Unit) {
        stopPlayback()
        scope.launch(Dispatchers.IO) {
            val wavFile = runCatching {
                val wavBytes = CloudAudioLoopRepository.decodeToWavBytes(clip)
                val out = File(context.cacheDir, "loop_play_${clip.id}.wav")
                FileOutputStream(out).use { it.write(wavBytes) }
                out
            }.getOrElse { err ->
                onError(err.localizedMessage ?: "Unable to decode audio clip")
                return@launch
            }
            launch(Dispatchers.Main) {
                runCatching {
                    val player = MediaPlayer().apply {
                        setDataSource(wavFile.absolutePath)
                        setOnCompletionListener {
                            stopPlayback()
                        }
                        setOnErrorListener { _, _, _ ->
                            stopPlayback()
                            onError("Audio playback failed")
                            true
                        }
                        prepare()
                        start()
                    }
                    mediaPlayer = player
                    activeTempWav = wavFile
                    _state.value = _state.value.copy(playingClipId = clip.id)
                }.onFailure { err ->
                    runCatching { wavFile.delete() }
                    onError(err.localizedMessage ?: "Unable to play audio clip")
                }
            }
        }
    }

    fun stopPlayback() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        activeTempWav?.let { runCatching { it.delete() } }
        activeTempWav = null
        if (_state.value.playingClipId != null) {
            _state.value = _state.value.copy(playingClipId = null)
        }
    }

    fun release() {
        stop(emitIdle = false)
        stopPlayback()
    }

    companion object {
        private const val TARGET_SAMPLE_RATE = 8_000
        private const val MAX_SEGMENT_SAMPLES = TARGET_SAMPLE_RATE * 65 // 65s safety buffer
        private const val MIN_SEGMENT_SAMPLES = TARGET_SAMPLE_RATE * 3 // >= 3s before upload
    }
}
