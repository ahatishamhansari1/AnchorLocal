package com.anchorlocal.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelStorageTest {
    @Test
    fun `sanitizeFileName blocks path traversal and enforces gguf suffix`() {
        assertEquals("evil.gguf", ModelStorage.sanitizeFileName("../../evil.gguf"))
        assertEquals("my_model.gguf", ModelStorage.sanitizeFileName("dir/my model"))
        assertEquals("qwen.gguf", ModelStorage.sanitizeFileName("qwen.GGUF"))
    }

    @Test
    fun `isGgufMagic validates exact GGUF signature`() {
        assertTrue(ModelStorage.isGgufMagic(byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x03)))
        assertFalse(ModelStorage.isGgufMagic(byteArrayOf(0x47, 0x47, 0x55)))
        assertFalse(ModelStorage.isGgufMagic("NOPE".toByteArray()))
    }

    @Test
    fun `inferQuantization detects common GGUF quant labels`() {
        assertEquals("Q4_K_M", ModelStorage.inferQuantization("Qwen2.5-1.5B-Instruct-Q4_K_M.gguf"))
        assertEquals("Q8_0", ModelStorage.inferQuantization("nomic-embed-text-v1.5.Q8_0.gguf"))
        assertEquals("GGUF", ModelStorage.inferQuantization("custom.gguf"))
    }
}
