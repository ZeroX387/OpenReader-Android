package com.openreader

import android.content.Context
import android.net.Uri
import org.xmlpull.v1.XmlPullParser
import java.util.ArrayDeque
import java.util.zip.ZipInputStream

internal fun readDocxText(context: Context, uri: Uri): ReadingDocument {
    val input = context.contentResolver.openInputStream(uri)
        ?: error("Не удалось открыть DOCX-файл.")
    val xml = input.use { source ->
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
            documentXml ?: error("В DOCX не найден основной текст документа.")
        }
    }
    return parseDocxXml(xml)
}

internal fun parseDocxXml(
    xml: String,
    parser: XmlPullParser = android.util.Xml.newPullParser()
): ReadingDocument {
            parser
            parser.setInput(xml.reader())
            val result = StringBuilder()
            val styles = mutableListOf<InlineStyleRange>()
            val blocks = mutableListOf<DocumentBlock>()
            val tableStarts = ArrayDeque<Int>()

            var inText = false
            var inRunProperties = false
            var runStart = 0
            var runBold = false
            var runItalic = false
            var runUnderline = false
            var runStrike = false

            var inParagraph = false
            var paragraphStart = 0
            var paragraphType = DocumentBlockType.PARAGRAPH
            var paragraphLevel = 0
            var paragraphIsList = false
            var tableDepth = 0

            // Tracked deletions and moved-from text are excluded from normal reading.
            var excludedRevisionDepth = 0

            fun attributeValue(localName: String): String? =
                (0 until parser.attributeCount).firstNotNullOfOrNull { index ->
                    if (parser.getAttributeName(index).substringAfter(':') == localName) {
                        parser.getAttributeValue(index)
                    } else null
                }

            fun enabledProperty(): Boolean {
                val value = attributeValue("val")?.lowercase()
                return value == null || value !in setOf("0", "false", "off", "none")
            }

            fun addCurrentRunStyle() {
                if (result.length <= runStart) return
                if (runBold || runItalic || runUnderline || runStrike) {
                    styles += InlineStyleRange(
                        range = TextRange(runStart, result.length),
                        bold = runBold,
                        italic = runItalic,
                        underline = runUnderline,
                        strikeThrough = runStrike
                    )
                }
            }

            fun addCurrentParagraphBlock() {
                var start = paragraphStart
                var end = result.length
                while (start < end && result[start].isWhitespace()) start++
                while (end > start && result[end - 1].isWhitespace()) end--
                if (end <= start) return

                val type = when {
                    tableDepth > 0 -> DocumentBlockType.TABLE
                    paragraphIsList -> DocumentBlockType.LIST_ITEM
                    else -> paragraphType
                }
                val range = TextRange(start, end)
                blocks += DocumentBlock(
                    type = type,
                    range = range,
                    level = paragraphLevel,
                    marker = if (paragraphIsList) "•" else null
                )
                if (type == DocumentBlockType.HEADING) {
                    styles += InlineStyleRange(range, bold = true)
                }
            }

            while (true) {
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name.substringAfter(':')
                        if (name == "del" || name == "moveFrom") {
                            excludedRevisionDepth++
                        } else if (excludedRevisionDepth == 0) {
                            when (name) {
                                "tbl" -> {
                                    tableDepth++
                                    tableStarts.addLast(result.length)
                                }
                                "p" -> {
                                    if (result.isNotEmpty() && result.last() != '\n' && result.last() != '\t') result.append('\n')
                                    inParagraph = true
                                    paragraphStart = result.length
                                    paragraphType = DocumentBlockType.PARAGRAPH
                                    paragraphLevel = 0
                                    paragraphIsList = false
                                }
                                "pStyle" -> if (inParagraph) {
                                    val styleName = attributeValue("val").orEmpty()
                                    val normalizedStyle = styleName.lowercase()
                                    val headingLevel = Regex("(?:heading|заголовок)\\s*([1-6])")
                                        .find(normalizedStyle)?.groupValues?.get(1)?.toIntOrNull()
                                    when {
                                        headingLevel != null -> {
                                            paragraphType = DocumentBlockType.HEADING
                                            paragraphLevel = headingLevel
                                        }
                                        normalizedStyle == "title" || normalizedStyle == "subtitle" ->
                                            paragraphType = DocumentBlockType.HEADING
                                        normalizedStyle.contains("quote") ->
                                            paragraphType = DocumentBlockType.BLOCK_QUOTE
                                    }
                                }
                                "numPr" -> if (inParagraph) paragraphIsList = true
                                "ilvl" -> if (inParagraph) {
                                    paragraphLevel = attributeValue("val")?.toIntOrNull()?.coerceIn(0, 8) ?: 0
                                }
                                "r" -> {
                                    runStart = result.length
                                    runBold = false
                                    runItalic = false
                                    runUnderline = false
                                    runStrike = false
                                }
                                "rPr" -> inRunProperties = true
                                "b", "bCs" -> if (inRunProperties) runBold = enabledProperty()
                                "i", "iCs" -> if (inRunProperties) runItalic = enabledProperty()
                                "u" -> if (inRunProperties) {
                                    val value = attributeValue("val")?.lowercase()
                                    runUnderline = value == null || value !in setOf("0", "false", "off", "none")
                                }
                                "strike", "dstrike" -> if (inRunProperties) runStrike = enabledProperty()
                                "t" -> inText = true
                                "tab" -> result.append('\t')
                                "br", "cr" -> result.append('\n')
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
                                "r" -> addCurrentRunStyle()
                                "p" -> {
                                    if (inParagraph) addCurrentParagraphBlock()
                                    inParagraph = false
                                    if (result.isNotEmpty() && result.last() != '\n') result.append('\n')
                                }
                                "tc" -> if (tableDepth > 0 && result.isNotEmpty()) {
                                    if (result.last() == '\n') result.setLength(result.length - 1)
                                    if (result.isNotEmpty() && result.last() != '\t') result.append('\t')
                                }
                                "tr" -> if (tableDepth > 0 && result.isNotEmpty()) {
                                    if (result.last() == '\t') result.setLength(result.length - 1)
                                    if (result.isNotEmpty() && result.last() != '\n') result.append('\n')
                                }
                                "tbl" -> {
                                    if (tableStarts.isNotEmpty()) {
                                        val start = tableStarts.removeLast()
                                        if (result.length > start) {
                                            blocks += DocumentBlock(
                                                type = DocumentBlockType.TABLE,
                                                range = TextRange(start, result.length)
                                            )
                                        }
                                    }
                                    tableDepth = (tableDepth - 1).coerceAtLeast(0)
                                }
                            }
                        }
                    }
                    XmlPullParser.END_DOCUMENT -> break
                }
                parser.next()
            }

            val rawText = result.toString()
            require(rawText.isNotBlank()) { "В DOCX не найден текст." }
            require(rawText.length <= 5_000_000) {
                "В DOCX слишком много текста для этой версии."
            }
            val italicRanges = styles.filter { it.italic }.map { it.range }
            return normalizeReadingDocument(
                ReadingDocument(
                    text = rawText,
                    sourceFormat = "docx",
                    italicRanges = italicRanges,
                    blocks = blocks.ifEmpty { paragraphBlocks(rawText) },
                    styles = styles
                )
            ).also {
                require(it.text.isNotBlank()) { "В DOCX не найден текст." }
            }
}
