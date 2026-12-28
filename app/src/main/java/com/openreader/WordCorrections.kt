package com.openreader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** A per-book overlay. The imported/cached source text is never modified. */
internal data class WordCorrection(val original: String, val replacement: String, val position: Int = -1, val scope: String = "global")

private fun correctionFile(context: Context, bookUri: String): File {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(bookUri.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    val directory = File(context.filesDir, "word_corrections").apply { mkdirs() }
    return File(directory, "$digest.json")
}

/** Collection-level global rules. These are overlays too; source book files stay untouched. */
private fun collectionCorrectionFile(context: Context, collectionName: String): File {
    val key = collectionName.trim().lowercase(java.util.Locale.ROOT)
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(key.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    val directory = File(context.filesDir, "collection_word_corrections").apply { mkdirs() }
    return File(directory, "$digest.json")
}

internal fun loadCollectionWordCorrections(context: Context, collectionName: String): List<WordCorrection> = try {
    if (collectionName.isBlank()) emptyList() else {
        val file = collectionCorrectionFile(context, collectionName)
        if (!file.isFile) emptyList() else {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val original = item.optString("original")
                val replacement = item.optString("replacement")
                if (original.isBlank() || replacement.isBlank()) null
                else WordCorrection(original, replacement, -1, "global")
            }
        }
    }
} catch (_: Exception) {
    emptyList()
}

internal fun saveCollectionWordCorrections(
    context: Context,
    collectionName: String,
    corrections: List<WordCorrection>
) {
    if (collectionName.isBlank()) return
    val array = JSONArray()
    corrections.filter { it.scope != "local" }.forEach { correction ->
        array.put(JSONObject()
            .put("original", correction.original)
            .put("replacement", correction.replacement)
            .put("scope", "global"))
    }
    val target = collectionCorrectionFile(context, collectionName)
    val temporary = File(target.parentFile, target.name + ".tmp")
    try {
        temporary.writeText(array.toString(), Charsets.UTF_8)
        if (!temporary.renameTo(target)) {
            target.writeText(array.toString(), Charsets.UTF_8)
            temporary.delete()
        }
    } catch (_: Exception) {
        temporary.delete()
        throw IllegalStateException("Не удалось сохранить исправления коллекции.")
    }
}

/** Seed a collection with global rules from a book being assigned to it. */
internal fun addBookGlobalCorrectionsToCollection(
    context: Context,
    bookUri: String,
    collectionName: String
) {
    if (collectionName.isBlank()) return
    val existing = loadCollectionWordCorrections(context, collectionName).toMutableList()
    loadWordCorrections(context, bookUri).filter { it.scope != "local" }.forEach { correction ->
        val index = existing.indexOfFirst { it.original.equals(correction.original, ignoreCase = true) }
        if (index >= 0) existing[index] = correction.copy(position = -1, scope = "global")
        else existing.add(correction.copy(position = -1, scope = "global"))
    }
    saveCollectionWordCorrections(context, collectionName, existing)
}

/** A global correction made inside a collection becomes a reusable collection rule. */
internal fun saveGlobalCorrectionToCollection(
    context: Context,
    collectionName: String,
    correction: WordCorrection
) {
    if (collectionName.isBlank() || correction.scope == "local") return
    val existing = loadCollectionWordCorrections(context, collectionName).toMutableList()
    val index = existing.indexOfFirst { it.original.equals(correction.original, ignoreCase = true) }
    if (index >= 0) existing[index] = correction.copy(position = -1, scope = "global")
    else existing.add(correction.copy(position = -1, scope = "global"))
    saveCollectionWordCorrections(context, collectionName, existing)
}

internal fun removeCollectionGlobalCorrection(
    context: Context,
    collectionName: String,
    original: String
) {
    if (collectionName.isBlank()) return
    val remaining = loadCollectionWordCorrections(context, collectionName)
        .filterNot { it.original.equals(original, ignoreCase = true) }
    saveCollectionWordCorrections(context, collectionName, remaining)
}

internal fun loadWordCorrections(context: Context, bookUri: String): List<WordCorrection> = try {
    val file = correctionFile(context, bookUri)
    if (!file.isFile) emptyList() else {
        val array = JSONArray(file.readText(Charsets.UTF_8))
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val original = item.optString("original")
            val replacement = item.optString("replacement")
            val position = item.optInt("position", -1)
            val scope = item.optString("scope", "global")
            if (original.isBlank() || replacement.isBlank()) null
            else WordCorrection(original, replacement, position, scope)
        }
    }
} catch (_: Exception) {
    emptyList()
}

internal fun saveWordCorrections(
    context: Context,
    bookUri: String,
    corrections: List<WordCorrection>
) {
    val array = JSONArray()
    corrections.forEach { correction ->
        array.put(JSONObject()
            .put("original", correction.original)
            .put("replacement", correction.replacement)
            .put("position", correction.position)
            .put("scope", correction.scope))
    }
    val target = correctionFile(context, bookUri)
    val temporary = File(target.parentFile, target.name + ".tmp")
    try {
        temporary.writeText(array.toString(), Charsets.UTF_8)
        if (!temporary.renameTo(target)) {
            target.writeText(array.toString(), Charsets.UTF_8)
            temporary.delete()
        }
    } catch (_: Exception) {
        temporary.delete()
        throw IllegalStateException("Не удалось сохранить исправления книги.")
    }
}

