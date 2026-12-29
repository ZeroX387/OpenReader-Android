package com.openreader.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.Closeable
import java.io.File
import java.util.zip.ZipFile

internal class ComicArchive(file: File) : Closeable {
    private val zip = ZipFile(file)
    private val digits = Regex("[0-9]+")
    private val pages = try {
        require(zip.size() <= 10000)
        zip.entries().asSequence().filter {
            !it.isDirectory && !it.name.startsWith("__MACOSX/") && it.size in 1L..32000000L &&
                it.name.substringAfterLast('.').lowercase() in setOf("png","jpg","jpeg","webp")
        }.sortedBy { item -> digits.replace(item.name.lowercase()) { it.value.padStart(15, '0') } }
            .toList().also { require(it.isNotEmpty()) { "No comic pages" } }
    } catch (e: Exception) { zip.close(); throw e }

    val count get() = pages.size
    fun render(page: Int): Bitmap {
        val entry = pages[page]
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, opts) }
        require(opts.outWidth in 1..32768 && opts.outHeight in 1..32768)
        opts.inSampleSize = 1
        while (opts.outWidth.toLong() * opts.outHeight / opts.inSampleSize / opts.inSampleSize > 2_000_000 ||
            maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 4096) opts.inSampleSize *= 2
        opts.inJustDecodeBounds = false
        return requireNotNull(zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, opts) })
    }
    override fun close() = zip.close()
}
