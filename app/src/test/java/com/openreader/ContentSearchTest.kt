package com.openreader

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ContentSearchTest {
    private val first = "дальняя дорога уходила за старый сосновый лес"
    private val second = "синяя птица летела над полем тихим вечером"
    private val input = Excerpts("ru", listOf(first, second))
    private val book = LocalBook("file:///private/secret", "Не та книга")

    @Test fun onlyOfficialCoverRedirects() {
        assertTrue(coverRedirectAllowed(java.net.URL("https://archive.org/download/item/cover.jpg")))
        assertTrue(coverRedirectAllowed(java.net.URL("https://ia123.us.archive.org/view_archive.php?file=cover.jpg")))
        for (url in listOf("http://archive.org/download/item", "https://archive.org.example.org/download/item",
                "https://archive.org/account", "https://other.org/download/item")) {
            assertFalse(coverRedirectAllowed(java.net.URL(url)))
        }
    }

    @Test fun redactionAndLimitedPreview() {
        assertTrue(excerpts(first).phrases.isEmpty())
        val text = "адрес test@example.com\n/private/secret\nтелефон 12345\n" + "$first.\n$second.\n".repeat(6)
        assertEquals(input, excerpts(text))
    }

    @Test fun independentPhrasesAndEditionRequired() = runBlocking {
        var i = 0
        val match = identify(input) { url ->
            assertFalse(url.contains("secret"))
            when {
                "/search/page" in url -> """{"pages":[{"title":"Книга (Писатель)/Глава I","excerpt":"${input.phrases[i++]}"}]}"""
                "/w/api.php" in url -> """{"query":{"pages":{"1":{"links":[{"title":"Автор:Иван Писатель"}]}}}}"""
                "/search.json" in url -> """{"docs":[{"title":"Книга","author_name":["Иван Писатель"],"cover_i":23,"cover_edition_key":"OL12M"}]}"""
                else -> """{"title":"Книга","languages":[{"key":"/languages/rus"}],"covers":[23]}"""
            }.toByteArray()
        }.single()
        assertTrue(match.verified)
        assertEquals(23L, match.cover)
        val changed = autoMetadata(book, match, "local")
        assertEquals("Книга", changed.title)
        assertEquals("Иван Писатель", changed.author)
        assertEquals("local", changed.coverUri)
        assertEquals(changed, decodeBooks(encodeBooks(listOf(changed))).single())
        for (locked in listOf(book.copy(manual = true), book.copy(number = "2"))) {
            assertEquals(locked, autoMetadata(locked, match, "local"))
        }
        assertEquals(book, autoMetadata(book, match.copy(count = 1), null))
    }

    @Test fun noMatchOrAmbiguousEdition() = runBlocking {
        assertTrue(identify(input) { """{"pages":[]}""".toByteArray() }.isEmpty())
        val matches = identify(input) {
            """{"pages":[{"title":"X (1901)","excerpt":"$first $second"},{"title":"X (1902)","excerpt":"$first $second"}]}""".toByteArray()
        }
        assertEquals(2, matches.size)
        assertTrue(matches.none { it.verified })
    }
}
