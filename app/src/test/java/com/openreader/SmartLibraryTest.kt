package com.openreader

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class SmartLibraryTest {
    @Test fun oldLibrarySurvivesEditingAndReopening() {
        val old = decodeBooks("""[{"uri":"content://books/4","title":"Old","length":456,"favorite":true,"collection":"A"}]""").single()
        assertEquals("", old.review)
        val edited = old.copy(title = "New", number = "2", series = "S", review = "R", manual = true)
        assertEquals(edited, decodeBooks(encodeBooks(listOf(edited))).single())
        assertEquals(456, edited.length)
        assertTrue(edited.favorite)
        assertEquals("content://books/4", edited.uri)
    }

    @Test fun sharedVolumesRespectDenialSkipProtectedPathsAndDeduplicate() {
        val root = Files.createTempDirectory("openreader-scan").toFile()
        try {
            listOf("Books/a.EPUB", "Books/sub/b.doc", "Books/not.jpeg", "Android/data/app/a.txt",
                "Android/obb/app/book.fb2", ".private/hidden.rtf", "Android/media/p/c.pdf").forEach {
                val file = File(root, it)
                file.parentFile!!.mkdirs()
                file.writeText("unchanged")
            }
            val roots = listOf(root, File(root, "Books"), root)
            assertThrows(IllegalArgumentException::class.java) {
                walkSharedBooks(roots, false, { _, _ -> fail() }) { it.path }
            }
            val result = walkSharedBooks(roots, true, { _, _ -> }) { it.path }
            assertEquals(listOf("doc","epub","pdf"), result.books.map { it.format }.sorted())
            assertTrue(result.books.all { File(it.uri).readText() == "unchanged" })
            assertThrows(CancellationException::class.java) {
                walkSharedBooks(roots, true, { _, _ -> throw CancellationException() }) { it.path }
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun distinguishesContentsFromRealChaptersAndKeepsUserText() {
        val body = "Оглавление\nГлава 1 ... 1\nГлава 2 ... 5\nГлава 1\n" +
            "Пример  строки. " + "Слова ".repeat(25) + "\nГлава 2\n" + "Конец ".repeat(25)
        val result = analyzeBook(body, emptyList())
        assertEquals(3, result.entries.size)
        assertEquals(listOf(body.lastIndexOf("Глава 1"), body.lastIndexOf("Глава 2")), result.chapters.map { it.offset })
    }

    @Test fun keepsSemanticHeadingsAndOffsets() {
        val text = "Введение\nПроверка  текста\nЭпилог\nКонец."
        val blocks = listOf(
            DocumentBlock(DocumentBlockType.HEADING, TextRange(0, 8), 1),
            DocumentBlock(DocumentBlockType.HEADING, TextRange(text.indexOf("Эпилог"), text.indexOf("\nКонец")), 2)
        )
        val result = analyzeBook(text, blocks)
        assertEquals(listOf("Введение", "Эпилог"), result.chapters.map { it.title })
        assertEquals(text.indexOf("Эпилог"), result.chapters.last().offset)
    }
}
