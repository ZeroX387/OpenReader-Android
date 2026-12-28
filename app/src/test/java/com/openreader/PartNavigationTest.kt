package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Test

class PartNavigationTest {
    @Test fun restartedNumberingKeepsBothDestinations() {
        val body = "Часть I\nГлава 1\nПервая история.\nЧасть II\nГлава 1\nВторая история."
        for (toc in listOf("", "Часть I\nГлава 1\nЧасть II\nГлава 1\n")) {
            val intro = "Содержание\n" + toc
            val text = intro + body
            val headings = paragraphBlocks(text).mapNotNull {
                val title = text.substring(it.range.start, it.range.end)
                when {
                    title.startsWith("Часть") -> it.copy(type = DocumentBlockType.HEADING, level = 1)
                    title == "Глава 1" -> it.copy(type = DocumentBlockType.HEADING, level = 2)
                    else -> null
                }
            }
            val index = analyzeBook(text, headings)
            assertEquals(listOf("Часть I", "Глава 1", "Часть II", "Глава 1"), index.chapters.map { it.title })
            val offsets = index.chapters.filter { it.level == 2 }.map { it.offset }
            assertEquals(listOf(intro.length + body.indexOf("Глава"), text.lastIndexOf("Глава")), offsets)
            assertEquals(listOf("Первая история.", "Вторая история."), offsets.map {
                text.substring(it).lineSequence().elementAt(1)
            })
        }
    }
}
