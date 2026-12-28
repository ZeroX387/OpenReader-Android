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
        assertEquals(2, result.skipped)
        assertEquals(listOf(body.lastIndexOf("Глава 1"), body.lastIndexOf("Глава 2")), result.chapters.map { it.offset })
        val edit = result.suggestions.single()
        assertEquals("Пример строки", edit.replacement)
        assertEquals("Пример  строки", body.substring(edit.offset, edit.offset + edit.original.length))
        assertFalse(result.uncertain)
        assertTrue(analyzeBook("Обычная фраза.", emptyList()).uncertain)
    }

    @Test fun keepsSemanticHeadingsAndDoesNotMoveProgressForSuggestions() {
        val text = "Введение\nПроверка  текста\nЭпилог\nКонец."
        val blocks = listOf(
            DocumentBlock(DocumentBlockType.HEADING, TextRange(0, 8), 1),
            DocumentBlock(DocumentBlockType.HEADING, TextRange(text.indexOf("Эпилог"), text.indexOf("\nКонец")), 2)
        )
        val result = analyzeBook(text, blocks)
        assertEquals(listOf("Введение", "Эпилог"), result.chapters.map { it.title })
        assertEquals(text.indexOf("Эпилог"), result.chapters.last().offset)
        assertEquals("Проверка текста", result.suggestions.single().replacement)
    }

    @Test fun metadataAndRequestMinimization() {
        val book = LocalBook("file:///private/123.epub", "123")
        assertEquals("", inferHints(book, "", BookHints()).title)
        val hints = inferHints(book, "", metadataHints("""<metadata><dc:title>A book</dc:title>
            <dc:creator>Author</dc:creator><dc:identifier>urn:isbn:9780140328721</dc:identifier>
            <meta name="calibre:series" content="Cycle"/></metadata>"""))
        assertEquals("Cycle", hints.series)
        assertEquals("A book", hints.title)
        assertEquals("isbn=9780140328721", catalogQuery(hints.isbn, hints.title, hints.author))
        assertEquals("", isbnFrom("9780140328720"))
        assertThrows(IllegalArgumentException::class.java) { catalogQuery("", "/private/abc", "") }
        val query = catalogQuery("", "A & B", "Author")
        val results = searchCatalog(query) { url ->
            assertTrue(url.contains("title=A+%26+B&author=Author"))
            assertFalse(url.contains("private"))
            """{"docs":[{"title":"A & B","author_name":["Author"],"key":"/works/OL123W","cover_i":45,"cover_edition_key":"OL42M","series":["Cycle"]}]}""".toByteArray()
        }
        assertEquals(45L, results.single().cover)
        assertEquals("Cycle", results.single().series)
        assertEquals("OL42M", results.single().edition)
        assertTrue(searchCatalog(query) { """{"docs":[]}""".toByteArray() }.isEmpty())
    }
}
