package com.openreader

/** A half-open character range in the imported book text. */
internal data class TextRange(val start: Int, val end: Int)

/** Normalized text and its preserved italic spans. */
internal data class NormalizedBookText(
    val text: String,
    val italicRanges: List<TextRange>
)

/**
 * Normalize paragraph separators without losing formatting offsets.
 * Blank lines (including lines containing only spaces/tabs) collapse to one
 * paragraph boundary so source markup cannot introduce artificial vertical gaps.
 */
internal fun normalizeBookText(source: String, ranges: List<TextRange>): NormalizedBookText {
    val offsetMap = IntArray(source.length + 1)
    val output = StringBuilder(source.length)
    var index = 0

    fun isLineBreak(char: Char): Boolean =
        char == '\n' || char == '\r' || char == '\u2028' || char == '\u2029'

    while (index < source.length) {
        val char = source[index]
        if (output.isEmpty() && (char.isWhitespace() || isLineBreak(char))) {
            offsetMap[index] = output.length
            index++
            offsetMap[index] = output.length
            continue
        }

        if (isLineBreak(char)) {
            val start = index
            var scan = index
            while (scan < source.length) {
                if (isLineBreak(source[scan])) {
                    scan++
                    continue
                }
                if (source[scan] == ' ' || source[scan] == '\t') {
                    var whitespaceEnd = scan
                    while (whitespaceEnd < source.length &&
                        (source[whitespaceEnd] == ' ' || source[whitespaceEnd] == '\t')) {
                        whitespaceEnd++
                    }
                    if (whitespaceEnd < source.length && isLineBreak(source[whitespaceEnd])) {
                        scan = whitespaceEnd
                        continue
                    }
                }
                break
            }
            val outputStart = output.length
            output.append('\n')
            for (position in start until scan) offsetMap[position] = outputStart
            index = scan
            offsetMap[index] = output.length
            continue
        }

        offsetMap[index] = output.length
        output.append(char)
        index++
        offsetMap[index] = output.length
    }

    while (output.isNotEmpty() && output.last().isWhitespace()) output.setLength(output.length - 1)
    val finalLength = output.length
    val normalizedRanges = ranges.mapNotNull { range ->
        val start = offsetMap[range.start.coerceIn(0, source.length)].coerceIn(0, finalLength)
        val end = offsetMap[range.end.coerceIn(0, source.length)].coerceIn(0, finalLength)
        if (end > start) TextRange(start, end) else null
    }.distinct().sortedBy { it.start }

    return NormalizedBookText(output.toString(), normalizedRanges)
}

/** Shared text representation used by format importers and the reading engine. */
internal data class ReadingDocument(
    val text: String,
    val title: String = "",
    val author: String = "",
    val sourceFormat: String = "txt",
    val italicRanges: List<TextRange> = emptyList()
)
