package com.openreader

/** A half-open character range in the imported book text. */
internal data class TextRange(val start: Int, val end: Int)

/** Semantic kinds understood by the common document model. */
internal enum class DocumentBlockType {
    PARAGRAPH,
    HEADING,
    LIST_ITEM,
    BLOCK_QUOTE,
    TABLE,
    IMAGE,
    PAGE_BREAK
}

/** A block points into the normalized text; resource-only blocks may have an empty range. */
internal data class DocumentBlock(
    val type: DocumentBlockType,
    val range: TextRange,
    val level: Int = 0,
    val marker: String? = null,
    val resourceId: String? = null
)

/** Inline formatting is represented independently from the text itself. */
internal data class InlineStyleRange(
    val range: TextRange,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikeThrough: Boolean = false,
    val link: String? = null
)

/** Resource metadata only; large binary payloads stay in the source/cache layer. */
internal data class DocumentResource(
    val id: String,
    val mediaType: String,
    val cacheKey: String
)

/** Normalized text and its preserved italic spans. */
internal data class NormalizedBookText(
    val text: String,
    val italicRanges: List<TextRange>,
    internal val offsetMap: IntArray = intArrayOf()
)

/** Split plain text into paragraph blocks without changing its character offsets. */
internal fun paragraphBlocks(text: String): List<DocumentBlock> {
    if (text.isEmpty()) return emptyList()
    val blocks = mutableListOf<DocumentBlock>()
    var start = 0
    while (start < text.length) {
        var end = text.indexOf('\n', start)
        if (end < 0) end = text.length
        while (start < end && text[start].isWhitespace()) start++
        var contentEnd = end
        while (contentEnd > start && text[contentEnd - 1].isWhitespace()) contentEnd--
        if (contentEnd > start) {
            blocks += DocumentBlock(
                type = DocumentBlockType.PARAGRAPH,
                range = TextRange(start, contentEnd)
            )
        }
        start = end + 1
    }
    return blocks
}

/**
 * Shared normalized representation used by every flowing-format importer.
 * Defaults keep existing importer call sites and old text/style caches compatible.
 */
internal data class ReadingDocument(
    val text: String,
    val title: String = "",
    val author: String = "",
    val sourceFormat: String = "txt",
    val italicRanges: List<TextRange> = emptyList(),
    val blocks: List<DocumentBlock> = paragraphBlocks(text),
    val styles: List<InlineStyleRange> = italicRanges.map {
        InlineStyleRange(range = it, italic = true)
    },
    val resources: List<DocumentResource> = emptyList()
) {
    /** Clamp importer-provided offsets to the final text and discard invalid metadata. */
    fun validated(): ReadingDocument {
        fun validRange(range: TextRange): TextRange? {
            val start = range.start.coerceIn(0, text.length)
            val end = range.end.coerceIn(0, text.length)
            return if (end > start) TextRange(start, end) else null
        }

        val safeItalic = italicRanges.mapNotNull(::validRange).distinct().sortedBy { it.start }
        val safeStyles = styles.mapNotNull { style ->
            validRange(style.range)?.let { style.copy(range = it) }
        }
        val safeBlocks = blocks.mapNotNull { block ->
            val range = validRange(block.range)
            if (range != null || (block.type == DocumentBlockType.IMAGE && !block.resourceId.isNullOrBlank())) {
                val point = block.range.start.coerceIn(0, text.length)
                block.copy(range = range ?: TextRange(point, point))
            } else null
        }
        val safeResources = resources.filter {
            it.id.isNotBlank() && it.mediaType.isNotBlank() && it.cacheKey.isNotBlank()
        }.distinctBy { it.id }
        return copy(
            italicRanges = safeItalic,
            styles = safeStyles,
            blocks = safeBlocks,
            resources = safeResources
        )
    }
}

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
        if (output.isEmpty() && isLineBreak(char)) {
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

    return NormalizedBookText(output.toString(), normalizedRanges, offsetMap)
}

/**
 * Normalize the text once and remap every semantic range through the same offset
 * map. This prevents importer styles and block boundaries from drifting when
 * repeated paragraph separators are collapsed.
 */
internal fun normalizeReadingDocument(document: ReadingDocument): ReadingDocument {
    // Importers often pass an already normalized document through this shared
    // stage again. Avoid a second character map and metadata remapping in that case.
    if (hasCanonicalBreaks(document.text)) return document.validated()
    val normalized = normalizeBookText(document.text, document.italicRanges)
    val map = normalized.offsetMap

    fun remap(range: TextRange): TextRange? {
        if (map.isEmpty()) return null
        val startIndex = range.start.coerceIn(0, map.lastIndex)
        val endIndex = range.end.coerceIn(0, map.lastIndex)
        val start = map[startIndex].coerceIn(0, normalized.text.length)
        val end = map[endIndex].coerceIn(0, normalized.text.length)
        return if (end > start) TextRange(start, end) else null
    }

    val mappedStyles = document.styles.mapNotNull { style ->
        remap(style.range)?.let { style.copy(range = it) }
    }
    val mappedBlocks = document.blocks.mapNotNull { block ->
        val range = remap(block.range)
        when {
            range != null -> block.copy(range = range)
            block.type == DocumentBlockType.IMAGE && !block.resourceId.isNullOrBlank() -> {
                val pointIndex = block.range.start.coerceIn(0, map.lastIndex)
                val point = map[pointIndex].coerceIn(0, normalized.text.length)
                block.copy(range = TextRange(point, point))
            }
            else -> null
        }
    }

    return document.copy(
        text = normalized.text,
        italicRanges = normalized.italicRanges,
        styles = mappedStyles,
        blocks = mappedBlocks
    ).validated()
}

internal fun hasCanonicalBreaks(text: String): Boolean {
    if (text.isEmpty()) return true
    if (text.first() == '\n' || text.last().isWhitespace()) return false
    var afterBreak = false
    for (c in text) {
        when (c) {
            '\r', '\u2028', '\u2029' -> return false
            '\n' -> {
                if (afterBreak) return false
                afterBreak = true
            }
            ' ', '\t' -> Unit
            else -> afterBreak = false
        }
    }
    return true
}
