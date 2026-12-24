package com.anchorlocal.llm

import android.content.ComponentCallbacks2
import com.anchorlocal.AppConfig
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface LoadedModelSlot {
    data object None : LoadedModelSlot
    data class Chat(val spec: ModelSpec, val path: String) : LoadedModelSlot
    data class Embedding(val spec: ModelSpec, val path: String) : LoadedModelSlot
}

data class ModelManagerState(
    val loadedSlot: LoadedModelSlot = LoadedModelSlot.None,
    val isTransitioning: Boolean = false,
    val isGenerating: Boolean = false,
    val lastMetrics: GenerationMetrics? = null,
    val lastError: String? = null,
    val unloadedForMemoryPressure: ModelSpec? = null,
    val activeGenerationParams: GenerationParams = defaultParams(),
) {
    val activeChatModel: ModelSpec?
        get() = (loadedSlot as? LoadedModelSlot.Chat)?.spec

    val activeEmbeddingModel: ModelSpec?
        get() = (loadedSlot as? LoadedModelSlot.Embedding)?.spec

    val activeModelName: String
        get() = when (val slot = loadedSlot) {
            LoadedModelSlot.None -> "No model"
            is LoadedModelSlot.Chat -> slot.spec.displayName
            is LoadedModelSlot.Embedding -> "${slot.spec.displayName} (Embed)"
        }

    companion object {
        fun defaultParams(contextLength: Int = AppConfig.DEFAULT_CONTEXT_LENGTH): GenerationParams =
            GenerationParams(
                temperature = AppConfig.DEFAULT_TEMPERATURE,
                maxTokens = AppConfig.DEFAULT_MAX_TOKENS,
                topP = AppConfig.DEFAULT_TOP_P,
                topK = AppConfig.DEFAULT_TOP_K,
                repeatPenalty = AppConfig.DEFAULT_REPEAT_PENALTY,
                contextLength = contextLength,
                numThreads = AppConfig.defaultNumThreads(),
                useMmap = AppConfig.DEFAULT_USE_MMAP,
                flashAttention = AppConfig.DEFAULT_FLASH_ATTENTION,
                batchSize = AppConfig.DEFAULT_BATCH_SIZE,
                gpuLayers = AppConfig.DEFAULT_GPU_LAYERS,
            )
    }
}

sealed interface GenerationResult {
    data class Completed(val text: String, val metrics: GenerationMetrics) : GenerationResult
    data class Cancelled(val partialText: String, val metrics: GenerationMetrics) : GenerationResult
    data class Failed(val message: String) : GenerationResult
}

/**
 * Strict singleton model lifecycle orchestrator.
 *
 * INVARIANT: A Chat LLM and an Embedding model are NEVER loaded in RAM simultaneously.
 * Every load, swap, embed, generate, and trim unload acquires [mutex] and tears down
 * the active native context via [LlamaEngine.shutdown] before loading another model.
 */
