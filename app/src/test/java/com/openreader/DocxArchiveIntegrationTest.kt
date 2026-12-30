package com.openreader

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.kxml2.io.KXmlParser
import org.junit.Test

class DocxArchiveIntegrationTest {
    private fun fragmentedArchive(paddingChunks: Int): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            fun write(value: String) = zip.write(value.toByteArray())
            write("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            val padding = ("<!--" + "x".repeat(8192) + "-->").toByteArray()
            fun para(s: String) = write("<w:p><w:r><w:t>$s</w:t></w:r></w:p>")
            para("Chapter 7")
            para("First")
            repeat(paddingChunks) { zip.write(padding) }
            para("ABC Chapter 8")
            write("<w:p><w:r><w:rPr><w:i/></w:rPr><w:t>Middle</w:t></w:r></w:p>")
            para("Chapter 9")
            para("Last")
            write("</w:body></w:document>")
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    @Test fun largeWordPartUnderBothExtensions() {
        val data = fragmentedArchive(3450)
        val file = java.io.File.createTempFile("fixture", ".doc")
        try {
            file.writeBytes(data)
            val doc = parseLegacyDocFile(file, parserFactory = { KXmlParser() })
            val docx = parseDocxArchive(data.inputStream(), "test", { KXmlParser() })
            org.junit.Assert.assertEquals(docx, doc)
            org.junit.Assert.assertEquals("Chapter 7\nFirst\nABC Chapter 8\nMiddle\nChapter 9\nLast",doc.text)
            assertTrue(doc.styles.any { it.italic && doc.text.substring(it.range.start,it.range.end) == "Middle" })
            org.junit.Assert.assertEquals(listOf(0,doc.text.indexOf("ABC"),doc.text.indexOf("Chapter 9")),
                analyzeBook(doc.text,doc.blocks).chapters.map { it.offset })
        } finally { file.delete() }
    }

    @Test fun expandedLimitStillAppliesToUnknownSizes() {
        org.junit.Assert.assertThrows(WordSizeLimit::class.java) {
            parseDocxArchive(fragmentedArchive(4300).inputStream(),"test",{ KXmlParser() })
        }
    }

    @Test fun ignoreUnconfirmedTaggedNumbers() {
        val sample = "Chapter 7\nFirst.\nABC Chapter 12\nMore.\nChapter 9\nEnd."
        org.junit.Assert.assertEquals(2,analyzeBook(sample,emptyList()).chapters.size)
    }

    @Test
    fun importsDocumentXmlRelationshipsAndEmbeddedImageFromDocxZip() {
        val bytes = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                fun entry(path: String, value: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(value.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                entry(
                    "word/document.xml",
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                                xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <w:body>
                        <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                          <w:r><w:rPr><w:b/><w:i/></w:rPr><w:t>DOCX archive heading</w:t></w:r>
                        </w:p>
                        <w:p><w:r><w:t>Visible text </w:t></w:r>
                          <w:del><w:r><w:delText>deleted revision</w:delText></w:r></w:del>
                          <w:r><w:t> remains</w:t></w:r>
                        </w:p>
                        <w:p><w:r><w:drawing><a:blip r:embed="rId1"/></w:drawing></w:r></w:p>
                      </w:body>
                    </w:document>""".trimIndent()
                )
                entry(
                    "word/_rels/document.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/pic.png"/>
                    </Relationships>""".trimIndent()
                )
                zip.putNextEntry(ZipEntry("word/media/pic.png"))
                zip.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
                zip.closeEntry()
            }
        }.toByteArray()

        var storedImageBytes = 0
        val document = parseDocxArchive(
            ByteArrayInputStream(bytes),
            "test://openreader/fixture.docx",
            parserFactory = { KXmlParser() }
        ) { sourceUri, id, mediaType, payload ->
            assertTrue(sourceUri.endsWith("fixture.docx"))
            assertTrue(id == "docx:rId1")
            assertTrue(mediaType == "image/png")
            storedImageBytes = payload.size
            DocumentResource(id, mediaType, "fixture-cache-key")
        }

        assertTrue(document.text.contains("DOCX archive heading"))
        assertTrue(document.text.contains("Visible text"))
        assertTrue(document.text.contains("remains"))
        assertFalse(document.text.contains("deleted revision"))
        assertTrue(document.blocks.any { it.type == DocumentBlockType.HEADING })
        assertTrue(document.blocks.any { it.type == DocumentBlockType.IMAGE })
        assertTrue(document.resources.any { it.id == "docx:rId1" })
        assertTrue(storedImageBytes == 8)
    }
    @Test
    fun rejectsDocxZipWithoutMainDocumentPart() {
        val bytes = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("word/styles.xml"))
                zip.write("<w:styles/>".toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }.toByteArray()
        try {
            parseDocxArchive(
                ByteArrayInputStream(bytes),
                "test://openreader/missing-document.docx",
                parserFactory = { KXmlParser() }
            )
            fail("DOCX without word/document.xml must be rejected")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("основной текст"))
        }
    }


    @Test
    fun importsUtf16EncodedMainDocumentPart() {
        val xml = """<?xml version="1.0" encoding="UTF-16"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Документ Word</w:t></w:r></w:p></w:body></w:document>"""
        val xmlBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            xml.toByteArray(Charsets.UTF_16LE)
        val bytes = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("word/document.xml"))
                zip.write(xmlBytes)
                zip.closeEntry()
            }
        }.toByteArray()

        val document = parseDocxArchive(
            ByteArrayInputStream(bytes),
            "test://openreader/utf16.docx",
            parserFactory = { KXmlParser() }
        )
        assertTrue(document.text.contains("Документ Word"))
    }
}
