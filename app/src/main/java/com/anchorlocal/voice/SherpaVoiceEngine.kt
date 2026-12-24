package com.anchorlocal.voice

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

/**
 * Real `sherpa-onnx` 2.0.4 native wrappers (zero custom C++/JNI code).
 * Lazy-loaded from `filesDir/voice_models/` and cleanly releasable on `onTrimMemory()`.
 */
class SherpaVadEngine(
    private val paths: VoiceModelPaths,
) : VadEngine {
    @Volatile
    private var vad: Vad? = null

    @Synchronized
    override fun trimSilence(samples16k: FloatArray): FloatArray {
        val file = paths.vadFile
        if (!file.exists() || samples16k.isEmpty()) return samples16k

        val engine = vad ?: run {
            val silero = SileroVadModelConfig(
                model = file.absolutePath,
                threshold = 0.5f,
                minSilenceDuration = 0.35f,
                minSpeechDuration = 0.15f,
                windowSize = WINDOW_SIZE,
                maxSpeechDuration = 30.0f,
            )
            val cfg = VadModelConfig(
                sileroVadModelConfig = silero,
                sampleRate = SAMPLE_RATE_16K,
                numThreads = 1,
                provider = "cpu",
                debug = false,
            )
            Vad(assetManager = null, config = cfg).also { vad = it }
        }

        engine.reset()
        var offset = 0
        while (offset + WINDOW_SIZE <= samples16k.size) {
            val frame = samples16k.copyOfRange(offset, offset + WINDOW_SIZE)
            engine.acceptWaveform(frame)
            offset += WINDOW_SIZE
        }
        engine.flush()

        val kept = ArrayList<FloatArray>()
        var total = 0
        while (!engine.empty()) {
            val seg = engine.front().samples
            engine.pop()
            if (seg.isNotEmpty()) {
                kept += seg
                total += seg.size
            }
        }

        if (total == 0) return FloatArray(0)
        val merged = FloatArray(total)
        var pos = 0
        for (chunk in kept) {
            System.arraycopy(chunk, 0, merged, pos, chunk.size)
            pos += chunk.size
        }
        return merged
    }

    @Synchronized
    override fun release() {
        runCatching { vad?.release() }
        vad = null
    }

    private companion object {
        const val SAMPLE_RATE_16K = 16000
        const val WINDOW_SIZE = 512
    }
}

class SherpaSttEngine(
    private val paths: VoiceModelPaths,
) : SttEngine {
    @Volatile
    private var recognizer: OfflineRecognizer? = null

    @Synchronized
    override fun transcribe(samples16k: FloatArray): String {
        if (samples16k.isEmpty()) return ""
        val engine = recognizer ?: createRecognizer().also { recognizer = it }
            ?: return ""

        val stream = engine.createStream()
        return try {
            stream.acceptWaveform(samples16k, sampleRate = 16000)
            engine.decode(stream)
            engine.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    private fun createRecognizer(): OfflineRecognizer? {
        val moonshine = paths.moonshineFiles
        val whisper = paths.whisperFiles
        val modelConfig = when {
            moonshine != null -> OfflineModelConfig(
                moonshine = OfflineMoonshineModelConfig(
                    preprocessor = moonshine.preprocessor.absolutePath,
                    encoder = moonshine.encoder.absolutePath,
                    uncachedDecoder = moonshine.uncachedDecoder.absolutePath,
                    cachedDecoder = moonshine.cachedDecoder.absolutePath,
                ),
                tokens = moonshine.tokens.absolutePath,
                numThreads = 2,
                provider = "cpu",
                debug = false,
            )
            whisper != null -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = whisper.encoder.absolutePath,
                    decoder = whisper.decoder.absolutePath,
                    language = "en",
                    task = "transcribe",
                ),
                tokens = whisper.tokens.absolutePath,
                numThreads = 2,
                provider = "cpu",
                debug = false,
            )
            else -> return null
        }

        val config = OfflineRecognizerConfig(modelConfig = modelConfig)
        return OfflineRecognizer(assetManager = null, config = config)
    }

    @Synchronized
    override fun release() {
        runCatching { recognizer?.release() }
        recognizer = null
    }
}

class SherpaKokoroTtsEngine(
    private val paths: VoiceModelPaths,
) : TtsEngine {
    @Volatile
    private var tts: OfflineTts? = null

    @Synchronized
    override fun synthesize(text: String, speakerId: Int, speed: Float): SynthesizedAudio? {
        if (text.isBlank()) return null
        val engine = tts ?: createTts().also { tts = it } ?: return null
        val generated = engine.generate(text = text, sid = speakerId, speed = speed)
        return if (generated.samples.isNotEmpty()) {
            SynthesizedAudio(samples = generated.samples, sampleRate = generated.sampleRate)
        } else {
            null
        }
    }

    private fun createTts(): OfflineTts? {
        val kokoro = paths.kokoroFiles ?: return null
        val kokoroCfg = OfflineTtsKokoroModelConfig(
            model = kokoro.model.absolutePath,
            voices = kokoro.voices.absolutePath,
            tokens = kokoro.tokens.absolutePath,
            dataDir = kokoro.dataDir.absolutePath,
            lang = "en-us",
        )
        val modelCfg = OfflineTtsModelConfig(
            kokoro = kokoroCfg,
            numThreads = 2,
            debug = false,
            provider = "cpu",
        )
        val config = OfflineTtsConfig(
            model = modelCfg,
            maxNumSentences = 1,
            silenceScale = 0.2f,
        )
        return OfflineTts(assetManager = null, config = config)
    }

    @Synchronized
    override fun release() {
        runCatching { tts?.release() }
        tts = null
    }
}
