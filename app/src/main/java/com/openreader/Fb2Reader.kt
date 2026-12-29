package com.openreader

import android.content.Context
import android.net.Uri
import org.xmlpull.v1.XmlPullParser

internal data class Fb2Document(
    val title: String,
    val authors: String,
    val annotation: String,
    val body: String,
    val italicRanges: List<TextRange> = emptyList(),
    val blocks: List<DocumentBlock> = emptyList(),
    val styles: List<InlineStyleRange> = emptyList(),
    val resources: List<DocumentResource> = emptyList()
)

internal fun decodeFb2Bytes(bytes: ByteArray): String {
    val declaration = bytes.copyOfRange(0, minOf(bytes.size, 256)).toString(Charsets.ISO_8859_1)
    val declaredEncoding = Regex("""encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        .find(declaration)?.groupValues?.get(1)
    val charset = try {
        when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            // XML permits UTF-16 documents without a BOM; the first markup bytes
            // still identify byte order (< is 0x3C in ASCII-compatible encodings).
            bytes.size >= 4 && bytes[0] == 0x3C.toByte() && bytes[1] == 0x00.toByte() &&
                bytes[2] == 0x3F.toByte() && bytes[3] == 0x00.toByte() -> Charsets.UTF_16LE
            bytes.size >= 4 && bytes[0] == 0x00.toByte() && bytes[1] == 0x3C.toByte() &&
                bytes[2] == 0x00.toByte() && bytes[3] == 0x3F.toByte() -> Charsets.UTF_16BE
            declaredEncoding != null -> java.nio.charset.Charset.forName(declaredEncoding)
            else -> Charsets.UTF_8
        }
    } catch (_: Exception) {
        Charsets.UTF_8
    }
    return String(bytes, charset).removePrefix("\uFEFF")
}

internal fun readFb2(context: Context, uri: Uri, zipped: Boolean = false): Fb2Document {
    val input = context.contentResolver.openInputStream(uri)
        ?: error("Не удалось открыть FB2-файл.")
    val bytes = input.use { stream ->
        if (zipped) return@use zipText(stream, true)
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
    }
    val xml = decodeFb2Bytes(bytes)
    return parseFb2Xml(xml, resourceWriter = { id, mediaType, payload ->
        storeEmbeddedBookResource(
            context, uri.toString(), "fb2:$id", mediaType, payload
        )?.cacheKey
    })
}

internal fun parseFb2Xml(
    xml: String,
    parser: XmlPullParser = android.util.Xml.newPullParser(),
    resourceWriter: ((String, String, ByteArray) -> String?)? = null
): Fb2Document {
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    parser.setInput(xml.reader())

    val body = StringBuilder()
    val italicRanges = mutableListOf<TextRange>()
    val styles = mutableListOf<InlineStyleRange>()
    val blocks = mutableListOf<DocumentBlock>()
    val resources = mutableListOf<DocumentResource>()
    val extractedBinaryResources = mutableMapOf<String, DocumentResource>()
    val styleStarts = ArrayDeque<Triple<String, Int, String?>>()
    val blockStarts = ArrayDeque<Triple<String, Int, DocumentBlockType>>()
    val stack = ArrayDeque<String>()

    var title = ""
    val authors = mutableListOf<String>()
    var annotation = ""
    var capture: String? = null
    var captured = StringBuilder()
    var inMainBody = false
    var mainBodySeen = false
    var titleInfoDepth = 0
    var inAuthor = false
    var authorPart: String? = null
    val authorNames = mutableListOf<String>()
    var listDepth = 0

    fun attribute(localName: String): String? =
        (0 until parser.attributeCount).firstNotNullOfOrNull { index ->
            if (parser.getAttributeName(index).substringAfter(':') == localName) {
                parser.getAttributeValue(index)
            } else null
        }

    fun beginBlock(tag: String, type: DocumentBlockType) {
        if (body.isNotEmpty() && body.last() != '\n') body.append('\n')
        blockStarts.addLast(Triple(tag, body.length, type))
    }

    while (true) {
        when (parser.eventType) {
            XmlPullParser.START_TAG -> {
                val tag = parser.name.substringAfter(':').lowercase()
                stack.addLast(tag)
                if (tag == "body" && !mainBodySeen) {
                    inMainBody = true
                    mainBodySeen = true
                }
                if (tag == "title-info") titleInfoDepth = stack.size
                if (titleInfoDepth > 0 && tag == "author") {
                    inAuthor = true
                    authorNames.clear()
                    val full = listOf("first-name", "middle-name", "last-name")
                        .mapNotNull { name -> attribute(name)?.trim()?.takeIf { it.isNotEmpty() } }
                        .joinToString(" ")
                    if (full.isNotBlank()) authors.add(full)
                }
                if (inAuthor && tag in setOf("first-name", "middle-name", "last-name")) authorPart = tag
                if (titleInfoDepth > 0 && tag == "book-title") {
                    capture = "title"
                    captured = StringBuilder()
                }
                if (titleInfoDepth > 0 && tag == "annotation") {
                    capture = "annotation"
                    captured = StringBuilder()
                }

                if (inMainBody) {
                    when (tag) {
                        "list" -> listDepth++
                        "title" -> beginBlock(tag, DocumentBlockType.HEADING)
                        "subtitle" -> beginBlock(tag, DocumentBlockType.HEADING)
                        "p" -> beginBlock(
                            tag,
                            if (listDepth > 0) DocumentBlockType.LIST_ITEM else DocumentBlockType.PARAGRAPH
                        )
                        "text-author", "epigraph", "cite", "poem" ->
                            beginBlock(tag, DocumentBlockType.BLOCK_QUOTE)
                        "table" -> beginBlock(tag, DocumentBlockType.TABLE)
                        "td", "th" -> if (body.isNotEmpty() && body.last() != '\n' && body.last() != '\t') body.append('\t')
                        "empty-line" -> body.append('\n')
                        "emphasis", "strong", "strikethrough", "a" -> {
                            val href = if (tag == "a") attribute("href") else null
                            styleStarts.addLast(Triple(tag, body.length, href))
                        }
                        "image" -> {
                            val href = attribute("href").orEmpty()
                            val binaryId = href.substringAfter('#', href).takeIf { it.isNotBlank() }
                            if (binaryId != null) {
                                val resourceId = "fb2:$binaryId"
                                resources += DocumentResource(
                                    resourceId,
                                    "application/octet-stream",
                                    resourceId
                                )
                                val imageStart = body.length
                                body.append('\uFFFC')
                                blocks += DocumentBlock(
                                    DocumentBlockType.IMAGE,
                                    TextRange(imageStart, imageStart + 1),
                                    resourceId = resourceId
                                )
                            }
                        }
                    }
                }
            }
            XmlPullParser.TEXT -> {
                val value = parser.text
                if (capture != null) captured.append(value)
                if (inAuthor && authorPart != null && value.isNotBlank()) authorNames.add(value.trim())
                if (inMainBody) body.append(value)
            }
            XmlPullParser.END_TAG -> {
                val tag = parser.name.substringAfter(':').lowercase()
                if (inMainBody) {
                    if (tag in setOf("emphasis", "strong", "strikethrough", "a") &&
                        styleStarts.isNotEmpty() && styleStarts.last().first == tag
                    ) {
                        val frame = styleStarts.removeLast()
                        if (body.length > frame.second) {
                            val range = TextRange(frame.second, body.length)
                            styles += InlineStyleRange(
                                range,
                                bold = tag == "strong",
                                italic = tag == "emphasis",
                                strikeThrough = tag == "strikethrough",
                                link = frame.third
                            )
                            if (tag == "emphasis") italicRanges += range
                        }
                    }
                    if (blockStarts.isNotEmpty() && blockStarts.last().first == tag) {
                        val frame = blockStarts.removeLast()
                        var start = frame.second
                        var end = body.length
                        while (start < end && body[start].isWhitespace()) start++
                        while (end > start && body[end - 1].isWhitespace()) end--
                        if (end > start) {
                            val range = TextRange(start, end)
                            blocks += DocumentBlock(
                                frame.third,
                                range,
                                marker = if (frame.third == DocumentBlockType.LIST_ITEM) "•" else null
                            )
                            if (frame.third == DocumentBlockType.HEADING) {
                                styles += InlineStyleRange(range, bold = true)
                            }
                        }
                        if (body.isNotEmpty() && body.last() != '\n') body.append('\n')
                    }
                    if (tag == "tr") {
                        if (body.isNotEmpty() && body.last() == '\t') body.setLength(body.length - 1)
                        if (body.isNotEmpty() && body.last() != '\n') body.append('\n')
                    }
                    if (tag == "list") listDepth = (listDepth - 1).coerceAtLeast(0)
                }

                if (tag == authorPart) authorPart = null
                if (tag == "author" && inAuthor) {
                    if (authorNames.isNotEmpty()) authors.add(authorNames.joinToString(" "))
                    inAuthor = false
                }
                if (capture == "title" && tag == "book-title") {
                    title = captured.toString().trim()
                    capture = null
                }
                if (capture == "annotation" && tag == "annotation") {
                    annotation = captured.toString().trim()
                    capture = null
                }
                if (tag == "body" && inMainBody) inMainBody = false
                if (tag == "title-info") titleInfoDepth = 0
                if (stack.isNotEmpty()) stack.removeLast()
            }
        }
        if (parser.next() == XmlPullParser.END_DOCUMENT) break
    }

    // FB2 binary resources are stored outside the main body as Base64 payloads.
    // Decode them once, with strict per-resource bounds, into app-private cache files.
    if (resourceWriter != null) {
        val binaryPattern = Regex("<binary\\b([^>]*)>([\\s\\S]*?)</binary\\s*>", RegexOption.IGNORE_CASE)
        binaryPattern.findAll(xml).forEach { match ->
            val attributes = match.groupValues[1]
            val id = Regex("""\bid\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(attributes)?.groupValues?.get(1) ?: return@forEach
            val mediaType = Regex("""\bcontent-type\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(attributes)?.groupValues?.get(1) ?: "application/octet-stream"
            val encoded = match.groupValues[2].filterNot { it.isWhitespace() }
            if (encoded.length !in 1..7_000_000) return@forEach
            try {
                val payload = java.util.Base64.getMimeDecoder().decode(encoded)
                if (payload.size <= MAX_EMBEDDED_IMAGE_BYTES) {
                    val cacheKey = resourceWriter(id, mediaType, payload)
                    if (!cacheKey.isNullOrBlank()) {
                        val resourceId = "fb2:$id"
                        extractedBinaryResources[resourceId] = DocumentResource(
                            resourceId, mediaType, cacheKey
                        )
                    }
                }
            } catch (_: Exception) {
                // Invalid image data must not prevent the text from being read.
            }
        }
    }

    require(body.isNotBlank()) { "В FB2 не найден основной текст книги." }
    val parsed = normalizeReadingDocument(
        ReadingDocument(
            text = body.toString(),
            title = title,
            author = authors.distinct().joinToString(", "),
            sourceFormat = "fb2",
            italicRanges = italicRanges,
            blocks = blocks.ifEmpty { paragraphBlocks(body.toString()) },
            styles = styles,
            resources = if (resourceWriter == null) {
                resources.distinctBy { it.id }
            } else {
                resources.distinctBy { it.id }.mapNotNull { extractedBinaryResources[it.id] }
            }
        )
    )
    return Fb2Document(
        parsed.title,
        parsed.author,
        annotation,
        parsed.text,
        parsed.italicRanges,
        parsed.blocks,
        parsed.styles,
        parsed.resources
    )
}
