package com.openreader

import android.content.Context
import android.net.Uri
import org.xmlpull.v1.XmlPullParser
import java.util.ArrayDeque
import java.util.zip.ZipInputStream

internal class WordSizeLimit : IllegalArgumentException("Превышен лимит размера документа Word.")

internal fun readDocxText(context: Context, uri: Uri): ReadingDocument {
    val input = context.contentResolver.openInputStream(uri)
        ?: error("Не удалось открыть DOCX-файл.")
    return input.use { source ->
        parseDocxArchive(source, uri.toString()) { sourceUri, id, mediaType, bytes ->
            storeEmbeddedBookResource(context, sourceUri, id, mediaType, bytes)
        }
    }
}

internal fun parseDocxArchive(
    input: java.io.InputStream,
    sourceUri: String,
    parserFactory: () -> XmlPullParser = { android.util.Xml.newPullParser() },
    requireWordBody: Boolean = false,
    resourceWriter: ((String, String, String, ByteArray) -> DocumentResource?)? = null
): ReadingDocument {
    // Relationships and images may follow the body. Android java.io.tmpdir is app-private.
    val part = java.io.File.createTempFile("word-part-", ".xml")
    try {
        return readWordParts(input, sourceUri, parserFactory, requireWordBody, resourceWriter, part)
    } finally {
        part.delete()
    }
}

private fun readWordParts(
    input: java.io.InputStream,
    sourceUri: String,
    parserFactory: () -> XmlPullParser,
    requireWordBody: Boolean,
    resourceWriter: ((String, String, String, ByteArray) -> DocumentResource?)?,
    part: java.io.File
): ReadingDocument {
    var hasDocument = false
    var relationshipsXml: String? = null
    val mediaEntries = linkedMapOf<String, ByteArray>()
    var totalExpanded = 0L
    var totalMediaBytes = 0L

    val buffer = ByteArray(16384)
    ZipInputStream(input).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val isDocument = entry.name == "word/document.xml"
            val isRelationships = entry.name == "word/_rels/document.xml.rels"
            val isMedia = entry.name.startsWith("word/media/") &&
                entry.name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "gif", "webp")
            if (isDocument) {
                require(!hasDocument)
                hasDocument = true
            }
            val limit = when {
                isRelationships -> 1_000_000
                isMedia -> minOf(MAX_EMBEDDED_IMAGE_BYTES.toLong(), 20_000_000L - totalMediaBytes).toInt()
                else -> 0
            }
            var memory = if (limit > 0 && entry.size <= limit) java.io.ByteArrayOutputStream() else null
            // Count every inflated byte, even discarded parts and entries without a declared size.
            val file = if (isDocument) part.outputStream().buffered() else null
            file.use { sink ->
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    totalExpanded += count
                    if (totalExpanded > 35_000_000L)
                        throw WordSizeLimit()
                    sink?.write(buffer, 0, count)
                    val output = memory ?: continue
                    if (output.size() + count > limit) memory = null
                    else output.write(buffer, 0, count)
                }
            }
            zip.closeEntry()
            val bytes = memory?.toByteArray() ?: continue
            if (isRelationships) relationshipsXml = decodeXmlBytes(bytes)
            else if (isMedia) {
                totalMediaBytes += bytes.size
                mediaEntries[entry.name] = bytes
            }
        }
    }

    if (!hasDocument) error("В DOCX не найден основной текст документа.")
    if (requireWordBody) part.inputStream().buffered().use { inputPart ->
        // For ambiguous .doc input, reject unrelated XML before writing any resources.
        val probe = parserFactory()
        probe.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        probe.setInput(inputPart.xmlReader())
        require(probe.nextTag() == XmlPullParser.START_TAG && probe.name == "document")
        val ns = probe.namespace
        require(ns == "http://schemas.openxmlformats.org/wordprocessingml/2006/main" ||
            ns == "http://purl.oclc.org/ooxml/wordprocessingml/main")
        var foundBody = false
        while (probe.next() != XmlPullParser.END_DOCUMENT) {
            if (probe.eventType == XmlPullParser.START_TAG && probe.depth == 2 &&
                probe.namespace == ns && probe.name == "body") {
                foundBody = true
                break
            }
        }
        require(foundBody)
    }
    val imageTargets = parseDocxImageRelationships(relationshipsXml.orEmpty(), parserFactory())
    val resources = imageTargets.mapNotNull { (relationshipId, targetPath) ->
        val bytes = mediaEntries[targetPath] ?: return@mapNotNull null
        val mediaType = when (targetPath.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> return@mapNotNull null
        }
        resourceWriter?.invoke(sourceUri, "docx:$relationshipId", mediaType, bytes)
            ?.let { relationshipId to it }
    }.toMap()
    return part.inputStream().buffered().use {
        parseWordStream(it.xmlReader(), parserFactory(), resources)
    }
}

