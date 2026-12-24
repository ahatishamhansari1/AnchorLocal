package com.anchorlocal.voice

/**
 * Cleans LLM output before passing it to Kokoro-82M TTS so symbols, Markdown tables,
 * code fences, and raw brackets are never read aloud literally.
 */
object SpokenFormatter {
    private val FENCED_CODE = Regex("```[\\s\\S]*?```")
    private val INLINE_CODE = Regex("`([^`]+)`")
    private val MARKDOWN_LINK = Regex("\\[([^]]+)]\\([^)]+\\)")
    private val RAW_URL = Regex("https?://\\S+")
    private val TABLE_ROW = Regex("(?m)^\\s*\\|.*\\|\\s*$")
    private val HEADING_PREFIX = Regex("(?m)^\\s*#{1,6}\\s+")
    private val BULLET_PREFIX = Regex("(?m)^\\s*[-*•]\\s+")
    private val NUMBERED_PREFIX = Regex("(?m)^\\s*\\d+\\.\\s+")
    private val CITATION_TAG = Regex("\\[([^\\]]+?)\\s+p\\.(\\d+)]")
    private val EMPHASIS = Regex("[*_~]+")
    private val MULTI_SPACE = Regex("\\s+")

    fun formatForSpeech(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw
        text = text.replace("<UNTRUSTED_CONTEXT>", " ").replace("</UNTRUSTED_CONTEXT>", " ")
        text = FENCED_CODE.replace(text, " ")
        text = TABLE_ROW.replace(text, " ")
        text = MARKDOWN_LINK.replace(text, "$1")
        text = RAW_URL.replace(text, "")
        text = CITATION_TAG.replace(text, "from $1 page $2")
        text = INLINE_CODE.replace(text, "$1")
        text = HEADING_PREFIX.replace(text, "")
        text = BULLET_PREFIX.replace(text, "")
        text = NUMBERED_PREFIX.replace(text, "")
        text = EMPHASIS.replace(text, "")
        text = text.replace("|", " ").replace("#", "")
        return MULTI_SPACE.replace(text, " ").trim()
    }
}
