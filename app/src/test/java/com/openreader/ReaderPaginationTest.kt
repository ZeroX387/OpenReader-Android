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
            ReaderLineMetrics(12, 28f, 38f),
            ReaderLineMetrics(24, 38f, 48f)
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

    @Test
    fun visiblePageEndsBeforeTheNextLineInsteadOfShowingItPartially() {
        val lines = listOf(
            ReaderLineMetrics(0, 0f, 20.5f),
            ReaderLineMetrics(8, 20.5f, 41f),
            ReaderLineMetrics(16, 41f, 61.5f),
            ReaderLineMetrics(24, 61.5f, 82f),
            ReaderLineMetrics(32, 82f, 102.5f)
        )
        val starts = calculateReaderPageStarts(lines, 50f)
        assertEquals(listOf(0, 16, 32), starts)
        assertEquals(listOf(41f, 41f, 20.5f), calculateReaderPageHeights(lines, starts, 50f))
    }

    @Test
    fun oversizedLineDoesNotExpandTheViewport() {
        val lines = listOf(ReaderLineMetrics(0, 0f, 70f), ReaderLineMetrics(1, 70f, 90f))
        val starts = calculateReaderPageStarts(lines, 50f)
        assertEquals(listOf(0, 1), starts)
        assertEquals(listOf(50f, 20f), calculateReaderPageHeights(lines, starts, 50f))
    }
}
