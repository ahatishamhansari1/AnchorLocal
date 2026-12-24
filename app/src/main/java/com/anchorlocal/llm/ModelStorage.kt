package com.anchorlocal.llm

import android.content.ContentResolver
import android.net.Uri
import com.anchorlocal.AppConfig
import com.anchorlocal.data.RamFitScorer
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

data class ImportedModelResult(
    val spec: ModelSpec,
    val file: File,
)

/**
 * Manages verified GGUF files under `filesDir/models/` with path-traversal protection
 * and GGUF magic-bytes header validation (`0x47 0x47 0x55 0x46` = "GGUF").
 */
class ModelStorage(
    val modelsDir: File,
) {
    init {
        if (!modelsDir.exists()) {
            modelsDir.mkdirs()
        }
    }

    fun finalFileFor(fileName: String): File {
        val safeName = sanitizeFileName(fileName)
        val resolved = File(modelsDir, safeName).canonicalFile
        val root = modelsDir.canonicalFile
        if (!resolved.path.startsWith(root.path + File.separator)) {
            throw SecurityException("Rejected model path outside storage root: $fileName")
        }
        return resolved
    }

    fun partFileFor(fileName: String): File = File(modelsDir, "${sanitizeFileName(fileName)}.part")

    fun isInstalled(spec: ModelSpec): Boolean {
        val file = finalFileFor(spec.fileName)
        return file.exists() && file.length() > 0L && hasGgufMagicHeader(file)
    }

    fun partialBytes(spec: ModelSpec): Long {
        val part = partFileFor(spec.fileName)
        return if (part.exists()) part.length() else 0L
    }

    fun deleteModelFiles(spec: ModelSpec) {
        runCatching { finalFileFor(spec.fileName).delete() }
        runCatching { partFileFor(spec.fileName).delete() }
    }

    fun commitVerifiedPart(partFile: File, finalFile: File) {
        if (!hasGgufMagicHeader(partFile)) {
            partFile.delete()
            throw IOException("Downloaded file is not a valid GGUF binary (missing GGUF magic header).")
        }
        if (finalFile.exists()) {
            finalFile.delete()
        }
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
    }

    suspend fun importFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
        rawDisplayName: String,
        role: ModelRole,
    ): ImportedModelResult = withContext(Dispatchers.IO) {
        val safeName = ensureUniqueFileName(sanitizeFileName(rawDisplayName))
        val partFile = File(modelsDir, "$safeName.part")
        val finalFile = finalFileFor(safeName)

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open selected file stream.")
            var totalBytes = 0L
            val header = ByteArray(4)
            var headerFilled = 0

            input.use { src ->
                FileOutputStream(partFile).use { dst ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        yield()
                        val read = src.read(buffer)
                        if (read <= 0) break
                        if (headerFilled < 4) {
                            val toCopy = minOf(4 - headerFilled, read)
                            System.arraycopy(buffer, 0, header, headerFilled, toCopy)
                            headerFilled += toCopy
                        }
                        dst.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        totalBytes += read
                    }
                    dst.flush()
                }
            }

            if (headerFilled < 4 || !isGgufMagic(header)) {
                partFile.delete()
                throw IOException("Selected file is not a valid GGUF model (missing 'GGUF' header).")
            }

            val sha256 = with(Sha256Verifier) { digest.digest().toHexStringLower() }
            commitVerifiedPart(partFile, finalFile)

            val displayLabel = safeName.removeSuffix(".gguf")
                .replace('_', ' ')
                .replace('-', ' ')
                .trim()
                .ifBlank { "Local GGUF" }

            val inferredFamily = when {
                role == ModelRole.EMBEDDING -> ChatTemplateFamily.EMBEDDING
                displayLabel.contains("llama", ignoreCase = true) -> ChatTemplateFamily.LLAMA3
                displayLabel.contains("qwen", ignoreCase = true) -> ChatTemplateFamily.CHATML
                else -> ChatTemplateFamily.GENERIC
            }

            val estRamMb = RamFitScorer.estimateRamMbFromFileSize(totalBytes)
            val spec = ModelSpec(
                id = "local-${sha256.take(12)}",
                displayName = displayLabel,
                description = "Imported local GGUF file ($safeName).",
                role = role,
                quantization = inferQuantization(safeName),
                chatFamily = inferredFamily,
                fileName = safeName,
                url = null,
                sizeBytes = totalBytes,
                sha256 = sha256,
                estimatedRamMb = estRamMb,
                recommendedMinRamMb = (estRamMb + AppConfig.RAM_SAFETY_RESERVE_MB).coerceAtLeast(3072L),
                contextLength = AppConfig.DEFAULT_CONTEXT_LENGTH,
                license = "User-provided local model",
                source = ModelSource.LOCAL_IMPORT,
            )
            ImportedModelResult(spec = spec, file = finalFile)
        } catch (e: Throwable) {
            partFile.delete()
            throw e
        }
    }

    private fun ensureUniqueFileName(candidate: String): String {
        if (!File(modelsDir, candidate).exists()) return candidate
        val stem = candidate.removeSuffix(".gguf")
        var idx = 1
        while (idx < 1000) {
            val next = "${stem}_$idx.gguf"
            if (!File(modelsDir, next).exists()) return next
            idx++
        }
        return "${stem}_${System.currentTimeMillis()}.gguf"
    }

    companion object {
        private val GGUF_MAGIC = byteArrayOf(0x47, 0x47, 0x55, 0x46) // "GGUF"
        private val INVALID_FILE_CHARS = Regex("[^A-Za-z0-9._-]")
        private val QUANT_REGEX = Regex("(Q[2-8]_[A-Z0-9_]+|F16|F32|BF16|IQ[1-4]_[A-Z0-9]+)", RegexOption.IGNORE_CASE)

        fun sanitizeFileName(raw: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
            val cleaned = base.replace("..", "")
                .replace(INVALID_FILE_CHARS, "_")
                .trim('_')
                .ifBlank { "imported_model.gguf" }
            return if (cleaned.endsWith(".gguf", ignoreCase = true)) {
                cleaned.dropLast(5) + ".gguf"
            } else {
                "$cleaned.gguf"
            }
        }

        fun isGgufMagic(bytes: ByteArray): Boolean =
            bytes.size >= 4 &&
                bytes[0] == GGUF_MAGIC[0] &&
                bytes[1] == GGUF_MAGIC[1] &&
                bytes[2] == GGUF_MAGIC[2] &&
                bytes[3] == GGUF_MAGIC[3]

        fun hasGgufMagicHeader(file: File): Boolean {
            if (!file.exists() || file.length() < 4L) return false
            val header = ByteArray(4)
            return FileInputStream(file).use { it.read(header) == 4 && isGgufMagic(header) }
        }

        fun inferQuantization(fileName: String): String =
            QUANT_REGEX.find(fileName)?.value?.uppercase() ?: "GGUF"
    }
}
