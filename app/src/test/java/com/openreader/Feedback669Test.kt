package com.openreader

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.kxml2.io.KXmlParser

class Feedback669Test {
    @Test fun disguisedDocxKeepsTextAndFormattingWithoutRenaming() {
        val file = File.createTempFile("disguised", ".doc")
        try {
            fun write(xml: String) {
                ZipOutputStream(file.outputStream()).use {
                    it.putNextEntry(ZipEntry("word/document.xml"))
                    it.write(xml.toByteArray())
                }
            }
            write("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                <w:body><w:p><w:r><w:rPr><w:i/></w:rPr><w:t>Книга</w:t></w:r></w:p></w:body></w:document>""")
            val original = file.readBytes()
            val doc = parseLegacyDocFile(file, parserFactory = { KXmlParser() })
            assertEquals("Книга", doc.text)
            assertTrue(doc.styles.any { it.italic })
            assertArrayEquals(original, file.readBytes())
            write("<document><body><p><t>fake</t></p></body></document>")
            assertThrows(IllegalArgumentException::class.java) {
                parseLegacyDocFile(file, parserFactory = { KXmlParser() })
            }
        } finally {
            file.delete()
        }
    }

    @Test fun ignoreOnlyInterblockSpacingAndKeepExplicitSpacer() {
        val chapter = parseEpubXhtml("""<html><body><p>One</p>&nbsp;<p>Two&nbsp;words</p><p>&nbsp;</p><p>End</p></body></html>""")
        assertEquals("One\nTwo\u00a0words\n\u00a0\nEnd", normalizeReadingDocument(ReadingDocument(chapter.text)).text)
    }

    @Test fun localCorrectionKeepsWholeParagraphAndTargetsTappedWord() {
        val text = "word word end"
        val (result, spans) = replaceWordAtPositionWithRanges(text, "word", "X", 3,
            listOf(TextRange(0, text.length), TextRange(5, 9)))
        assertEquals("x word end", result)
        assertEquals(listOf(TextRange(0, result.length), TextRange(2, 6)), spans)
        assertEquals(text, replaceWordAtPositionWithRanges(text, "wor", "Y", 0, emptyList()).first)
        assertEquals(5, wordStartAt(text, 7))
    }

    @Test fun contractionPreservesRangeIndices() {
        val (_, spans) = replaceWholeWordWithRanges("abcd", "abcd", "a", listOf(TextRange(0, 1), TextRange(0, 4)))
        assertEquals(listOf(TextRange(0, 0), TextRange(0, 1)), spans)
    }

    @Test fun indexedBlocksMatchScanForEveryChunkIncludingNestedBlocks() {
        val blocks = paragraphBlocks("abc\ndef\nghi\njkl")
        for (items in listOf(blocks, blocks.reversed(), blocks + blocks.first())) {
            val index = ReaderBlockIndex(items)
            for (start in 0..14) {
                val chunk = TextRange(start, start + 4)
                assertEquals(items.filter { it.range.start < chunk.end && it.range.end > chunk.start }, index.overlapping(chunk))
            }
        }
    }
}
