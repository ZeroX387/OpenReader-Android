package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Test

class BookImageRenderingTest {
    @Test
    fun mapsImageResourcesToOneCharacterInlinePlaceholders() {
        val blocks = listOf(
            DocumentBlock(
                DocumentBlockType.IMAGE,
                TextRange(4, 5),
                resourceId = "epub:cover.png"
            ),
            DocumentBlock(
                DocumentBlockType.IMAGE,
                TextRange(8, 8),
                resourceId = "epub:missing.png"
            )
        )
        val resources = listOf(
            DocumentResource("epub:cover.png", "image/png", "/cache/cover.png")
        )

        val placeholders = bookImagePlaceholders(2, 10, blocks, resources)

        assertEquals(1, placeholders.size)
        assertEquals(2, placeholders.single().start)
        assertEquals(3, placeholders.single().end)
    }

    @Test
    fun excludesImageOutsideCurrentPage() {
        val blocks = listOf(
            DocumentBlock(
                DocumentBlockType.IMAGE,
                TextRange(12, 13),
                resourceId = "fb2:illustration"
            )
        )
        val resources = listOf(
            DocumentResource("fb2:illustration", "image/png", "/cache/illustration.png")
        )

        assertEquals(0, bookImagePlaceholders(0, 10, blocks, resources).size)
    }
}
