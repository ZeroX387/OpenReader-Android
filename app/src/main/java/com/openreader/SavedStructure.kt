package com.openreader

import java.io.*
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun structureKey(value: String) = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun savedStructure(dir: File, uri: String, text: String, blocks: List<DocumentBlock>,
    analyze: () -> Structure = { analyzeBook(text, blocks) }): Structure {
    val file = File(dir, structureKey(uri) + ".index")
    val signature = "v3:" + structureKey(text) + ":" + blocks.fold(1) { hash, block ->
        31 * hash + block.range.hashCode() + block.type.ordinal * 97 + block.level
    }
    try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readUTF() == signature) {
                fun readList() = List(input.readInt().also { require(it in 0..50000) }) {
                    ReaderChapter(input.readUTF(), input.readInt().also { require(it in text.indices) }, input.readInt())
                }
                val chapters = readList()
                val entries = readList()
                // v3 stored optional data after the two lists. Ignore that tail.
                return Structure(chapters, entries)
            }
        }
    } catch (_: IOException) { } catch (_: IllegalArgumentException) { }
    val result = analyze()
    try {
        dir.mkdirs()
        val temp = File.createTempFile("toc", ".tmp", dir)
        try {
            DataOutputStream(temp.outputStream().buffered()).use { out ->
                out.writeUTF(signature)
                for (items in listOf(result.chapters, result.entries)) {
                    out.writeInt(items.size)
                    items.forEach { out.writeUTF(it.title); out.writeInt(it.offset); out.writeInt(it.level) }
                }
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    } catch (_: IOException) { /* Reading remains available on a full disk. */ }
    return result
}

internal fun inlineContents(original: List<DocumentBlock>, rows: List<ReaderChapter>): List<DocumentBlock> {
    if (rows.isEmpty()) return original
    val additions = rows.map {
        DocumentBlock(if (it.level == 0) DocumentBlockType.HEADING else DocumentBlockType.PARAGRAPH,
            TextRange(it.offset, it.offset + it.title.length), it.level, marker = "contents")
    }.associateBy { it.range }
    // Replace only equivalent plain paragraph ranges. Keeping the original order
    // allows ReaderBlockIndex to retain binary search on long plain-text books.
    val remaining = additions.toMutableMap()
    val merged = original.map { block ->
        if (block.type == DocumentBlockType.PARAGRAPH && block.marker == null)
            remaining.remove(block.range) ?: block else block
    }
    return if (remaining.isEmpty()) merged else (merged + remaining.values).sortedBy { it.range.start }
}
