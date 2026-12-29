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

    @Test fun translatorsPrefaceIsNotTheBodyOf1150() {
        val list = (1133..1150).joinToString("\n") { "Глава $it" }
        val preface = "Nota bene\nПредисловие переводчика\nК читателю.\nhttps://example.org\nПриятного чтения!"
        val body = "Глава 947\nВызов на дом\nСразу после рассвета зазвонил телефон.\nГлава 948\nДа!"
        val text = "$list\n$preface\n$body"
        for (blocks in listOf(emptyList(), paragraphBlocks(text).filter {
            text.substring(it.range.start, it.range.end).startsWith("Глава")
        }.map { it.copy(type = DocumentBlockType.HEADING, level = 1) })) {
            val result = analyzeBook(text, blocks)
            assertEquals(listOf("Глава 947", "Глава 948"), result.chapters.map { it.title })
            assertEquals(body, text.substring(result.chapters.first().offset))
            assertEquals(preface, text.substring(list.length + 1, result.chapters.first().offset - 1))
        }
    }

    @Test fun typicalLengthDoesNotEliminateShortChapters() {
        val list = (1133..1150).joinToString("\n") { "Глава $it" }
        val normal = (947..951).joinToString("\n") { "Глава $it\n" + "Продолжение рассказа. ".repeat(60) }
        val text = "$list\nЗаписки к переводу\nhttps://example.org\n$normal\nГлава 952\nДа!"
        assertEquals((947..952).map { "Глава $it" }, analyzeBook(text, emptyList()).chapters.map { it.title })
        assertEquals("Глава 1150", analyzeBook("$list\nНет!\n$normal", emptyList()).chapters.first().title)
    }
    @Test fun bodyEndingInNumberIsNotPageNumber() {
        val text = "Глава 947\nМне было 17\nГлава 948\nДа!"
        assertEquals(listOf(0, text.indexOf("Глава 948")), analyzeBook(text, emptyList()).chapters.map { it.offset })
    }
}
