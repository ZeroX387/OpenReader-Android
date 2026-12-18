package com.openreader

import android.content.Context
import android.net.Uri
import android.text.Html
import android.graphics.Typeface
import android.text.style.StyleSpan
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node


internal data class EpubChapterContent(
    val text: String,
    val blocks: List<DocumentBlock>,
    val styles: List<InlineStyleRange>,
    val resources: List<DocumentResource>
)

internal fun parseEpubXhtml(
    xml: String,
    chapterPath: String = "",
    manifestByPath: Map<String, String> = emptyMap()
): EpubChapterContent {
    val factory = DocumentBuilderFactory.newInstance()
    factory.isNamespaceAware = true
    factory.isExpandEntityReferences = false
    try { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Exception) { }
    try { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) } catch (_: Exception) { }
    try { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) } catch (_: Exception) { }
    try { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) } catch (_: Exception) { }
    val builder = factory.newDocumentBuilder()
    builder.setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
    // The input is already decoded to characters. Passing a byte stream with the
    // original XML declaration could make a UTF-16 declaration reinterpret UTF-8 bytes.
    val document = builder.parse(org.xml.sax.InputSource(java.io.StringReader(xml)))
    val bodyNodes = document.getElementsByTagNameNS("*", "body")
    val root = if (bodyNodes.length > 0) bodyNodes.item(0) else document.documentElement

    val text = StringBuilder()
    val blocks = mutableListOf<DocumentBlock>()
    val styles = mutableListOf<InlineStyleRange>()
    val resources = mutableListOf<DocumentResource>()

    fun localName(element: Element): String =
        (element.localName ?: element.tagName.substringAfter(':')).lowercase()

    fun resolveResource(href: String): String {
        val clean = href.substringBefore('#').substringBefore('?')
        val decoded = try {
            java.net.URLDecoder.decode(clean.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) { clean }
        val base = chapterPath.substringBeforeLast('/', "")
        val combined = if (base.isBlank()) decoded else "$base/$decoded"
        val parts = mutableListOf<String>()
        for (part in combined.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(part)
            }
        }
        return parts.joinToString("/")
    }

    fun listItemMarker(element: Element): String {
        val parent = element.parentNode as? Element
        if (parent == null || localName(parent) != "ol") return "•"
        var number = 1
        var sibling = element.previousSibling
        while (sibling != null) {
            if (sibling is Element && localName(sibling) == "li") number++
            sibling = sibling.previousSibling
        }
        return "$number."
    }

    fun appendNode(node: Node) {
        if (node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE) {
            val value = node.nodeValue.orEmpty()
            if (value.isNotBlank() || !value.contains('\n')) text.append(value)
            return
        }
        if (node !is Element) {
            val children = node.childNodes
            for (i in 0 until children.length) appendNode(children.item(i))
            return
        }

        val tag = localName(node)
        val blockType = when {
            tag.matches(Regex("h[1-6]")) -> DocumentBlockType.HEADING
            tag == "li" -> DocumentBlockType.LIST_ITEM
            tag in setOf("blockquote", "q") -> DocumentBlockType.BLOCK_QUOTE
            tag == "table" -> DocumentBlockType.TABLE
            tag in setOf("p", "div", "section", "article", "figcaption", "pre") -> DocumentBlockType.PARAGRAPH
            else -> null
        }
        if (blockType != null && text.isNotEmpty() && text.last() != '\n') text.append('\n')
        if (tag in setOf("td", "th") && text.isNotEmpty() && text.last() != '\n' && text.last() != '\t') {
            text.append('\t')
        }
        val start = text.length

        if (tag == "br") {
            text.append('\n')
        } else if (tag == "img" || tag == "image") {
            val href = when {
                node.hasAttribute("src") -> node.getAttribute("src")
                node.hasAttribute("href") -> node.getAttribute("href")
                node.hasAttributeNS("http://www.w3.org/1999/xlink", "href") ->
                    node.getAttributeNS("http://www.w3.org/1999/xlink", "href")
                else -> ""
            }
            if (href.isNotBlank()) {
                val resourcePath = resolveResource(href)
                val resourceId = "epub:$resourcePath"
                val mediaType = manifestByPath[resourcePath]
                    ?: when (resourcePath.substringAfterLast('.', "").lowercase()) {
                        "jpg", "jpeg" -> "image/jpeg"
                        "png" -> "image/png"
                        "gif" -> "image/gif"
                        "svg" -> "image/svg+xml"
                        "webp" -> "image/webp"
                        else -> "application/octet-stream"
                    }
                resources += DocumentResource(resourceId, mediaType, resourcePath)
                text.append('\uFFFC')
                blocks += DocumentBlock(
                    DocumentBlockType.IMAGE,
                    TextRange(start, start + 1),
                    resourceId = resourceId
                )
            }
        } else {
            val children = node.childNodes
            for (i in 0 until children.length) appendNode(children.item(i))
        }

        val end = text.length
        if (end > start) {
            val range = TextRange(start, end)
            if (blockType != null) {
                val level = if (tag.matches(Regex("h[1-6]"))) tag.last().digitToInt() else 0
                blocks += DocumentBlock(
                    blockType,
                    range,
                    level = level,
                    marker = if (blockType == DocumentBlockType.LIST_ITEM) listItemMarker(node) else null
                )
                if (blockType == DocumentBlockType.HEADING) styles += InlineStyleRange(range, bold = true)
            }

            val css = node.getAttribute("style").lowercase()
            val bold = tag in setOf("b", "strong") ||
                Regex("font-weight\\s*:\\s*(bold|[6-9]00)").containsMatchIn(css)
            val italic = tag in setOf("i", "em", "cite", "dfn") ||
                Regex("font-style\\s*:\\s*italic").containsMatchIn(css)
            val underline = tag == "u" ||
                Regex("text-decoration[^;]*underline").containsMatchIn(css)
            val strike = tag in setOf("s", "strike", "del") ||
                Regex("text-decoration[^;]*(line-through)").containsMatchIn(css)
            val link = if (tag == "a") node.getAttribute("href").takeIf { it.isNotBlank() } else null
            if (bold || italic || underline || strike || link != null) {
                styles += InlineStyleRange(range, bold, italic, underline, strike, link)
            }
        }

        if (tag == "tr") {
            if (text.isNotEmpty() && text.last() == '\t') text.setLength(text.length - 1)
            if (text.isNotEmpty() && text.last() != '\n') text.append('\n')
        } else if (blockType != null && text.isNotEmpty() && text.last() != '\n') {
            text.append('\n')
        }
    }

    appendNode(root)
    return EpubChapterContent(text.toString(), blocks, styles, resources.distinctBy { it.id })
}

