package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyDocReaderTest {
    @org.junit.Test fun distinguishesLoginPageFromHtmlWord() {
        val file = java.io.File.createTempFile("web", ".doc")
        try {
            file.writeText("  <!DOCTYPE html><html><body><form>Sign in</form><script>void 0</script></body></html>")
            org.junit.Assert.assertThrows(WebPageInsteadOfWord::class.java) { parseLegacyDocFile(file) }
            file.writeText("<html><body><p>Example document</p></body></html>")
            org.junit.Assert.assertTrue(parseLegacyDocFile(file).text.contains("Example document"))
        } finally { file.delete() }
    }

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
