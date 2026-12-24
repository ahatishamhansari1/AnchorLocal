package com.anchorlocal.llm

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Sha256VerifierTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `verifies known SHA-256 vector case-insensitively`() {
        val file: File = tempFolder.newFile("abc.bin")
        file.writeText("abc")
        val expected = "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD"

        val result = Sha256Verifier.verifyFile(file, expected)
        assertTrue(result.matches)
        assertEquals(expected.lowercase(), result.actualHex)
    }

    @Test
    fun `rejects corrupted file mismatch`() {
        val file = tempFolder.newFile("bad.bin")
        file.writeText("abd")
        val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

        val result = Sha256Verifier.verifyFile(file, expected)
        assertFalse(result.matches)
    }

    @Test
    fun `shortFingerprint truncates 64-char hash cleanly`() {
        val hash = "1adf0b11065d8ad2e8123ea110d1ec956dab4ab038eab665614adba04b6c3370"
        assertEquals("1adf0b…6c3370", Sha256Verifier.shortFingerprint(hash))
    }
}
