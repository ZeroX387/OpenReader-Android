package com.openreader

import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class BookHints(
    val title: String = "", val author: String = "", val series: String = "",
    val number: String = "", val isbn: String = ""
)

internal fun isbnFrom(value: String): String {
    val pattern = Regex("""(?<!\d)(?:97[89][ -]?)?(?:\d[ -]?){9}[\dXx](?!\d)""")
    for (match in pattern.findAll(value)) {
        val digits = match.value.replace("-", "").replace(" ", "").uppercase()
        val valid = if (digits.length == 10) {
            digits.mapIndexed { i, c -> (10 - i) * (if (c == 'X') 10 else c.digitToInt()) }.sum() % 11 == 0
        } else !digits.endsWith("X") &&
            digits.mapIndexed { i, c -> c.digitToInt() * (if (i % 2 == 0) 1 else 3) }.sum() % 10 == 0
        if (valid) return digits
    }
    return ""
}

internal fun searchField(value: String): String = value.trim().takeIf {
    it.length in 2..125 && it.any(Char::isLetter) && !it.startsWith("openreader_", true) &&
        it.none { c -> c.isISOControl() || c in "/\\@<>" }
}.orEmpty()

internal fun inferHints(book: LocalBook, sample: String, metadata: BookHints): BookHints {
    val lines = sample.lineSequence().take(35).map { it.trim() }.filter { it.isNotBlank() }.toList()
    fun field(label: String) = lines.firstNotNullOfOrNull {
        Regex("^(?:$label) *[:：] *(.+)$", RegexOption.IGNORE_CASE).matchEntire(it)?.groupValues?.get(1)
    }.orEmpty()
    val heading = lines.firstOrNull()?.takeIf {
        it.length in 3..70 && it.count { c -> c == ' ' } < 9 &&
            !it.contains(Regex("[.!?:…]")) && !it.startsWith("ISBN", true) &&
            !it.startsWith("Глава", true) && !it.startsWith("Chapter", true)
    }.orEmpty()
    val person = Regex("""\p{Lu}\p{Ll}{1,24}(?: +\p{Lu}\p{Ll}{1,24}){1,2}""")
    val second = lines.getOrNull(1).orEmpty()
    val titlePage = person.matches(heading) && second.length in 3..70 &&
        second.none { it in ".!?:…" } && !second.startsWith("Глава", true) &&
        !second.startsWith("Chapter", true) && !second.startsWith("ISBN", true)
    val name = searchField(book.title).replace('_', ' ')
    val split = name.split(Regex(" +[-—–] +"), limit = 2)
    fun first(vararg values: String) = values.firstNotNullOfOrNull {
        searchField(it).takeIf(String::isNotEmpty)
    }.orEmpty()
    return BookHints(
        first(if (book.manual) book.title else "", metadata.title, field("название|title"), if (titlePage) second else heading, split.last()),
        first(book.author, metadata.author, field("автор|author"), if (titlePage) heading else "", if (split.size == 2) split.first() else ""),
        first(book.series, metadata.series, field("серия|series")),
        book.number.ifBlank { metadata.number },
        isbnFrom(metadata.isbn).ifBlank { isbnFrom(lines.filter { it.contains("isbn", true) }.joinToString(" ")) }
    )
}

internal data class CatalogMatch(
    val title: String, val author: String, val series: String, val cover: Long?,
    val source: String, val edition: String
)

internal fun catalogQuery(isbn: String, title: String, author: String): String {
    fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    if (isbn.isNotBlank()) {
        require(isbnFrom(isbn) == isbn)
        return "isbn=$isbn"
    }
    require(searchField(title).isNotEmpty() && (author.isBlank() || searchField(author).isNotEmpty()))
    return "title=" + encode(title.trim()) + if (author.isBlank()) "" else "&author=" + encode(author.trim())
}

internal fun catalogUrl(query: String) = "https://openlibrary.org/search.json?$query&fields=key,title,author_name,cover_i,cover_edition_key,series,editions,editions.key&limit=5"

internal fun searchCatalog(query: String, get: (String) -> ByteArray): List<CatalogMatch> {
    val url = catalogUrl(query)
    val docs = JSONObject(String(get(url), Charsets.UTF_8)).getJSONArray("docs")
    return (0 until minOf(5, docs.length())).mapNotNull { index ->
        val doc = docs.optJSONObject(index) ?: return@mapNotNull null
        val title = doc.optString("title").take(200)
        if (title.isBlank()) return@mapNotNull null
        val key = doc.optString("key").takeIf { Regex("/works/OL[0-9]+W").matches(it) }.orEmpty()
        CatalogMatch(title, doc.optJSONArray("author_name")?.optString(0).orEmpty().take(160),
            doc.optJSONArray("series")?.optString(0).orEmpty().take(120),
            doc.optLong("cover_i").takeIf { it > 0 }, "https://openlibrary.org$key",
            doc.optString("cover_edition_key").ifBlank {
                doc.optJSONObject("editions")?.optJSONArray("docs")?.optJSONObject(0)
                    ?.optString("key")?.removePrefix("/books/").orEmpty()
            }.takeIf { Regex("OL[0-9]+M").matches(it) }.orEmpty())
    }
}

internal fun catalogBytes(address: String): ByteArray =
    readCatalog(address, if (address.startsWith("https://covers.openlibrary.org/b/id/")) 3 else 0)

internal fun coverRedirectAllowed(url: URL) = url.protocol == "https" && url.userInfo == null &&
    url.port in listOf(-1, 443) && (url.host == "archive.org" || url.host.endsWith(".archive.org")) &&
    (url.path.startsWith("/download/") || url.path == "/view_archive.php")

private fun readCatalog(address: String, remaining: Int): ByteArray {
    val connection = URL(address).openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 6000
        connection.readTimeout = 8000
        connection.setRequestProperty("User-Agent", "OpenReader-Android/1.0 (+https://github.com/ZeroX387/OpenReader-Android)")
        if (remaining > 0 && connection.responseCode in listOf(301, 302, 303, 307, 308)) {
            val target = URL(connection.url, requireNotNull(connection.getHeaderField("Location")))
            require(coverRedirectAllowed(target))
            connection.disconnect()
            return readCatalog(target.toString(), remaining - 1)
        }
        require(connection.responseCode == 200)
        return connection.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                require(out.size() + n <= 1_500_000)
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    } finally { connection.disconnect() }
}

private val catalogLock = Mutex()
private var lastRequest = 0L
internal suspend fun <T> catalogRequest(block: () -> T): T = catalogLock.withLock {
    val wait = 1100 - (System.nanoTime() - lastRequest) / 1_000_000
    if (wait > 0) delay(wait)
    lastRequest = System.nanoTime()
    block()
}
