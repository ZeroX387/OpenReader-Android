package com.openreader

import android.content.Context
import android.net.Uri
import android.graphics.Typeface
import android.text.Html
import android.text.Spanned
import android.text.style.BulletSpan
import android.text.style.QuoteSpan
import android.text.style.StyleSpan
import android.text.style.StrikethroughSpan
import android.text.style.UnderlineSpan
import android.text.style.URLSpan
import com.openreader.mobi.KF6Book
import com.openreader.mobi.KF8Book
import com.openreader.mobi.MobiReader

internal data class MobiTextDocument(
    val title: String,
    val author: String,
    val text: String,
    val italicRanges: List<TextRange> = emptyList(),
    val blocks: List<DocumentBlock> = emptyList(),
    val styles: List<InlineStyleRange> = emptyList(),
    val resources: List<DocumentResource> = emptyList()
)

internal fun readMobiText(context: Context, uri: Uri): MobiTextDocument {
    val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
        ?: error("Не удалось открыть MOBI/AZW3-файл.")
    val book = try {
        MobiReader().readMobi(descriptor)
    } catch (e: Exception) {
        try { descriptor.close() } catch (_: Exception) {}
        throw IllegalArgumentException(
            "Не удалось разобрать MOBI/AZW3. Книга может быть защищена DRM или использовать неподдерживаемую структуру.",
            e
        )
    }

    try {
        val chunks = when (book) {
            is KF8Book -> book.sections.map { book.getSectionText(it) }
            is KF6Book -> book.sections.map { book.getSectionText(it) }
            else -> emptyList()
        }
        val combined = StringBuilder()
        val styles = mutableListOf<InlineStyleRange>()
        val blocks = mutableListOf<DocumentBlock>()

        chunks.forEach { raw ->
            val hasMarkup = Regex("</?[A-Za-z][^>]*>", RegexOption.IGNORE_CASE).containsMatchIn(raw)
            val styled: CharSequence = if (hasMarkup) {
                Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT)
            } else raw
            val sectionText = styled.toString()
            if (sectionText.isNotBlank()) {
                if (combined.isNotEmpty()) combined.append("\n\n")
                val offset = combined.length
                combined.append(sectionText)

                paragraphBlocks(sectionText).forEach { block ->
                    blocks += block.copy(
                        range = TextRange(block.range.start + offset, block.range.end + offset)
                    )
                }

                if (styled is Spanned) {
                    styled.getSpans(0, styled.length, StyleSpan::class.java).forEach { span ->
                        val start = styled.getSpanStart(span).coerceIn(0, styled.length)
                        val end = styled.getSpanEnd(span).coerceIn(start, styled.length)
                        if (end > start) {
                            val bold = (span.style and Typeface.BOLD) != 0
                            val italic = (span.style and Typeface.ITALIC) != 0
                            if (bold || italic) styles += InlineStyleRange(
                                TextRange(offset + start, offset + end),
                                bold = bold,
                                italic = italic
                            )
                        }
                    }
                    styled.getSpans(0, styled.length, UnderlineSpan::class.java).forEach { span ->
                        val start = styled.getSpanStart(span).coerceIn(0, styled.length)
                        val end = styled.getSpanEnd(span).coerceIn(start, styled.length)
                        if (end > start) styles += InlineStyleRange(
                            TextRange(offset + start, offset + end), underline = true
                        )
                    }
                    styled.getSpans(0, styled.length, StrikethroughSpan::class.java).forEach { span ->
                        val start = styled.getSpanStart(span).coerceIn(0, styled.length)
                        val end = styled.getSpanEnd(span).coerceIn(start, styled.length)
                        if (end > start) styles += InlineStyleRange(
                            TextRange(offset + start, offset + end), strikeThrough = true
                        )
                    }
                    styled.getSpans(0, styled.length, URLSpan::class.java).forEach { span ->
                        val start = styled.getSpanStart(span).coerceIn(0, styled.length)
                        val end = styled.getSpanEnd(span).coerceIn(start, styled.length)
                        if (end > start) styles += InlineStyleRange(
                            TextRange(offset + start, offset + end), underline = true, link = span.url
                        )
                    }
                    styled.getSpans(0, styled.length, BulletSpan::class.java).forEach { span ->
                        val start = styled.getSpanStart(span).coerceIn(0, styled.length)
                        val end = styled.getSpanEnd(span).coerceIn(start, styled.length)
                        if (end > start) blocks += DocumentBlock(
                            DocumentBlockType.LIST_ITEM,
                            TextRange(offset + start, offset + end),
                            marker = "•"
                        )
                    }
                    styled.getSpans(0, styled.length, QuoteSpan::class.java).forEach { span ->
                        val start = styled.getSpanStart(span).coerceIn(0, styled.length)
                        val end = styled.getSpanEnd(span).coerceIn(start, styled.length)
                        if (end > start) blocks += DocumentBlock(
                            DocumentBlockType.BLOCK_QUOTE,
                            TextRange(offset + start, offset + end)
                        )
                    }
                }
            }
        }

        require(combined.isNotBlank()) {
            "В MOBI/AZW3 не удалось извлечь текст. Возможно, файл защищён DRM."
        }
        require(combined.length <= 5_000_000) {
            "В MOBI/AZW3 слишком много текста для этой версии."
        }

        val rawDocument = ReadingDocument(
            text = combined.toString(),
            title = book.metadata.title,
            author = book.metadata.author.joinToString(", "),
            sourceFormat = "mobi",
            italicRanges = styles.filter { it.italic }.map { it.range },
            blocks = blocks.ifEmpty { paragraphBlocks(combined.toString()) },
            styles = styles
        )
        val normalized = normalizeReadingDocument(rawDocument)
        return MobiTextDocument(
            normalized.title,
            normalized.author,
            normalized.text,
            normalized.italicRanges,
            normalized.blocks,
            normalized.styles,
            normalized.resources
        )
    } finally {
        book.close()
    }
}
