package com.anchorlocal

/**
 * Production runtime defaults for AnchorLocal.
 *
 * Development-phase benchmarks (Phase 5) sweep threads, context size, quantization,
 * and Top-K retrieval counts via automated tests/ADB scripts and lock winning defaults here.
 */
object AppConfig {
    /** Default context window in tokens (kept bounded to protect TTFT & RSS on 6–8 GB devices). */
    const val DEFAULT_CONTEXT_LENGTH = 2048

    /** Default maximum output tokens per generation turn. */
    const val DEFAULT_MAX_TOKENS = 512

    /** Default sampling parameters. */
    const val DEFAULT_TEMPERATURE = 0.7f
    const val DEFAULT_TOP_P = 0.9f
    const val DEFAULT_TOP_K = 40
    const val DEFAULT_REPEAT_PENALTY = 1.1f

    /** Performance-oriented llama.cpp defaults. */
    const val DEFAULT_USE_MMAP = true
    const val DEFAULT_FLASH_ATTENTION = false
    const val DEFAULT_BATCH_SIZE = 256
    const val DEFAULT_GPU_LAYERS = 0

    /** Top-K RAG chunk cap (locked further in Phase 5; used in Phase 3). */
    const val DEFAULT_TOP_K_CHUNKS = 3

    /** Minimum OS + UI RAM headroom reserved when evaluating model RAM fit. */
    const val RAM_SAFETY_RESERVE_MB = 1200L

    /** Tight-headroom warning margin above [RAM_SAFETY_RESERVE_MB]. */
    const val RAM_TIGHT_MARGIN_MB = 700L

    /** Default Strict Offline Mode state on first launch (false so users can fetch a starter model). */
    const val STRICT_OFFLINE_DEFAULT = false

    /** Directory under `context.filesDir` storing verified GGUF models and `.part` downloads. */
    const val MODELS_DIR_NAME = "models"

    /** Polling interval for the Live Status Bar RAM readout. */
    const val RAM_POLL_INTERVAL_MS = 3000L

    /** Default system instruction for text chat mode. */
    const val DEFAULT_SYSTEM_PROMPT =
        "You are AnchorLocal, a concise, accurate, privacy-first AI assistant running 100% offline on this device. " +
            "If you are unsure about a fact, say so clearly."

    /** Safe thread count bounded to typical mobile performance cores (2..6). */
    fun defaultNumThreads(availableProcessors: Int = Runtime.getRuntime().availableProcessors()): Int =
        availableProcessors.coerceIn(2, 6)
}
