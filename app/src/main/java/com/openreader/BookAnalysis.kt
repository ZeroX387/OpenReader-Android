package com.openreader

internal data class Suggestion(val offset: Int, val original: String, val replacement: String)
internal data class Structure(
    val chapters: List<ReaderChapter>, val skipped: Int,
    val suggestions: List<Suggestion>, val uncertain: Boolean
)

private val headingLine = Regex(
    """^[ \t]*((?:глава|часть|chapter|part)[ \t]+(?:\d+|[ivxlcdm]+)\b[^\n]{0,90})[ \t]*$""",
    setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)
)
private val contentsLabel = Regex("""(?m)^[ \t]*(оглавление|содержание|contents|table of contents)[ \t]*$""", RegexOption.IGNORE_CASE)
private val pageLeader = Regex("""(?:\.{2,}|…+|\s{2,})\s*\d+\s*$""")
private val numberLabel = Regex("""^(глава|часть|chapter|part)\s+(\d+)\b""", RegexOption.IGNORE_CASE)
private val spacing = Regex("""(?<![\p{L}\p{N}_])\p{L}{2,30}(?: {2,5}|\u00ad)\p{L}{2,30}(?![\p{L}\p{N}_])""")

internal fun analyzeBook(text: String, blocks: List<DocumentBlock>): Structure {
    val declared = blocks.filter { it.type == DocumentBlockType.HEADING }
    val headings = if (declared.isEmpty()) emptyList() else readerChapters(text, declared)
    val inferred = headingLine.findAll(text).take(4000).map {
        ReaderChapter(it.groupValues[1].trim(), it.groups[1]!!.range.first, 1)
    }.toList()
    val candidates = (headings + inferred).distinctBy { it.offset }.sortedBy { it.offset }
    val labels = contentsLabel.findAll(text).take(50).map { it.range.last }.toList()
    val lastHeading = candidates.associate { it.title.lowercase() to it.offset }
    val retained = candidates.filterIndexed { index, chapter ->
        val title = chapter.title
        val nearLabel = labels.any { chapter.offset - it in 1..1800 }
        val next = candidates.getOrNull(index + 1)?.offset ?: text.length
        val shortGap = next - chapter.offset - title.length < 45
        val repeated = nearLabel && lastHeading.getValue(title.lowercase()) > chapter.offset
        !pageLeader.containsMatchIn(title) && !contentsLabel.matches(title) &&
            !(nearLabel && (repeated || shortGap && index < candidates.lastIndex))
    }
    val numbers = retained.mapNotNull { numberLabel.find(it.title)?.groupValues?.get(2)?.toIntOrNull() }
    val sequential = numbers.zipWithNext().any { (a, b) -> b == a + 1 }
    val suggestions = spacing.findAll(text).take(30).map {
        Suggestion(it.range.first, it.value, it.value.replace("\u00ad", "").replace(Regex(" +"), " "))
    }.toList()
    return Structure(retained, candidates.size - retained.size, suggestions, headings.isEmpty() && !sequential)
}
