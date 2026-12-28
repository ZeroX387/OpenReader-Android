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

    @Test
    fun identifiesMissingWordStream() {
        val file = File.createTempFile("openreader-container", ".doc")
        try {
            org.apache.poi.poifs.filesystem.POIFSFileSystem().use { fs ->
                file.outputStream().use { fs.writeFilesystem(it) }
            }
            val failure = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                parseLegacyDocFile(file)
            }
            assertTrue(failure.message.orEmpty().contains("WordDocument"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun identifiesZipInsteadOfBinaryDoc() {
        val file = File.createTempFile("openreader-zip", ".doc")
        try {
            java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("word/document.xml"))
                zip.write("<document/>".toByteArray())
            }
            val failure = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                parseLegacyDocFile(file, parserFactory = { org.kxml2.io.KXmlParser() })
            }
            assertTrue(failure.message.orEmpty().contains("ZIP"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun recognizesEncryptedOfficeContainerWithoutListingPrivateEntries() {
        val file = File.createTempFile("openreader-encrypted", ".doc")
        try {
            org.apache.poi.poifs.filesystem.POIFSFileSystem().use { fs ->
                for (name in listOf("EncryptionInfo", "EncryptedPackage", "private-name")) {
                    fs.createDocument(byteArrayOf(1).inputStream(), name)
                }
                file.outputStream().use { fs.writeFilesystem(it) }
            }
            val failure = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                parseLegacyDocFile(file)
            }
            assertTrue(failure.message.orEmpty().contains("Зашифрованные"))
            assertTrue(!failure.message.orEmpty().contains("private-name"))
        } finally {
            file.delete()
        }
    }
}
