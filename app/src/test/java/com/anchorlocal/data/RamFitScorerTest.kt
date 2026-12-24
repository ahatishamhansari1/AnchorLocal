package com.anchorlocal.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RamFitScorerTest {
    @Test
    fun `8GB device with 1_5B model scores OPTIMAL`() {
        val mem = DeviceMemorySnapshot(totalRamMb = 8192L, availableRamMb = 4800L, isLowMemory = false)
        val result = RamFitScorer.score(estimatedRamMb = 1650L, recommendedMinRamMb = 4096L, memory = mem)
        assertEquals(RamFitRating.OPTIMAL, result.rating)
        assertTrue(result.headroomMb > 2000L)
    }

    @Test
    fun `6GB device with 3B model under tight free RAM scores TIGHT`() {
        val mem = DeviceMemorySnapshot(totalRamMb = 6144L, availableRamMb = 3000L, isLowMemory = false)
        val result = RamFitScorer.score(estimatedRamMb = 2900L, recommendedMinRamMb = 6144L, memory = mem)
        assertEquals(RamFitRating.TIGHT, result.rating)
    }

    @Test
    fun `3GB device with 3B model scores UNSUPPORTED`() {
        val mem = DeviceMemorySnapshot(totalRamMb = 3072L, availableRamMb = 1200L, isLowMemory = false)
        val result = RamFitScorer.score(estimatedRamMb = 2900L, recommendedMinRamMb = 6144L, memory = mem)
        assertEquals(RamFitRating.UNSUPPORTED, result.rating)
    }

    @Test
    fun `low memory flag forces UNSUPPORTED even on large total RAM`() {
        val mem = DeviceMemorySnapshot(totalRamMb = 12288L, availableRamMb = 400L, isLowMemory = true)
        val result = RamFitScorer.score(estimatedRamMb = 1650L, recommendedMinRamMb = 4096L, memory = mem)
        assertEquals(RamFitRating.UNSUPPORTED, result.rating)
    }

    @Test
    fun `estimate RAM scales with file size plus KV overhead`() {
        val oneGb = 1024L * 1024L * 1024L
        val est = RamFitScorer.estimateRamMbFromFileSize(oneGb)
        assertTrue("Expected > 1600 MB for 1GB GGUF, got $est", est in 1600L..1800L)
    }
}
