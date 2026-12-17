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
    @Test
    fun documentNormalizationRemapsStylesAndSemanticBlocks() {
        val text = "\\nЗаголовок\\n\\nТекст"
        val headingStart = 1
        val paragraphStart = text.indexOf("Текст")
        val document = ReadingDocument(
            text = text,
            blocks = listOf(
                DocumentBlock(DocumentBlockType.HEADING, TextRange(headingStart, headingStart + "Заголовок".length), level = 1),
                DocumentBlock(DocumentBlockType.LIST_ITEM, TextRange(paragraphStart, text.length), level = 0, marker = "•")
            ),
            styles = listOf(
                InlineStyleRange(TextRange(paragraphStart, text.length), bold = true, underline = true)
            )
        )

        val normalized = normalizeReadingDocument(document)

        assertEquals("Заголовок\\nТекст", normalized.text)
        assertEquals(2, normalized.blocks.size)
        assertEquals(DocumentBlockType.HEADING, normalized.blocks[0].type)
        assertEquals("Заголовок", normalized.text.substring(normalized.blocks[0].range.start, normalized.blocks[0].range.end))
        assertEquals(DocumentBlockType.LIST_ITEM, normalized.blocks[1].type)
        assertEquals("Текст", normalized.text.substring(normalized.blocks[1].range.start, normalized.blocks[1].range.end))
        assertTrue(normalized.styles.single().bold)
        assertTrue(normalized.styles.single().underline)
        assertEquals("Текст", normalized.text.substring(normalized.styles.single().range.start, normalized.styles.single().range.end))
    }

    @Test
    fun documentNormalizationKeepsResourceOnlyImageBlocks() {
        val document = ReadingDocument(
            text = "\\nCaption",
            blocks = listOf(
                DocumentBlock(DocumentBlockType.IMAGE, TextRange(0, 0), resourceId = "image-1"),
                DocumentBlock(DocumentBlockType.PARAGRAPH, TextRange(1, 8))
            ),
            resources = listOf(DocumentResource("image-1", "image/png", "cache/image-1"))
        )

        val normalized = normalizeReadingDocument(document)

        assertEquals(2, normalized.blocks.size)
        assertEquals("image-1", normalized.blocks.first().resourceId)
        assertEquals("Caption", normalized.text.substring(normalized.blocks.last().range.start, normalized.blocks.last().range.end))
    }

    @Test
    fun normalizationPreservesNonzeroImageAnchor() {
        val document = ReadingDocument(
            text = "Before\\n\\nAfter",
            blocks = listOf(
                DocumentBlock(
                    DocumentBlockType.IMAGE,
                    TextRange(8, 8),
                    resourceId = "inline-image"
                )
            ),
            resources = listOf(
                DocumentResource("inline-image", "image/png", "cache/inline-image")
            )
        )

        val normalized = normalizeReadingDocument(document)

        assertEquals("Before\\nAfter", normalized.text)
        assertEquals(TextRange(7, 7), normalized.blocks.single().range)
    }

}
