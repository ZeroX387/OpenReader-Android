package com.openreader

import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TranslationChunksTest {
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
