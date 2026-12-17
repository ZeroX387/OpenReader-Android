package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookScannerTest {
    @Test
    fun reportsEveryReachedScanLimitAndUnreadableFolder() {
        val result = BookScanResult(
            books = emptyList(),
            depthLimitReached = true,
            bookLimitReached = true,
            inaccessibleFolderCount = 3
        )

        val warnings = describeScanWarnings(result)

        assertEquals(3, warnings.size)
        assertTrue(warnings.any { it.contains("12 уровней") })
        assertTrue(warnings.any { it.contains("10 000 книг") })
        assertTrue(warnings.any { it.contains("3") })
    }

    @Test
    fun doesNotReportWarningsForCompleteScan() {
        assertTrue(
            describeScanWarnings(
                BookScanResult(emptyList(), false, false, 0)
            ).isEmpty()
        )
    }
}
