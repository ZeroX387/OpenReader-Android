package com.openreader

import java.io.*
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun structureKey(value: String) = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun savedStructure(dir: File, uri: String, text: String, blocks: List<DocumentBlock>,
    force: Boolean = false, analyze: () -> Structure = { analyzeBook(text, blocks) }): Structure {
    val file = File(dir, structureKey(uri) + ".index")
    val signature = "v1:" + structureKey(text) + ":" + blocks.fold(1) { hash, block ->
        31 * hash + block.range.hashCode() + block.type.ordinal * 97 + block.level
    }
    if (!force) try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readUTF() == signature) {
                fun readList() = List(input.readInt().also { require(it in 0..50000) }) {
                    ReaderChapter(input.readUTF(), input.readInt().also { require(it in text.indices) }, input.readInt())
                }
                val chapters = readList()
                val entries = readList()
                val edits = List(input.readInt().also { require(it in 0..30) }) {
                    Suggestion(input.readInt(), input.readUTF(), input.readUTF())
                }
                return Structure(chapters, input.readInt(), edits, input.readBoolean(), entries)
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
                out.writeInt(result.suggestions.size)
                result.suggestions.forEach { out.writeInt(it.offset); out.writeUTF(it.original); out.writeUTF(it.replacement) }
                out.writeInt(result.skipped)
                out.writeBoolean(result.uncertain)
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    } catch (_: IOException) { /* Reading remains available on a full disk. */ }
    return result
}

internal fun decoratedBlocks(text: String, original: List<DocumentBlock>, data: Structure): List<DocumentBlock> {
    val known = original.filter { it.type == DocumentBlockType.HEADING }.map { it.range.start }.toSet()
    val entries = data.entries.map {
        DocumentBlock(if (it.level == 0) DocumentBlockType.HEADING else DocumentBlockType.PARAGRAPH,
            TextRange(it.offset, it.offset + it.title.length), it.level, marker = "contents")
    }
    val additions = (entries + data.chapters.filterNot { it.offset in known }.map {
        DocumentBlock(DocumentBlockType.HEADING, TextRange(it.offset, (it.offset + it.title.length).coerceAtMost(text.length)), it.level)
    }).associateBy { it.range }
    if (additions.isEmpty()) return original
    // Replace only equivalent plain paragraph ranges. Keeping the original order
    // allows ReaderBlockIndex to retain binary search on long plain-text books.
    val remaining = additions.toMutableMap()
    val merged = original.map { block ->
        if (block.type == DocumentBlockType.PARAGRAPH && block.marker == null)
            remaining.remove(block.range) ?: block else block
    }
    return if (remaining.isEmpty()) merged else (merged + remaining.values).sortedBy { it.range.start }
}
