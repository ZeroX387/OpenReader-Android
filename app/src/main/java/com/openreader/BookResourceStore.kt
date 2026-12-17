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
    val resolvedMediaType = detectEmbeddedImageMimeType(mediaType, bytes) ?: return null
    val extension = when (resolvedMediaType) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        else -> return null
    }
    val digest = MessageDigest.getInstance("SHA-256")
        .digest("$bookUri\n$resourceId".toByteArray(Charsets.UTF_8) + bytes)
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
    return DocumentResource(resourceId, resolvedMediaType, target.absolutePath)
}

internal fun detectEmbeddedImageMimeType(mediaType: String, bytes: ByteArray): String? {
    val declared = mediaType.substringBefore(';').trim().lowercase()
    if (declared in setOf("image/jpeg", "image/png", "image/gif", "image/webp")) return declared
    return when {
        bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        ) -> "image/png"
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size >= 6 && String(bytes, 0, 6, Charsets.US_ASCII).startsWith("GIF8") -> "image/gif"
        bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
        else -> null
    }
}

internal const val MAX_EMBEDDED_IMAGE_BYTES = 8 * 1024 * 1024
