package com.openreader

import java.net.URLEncoder
import org.json.JSONObject

internal data class Excerpts(val language: String, val phrases: List<String>)
internal data class WorkMatch(
    val source: String, val title: String, val author: String = "",
    val count: Int, val verified: Boolean = false, val cover: Long? = null
)

private val words = Regex("""\p{L}+""")
private fun normalized(value: String) = words.findAll(value.lowercase().replace('ё', 'е'))
    .joinToString(" ") { it.value }

internal fun excerpts(text: String): Excerpts {
    val windows = if (text.length <= 3000) listOf(text) else listOf(1, 4, 7).map {
        val start = (text.length / 10) * it
        text.substring(start, minOf(text.length, start + 20000)).substringAfter(' ', "")
    }
    val sample = windows.joinToString("\n")
    val ru = sample.count { it in 'А'..'я' } > sample.count { it in 'a'..'z' }
    val safe = if (ru) Regex("[а-яё]+") else Regex("[a-z]+")
    val phrases = linkedSetOf<String>()
    // Skip capitalized names, contact strings, numbers and paths. Only the
    // explicitly previewed queries may leave the device.
    for (window in windows) {
        val limit = if (windows.size == 1) 3 else phrases.size + 1
        for (line in window.lineSequence()) {
            if (line.any { it.isDigit() || it in "@/\\:_" } || "www." in line.lowercase()) continue
            for (sentence in line.split('.', '!', '?', '…')) {
                var run = mutableListOf<String>()
                for (word in words.findAll(sentence)) {
                    if (!safe.matches(word.value)) { run.clear(); continue }
                    run.add(word.value)
                    if (run.size == 7) {
                        val phrase = run.joinToString(" ")
                        if (phrase.length in 28..86 && run.distinct().size >= 6) phrases.add(phrase)
                        if (phrases.size >= limit) break
                        run = mutableListOf()
                    }
                }
                if (phrases.size >= limit) break
            }
            if (phrases.size >= limit) break
        }
    }
    return Excerpts(if (ru) "ru" else "en", phrases.take(minOf(3, sample.length / 95)))
}

private fun encoded(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
private val html = Regex("<[^>]+>")
private val volume = Regex("""(?i)(?:\bvol(?:ume)?\.? |[Тт]ом |[Кк]нига )\d""")
private val editionYear = Regex(""" \((\d{4})\)$""")

internal suspend fun identify(input: Excerpts, get: suspend (String) -> ByteArray): List<WorkMatch> {
    require(input.language in listOf("ru","en") && input.phrases.size <= 3)
    val host = "https://" + input.language + ".wikisource.org"
    suspend fun json(url: String) = JSONObject(String(get(url), Charsets.UTF_8))
    val hits = linkedMapOf<String, Int>()
    val volumes = mutableMapOf<String, MutableSet<String>>()
    for (phrase in input.phrases.distinct()) {
        require(phrase.length in 28..86 && phrase.matches(Regex("[а-яёa-z]+( [а-яёa-z]+){6}")))
        val pages = json("$host/w/rest.php/v1/search/page?q=" + encoded("\"$phrase\"") + "&limit=5").getJSONArray("pages")
        val seen = mutableSetOf<String>()
        for (i in 0 until pages.length()) {
            val page = pages.getJSONObject(i)
            val full = page.getString("title")
            val root = full.substringBefore('/')
            if (root.length !in 2..150 || ':' in root) continue
            val snippet = normalized(html.replace(page.optString("excerpt"), ""))
            if (" " + normalized(phrase) + " " !in " $snippet ") continue
            if (seen.add(root)) hits[root] = (hits[root] ?: 0) + 1
            full.split('/').filter { volume.containsMatchIn(it) }.forEach {
                volumes.getOrPut(root) { mutableSetOf() }.add(it)
            }
        }
    }
    val ranked = hits.entries.sortedByDescending { it.value }.take(5)
    val options = ranked.map { (root, count) ->
        WorkMatch(root, root.substringBefore(" ("), count = count)
    }.toMutableList()
    val best = options.firstOrNull() ?: return options
    if (best.count < 2 || options.getOrNull(1)?.count == best.count || best.source in volumes) return options
    val root = best.source
    val page = json("$host/w/api.php?action=query&titles=" + encoded(root) +
        "&prop=links&plnamespace=102&format=json&utf8=1").getJSONObject("query").getJSONObject("pages")
    val links = page.getJSONObject(page.keys().next()).optJSONArray("links") ?: return options
    val authors = (0 until links.length()).map { links.getJSONObject(it).getString("title").substringAfter(':') }
    val byline = root.substringAfter(" (", "").removeSuffix(")")
    if (root.contains(Regex("""(?i)^(the works of |collected works|собрание сочинений|сборник )""", RegexOption.IGNORE_CASE))) return options
    val exact = authors.singleOrNull { it.substringAfterLast(' ').equals(byline, true) }
    if (exact != null) options[0] = best.copy(author = exact, verified = true)
    // Cross-check the edition instead of using an arbitrary work-level cover.
    try {
        val books = searchCatalogForWork(best.title, get)
        // Some Russian editions catalogue the transliteration before the
        // complete Cyrillic title. Require the same title on the edition record.
        fun sameTitle(value: String): Boolean {
            if (value.equals(best.title, true)) return true
            val prefix = value.substringBefore(" - ", "")
            return input.language == "ru" && prefix.matches(Regex("[A-Za-z ']+")) &&
                value.substringAfter(" - ", "").equals(best.title, true)
        }
        val match = books.firstOrNull { sameTitle(it.title) && it.author in authors &&
            (exact == null || exact == it.author) && it.cover != null && it.edition.isNotBlank() } ?: return options
        val edition = json("https://openlibrary.org/books/" + match.edition + ".json")
        val lang = if (input.language == "ru") "rus" else "eng"
        val year = editionYear.find(root)?.groupValues?.get(1)
        val language = edition.optJSONArray("languages")?.optJSONObject(0)?.optString("key")
        val russianEdition = language == null && lang == "rus" &&
            edition.optJSONObject("notes")?.optString("value") == "Source title: ${match.title} (Russian Edition)"
        if (edition.optString("title") == match.title && (language == "/languages/$lang" || russianEdition) &&
            edition.optJSONArray("covers")?.optLong(0) == match.cover &&
            (year == null || edition.optString("publish_date").contains(year)) &&
            (byline.isEmpty() || year != null || exact != null)) {
            options[0] = best.copy(author = match.author, verified = true, cover = match.cover)
        }
    } catch (e: java.util.concurrent.CancellationException) { throw e }
      catch (_: Exception) { /* Keep verified Wikisource data without an unverified image. */ }
    return options
}

private suspend fun searchCatalogForWork(title: String, get: suspend (String) -> ByteArray): List<CatalogMatch> {
    val query = catalogQuery("", title, "")
    val bytes = get(catalogUrl(query))
    return searchCatalog(query) { bytes }
}

internal fun autoMetadata(book: LocalBook, match: WorkMatch, image: String?): LocalBook {
    if (book.manual || !match.verified || match.author.isBlank() || match.count < 2 ||
        book.number.isNotBlank() || book.series.isNotBlank()) return book
    return book.copy(title = match.title, author = match.author, coverUri = book.coverUri.ifBlank { image.orEmpty() })
}