class ModelManager(
    private val engine: LlamaEngine,
    private val storage: ModelStorage,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nanoTimeProvider: () -> Long = { System.nanoTime() },
) {
    private val mutex = Mutex()
    private val cancelRequested = AtomicBoolean(false)

    private val _state = MutableStateFlow(ModelManagerState())
    val state: StateFlow<ModelManagerState> = _state.asStateFlow()

    suspend fun loadChatModel(
        spec: ModelSpec,
        params: GenerationParams = ModelManagerState.defaultParams(spec.contextLength),
    ): Result<ModelSpec> = withContext(ioDispatcher) {
        if (spec.role != ModelRole.CHAT) {
            return@withContext Result.failure(IllegalArgumentException("${spec.displayName} is not a chat model."))
        }
        val modelFile = storage.finalFileFor(spec.fileName)
        if (!validateFileExistsAndGguf(modelFile)) {
            val msg = "Model file missing or corrupted: ${spec.fileName}"
            _state.update { it.copy(lastError = msg) }
            return@withContext Result.failure(IllegalStateException(msg))
        }

        mutex.withLock {
            if (_state.value.loadedSlot is LoadedModelSlot.Chat &&
                (_state.value.loadedSlot as LoadedModelSlot.Chat).spec.id == spec.id
            ) {
                return@withLock Result.success(spec)
            }

            _state.update {
                it.copy(isTransitioning = true, lastError = null, unloadedForMemoryPressure = null)
            }

            try {
                // Always unload any resident model (chat OR embedding) before loading the next.
                unloadLocked()

                engine.updateGenerateParams(params)
                val ok = engine.initGenerateModel(modelFile.absolutePath)
                if (!ok) {
                    engine.shutdown()
                    val msg = "Failed to initialize ${spec.displayName} via Llamatik."
                    _state.update {
                        it.copy(loadedSlot = LoadedModelSlot.None, isTransitioning = false, lastError = msg)
                    }
                    return@withLock Result.failure(IllegalStateException(msg))
                }

                _state.update {
                    it.copy(
                        loadedSlot = LoadedModelSlot.Chat(spec, modelFile.absolutePath),
                        isTransitioning = false,
                        lastError = null,
                        activeGenerationParams = params,
                    )
                }
                Result.success(spec)
            } catch (e: CancellationException) {
                _state.update { it.copy(isTransitioning = false) }
                throw e
            } catch (e: Throwable) {
                runCatching { engine.shutdown() }
                val msg = e.message ?: "Unexpected error loading ${spec.displayName}."
                _state.update {
                    it.copy(loadedSlot = LoadedModelSlot.None, isTransitioning = false, lastError = msg)
                }
                Result.failure(e)
            }
        }
    }

    suspend fun loadEmbeddingModel(spec: ModelSpec): Result<ModelSpec> = withContext(ioDispatcher) {
        if (spec.role != ModelRole.EMBEDDING) {
            return@withContext Result.failure(IllegalArgumentException("${spec.displayName} is not an embedding model."))
        }
        val modelFile = storage.finalFileFor(spec.fileName)
        if (!validateFileExistsAndGguf(modelFile)) {
            val msg = "Embedding model file missing or corrupted: ${spec.fileName}"
            _state.update { it.copy(lastError = msg) }
            return@withContext Result.failure(IllegalStateException(msg))
        }

        mutex.withLock {
            if (_state.value.loadedSlot is LoadedModelSlot.Embedding &&
                (_state.value.loadedSlot as LoadedModelSlot.Embedding).spec.id == spec.id
            ) {
                return@withLock Result.success(spec)
            }

            _state.update { it.copy(isTransitioning = true, lastError = null) }
            try {
                // Strictly unload any resident chat LLM before loading the embedding model.
                unloadLocked()

                val ok = engine.initEmbedModel(modelFile.absolutePath)
                if (!ok) {
                    engine.shutdown()
                    val msg = "Failed to initialize embedding model ${spec.displayName}."
                    _state.update {
                        it.copy(loadedSlot = LoadedModelSlot.None, isTransitioning = false, lastError = msg)
                    }
                    return@withLock Result.failure(IllegalStateException(msg))
                }

                _state.update {
                    it.copy(
                        loadedSlot = LoadedModelSlot.Embedding(spec, modelFile.absolutePath),
                        isTransitioning = false,
                        lastError = null,
                    )
                }
                Result.success(spec)
            } catch (e: CancellationException) {
                _state.update { it.copy(isTransitioning = false) }
                throw e
            } catch (e: Throwable) {
                runCatching { engine.shutdown() }
                val msg = e.message ?: "Unexpected error loading embedding model."
                _state.update {
                    it.copy(loadedSlot = LoadedModelSlot.None, isTransitioning = false, lastError = msg)
                }
                Result.failure(e)
            }
        }
    }

    /**
     * Sequential swap helper (used by Phase 3 GraphRAG ingestion):
     * unloads any active Chat LLM -> loads embedding GGUF -> executes [block] ->
     * unloads embedding GGUF -> restores the previously loaded Chat LLM.
     */
    suspend fun <T> withEmbeddingModel(
        embedSpec: ModelSpec,
        block: suspend (embed: (String) -> FloatArray) -> T,
    ): Result<T> = withContext(ioDispatcher) {
        if (embedSpec.role != ModelRole.EMBEDDING) {
            return@withContext Result.failure(IllegalArgumentException("${embedSpec.displayName} is not an embedding model."))
        }
        val embedFile = storage.finalFileFor(embedSpec.fileName)
        if (!validateFileExistsAndGguf(embedFile)) {
            return@withContext Result.failure(IllegalStateException("Embedding file missing or invalid: ${embedSpec.fileName}"))
        }

        mutex.withLock {
            val previousChat = (_state.value.loadedSlot as? LoadedModelSlot.Chat)
            val previousParams = _state.value.activeGenerationParams
            _state.update { it.copy(isTransitioning = true, lastError = null) }

            try {
                unloadLocked()
                if (!engine.initEmbedModel(embedFile.absolutePath)) {
                    engine.shutdown()
                    return@withLock Result.failure(IllegalStateException("Failed to load ${embedSpec.displayName}."))
                }
                _state.update {
                    it.copy(loadedSlot = LoadedModelSlot.Embedding(embedSpec, embedFile.absolutePath))
                }

                val value = block { text -> engine.embed(text) }
                Result.success(value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            } finally {
                // Always unload the embedding model before restoring the chat LLM.
                unloadLocked()
                if (previousChat != null && File(previousChat.path).exists()) {
                    runCatching {
                        engine.updateGenerateParams(previousParams)
                        if (engine.initGenerateModel(previousChat.path)) {
                            _state.update {
                                it.copy(
                                    loadedSlot = previousChat,
                                    isTransitioning = false,
                                    activeGenerationParams = previousParams,
                                )
                            }
                        } else {
                            engine.shutdown()
                            _state.update { it.copy(loadedSlot = LoadedModelSlot.None, isTransitioning = false) }
                        }
                    }.onFailure {
                        runCatching { engine.shutdown() }
                        _state.update { it.copy(loadedSlot = LoadedModelSlot.None, isTransitioning = false) }
                    }
                } else {
                    _state.update { it.copy(isTransitioning = false) }
                }
            }
        }
    }

    suspend fun generateChatStream(
        history: List<ChatMessage>,
        systemPrompt: String = AppConfig.DEFAULT_SYSTEM_PROMPT,
        onToken: (partialText: String, liveMetrics: GenerationMetrics) -> Unit,
    ): GenerationResult = withContext(ioDispatcher) {
        cancelRequested.set(false)

        mutex.withLock {
            val chatSlot = _state.value.loadedSlot as? LoadedModelSlot.Chat
                ?: return@withLock GenerationResult.Failed("No chat model loaded. Open Models to load one.")

            _state.update { it.copy(isGenerating = true, lastError = null) }

            val startNs = nanoTimeProvider()
            var firstTokenNs: Long? = null
            var tokenCount = 0
            val accumulated = StringBuilder()
            var errorMessage: String? = null

            try {
                // Start each formatted multi-turn prompt from a clean KV cache so history stays deterministic.
                runCatching { engine.sessionReset() }

                val prompt = ChatPromptFormatter.formatPrompt(
                    systemPrompt = systemPrompt,
                    history = history,
                    family = chatSlot.spec.chatFamily,
                    applyTemplate = { messages, addPrefix ->
                        engine.applyChatTemplate(messages, addPrefix)
                    },
                )

                engine.generateStream(
                    prompt = prompt,
                    listener = object : StreamTokenListener {
                        override fun onDelta(text: String) {
                            if (cancelRequested.get() || text.isEmpty()) return
                            val nowNs = nanoTimeProvider()
                            if (firstTokenNs == null) {
                                firstTokenNs = nowNs
                            }
                            tokenCount += 1
                            accumulated.append(text)
                            val liveMetrics = computeMetrics(
                                startNs = startNs,
                                firstTokenNs = firstTokenNs,
                                nowNs = nowNs,
                                tokenCount = tokenCount,
                            )
                            _state.update { it.copy(lastMetrics = liveMetrics) }
                            onToken(accumulated.toString(), liveMetrics)
                        }

                        override fun onComplete() {
                            // Stream completes synchronously inside Llamatik's blocking JNI call.
                        }

                        override fun onError(message: String) {
                            if (!cancelRequested.get()) {
                                errorMessage = message
                            }
                        }
                    },
                )

                val endNs = nanoTimeProvider()
                val finalMetrics = computeMetrics(
                    startNs = startNs,
                    firstTokenNs = firstTokenNs,
                    nowNs = endNs,
                    tokenCount = tokenCount,
                )
                _state.update {
                    it.copy(
                        isGenerating = false,
                        lastMetrics = if (tokenCount > 0) finalMetrics else it.lastMetrics,
                        lastError = errorMessage,
                    )
                }

                when {
                    cancelRequested.get() -> GenerationResult.Cancelled(accumulated.toString(), finalMetrics)
                    errorMessage != null -> GenerationResult.Failed(errorMessage!!)
                    else -> GenerationResult.Completed(accumulated.toString(), finalMetrics)
                }
            } catch (e: CancellationException) {
                runCatching { engine.cancelGenerate() }
                val endNs = nanoTimeProvider()
                val metrics = computeMetrics(startNs, firstTokenNs, endNs, tokenCount)
                _state.update { it.copy(isGenerating = false) }
                GenerationResult.Cancelled(accumulated.toString(), metrics)
            } catch (e: Throwable) {
                val msg = e.message ?: "Inference failed."
                _state.update { it.copy(isGenerating = false, lastError = msg) }
                GenerationResult.Failed(msg)
            }
        }
    }

    fun requestCancelGeneration() {
        cancelRequested.set(true)
        runCatching { engine.cancelGenerate() }
    }

    suspend fun unloadAll(dueToMemoryPressure: Boolean = false) = withContext(ioDispatcher) {
        if (_state.value.isGenerating) {
            requestCancelGeneration()
        }
        mutex.withLock {
            val previousChat = (_state.value.loadedSlot as? LoadedModelSlot.Chat)?.spec
            unloadLocked()
            if (dueToMemoryPressure && previousChat != null) {
                _state.update { it.copy(unloadedForMemoryPressure = previousChat) }
            }
        }
    }

    /**
     * Triggered from [android.app.Application.onTrimMemory].
     * Releases native model RSS cleanly under OS memory pressure (e.g., Camera + Chrome + YouTube).
     */
    suspend fun onTrimMemory(level: Int) {
        if (!shouldUnloadForTrimLevel(level)) return
        unloadAll(dueToMemoryPressure = true)
    }

    fun clearError() {
        _state.update { it.copy(lastError = null) }
    }

    private fun unloadLocked() {
        if (_state.value.loadedSlot != LoadedModelSlot.None) {
            runCatching { engine.shutdown() }
            _state.update { it.copy(loadedSlot = LoadedModelSlot.None, isGenerating = false) }
        }
    }

    private fun validateFileExistsAndGguf(file: File): Boolean =
        file.exists() && file.length() >= 4L && ModelStorage.hasGgufMagicHeader(file)

    companion object {
        internal fun computeMetrics(
            startNs: Long,
            firstTokenNs: Long?,
            nowNs: Long,
            tokenCount: Int,
        ): GenerationMetrics {
            val totalMs = ((nowNs - startNs).coerceAtLeast(0L)) / 1_000_000L
            val ttftMs = if (firstTokenNs != null) {
                ((firstTokenNs - startNs).coerceAtLeast(0L)) / 1_000_000L
            } else {
                0L
            }
            val tokPerSec = if (tokenCount > 0 && firstTokenNs != null) {
                val decodeNs = (nowNs - firstTokenNs).coerceAtLeast(1_000_000L)
                (tokenCount / (decodeNs / 1_000_000_000.0)).toFloat()
            } else {
                0f
            }
            return GenerationMetrics(
                ttftMs = ttftMs,
                tokensGenerated = tokenCount,
                tokensPerSecond = tokPerSec,
                totalDurationMs = totalMs,
            )
        }

        @Suppress("DEPRECATION")
        fun shouldUnloadForTrimLevel(level: Int): Boolean =
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

        @Volatile
        private var instance: ModelManager? = null

        fun getInstance(engine: LlamaEngine, storage: ModelStorage): ModelManager =
            instance ?: synchronized(this) {
                instance ?: ModelManager(engine = engine, storage = storage).also { instance = it }
            }
    }
}
