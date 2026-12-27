package com.example.system

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records live decoded PCM16 voice chunks into a standard mono .wav clip
 * and saves it to Downloads/PulseLink using zero-permission MediaStore (API 29+)
 * or app-specific Downloads directory on older Android versions.
 */
class AudioClipRecorder {
    private val lock = Any()
    private var recording = false
    private var buffer = ByteArrayOutputStream()
    private var sampleRateHz = 8000
    private var startedAtMs = 0L

    val isRecording: Boolean
        get() = synchronized(lock) { recording }

    val durationSeconds: Int
        get() = synchronized(lock) {
            if (!recording || startedAtMs <= 0L) 0
            else ((System.currentTimeMillis() - startedAtMs) / 1000L).toInt().coerceAtLeast(0)
        }

    fun start(rateHz: Int = 8000) {
        synchronized(lock) {
            sampleRateHz = rateHz.coerceIn(8000, 16000)
            buffer = ByteArrayOutputStream(sampleRateHz * 2 * 10)
            startedAtMs = System.currentTimeMillis()
            recording = true
        }
    }

    fun appendPcm16(samples: ShortArray, length: Int, rateHz: Int) {
        synchronized(lock) {
            if (!recording) return
            if (buffer.size() == 0) {
                sampleRateHz = rateHz.coerceIn(8000, 16000)
            }
            if (buffer.size() >= MAX_CLIP_BYTES) return
            val count = length.coerceIn(0, samples.size)
            val byteBuf = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) {
                byteBuf.putShort(samples[i])
            }
            buffer.write(byteBuf.array())
        }
    }

    fun stopAndSave(context: Context): Result<String> {
        val pcmBytes: ByteArray
        val rate: Int
        synchronized(lock) {
            if (!recording) {
                return Result.failure(IllegalStateException("Not currently recording"))
            }
            recording = false
            pcmBytes = buffer.toByteArray()
            rate = sampleRateHz
            buffer = ByteArrayOutputStream()
            startedAtMs = 0L
        }
        if (pcmBytes.isEmpty()) {
            return Result.failure(IllegalStateException("No audio captured yet — unmute live stream first"))
        }
        val wavHeader = buildWavHeader(pcmBytes.size, rate, channels = 1, bitsPerSample = 16)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "PulseLink_Audio_$stamp.wav"

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PulseLink")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Unable to create audio file in Downloads")
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(wavHeader)
                    out.write(pcmBytes)
                } ?: error("Unable to write audio clip")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Saved Downloads/PulseLink/$fileName"
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "PulseLink")
                dir.mkdirs()
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { out ->
                    out.write(wavHeader)
                    out.write(pcmBytes)
                }
                "Saved ${outFile.name}"
            }
        }
    }

    fun cancel() {
        synchronized(lock) {
            recording = false
            buffer = ByteArrayOutputStream()
            startedAtMs = 0L
        }
    }

    companion object {
        // Cap single clip at ~4 MB (~2 min at 16 kHz mono PCM16) to guard memory
        private const val MAX_CLIP_BYTES = 4 * 1024 * 1024

        fun buildWavHeader(
            dataSizeBytes: Int,
            sampleRateHz: Int,
            channels: Int = 1,
            bitsPerSample: Int = 16
        ): ByteArray {
            val byteRate = sampleRateHz * channels * (bitsPerSample / 8)
            val blockAlign = channels * (bitsPerSample / 8)
            val chunkSize = 36 + dataSizeBytes
            val buf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            buf.put("RIFF".toByteArray(Charsets.US_ASCII))
            buf.putInt(chunkSize)
            buf.put("WAVE".toByteArray(Charsets.US_ASCII))
            buf.put("fmt ".toByteArray(Charsets.US_ASCII))
            buf.putInt(16) // PCM subchunk size
            buf.putShort(1) // AudioFormat = PCM
            buf.putShort(channels.toShort())
            buf.putInt(sampleRateHz)
            buf.putInt(byteRate)
            buf.putShort(blockAlign.toShort())
            buf.putShort(bitsPerSample.toShort())
            buf.put("data".toByteArray(Charsets.US_ASCII))
            buf.putInt(dataSizeBytes)
            return buf.array()
        }
    }
}