internal fun deleteWordCorrections(context: Context, bookUri: String) {
    try {
        correctionFile(context, bookUri).delete()
    } catch (_: Exception) {
        // Removing a book from the library must not fail because cleanup failed.
    }
}

private fun wholeWordRegex(word: String): Regex = Regex(
    "(?<![\\p{L}\\p{N}_])${Regex.escape(word)}(?![\\p{L}\\p{N}_])",
    RegexOption.IGNORE_CASE
)

internal fun countWholeWordOccurrences(text: String, word: String): Int =
    if (word.isBlank()) 0 else wholeWordRegex(word).findAll(text).count()

private fun matchCase(source: String, replacement: String): String = when {
    source.isNotEmpty() && source == source.uppercase() -> replacement.uppercase()
    source.isNotEmpty() && source == source.lowercase() -> replacement.lowercase()
    source.firstOrNull()?.isUpperCase() == true ->
        replacement.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    else -> replacement
}

internal fun replaceWholeWord(text: String, oldWord: String, newWord: String): String {
    if (oldWord.isBlank() || newWord.isBlank()) return text
    return wholeWordRegex(oldWord).replace(text) { match ->
        matchCase(match.value, newWord)
    }
}

/** Replace whole words while remapping preserved formatting offsets. */
internal fun replaceWholeWordWithRanges(
    text: String,
    oldWord: String,
    newWord: String,
    ranges: List<TextRange>
): Pair<String, List<TextRange>> {
    if (oldWord.isBlank() || newWord.isBlank()) return text to ranges
    val matches = wholeWordRegex(oldWord).findAll(text).iterator()
    if (!matches.hasNext()) return text to ranges

    val output = StringBuilder(text.length)
    val offsetMap = IntArray(text.length + 1)
    var cursor = 0
    for (match in matches) {
        val start = match.range.first
        val endExclusive = match.range.last + 1
        while (cursor < start) {
            offsetMap[cursor] = output.length
            output.append(text[cursor])
            cursor++
            offsetMap[cursor] = output.length
        }
        val replacement = matchCase(match.value, newWord)
        val outputStart = output.length
        val oldLength = endExclusive - start
        for (index in start..endExclusive) {
            offsetMap[index] = outputStart +
                ((index - start).toLong() * replacement.length / oldLength).toInt()
        }
        output.append(replacement)
        cursor = endExclusive
        offsetMap[cursor] = output.length
    }
    while (cursor < text.length) {
        offsetMap[cursor] = output.length
        output.append(text[cursor])
        cursor++
        offsetMap[cursor] = output.length
    }

    val adjusted = ranges.map { range ->
        val start = offsetMap[range.start.coerceIn(0, text.length)]
        val end = offsetMap[range.end.coerceIn(0, text.length)]
        // Callers zip ranges with styles and blocks by index, even after contraction.
        TextRange(start, end.coerceAtLeast(start))
    }
    return output.toString() to adjusted
}


/** Replace exactly one occurrence selected by its character position. */
internal fun replaceWordAtPositionWithRanges(
    text: String,
    oldWord: String,
    newWord: String,
    position: Int,
    ranges: List<TextRange>
): Pair<String, List<TextRange>> {
    if (oldWord.isBlank() || newWord.isBlank() || text.isEmpty()) return text to ranges
    // Search only the original tolerance window. Transparent bounds let the
    // lookarounds check actual word boundaries even at the edges of the window.
    val at = position.coerceIn(0, text.length)
    val radius = oldWord.length + 2
    val matcher = wholeWordRegex(oldWord).toPattern().matcher(text)
        .region((at - radius).coerceAtLeast(0), (at + radius + oldWord.length).coerceAtMost(text.length))
        .useTransparentBounds(true)
    var start = -1
    while (matcher.find()) {
        if (at in matcher.start() until matcher.end()) {
            start = matcher.start()
            break
        }
        if (start < 0 || kotlin.math.abs(matcher.start() - at) < kotlin.math.abs(start - at)) {
            start = matcher.start()
        }
    }
    if (start < 0) return text to ranges
    val end = start + oldWord.length
    val replacement = matchCase(text.substring(start, end), newWord)
    val delta = replacement.length - oldWord.length
    val updated = text.replaceRange(start, end, replacement)
    fun mapOffset(point: Int): Int = when {
        point <= start -> point
        point >= end -> point + delta
        else -> start + ((point - start).toLong() * replacement.length / oldWord.length).toInt()
    }
    return updated to ranges.map { TextRange(mapOffset(it.start), mapOffset(it.end)) }
}

