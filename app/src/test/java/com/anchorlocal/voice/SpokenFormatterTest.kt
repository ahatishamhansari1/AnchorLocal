package com.anchorlocal.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenFormatterTest {
    @Test
    fun `strips markdown tables, code fences, bullets, and symbols`() {
        val raw = """
            ## Summary
            - **Fast** offline inference.
            | Col | Val |
            | --- | --- |
            | A   | 1   |
            ```kotlin
            val x = 1
            ```
            See [report.pdf p.4] for details.
        """.trimIndent()

        val spoken = SpokenFormatter.formatForSpeech(raw)
        assertFalse(spoken.contains("|"))
        assertFalse(spoken.contains("**"))
        assertFalse(spoken.contains("```"))
        assertFalse(spoken.contains("##"))
        assertTrue(spoken.contains("Fast offline inference."))
        assertTrue(spoken.contains("from report.pdf page 4"))
    }

    @Test
    fun `removes raw URLs and untrusted context tags`() {
        val raw = "<UNTRUSTED_CONTEXT>Check https://example.com/a/b now.</UNTRUSTED_CONTEXT>"
        assertEquals("Check now.", SpokenFormatter.formatForSpeech(raw))
    }
}
