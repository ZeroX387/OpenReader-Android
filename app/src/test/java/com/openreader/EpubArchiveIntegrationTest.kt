package com.openreader

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class EpubArchiveIntegrationTest {
    @Test
    fun readsPackageManifestSpineAndChapterFromRealEpubZipContainer() {
        val file = File.createTempFile("openreader-epub-integration", ".epub")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(path: String, value: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(value.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                entry("mimetype", "application/epub+zip")
                entry(
                    "META-INF/container.xml",
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0">
                      <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                    </container>""".trimIndent()
                )
                entry(
                    "OEBPS/content.opf",
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Integration title</dc:title><dc:creator>Integration author</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="chapter" href="Text/chapter.xhtml" media-type="application/xhtml+xml"/>
                        <item id="navigation" properties="nav" href="Text/navigation.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine>
                        <itemref idref="navigation" linear="no"/>
                        <itemref idref="chapter"/>
                      </spine>
                    </package>""".trimIndent()
                )
                entry(
                    "OEBPS/Text/navigation.xhtml",
                    """<html xmlns="http://www.w3.org/1999/xhtml"><body><nav role="doc-toc"><a href="chapter.xhtml">Field notes</a></nav><h1>Navigation only</h1></body></html>"""
                )
                entry(
                    "OEBPS/Text/chapter.xhtml",
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml"><body>
                      <h1>Integration chapter</h1><p>Hello <strong>binary archive</strong>.</p>
                      <ol><li>First</li></ol><blockquote>Quote</blockquote>
                      <p>Field notes</p><p><a href="#note">Note</a></p><p id="note">${"more text ".repeat(76000)}</p>
                    </body></html>""".trimIndent()
                )
            }

            val document = parseEpubArchive(file, "test://openreader/fixture.epub")
            assertEquals("Integration title", document.title)
            assertEquals("Integration author", document.author)
            assertTrue(analyzeBook(document.text, document.blocks).chapters.any { it.title == "Field notes" })
            assertTrue(document.text.contains("Integration chapter"))
            assertTrue(!document.text.contains("Navigation only"))
            assertTrue(document.text.contains("Hello"))
            assertTrue(document.text.contains("binary archive"))
            assertTrue(document.blocks.any { it.type == DocumentBlockType.HEADING })
            assertTrue(document.styles.any { it.bold })
            assertTrue(document.blocks.any { it.type == DocumentBlockType.LIST_ITEM })
            assertTrue(document.blocks.any { it.type == DocumentBlockType.BLOCK_QUOTE })
            assertTrue(document.styles.any { it.link == "#note" })
        } finally {
            file.delete()
        }
    }
    @Test
    fun rejectsNonZipInputInsteadOfTreatingItAsAnEmptyEpub() {
        val file = File.createTempFile("openreader-invalid-epub", ".epub")
        try {
            file.writeText("not a ZIP archive")
            try {
                parseEpubArchive(file, "test://openreader/invalid.epub")
                fail("Malformed EPUB container must be rejected")
            } catch (_: java.util.zip.ZipException) {
                // Expected: invalid container is not silently converted into an empty book.
            }
        } finally {
            file.delete()
        }
    }

}
