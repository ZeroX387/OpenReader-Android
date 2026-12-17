package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderPaginationTest {
    @Test
    fun pageStartsDoNotRepeatOrSkipLines() {
        val lines = (0 until 5).map { index ->
            ReaderLineMetrics(
                startOffset = index * 10,
                top = index * 10f,
                bottom = (index + 1) * 10f
            )
        }

        assertEquals(listOf(0, 20, 40), calculateReaderPageStarts(lines, 20f))
    }

    @Test
    fun lineTallerThanViewportStaysWholeOnItsOwnPage() {
        val lines = listOf(
            ReaderLineMetrics(0, 0f, 28f),
            ReaderLineMetrics(12, 28f, 40f),
            ReaderLineMetrics(24, 40f, 52f)
        )

        assertEquals(listOf(0, 12), calculateReaderPageStarts(lines, 20f))
    }

    @Test
    fun emptyLayoutHasStableZeroStart() {
        assertEquals(listOf(0), calculateReaderPageStarts(emptyList(), 20f))
    }

    @Test
    fun invalidViewportDoesNotCreateUnboundedPages() {
        val lines = listOf(
            ReaderLineMetrics(0, 0f, 10f),
            ReaderLineMetrics(5, 10f, 20f)
        )

        assertEquals(listOf(0), calculateReaderPageStarts(lines, 0f))
    }
}
