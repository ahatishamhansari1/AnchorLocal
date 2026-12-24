package com.anchorlocal.voice

import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceControllerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeVad : VadEngine {
        var trimCalled = false
        override fun trimSilence(samples16k: FloatArray): FloatArray {
            trimCalled = true
            return samples16k.copyOfRange(0, minOf(samples16k.size, 800))
        }
        override fun release() {}
    }

    private class FakeStt(private val output: String = "Set a reminder") : SttEngine {
        override fun transcribe(samples16k: FloatArray): String = output
        override fun release() {}
    }

    private class FakeTts : TtsEngine {
        val spokenTexts = mutableListOf<String>()
        override fun synthesize(text: String, speakerId: Int, speed: Float): SynthesizedAudio {
            spokenTexts += text
            return SynthesizedAudio(FloatArray(200) { 0.1f }, sampleRate = 24000)
        }
        override fun release() {}
    }

    private class FakePlayer : TtsAudioPlayer {
        val enqueued = mutableListOf<File>()
        var stopCalls = 0
        override fun enqueueWav(file: File) { enqueued += file }
        override fun stop() { stopCalls++ }
        override fun release() {}
    }

    private fun installAllVoiceAssets(root: File): VoiceModelPaths {
        File(root, "silero_vad.onnx").writeBytes(byteArrayOf(1, 2, 3))
        val moonshine = File(root, "moonshine").apply { mkdirs() }
        File(moonshine, "preprocess.onnx").writeBytes(byteArrayOf(1))
        File(moonshine, "encode.onnx").writeBytes(byteArrayOf(1))
        File(moonshine, "uncached_decode.onnx").writeBytes(byteArrayOf(1))
        File(moonshine, "cached_decode.onnx").writeBytes(byteArrayOf(1))
        File(moonshine, "tokens.txt").writeText("a 0")
        val kokoro = File(root, "kokoro").apply { mkdirs() }
        File(kokoro, "model.onnx").writeBytes(byteArrayOf(1))
        File(kokoro, "voices.bin").writeBytes(byteArrayOf(1))
        File(kokoro, "tokens.txt").writeText("a 0")
        File(kokoro, "espeak-ng-data").mkdirs()
        return VoiceModelPaths(root)
    }

    @Test
    fun `transcribe trims silence via VAD and transcribes via STT`() = runTest {
        val paths = installAllVoiceAssets(tempFolder.newFolder("voice_models"))
        val vad = FakeVad()
        val stt = FakeStt("What is on page three?")
        val controller = VoiceController(
            paths = paths,
            vadEngine = vad,
            sttEngine = stt,
            ttsEngine = FakeTts(),
            audioPlayer = FakePlayer(),
            ttsCacheDir = tempFolder.newFolder("tts_cache"),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        val result = controller.transcribeCapturedAudio(FloatArray(1600) { 0.2f })
        assertTrue(result.isSuccess)
        assertTrue(vad.trimCalled)
        assertEquals("What is on page three?", result.getOrThrow())
        assertEquals("What is on page three?", controller.state.value.liveTranscript)
    }

    @Test
    fun `streaming tokens enqueue sentence-chunked Kokoro WAVs immediately`() = runTest {
        val paths = installAllVoiceAssets(tempFolder.newFolder("voice_models"))
        val tts = FakeTts()
        val player = FakePlayer()
        val controller = VoiceController(
            paths = paths,
            vadEngine = FakeVad(),
            sttEngine = FakeStt(),
            ttsEngine = tts,
            audioPlayer = player,
            ttsCacheDir = tempFolder.newFolder("tts_cache"),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        controller.setVoiceMode(true)
        controller.beginSpeechStream()
        controller.onAssistantTokenDelta("First sentence. ")
        controller.onAssistantTokenDelta("Second one")
        controller.finishSpeechStream()

        assertEquals(listOf("First sentence.", "Second one"), tts.spokenTexts)
        assertEquals(2, player.enqueued.size)
        assertTrue(player.enqueued.all { it.exists() && it.length() > 44L })
    }

    @Test
    fun `missing STT asset returns clear actionable error`() = runTest {
        val paths = VoiceModelPaths(tempFolder.newFolder("empty_voice_models"))
        val controller = VoiceController(
            paths = paths,
            vadEngine = FakeVad(),
            sttEngine = FakeStt(),
            ttsEngine = FakeTts(),
            audioPlayer = FakePlayer(),
            ttsCacheDir = tempFolder.newFolder("tts_cache"),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        val result = controller.transcribeCapturedAudio(FloatArray(1600) { 0.2f })
        assertTrue(result.isFailure)
        assertEquals(VoicePhase.ERROR, controller.state.value.phase)
    }
}
