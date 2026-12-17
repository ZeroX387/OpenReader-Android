package com.openreader

import android.content.Context
import java.io.File
import java.security.MessageDigest

/** Stores extracted book assets outside the original document, under an app-private cache key. */
internal fun storeEmbeddedBookResource(
    context: Context,
    bookUri: String,
    resourceId: String,
    mediaType: String,
    bytes: ByteArray
): DocumentResource? {
    if (bytes.isEmpty() || bytes.size > MAX_EMBEDDED_IMAGE_BYTES) return null
    val extension = when (mediaType.substringBefore(';').trim().lowercase()) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        else -> return null
    }
    val digest = MessageDigest.getInstance("SHA-256")
        .digest("$bookUri\n$resourceId".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    val directory = File(context.cacheDir, "book_resources").apply { mkdirs() }
    val target = File(directory, "$digest.$extension")
    if (!target.isFile || target.length() != bytes.size.toLong()) {
        val temporary = File(directory, "$digest.$extension.tmp")
        try {
            temporary.outputStream().use { it.write(bytes) }
            if (!temporary.renameTo(target)) {
                temporary.delete()
                return null
            }
        } catch (_: Exception) {
            temporary.delete()
            return null
        }
    }
    return DocumentResource(resourceId, mediaType, target.absolutePath)
}

internal const val MAX_EMBEDDED_IMAGE_BYTES = 8 * 1024 * 1024
