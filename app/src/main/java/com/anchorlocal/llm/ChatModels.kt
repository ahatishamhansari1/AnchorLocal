package com.anchorlocal.llm

import java.util.UUID

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM,
}

data class GenerationMetrics(
    val ttftMs: Long = 0L,
    val tokensGenerated: Int = 0,
    val tokensPerSecond: Float = 0f,
    val totalDurationMs: Long = 0L,
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val content: String,
    val isStreaming: Boolean = false,
    val isError: Boolean = false,
    val metrics: GenerationMetrics? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)
