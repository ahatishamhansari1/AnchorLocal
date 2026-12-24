package com.anchorlocal.voice

import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

enum class VoicePhase {
    IDLE,
    LISTENING,
    TRANSCRIBING,
    SPEAKING,
    ERROR,
}

data class VoiceUiState(
    val voiceModeEnabled: Boolean = false,
    val phase: VoicePhase = VoicePhase.IDLE,
    val liveTranscript: String = "",
    val statusMessage: String? = null,
    val assetStatus: VoiceAssetStatus = VoiceAssetStatus(
        hasVad = false,
        hasStt = false,
        sttBackendLabel = "Missing",
        hasTts = false,
    ),
)

/**
 * Orchestrates the offline Push-to-Talk voice loop:
 * AudioRecord (16 kHz) -> Silero VAD silence trim -> Moonshine/Whisper STT ->
 * SentenceChunker -> SpokenFormatter -> Kokoro-82M TTS -> Media3 ExoPlayer.
 */
class VoiceController(
    private val paths: VoiceModelPaths,
    private val vadEngine: VadEngine,
    private val sttEngine: SttEngine,
    private val ttsEngine: TtsEngine,
    private val audioPlayer: TtsAudioPlayer,
    private val ttsCacheDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(VoiceUiState(assetStatus = paths.status()))
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private val sentenceChunker = SentenceChunker()
    private val wavSeq = AtomicInteger(0)

    fun refreshAssetStatus() {
        _state.update { it.copy(assetStatus = paths.status()) }
    }

    fun setVoiceMode(enabled: Boolean) {
        _state.update { it.copy(voiceModeEnabled = enabled) }
        if (!enabled) {
            stopSpeaking()
        }
    }

    fun toggleVoiceMode() {
        setVoiceMode(!_state.value.voiceModeEnabled)
    }

    fun onListeningStarted() {
        stopSpeaking()
        _state.update {
            it.copy(
                phase = VoicePhase.LISTENING,
                liveTranscript = "",
                statusMessage = "Listening (16 kHz offline)… release to transcribe.",
            )
        }
    }

    /**
     * Runs Silero VAD trimming + Moonshine/Whisper STT on captured 16 kHz float PCM.
     */
    suspend fun transcribeCapturedAudio(samples16k: FloatArray): Result<String> =
        withContext(ioDispatcher) {
            val status = paths.status()
            _state.update { it.copy(assetStatus = status) }

            if (samples16k.isEmpty()) {
                _state.update { it.copy(phase = VoicePhase.IDLE, statusMessage = "No audio captured.") }
                return@withContext Result.failure(IllegalArgumentException("No audio captured."))
            }

            if (!status.hasStt) {
                val msg = "Voice STT model missing under files/voice_models/ (${status.missingSummary()})."
                _state.update { it.copy(phase = VoicePhase.ERROR, statusMessage = msg) }
                return@withContext Result.failure(IllegalStateException(msg))
            }

            _state.update {
                it.copy(phase = VoicePhase.TRANSCRIBING, statusMessage = "Trimming silence & transcribing…")
            }

            runCatching {
                val trimmed = if (status.hasVad) {
                    val vadOut = vadEngine.trimSilence(samples16k)
                    if (vadOut.isNotEmpty()) vadOut else samples16k
                } else {
                    samples16k
                }
                sttEngine.transcribe(trimmed).trim()
            }.onSuccess { transcript ->
                if (transcript.isBlank()) {
                    _state.update {
                        it.copy(
                            phase = VoicePhase.IDLE,
                            liveTranscript = "",
                            statusMessage = "No speech detected.",
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            phase = VoicePhase.IDLE,
                            liveTranscript = transcript,
                            statusMessage = null,
                        )
                    }
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        phase = VoicePhase.ERROR,
                        statusMessage = err.message ?: "Offline transcription failed.",
                    )
                }
            }
        }

    fun beginSpeechStream() {
        sentenceChunker.reset()
        stopSpeaking()
    }

    /**
     * Feeds a streaming LLM delta into [SentenceChunker]. Any completed sentence is immediately
     * cleaned via [SpokenFormatter], synthesized with Kokoro-82M, and queued into Media3.
     */
    suspend fun onAssistantTokenDelta(delta: String) {
        if (!_state.value.voiceModeEnabled) return
        val sentences = sentenceChunker.append(delta)
        for (sentence in sentences) {
            speakSentence(sentence)
        }
    }

    suspend fun finishSpeechStream() {
        if (!_state.value.voiceModeEnabled) return
        sentenceChunker.flush()?.let { speakSentence(it) }
    }

    fun stopSpeaking() {
        sentenceChunker.reset()
        audioPlayer.stop()
        if (_state.value.phase == VoicePhase.SPEAKING) {
            _state.update { it.copy(phase = VoicePhase.IDLE, statusMessage = null) }
        }
    }

    fun releaseNativeEngines() {
        stopSpeaking()
        vadEngine.release()
        sttEngine.release()
        ttsEngine.release()
    }

    private suspend fun speakSentence(rawSentence: String) = withContext(ioDispatcher) {
        val spoken = SpokenFormatter.formatForSpeech(rawSentence)
        if (spoken.isBlank()) return@withContext
        if (!_state.value.assetStatus.hasTts) {
            _state.update {
                it.copy(
                    statusMessage = "Voice reply text ready. Install Kokoro-82M under files/voice_models/kokoro/ for TTS.",
                )
            }
            return@withContext
        }

        _state.update { it.copy(phase = VoicePhase.SPEAKING) }
        val audio = runCatching { ttsEngine.synthesize(spoken) }.getOrNull() ?: return@withContext
        val outFile = File(ttsCacheDir, "tts_${wavSeq.incrementAndGet()}.wav")
        WaveFileWriter.writeWavFile(audio.samples, audio.sampleRate, outFile)
        audioPlayer.enqueueWav(outFile)
    }
}
