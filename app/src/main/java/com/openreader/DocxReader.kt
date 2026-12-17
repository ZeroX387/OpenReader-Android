package com.openreader

import android.content.Context
import android.net.Uri
import android.graphics.Typeface
import android.text.style.StyleSpan
import org.xmlpull.v1.XmlPullParser
import java.util.zip.ZipInputStream

internal fun readDocxText(context: Context, uri: Uri): ReadingDocument {
    val input = context.contentResolver.openInputStream(uri)
        ?: error("Не удалось открыть DOCX-файл.")
    input.use { source ->
        ZipInputStream(source).use { zip ->
            var documentXml: String? = null
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "word/document.xml") {
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > 10_000_000) {
                            error("Документ DOCX слишком большой.")
                        }
                        output.write(buffer, 0, count)
                    }
                    documentXml = output.toString("UTF-8")
                    break
                }
                zip.closeEntry()
            }

            val xml = documentXml ?: error("В DOCX не найден основной текст документа.")
            val parser = android.util.Xml.newPullParser()
            parser.setInput(xml.reader())
            val result = StringBuilder()
            val italicRanges = mutableListOf<TextRange>()
            var inText = false
            var inRunProperties = false
            var runItalic = false
            var runStart = 0
            // Tracked deletions and moved-from text are excluded from normal reading.
            var excludedRevisionDepth = 0

            while (true) {
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name.substringAfter(':')
                        if (name == "del" || name == "moveFrom") {
                            excludedRevisionDepth++
                        } else if (excludedRevisionDepth == 0) {
                            when (name) {
                                "r" -> {
                                    runStart = result.length
                                    runItalic = false
                                }
                                "rPr" -> inRunProperties = true
                                "i" -> if (inRunProperties) {
                                    val value = (0 until parser.attributeCount)
                                        .firstNotNullOfOrNull { index ->
                                            if (parser.getAttributeName(index).substringAfter(':') == "val") {
                                                parser.getAttributeValue(index)
                                            } else null
                                        }
                                    runItalic = value == null || value !in setOf("0", "false", "off")
                                }
                                "t" -> inText = true
                                "tab" -> result.append('\t')
                                "br", "cr" -> result.append('\n')
                                "p" -> if (result.isNotEmpty() && result.last() != '\n') result.append('\n')
                            }
                        }
                    }
                    XmlPullParser.TEXT -> if (inText && excludedRevisionDepth == 0) {
                        result.append(parser.text)
                    }
                    XmlPullParser.END_TAG -> {
                        val name = parser.name.substringAfter(':')
                        if (name == "del" || name == "moveFrom") {
                            excludedRevisionDepth = (excludedRevisionDepth - 1).coerceAtLeast(0)
                        } else if (excludedRevisionDepth == 0) {
                            when (name) {
                                "t" -> inText = false
                                "rPr" -> inRunProperties = false
                                "r" -> if (runItalic && result.length > runStart) {
                                    italicRanges.add(TextRange(runStart, result.length))
                                }
                                "p" -> if (result.isNotEmpty() && result.last() != '\n') result.append('\n')
                            }
                        }
                    }
                    XmlPullParser.END_DOCUMENT -> break
                }
                parser.next()
            }

            val normalized = normalizeBookText(result.toString(), italicRanges)
            require(normalized.text.isNotBlank()) { "В DOCX не найден текст." }
            require(normalized.text.length <= 5_000_000) {
                "В DOCX слишком много текста для этой версии."
            }
            return ReadingDocument(
                text = normalized.text,
                sourceFormat = "docx",
                italicRanges = normalized.italicRanges
            )
        }
    }
}
