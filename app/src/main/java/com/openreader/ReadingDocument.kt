package com.openreader

/** A half-open character range in the imported book text. */
internal data class TextRange(val start: Int, val end: Int)

/** Normalized text and its preserved italic spans. */
internal data class NormalizedBookText(
    val text: String,
    val italicRanges: List<TextRange>
)

/**
 * Normalize whitespace without losing the source offsets of formatting spans.
 * Leading/trailing whitespace is trimmed and runs of 3+ newlines become 2.
 */
internal fun normalizeBookText(source: String, ranges: List<TextRange>): NormalizedBookText {
    val offsetMap = IntArray(source.length + 1)
    val output = StringBuilder(source.length)
    var index = 0

    while (index < source.length) {
        val char = source[index]
        if (output.isEmpty() && char.isWhitespace()) {
            offsetMap[index] = output.length
            index++
            offsetMap[index] = output.length
            continue
        }

        if (char == ' ' || char == '\t' || char == '\r') {
            var end = index
            while (end < source.length && source[end] in charArrayOf(' ', '\t', '\r')) end++
            if (end < source.length && source[end] == '\n') {
                // Skip spaces/CR before a line feed, but keep the line feed itself.
                // CRLF is the normal Windows TXT line ending and must remain a paragraph boundary.
                while (index < end) {
                    offsetMap[index] = output.length
                    index++
                }
                continue
            }
        }

        if (char == '\n') {
            val start = index
            while (index < source.length && source[index] == '\n') index++
            val count = index - start
            // Paragraphs are separated by a single line break; an extra blank line
            // must not become vertical paragraph spacing in the reader.
            val kept = if (count > 0) 1 else 0
            val outputStart = output.length
            for (step in 0 until count) {
                offsetMap[start + step] = outputStart + step.coerceAtMost(kept)
            }
            repeat(kept) { output.append('\n') }
            offsetMap[index] = output.length
        } else {
            offsetMap[index] = output.length
            output.append(char)
            index++
            offsetMap[index] = output.length
        }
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
