package com.anchorlocal.voice

import java.io.File

data class VoiceAssetStatus(
    val hasVad: Boolean,
    val hasStt: Boolean,
    val sttBackendLabel: String,
    val hasTts: Boolean,
) {
    val isReadyForVoiceLoop: Boolean
        get() = hasVad && hasStt && hasTts

    fun missingSummary(): String = buildList {
        if (!hasVad) add("Silero VAD (`silero_vad.onnx`)")
        if (!hasStt) add("STT (`moonshine/` or `whisper/`)")
        if (!hasTts) add("Kokoro-82M TTS (`kokoro/`)")
    }.joinToString(", ")
}

/**
 * Expected on-device paths for `sherpa-onnx` offline voice assets under `filesDir/voice_models/`.
 */
class VoiceModelPaths(val rootDir: File) {
    val vadFile: File
        get() = listOf("silero_vad.int8.onnx", "silero_vad.onnx", "silero_vad_v5.onnx")
            .map { File(rootDir, it) }
            .firstOrNull { it.exists() && it.length() > 0L }
            ?: File(rootDir, "silero_vad.onnx")

    val moonshineDir: File get() = File(rootDir, "moonshine")
    val whisperDir: File get() = File(rootDir, "whisper")
    val kokoroDir: File get() = File(rootDir, "kokoro")

    val moonshineFiles: MoonshineFiles?
        get() {
            if (!moonshineDir.isDirectory) return null
            val pre = findFile(moonshineDir, "preprocess")
            val enc = findFile(moonshineDir, "encode")
            val uncached = findFile(moonshineDir, "uncached_decode")
            val cached = findFile(moonshineDir, "cached_decode")
            val tokens = File(moonshineDir, "tokens.txt")
            return if (pre != null && enc != null && uncached != null && cached != null && tokens.exists()) {
                MoonshineFiles(pre, enc, uncached, cached, tokens)
            } else {
                null
            }
        }

    val whisperFiles: WhisperFiles?
        get() {
            if (!whisperDir.isDirectory) return null
            val enc = findFile(whisperDir, "encoder")
            val dec = findFile(whisperDir, "decoder")
            val tokens = findFile(whisperDir, "tokens")
            return if (enc != null && dec != null && tokens != null) {
                WhisperFiles(enc, dec, tokens)
            } else {
                null
            }
        }

    val kokoroFiles: KokoroFiles?
        get() {
            if (!kokoroDir.isDirectory) return null
            val model = File(kokoroDir, "model.onnx").takeIf { it.exists() }
                ?: File(kokoroDir, "model.int8.onnx").takeIf { it.exists() }
            val voices = File(kokoroDir, "voices.bin")
            val tokens = File(kokoroDir, "tokens.txt")
            val dataDir = File(kokoroDir, "espeak-ng-data")
            return if (model != null && voices.exists() && tokens.exists() && dataDir.isDirectory) {
                KokoroFiles(model, voices, tokens, dataDir)
            } else {
                null
            }
        }

    fun status(): VoiceAssetStatus {
        val hasVad = vadFile.exists() && vadFile.length() > 0L
        val hasMoonshine = moonshineFiles != null
        val hasWhisper = whisperFiles != null
        val sttLabel = when {
            hasMoonshine -> "Moonshine"
            hasWhisper -> "Whisper"
            else -> "Missing"
        }
        return VoiceAssetStatus(
            hasVad = hasVad,
            hasStt = hasMoonshine || hasWhisper,
            sttBackendLabel = sttLabel,
            hasTts = kokoroFiles != null,
        )
    }

    private fun findFile(dir: File, keyword: String): File? =
        dir.listFiles()?.firstOrNull {
            it.isFile && it.name.contains(keyword, ignoreCase = true) &&
                (it.name.endsWith(".onnx") || it.name.endsWith(".txt"))
        }

    data class MoonshineFiles(
        val preprocessor: File,
        val encoder: File,
        val uncachedDecoder: File,
        val cachedDecoder: File,
        val tokens: File,
    )

    data class WhisperFiles(
        val encoder: File,
        val decoder: File,
        val tokens: File,
    )

    data class KokoroFiles(
        val model: File,
        val voices: File,
        val tokens: File,
        val dataDir: File,
    )
}
