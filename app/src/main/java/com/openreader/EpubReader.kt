package com.openreader

import android.content.Context
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

private val epubHeading = Regex("h[1-6]")
private val epubBold = Regex("font-weight\\s*:\\s*(bold|[6-9]00)")
private val epubItalic = Regex("font-style\\s*:\\s*italic")
private val epubUnderline = Regex("text-decoration[^;]*underline")
private val epubStrike = Regex("text-decoration[^;]*(line-through)")
private val epubSoftWrap = Regex("[ \\t]*[\\r\\n]+[ \\t]*")
private val epubNamedEntities = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
    "nbsp" to "\u00A0", "ndash" to "–", "mdash" to "—", "hellip" to "…",
    "laquo" to "«", "raquo" to "»", "copy" to "©", "reg" to "®",
    "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "bull" to "•"
)
private val epubEntityPattern = Regex("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[A-Za-z][A-Za-z0-9]{1,15});")
private val simpleEpubDoctype = Regex("<!DOCTYPE\\s+[^>\\[]*>", RegexOption.IGNORE_CASE)
private val epubImageAttribute = Regex("""(?:^|\s)(?:src|href|xlink:href)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

private fun resolveEpubRelativePath(chapterPath: String, href: String): String {
    val clean = decodeEpubArchivePath(href.substringBefore('#').substringBefore('?'))
    val base = chapterPath.substringBeforeLast('/', "")
    val parts = mutableListOf<String>()
    for (part in (if (base.isBlank()) clean else "$base/$clean").split('/')) {
        when (part) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
            else -> parts.add(part)
        }
    }
    return parts.joinToString("/")
}

private fun epubImageMediaType(path: String, manifest: Map<String, String>): String =
    manifest[path] ?: when (path.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "webp" -> "image/webp"
        else -> "application/octet-stream"
    }

private fun decodeEpubEntities(value: String): String = epubEntityPattern.replace(value) { match ->
    val entity = match.groupValues[1]
    val code = when {
        entity.startsWith("#x") -> entity.drop(2).toIntOrNull(16)
        entity.startsWith("#") -> entity.drop(1).toIntOrNull()
        else -> null
    }
    when {
        code != null && Character.isValidCodePoint(code) && code !in 0xD800..0xDFFF ->
            String(Character.toChars(code))
        else -> epubNamedEntities[entity] ?: match.value
    }
}

/** Recover readable paragraphs and basic emphasis from imperfect chapter HTML. */
internal fun parseLooseEpubXhtml(
    html: String,
    chapterPath: String = "",
    manifestByPath: Map<String, String> = emptyMap()
): EpubChapterContent {
    val bodyStart = html.indexOf("<body", ignoreCase = true)
    val start = if (bodyStart >= 0) html.indexOf('>', bodyStart).let { if (it >= 0) it + 1 else 0 } else 0
    val bodyEnd = html.indexOf("</body", start, ignoreCase = true).let { if (it >= start) it else html.length }
    val text = StringBuilder()
    val styles = mutableListOf<InlineStyleRange>()
    val headings = mutableListOf<DocumentBlock>()
    val images = mutableListOf<DocumentBlock>()
    val resources = mutableListOf<DocumentResource>()
    val open = mutableListOf<Pair<String, Int>>()
    val blockTags = setOf("p", "div", "section", "article", "li", "blockquote", "tr", "h1", "h2", "h3", "h4", "h5", "h6")
    val styleTags = setOf("b", "strong", "i", "em", "u", "s", "del", "h1", "h2", "h3", "h4", "h5", "h6")
    fun newline() { if (text.isNotEmpty() && text.last() != '\n') text.append('\n') }
    var cursor = start
    while (cursor < bodyEnd) {
        val tagStart = html.indexOf('<', cursor).let { if (it < 0 || it >= bodyEnd) bodyEnd else it }
        text.append(decodeEpubEntities(html.substring(cursor, tagStart)))
        if (tagStart == bodyEnd) break
        val tagEnd = html.indexOf('>', tagStart + 1)
        if (tagEnd < 0 || tagEnd >= bodyEnd) break
        val token = html.substring(tagStart + 1, tagEnd).trim()
        val closing = token.startsWith('/')
        val tag = token.removePrefix("/").takeWhile { it.isLetterOrDigit() }.lowercase()
        if (!closing && tag in setOf("script", "style", "head")) {
            val close = html.indexOf("</$tag", tagEnd + 1, ignoreCase = true)
            cursor = if (close >= 0 && close < bodyEnd) {
                html.indexOf('>', close).let { if (it >= 0) it + 1 else bodyEnd }
            } else bodyEnd
            continue
        }
        if (tag == "br" || tag in blockTags) newline()
        if (!closing && tag in setOf("img", "image")) {
            val href = epubImageAttribute.find(token)?.groupValues?.get(1)
            if (href != null) {
                val path = resolveEpubRelativePath(chapterPath, decodeEpubEntities(href))
                val id = "epub:$path"
                resources += DocumentResource(id, epubImageMediaType(path, manifestByPath), path)
                val offset = text.length
                text.append('\uFFFC')
                images += DocumentBlock(DocumentBlockType.IMAGE, TextRange(offset, offset + 1), resourceId = id)
            }
        }
        if (tag in styleTags) {
            if (!closing && !token.endsWith('/') && open.size < 128) open += tag to text.length
            if (closing) {
                val index = open.indexOfLast { it.first == tag }
                if (index >= 0) {
                    val from = open.removeAt(index).second
                    val end = text.length
                    if (end > from) {
                        val range = TextRange(from, end)
                        val heading = tag.length == 2 && tag[0] == 'h' && tag[1] in '1'..'6'
                        if (heading) headings += DocumentBlock(DocumentBlockType.HEADING, range, tag[1].digitToInt())
                        styles += InlineStyleRange(range, bold = heading || tag in setOf("b", "strong"),
                            italic = tag in setOf("i", "em"), underline = tag == "u", strikeThrough = tag in setOf("s", "del"))
                    }
                }
            }
        }
        cursor = tagEnd + 1
    }
    val blocks = paragraphBlocks(text.toString()) + headings + images
    return EpubChapterContent(text.toString(), blocks, styles, resources.distinctBy { it.id })
}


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
    // Common EPUB 2 chapters declare an XHTML doctype. The chapter needs no DTD
    // to render, and HTML named entities can be represented as XML character references.
    val normalizedXml = simpleEpubDoctype.replace(xml, "").let { source ->
        epubEntityPattern.replace(source) { match ->
            val entity = match.groupValues[1]
            val value = epubNamedEntities[entity]
            if (value != null && entity !in setOf("amp", "lt", "gt", "quot", "apos"))
                value.codePoints().toArray().joinToString("") { "&#$it;" } else match.value
        }
    }
    // The input is already decoded to characters. Passing a byte stream with the
    // original XML declaration could make a UTF-16 declaration reinterpret UTF-8 bytes.
    val document = builder.parse(org.xml.sax.InputSource(java.io.StringReader(normalizedXml)))
    val bodyNodes = document.getElementsByTagNameNS("*", "body")
    val root = if (bodyNodes.length > 0) bodyNodes.item(0) else document.documentElement

    val text = StringBuilder()
    val blocks = mutableListOf<DocumentBlock>()
    val styles = mutableListOf<InlineStyleRange>()
    val resources = mutableListOf<DocumentResource>()

    fun localName(element: Element): String =
        (element.localName ?: element.tagName.substringAfter(':')).lowercase()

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

    fun appendNode(node: Node, depth: Int = 0, preserve: Boolean = false) {
        require(depth < 128) { "Слишком глубокая структура главы EPUB." }
        if (node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE) {
            val value = node.nodeValue.orEmpty()
            // Ignore indentation between blocks, including bare NBSP. Keep explicit
            // spacer paragraphs, non-breaking spaces in prose and preformatted text.
            if (preserve) text.append(value)
            else if (value.isBlank() && (text.isEmpty() || text.last() == '\n')) {
                val parent = node.parentNode as? Element
                if (parent != null && localName(parent) == "p" && '\u00a0' in value) text.append('\u00a0')
            } else {
                val prose = if ('\n' in value || '\r' in value) epubSoftWrap.replace(value, " ") else value
                text.append(prose)
            }
            return
        }
        if (node !is Element) {
            val children = node.childNodes
            for (i in 0 until children.length) appendNode(children.item(i), depth + 1)
            return
        }

        val tag = localName(node)
        val blockType = when {
            tag.matches(epubHeading) -> DocumentBlockType.HEADING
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
                val resourcePath = resolveEpubRelativePath(chapterPath, href)
                val resourceId = "epub:$resourcePath"
                val mediaType = epubImageMediaType(resourcePath, manifestByPath)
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
            val literal = preserve || tag == "pre" || node.getAttribute("xml:space") == "preserve"
            for (i in 0 until children.length) appendNode(children.item(i), depth + 1, literal)
        }

        val end = text.length
        if (end > start) {
            val range = TextRange(start, end)
            if (blockType != null) {
                val level = if (tag.matches(epubHeading)) tag.last().digitToInt() else 0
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
                epubBold.containsMatchIn(css)
            val italic = tag in setOf("i", "em", "cite", "dfn") ||
                epubItalic.containsMatchIn(css)
            val underline = tag == "u" ||
                epubUnderline.containsMatchIn(css)
            val strike = tag in setOf("s", "strike", "del") ||
                epubStrike.containsMatchIn(css)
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

            // A navigation label is safe to style only at a matching standalone
            // line in its declared spine file. Never substitute a nearby paragraph.
            val navigation = mutableMapOf<String, MutableMap<String, Int>>()
            for (item in manifestItems.filter {
                "nav" in it.getAttribute("properties").split(" ") ||
                    it.getAttribute("media-type") == "application/x-dtbncx+xml"
            }.take(2)) {
                try {
                    val path = resolve(rootFile, item.getAttribute("href"))
                    val xml = decodeXmlBytes(readEntry(path, 1_000_000))
                    val doc = parseXml(simpleEpubDoctype.replace(xml, "").toByteArray())
                    val ncx = path.endsWith(".ncx", true)
                    for (link in elements(doc, if (ncx) "content" else "a").take(4000)) {
                        val href = link.getAttribute(if (ncx) "src" else "href")
                        if (href.isBlank() || ':' in href) continue
                        val label = if (ncx) (link.parentNode as? Element)
                            ?.getElementsByTagNameNS("*", "navLabel")?.item(0)?.textContent else link.textContent
                        val name = label.orEmpty().trim()
                        if (name.length !in 1..120) continue
                        var parent = link.parentNode
                        var depth = 0
                        var toc = ncx
                        while (parent is Element) {
                            val tag = localName(parent)
                            if (tag == "li" || tag == "navpoint") depth++
                            if (tag == "nav" && (parent.getAttribute("epub:type") == "toc" ||
                                    parent.getAttribute("role") == "doc-toc")) toc = true
                            parent = parent.parentNode
                        }
                        if (toc) navigation.getOrPut(resolve(path, href)) { mutableMapOf() }[name] = depth.coerceIn(1, 6)
                    }
                } catch (_: Exception) { /* Optional TOC must not prevent spine reading. */ }
            }
            spineItems.forEach { ref ->
                val idref = ref.getAttribute("idref")
                val href = manifest[idref]?.first
                    ?: error("В EPUB spine ссылается на отсутствующий manifest item: $idref")
                val chapterPath = resolve(rootFile, href)
                val entry = zip.getEntry(chapterPath)
                    ?: error("В EPUB отсутствует раздел из spine: $chapterPath")
                require(!entry.isDirectory) { "Раздел EPUB указывает на папку: $chapterPath" }
                val chapterBytes = readEntry(chapterPath)
                val chapterHtml = decodeXmlBytes(chapterBytes)
                // Valid XHTML keeps lists, links and block styles regardless of chapter size.
                val fragment = try {
                    parseEpubXhtml(chapterHtml, chapterPath, manifestByPath)
                } catch (error: Exception) {
                    parseLooseEpubXhtml(chapterHtml, chapterPath, manifestByPath)
                }
                if (combined.isNotEmpty() && combined.last() != '\n') combined.append("\n\n")
                val offset = combined.length
                combined.append(fragment.text)
                navigation[chapterPath]?.let { names ->
                    val matches = mutableMapOf<String, Int>()
                    var start = 0
                    for (line in fragment.text.lineSequence()) {
                        val name = line.trim()
                        if (name in names) matches[name] = if (name in matches) -1 else start + line.indexOf(name)
                        start += line.length + 1
                    }
                    for ((name, at) in matches) {
                        if (at < 0 || fragment.blocks.any { it.type == DocumentBlockType.HEADING && it.range.start == at }) continue
                        blocks += DocumentBlock(DocumentBlockType.HEADING,
                            TextRange(offset + at, offset + at + name.length), names.getValue(name))
                    }
                }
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
