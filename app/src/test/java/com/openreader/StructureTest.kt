package com.openreader

import java.nio.file.Files
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import org.junit.Assert.*
import org.junit.Test

class StructureTest {
    @Test fun inlineContentsAndCache() {
        val text = "Содержание\nГлава 1Берег\nАри\nГлава 2 Море\nРг\nГлава 1\nСлова  здесь\nГлава 2\nФинал"
        val dir = Files.createTempDirectory("structure").toFile()
        try {
            val data = savedStructure(dir, "book", text, emptyList())
            assertEquals(listOf("Глава 1", "Глава 2"), data.chapters.map { it.title })
            assertEquals(text.lastIndexOf("Глава 1"), data.chapters.first().offset)
            assertEquals(listOf("Содержание", "Глава 1Берег", "Глава 2 Море"), data.entries.map { it.title })
            val styled = styledPage(text, paragraphIndentSp = 12f,
                semanticBlocks = decoratedBlocks(text, paragraphBlocks(text), data))
            assertEquals(text.length, styled.length)
            assertEquals(TextAlign.Center, styled.paragraphStyles.first().item.textAlign)
            assertEquals(18.sp, styled.paragraphStyles[1].item.textIndent?.restLine)
            assertEquals(12.sp, styled.paragraphStyles[2].item.textIndent?.firstLine)
            assertTrue(styled.spanStyles.any { it.end == text.indexOf("Берег") && it.start == it.end - 1 })
            assertEquals(data, savedStructure(dir, "book", text, emptyList()) { error("cache miss") })
            assertTrue(savedStructure(dir, "book", "Глава 2 была короткой.", emptyList()).chapters.isEmpty())
            assertEquals(listOf(1,2,3), analyzeBook("Часть I\nГлава один\nПодглава 1.1\nДа!", emptyList()).chapters.map { it.level })
            assertEquals("Слова  здесь\n***", normalizeBookText("Слова  здесь\n\n\n***", emptyList()).text)
        } finally { dir.deleteRecursively() }
    }

    @Test fun titlePageAndOfflineFailure() {
        val book = LocalBook("file:///private/book.txt", "scan")
        val sample = "Лев Толстой\nВойна и мир\nГлава 1\nСекретное продолжение."
        val hints = inferHints(book, sample, BookHints())
        assertEquals("Лев Толстой", hints.author)
        assertEquals("Война и мир", hints.title)
        assertEquals("Мой выбор", inferHints(book.copy(manual = true, title = "Мой выбор"), sample, BookHints()).title)
        assertThrows(java.io.IOException::class.java) {
            searchCatalog(catalogQuery("", hints.title, hints.author)) { throw java.io.IOException() }
        }
    }
}
