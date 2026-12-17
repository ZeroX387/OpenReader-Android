package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyDocReaderTest {
    @Test
    fun preservesLegacyDocCharacterRunFormattingDuringNormalization() {
        val raw = "Первая строка\r\n\r\nВторая строка"
        val styles = listOf(
            InlineStyleRange(TextRange(0, 6), bold = true),
            InlineStyleRange(TextRange(17, 23), italic = true, underline = true)
        )

        val document = normalizeLegacyDocReadingDocument(raw, styles)

        assertEquals("Первая строка\nВторая строка", document.text)
        assertTrue(document.styles.any { it.bold && it.range.start == 0 })
        assertTrue(document.styles.any { it.italic && it.underline })
        assertEquals("doc", document.sourceFormat)
    }
}
