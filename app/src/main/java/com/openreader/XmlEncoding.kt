package com.openreader

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/** Decode XML parts using their BOM, XML byte signature, or declared encoding. */
internal fun decodeXmlBytes(bytes: ByteArray): String {
    return String(bytes, xmlCharset(bytes)).removePrefix("\uFEFF")
}

private fun xmlCharset(bytes: ByteArray): Charset =
    when {
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
            Charset.forName("UTF-16BE")
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
            Charset.forName("UTF-16LE")
        bytes.size >= 4 && bytes[0] == '<'.code.toByte() && bytes[1] == 0.toByte() &&
            bytes[2] == '?'.code.toByte() && bytes[3] == 0.toByte() ->
            Charset.forName("UTF-16LE")
        bytes.size >= 4 && bytes[0] == 0.toByte() && bytes[1] == '<'.code.toByte() &&
            bytes[2] == 0.toByte() && bytes[3] == '?'.code.toByte() ->
            Charset.forName("UTF-16BE")
        bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
            StandardCharsets.UTF_8
        else -> {
            val prefix = bytes.copyOfRange(0, minOf(bytes.size, 256))
                .toString(StandardCharsets.US_ASCII)
            val declared = Regex("""<\?xml[^>]*encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(prefix)?.groupValues?.get(1)
            try {
                if (declared.isNullOrBlank()) StandardCharsets.UTF_8 else Charset.forName(declared)
            } catch (_: Exception) {
                StandardCharsets.UTF_8
            }
        }
    }

/** Probe only the XML declaration and keep the main part off the Java heap. */
internal fun java.io.BufferedInputStream.xmlReader(): java.io.Reader {
    mark(256)
    val prefix = ByteArray(256)
    var count = 0
    while (count < prefix.size) {
        val n = read(prefix, count, prefix.size - count)
        if (n <= 0) break
        count += n
    }
    reset()
    val reader = reader(xmlCharset(prefix.copyOf(count))).buffered()
    reader.mark(1)
    if (reader.read() != 0xfeff) reader.reset()
    return reader
}
