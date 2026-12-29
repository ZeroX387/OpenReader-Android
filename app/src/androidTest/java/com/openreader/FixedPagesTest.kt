package com.openreader

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.openreader.pdf.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.*
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class FixedPagesTest {
    @Test fun localizedLibrary() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun strings(code: String) = context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(code))
            }).resources
        for ((code, read) in mapOf("fr" to "Lire", "es" to "Leer", "de" to "Lesen", "zh" to "阅读", "ja" to "読む")) {
            val localized = strings(code)
            assertEquals(read, localized.getString(R.string.ui_read))
            assertTrue(localized.getString(R.string.reader_reading_progress_s, 25).contains("25"))
            assertTrue(localized.getQuantityString(R.plurals.books_count, 2, 2).isNotBlank())
            val paint = android.text.TextPaint().apply { textSize = 32f }
            val text = localized.getString(R.string.reader_android_may_ask_for_all_files_access_the_scan)
            val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, 580).build()
            assertEquals(text.length, layout.getLineEnd(layout.lineCount - 1))
            assertTrue((0 until layout.lineCount).all { layout.getLineRight(it) <= 581f })
        }
        val ru = strings("ru")
        val en = strings("en")
        assertEquals("Читать", ru.getString(R.string.ui_read))
        assertEquals("Read", en.getString(R.string.ui_read))
        assertEquals("21 книга", ru.getQuantityString(R.plurals.books_count, 21, 21))
        assertEquals("2 книги", ru.getQuantityString(R.plurals.books_count, 2, 2))
        assertEquals("11 книг", ru.getQuantityString(R.plurals.books_count, 11, 11))
        assertEquals("2 books", en.getQuantityString(R.plurals.books_count, 2, 2))
    }

    @Test fun outlinePointsAtTextPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("outline", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                doc.addPage(PDPage())
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 12f)
                    it.newLineAtOffset(60f, 500f)
                    it.showText("The second page")
                    it.endText()
                }
                doc.documentCatalog.documentOutline = PDDocumentOutline().apply {
                    addLast(PDOutlineItem().apply { title = "Second"; setDestination(page) })
                }
                doc.save(file)
            }
            openTextPdf(context, file).use { doc ->
                val section = runBlocking { pdfSections(doc) }.single()
                assertEquals(PdfSection(1, "Second", 0), section)
                val stripper = PDFTextStripper()
                stripper.endPage = 1
                assertTrue(stripper.getText(doc).isBlank())
                stripper.startPage = section.page + 1
                stripper.endPage = stripper.startPage
                assertEquals("The second page", stripper.getText(doc).trim())
            }
            val hits = runBlocking { searchPdf(context, file, "second") }.hits
            assertEquals(listOf(1), hits.map { it.page })
            file.writeText("%PDF-1.4 broken")
            assertTrue(runCatching { openTextPdf(context, file).close() }.isFailure)
        } finally { file.delete() }
    }

    @Test fun comicOrderAndBoundedDecode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val archive = File.createTempFile("comic", ".cbz", context.cacheDir)
        try {
            ZipOutputStream(archive.outputStream()).use { zip ->
                for ((n, color) in listOf(10 to Color.RED, 2 to Color.BLUE)) {
                    zip.putNextEntry(ZipEntry("pages/$n.png"))
                    val bitmap = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(color)
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip))
                    zip.closeEntry()
                }
            }
            ComicArchive(archive).use {
                assertEquals(2, it.count)
                assertEquals(Color.BLUE, it.render(0).getPixel(5, 5))
                assertEquals(Color.RED, it.render(1).getPixel(5, 5))
            }
        } finally { archive.delete() }
    }
}
