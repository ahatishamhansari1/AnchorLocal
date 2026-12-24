package com.anchorlocal.llm

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class ModelRole {
    CHAT,
    EMBEDDING,
}

@Serializable
enum class ModelSource {
    CURATED,
    LOCAL_IMPORT,
}

@Serializable
enum class ChatTemplateFamily {
    CHATML,
    LLAMA3,
    GENERIC,
    EMBEDDING,
}

@Serializable
data class ModelSpec(
    val id: String,
    val displayName: String,
    val description: String,
    val role: ModelRole,
    val quantization: String,
    val chatFamily: ChatTemplateFamily = ChatTemplateFamily.GENERIC,
    val fileName: String,
    val url: String? = null,
    val sizeBytes: Long,
    val sha256: String,
    val estimatedRamMb: Long,
    val recommendedMinRamMb: Long,
    val contextLength: Int = 2048,
    val license: String,
    val source: ModelSource = ModelSource.CURATED,
)

@Serializable
data class ModelCatalogFile(
    val schemaVersion: Int,
    val models: List<ModelSpec>,
)

object ModelCatalogLoader {
    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun parse(rawJson: String): List<ModelSpec> =
        json.decodeFromString<ModelCatalogFile>(rawJson).models

    fun loadFromAssets(context: Context, assetPath: String = "models.json"): List<ModelSpec> {
        val raw = context.assets.open(assetPath).bufferedReader().use { it.readText() }
        return parse(raw)
    }
}