internal fun applyWordCorrectionsWithRanges(
    context: Context,
    bookUri: String,
    sourceText: String,
    sourceRanges: List<TextRange>,
    collectionName: String = ""
): Pair<String, List<TextRange>> {
    val collectionRules = loadCollectionWordCorrections(context, collectionName)
    val bookRules = loadWordCorrections(context, bookUri)
    // An explicit book-level global rule wins over a collection rule for the same source word.
    val effectiveRules = collectionRules.filterNot { collectionRule ->
        bookRules.any { it.scope != "local" && it.original.equals(collectionRule.original, ignoreCase = true) }
    } + bookRules
    return effectiveRules.fold(sourceText to sourceRanges) { (text, ranges), correction ->
        if (correction.scope == "local" && correction.position >= 0)
            replaceWordAtPositionWithRanges(text, correction.original, correction.replacement, correction.position, ranges)
        else replaceWholeWordWithRanges(text, correction.original, correction.replacement, ranges)
    }
}

/** Apply the same correction overlay to text, inline styles and semantic block offsets. */
internal data class CorrectedReadingDocument(
    val text: String,
    val styles: List<InlineStyleRange>,
    val blocks: List<DocumentBlock>
)

internal fun applyWordCorrectionsToDocument(
    context: Context,
    bookUri: String,
    source: ReadingDocument,
    collectionName: String = ""
): CorrectedReadingDocument {
    val collectionRules = loadCollectionWordCorrections(context, collectionName)
    val bookRules = loadWordCorrections(context, bookUri)
    val effectiveRules = collectionRules.filterNot { collectionRule ->
        bookRules.any { it.scope != "local" && it.original.equals(collectionRule.original, ignoreCase = true) }
    } + bookRules

    var text = source.text
    var styles = source.styles
    var blocks = source.blocks
    effectiveRules.forEach { correction ->
        val ranges = styles.map { it.range } + blocks.map { it.range }
        val mapped = if (correction.scope == "local" && correction.position >= 0) {
            replaceWordAtPositionWithRanges(
                text, correction.original, correction.replacement, correction.position, ranges
            )
        } else {
            replaceWholeWordWithRanges(text, correction.original, correction.replacement, ranges)
        }
        text = mapped.first
        val styleCount = styles.size
        styles = styles.mapIndexed { index, style ->
            style.copy(range = mapped.second[index])
        }
        blocks = blocks.mapIndexed { index, block ->
            block.copy(range = mapped.second[styleCount + index])
        }
    }
    return CorrectedReadingDocument(text, styles, blocks)
}

internal fun applyWordCorrectionsWithStyles(
    context: Context,
    bookUri: String,
    sourceText: String,
    sourceStyles: List<InlineStyleRange>,
    collectionName: String = ""
): Pair<String, List<InlineStyleRange>> {
    val collectionRules = loadCollectionWordCorrections(context, collectionName)
    val bookRules = loadWordCorrections(context, bookUri)
    val effectiveRules = collectionRules.filterNot { collectionRule ->
        bookRules.any { it.scope != "local" && it.original.equals(collectionRule.original, ignoreCase = true) }
    } + bookRules

    var text = sourceText
    var styles = sourceStyles
    effectiveRules.forEach { correction ->
        val ranges = styles.map { it.range }
        val mapped = if (correction.scope == "local" && correction.position >= 0) {
            replaceWordAtPositionWithRanges(
                text, correction.original, correction.replacement, correction.position, ranges
            )
        } else {
            replaceWholeWordWithRanges(text, correction.original, correction.replacement, ranges)
        }
        text = mapped.first
        styles = styles.zip(mapped.second).map { (style, range) -> style.copy(range = range) }
    }
    return text to styles
}

internal fun applyWordCorrections(
    context: Context,
    bookUri: String,
    sourceText: String,
    collectionName: String = ""
): String {
    val collectionRules = loadCollectionWordCorrections(context, collectionName)
    val bookRules = loadWordCorrections(context, bookUri)
    val effectiveRules = collectionRules.filterNot { collectionRule ->
        bookRules.any { it.scope != "local" && it.original.equals(collectionRule.original, ignoreCase = true) }
    } + bookRules
    return effectiveRules.fold(sourceText) { text, correction ->
        if (correction.scope == "local" && correction.position >= 0)
            replaceWordAtPositionWithRanges(text, correction.original, correction.replacement, correction.position, emptyList()).first
        else replaceWholeWord(text, correction.original, correction.replacement)
    }
}

internal fun wordStartAt(text: String, offset: Int): Int {
    var start = offset.coerceIn(0, text.length)
    while (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '_')) start--
    return start
}

internal fun wordAt(text: String, offset: Int): String? {
    if (text.isEmpty() || offset !in text.indices) return null
    fun isWordCharacter(char: Char) = char.isLetterOrDigit() || char == '_'
    if (!isWordCharacter(text[offset])) return null
    val start = wordStartAt(text, offset)
    var end = offset + 1
    while (end < text.length && isWordCharacter(text[end])) end++
    return text.substring(start, end).takeIf { it.isNotBlank() }
}
