package com.anchorlocal.llm

import android.content.ComponentCallbacks2
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelManagerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeLlamaEngine(
        var initChatOk: Boolean = true,
        var initEmbedOk: Boolean = true,
        var tokensToEmit: List<String> = listOf("Hello", " world", "!"),
        var onEachToken: () -> Unit = {},
    ) : LlamaEngine {
        val events = mutableListOf<String>()
        var activeChat = false
        var activeEmbed = false
        var maxConcurrentModels = 0

        private fun trackConcurrency() {
            val count = (if (activeChat) 1 else 0) + (if (activeEmbed) 1 else 0)
            if (count > maxConcurrentModels) maxConcurrentModels = count
        }

        override fun updateGenerateParams(params: GenerationParams) {
            events += "params(ctx=${params.contextLength},threads=${params.numThreads})"
        }

        override fun initGenerateModel(modelPath: String): Boolean {
            events += "initChat:${File(modelPath).name}"
            if (initChatOk) {
                activeChat = true
                trackConcurrency()
            }
            return initChatOk
        }

        override fun initEmbedModel(modelPath: String): Boolean {
            events += "initEmbed:${File(modelPath).name}"
            if (initEmbedOk) {
                activeEmbed = true
                trackConcurrency()
            }
            return initEmbedOk
        }

        override fun embed(input: String): FloatArray {
            check(activeEmbed && !activeChat) { "Embed called without exclusive embed model!" }
            events += "embed"
            return floatArrayOf(0.5f, 0.5f)
        }

        override fun applyChatTemplate(
            messages: List<Pair<String, String>>,
            addAssistantPrefix: Boolean,
        ): String? = null

        override fun generateStream(prompt: String, listener: StreamTokenListener) {
            check(activeChat && !activeEmbed) { "Generate called without exclusive chat model!" }
            events += "generate"
            tokensToEmit.forEach { tok ->
                onEachToken()
                listener.onDelta(tok)
            }
            listener.onComplete()
        }

        override fun cancelGenerate() {
            events += "cancel"
        }

        override fun sessionReset(): Boolean {
            events += "reset"
            return true
        }

        override fun shutdown() {
            events += "shutdown"
            activeChat = false
            activeEmbed = false
        }
    }

    private fun createGguf(storage: ModelStorage, name: String): File =
        File(storage.modelsDir, name).apply {
            writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x03, 0x00, 0x00, 0x00))
        }

    private fun chatSpec(fileName: String = "chat.gguf") = ModelSpec(
        id = "chat-1",
        displayName = "Qwen2.5-1.5B",
        description = "chat",
        role = ModelRole.CHAT,
        quantization = "Q4_K_M",
        chatFamily = ChatTemplateFamily.CHATML,
        fileName = fileName,
        sizeBytes = 8L,
        sha256 = "0".repeat(64),
        estimatedRamMb = 1650L,
        recommendedMinRamMb = 4096L,
        license = "Apache-2.0",
    )

    private fun embedSpec(fileName: String = "embed.gguf") = ModelSpec(
        id = "embed-1",
        displayName = "Nomic Embed",
        description = "embed",
        role = ModelRole.EMBEDDING,
        quantization = "Q4_K_M",
        chatFamily = ChatTemplateFamily.EMBEDDING,
        fileName = fileName,
        sizeBytes = 8L,
        sha256 = "1".repeat(64),
        estimatedRamMb = 320L,
        recommendedMinRamMb = 3072L,
        license = "Apache-2.0",
    )

    @Test
    fun `chat and embedding models are never loaded simultaneously`() = runTest {
        val storage = ModelStorage(tempFolder.newFolder("models"))
        createGguf(storage, "chat.gguf")
        createGguf(storage, "embed.gguf")
        val engine = FakeLlamaEngine()
        val manager = ModelManager(engine, storage, StandardTestDispatcher(testScheduler))

        assertTrue(manager.loadChatModel(chatSpec()).isSuccess)
        assertTrue(manager.loadEmbeddingModel(embedSpec()).isSuccess)

        assertEquals(1, engine.maxConcurrentModels)
        val shutdownIdx = engine.events.indexOf("shutdown")
        val initEmbedIdx = engine.events.indexOf("initEmbed:embed.gguf")
        assertTrue("shutdown must precede initEmbed: ${engine.events}", shutdownIdx in 0 until initEmbedIdx)
        assertTrue(manager.state.value.loadedSlot is LoadedModelSlot.Embedding)
    }

    @Test
    fun `withEmbeddingModel swaps out chat, embeds, unloads embed, and restores chat`() = runTest {
        val storage = ModelStorage(tempFolder.newFolder("models"))
        createGguf(storage, "chat.gguf")
        createGguf(storage, "embed.gguf")
        val engine = FakeLlamaEngine()
        val manager = ModelManager(engine, storage, StandardTestDispatcher(testScheduler))

        manager.loadChatModel(chatSpec())
        val embedResult = manager.withEmbeddingModel(embedSpec()) { embed ->
            embed("hello graph rag")
        }

        assertTrue(embedResult.isSuccess)
        assertEquals(2, embedResult.getOrThrow().size)
        assertEquals(1, engine.maxConcurrentModels)
        assertTrue(manager.state.value.loadedSlot is LoadedModelSlot.Chat)
        assertEquals(
            listOf(
                "params(ctx=2048,threads=${com.anchorlocal.AppConfig.defaultNumThreads()})",
                "initChat:chat.gguf",
                "shutdown",
                "initEmbed:embed.gguf",
                "embed",
                "shutdown",
                "params(ctx=2048,threads=${com.anchorlocal.AppConfig.defaultNumThreads()})",
                "initChat:chat.gguf",
            ),
            engine.events,
        )
    }

    @Test
    fun `streaming chat computes TTFT and tok per second accurately`() = runTest {
        val storage = ModelStorage(tempFolder.newFolder("models"))
        createGguf(storage, "chat.gguf")
        var fakeClockNs = 0L
        val engine = FakeLlamaEngine(
            tokensToEmit = listOf("Anchor", "Local", " works"),
            onEachToken = {
                fakeClockNs += if (fakeClockNs == 0L) 200_000_000L else 50_000_000L
            },
        )
        val manager = ModelManager(
            engine = engine,
            storage = storage,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            nanoTimeProvider = { fakeClockNs },
        )

        manager.loadChatModel(chatSpec())
        val partials = mutableListOf<String>()
        val result = manager.generateChatStream(
            history = listOf(ChatMessage(role = MessageRole.USER, content = "Hi")),
            onToken = { text, _ -> partials += text },
        )

        assertTrue(result is GenerationResult.Completed)
        val completed = result as GenerationResult.Completed
        assertEquals("AnchorLocal works", completed.text)
        assertEquals(listOf("Anchor", "AnchorLocal", "AnchorLocal works"), partials)
        assertEquals(200L, completed.metrics.ttftMs)
        assertEquals(3, completed.metrics.tokensGenerated)
        assertTrue("Expected positive tok/s, got ${completed.metrics.tokensPerSecond}", completed.metrics.tokensPerSecond > 0f)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `onTrimMemory releases model on background and critical pressure only`() = runTest {
        val storage = ModelStorage(tempFolder.newFolder("models"))
        createGguf(storage, "chat.gguf")
        val engine = FakeLlamaEngine()
        val manager = ModelManager(engine, storage, StandardTestDispatcher(testScheduler))

        manager.loadChatModel(chatSpec())

        // Mild UI hidden should keep model warm
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertTrue(manager.state.value.loadedSlot is LoadedModelSlot.Chat)
        assertNull(manager.state.value.unloadedForMemoryPressure)

        // Background trim must unload and remember chat spec for one-tap reload
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertEquals(LoadedModelSlot.None, manager.state.value.loadedSlot)
        assertNotNull(manager.state.value.unloadedForMemoryPressure)
        assertEquals("chat-1", manager.state.value.unloadedForMemoryPressure?.id)
    }

    @Test
    fun `failed chat init leaves slot None and shuts down cleanly`() = runTest {
        val storage = ModelStorage(tempFolder.newFolder("models"))
        createGguf(storage, "chat.gguf")
        val engine = FakeLlamaEngine(initChatOk = false)
        val manager = ModelManager(engine, storage, StandardTestDispatcher(testScheduler))

        val res = manager.loadChatModel(chatSpec())
        assertTrue(res.isFailure)
        assertEquals(LoadedModelSlot.None, manager.state.value.loadedSlot)
        assertTrue(engine.events.contains("shutdown"))
    }
}