internal fun epubTextSignature(text: String): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { byte -> "%02x".format(byte) }
}

internal data class EpubDocument(
    val title: String,
    val author: String,
    val text: String,
    val italicRanges: List<TextRange> = emptyList(),
    val blocks: List<DocumentBlock> = emptyList(),
    val styles: List<InlineStyleRange> = emptyList(),
    val resources: List<DocumentResource> = emptyList()
)

/** Reads the EPUB package and spine while retaining the XHTML structure in the common model. */
internal fun readEpub(context: Context, uri: Uri): EpubDocument {
    val archiveFile = java.io.File.createTempFile("openreader_epub_", ".zip", context.cacheDir)
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            java.io.FileOutputStream(archiveFile).use { output ->
                val buffer = ByteArray(64 * 1024)
                var copiedBytes = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    copiedBytes += count
                    if (copiedBytes > 50_000_000L) {
                        error("Исходный EPUB слишком большой (лимит 50 МБ).")
                    }
                    output.write(buffer, 0, count)
                }
            }
        } ?: error("Не удалось открыть EPUB.")

        return parseEpubArchive(archiveFile, uri.toString()) { sourceUri, id, mediaType, bytes ->
            storeEmbeddedBookResource(context, sourceUri, id, mediaType, bytes)
        }
    } finally {
        archiveFile.delete()
    }
}