private fun parseDocxImageRelationships(
    xml: String,
    parser: XmlPullParser = android.util.Xml.newPullParser()
): Map<String, String> {
    if (xml.isBlank()) return emptyMap()
    parser.setInput(xml.reader())
    val result = linkedMapOf<String, String>()
    while (true) {
        if (parser.eventType == XmlPullParser.START_TAG &&
            parser.name.substringAfter(':').equals("Relationship", ignoreCase = true)
        ) {
            var id: String? = null
            var target: String? = null
            var type: String? = null
            var targetMode: String? = null
            for (index in 0 until parser.attributeCount) {
                when (parser.getAttributeName(index).substringAfter(':').lowercase()) {
                    "id" -> id = parser.getAttributeValue(index)
                    "target" -> target = parser.getAttributeValue(index)
                    "type" -> type = parser.getAttributeValue(index)
                    "targetmode" -> targetMode = parser.getAttributeValue(index)
                }
            }
            if (!id.isNullOrBlank() && !target.isNullOrBlank() &&
                targetMode != "External" && type?.endsWith("/image") == true
            ) {
                val normalized = mutableListOf<String>()
                val combined = if (target.startsWith("/")) target.trimStart('/') else "word/$target"
                combined.replace('\\', '/').split('/').forEach { part ->
                    when (part) {
                        "", "." -> Unit
                        ".." -> if (normalized.isNotEmpty()) normalized.removeAt(normalized.lastIndex)
                        else -> normalized.add(part)
                    }
                }
                val path = normalized.joinToString("/")
                if (path.startsWith("word/media/")) result[id] = path
            }
        }
        if (parser.next() == XmlPullParser.END_DOCUMENT) break
    }
    return result
}

internal fun parseDocxXml(
    xml: String,
    parser: XmlPullParser = android.util.Xml.newPullParser(),
    resourcesByRelationship: Map<String, DocumentResource> = emptyMap()
): ReadingDocument = parseWordStream(xml.reader(), parser, resourcesByRelationship)

private fun parseWordStream(
    reader: java.io.Reader, parser: XmlPullParser, resourcesByRelationship: Map<String, DocumentResource>
): ReadingDocument {
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    parser.setInput(reader)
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
                                "blip" -> {
                                    val relationshipId = attributeValue("embed")
                                    val resource = relationshipId?.let { resourcesByRelationship[it] }
                                    if (resource != null) {
                                        val imageStart = result.length
                                        result.append('\uFFFC')
                                        blocks += DocumentBlock(
                                            DocumentBlockType.IMAGE,
                                            TextRange(imageStart, imageStart + 1),
                                            resourceId = resource.id
                                        )
                                    }
                                }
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
                if (result.length > 5_000_000) throw WordSizeLimit()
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
                    styles = styles,
                    resources = resourcesByRelationship.values.distinctBy { it.id }
                )
            ).also {
                require(it.text.isNotBlank()) { "В DOCX не найден текст." }
            }
}
