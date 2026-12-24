package com.anchorlocal.llm

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {
    @Test
    fun `assets models json defines 3 valid curated models with SHA-256 and HTTPS URLs`() {
        val candidatePaths = listOf(
            File("src/main/assets/models.json"),
            File("app/src/main/assets/models.json"),
        )
        val file = candidatePaths.firstOrNull { it.exists() }
            ?: error("Could not locate src/main/assets/models.json from ${File(".").absolutePath}")

        val models = ModelCatalogLoader.parse(file.readText())
        assertEquals(3, models.size)
        assertEquals(2, models.count { it.role == ModelRole.CHAT })
        assertEquals(1, models.count { it.role == ModelRole.EMBEDDING })

        val shaRegex = Regex("^[a-f0-9]{64}$")
        models.forEach { spec ->
            assertTrue("Expected HTTPS URL for ${spec.id}", spec.url?.startsWith("https://") == true)
            assertTrue("Expected 64-char lowercase SHA-256 for ${spec.id}", shaRegex.matches(spec.sha256))
            assertTrue("Expected positive sizeBytes for ${spec.id}", spec.sizeBytes > 0L)
            assertTrue("Expected .gguf filename for ${spec.id}", spec.fileName.endsWith(".gguf"))
        }
    }
}
