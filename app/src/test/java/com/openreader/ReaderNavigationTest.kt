package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderNavigationTest {
    @Test
    fun usesSemanticHeadingsInDocumentOrder() {
        val text = "Intro\nFirst\nSecond"
        val blocks = listOf(
            DocumentBlock(DocumentBlockType.HEADING, TextRange(12, 18), level = 2),
            DocumentBlock(DocumentBlockType.HEADING, TextRange(6, 11), level = 1),
            DocumentBlock(DocumentBlockType.HEADING, TextRange(6, 11), level = 1)
        )
        assertEquals(
            listOf(ReaderChapter("First", 6, 1), ReaderChapter("Second", 12, 2)),
            readerChapters(text, blocks)
        )
    }

    @Test
    fun detectsPlainTextChaptersWithoutMatchingBodyMentions() {
        val text = "  Глава 1\nТекст о главе.\nChapter 2: Home\nEnd"
        assertEquals(listOf(2, 25), readerChapters(text, emptyList()).map { it.offset })
    }

    @Test
    fun searchKeepsOriginalOffsetsAndLimitsResults() {
        val text = "Ёжик, ёжик. ЁЖИК."
        val results = searchReaderText(text, " ёжик ", 2)
        assertEquals(listOf(TextRange(0, 4), TextRange(6, 10)), results.map { it.range })
        assertTrue(results.first().excerpt.contains("Ёжик"))
        assertTrue(searchReaderText(text, "  ").isEmpty())
    }

    @Test
    fun searchTreatsPunctuationLiterallyAndDoesNotOverlap() {
        assertEquals(listOf(TextRange(0, 2), TextRange(2, 4)),
            searchReaderText("....", "..").map { it.range })
    }
}
