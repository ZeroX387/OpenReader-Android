package com.openreader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** A per-book overlay. The imported/cached source text is never modified. */
internal data class WordCorrection(val original: String, val replacement: String, val position: Int = -1, val scope: String = "global", val anchored: Boolean = true)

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
    // New shelves have exact names. Give a legacy case-folded file one stable owner.
    val legacy = File(directory, "$digest.json")
    val name = collectionName.trim()
    val exact = File(directory,"v2-" + digestId(name.byteInputStream()) + ".json")
    if (!exact.exists() && legacy.exists()) synchronized(WordCorrection::class.java) {
        val prefs = context.getSharedPreferences("openreader",0)
        val ownerKey = "legacy_rule_owner_$digest"
        val owner = prefs.getString(ownerKey,null) ?: (prefs.getStringSet("collections",emptySet())
            .orEmpty().filter { it.lowercase(java.util.Locale.ROOT) == key }.sorted().firstOrNull() ?: name)
        if (!prefs.contains(ownerKey)) prefs.edit().putString(ownerKey,owner).apply()
        if (owner == name && !exact.exists()) return legacy
    }
    return exact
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
            else WordCorrection(original, replacement, position, scope, item.optBoolean("anchored",false))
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
            .put("scope", correction.scope)
            .put("anchored",correction.anchored))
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

// Store changed spans only. An entry maps [source start,end) to [display start,end).
internal class EditOffsets {
    private var data = IntArray(32)
    private var used = 0
    fun add(a: Int,b: Int,c: Int,d: Int) {
        if (used == data.size) data = data.copyOf(used * 2)
        data[used++] = a
        data[used++] = b
        data[used++] = c
        data[used++] = d
    }
    private fun map(point: Int, from: Int, to: Int, snap: Boolean): Int {
        var lo = 0
        var hi = used / 4
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (data[mid*4+from] <= point) lo = mid + 1 else hi = mid
        }
        if (lo == 0) return point
        val k = (lo-1)*4
        val end = data[k+from+1]
        if (point >= end) return data[k+to+1] + (point-end)
        val start = data[k+from]
        val out = data[k+to]
        return if (snap) out else out + ((point-start).toLong()*(data[k+to+1]-out)/(end-start)).toInt()
    }
    fun original(point: Int, snap: Boolean = false) = map(point,2,0,snap)
    fun display(point: Int) = map(point,0,2,false)
}

internal data class CorrectedReadingDocument(
    val text: String, val styles: List<InlineStyleRange>, val blocks: List<DocumentBlock>,
    val offsets: EditOffsets = EditOffsets()
)

internal fun renderCorrections(source: ReadingDocument, book: List<WordCorrection>,
                               shelf: List<WordCorrection>): CorrectedReadingDocument {
    val rules = (shelf + book.filter { it.scope != "local" }).associateBy { it.original.lowercase() }
    val singles = book.filter { it.scope == "local" }.associateBy { it.position }
    if (rules.isEmpty() && singles.isEmpty()) return CorrectedReadingDocument(source.text,source.styles,source.blocks)
    val map = EditOffsets()
    val out = StringBuilder()
    var cursor = 0
    val text = source.text
    val matches = Regex("""[\p{L}\p{N}_]+""").toPattern().matcher(text)
    while (matches.find()) {
        val start = matches.start()
        if (rules.isEmpty() && start !in singles) continue
        val token = matches.group()
        val rule = singles[start]?.takeIf { it.original.equals(token,true) } ?: rules[token.lowercase()] ?: continue
        out.append(text,cursor,start)
        val before = out.length
        out.append(matchCase(token,rule.replacement))
        cursor = matches.end()
        map.add(start,cursor,before,out.length)
    }
    if (cursor == 0) return CorrectedReadingDocument(text,source.styles,source.blocks)
    out.append(text,cursor,text.length)
    fun remap(r: TextRange) = TextRange(map.display(r.start),map.display(r.end))
    return CorrectedReadingDocument(out.toString(),source.styles.map { it.copy(range=remap(it.range)) },
        source.blocks.map { it.copy(range=remap(it.range)) },map)
}

internal fun applyWordCorrectionsToDocument(context: Context, bookUri: String, source: ReadingDocument,
    collectionName: String = ""): CorrectedReadingDocument {
    val book = loadWordCorrections(context,bookUri)
    val shelf = loadCollectionWordCorrections(context,collectionName)
    val normalized = anchorLegacy(source,book,shelf)
    if (normalized != book) saveWordCorrections(context,bookUri,normalized)
    return renderCorrections(source,normalized,shelf)
}

// Older local positions referred to the displayed text at the time of the edit.
// Only migrate a rule when the original token can be verified at its source offset.
internal fun anchorLegacy(source: ReadingDocument, book: List<WordCorrection>,
                          shelf: List<WordCorrection>): List<WordCorrection> {
    if (book.none { !it.anchored && it.scope == "local" }) return book
    val result = mutableListOf<WordCorrection>()
    for (item in book) {
        if (item.anchored || item.scope != "local" || item.position < 0) {
            result += item
            continue
        }
        val prior = renderCorrections(source,result,shelf)
        val at = prior.offsets.original(item.position,true)
        val token = wordAt(source.text,at)
        result += when {
            token != null && wordStartAt(source.text,at) == at &&
                wordAt(prior.text,item.position).equals(item.original,true) -> item.copy(original=token,position=at,anchored=true)
            wordAt(source.text,item.position).equals(item.original,true) -> item.copy(anchored=true)
            else -> item
        }
    }
    return result
}

internal fun remapReaderPositions(prefs: android.content.SharedPreferences, uri: String,
                                 old: EditOffsets, next: EditOffsets) {
    val hash = uri.hashCode()
    fun point(pos: Int) = next.display(old.original(pos))
    val edit = prefs.edit()
    for (key in listOf("page_char_$hash","jump_$hash")) {
        val pos = prefs.getInt(key,-1)
        if (pos >= 0) edit.putInt(key,point(pos))
    }
    runCatching {
        val key = "bookmarks_$hash"
        val array = JSONArray(prefs.getString(key,null) ?: "[]")
        for (i in 0 until array.length()) array.put(i,point(array.getInt(i)))
        if (array.length()>0) edit.putString(key,array.toString())
    }
    runCatching {
        val key = "quotes_$hash"
        val array = JSONArray(prefs.getString(key,null) ?: "[]")
        for (i in 0 until array.length()) {
            val quote = array.getJSONObject(i)
            if (quote.has("position")) quote.put("position",point(quote.getInt("position")))
        }
        if (array.length()>0) edit.putString(key,array.toString())
    }
    val current = prefs.getInt("page_char_$hash",0)
    edit.putInt("edit_display_$hash",point(current)).putInt("edit_source_$hash",old.original(current))
    edit.apply()
}
