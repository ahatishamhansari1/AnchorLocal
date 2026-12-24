package com.anchorlocal.llm

import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest

data class Sha256CheckResult(
    val actualHex: String,
    val expectedHex: String,
    val matches: Boolean,
)

object Sha256Verifier {
    private const val BUFFER_SIZE = 64 * 1024

    fun digestStream(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().toHexStringLower()
    }

    fun computeSha256(file: File): String =
        FileInputStream(file).buffered(BUFFER_SIZE).use { digestStream(it) }

    fun verifyFile(file: File, expectedSha256: String): Sha256CheckResult {
        val normalizedExpected = expectedSha256.trim().lowercase()
        val actual = computeSha256(file)
        return Sha256CheckResult(
            actualHex = actual,
            expectedHex = normalizedExpected,
            matches = normalizedExpected.isNotEmpty() && actual == normalizedExpected,
        )
    }

    fun shortFingerprint(sha256: String): String {
        val normalized = sha256.trim().lowercase()
        return if (normalized.length <= 12) normalized else "${normalized.take(6)}…${normalized.takeLast(6)}"
    }

    fun ByteArray.toHexStringLower(): String {
        val hexChars = "0123456789abcdef"
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }
}
