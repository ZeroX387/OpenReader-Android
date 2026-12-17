package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingDocumentTest {
    @Test
    fun plainTextIsSplitIntoParagraphBlocksWithoutChangingOffsets() {
        val text = "Первый абзац\n\nSecond paragraph"
        val blocks = paragraphBlocks(text)

        assertEquals(2, blocks.size)
        assertEquals("Первый абзац", text.substring(blocks[0].range.start, blocks[0].range.end))
        assertEquals("Second paragraph", text.substring(blocks[1].range.start, blocks[1].range.end))
    }

    @Test
    fun legacyItalicRangesBecomeInlineStyles() {
        val document = ReadingDocument(
            text = "обычный курсив",
            italicRanges = listOf(TextRange(8, 14))
        )

        assertEquals(1, document.styles.size)
        assertTrue(document.styles.single().italic)
        assertEquals(TextRange(8, 14), document.styles.single().range)
    }

    @Test
    fun validationClampsRangesAndDropsInvalidMetadata() {
        val document = ReadingDocument(
            text = "abc",
            italicRanges = listOf(TextRange(-4, 2), TextRange(2, 9), TextRange(3, 3)),
            styles = listOf(
                InlineStyleRange(TextRange(-1, 2), bold = true),
                InlineStyleRange(TextRange(3, 8), underline = true)
            ),
            resources = listOf(
                DocumentResource("cover", "image/png", "cache/cover"),
                DocumentResource("", "image/png", "cache/invalid")
            )
        ).validated()

        assertEquals(listOf(TextRange(0, 2), TextRange(2, 3)), document.italicRanges)
        assertEquals(1, document.styles.size)
        assertEquals(1, document.resources.size)
    }

    @Test
    fun imageBlockWithoutTextRangeSurvivesValidationWhenResourceIsLinked() {
        val document = ReadingDocument(
            text = "caption",
            blocks = listOf(
                DocumentBlock(DocumentBlockType.IMAGE, TextRange(0, 0), resourceId = "cover")
            )
        ).validated()

        assertEquals(1, document.blocks.size)
        assertEquals("cover", document.blocks.single().resourceId)
    }

    @Test
    fun normalizationPreservesIntentionalLeadingIndentation() {
        val normalized = normalizeBookText("  indented text", emptyList())
        assertEquals("  indented text", normalized.text)
    }

    @Test
    fun emptyDocumentHasNoParagraphBlocks() {
        assertTrue(paragraphBlocks("").isEmpty())
    }
}
