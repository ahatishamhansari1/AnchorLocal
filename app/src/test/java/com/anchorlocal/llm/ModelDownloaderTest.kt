package com.anchorlocal.llm

import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelDownloaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var storage: ModelStorage

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        storage = ModelStorage(tempFolder.newFolder("models"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun fakeGgufBytes(payload: String = "model-weights-data"): ByteArray =
        byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x03, 0x00, 0x00, 0x00) + payload.toByteArray()

    private fun sha256Of(bytes: ByteArray): String =
        Sha256Verifier.digestStream(ByteArrayInputStream(bytes))

    private fun specFor(bytes: ByteArray, sha256: String = sha256Of(bytes), url: String? = null): ModelSpec =
        ModelSpec(
            id = "test-model",
            displayName = "Test Model",
            description = "Unit test fixture",
            role = ModelRole.CHAT,
            quantization = "Q4_K_M",
            chatFamily = ChatTemplateFamily.CHATML,
            fileName = "test-model.gguf",
            url = url ?: server.url("/test-model.gguf").toString(),
            sizeBytes = bytes.size.toLong(),
            sha256 = sha256,
            estimatedRamMb = 512L,
            recommendedMinRamMb = 2048L,
            license = "Apache-2.0",
        )

    @Test
    fun `downloads GGUF, verifies SHA-256, and commits atomically`() = runTest {
        val bytes = fakeGgufBytes("hello-anchorlocal")
        val policy = StrictOfflinePolicy(initialEnabled = false)
        val downloader = ModelDownloader(
            storage = storage,
            okHttpClient = ModelDownloader.createOkHttpClient(policy),
            offlinePolicy = policy,
            allowLoopbackHttpForTests = true,
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(bytes)))

        val result = downloader.download(specFor(bytes))
        assertTrue("Expected Completed, got $result", result is DownloadState.Completed)
        val finalFile = storage.finalFileFor("test-model.gguf")
        assertTrue(finalFile.exists())
        assertFalse(storage.partFileFor("test-model.gguf").exists())
        assertEquals(sha256Of(bytes), Sha256Verifier.computeSha256(finalFile))
    }

    @Test
    fun `resumes partial download using HTTP Range 206`() = runTest {
        val bytes = fakeGgufBytes("resumable-payload-0123456789")
        val split = 10
        storage.partFileFor("test-model.gguf").writeBytes(bytes.copyOfRange(0, split))

        val policy = StrictOfflinePolicy(initialEnabled = false)
        val downloader = ModelDownloader(
            storage = storage,
            okHttpClient = ModelDownloader.createOkHttpClient(policy),
            offlinePolicy = policy,
            allowLoopbackHttpForTests = true,
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes $split-${bytes.lastIndex}/${bytes.size}")
                .setBody(Buffer().write(bytes.copyOfRange(split, bytes.size))),
        )

        val result = downloader.download(specFor(bytes))
        assertTrue("Expected Completed, got $result", result is DownloadState.Completed)
        val recorded = server.takeRequest()
        assertEquals("bytes=$split-", recorded.getHeader("Range"))
        assertEquals(bytes.size.toLong(), storage.finalFileFor("test-model.gguf").length())
    }

    @Test
    fun `corrupted SHA-256 hash is rejected and partial file is deleted`() = runTest {
        val bytes = fakeGgufBytes("corrupted-content")
        val wrongHash = "0".repeat(64)
        val policy = StrictOfflinePolicy(initialEnabled = false)
        val downloader = ModelDownloader(
            storage = storage,
            okHttpClient = ModelDownloader.createOkHttpClient(policy),
            offlinePolicy = policy,
            allowLoopbackHttpForTests = true,
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(bytes)))

        val result = downloader.download(specFor(bytes, sha256 = wrongHash))
        assertTrue("Expected Failed, got $result", result is DownloadState.Failed)
        assertTrue((result as DownloadState.Failed).corruptedHash)
        assertFalse(storage.partFileFor("test-model.gguf").exists())
        assertFalse(storage.finalFileFor("test-model.gguf").exists())
    }

    @Test
    fun `non-GGUF file is rejected even when SHA-256 matches`() = runTest {
        val bytes = "NOT_A_GGUF_BINARY_PAYLOAD".toByteArray()
        val policy = StrictOfflinePolicy(initialEnabled = false)
        val downloader = ModelDownloader(
            storage = storage,
            okHttpClient = ModelDownloader.createOkHttpClient(policy),
            offlinePolicy = policy,
            allowLoopbackHttpForTests = true,
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(bytes)))

        val result = downloader.download(specFor(bytes))
        assertTrue(result is DownloadState.Failed)
        assertFalse(storage.finalFileFor("test-model.gguf").exists())
    }

    @Test
    fun `strict offline mode blocks download and OkHttp interceptor blocks direct requests`() = runTest {
        val bytes = fakeGgufBytes("blocked")
        val policy = StrictOfflinePolicy(initialEnabled = true)
        val client: OkHttpClient = ModelDownloader.createOkHttpClient(policy)
        val downloader = ModelDownloader(
            storage = storage,
            okHttpClient = client,
            offlinePolicy = policy,
            allowLoopbackHttpForTests = true,
        )

        val result = downloader.download(specFor(bytes))
        assertTrue(result is DownloadState.Failed)
        assertTrue((result as DownloadState.Failed).blockedOffline)
        assertEquals(0, server.requestCount)

        // Verify interceptor defense-in-depth directly on OkHttpClient
        var threwOffline = false
        try {
            client.newCall(Request.Builder().url(server.url("/probe")).build()).execute().close()
        } catch (_: StrictOfflineException) {
            threwOffline = true
        }
        assertTrue(threwOffline)
        assertEquals(1, policy.blockedRequestCount.value)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `non-HTTPS URL is rejected in production mode`() = runTest {
        val bytes = fakeGgufBytes("plain-http")
        val policy = StrictOfflinePolicy(initialEnabled = false)
        val downloader = ModelDownloader(
            storage = storage,
            okHttpClient = ModelDownloader.createOkHttpClient(policy),
            offlinePolicy = policy,
            allowLoopbackHttpForTests = false,
        )
        val result = downloader.download(specFor(bytes, url = "http://example.com/model.gguf"))
        assertTrue(result is DownloadState.Failed)
        assertFalse(File(storage.modelsDir, "test-model.gguf").exists())
    }
}
