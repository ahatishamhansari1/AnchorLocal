package com.anchorlocal.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPromptFormatterTest {
    private val sampleHistory = listOf(
        ChatMessage(role = MessageRole.USER, content = "Hello"),
        ChatMessage(role = MessageRole.ASSISTANT, content = "Hi there"),
        ChatMessage(role = MessageRole.ASSISTANT, content = "boom", isError = true),
        ChatMessage(role = MessageRole.USER, content = "How are you?"),
    )

    @Test
    fun `prefers native GGUF template when provided`() {
        val prompt = ChatPromptFormatter.formatPrompt(
            systemPrompt = "Sys",
            history = sampleHistory,
            family = ChatTemplateFamily.CHATML,
            applyTemplate = { pairs, addPrefix ->
                assertEquals(4, pairs.size) // error bubble filtered out
                assertTrue(addPrefix)
                "NATIVE_TEMPLATE_OUTPUT"
            },
        )
        assertEquals("NATIVE_TEMPLATE_OUTPUT", prompt)
    }

    @Test
    fun `falls back to ChatML for Qwen family`() {
        val prompt = ChatPromptFormatter.formatPrompt(
            systemPrompt = "Sys",
            history = sampleHistory,
            family = ChatTemplateFamily.CHATML,
            applyTemplate = { _, _ -> null },
        )
        assertTrue(prompt.contains("<|im_start|>system\nSys<|im_end|>"))
        assertTrue(prompt.contains("<|im_start|>user\nHow are you?<|im_end|>"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun `falls back to Llama3 template for Llama3 family`() {
        val prompt = ChatPromptFormatter.formatPrompt(
            systemPrompt = "Sys",
            history = sampleHistory,
            family = ChatTemplateFamily.LLAMA3,
            applyTemplate = { _, _ -> null },
        )
        assertTrue(prompt.startsWith("<|begin_of_text|>"))
        assertTrue(prompt.contains("<|start_header_id|>user<|end_header_id|>\n\nHow are you?<|eot_id|>"))
        assertTrue(prompt.endsWith("<|start_header_id|>assistant<|end_header_id|>\n\n"))
    }
}
