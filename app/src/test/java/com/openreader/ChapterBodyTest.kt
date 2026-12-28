package com.openreader

import org.junit.Assert.*
import org.junit.Test

class ChapterBodyTest {
    @Test fun noDestinationsForListsOrEmptyChapters() {
        for (text in listOf("Глава 1\nГлава 2\nГлава 3", "Содержание\nГлава 1 Дом 5\nГлава 2 ... 14\nГлава 3\n***")) {
            assertTrue(analyzeBook(text, emptyList()).chapters.isEmpty())
        }
    }

    @Test fun keepShortBodyNotPageNumbersOrMissingChapters() {
        val text = "Глава 1\nГлава 2\nГлава 3 ... 41\nГлава 1\nДа!\nГлава 2\nНочь.\nГлава 4"
        assertEquals(listOf(text.lastIndexOf("Глава 1"), text.lastIndexOf("Глава 2")),
            analyzeBook(text, emptyList()).chapters.map { it.offset })
    }
}
