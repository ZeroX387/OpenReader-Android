package com.openreader

/** Split large documents into bounded layouts, preferring paragraph boundaries. */
internal fun readerLayoutChunks(text: String, maxChars: Int = 12_000): List<TextRange> {
    require(maxChars >= 2)
    if (text.isEmpty()) return emptyList()
    val chunks = mutableListOf<TextRange>()
    var start = 0
    while (start < text.length) {
        val limit = (start.toLong() + maxChars).coerceAtMost(text.length.toLong()).toInt()
        var end = limit
        if (limit < text.length) {
            var newline = limit - 1
            while (newline >= start + maxChars / 2 && text[newline] != '\n') newline--
            if (newline >= start + maxChars / 2) {
                end = newline + 1
            } else {
                // Avoid splitting UTF-16 surrogate pairs or words when possible.
                var space = limit - 1
                while (space > start + maxChars / 2 && !text[space].isWhitespace()) space--
                if (text[space].isWhitespace()) end = space + 1
                if (end < text.length && Character.isHighSurrogate(text[end - 1]) &&
                    Character.isLowSurrogate(text[end])) end--
            }
        }
        chunks += TextRange(start, end)
        start = end
    }
    return chunks
}

/** A line measured with natural word spacing. */
internal data class ReaderNaturalLine(val start: Int, val end: Int, val right: Float)

/** Keep paragraphs with overly stretched word spaces left aligned. */
internal fun readerLeftAlignedParagraphs(
    text: String,
    lines: List<ReaderNaturalLine>,
    width: Float
): List<TextRange> {
    if (width <= 0f || text.isEmpty()) return emptyList()
    val result = linkedSetOf<TextRange>()
    for (line in lines) {
        val start = line.start.coerceIn(0, text.length)
        val end = line.end.coerceIn(start, text.length)
        if (end <= start || end == text.length || text[end - 1] == '\n' || text[end] == '\n') continue
        val remaining = (width - line.right).coerceAtLeast(0f)
        if (remaining <= width * 0.04f) continue
        var gaps = 0
        for (i in start + 1 until end - 1) {
            if (text[i] == ' ' && !text[i - 1].isWhitespace() && !text[i + 1].isWhitespace()) gaps++
        }
        // A moderately short wrap in ordinary prose must not cancel justification
        // for the entire paragraph. Reserve the fallback for extreme sparse wraps.
        if (gaps in 1..2 && remaining > width * 0.30f && remaining / gaps > width * 0.15f) {
            val paragraphStart = if (start == 0) 0 else text.lastIndexOf('\n', start - 1) + 1
            val newline = text.indexOf('\n', start)
            result += TextRange(paragraphStart, if (newline < 0) text.length else newline + 1)
        }
    }
    return result.toList()
}

/** Paragraphs normally arrive in reading order. Keep nested or unsorted blocks
 * in their original order, falling back to the full overlap check for them. */
internal class ReaderBlockIndex(private val blocks: List<DocumentBlock>) {
    private val ordered = (1 until blocks.size).all {
        blocks[it - 1].range.end <= blocks[it].range.start
    }

    fun overlapping(chunk: TextRange): List<DocumentBlock> {
        if (!ordered) return blocks.filter { it.range.start < chunk.end && it.range.end > chunk.start }
        var low = 0
        var high = blocks.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (blocks[mid].range.end <= chunk.start) low = mid + 1 else high = mid
        }
        var end = low
        while (end < blocks.size && blocks[end].range.start < chunk.end) end++
        return blocks.subList(low, end)
    }
}
