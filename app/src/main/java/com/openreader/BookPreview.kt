package com.openreader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

internal fun InputStream.prefix(limit: Int): ByteArray {
    val data = ByteArray(limit)
    var offset = 0
    while (offset < limit) {
        val n = read(data, offset, limit - offset)
        if (n <= 0) break
        offset += n
    }
    return data.copyOf(offset)
}

internal fun decodeThumbnail(bytes: ByteArray): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    if (opts.outWidth !in 1..16000 || opts.outHeight !in 1..16000) return null
    opts.inJustDecodeBounds = false
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 640) {
        opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

internal fun safeCover(context: Context, raw: String): Bitmap? = runCatching {
    context.contentResolver.openInputStream(Uri.parse(raw))?.use { decodeThumbnail(it.prefix(8_000_000)) }
}.getOrNull()

internal fun bookPercent(context: Context, book: LocalBook): Int? {
    if (book.finished) return 100
    val hash = book.uri.hashCode()
    if (book.format == "pdf") {
        val prefs = context.getSharedPreferences("pdf_progress", 0)
        val total = prefs.getInt("pages_$hash", 0)
        if (total <= 0) return null
        return (prefs.getInt("page_$hash", 0) * 100L / total).toInt().coerceIn(0, 99)
    }
    if (book.length <= 0) return null
    val pos = context.getSharedPreferences("openreader", 0).getInt("page_char_$hash", 0)
    return (pos * 100L / book.length).toInt().coerceIn(0, 99)
}

internal fun previewSize(context: Context, uri: Uri): Long? = runCatching {
    if (uri.scheme == "file") File(requireNotNull(uri.path)).let { if (it.isFile) it.length() else null }
    else context.contentResolver.query(uri, arrayOf("_size"), null, null, null)?.use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0).takeIf { size -> size >= 0 } else null
    }
}.getOrNull()

// Preview only. Never decompress an entire book to populate a metadata form.
internal fun readHints(context: Context, book: LocalBook): BookHints {
    val uri = Uri.parse(book.uri)
    var sample = ""
    var metadata = BookHints()
    runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            when (book.format) {
                "txt" -> sample = decodeTxtBytes(input.prefix(32768))
                "fb2" -> {
                    val xml = decodeXmlBytes(input.prefix(65536))
                    metadata = metadataHints(xml.substringBefore("<body"))
                    sample = previewLines(xml.substringAfter("<body", "").substringAfter('>', ""))
                }
                "pdf" -> {
                    // Only simple XMP. No attempt to OCR pages or read an entire PDF.
                    val xml = String(input.prefix(131072), Charsets.UTF_8)
                    fun xmp(name: String) = xml.substringAfter("<dc:$name>", "")
                        .substringBefore("</dc:$name>").substringAfter("<rdf:li", "")
                        .substringAfter('>', "").substringBefore('<').take(125)
                    metadata = BookHints(xmp("title"), xmp("creator"))
                }
                "mobi", "azw3" -> {
                    val head = input.prefix(80)
                    if (head.size >= 68 && String(head, 60, 8, Charsets.US_ASCII) == "BOOKMOBI") {
                        val name = String(head, 0, 32, Charsets.UTF_8).substringBefore('\u0000')
                        if ('\uFFFD' !in name) metadata = BookHints(title = name.replace('_', ' '))
                    }
                }
                "epub", "docx", "doc" -> {
                    ZipInputStream(input.buffered()).use { zip ->
                        var budget = 768 * 1024
                        for (i in 0..63) {
                            val entry = zip.nextEntry ?: break
                            val bytes = zip.prefix(minOf(budget, 131072))
                            if (entry.name.endsWith(".opf", true) || entry.name == "docProps/core.xml") {
                                metadata = metadataHints(decodeXmlBytes(bytes))
                            } else if (sample.isBlank() && (entry.name == "word/document.xml" ||
                                    entry.name.endsWith(".xhtml", true) || entry.name.endsWith(".html", true))) {
                                val xml = decodeXmlBytes(bytes)
                                sample = previewLines(xml.substringAfter("<body", xml).substringAfter('>', xml))
                            }
                            if (metadata.title.isNotBlank() && (metadata.isbn.isNotBlank() || sample.isNotBlank())) break
                            budget -= bytes.size
                            if (budget <= 0 || bytes.size == 131072) break
                        }
                    }
                }
            }
        }
    }
    return inferHints(book, ReaderSessionCache.get(book.uri)?.take(32768) ?: sample, metadata)
}

internal fun metadataHints(xml: String): BookHints {
    fun value(tag: String): String {
        val raw = Regex("""<(?:[\w.-]+:)?(?:$tag)\b[^>]*>([^<]{1,250})</""", RegexOption.IGNORE_CASE)
            .find(xml)?.groupValues?.get(1).orEmpty()
        return raw.trim().replace("&amp;", "&")
    }
    val sequence = Regex("""<(?:\w+:)?sequence\b[^>]*>""").find(xml)?.value.orEmpty()
    fun attribute(source: String, name: String) = Regex("""\b$name\s*=\s*["']([^"']+)["']""")
        .find(source)?.groupValues?.get(1).orEmpty()
    fun calibre(field: String) = Regex("""<meta\b[^>]*>""").findAll(xml)
        .firstOrNull { attribute(it.value, "name") == "calibre:$field" }
        ?.let { attribute(it.value, "content") }.orEmpty()
    return BookHints(value("book-title|title"), value("creator").ifBlank {
        listOf(value("first-name"), value("middle-name"), value("last-name")).filter { it.isNotBlank() }.joinToString(" ")
    }, attribute(sequence, "name").ifBlank { calibre("series") },
        attribute(sequence, "number").ifBlank { calibre("series_index") },
        value("isbn").ifBlank { value("identifier") })
}

private fun previewLines(xml: String): String = xml.take(32768)
    .replace(Regex("<[^>]{1,1024}>"), "\n")
    .replace("&amp;", "&").replace("&nbsp;", " ")
