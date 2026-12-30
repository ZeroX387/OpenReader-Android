package com.openreader

import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TranslationChunksTest {
    @Test fun exportUsesKnownOffsetsAndEscapesMarkup() {
        val dir = Files.createTempDirectory("html").toFile()
        try {
            val source = "Intro\nChapter one\n<unsafe>&\n\nPart two\nText"
            val html = java.io.ByteArrayOutputStream()
            runBlocking {
                val copy = translatedCopy(dir, "en-ru", sequenceOf(source), {}) { it }
                exportChapterHtml(source, listOf(ReaderChapter("Chapter one", 6, 1),
                    ReaderChapter("Part two", source.indexOf("Part"), 2)), copy, html)
            }
            val text = html.toString("UTF-8")
            assertTrue(text.contains("data:image/png;base64,$googleBadge"))
            assertTrue(text.contains("https://translate.google.com/"))
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(java.util.Base64.getDecoder().decode(googleBadge))
            assertEquals("44aab849963bc32493c1b2ff4ed9d47aea8d16cdfa12d3aaebef22feb2ba2ca9", digest.joinToString("") { "%02x".format(it) })
            assertTrue(text.contains("<h1>Chapter one</h1>"))
            assertTrue(text.contains("<h2>Part two</h2>"))
            assertTrue(text.contains("&lt;unsafe&gt;&amp;"))
        } finally { dir.deleteRecursively() }
    }

    @Test fun noSplitOfShortLinesInLongBook() {
        val book = (1..60).joinToString("\n") { number ->
            "Chapter $number\n" + ("The cat is sleeping under the tree.\n".repeat(80))
        }
        val chunks = translationChunks(book).toList()
        assertEquals(book, chunks.joinToString(""))
        assertTrue(chunks.all { it.endsWith('\n') && it.length <= 1200 })
        assertEquals(4860, chunks.sumOf { chunk -> chunk.lines().count { it.isNotBlank() } })
    }

    @Test fun boundariesAndResume() {
        val input = "a".repeat(1199) + "📚" + "試".repeat(1300)
        val chunks = translationChunks(input).toList()
        assertEquals(input, chunks.joinToString(""))
        assertTrue(chunks.none { it.last().isHighSurrogate() })
        val dir = Files.createTempDirectory("translate").toFile()
        try {
            runBlocking {
                val pages = sequenceOf("Chapter 1\n\nHello", "Chapter 2\nBye")
                val interrupted = runCatching {
                    translatedCopy(dir, "en-ru", pages, {}) { if (it == "Hello") error("stop") else "1" }
                }
                assertTrue(interrupted.isFailure)
                val copy = translatedCopy(dir, "en-ru", pages, {}) { check(it != "Chapter 1"); it }
                assertTrue(copy.readText().contains("1\n\nHello\nChapter 2\nBye"))
                assertTrue(translatedCopy(dir, "en-fr", sequenceOf("Chapter 1"), {}) { "Un" }.readText().contains("Un"))
            }
        } finally { dir.deleteRecursively() }
    }
}
