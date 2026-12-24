package com.anchorlocal.voice

/**
 * Incremental sentence-boundary chunker for low-latency streaming TTS.
 *
 * Feeds partial token deltas from the LLM and emits complete sentences as soon as a
 * terminator (`.`, `?`, `!`, or blank line) arrives, avoiding false splits on decimals
 * (`3.14`) and common abbreviations (`Dr.`, `Mr.`, `e.g.`).
 */
class SentenceChunker(
    private val minSentenceChars: Int = 6,
) {
    private val buffer = StringBuilder()

    fun append(delta: String): List<String> {
        if (delta.isEmpty()) return emptyList()
        buffer.append(delta)
        val emitted = mutableListOf<String>()

        while (true) {
            val splitIdx = findNextBoundary(buffer) ?: break
            val candidate = buffer.substring(0, splitIdx + 1).trim()
            buffer.delete(0, splitIdx + 1)
            if (candidate.isNotEmpty()) {
                emitted += candidate
            }
        }
        return emitted
    }

    fun flush(): String? {
        val remaining = buffer.toString().trim()
        buffer.setLength(0)
        return remaining.ifBlank { null }
    }

    fun reset() {
        buffer.setLength(0)
    }

    private fun findNextBoundary(text: CharSequence): Int? {
        val len = text.length
        for (i in 0 until len) {
            val ch = text[i]
            val isSentenceEnd = ch == '.' || ch == '?' || ch == '!'
            val isNewlineEnd = ch == '\n' && i >= minSentenceChars

            if (!isSentenceEnd && !isNewlineEnd) continue
            if (i + 1 < minSentenceChars) continue

            if (isNewlineEnd) {
                return i
            }

            // Wait for lookahead character on '.' so we don't split decimals (3.14) mid-stream.
            val nextChar = if (i + 1 < len) text[i + 1] else return null
            if (!nextChar.isWhitespace() && nextChar != '"' && nextChar != '\'' && nextChar != ')') {
                continue
            }

            // Avoid splitting common abbreviations ending in '.'.
            // Decimals like 3.14 are already skipped above because the next char is a digit.
            if (ch == '.') {
                val prevWord = lastWordBefore(text, i).lowercase()
                if (prevWord in ABBREVIATIONS) continue
            }

            return i
        }
        return null
    }

    private fun lastWordBefore(text: CharSequence, endExclusive: Int): String {
        var start = endExclusive
        while (start > 0 && !text[start - 1].isWhitespace()) {
            start--
        }
        return text.subSequence(start, endExclusive).toString().trim('(', '"', '\'')
    }

    private companion object {
        val ABBREVIATIONS = setOf(
            "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs",
            "etc", "e.g", "i.e", "approx", "no", "fig", "p", "pp",
        )
    }
}
