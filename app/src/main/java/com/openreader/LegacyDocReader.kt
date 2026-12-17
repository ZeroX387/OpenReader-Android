package com.openreader

import android.content.Context
import android.net.Uri
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.apache.poi.poifs.filesystem.POIFSFileSystem
import java.io.File
import java.io.FileOutputStream

internal fun readLegacyDocText(context: Context, uri: Uri): ReadingDocument {
    // HWPF/POIFS can read from a seekable file directly. Avoid feeding it a
    // generic ContentResolver stream, which forces POI to buffer the OLE2 file.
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
                            error("Документ DOC слишком большой (лимит 35 МБ).")
                        }
                        output.write(buffer, 0, count)
                    }
                    // The temporary cache file is consumed immediately after close.
                    // A forced fsync only adds latency; closing the stream flushes it.
                }
            } ?: error("Не удалось открыть DOC-файл.")
        }

        if (inputFile.length() > 35_000_000L) {
            error("Документ DOC слишком большой (лимит 35 МБ).")
        }
        require(inputFile.length() > 0L) { "DOC-файл пуст." }

        val extracted = POIFSFileSystem(inputFile).use { filesystem ->
            val document = HWPFDocument(filesystem)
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

        val rawText = extracted.first
        val styles = extracted.second
        val normalized = normalizeLegacyDocReadingDocument(rawText, styles)
        require(normalized.text.isNotBlank()) { "В документе DOC не найден текст." }
        require(normalized.text.length <= 5_000_000) { "В документе DOC слишком много текста для этой версии." }
        return normalized
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        if (e.message?.contains("лимит 35 МБ") == true ||
            e.message?.contains("DOC-файл пуст") == true ||
            e.message?.contains("Не удалось открыть DOC-файл") == true) throw e
        val rootCause = generateSequence(e as Throwable?) { it.cause }.lastOrNull()
        val detail = if (rootCause != null) {
            " (" + rootCause.javaClass.simpleName +
                (rootCause.message?.let { ": " + it } ?: "") + ")"
        } else ""
        android.util.Log.e("OpenReaderDOC", "Failed to parse legacy DOC", e)
        throw IllegalArgumentException(
            "Не удалось прочитать старый документ Word.$detail Возможно, файл повреждён, защищён паролем или имеет неподдерживаемую версию.",
            e
        )
    } finally {
        if (existingFile == null) inputFile.delete()
    }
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
