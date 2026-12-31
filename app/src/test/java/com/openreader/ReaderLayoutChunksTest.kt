package com.openreader

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderLayoutChunksTest {
    @Test
    fun combinesIndentAndAlignmentWithoutOverlappingParagraphStyles() {
        val text = "В этой звенящей умиротворяющей тишине.\nСледующий абзац."
        val boundary = text.indexOf('\n') + 1
        val start = 12000
        val styled = styledPage(
            text, pageStart = start, paragraphIndentSp = 12f,
            leftAlignedParagraphs = listOf(TextRange(start, start + boundary))
        )

        assertEquals(text.length, styled.length)
        val paragraphs = styled.paragraphStyles
        assertEquals(listOf(0, boundary), paragraphs.map { it.start })
        assertEquals(listOf(boundary, text.length), paragraphs.map { it.end })
        assertEquals(TextAlign.Start, paragraphs.first().item.textAlign)
        assertEquals(TextAlign.Unspecified, paragraphs.last().item.textAlign)
        assertTrue(paragraphs.all { it.item.textIndent?.firstLine == 12.sp })
    }

    @Test
    fun preservesQuoteIndentWhenLimitingWordSpacing() {
        val text = "В этой звенящей умиротворяющей тишине."
        val range = TextRange(0, text.length)
        val styled = styledPage(
            text, semanticBlocks = listOf(DocumentBlock(DocumentBlockType.BLOCK_QUOTE, range)),
            leftAlignedParagraphs = listOf(range)
        )
        val style = styled.paragraphStyles.single().item
        assertEquals(TextAlign.Start, style.textAlign)
        assertEquals(14.sp, style.textIndent?.restLine)
    }

    @Test
    fun avoidsStretchingShortWrappedLinesButKeepsNormalParagraphs() {
        val text = "В этой звенящей\nумиротворяющей тишине.\nОбычная строка текста."
        val lines = listOf(
            ReaderNaturalLine(0, 16, 145f),
            ReaderNaturalLine(16, 39, 290f),
            ReaderNaturalLine(39, text.length, 100f)
        )
        // A short final line is already left at its natural width by justification.
        val wrapped = "В этой звенящей умиротворяющей тишине.\nОбычная строка текста."
        val result = readerLeftAlignedParagraphs(
            wrapped,
            listOf(ReaderNaturalLine(0, 16, 145f), ReaderNaturalLine(16, 39, 300f)),
            320f
        )
        assertEquals(listOf(TextRange(0, wrapped.indexOf('\n') + 1)), result)
        assertTrue(readerLeftAlignedParagraphs(text, lines, 320f).isEmpty())
    }

    @Test
    fun keepJustificationForOrdinaryProseAcrossImporters() {
        val prose = "A quiet lane near the river runs along the old city wall."
        val lines = listOf(ReaderNaturalLine(0,18,240f),ReaderNaturalLine(18,prose.length,260f))
        assertTrue(readerLeftAlignedParagraphs(prose,lines,320f).isEmpty())
        val verse = "One line\nAnother line"
        assertTrue(readerLeftAlignedParagraphs(verse,listOf(ReaderNaturalLine(0,9,100f)),320f).isEmpty())
    }

    @Test
    fun coversEntireBookWithBoundedChunksAtParagraphs() {
        val text = (1..2000).joinToString("\n") { "Глава и текст $it" }
        val chunks = readerLayoutChunks(text, 128)
        assertEquals(text, chunks.joinToString("") { text.substring(it.start, it.end) })
        assertTrue(chunks.all { it.end - it.start <= 128 })
        assertTrue(chunks.dropLast(1).all { text[it.end - 1] == '\n' })
    }

    @Test
    fun longParagraphDoesNotSplitSurrogatePairs() {
        val text = "😀".repeat(101)
        val chunks = readerLayoutChunks(text, 11)
        assertEquals(text, chunks.joinToString("") { text.substring(it.start, it.end) })
        assertTrue(chunks.all { !Character.isLowSurrogate(text[it.start]) && !Character.isHighSurrogate(text[it.end - 1]) })
        assertTrue(readerLayoutChunks("").isEmpty())
    }
}
