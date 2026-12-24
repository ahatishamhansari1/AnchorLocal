package com.anchorlocal.voice

import com.anchorlocal.AppConfig

/**
 * Prompt constraints for Voice Mode so TTS speaks naturally with minimal latency.
 */
object VoicePrompt {
    const val VOICE_SYSTEM_PROMPT =
        "You are AnchorLocal, a concise, privacy-first offline voice assistant running on this device. " +
            "Reply in 2 to 3 crisp, natural spoken sentences. " +
            "Do not use Markdown tables, code blocks, bullet lists, or emojis. " +
            "If you are unsure about a fact, say so briefly."

    fun systemPromptFor(voiceModeEnabled: Boolean): String =
        if (voiceModeEnabled) VOICE_SYSTEM_PROMPT else AppConfig.DEFAULT_SYSTEM_PROMPT
}
