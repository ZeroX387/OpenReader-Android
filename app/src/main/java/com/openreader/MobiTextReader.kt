package com.openreader

import android.content.Context
import android.net.Uri
import android.graphics.Typeface
import android.text.Html
import android.text.Spanned
import android.text.style.StyleSpan
import com.openreader.mobi.KF6Book
import com.openreader.mobi.KF8Book
import com.openreader.mobi.MobiReader
import android.os.Build

internal data class MobiTextDocument(
    val title: String,
    val author: String,
    val text: String,
    val italicRanges: List<TextRange> = emptyList()
)

internal fun readMobiText(context: Context, uri: Uri): MobiTextDocument {
    val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
        ?: error("Не удалось открыть MOBI/AZW3-файл.")
    val book = try {
        MobiReader().readMobi(descriptor)
    } catch (e: Exception) {
        try { descriptor.close() } catch (_: Exception) {}
        throw IllegalArgumentException("Не удалось разобрать MOBI/AZW3. Книга может быть защищена DRM или использовать неподдерживаемую структуру.", e)
    }
    try {
        val chunks = when (book) {
            is KF8Book -> book.sections.map { book.getSectionText(it) }
            is KF6Book -> book.sections.map { book.getSectionText(it) }
            else -> emptyList()
        }
        val combined = StringBuilder()
        val italicRanges = mutableListOf<TextRange>()
        chunks.forEach { raw ->
            val hasMarkup = Regex("</?(?:p|br|div|html|body|a|i|em|b|strong)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(raw)
            val styled: CharSequence = if (hasMarkup) {
                Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT)
            } else raw
            val sectionText = styled.toString()
            if (sectionText.isNotBlank()) {
                if (combined.isNotEmpty()) combined.append("\n\n")
                val offset = combined.length
                combined.append(sectionText)
                if (styled is Spanned) {
                    styled.getSpans(0, styled.length, StyleSpan::class.java)
                        .filter { (it.style and Typeface.ITALIC) != 0 }
                        .forEach { span ->
                            val start = styled.getSpanStart(span).coerceIn(0, styled.length)
                            val end = styled.getSpanEnd(span).coerceIn(start, styled.length)
                            if (end > start) italicRanges.add(TextRange(offset + start, offset + end))
                        }
                }
            }
        }
        val normalized = normalizeBookText(combined.toString(), italicRanges)
        require(normalized.text.isNotBlank()) {
            "В MOBI/AZW3 не удалось извлечь текст. Возможно, файл защищён DRM."
        }
        require(normalized.text.length <= 5_000_000) {
            "В MOBI/AZW3 слишком много текста для этой версии."
        }
        return MobiTextDocument(
            book.metadata.title,
            book.metadata.author.joinToString(", "),
            normalized.text,
            normalized.italicRanges
        )
    } finally {
        book.close()
    }
}
