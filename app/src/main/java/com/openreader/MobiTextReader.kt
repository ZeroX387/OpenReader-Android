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


internal fun mobiHtmlWithImageTokens(html: String): String =
    Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
        .replace(html, "&#xfffc;")
        .replace(Regex("</td\\s*>", RegexOption.IGNORE_CASE), "&#9;")
        .replace(Regex("</tr\\s*>", RegexOption.IGNORE_CASE), "<br/>")

internal fun detectMobiImageMimeType(href: String, bytes: ByteArray): String? {
    val declared = Regex("""[?&]mime=([^&]+)""", RegexOption.IGNORE_CASE)
        .find(href)?.groupValues?.get(1)
        ?.let { try { java.net.URLDecoder.decode(it, "UTF-8") } catch (_: Exception) { it } }
        ?.substringBefore(';')
        ?.lowercase()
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
        val resources = mutableListOf<DocumentResource>()

        chunks.forEach { raw ->
            val hasMarkup = Regex("</?[A-Za-z][^>]*>", RegexOption.IGNORE_CASE).containsMatchIn(raw)
            val htmlWithImageTokens = mobiHtmlWithImageTokens(raw)
            val styled: CharSequence = if (hasMarkup) {
                Html.fromHtml(htmlWithImageTokens, Html.FROM_HTML_MODE_COMPACT)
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

                Regex("<table\\b[^>]*>[\\s\\S]*?</table\\s*>", RegexOption.IGNORE_CASE)
                    .findAll(raw).forEach { tableMatch ->
                        val prefix = Html.fromHtml(
                            mobiHtmlWithImageTokens(raw.substring(0, tableMatch.range.first)),
                            Html.FROM_HTML_MODE_COMPACT
                        ).length.coerceIn(0, sectionText.length)
                        val tableLength = Html.fromHtml(
                            mobiHtmlWithImageTokens(tableMatch.value),
                            Html.FROM_HTML_MODE_COMPACT
                        ).length
                        val tableStart = (offset + prefix).coerceIn(0, combined.length)
                        val tableEnd = (tableStart + tableLength).coerceIn(tableStart, combined.length)
                        if (tableEnd > tableStart) {
                            blocks += DocumentBlock(
                                DocumentBlockType.TABLE,
                                TextRange(tableStart, tableEnd)
                            )
                        }
                    }

                Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(raw).forEach { imageTag ->
                    val prefix = Html.fromHtml(
                        mobiHtmlWithImageTokens(raw.substring(0, imageTag.range.first)),
                        Html.FROM_HTML_MODE_COMPACT
                    ).length.coerceIn(0, sectionText.length)
                    val imageAnchor = (offset + prefix).coerceIn(0, combined.length)
                    val href = Regex("""(?:src|recindex)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                        .find(imageTag.value)?.groupValues?.get(1)
                    val resourceId = "mobi:" + (href ?: "image-" + imageAnchor)
                    val payload = href?.let {
                        try {
                            when (book) {
                                is KF8Book -> book.getResourceByHref(it)
                                is KF6Book -> book.getResourceByHref(it)
                                else -> null
                            }
                        } catch (_: Exception) {
                            null
                        }
                    }
                    val mediaType = payload?.takeIf { it.size <= MAX_EMBEDDED_IMAGE_BYTES }
                        ?.let { detectMobiImageMimeType(href.orEmpty(), it) }
                    if (payload != null && mediaType != null) {
                        storeEmbeddedBookResource(
                            context, uri.toString(), resourceId, mediaType, payload
                        )?.let(resources::add)
                    }
                    blocks += DocumentBlock(
                        DocumentBlockType.IMAGE,
                        TextRange(imageAnchor, (imageAnchor + 1).coerceAtMost(combined.length)),
                        resourceId = resourceId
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
            styles = styles,
            resources = resources.distinctBy { it.id }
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
