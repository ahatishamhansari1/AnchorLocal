package com.anchorlocal.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class WaveFileWriterTest {
    @Test
    fun `encodes valid 16-bit mono RIFF WAV with clamped PCM samples`() {
        val samples = floatArrayOf(-2.0f, -0.5f, 0.0f, 0.5f, 2.0f)
        val wav = WaveFileWriter.encodeToWavBytes(samples, sampleRate = 24000)

        assertEquals(44 + samples.size * 2, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))

        val buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(24000, buf.getInt(24)) // sample rate
        assertEquals(1.toShort(), buf.getShort(22)) // mono channels
        assertEquals(16.toShort(), buf.getShort(34)) // bits per sample
        assertEquals(-Short.MAX_VALUE, buf.getShort(44).toInt())
        assertEquals(Short.MAX_VALUE.toInt(), buf.getShort(44 + 8).toInt())
    }
}
