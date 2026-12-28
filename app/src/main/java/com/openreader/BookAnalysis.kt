package com.openreader

internal data class Suggestion(val offset: Int, val original: String, val replacement: String)
internal data class Structure(
    val chapters: List<ReaderChapter>, val skipped: Int,
    val suggestions: List<Suggestion>, val uncertain: Boolean, val entries: List<ReaderChapter> = emptyList()
)

private val headingLine = Regex(
    """^[ \t]*((?:глава|часть|подглава|раздел|chapter|part|section)[ \t]+(?:\d+(?:\.\d+)*|[ivxlcdm]+|один|два|три|первая|вторая|третья)(?:(?![\p{L}\p{N}])|(?<=\d)(?=\p{L}))[^\n]{0,90})[ \t]*$""",
    setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)
)
private val contentsLabel = Regex("""(?m)^[ \t]*(оглавление|содержание|contents|table of contents)[ \t]*$""", RegexOption.IGNORE_CASE)
private val pageLeader = Regex("""(?:\.{2,}|…+|\s{2,})\s*\d+\s*$""")
private val numberLabel = Regex("""^(глава|часть|chapter|part)\s+(\d+)\b""", RegexOption.IGNORE_CASE)
private val spacing = Regex("""(?<![\p{L}\p{N}_])\p{L}{2,30}(?: {2,5}|\u00ad)\p{L}{2,30}(?![\p{L}\p{N}_])""")

internal fun analyzeBook(text: String, blocks: List<DocumentBlock>): Structure {
    val declared = blocks.filter { it.type == DocumentBlockType.HEADING }
    val headings = if (declared.isEmpty()) emptyList() else readerChapters(text, declared)
    val part = Regex("^(часть|part) ", RegexOption.IGNORE_CASE)
    val nested = Regex("""^(подглава|section|раздел) |^\S+ +\d+\.\d""", RegexOption.IGNORE_CASE)
    val hasParts = Regex("(?m)^(часть|part) +", RegexOption.IGNORE_CASE).containsMatchIn(text)
    val inferred = headingLine.findAll(text).take(4000).map {
        val name = it.groupValues[1].trim()
        val level = when {
            part.containsMatchIn(name) -> 1
            nested.containsMatchIn(name) -> if (hasParts) 3 else 2
            hasParts -> 2
            else -> 1
        }
        ReaderChapter(name, it.groups[1]!!.range.first, level)
    }.toList()
    val candidates = (headings + inferred).distinctBy { it.offset }.sortedBy { it.offset }
    val labels = contentsLabel.findAll(text).take(50).map { it.range.last }.toList()
    fun identity(title: String) = (chapterPrefix.find(title)?.value ?: title).lowercase()
    val entries = contentsLabel.findAll(text).take(50).map {
        ReaderChapter(it.value.trim(), it.range.first, 0)
    }.toMutableList()
    val actual = headings.map { it.offset }.toSet()
    val prose = Regex("""^\S+\s+(?:\d+(?:\.\d+)*|[IVXLCDMivxlcdm]+|\p{L}+)\s+\p{Ll}""")
    val plausible = candidates.filter { it.offset in actual || !prose.containsMatchIn(it.title) }
    // Chapter numbering may restart in each part. Use the textual part key
    // so a front-matter copy and its real destination still match.
    var section = ""
    val keys = plausible.map { chapter ->
        val id = identity(chapter.title)
        if (part.containsMatchIn(chapter.title)) {
            section = id
            "" to id
        } else section to id
    }
    val lastHeading = plausible.indices.associate { keys[it] to plausible[it].offset }
    val retained = plausible.filterIndexed { index, chapter ->
        val title = chapter.title
        val nearLabel = labels.any { chapter.offset - it in 1..4000 }
        val next = plausible.getOrNull(index + 1)?.offset ?: text.length
        val shortGap = next - chapter.offset - title.length < 45
        val repeated = (nearLabel || shortGap && chapter.offset !in actual) &&
            lastHeading.getValue(keys[index]) > chapter.offset
        val leader = pageLeader.containsMatchIn(title)
        if (nearLabel && (repeated || leader)) entries += chapter
        !leader && !contentsLabel.matches(title) && !repeated
    }
    val numbers = retained.mapNotNull { numberLabel.find(it.title)?.groupValues?.get(2)?.toIntOrNull() }
    val sequential = numbers.zipWithNext().any { (a, b) -> b == a + 1 }
    val suggestions = spacing.findAll(text).take(30).map {
        Suggestion(it.range.first, it.value, it.value.replace("\u00ad", "").replace(Regex(" +"), " "))
    }.toList()
    return Structure(retained, candidates.size - retained.size, suggestions, headings.isEmpty() && !sequential, entries)
}

internal val chapterPrefix = Regex("""^(?:глава|часть|подглава|раздел|chapter|part|section) +\d+(?:\.\d+)*""", RegexOption.IGNORE_CASE)
