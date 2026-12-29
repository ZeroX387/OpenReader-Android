package com.openreader

import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.kxml2.io.KXmlParser

class ExtraFormatsTest {
    private fun zip(vararg names: String) = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { archive ->
            for (name in names) {
                archive.putNextEntry(ZipEntry(name))
                archive.write("<FictionBook/>".toByteArray())
                archive.closeEntry()
            }
        }
    }.toByteArray().inputStream()

    @Test fun compressedFb2() {
        assertEquals("fbz", extraFormat("Example.FB2.ZIP"))
        assertNull(extraFormat("data.zip"))
        assertEquals("<FictionBook/>", String(zipText(zip("a/book.fb2"), true)))
        assertThrows(IllegalArgumentException::class.java) { zipText(zip("a.fb2", "b.fb2"), true) }
        assertThrows(IllegalStateException::class.java) { zipText(zip("not.txt"), true) }
    }

    @Test fun markup() {
        val md = importMarkup("# Intro\n\nA **bold** word.", "md")
        assertTrue(md.blocks.any { it.type == DocumentBlockType.HEADING })
        assertTrue(md.styles.any { it.bold && md.text.substring(it.range.start, it.range.end) == "bold" })
        val html = importMarkup("<title>News</title><script>bad()</script><p>Hello <i>world</i>", "html")
        assertFalse(html.text.contains("bad"))
        assertTrue(html.text.contains("Hello world"))
        assertEquals("News", html.title)
    }

    @Test fun odtOutline() {
        val doc = importOdt("""<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"><office:body><office:text><text:h text:outline-level="2">Chapter</text:h><text:p>Привет<text:s/>мир!</text:p></office:text></office:body></office:document-content>""".toByteArray(), KXmlParser())
        assertEquals(2, doc.blocks.first().level)
        assertTrue(doc.text.contains("Привет мир!"))
    }
}
