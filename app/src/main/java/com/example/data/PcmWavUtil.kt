package com.example.data

import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

object PcmWavUtil {
    const val CAPTURE_SAMPLE_RATE = 16_000
    const val CHANNELS = 1
    const val BITS_PER_SAMPLE = 16

    /**
     * Computes RMS energy for 16-bit little-endian mono PCM frame.
     */
    fun computeRms(pcmBytes: ByteArray, length: Int): Double {
        val sampleCount = length / 2
        if (sampleCount <= 0) return 0.0
        var sumSquares = 0.0
        var i = 0
        while (i + 1 < length) {
            val low = pcmBytes[i].toInt() and 0xFF
            val high = pcmBytes[i + 1].toInt() shl 8
            val sample = (high or low).toShort().toDouble()
            sumSquares += sample * sample
            i += 2
        }
        return sqrt(sumSquares / sampleCount)
    }

    /**
     * Wraps raw 16-bit PCM mono bytes with a standard 44-byte RIFF/WAV header.
     */
    fun pcmToWav(
        pcmData: ByteArray,
        sampleRate: Int = CAPTURE_SAMPLE_RATE,
        channels: Int = CHANNELS,
        bitsPerSample: Int = BITS_PER_SAMPLE,
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val totalDataLen = pcmData.size + 36

        val out = ByteArrayOutputStream(pcmData.size + 44)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(intLe(totalDataLen))
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        out.write(intLe(16)) // PCM chunk size
        out.write(shortLe(1)) // PCM audio format
        out.write(shortLe(channels))
        out.write(intLe(sampleRate))
        out.write(intLe(byteRate))
        out.write(shortLe(blockAlign))
        out.write(shortLe(bitsPerSample))
        out.write("data".toByteArray(Charsets.US_ASCII))
        out.write(intLe(pcmData.size))
        out.write(pcmData)
        return out.toByteArray()
    }

    private fun intLe(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 24) and 0xFF).toByte(),
    )

    private fun shortLe(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
    )
}
