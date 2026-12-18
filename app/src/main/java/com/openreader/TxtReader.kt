package com.openreader

import android.content.Context
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * TXT importer.
 *
 * TXT has no structural markup, so this layer is deliberately limited to byte decoding
 * and charset detection. Paragraph interpretation and presentation are handled after
 * import by the shared reading pipeline.
 */
internal fun readTxtDocument(context: Context, uri: Uri): ReadingDocument {
    val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            if (output.size() + count > 5_000_000) {
                error("Файл слишком большой для этой тестовой версии (максимум 5 МБ).")
            }
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    } ?: error("Не удалось открыть файл.")

    val decoded = decodeTxtBytes(bytes)

    return ReadingDocument(
        text = decoded,
        sourceFormat = "txt"
    )
}


/** Decode UTF-8 (with optional BOM), falling back to Windows-1251 for legacy Cyrillic TXT. */
internal fun decodeTxtBytes(bytes: ByteArray): String {
    if (bytes.isEmpty()) return ""
    val samplePairs = minOf(bytes.size / 2, 64)
    val evenControlRatio = if (samplePairs == 0) 0f else
        (0 until samplePairs).count { (bytes[it * 2].toInt() and 0xFF) < 0x20 }.toFloat() / samplePairs
    val oddControlRatio = if (samplePairs == 0) 0f else
        (0 until samplePairs).count { (bytes[it * 2 + 1].toInt() and 0xFF) < 0x20 }.toFloat() / samplePairs
    val utf16Charset = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
            java.nio.charset.StandardCharsets.UTF_16LE
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
            java.nio.charset.StandardCharsets.UTF_16BE
        samplePairs >= 4 && oddControlRatio >= 0.75f && evenControlRatio <= 0.25f ->
            java.nio.charset.StandardCharsets.UTF_16LE
        samplePairs >= 4 && evenControlRatio >= 0.75f && oddControlRatio <= 0.25f ->
            java.nio.charset.StandardCharsets.UTF_16BE
        else -> null
    }
    if (utf16Charset != null) {
        val offset = if (bytes.size >= 2 &&
            ((bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) ||
                (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()))
        ) 2 else 0
        return String(bytes, offset, bytes.size - offset, utf16Charset)
    }

    val offset = if (
        bytes.size >= 3 &&
        bytes[0] == 0xEF.toByte() &&
        bytes[1] == 0xBB.toByte() &&
        bytes[2] == 0xBF.toByte()
    ) 3 else 0

    return try {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset))
            .toString()
    } catch (_: Exception) {
        String(bytes, charset("windows-1251"))
    }
}