internal fun parseEpubArchive(
    archiveFile: java.io.File,
    sourceUri: String,
    resourceWriter: ((String, String, String, ByteArray) -> DocumentResource?)? = null
): EpubDocument {
        ZipFile(archiveFile).use { zip ->
            val entries = zip.entries()
            var declaredExpandedBytes = 0L
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                if (entry.size >= 0L) {
                    declaredExpandedBytes += entry.size
                    if (declaredExpandedBytes > 35_000_000L) {
                        error("EPUB слишком большой (лимит 35 МБ распакованных данных).")
                    }
                }
            }

            var readExpandedBytes = 0L
            fun readEntry(path: String, maxEntryBytes: Int = 35_000_000): ByteArray {
                val entry = zip.getEntry(path) ?: error("В EPUB отсутствует файл: $path")
                require(!entry.isDirectory) { "Некорректная структура EPUB." }
                val output = ByteArrayOutputStream(
                    if (entry.size in 1L..1_048_576L) entry.size.toInt() else 8192
                )
                zip.getInputStream(entry).use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        readExpandedBytes += count
                        if (readExpandedBytes > 35_000_000L) {
                            error("EPUB слишком большой (лимит 35 МБ распакованных данных).")
                        }
                        if (output.size() + count > maxEntryBytes) {
                            error("Ресурс EPUB превышает допустимый размер.")
                        }
                        output.write(buffer, 0, count)
                    }
                }
                return output.toByteArray()
            }

            fun parseXml(bytes: ByteArray): org.w3c.dom.Document {
                val factory = DocumentBuilderFactory.newInstance()
                factory.isNamespaceAware = true
                factory.isExpandEntityReferences = false
                try { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Exception) { }
                try { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) } catch (_: Exception) { }
                try { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) } catch (_: Exception) { }
                try { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) } catch (_: Exception) { }
                val builder = factory.newDocumentBuilder()
                builder.setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
                return builder.parse(ByteArrayInputStream(bytes))
            }

            fun elements(parent: org.w3c.dom.Document, name: String): List<Element> {
                val nodes = parent.getElementsByTagNameNS("*", name)
                return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
            }

            fun localName(element: Element): String =
                (element.localName ?: element.tagName.substringAfter(':')).lowercase()

            fun resolve(baseFile: String, href: String): String {
                val cleanHref = decodeEpubArchivePath(href.substringBefore('#').substringBefore('?'))
                val base = baseFile.substringBeforeLast('/', "")
                val parts = mutableListOf<String>()
                val combined = if (base.isBlank()) cleanHref else "$base/$cleanHref"
                for (part in combined.split('/')) {
                    when (part) {
                        "", "." -> Unit
                        ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                        else -> parts.add(part)
                    }
                }
                return parts.joinToString("/")
            }

            val container = parseXml(readEntry("META-INF/container.xml"))
            val rootFile = elements(container, "rootfile")
                .firstOrNull { it.getAttribute("media-type") == "application/oebps-package+xml" }
                ?.getAttribute("full-path")?.takeIf { it.isNotBlank() }
                ?: elements(container, "rootfile").firstOrNull()
                    ?.getAttribute("full-path")?.takeIf { it.isNotBlank() }
                ?: error("В EPUB не найден файл описания.")
            val opf = parseXml(readEntry(rootFile))
            val title = elements(opf, "title").firstOrNull()?.textContent?.trim().orEmpty()
            val author = elements(opf, "creator").firstOrNull()?.textContent?.trim().orEmpty()
            val manifestItems = elements(opf, "item")
            require(manifestItems.isNotEmpty()) { "В EPUB пустой manifest." }
            require(manifestItems.all {
                it.getAttribute("id").isNotBlank() &&
                    it.getAttribute("href").isNotBlank() &&
                    it.getAttribute("media-type").isNotBlank()
            }) { "В EPUB некорректная запись manifest." }
            val manifest = manifestItems.associate { item ->
                item.getAttribute("id") to (item.getAttribute("href") to item.getAttribute("media-type"))
            }
            val manifestByPath = manifest.values.associate { (href, mediaType) ->
                resolve(rootFile, href) to mediaType
            }
            val spine = elements(opf, "spine").firstOrNull()
                ?: error("В EPUB не найден порядок чтения (spine).")
            val spineItems = (0 until spine.childNodes.length)
                .mapNotNull { spine.childNodes.item(it) as? Element }
                .filter { localName(it) == "itemref" }
                .filter { it.getAttribute("linear").lowercase() != "no" }
            require(spineItems.isNotEmpty()) { "В EPUB нет основных разделов для чтения." }

            val combined = StringBuilder()
            val blocks = mutableListOf<DocumentBlock>()
            val styles = mutableListOf<InlineStyleRange>()
            val resources = mutableListOf<DocumentResource>()

            spineItems.forEach { ref ->
                val idref = ref.getAttribute("idref")
                val href = manifest[idref]?.first
                    ?: error("В EPUB spine ссылается на отсутствующий manifest item: $idref")
                val chapterPath = resolve(rootFile, href)
                val entry = zip.getEntry(chapterPath)
                    ?: error("В EPUB отсутствует раздел из spine: $chapterPath")
                require(!entry.isDirectory) { "Раздел EPUB указывает на папку: $chapterPath" }
                val chapterBytes = readEntry(chapterPath)
                val fragment = try {
                    parseEpubXhtml(
                        decodeXmlBytes(chapterBytes),
                        chapterPath,
                        manifestByPath
                    )
                } catch (error: Exception) {
                    android.util.Log.w(
                        "OpenReaderEPUB",
                        "XHTML parsing failed; using text fallback: ${error.javaClass.simpleName}"
                    )
                    // Retain readable text for imperfect XHTML while marking semantics unavailable.
                    val html = decodeXmlBytes(chapterBytes)
                    val body = Regex("<body\\b[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE)
                        .find(html)?.groupValues?.get(1) ?: html
                    val styled = Html.fromHtml(
                        body.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n"),
                        Html.FROM_HTML_MODE_COMPACT
                    )
                    if (combined.isNotEmpty() && combined.last() != '\n') combined.append("\n\n")
                    val offset = combined.length
                    combined.append(styled)
                    styled.getSpans(0, styled.length, StyleSpan::class.java)
                        .filter { (it.style and Typeface.ITALIC) != 0 }
                        .forEach { span ->
                            val spanStart = styled.getSpanStart(span).coerceIn(0, styled.length)
                            val spanEnd = styled.getSpanEnd(span).coerceIn(spanStart, styled.length)
                            if (spanEnd > spanStart) styles += InlineStyleRange(
                                TextRange(offset + spanStart, offset + spanEnd), italic = true
                            )
                        }
                    return@forEach
                }
                if (combined.isNotEmpty() && combined.last() != '\n') combined.append("\n\n")
                val offset = combined.length
                combined.append(fragment.text)
                fragment.blocks.forEach { block ->
                    blocks += block.copy(
                        range = TextRange(block.range.start + offset, block.range.end + offset)
                    )
                }
                fragment.styles.forEach { style ->
                    styles += style.copy(
                        range = TextRange(style.range.start + offset, style.range.end + offset)
                    )
                }
                resources += fragment.resources
            }

            require(combined.isNotBlank()) { "Не найдены читаемые главы EPUB." }
            // Extract only referenced raster images, with per-file and archive-wide limits.
            val extractedResources = resources.distinctBy { it.id }.mapNotNull { resource ->
                val entry = zip.getEntry(resource.cacheKey) ?: return@mapNotNull null
                if (entry.isDirectory || entry.size == 0L ||
                    entry.size > MAX_EMBEDDED_IMAGE_BYTES.toLong()
                ) return@mapNotNull null
                val bytes = try {
                    readEntry(resource.cacheKey, MAX_EMBEDDED_IMAGE_BYTES)
                } catch (_: Exception) {
                    null
                } ?: return@mapNotNull null
                resourceWriter?.invoke(
                    sourceUri,
                    resource.id,
                    resource.mediaType,
                    bytes
                )
            }
            val raw = ReadingDocument(
                text = combined.toString(),
                title = title,
                author = author,
                sourceFormat = "epub",
                italicRanges = styles.filter { it.italic }.map { it.range },
                blocks = blocks.ifEmpty { paragraphBlocks(combined.toString()) },
                styles = styles,
                resources = extractedResources
            )
            val normalized = normalizeReadingDocument(raw)
            return EpubDocument(
                normalized.title,
                normalized.author,
                normalized.text,
                normalized.italicRanges,
                normalized.blocks,
                normalized.styles,
                normalized.resources
            )
        }
}

private fun decodeEpubArchivePath(value: String): String = try {
    java.net.URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
} catch (_: Exception) {
    value
}
