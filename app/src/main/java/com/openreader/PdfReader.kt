package com.openreader

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.StringWriter

internal fun readPdfText(context: Context, uri: Uri): ReadingDocument {
    PDFBoxResourceLoader.init(context.applicationContext)
    val input = context.contentResolver.openInputStream(uri)
        ?: error("Не удалось открыть PDF-файл.")
    input.use { stream ->
        PDDocument.load(stream).use { document ->
            require(!document.isEncrypted) { "PDF защищён паролем и пока не поддерживается." }
            require(document.numberOfPages > 0) { "В PDF нет страниц." }

            val output = StringWriter()
            val italicRanges = mutableListOf<TextRange>()
            val stripper = object : PDFTextStripper() {
                override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                    val outputStart = output.buffer.length
                    super.writeString(text, textPositions)

                    // Match each glyph back to the extracted run so mixed regular/italic
                    // text on the same line does not become one large italic span.
                    var searchFrom = 0
                    textPositions.forEach { position ->
                        val glyph = position.unicode ?: return@forEach
                        if (glyph.isEmpty()) return@forEach
                        val found = text.indexOf(glyph, searchFrom)
                        if (found < 0) return@forEach
                        val end = (found + glyph.length).coerceAtMost(text.length)
                        val descriptor = position.font?.fontDescriptor
                        val fontName = position.font?.name.orEmpty()
                        val isItalic = (descriptor?.italicAngle ?: 0f) != 0f ||
                            fontName.contains("italic", ignoreCase = true) ||
                            fontName.contains("oblique", ignoreCase = true)
                        if (isItalic && end > found) {
                            italicRanges.add(TextRange(outputStart + found, outputStart + end))
                        }
                        searchFrom = end
                    }
                }
            }
            stripper.writeText(document, output)
            val extracted = output.toString()
            require(extracted.isNotBlank()) {
                "В PDF не найден текст. Возможно, это скан: распознавание текста (OCR) пока не поддерживается."
            }
            require(extracted.length <= 5_000_000) {
                "В PDF слишком много текста для этой версии."
            }
            val normalized = normalizeBookText(extracted, italicRanges)
            return ReadingDocument(
                text = normalized.text,
                sourceFormat = "pdf",
                italicRanges = normalized.italicRanges
            )
        }
    }
}
