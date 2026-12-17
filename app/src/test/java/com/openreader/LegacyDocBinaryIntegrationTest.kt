package com.openreader

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyDocBinaryIntegrationTest {
    @Test
    fun extractsTextFromRealBinaryDocFixture() {
        val input = javaClass.classLoader!!.getResourceAsStream("fixtures/SampleDoc.doc")
            ?: error("Missing SampleDoc.doc fixture")
        val file = File.createTempFile("openreader-doc-fixture", ".doc")
        try {
            input.use { source ->
                file.outputStream().use { output -> source.copyTo(output) }
            }
            val document = parseLegacyDocFile(file)
            assertTrue(document.text.contains("I am a test document"))
            assertTrue(document.sourceFormat == "doc")
        } finally {
            file.delete()
        }
    }
}
