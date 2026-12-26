package com.openreader

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.ArrayDeque

private data class RtfState(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val skip: Boolean = false,
    val unicodeFallback: Int = 1,
    val charset: Charset = Charsets.ISO_8859_1
)

/** RTF is sometimes distributed with a .doc extension. Detect it from its header. */
internal fun isRtfDocument(bytes: ByteArray): Boolean {
    var index = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
        bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
    while (index < bytes.size && bytes[index].toInt().toChar().isWhitespace()) index++
    val signature = "{\\rtf".toByteArray(Charsets.US_ASCII)
    return index + signature.size <= bytes.size && signature.indices.all { bytes[index + it] == signature[it] }
}

private fun rtfCharset(codePage: Int): Charset = try {
    Charset.forName(when (codePage) {
        65001 -> "UTF-8"
        932 -> "Shift_JIS"
        936 -> "GBK"
        949 -> "EUC-KR"
        950 -> "Big5"
        10000 -> "x-MacRoman"
        else -> "windows-$codePage"
    })
} catch (_: Exception) {
    Charset.forName("windows-1252")
}

/** Read the text and common character styles from an RTF document. */
internal fun parseRtfDocument(bytes: ByteArray): ReadingDocument {
    require(isRtfDocument(bytes)) { "Файл не является RTF-документом." }
    val text = StringBuilder()
    val styles = mutableListOf<InlineStyleRange>()
    val stack = ArrayDeque<RtfState>()
    val pending = ByteArrayOutputStream()
    var state = RtfState(charset = rtfCharset(1252))
    var index = bytes.indexOf(123.toByte())
    var fallback = 0

    fun emit(value: String) {
        if (state.skip || value.isEmpty()) return
        require(text.length + value.length <= 5_000_000) { "В документе RTF слишком много текста." }
        val start = text.length
        text.append(value)
        if (state.bold || state.italic || state.underline || state.strike) {
            val style = InlineStyleRange(TextRange(start, text.length), state.bold, state.italic, state.underline, state.strike)
            val last = styles.lastOrNull()
            if (last != null && last.range.end == start && last.copy(range = style.range) == style) {
                styles[styles.lastIndex] = last.copy(range = TextRange(last.range.start, text.length))
            } else styles += style
        }
    }

    fun flush() {
        if (pending.size() > 0) {
            if (!state.skip) emit(pending.toString(state.charset.name()))
            pending.reset()
        }
    }

    fun hex(byte: Int): Int = when (byte) {
        in 48..57 -> byte - 48
        in 65..70 -> byte - 55
        in 97..102 -> byte - 87
        else -> -1
    }

    val destinations = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "objdata", "fldinst",
        "header", "headerl", "headerr", "headerf", "footer", "footerl", "footerr", "footerf",
        "footnote", "annotation", "datastore", "themedata", "colorschememapping", "listtable",
        "listoverridetable", "revtbl", "rsidtbl", "xmlnstbl", "generator"
    )
    while (index < bytes.size) {
        val byte = bytes[index++].toInt() and 0xff
        when (byte) {
            123 -> {
                flush()
                fallback = 0
                require(stack.size < 512) { "Слишком глубокая вложенность RTF." }
                stack.addLast(state)
            }
            125 -> {
                flush()
                fallback = 0
                if (stack.isNotEmpty()) state = stack.removeLast()
            }
            13, 10 -> Unit
            92 -> {
                if (index >= bytes.size) break
                val next = bytes[index++].toInt() and 0xff
                if (next == 39 && index + 1 < bytes.size) {
                    val high = hex(bytes[index].toInt() and 0xff)
                    val low = hex(bytes[index + 1].toInt() and 0xff)
                    if (high >= 0 && low >= 0) {
                        index += 2
                        if (fallback > 0) fallback-- else if (!state.skip) pending.write(high * 16 + low)
                    }
                } else if (next in 65..90 || next in 97..122) {
                    flush()
                    fallback = 0
                    val wordStart = index - 1
                    while (index < bytes.size && ((bytes[index].toInt() and 0xff) in 65..90 ||
                            (bytes[index].toInt() and 0xff) in 97..122)) index++
                    val word = String(bytes, wordStart, index - wordStart, Charsets.US_ASCII)
                    val negative = index < bytes.size && bytes[index].toInt() == 45
                    if (negative) index++
                    val numberStart = index
                    var number = 0L
                    while (index < bytes.size && (bytes[index].toInt() and 0xff) in 48..57) {
                        number = (number * 10 + (bytes[index].toInt() - 48)).coerceAtMost(1_000_000_000L)
                        index++
                    }
                    val parameter = if (index == numberStart) null else (if (negative) -number else number).toInt()
                    if (index < bytes.size && bytes[index].toInt() == 32) index++
                    if (word == "bin") {
                        val count = parameter ?: 0
                        require(count >= 0 && count <= bytes.size - index) { "Повреждённые данные RTF." }
                        index += count
                    } else if (word in destinations) {
                        state = state.copy(skip = true)
                    } else when (word) {
                        "ansicpg" -> if (parameter != null) state = state.copy(charset = rtfCharset(parameter))
                        "uc" -> if (parameter != null) state = state.copy(unicodeFallback = parameter.coerceIn(0, 32))
                        "u" -> if (parameter != null) {
                            emit((parameter and 0xffff).toChar().toString())
                            fallback = state.unicodeFallback
                        }
                        "b" -> state = state.copy(bold = parameter != 0)
                        "i" -> state = state.copy(italic = parameter != 0)
                        "ul" -> state = state.copy(underline = parameter != 0)
                        "ulnone" -> state = state.copy(underline = false)
                        "strike" -> state = state.copy(strike = parameter != 0)
                        "plain" -> state = state.copy(bold = false, italic = false, underline = false, strike = false)
                        "par", "line", "row", "page" -> emit("\n")
                        "tab", "cell" -> emit("\t")
                        "emdash" -> emit("—")
                        "endash" -> emit("–")
                        "bullet" -> emit("•")
                        "lquote" -> emit("‘")
                        "rquote" -> emit("’")
                        "ldblquote" -> emit("“")
                        "rdblquote" -> emit("”")
                    }
                } else {
                    if (fallback > 0) {
                        fallback--
                    } else when (next) {
                        92, 123, 125 -> if (!state.skip) pending.write(next)
                        42 -> { flush(); state = state.copy(skip = true) }
                        126 -> { flush(); emit("\u00a0") }
                        95 -> { flush(); emit("‑") }
                        45 -> Unit
                    }
                }
            }
            else -> if (fallback > 0) fallback-- else if (!state.skip) pending.write(byte)
        }
    }
    flush()
    val document = normalizeReadingDocument(ReadingDocument(
        text = text.toString(), sourceFormat = "rtf", styles = styles,
        italicRanges = styles.filter { it.italic }.map { it.range }
    ))
    require(document.text.isNotBlank()) { "В документе RTF не найден текст." }
    return document
}
