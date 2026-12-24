package com.anchorlocal.llm

import com.llamatik.library.platform.GenStream
import com.llamatik.library.platform.LlamaBridge

/**
 * Thin adapter over the pre-built `com.llamatik:library-android` AAR (Apache-2.0).
 * All calls are serialized by [ModelManager]; zero custom C++/JNI code lives in AnchorLocal.
 */
class LlamatikEngine : LlamaEngine {
    override fun updateGenerateParams(params: GenerationParams) {
        LlamaBridge.updateGenerateParams(
            temperature = params.temperature,
            maxTokens = params.maxTokens,
            topP = params.topP,
            topK = params.topK,
            repeatPenalty = params.repeatPenalty,
            contextLength = params.contextLength,
            numThreads = params.numThreads,
            useMmap = params.useMmap,
            flashAttention = params.flashAttention,
            batchSize = params.batchSize,
            gpuLayers = params.gpuLayers,
        )
    }

    override fun initGenerateModel(modelPath: String): Boolean =
        LlamaBridge.initGenerateModel(modelPath)

    override fun initEmbedModel(modelPath: String): Boolean =
        LlamaBridge.initEmbedModel(modelPath)

    override fun embed(input: String): FloatArray =
        LlamaBridge.embed(input)

    override fun applyChatTemplate(
        messages: List<Pair<String, String>>,
        addAssistantPrefix: Boolean,
    ): String? = LlamaBridge.applyChatTemplate(messages, addAssistantPrefix)

    override fun generateStream(prompt: String, listener: StreamTokenListener) {
        LlamaBridge.generateStream(
            prompt = prompt,
            callback = object : GenStream {
                override fun onDelta(text: String) = listener.onDelta(text)
                override fun onComplete() = listener.onComplete()
                override fun onError(message: String) = listener.onError(message)
            },
        )
    }

    override fun cancelGenerate() {
        LlamaBridge.nativeCancelGenerate()
    }

    override fun sessionReset(): Boolean =
        LlamaBridge.sessionReset()

    override fun shutdown() {
        LlamaBridge.shutdown()
    }
}
