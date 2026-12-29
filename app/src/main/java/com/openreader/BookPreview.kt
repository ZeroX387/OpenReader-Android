package com.openreader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.InputStream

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
    if (book.format in setOf("pdf", "cbz")) {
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
