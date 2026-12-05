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

internal data class EpubDocument(val title: String, val author: String, val text: String, val italicRanges: List<TextRange> = emptyList())

/**
 * Reads only the EPUB package metadata and spine documents.
 *
 * The previous implementation inflated every archive entry into a Map<String, ByteArray>.
 * Images, fonts and other resources therefore stayed in memory even though the text reader
 * never used them. A temporary archive file lets ZipFile seek directly to the entries needed
 * for text extraction while keeping the original SAF URI and offline workflow unchanged.
 */
internal fun readEpub(context: Context, uri: Uri): EpubDocument {
    val archiveFile = java.io.File.createTempFile("openreader_epub_", ".zip", context.cacheDir)
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            java.io.FileOutputStream(archiveFile).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
                // This is a disposable cache copy; closing the stream flushes it.
                // A forced fsync here only delays opening large EPUBs.
            }
        } ?: error("Не удалось открыть EPUB.")

        ZipFile(archiveFile).use { zip ->
            val entries = zip.entries()
            var declaredExpandedBytes = 0L
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val size = entry.size
                if (size >= 0L) {
                    declaredExpandedBytes += size
                    if (declaredExpandedBytes > 35_000_000L) {
                        error("EPUB слишком большой (лимит 35 МБ распакованных данных).")
                    }
                }
            }

            var readExpandedBytes = 0L
            fun readEntry(path: String): ByteArray {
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
                        output.write(buffer, 0, count)
                    }
                }
                return output.toByteArray()
            }

            fun xml(bytes: ByteArray): org.w3c.dom.Document {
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

            val container = xml(readEntry("META-INF/container.xml"))
            val rootFile = elements(container, "rootfile").firstOrNull()
                ?.getAttribute("full-path")?.takeIf { it.isNotBlank() }
                ?: error("В EPUB не найден файл описания.")
            val opf = xml(readEntry(rootFile))
            val title = elements(opf, "title").firstOrNull()?.textContent?.trim().orEmpty()
            val author = elements(opf, "creator").firstOrNull()?.textContent?.trim().orEmpty()
            val manifest = elements(opf, "item").associate {
                it.getAttribute("id") to it.getAttribute("href")
            }
            val base = rootFile.substringBeforeLast('/', "")
            fun resolve(href: String): String {
                val parts = mutableListOf<String>()
                for (part in (if (base.isBlank()) href else "$base/$href").substringBefore('#').split('/')) {
                    when (part) {
                        "", "." -> Unit
                        ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                        else -> parts.add(part)
                    }
                }
                return parts.joinToString("/")
            }

            val combinedText = StringBuilder()
            val italicRanges = mutableListOf<TextRange>()
            elements(opf, "itemref").forEach { ref ->
                val href = manifest[ref.getAttribute("idref")] ?: return@forEach
                val entryPath = resolve(href)
                val entry = zip.getEntry(entryPath) ?: return@forEach
                if (entry.isDirectory) return@forEach
                val html = readEntry(entryPath).toString(Charsets.UTF_8)
                val body = Regex("<body\\b[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.get(1) ?: html
                // Keep list content; removing the entire <ul> silently discarded book text.
                val lineAwareBody = body.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
                val styled = Html.fromHtml(lineAwareBody, Html.FROM_HTML_MODE_COMPACT)
                val sectionText = styled.toString()
                if (sectionText.isNotBlank()) {
                    if (combinedText.isNotEmpty()) combinedText.append("\n\n")
                    val offset = combinedText.length
                    combinedText.append(sectionText)
                    styled.getSpans(0, styled.length, StyleSpan::class.java)
                        .filter { (it.style and Typeface.ITALIC) != 0 }
                        .forEach { span ->
                            val spanStart = styled.getSpanStart(span).coerceIn(0, styled.length)
                            val spanEnd = styled.getSpanEnd(span).coerceIn(spanStart, styled.length)
                            if (spanEnd > spanStart) {
                                italicRanges.add(TextRange(offset + spanStart, offset + spanEnd))
                            }
                        }
                }
            }
            if (combinedText.isBlank()) error("Не найдены читаемые главы EPUB.")
            val normalized = normalizeBookText(combinedText.toString(), italicRanges)
            return EpubDocument(title, author, normalized.text, normalized.italicRanges)
        }
    } finally {
        archiveFile.delete()
    }
}
