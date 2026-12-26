package com.openreader

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RtfReaderTest {
    @Test
    fun readsRtfDisguisedAsDocWithCyrillicCodePage() {
        val rtf = """{\rtf1\ansi\ansicpg1251{\fonttbl{\f0 Arial;}}\'cf\'f0\'e8\'e2\'e5\'f2\par World}"""
        val file = File.createTempFile("openreader-rtf", ".doc")
        try {
            file.writeText(rtf, Charsets.US_ASCII)
            val document = parseLegacyDocFile(file)
            assertEquals("Привет\nWorld", document.text)
            assertEquals("rtf", document.sourceFormat)
        } finally {
            file.delete()
        }
    }

    @Test
    fun handlesUnicodeFallbackAndNestedStyles() {
        val document = parseRtfDocument(
            """{\rtf1\ansi\uc1\u1055?\u1088? {\b bold {\i both} end}\plain  text}""".toByteArray()
        )
        assertEquals("Пр bold both end text", document.text)
        val both = document.text.indexOf("both")
        assertTrue(document.styles.any { it.bold && it.italic && it.range.start <= both && it.range.end >= both + 4 })
        assertTrue(document.styles.any { it.bold && !it.italic })
    }

    @Test
    fun skipsMetadataAndFieldInstructionsButKeepsVisibleText() {
        val document = parseRtfDocument(
            """{\rtf1\ansi{\info{\title Hidden}}{\*\unknown ignored}Hello {\field{\*\fldinst HYPERLINK ignored}{\fldrslt link}}\tab done}""".toByteArray()
        )
        assertEquals("Hello link\tdone", document.text)
        assertFalse(document.text.contains("Hidden"))
    }

    @Test
    fun handlesEscapedCharactersAndUtf8Bom() {
        val content = """{\rtf1\ansi A \{B\} \\ C}""".toByteArray(Charsets.US_ASCII)
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + content
        assertTrue(isRtfDocument(bytes))
        assertEquals("A {B} \\ C", parseRtfDocument(bytes).text)
    }

    @Test
    fun skipsBinaryPicturePayload() {
        val bytes = """{\rtf1 Before{\pict\bin4 """.toByteArray() +
            byteArrayOf(123, 92, 125, 0) + """}After}""".toByteArray()
        assertEquals("BeforeAfter", parseRtfDocument(bytes).text)
    }

    @Test
    fun leavesBinaryWordFilesForTheDocReader() {
        assertFalse(isRtfDocument(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())))
    }
}
