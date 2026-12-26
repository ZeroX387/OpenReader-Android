package com.openreader

/** A destination in the normalized document, using the same offsets as reading progress. */
internal data class ReaderChapter(val title: String, val offset: Int, val level: Int)

internal data class ReaderSearchResult(val range: TextRange, val excerpt: String)

private val plainChapterHeading = Regex(
    "^[\\t ]*((?:глава|chapter)(?=[\\t .:—–\\-\\d]|$)[^\\n]{0,100})$",
    setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
)

/** Prefer headings supplied by the importer. Plain text can use conventional chapter titles. */
internal fun readerChapters(text: String, blocks: List<DocumentBlock>): List<ReaderChapter> {
    val headings = blocks.asSequence()
        .filter { it.type == DocumentBlockType.HEADING }
        .mapNotNull { block ->
            val start = block.range.start.coerceIn(0, text.length)
            val end = block.range.end.coerceIn(start, text.length)
            val title = text.substring(start, end).trim().replace(Regex("\\s+"), " ")
            if (title.isEmpty()) null else ReaderChapter(title.take(120), start, block.level.coerceIn(1, 6))
        }
        .distinctBy { it.offset }
        .sortedBy { it.offset }
        .toList()
    if (headings.isNotEmpty()) return headings

    return plainChapterHeading.findAll(text).map { match ->
        val title = match.groupValues[1].trim()
        val offset = match.groups[1]!!.range.first
        ReaderChapter(title, offset, 1)
    }.toList()
}

/** Literal, case-insensitive search. Results never overlap and keep original text offsets. */
internal fun searchReaderText(text: String, query: String, limit: Int = 200): List<ReaderSearchResult> {
    val needle = query.trim()
    if (needle.isEmpty() || limit <= 0) return emptyList()
    val results = mutableListOf<ReaderSearchResult>()
    var from = 0
    while (from < text.length && results.size < limit) {
        val start = text.indexOf(needle, startIndex = from, ignoreCase = true)
        if (start < 0) break
        val end = start + needle.length
        val excerptStart = (start - 45).coerceAtLeast(0)
        val excerptEnd = (end + 65).coerceAtMost(text.length)
        val excerpt = buildString {
            if (excerptStart > 0) append('…')
            append(text.substring(excerptStart, excerptEnd).replace(Regex("\\s+"), " ").trim())
            if (excerptEnd < text.length) append('…')
        }
        results += ReaderSearchResult(TextRange(start, end), excerpt)
        from = end
    }
    return results
}
