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
