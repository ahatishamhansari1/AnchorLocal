package com.anchorlocal.voice

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Writes normalized float PCM (`-1.0f..1.0f`) to standard 16-bit mono RIFF WAV
 * so Kokoro-82M synthesized sentences play cleanly through Jetpack Media3 ExoPlayer.
 */
object WaveFileWriter {
    fun encodeToWavBytes(samples: FloatArray, sampleRate: Int): ByteArray {
        val dataSize = samples.size * 2
        val headerSize = 44
        val out = ByteArrayOutputStream(headerSize + dataSize)

        val header = ByteBuffer.allocate(headerSize).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1) // AudioFormat = PCM
        header.putShort(1) // Channels = Mono
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2) // ByteRate = sampleRate * channels * bytesPerSample
        header.putShort(2) // BlockAlign
        header.putShort(16) // BitsPerSample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        out.write(header.array())

        val pcmBuffer = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            val clamped = s.coerceIn(-1f, 1f)
            pcmBuffer.putShort((clamped * Short.MAX_VALUE).toInt().toShort())
        }
        out.write(pcmBuffer.array())
        return out.toByteArray()
    }

    fun writeWavFile(samples: FloatArray, sampleRate: Int, targetFile: File): File {
        targetFile.parentFile?.mkdirs()
        FileOutputStream(targetFile).use { it.write(encodeToWavBytes(samples, sampleRate)) }
        return targetFile
    }
}
