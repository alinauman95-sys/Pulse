package com.example.mqtt

import kotlin.math.abs

/**
 * Pure Kotlin 4:1 IMA-ADPCM speech codec (8 kHz mono PCM16 <-> 4-bit nibbles).
 * Keeps 30s segments around ~120 KB raw (~160 KB Base64) for fast cloud loop sync
 * well within Firestore's 1 MiB document ceiling, with zero native dependencies.
 */
object ImaAdpcmCodec {

    private val INDEX_TABLE = intArrayOf(
        -1, -1, -1, -1, 2, 4, 6, 8,
        -1, -1, -1, -1, 2, 4, 6, 8
    )

    private val STEP_TABLE = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17,
        19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
        50, 55, 60, 66, 73, 80, 88, 97, 107, 118,
        130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
        337, 371, 408, 449, 494, 544, 598, 658, 724, 796,
        876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
        2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358,
        5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
        15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767
    )

    /**
     * Header format (8 bytes):
     * - bytes 0..3: original sample count (little-endian Int)
     * - bytes 4..5: initial predictor (little-endian Short)
     * - bytes 6: initial step index (0..88)
     * - bytes 7: reserved (0)
     */
    const val HEADER_BYTES = 8

    fun encode(samples: ShortArray, count: Int = samples.size): ByteArray {
        val sampleCount = count.coerceIn(0, samples.size)
        if (sampleCount == 0) return ByteArray(0)

        var predictor = samples[0].toInt()
        var stepIndex = 0
        val packedBytes = (sampleCount + 1) / 2
        val out = ByteArray(HEADER_BYTES + packedBytes)

        // Write header (little-endian)
        out[0] = (sampleCount and 0xFF).toByte()
        out[1] = ((sampleCount ushr 8) and 0xFF).toByte()
        out[2] = ((sampleCount ushr 16) and 0xFF).toByte()
        out[3] = ((sampleCount ushr 24) and 0xFF).toByte()
        out[4] = (predictor and 0xFF).toByte()
        out[5] = ((predictor ushr 8) and 0xFF).toByte()
        out[6] = stepIndex.toByte()
        out[7] = 0

        var outIdx = HEADER_BYTES
        var lowNibble = true
        var currentByte = 0

        for (i in 0 until sampleCount) {
            val sample = samples[i].toInt()
            var diff = sample - predictor
            var code = 0
            if (diff < 0) {
                code = 8
                diff = -diff
            }

            var step = STEP_TABLE[stepIndex]
            var delta = step shr 3

            if (diff >= step) {
                code = code or 4
                diff -= step
                delta += step
            }
            step = step shr 1
            if (diff >= step) {
                code = code or 2
                diff -= step
                delta += step
            }
            step = step shr 1
            if (diff >= step) {
                code = code or 1
                delta += step
            }

            predictor = if ((code and 8) != 0) predictor - delta else predictor + delta
            predictor = predictor.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())

            stepIndex = (stepIndex + INDEX_TABLE[code]).coerceIn(0, STEP_TABLE.lastIndex)

            if (lowNibble) {
                currentByte = code and 0x0F
                lowNibble = false
            } else {
                currentByte = currentByte or ((code and 0x0F) shl 4)
                out[outIdx++] = currentByte.toByte()
                lowNibble = true
            }
        }

        if (!lowNibble && outIdx < out.size) {
            out[outIdx] = currentByte.toByte()
        }

        return out
    }

    fun decode(encoded: ByteArray): ShortArray {
        if (encoded.size <= HEADER_BYTES) return ShortArray(0)

        val sampleCount =
            (encoded[0].toInt() and 0xFF) or
                ((encoded[1].toInt() and 0xFF) shl 8) or
                ((encoded[2].toInt() and 0xFF) shl 16) or
                ((encoded[3].toInt() and 0xFF) shl 24)
        val maxSamples = (encoded.size - HEADER_BYTES) * 2
        val safeCount = sampleCount.coerceIn(0, maxSamples)
        if (safeCount == 0) return ShortArray(0)

        var predictor = ((encoded[4].toInt() and 0xFF) or (encoded[5].toInt() shl 8)).toShort().toInt()
        var stepIndex = (encoded[6].toInt() and 0xFF).coerceIn(0, STEP_TABLE.lastIndex)

        val result = ShortArray(safeCount)
        var inIdx = HEADER_BYTES
        var lowNibble = true

        for (i in 0 until safeCount) {
            val byteVal = encoded[inIdx].toInt() and 0xFF
            val code = if (lowNibble) {
                lowNibble = false
                byteVal and 0x0F
            } else {
                lowNibble = true
                inIdx++
                (byteVal ushr 4) and 0x0F
            }

            val step = STEP_TABLE[stepIndex]
            var delta = step shr 3
            if ((code and 4) != 0) delta += step
            if ((code and 2) != 0) delta += step shr 1
            if ((code and 1) != 0) delta += step shr 2

            predictor = if ((code and 8) != 0) predictor - delta else predictor + delta
            predictor = predictor.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())

            stepIndex = (stepIndex + INDEX_TABLE[code]).coerceIn(0, STEP_TABLE.lastIndex)
            result[i] = predictor.toShort()
        }

        return result
    }

    fun pcmBytesToShorts(pcmBytes: ByteArray): ShortArray {
        val count = pcmBytes.size / 2
        val out = ShortArray(count)
        for (i in 0 until count) {
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort()
        }
        return out
    }

    fun shortsToPcmBytes(samples: ShortArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }

    /**
     * Quick check to avoid uploading pure digital silence segments (optional helper).
     */
    fun hasAudibleEnergy(samples: ShortArray, count: Int = samples.size, minPeak: Int = 120): Boolean {
        val limit = count.coerceIn(0, samples.size)
        for (i in 0 until limit) {
            if (abs(samples[i].toInt()) >= minPeak) return true
        }
        return false
    }
}

