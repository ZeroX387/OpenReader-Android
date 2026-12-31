package com.openreader

import android.content.Context
import android.net.Uri
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.apache.poi.poifs.filesystem.OfficeXmlFileException
import org.apache.poi.poifs.filesystem.POIFSFileSystem
import java.io.File
import java.io.FileOutputStream

private class DocImportException(message: String) : IllegalArgumentException(message)

internal class WebPageInsteadOfWord : IllegalArgumentException("HTML instead of Word")

internal fun readLegacyDocText(context: Context, uri: Uri): ReadingDocument {
    val existingFile = if (uri.scheme == "file") {
        File(uri.path ?: error("Некорректный путь к DOC-файлу."))
    } else null
    if (existingFile != null && !existingFile.isFile) error("DOC-файл не найден.")

    val inputFile = existingFile ?: File.createTempFile("openreader_doc_", ".doc", context.cacheDir)
    try {
        if (existingFile == null) {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(inputFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 35_000_000L) {
                            throw DocImportException("Документ DOC слишком большой (лимит 35 МБ).")
                        }
                        output.write(buffer, 0, count)
                    }
                }
            } ?: throw DocImportException("Не удалось открыть DOC-файл.")
        }
        return parseLegacyDocFile(inputFile, uri.toString()) { source, id, type, bytes ->
            storeEmbeddedBookResource(context, source, id, type, bytes)
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException || e is WordSizeLimit) throw e
        if (e is DocImportException || e is WebPageInsteadOfWord) throw e
        // POI messages may include file paths or directory entries. MainActivity logs this error.
        if (com.openreader.BuildConfig.DEBUG) android.util.Log.e("OpenReaderDOC", "DOC import failed: ${e.javaClass.simpleName}")
        throw DocImportException("Не удалось прочитать DOC. Проверьте доступ к файлу и формат документа.")
    } finally {
        if (existingFile == null) inputFile.delete()
    }
}

internal fun parseLegacyDocFile(
    inputFile: File,
    sourceUri: String = "",
    parserFactory: () -> org.xmlpull.v1.XmlPullParser = { android.util.Xml.newPullParser() },
    resourceWriter: ((String, String, String, ByteArray) -> DocumentResource?)? = null
): ReadingDocument {
    if (inputFile.length() > 35_000_000L) {
        throw DocImportException("Документ DOC слишком большой (лимит 35 МБ).")
    }
    if (inputFile.length() == 0L) throw DocImportException("DOC-файл пуст.")

    val header = inputFile.inputStream().use { input ->
        val buffer = ByteArray(64)
        val count = input.read(buffer)
        if (count > 0) buffer.copyOf(count) else byteArrayOf()
    }
    if (isRtfDocument(header)) return parseRtfDocument(inputFile.readBytes())
    val prefix = header.toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
    if (prefix.startsWith("<!doctype html",true) || prefix.startsWith("<html",true)) {
        if (inputFile.length() > 2_000_000) throw WordSizeLimit()
        val html = org.jsoup.Jsoup.parse(inputFile, null)
        // A download/login screen is not a Word document. Never execute scripts or follow links.
        if (html.select("script, form, iframe").isNotEmpty() &&
            html.select("p,article,pre,h1,h2,table").isEmpty()) throw WebPageInsteadOfWord()
        return importMarkup(html.outerHtml(), "html")
    }

    if (header.size >= 4 && header[0] == 0x50.toByte() && header[1] == 0x4b.toByte()) {
        try {
            return inputFile.inputStream().buffered().use {
                parseDocxArchive(it, sourceUri, parserFactory, requireWordBody = true, resourceWriter = resourceWriter)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || e is WordSizeLimit) throw e
            throw DocImportException("ZIP не удалось открыть как DOCX. Проверьте структуру word/document.xml и размер документа.")
        }
    }

    val container = try {
        POIFSFileSystem(inputFile, true)
    } catch (_: OfficeXmlFileException) {
        throw DocImportException("Не удалось определить структуру ZIP-документа Word.")
    }
    val extracted = container.use { filesystem ->
        val entries = filesystem.root.entryNames
        if (entries.none { it.equals("WordDocument", ignoreCase = true) }) {
            if ("EncryptedPackage" in entries && "EncryptionInfo" in entries) {
                throw DocImportException("Зашифрованные документы Office не поддерживаются.")
            }
            throw DocImportException("В контейнере DOC отсутствует обязательный поток WordDocument.")
        }
        val document = try {
            HWPFDocument(filesystem)
        } catch (_: org.apache.poi.EncryptedDocumentException) {
            throw DocImportException("Зашифрованные документы Office не поддерживаются.")
        } catch (_: org.apache.poi.hwpf.OldWordFileFormatException) {
            throw DocImportException("Документы Word до версии 97 не поддерживаются.")
        }
        try {
            val extractor = WordExtractor(document)
            try {
                val rawText = extractor.text
                val range = document.range
                val styles = (0 until range.numCharacterRuns()).mapNotNull { index ->
                    val run = range.getCharacterRun(index)
                    if (run.endOffset <= run.startOffset) return@mapNotNull null
                    val bold = run.isBold
                    val italic = run.isItalic
                    val underline = run.underlineCode.toInt() != 0
                    val strike = run.isStrikeThrough
                    if (!bold && !italic && !underline && !strike) null
                    else InlineStyleRange(
                        TextRange(run.startOffset, run.endOffset),
                        bold = bold,
                        italic = italic,
                        underline = underline,
                        strikeThrough = strike
                    )
                }
                rawText to styles
            } finally {
                try { extractor.close() } catch (_: Exception) {}
            }
        } finally {
            try { document.close() } catch (_: Exception) {}
        }
    }

    val normalized = normalizeLegacyDocReadingDocument(extracted.first, extracted.second)
    if (normalized.text.isBlank()) throw DocImportException("В документе DOC не найден текст.")
    if (normalized.text.length > 5_000_000) {
        throw DocImportException("В документе DOC слишком много текста для этой версии.")
    }
    return normalized
}

internal fun normalizeLegacyDocReadingDocument(
    rawText: String,
    styles: List<InlineStyleRange>
): ReadingDocument = normalizeReadingDocument(
    ReadingDocument(
        text = rawText,
        sourceFormat = "doc",
        italicRanges = styles.filter { it.italic }.map { it.range },
        styles = styles
    )
)
