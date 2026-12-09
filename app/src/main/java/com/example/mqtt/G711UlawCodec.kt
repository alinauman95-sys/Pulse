package com.example.mqtt

/**
 * Fast, zero-dependency G.711 mu-law (PCMU) audio codec for 8-bit compressed live voice/audio
 * streaming across Android (AudioRecord/AudioTrack), Web Audio API (controller.html), and Python.
 */
object G711UlawCodec {
    private const val BIAS = 0x84
    private const val CLIP = 32635

    private val SEG_END = intArrayOf(0xFF, 0x1FF, 0x3FF, 0x7FF, 0xFFF, 0x1FFF, 0x3FFF, 0x7FFF)

    private val DECODE_TABLE = ShortArray(256).apply {
        for (i in 0 until 256) {
            val u = i.inv() and 0xFF
            var t = ((u and 0x0F) shl 3) + BIAS
            t = t shl ((u and 0x70) shr 4)
            this[i] = (if ((u and 0x80) != 0) (BIAS - t) else (t - BIAS)).toShort()
        }
    }

    fun encodeSample(pcmSample: Short): Byte {
        var sample = pcmSample.toInt()
        val mask: Int
        if (sample < 0) {
            sample = -sample
            mask = 0x7F
        } else {
            mask = 0xFF
        }
        if (sample > CLIP) sample = CLIP
        sample += BIAS

        var seg = 0
        while (seg < 8 && sample > SEG_END[seg]) {
            seg++
        }
        return if (seg >= 8) {
            (0x7F xor mask).toByte()
        } else {
            val uval = (seg shl 4) or ((sample shr (seg + 3)) and 0x0F)
            (uval xor mask).toByte()
        }
    }

    fun encodePcm16ToUlaw(pcm: ShortArray, count: Int = pcm.size): ByteArray {
        val len = count.coerceIn(0, pcm.size)
        val out = ByteArray(len)
        for (i in 0 until len) {
            out[i] = encodeSample(pcm[i])
        }
        return out
    }

    fun decodeUlawToPcm16(ulaw: ByteArray): ShortArray {
        val out = ShortArray(ulaw.size)
        for (i in ulaw.indices) {
            out[i] = DECODE_TABLE[ulaw[i].toInt() and 0xFF]
        }
        return out
    }
}
