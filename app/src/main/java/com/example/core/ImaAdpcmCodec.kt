package com.example.core

/**
 * Pure-Kotlin 4-bit IMA-ADPCM codec for crisp walkie-talkie speech.
 * At 8 kHz mono: 16-bit PCM (16 KB/s) compresses 4:1 down to just 4 KB/s (~60 KB per 15s clip).
 * Works identically on every Android device (API 24+) with zero native codec crashes.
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

    fun encode(pcm: ShortArray, sampleCount: Int = pcm.size): ByteArray {
        val count = sampleCount.coerceIn(0, pcm.size)
        if (count == 0) return ByteArray(0)

        val outBytes = ByteArray((count + 1) / 2)
        var predictor = 0
        var stepIndex = 0
        var highNibble = false
        var outPos = 0

        for (i in 0 until count) {
            val sample = pcm[i].toInt()
            var diff = sample - predictor
            var nibble = 0
            if (diff < 0) {
                nibble = 8
                diff = -diff
            }

            var step = STEP_TABLE[stepIndex]
            var delta = step shr 3
            if (diff >= step) {
                nibble = nibble or 4
                diff -= step
                delta += step
            }
            step = step shr 1
            if (diff >= step) {
                nibble = nibble or 2
                diff -= step
                delta += step
            }
            step = step shr 1
            if (diff >= step) {
                nibble = nibble or 1
                delta += step
            }

            predictor = if ((nibble and 8) != 0) predictor - delta else predictor + delta
            predictor = predictor.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())

            stepIndex = (stepIndex + INDEX_TABLE[nibble]).coerceIn(0, 88)

            if (!highNibble) {
                outBytes[outPos] = (nibble and 0x0F).toByte()
                highNibble = true
            } else {
                outBytes[outPos] = (outBytes[outPos].toInt() or ((nibble and 0x0F) shl 4)).toByte()
                outPos++
                highNibble = false
            }
        }
        return outBytes
    }

    fun decode(encoded: ByteArray): ShortArray {
        if (encoded.isEmpty()) return ShortArray(0)
        val outSamples = ShortArray(encoded.size * 2)
        var predictor = 0
        var stepIndex = 0
        var outPos = 0

        for (b in encoded) {
            val byteVal = b.toInt() and 0xFF
            for (shift in intArrayOf(0, 4)) {
                val nibble = (byteVal shr shift) and 0x0F
                val step = STEP_TABLE[stepIndex]
                var delta = step shr 3
                if ((nibble and 4) != 0) delta += step
                if ((nibble and 2) != 0) delta += step shr 1
                if ((nibble and 1) != 0) delta += step shr 2

                predictor = if ((nibble and 8) != 0) predictor - delta else predictor + delta
                predictor = predictor.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())

                stepIndex = (stepIndex + INDEX_TABLE[nibble]).coerceIn(0, 88)
                outSamples[outPos++] = predictor.toShort()
            }
        }
        return outSamples
    }

    /**
     * Generates a normalized 0f..1f amplitude waveform summary for UI clip rendering.
     */
    fun computeWaveformBars(pcm: ShortArray, barCount: Int = 28): List<Float> {
        if (pcm.isEmpty() || barCount <= 0) return List(barCount) { 0.15f }
        val chunkSize = (pcm.size / barCount).coerceAtLeast(1)
        val peaks = FloatArray(barCount)
        var maxPeak = 1f
        for (i in 0 until barCount) {
            val start = i * chunkSize
            val end = ((i + 1) * chunkSize).coerceAtMost(pcm.size)
            var peak = 0
            for (j in start until end) {
                val abs = kotlin.math.abs(pcm[j].toInt())
                if (abs > peak) peak = abs
            }
            peaks[i] = peak.toFloat()
            if (peaks[i] > maxPeak) maxPeak = peaks[i]
        }
        return peaks.map { (it / maxPeak).coerceIn(0.14f, 1.0f) }
    }
}
