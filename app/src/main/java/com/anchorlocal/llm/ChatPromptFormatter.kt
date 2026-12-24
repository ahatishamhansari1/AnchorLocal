package com.anchorlocal.llm

import com.anchorlocal.AppConfig

/**
 * Formats multi-turn chat history into a single prompt using the loaded GGUF's embedded
 * Jinja chat template when available, with deterministic ChatML / Llama-3 fallbacks.
 */
object ChatPromptFormatter {
    fun formatPrompt(
        systemPrompt: String = AppConfig.DEFAULT_SYSTEM_PROMPT,
        history: List<ChatMessage>,
        family: ChatTemplateFamily,
        applyTemplate: (List<Pair<String, String>>, Boolean) -> String?,
    ): String {
        val rolePairs = buildList {
            if (systemPrompt.isNotBlank()) {
                add("system" to systemPrompt.trim())
            }
            history.filter { !it.isError && it.role != MessageRole.SYSTEM }.forEach { msg ->
                val role = if (msg.role == MessageRole.USER) "user" else "assistant"
                if (msg.content.isNotBlank()) {
                    add(role to msg.content.trim())
                }
            }
        }

        // Prefer the model's embedded GGUF template via Llamatik.
        val nativePrompt = runCatching { applyTemplate(rolePairs, true) }.getOrNull()
        if (!nativePrompt.isNullOrBlank()) {
            return nativePrompt
        }

        return when (family) {
            ChatTemplateFamily.CHATML -> formatChatMl(rolePairs)
            ChatTemplateFamily.LLAMA3 -> formatLlama3(rolePairs)
            ChatTemplateFamily.GENERIC, ChatTemplateFamily.EMBEDDING -> formatGeneric(rolePairs)
        }
    }

    private fun formatChatMl(messages: List<Pair<String, String>>): String = buildString {
        messages.forEach { (role, content) ->
            append("<|im_start|>").append(role).append('\n')
            append(content).append("<|im_end|>\n")
        }
        append("<|im_start|>assistant\n")
    }

    private fun formatLlama3(messages: List<Pair<String, String>>): String = buildString {
        append("<|begin_of_text|>")
        messages.forEach { (role, content) ->
            append("<|start_header_id|>").append(role).append("<|end_header_id|>\n\n")
            append(content).append("<|eot_id|>")
        }
        append("<|start_header_id|>assistant<|end_header_id|>\n\n")
    }

    private fun formatGeneric(messages: List<Pair<String, String>>): String = buildString {
        messages.forEach { (role, content) ->
            append(role.replaceFirstChar { it.uppercase() }).append(": ")
            append(content).append("\n\n")
        }
        append("Assistant: ")
    }
}
