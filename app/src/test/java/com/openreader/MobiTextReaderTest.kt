package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobiTextReaderTest {
    @Test
    fun preservesMobiTableCellBoundaries() {
        val html = "<table><tr><td>Левая</td><td>Правая</td></tr></table>"
        val normalized = mobiHtmlWithImageTokens(html)
        assertTrue(normalized.contains("&#9;"))
        assertTrue(normalized.contains("<br/>"))
    }

    @Test
    fun detectsPngFromItsSignature() {
        val pngHeader = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        assertEquals("image/png", detectMobiImageMimeType("kindle:embed:1", pngHeader))
    }

    @Test
    fun prefersDeclaredSupportedMimeType() {
        assertEquals(
            "image/jpeg",
            detectMobiImageMimeType("kindle:embed:1?mime=image/jpeg", byteArrayOf(1, 2, 3))
        )
    }

    @Test
    fun rejectsUnknownImagePayloads() {
        assertNull(detectMobiImageMimeType("kindle:embed:1", byteArrayOf(1, 2, 3)))
    }
    @Test
    fun replacesEmbeddedImageTagsWithSingleStablePlaceholder() {
        val html = "<p>До<img src=\"cover.jpg\"/>после</p>"
        val tokenized = mobiHtmlWithImageTokens(html)
        assertEquals(1, tokenized.count { it == '&' && false } + tokenized.count { it == '\\uFFFC' })
        assertEquals(1, Regex("&#xfffc;", RegexOption.IGNORE_CASE).findAll(tokenized).count())
        assertTrue(tokenized.contains("До"))
        assertTrue(tokenized.contains("после"))
    }

}
