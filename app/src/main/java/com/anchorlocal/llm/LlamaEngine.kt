package com.anchorlocal.llm

data class GenerationParams(
    val temperature: Float,
    val maxTokens: Int,
    val topP: Float,
    val topK: Int,
    val repeatPenalty: Float,
    val contextLength: Int,
    val numThreads: Int,
    val useMmap: Boolean,
    val flashAttention: Boolean,
    val batchSize: Int,
    val gpuLayers: Int,
)

interface StreamTokenListener {
    fun onDelta(text: String)
    fun onComplete()
    fun onError(message: String)
}

/**
 * Abstraction over the native Llamatik JNI bridge so [ModelManager] can enforce
 * single-resident-model invariants and be thoroughly unit-tested on the JVM.
 */
interface LlamaEngine {
    fun updateGenerateParams(params: GenerationParams)
    fun initGenerateModel(modelPath: String): Boolean
    fun initEmbedModel(modelPath: String): Boolean
    fun embed(input: String): FloatArray
    fun applyChatTemplate(messages: List<Pair<String, String>>, addAssistantPrefix: Boolean): String?
    fun generateStream(prompt: String, listener: StreamTokenListener)
    fun cancelGenerate()
    fun sessionReset(): Boolean
    fun shutdown()
}
