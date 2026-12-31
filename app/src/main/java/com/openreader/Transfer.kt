package com.openreader

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import java.io.*
import java.security.MessageDigest
import org.json.JSONArray

internal fun digestId(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(32768)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        require(n > 0)
        digest.update(buffer, 0, n)
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

private const val LIMIT = 4 * 1024 * 1024
private val flags = listOf("page_fold", PAGE_KEYS, REVERSE_PAGE_KEYS)
private val fonts = setOf("merriweather","serif","sans","sans-condensed","sans-light","sans-medium","sans-black","mono","casual","cursive")
private val palettes = setOf("light","dark","paper","sepia")
private val alignments = setOf("justify","center","start","end")

private fun DataOutputStream.profile(p: ReadingProfile) {
    with(p.style) {
        listOf(left, top, right, bottom).forEach { writeInt(it) }
        writeBoolean(progress)
        writeUTF(theme)
        writeInt(paper ?: -1)
        writeInt(ink ?: -1)
    }
    writeFloat(p.size)
    writeUTF(if (p.font in fonts) p.font else "serif")
    writeFloat(p.spacing)
    writeUTF(p.alignment)
    writeBoolean(p.hyphens)
    writeBoolean(p.indentEnabled)
    writeFloat(p.indent)
}

private fun DataInputStream.flag() = readUnsignedByte().also { require(it <= 1) } == 1
private fun DataInputStream.number(max: Int) = readInt().also { require(it in 0..max) }
private fun DataInputStream.profile(): ReadingProfile {
    fun rgb() = readInt().also { require(it in -1..0xffffff) }.takeUnless { it == -1 }
    val style = PageStyle(number(56), number(56), number(56), number(56), flag(), readUTF(), rgb(), rgb())
    require(style.theme in palettes && style.readable)
    return ReadingProfile(style, readFloat(), readUTF(), readFloat(), readUTF(), flag(), flag(), readFloat()).also {
        require(it.font in fonts && it.alignment in alignments && it.size in 12f..32f &&
            it.spacing in 1.1f..2f && it.indent in 8f..32f)
    }
}

private fun SharedPreferences.marks(key: String, fixed: Boolean): Set<Int> {
    if (fixed) return getStringSet(key, null).orEmpty().map { it.toInt() }.toSet()
    val array = JSONArray(getString(key, "[]")!!)
    return (0 until array.length()).map { array.getInt(it) }.toSet()
}

internal class Transfer(context: Context, private val books: List<LocalBook>) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("openreader", 0)
    private val pdf = context.getSharedPreferences("pdf_progress", 0)
    private val LocalBook.fixed get() = format == "pdf" || format == "cbz"
    private val LocalBook.positionKey get() = (if (fixed) "page_" else "page_char_") + uri.hashCode()
    private val LocalBook.markKey get() = "bookmarks_" + (if (fixed) "page_" else "") + uri.hashCode()

    // Match exact bytes only. Do not resolve ambiguous duplicates or legacy key collisions.
    private fun index(): Map<String, LocalBook> {
        val counts = books.groupingBy { it.uri.hashCode() }.eachCount()
        return books.mapNotNull { b ->
            if (counts[b.uri.hashCode()] != 1) return@mapNotNull null
            val id = try { resolver.openInputStream(Uri.parse(b.uri))?.use { digestId(it) } }
                catch (_: Exception) { null }
            id?.let { it to b }
        }.groupBy({it.first}, {it.second}).filterValues { it.size == 1 }.mapValues { it.value.single() }
    }

    fun export(output: OutputStream): Int {
        val indexed = index()
        require(indexed.size <= 50000)
        var total = 0
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        with(out) {
            writeUTF("OpenReader/1")
            profile(ReadingProfile.load(prefs, null))
            flags.forEach { writeBoolean(prefs.getBoolean(it, it == "page_fold" && !monochrome)) }
            repeat(3) {
                val exists = prefs.contains("profile.$it.name")
                writeBoolean(exists)
                if (exists) profile(ReadingProfile.load(prefs, it))
            }
            writeInt(indexed.size)
            for ((id,b) in indexed) {
                writeUTF(id)
                writeBoolean(b.fixed)
                val source = if (b.fixed) pdf else prefs
                writeInt(source.getInt(b.positionKey, 0))
                val marks = source.marks(b.markKey, b.fixed)
                total += marks.size
                require(marks.size <= 50000 && total <= 250000)
                writeInt(marks.size)
                marks.forEach { writeInt(it) }
                val scope = localScope(b.uri)
                val custom = prefs.contains(scope + "font_size")
                writeBoolean(custom)
                if (custom) profile(ReadingProfile.load(prefs, null, scope))
                require(bytes.size() <= LIMIT)
            }
        }
        val data = bytes.toByteArray()
        require(data.size <= LIMIT)
        output.write(MessageDigest.getInstance("SHA-256").digest(data))
        output.write(data)
        return books.size - indexed.size
    }

    data class Plan(val matched: Int, val skipped: Int, val apply: () -> Unit)

    fun inspect(input: InputStream): Plan {
        val checksum = ByteArray(32)
        DataInputStream(input).readFully(checksum)
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(n > 0 && bytes.size() + n <= LIMIT)
            bytes.write(buffer, 0, n)
        }
        val data = bytes.toByteArray()
        require(MessageDigest.isEqual(checksum, MessageDigest.getInstance("SHA-256").digest(data)))
        return with(DataInputStream(data.inputStream())) {
            require(readUTF() == "OpenReader/1")
            val global = profile()
            val controls = flags.associateWith { flag() }
            val slots = List(3) { if (flag()) profile() else null }
            val count = number(50000)
            val indexed = index()
            val seen = mutableSetOf<String>()
            val mainChanges = prefs.edit()
            val fixedChanges = pdf.edit()
            val actions = mutableListOf<() -> Unit>()
            var total = 0
            repeat(count) {
                val id = readUTF()
                require(id.matches(Regex("[0-9a-f]{64}")) && seen.add(id))
                val fixed = flag()
                val max = if (fixed) 1000000 else 100000000
                val position = number(max)
                val n = number(50000)
                total += n
                require(total <= 250000)
                val marks = List(n) { number(max) }
                val own = if (flag()) profile() else null
                val book = indexed[id]?.takeIf { it.fixed == fixed } ?: return@repeat
                val target = if (fixed) pdf else prefs
                val merged = (target.marks(book.markKey, fixed) + marks).sorted()
                actions.add {
                    if (book.format == "pdf") fixedChanges.putBoolean("fromSheet_" + book.uri.hashCode(),true)
                    val edit = (if (fixed) fixedChanges else mainChanges).putInt(book.positionKey, position)
                    if (fixed) edit.putStringSet(book.markKey, merged.map { it.toString() }.toSet())
                    else edit.putString(book.markKey, JSONArray(merged).toString()).remove("jump_" + book.uri.hashCode())
                    own?.write(prefs, scope = localScope(book.uri))
                }
            }
            require(available() == 0)
            Plan(actions.size, count - actions.size) {
                global.write(prefs)
                val edit = prefs.edit()
                controls.forEach { (key,value) -> edit.putBoolean(key,value) }
                edit.apply()
                slots.forEachIndexed { i, slot ->
                    if (!prefs.contains("profile.$i.name")) slot?.write(prefs, i, "#${i+1}")
                }
                actions.forEach { it() }
                mainChanges.apply()
                fixedChanges.apply()
            }
        }
    }
}
