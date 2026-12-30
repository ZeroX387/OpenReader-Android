package com.openreader

internal data class Structure(val chapters: List<ReaderChapter>, val entries: List<ReaderChapter>)

private val headingLine = Regex(
    """^[ \t]*((?:глава|часть|подглава|раздел|chapter|part|section)[ \t]+(?:\d+(?:\.\d+)*|[ivxlcdm]+|один|два|три|первая|вторая|третья)(?:(?![\p{L}\p{N}])|(?<=\d)(?=\p{L}))[^\n]{0,90})[ \t]*$""",
    setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)
)
private val contentsLabel = Regex("""(?m)^[ \t]*(оглавление|содержание|contents|table of contents)[ \t]*$""", RegexOption.IGNORE_CASE)
private val pageLeader = Regex("""(?:\.{2,}|…+|\s{2,})\s*\d+\s*$""")

private val numberedChapter = Regex("""^(?:глава|chapter)\s+(\d{1,8})(?![.\d])""", RegexOption.IGNORE_CASE)
private val prefaceHeading = Regex(
    """^(?:nota\s+bene|предисловие(?:\s+(?:переводчика|автора|редактора))?|от переводчика|preface|translator['’]s (?:note|preface))[\s.:!]*$""",
    RegexOption.IGNORE_CASE
)

/** A consecutive run of empty headings may end immediately before unmarked front matter. */
private fun listTails(text: String, chapters: List<ReaderChapter>): Set<Int> {
    val numbers = chapters.map { numberedChapter.find(it.title)?.groupValues?.get(1)?.toIntOrNull() }
    val lengths = chapters.mapIndexed { i, chapter ->
        val end = chapters.getOrNull(i + 1)?.offset ?: text.length
        val start = text.indexOf('\n', chapter.offset)
        if (start < 0 || start >= end) 0 else {
            var first = start + 1
            while (first < end && text[first].isWhitespace()) first++
            end - first
        }
    }
    val samples = lengths.indices.filter { i ->
        val number = numbers[i] ?: return@filter false
        lengths[i] > 0 && !pageLeader.containsMatchIn(chapters[i].title) &&
            (numbers.getOrNull(i - 1) == number - 1 || numbers.getOrNull(i + 1) == number + 1)
    }.map { lengths[it] }.sorted()
    val median = samples.takeIf { it.size >= 3 }?.get(samples.size / 2)
    var run = 1
    val tails = mutableSetOf<Int>()
    for (i in 1 until chapters.size) {
        val number = numbers[i]
        run = if (number != null && numbers[i - 1] == number - 1 && lengths[i - 1] == 0) run + 1 else 1
        if (number == null || run < 3 || lengths[i] == 0) continue
        val start = text.indexOf('\n', chapters[i].offset) + 1
        val end = minOf(chapters.getOrNull(i + 1)?.offset ?: text.length, start + 2048)
        val intro = text.substring(start, end).lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(5).toList()
        val reset = numbers.getOrNull(i + 1)?.let { it < number } == true
        val briefNote = median != null && lengths[i] < median / 3 &&
            intro.any { "https://" in it || "http://" in it }
        if (intro.take(2).any(prefaceHeading::matches) || (reset && briefNote)) tails += i
    }
    return tails
}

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
    val tails = listTails(text, plausible)
    val navigation = ArrayDeque<ReaderChapter>()
    val pageSuffix = Regex("""\s+\d{1,5}$""")
    val numberedRow = Regex("""^(?:\d+|[IVXLCDM]+)[.)]\s+""")
    for (index in plausible.indices.reversed()) {
        val chapter = plausible[index]
        val title = chapter.title
        val nearLabel = labels.any { chapter.offset - it in 1..4000 }
        val next = plausible.getOrNull(index + 1)
        val end = next?.offset ?: text.length
        val start = text.indexOf('\n', chapter.offset).let { if (it < 0) text.length else it + 1 }
        val lines = if (start >= end) emptyList() else text.substring(start, minOf(end, start + 4096))
            .lineSequence().map { it.trim() }.filter { line ->
                line.any(Char::isLetter) && !contentsLabel.matches(line) &&
                    !pageLeader.containsMatchIn(line) && !numberedRow.containsMatchIn(line)
            }.take(3).toList()
        val repeated = lastHeading.getValue(keys[index]) > chapter.offset
        val dense = lines.size <= 1 && end - start < 60 && lines.none { it.last() in ".!?…»" }
        val leader = pageLeader.containsMatchIn(title) ||
            (pageSuffix.containsMatchIn(title) && chapterPrefix.find(title)?.value != title && (dense || nearLabel))
        val parent = next != null && navigation.firstOrNull() == next && next.level > chapter.level
        val listing = index in tails || leader || contentsLabel.matches(title) || repeated && dense && (nearLabel || chapter.offset !in actual)
        if (!listing && (lines.isNotEmpty() || parent)) navigation.addFirst(chapter)
        else if (!contentsLabel.matches(title) && (nearLabel || leader || repeated || index in tails)) entries += chapter
    }
    entries.sortBy { it.offset }
    val retained = navigation.toList()
    return Structure(restoreTaggedHeadings(text, retained), entries)
}

internal val chapterPrefix = Regex("""^(?:глава|часть|подглава|раздел|chapter|part|section) +\d+(?:\.\d+)*""", RegexOption.IGNORE_CASE)

// Recover a single tagged paragraph only between consecutive, verified neighbours.
// Retain the full original heading and point to its start, including the label.
private val taggedHeading = Regex(
    """(?m)^[ \t]*(\p{Lu}{2,5}[ \t]+(?:Глава|Chapter)[ \t]+(\d{1,8})(?!\d)[^\r\n]{0,80})$"""
)
private fun restoreTaggedHeadings(text: String, chapters: List<ReaderChapter>): List<ReaderChapter> {
    fun number(c: ReaderChapter) = numberedChapter.find(c.title)?.groupValues?.get(1)?.toIntOrNull()
    val result = ArrayList<ReaderChapter>(chapters.size)
    for ((i, current) in chapters.withIndex()) {
        result.add(current)
        val next = chapters.getOrNull(i+1) ?: continue
        val missing = (number(current) ?: continue) + 1
        if (next.level != current.level || number(next) != missing + 1) continue
        val start = text.indexOf('\n', current.offset) + 1
        if (start !in 1 until next.offset) continue
        val between = text.substring(start, next.offset)
        val match = taggedHeading.findAll(between).singleOrNull() ?: continue
        if (match.groupValues[2].toIntOrNull() != missing || pageLeader.containsMatchIn(match.value)) continue
        if (between.take(match.range.first).none(Char::isLetter) ||
            between.drop(match.range.last + 1).none(Char::isLetter)) continue
        result.add(ReaderChapter(match.groupValues[1].trimEnd(), start + match.groups[1]!!.range.first, current.level))
    }
    return result
}
