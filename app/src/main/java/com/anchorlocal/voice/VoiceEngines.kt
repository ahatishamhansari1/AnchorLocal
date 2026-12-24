package com.anchorlocal.voice

import java.io.File

interface VadEngine {
    /** Trims leading/trailing/inter-speech silence using Silero VAD and returns speech-only PCM. */
    fun trimSilence(samples16k: FloatArray): FloatArray
    fun release()
}

interface SttEngine {
    /** Transcribes 16 kHz mono float PCM into text. */
    fun transcribe(samples16k: FloatArray): String
    fun release()
}

data class SynthesizedAudio(
    val samples: FloatArray,
    val sampleRate: Int,
)

interface TtsEngine {
    fun synthesize(text: String, speakerId: Int = 0, speed: Float = 1.0f): SynthesizedAudio?
    fun release()
}

interface TtsAudioPlayer {
    fun enqueueWav(file: File)
    fun stop()
    fun release()
}