/**
 * Pure Kotlin retention & rolling loop deletion evaluator for cloud-synced audio clips.
 */
object AudioLoopRetentionPolicy {
    const val RETENTION_24H = 24
    const val RETENTION_7D = 168
    private const val HOUR_MS = 3_600_000L

    data class ClipMeta(
        val id: String,
        val recordedAtMs: Long,
        val expiresAtMs: Long
    )

    fun expiresAtMs(recordedAtMs: Long, retentionHours: Int): Long {
        val safeHours = if (retentionHours >= RETENTION_7D) RETENTION_7D else RETENTION_24H
        return recordedAtMs + safeHours * HOUR_MS
    }

    /**
     * Returns clip IDs that should be auto-deleted because either:
     * 1. Their expiry time (`expiresAtMs` or `recordedAtMs + retentionHours`) has passed, OR
     * 2. They exceed the rolling ring-buffer cap (`maxClips`), deleting oldest first.
     */
    fun findExpiredOrOverflowIds(
        clips: List<ClipMeta>,
        retentionHours: Int,
        maxClips: Int,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val safeHours = if (retentionHours >= RETENTION_7D) RETENTION_7D else RETENTION_24H
        val safeMax = maxClips.coerceIn(5, 500)
        val cutoffMs = nowMs - safeHours * HOUR_MS

        val expiredIds = mutableListOf<String>()
        val surviving = mutableListOf<ClipMeta>()

        for (clip in clips) {
            val isExpired = clip.expiresAtMs <= nowMs || clip.recordedAtMs <= cutoffMs
            if (isExpired) {
                expiredIds.add(clip.id)
            } else {
                surviving.add(clip)
            }
        }

        if (surviving.size > safeMax) {
            val sortedNewestFirst = surviving.sortedByDescending { it.recordedAtMs }
            for (i in safeMax until sortedNewestFirst.size) {
                expiredIds.add(sortedNewestFirst[i].id)
            }
        }

        return expiredIds.distinct()
    }

    fun formatRemainingLabel(expiresAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val remainingMs = expiresAtMs - nowMs
        if (remainingMs <= 0L) return "Expiring now"
        val totalMinutes = remainingMs / 60_000L
        val days = totalMinutes / (24L * 60L)
        val hours = (totalMinutes % (24L * 60L)) / 60L
        val minutes = totalMinutes % 60L
        return when {
            days > 0 -> "Auto-del in ${days}d ${hours}h"
            hours > 0 -> "Auto-del in ${hours}h ${minutes}m"
            else -> "Auto-del in ${minutes.coerceAtLeast(1)}m"
        }
    }
}

/**
 * Pure Kotlin search, source filter, and cloud storage summary calculator
 * for Cloud Audio Loop Sync clips.
 */
object AudioLoopClipFilter {
    data class FilterableClip(
        val id: String,
        val deviceLabel: String,
        val source: String,
        val durationSec: Long,
        val byteSize: Long
    )

    fun filter(
        clips: List<FilterableClip>,
        sourceFilter: String?,
        query: String
    ): List<FilterableClip> {
        val normSource = sourceFilter?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "ALL" }
        val normQuery = query.trim().lowercase()
        return clips.filter { clip ->
            val sourceOk = normSource == null || clip.source.equals(normSource, ignoreCase = true)
            val queryOk = normQuery.isEmpty() ||
                clip.deviceLabel.lowercase().contains(normQuery) ||
                clip.source.lowercase().contains(normQuery) ||
                clip.id.lowercase().contains(normQuery)
            sourceOk && queryOk
        }
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1_048_576L -> {
                val tenths = ((safe * 10L) / 1_048_576L)
                "${tenths / 10L}.${tenths % 10L} MB"
            }
            safe >= 1024L -> "${safe / 1024L} KB"
            else -> "$safe B"
        }
    }

    fun formatDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return when {
            hours > 0L -> "${hours}h ${mins}m"
            mins > 0L -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    fun formatStorageSummary(totalBytes: Long, totalDurationSec: Long, clipCount: Int): String {
        val countLabel = if (clipCount == 1) "1 clip" else "$clipCount clips"
        return "$countLabel • ${formatBytes(totalBytes)} • ${formatDuration(totalDurationSec)}"
    }
}

