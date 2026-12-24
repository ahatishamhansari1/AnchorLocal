package com.anchorlocal.voice

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceModelPathsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `prefers NVIDIA Parakeet TDT over Canary, Moonshine, and Whisper`() {
        val root = tempFolder.newFolder("voice_models")
        File(root, "silero_vad.int8.onnx").writeBytes(byteArrayOf(1))
        createParakeet(root)
        createCanary(root)
        createMoonshine(root)
        createWhisper(root)

        val status = VoiceModelPaths(root).status()
        assertTrue(status.hasVad)
        assertEquals("Silero VAD", status.vadBackendLabel)
        assertEquals("Parakeet TDT", status.sttBackendLabel)
    }

    @Test
    fun `falls back to NVIDIA Canary 180M when Parakeet is absent`() {
        val root = tempFolder.newFolder("voice_models_canary")
        File(root, "ten_vad.onnx").writeBytes(byteArrayOf(1))
        createCanary(root)
        createMoonshine(root)

        val status = VoiceModelPaths(root).status()
        assertEquals("TEN VAD", status.vadBackendLabel)
        assertEquals("Canary 180M", status.sttBackendLabel)
    }

    @Test
    fun `falls back to Moonshine then Whisper when NVIDIA models are absent`() {
        val root = tempFolder.newFolder("voice_models_fallback")
        createWhisper(root)
        assertEquals("Whisper", VoiceModelPaths(root).status().sttBackendLabel)
        createMoonshine(root)
        assertEquals("Moonshine", VoiceModelPaths(root).status().sttBackendLabel)
    }

    private fun createParakeet(root: File) {
        val dir = File(root, "parakeet").apply { mkdirs() }
        File(dir, "encoder.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "decoder.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "joiner.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "tokens.txt").writeText("a 0")
    }

    private fun createCanary(root: File) {
        val dir = File(root, "canary").apply { mkdirs() }
        File(dir, "encoder.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "decoder.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "tokens.txt").writeText("a 0")
    }

    private fun createMoonshine(root: File) {
        val dir = File(root, "moonshine").apply { mkdirs() }
        File(dir, "preprocess.onnx").writeBytes(byteArrayOf(1))
        File(dir, "encode.onnx").writeBytes(byteArrayOf(1))
        File(dir, "uncached_decode.onnx").writeBytes(byteArrayOf(1))
        File(dir, "cached_decode.onnx").writeBytes(byteArrayOf(1))
        File(dir, "tokens.txt").writeText("a 0")
    }

    private fun createWhisper(root: File) {
        val dir = File(root, "whisper").apply { mkdirs() }
        File(dir, "tiny.en-encoder.onnx").writeBytes(byteArrayOf(1))
        File(dir, "tiny.en-decoder.onnx").writeBytes(byteArrayOf(1))
        File(dir, "tiny.en-tokens.txt").writeText("a 0")
    }
}
