package com.openreader

import android.content.Context
import android.net.Uri
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Entities
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipInputStream

internal fun extraFormat(name: String, mime: String = ""): String? {
    val lower = name.lowercase()
    return when {
        lower.endsWith(".fb2.zip") || lower.endsWith(".fbz") -> "fbz"
        lower.endsWith(".cbz") || mime == "application/vnd.comicbook+zip" -> "cbz"
        lower.endsWith(".odt") || mime == "application/vnd.oasis.opendocument.text" -> "odt"
        lower.endsWith(".md") || lower.endsWith(".markdown") || mime == "text/markdown" -> "md"
        lower.endsWith(".html") || lower.endsWith(".htm") || mime == "text/html" -> "html"
        else -> null
    }
}

private fun InputStream.bounded(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16384)
    while (true) {
        val n = read(buf)
        if (n < 0) return out.toByteArray()
        require(out.size() + n <= limit) { "Document exceeds safe import size" }
        out.write(buf, 0, n)
    }
}

internal fun zipText(input: InputStream, fb2: Boolean): ByteArray {
    ZipInputStream(input.buffered()).use { zip ->
        var budget = 16_000_000
        var found: ByteArray? = null
        repeat(2048) {
            val item = zip.nextEntry ?: return found ?: error("Missing document in archive")
            if (!item.isDirectory && (if (fb2) item.name.endsWith(".fb2", true) else item.name == "content.xml")) {
                require(found == null) { "Multiple books in archive" }
                found = zip.bounded(minOf(budget, 5_000_000))
                budget -= requireNotNull(found).size
                if (!fb2) return requireNotNull(found)
            } else {
                val buf = ByteArray(16384)
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    budget -= n
                    require(budget >= 0) { "Archive exceeds import limit" }
                }
            }
        }
        error("Too many archive entries")
    }
}

internal fun importMarkup(source: String, format: String): ReadingDocument {
    val html = if (format == "md") HtmlRenderer.builder().escapeHtml(true).build()
        .render(Parser.builder().build().parse(source)) else source
    val doc = Jsoup.parse(html)
    doc.select("script,style,iframe,object,embed,form,noscript").remove()
    doc.select("img").forEach { it.after(org.jsoup.nodes.TextNode(it.attr("alt"))); it.remove() }
    doc.outputSettings().syntax(org.jsoup.nodes.Document.OutputSettings.Syntax.xml)
        .escapeMode(Entities.EscapeMode.xhtml).prettyPrint(false)
    val parsed = parseEpubXhtml("<html>" + doc.body().outerHtml() + "</html>")
    require(parsed.text.isNotBlank()) { "No readable text" }
    return ReadingDocument(parsed.text, doc.title(), sourceFormat = format, blocks = parsed.blocks,
        styles = parsed.styles, italicRanges = parsed.styles.filter { it.italic }.map { it.range })
}

internal fun importOdt(bytes: ByteArray, parser: XmlPullParser): ReadingDocument {
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    parser.setInput(bytes.inputStream(), null)
    val text = StringBuilder()
    val blocks = mutableListOf<DocumentBlock>()
    val ns = "urn:oasis:names:tc:opendocument:xmlns:text:1.0"
    var body = -1
    var paragraph = -1
    var level = 0
    var start = 0
    while (parser.eventType != XmlPullParser.END_DOCUMENT) {
        when (parser.eventType) {
            XmlPullParser.DOCDECL -> error("DTD not supported")
            XmlPullParser.START_TAG -> {
                if (parser.name == "text" && parser.namespace == "urn:oasis:names:tc:opendocument:xmlns:office:1.0") body = parser.depth
                if (body > 0 && parser.namespace == ns) when (parser.name) {
                    "p", "h" -> if (paragraph < 0) {
                        paragraph = parser.depth
                        start = text.length
                        level = if (parser.name == "h") (parser.getAttributeValue(ns, "outline-level")?.toIntOrNull() ?: 1).coerceIn(1,6) else 0
                    }
                    "tab" -> if (paragraph > 0) text.append('\t')
                    "line-break" -> if (paragraph > 0) text.append('\n')
                    "s" -> if (paragraph > 0) text.append(" ".repeat((parser.getAttributeValue(ns, "c")?.toIntOrNull() ?: 1).coerceIn(1,100)))
                }
            }
            XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> if (paragraph > 0) text.append(parser.text.orEmpty())
            XmlPullParser.END_TAG -> {
                if (paragraph == parser.depth) {
                    if (text.length > start) {
                        blocks += DocumentBlock(if (level == 0) DocumentBlockType.PARAGRAPH else DocumentBlockType.HEADING,
                            TextRange(start, text.length), level)
                        text.append('\n')
                    }
                    paragraph = -1
                }
                if (body == parser.depth) body = -1
            }
        }
        require(text.length <= 5_000_000)
        parser.nextToken()
    }
    require(text.isNotBlank()) { "No readable ODT paragraphs" }
    return ReadingDocument(text.toString(), sourceFormat = "odt", blocks = blocks)
}

internal fun readExtra(context: Context, uri: Uri, format: String): ReadingDocument =
    requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
        if (format == "odt") importOdt(zipText(input, false), android.util.Xml.newPullParser())
        else importMarkup(decodeTxtBytes(input.bounded(2_000_000)), format)
    }
