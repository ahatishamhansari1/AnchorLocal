package com.anchorlocal.voice

import java.io.File

data class VoiceAssetStatus(
    val hasVad: Boolean,
    val vadBackendLabel: String = "Missing",
    val hasStt: Boolean,
    val sttBackendLabel: String,
    val hasTts: Boolean,
) {
    val isReadyForVoiceLoop: Boolean
        get() = hasVad && hasStt && hasTts

    fun missingSummary(): String = buildList {
        if (!hasVad) add("VAD (`silero_vad.int8.onnx` or `ten_vad.onnx`)")
        if (!hasStt) add("STT (`parakeet/`, `canary/`, `moonshine/`, or `whisper/`)")
        if (!hasTts) add("Kokoro-82M TTS (`kokoro/`)")
    }.joinToString(", ")
}

/**
 * Expected on-device paths for `sherpa-onnx` 2.0.4 offline voice assets under `filesDir/voice_models/`.
 *
 * Auto-selects the highest-accuracy installed STT backend without extra UI complexity:
 *   1. NVIDIA Parakeet TDT 0.6B INT8 (`parakeet/`) — best accuracy on 8–12 GB+ devices
 *   2. NVIDIA Canary 180M Flash INT8 (`canary/`) — best balanced NVIDIA model on 6–8 GB devices
 *   3. Moonshine Tiny EN (`moonshine/`) — ultra-light fallback on 4–6 GB devices
 *   4. Whisper Tiny EN (`whisper/`) — compatibility fallback
 *
 * VAD uses TEN VAD (`ten_vad.onnx`) or Silero VAD INT8 (`silero_vad.int8.onnx`, 207 KB) —
 * both built into `sherpa-onnx-2.0.4.aar` with zero custom C++/JNI.
 */
class VoiceModelPaths(val rootDir: File) {
    val tenVadFile: File
        get() = listOf("ten_vad.int8.onnx", "ten_vad.onnx", "ten-vad.onnx")
            .map { File(rootDir, it) }
            .firstOrNull { it.exists() && it.length() > 0L }
            ?: File(rootDir, "ten_vad.onnx")

    val sileroVadFile: File
        get() = listOf("silero_vad.int8.onnx", "silero_vad.onnx", "silero_vad_v5.onnx")
            .map { File(rootDir, it) }
            .firstOrNull { it.exists() && it.length() > 0L }
            ?: File(rootDir, "silero_vad.int8.onnx")

    val vadFile: File
        get() = if (tenVadFile.exists() && tenVadFile.length() > 0L) tenVadFile else sileroVadFile

    val isUsingTenVad: Boolean
        get() = tenVadFile.exists() && tenVadFile.length() > 0L

    val parakeetDir: File get() = File(rootDir, "parakeet")
    val canaryDir: File get() = File(rootDir, "canary")
    val moonshineDir: File get() = File(rootDir, "moonshine")
    val whisperDir: File get() = File(rootDir, "whisper")
    val kokoroDir: File get() = File(rootDir, "kokoro")

    val parakeetFiles: ParakeetFiles?
        get() {
            if (!parakeetDir.isDirectory) return null
            val enc = findFile(parakeetDir, "encoder")
            val dec = findFile(parakeetDir, "decoder")
            val joiner = findFile(parakeetDir, "joiner")
            val tokens = File(parakeetDir, "tokens.txt")
            return if (enc != null && dec != null && joiner != null && tokens.exists()) {
                ParakeetFiles(enc, dec, joiner, tokens)
            } else {
                null
            }
        }

    val canaryFiles: CanaryFiles?
        get() {
            if (!canaryDir.isDirectory) return null
            val enc = findFile(canaryDir, "encoder")
            val dec = findFile(canaryDir, "decoder")
            val tokens = File(canaryDir, "tokens.txt")
            return if (enc != null && dec != null && tokens.exists()) {
                CanaryFiles(enc, dec, tokens)
            } else {
                null
            }
        }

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
        val hasTen = isUsingTenVad
        val hasSilero = sileroVadFile.exists() && sileroVadFile.length() > 0L
        val vadLabel = when {
            hasTen -> "TEN VAD"
            hasSilero -> "Silero VAD"
            else -> "Missing"
        }

        val sttLabel = when {
            parakeetFiles != null -> "Parakeet TDT"
            canaryFiles != null -> "Canary 180M"
            moonshineFiles != null -> "Moonshine"
            whisperFiles != null -> "Whisper"
            else -> "Missing"
        }

        return VoiceAssetStatus(
            hasVad = hasTen || hasSilero,
            vadBackendLabel = vadLabel,
            hasStt = sttLabel != "Missing",
            sttBackendLabel = sttLabel,
            hasTts = kokoroFiles != null,
        )
    }

    private fun findFile(dir: File, keyword: String): File? =
        dir.listFiles()?.firstOrNull {
            it.isFile && it.name.contains(keyword, ignoreCase = true) &&
                (it.name.endsWith(".onnx") || it.name.endsWith(".txt"))
        }

    data class ParakeetFiles(
        val encoder: File,
        val decoder: File,
        val joiner: File,
        val tokens: File,
    )

    data class CanaryFiles(
        val encoder: File,
        val decoder: File,
        val tokens: File,
    )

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
