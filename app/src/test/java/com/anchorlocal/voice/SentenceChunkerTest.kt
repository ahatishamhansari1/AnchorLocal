package com.anchorlocal.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentenceChunkerTest {
    @Test
    fun `emits sentences incrementally during token streaming`() {
        val chunker = SentenceChunker()
        val emitted = mutableListOf<String>()

        emitted += chunker.append("Hello there")
        emitted += chunker.append(". How are ")
        emitted += chunker.append("you? ")
        emitted += chunker.append("I am fine")

        assertEquals(listOf("Hello there.", "How are you?"), emitted)
        assertEquals("I am fine", chunker.flush())
        assertNull(chunker.flush())
    }

    @Test
    fun `does not split on decimals or common abbreviations`() {
        val chunker = SentenceChunker()
        val emitted = mutableListOf<String>()

        emitted += chunker.append("Dr. Smith measured 3.14 seconds today. ")
        assertEquals(listOf("Dr. Smith measured 3.14 seconds today."), emitted)
    }

    @Test
    fun `waits for lookahead char after period before splitting`() {
        val chunker = SentenceChunker()
        assertEquals(emptyList<String>(), chunker.append("Value is 3."))
        assertEquals(emptyList<String>(), chunker.append("14"))
        assertEquals(listOf("Value is 3.14."), chunker.append(". Next"))
    }
}
