package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageOffsetMigrationTest {
    @Test
    fun shiftsOffsetsOnlyAfterInsertedImagePositions() {
        val images = listOf(
            DocumentBlock(DocumentBlockType.IMAGE, TextRange(5, 6), resourceId = "a"),
            DocumentBlock(DocumentBlockType.IMAGE, TextRange(11, 12), resourceId = "b")
        )

        assertEquals(4, mapLegacyImageOffset(4, images))
        assertEquals(6, mapLegacyImageOffset(5, images))
        assertEquals(7, mapLegacyImageOffset(6, images))
        assertEquals(12, mapLegacyImageOffset(10, images))
    }

    @Test
    fun leavesNegativeOffsetsUntouched() {
        assertEquals(-1, mapLegacyImageOffset(-1, emptyList()))
    }
}
