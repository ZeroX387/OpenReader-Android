package com.openreader

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Debug
import android.os.SystemClock.elapsedRealtime
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.openreader.pdf.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.*
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.After
import java.io.File

class PdfLoadTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @After fun clearTestReadingTime() {
        val prefs = context.getSharedPreferences("openreader", 0)
        prefs.all.keys.filter { it.startsWith("lastRead_") && it in readingKeys }.forEach { prefs.edit().remove(it).commit() }
    }
    @Test fun mixedLayerProbe() {
        if (android.os.Build.VERSION.SDK_INT != 30) return
        PDFBoxResourceLoader.init(context)
        PDDocument().use { doc ->
            repeat(800) { i ->
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc,page).use { out ->
                    if (i % 4 == 0) {
                        out.addRect(5f,5f,20f,20f)
                        out.fill()
                    } else {
                        out.beginText()
                        out.setFont(PDType1Font.HELVETICA,12f)
                        out.showText("Synthetic page $i")
                        out.endText()
                    }
                }
            }
            val start = elapsedRealtime()
            val missing = (0 until 800).filter { pageLayer(doc,it).isBlank() }
            val middle = elapsedRealtime()
            val targets = runBlocking { scanTargets(doc) { false } }
            Log.i("ORMeasure","Scan800 baselineMs=" + (middle-start) + " singleMs=" + (elapsedRealtime()-middle))
            assertEquals(missing,targets.indices.filter { targets[it] })
            assertEquals((0 until 800 step 4).toList(),missing)
        }
    }

    private val readingKeys = mutableSetOf<String>()

    @Test fun mixedPages() {
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("mixed", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                val bitmap = Bitmap.createBitmap(1800, 2400, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bitmap)
                canvas.drawColor(android.graphics.Color.WHITE)
                canvas.drawText("Scan only", 60f, 180f, android.graphics.Paint().apply { textSize = 84f })
                val scan = JPEGFactory.createFromImage(doc, bitmap)
                // Distinct noisy pages guard against an unrealistically tiny deduplicated PDF.
                val noise = java.util.Random(676)
                val row = IntArray(bitmap.width)
                val photos = List(4) {
                    for (y in 0 until bitmap.height) {
                        for (x in row.indices) row[x] = noise.nextInt() or 0xff000000.toInt()
                        bitmap.setPixels(row, 0, row.size, 0, y, row.size, 1)
                    }
                    JPEGFactory.createFromImage(doc, bitmap)
                }
                canvas.drawColor(android.graphics.Color.WHITE)
                canvas.drawText("Солнечный день", 120f, 480f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 130f })
                val russian = JPEGFactory.createFromImage(doc, bitmap)
                bitmap.recycle()
                repeat(300) { n ->
                    val page = PDPage(if (n % 3 == 0) PDRectangle.A4 else PDRectangle.LETTER)
                    if (n % 5 == 0 && n % 10 != 0) page.rotation = 90
                    doc.addPage(page)
                    PDPageContentStream(doc, page).use { stream ->
                        if (n % 10 == 0) stream.drawImage(
                            if (n == 20) russian else if (n == 10) scan else photos[(n / 10) % photos.size], 0f, 0f, 540f, 720f)
                        else {
                            stream.beginText()
                            stream.setFont(PDType1Font.HELVETICA, 10f)
                            stream.newLineAtOffset(32f, 710f)
                            if (n == 299) stream.showText("UniqueMarker")
                            repeat(16) {
                                stream.newLineAtOffset(0f, -18f)
                                stream.showText("The river runs through the quiet valley. The sun rises over the hills.")
                            }
                            stream.endText()
                        }
                    }
                }
                doc.save(file)
            }
            assertTrue("bytes=" + file.length(), file.length() > 5_000_000)
            val uri = Uri.fromFile(file)
            val prefs = context.getSharedPreferences("pdf_progress", 0)
            val key = uri.toString().hashCode()
            readingKeys.add("lastRead_$key")
            prefs.edit().putInt("page_$key", 299).putBoolean("transform_v2_" + key + "_299", true)
                .putFloat("zoom_" + key + "_299", 2f).commit()
            val start = elapsedRealtime()
            val intent = Intent(context, SimplePdfActivity::class.java).setData(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<SimplePdfActivity>(intent).use { scenario ->
                fun waitPage() {
                    val deadline = elapsedRealtime() + 20000
                    while (elapsedRealtime() < deadline) {
                        var ready = false
                        scenario.onActivity { ready = it.displayedPage == 299 }
                        if (ready) return
                        Thread.sleep(50)
                    }
                    fail("Page 300 was not displayed")
                }
                waitPage()
                var before = emptyList<Float>()
                scenario.onActivity {
                    before = it.viewportSnapshot
                    assertEquals(2f, before[2])
                    Log.i("ORMeasure", "PDF300 last ms=" + (elapsedRealtime()-start) + " PSS=" + Debug.getPss() + " cache=" + it.cachedBytes + " viewport=$before")
                    it.toggleReaderBars()
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity {
                    assertEquals(before, it.viewportSnapshot)
                    assertTrue(it.cachedBytes <= 12 * 1024 * 1024)
                }
                scenario.recreate()
                waitPage()
                scenario.onActivity { assertEquals(before, it.viewportSnapshot) }
            }
            if (android.os.Build.VERSION.SDK_INT == 30 &&
                InstrumentationRegistry.getArguments().getString("viewport") == "small") {
                check(context.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork == null)
            }
            GoogleSession.allow()
            val recognized = runBlocking { scanPage(context, file, 10) }
            assertTrue("OCR fixture: $recognized", recognized.contains("Scan", ignoreCase = true))
            Log.i("ORMeasure", "OCR fixture=" + recognized.take(30))
            runBlocking {
                val offline = InstrumentationRegistry.getArguments().getString("viewport") == "small"
                if (offline) {
                    InstrumentationRegistry.getInstrumentation().context.assets.open("rus.traineddata").use {
                        installRussianModel(context, it)
                    }
                }
                val result = scanPage(context, file, 20, russian = true, download = !offline)
                Log.i("ORMeasure", "Russian OCR offline=$offline result=" + result.take(25))
                assertTrue(result.contains("Солнечный день", ignoreCase = true))
                check(runCatching { installRussianModel(context, byteArrayOf(1).inputStream()) }.isFailure)
                prepareRussianModel(context, false)
                if (offline) {
                    val mixed = File(context.cacheDir,"batch.pdf")
                    try {
                        openTextPdf(context,file).use { source ->
                            PDDocument().use { target ->
                                listOf(20,1,20).forEach { target.importPage(source.getPage(it)) }
                                target.save(mixed)
                            }
                        }
                        val cache = ScanBook.forFile(context,mixed)
                        cache.clear()
                        val stopped = runCatching {
                            cache.run(context,mixed,true,false) { i, failures ->
                                check(failures == 0)
                                if (i == 1) throw kotlinx.coroutines.CancellationException("stop")
                            }
                        }
                        check(stopped.exceptionOrNull() is kotlinx.coroutines.CancellationException)
                        val restored = ScanBook.forFile(context,mixed)
                        openTextPdf(context,mixed).use {
                            check(restored.cached(it,0)?.contains("Солнечный день",true) == true)
                            check(restored.cached(it,2) == null)
                        }
                        var progress = 0
                        restored.run(context,mixed,true,false) { i, failures ->
                            check(failures == 0)
                            progress = i
                        }
                        check(progress == 3)
                        openTextPdf(context,mixed).use {
                            val input = it
                            check(scanTargets(input) { index -> restored.cached(input,index) != null }.none { flag -> flag })
                            check(pageLayer(input,1).contains("quiet valley"))
                            check(restored.cached(it,1) == null)
                            check(restored.cached(it,2)?.contains("Солнечный день",true) == true)
                        }
                        restored.clear()
                        Log.i("ORMeasure","Offline batch OCR cancellation, resume and text layer skip OK")
                    } finally { mixed.delete() }
                }
            }
            val oldStart = elapsedRealtime()
            val expected = openTextPdf(context, file).use { doc ->
                assertEquals(pageLayer(doc,299).filterNot { it.isWhitespace() },
                    pageLayer(doc,299,true).filterNot { it.isWhitespace() })
                val stripper = PDFTextStripper()
                (1..doc.numberOfPages).filter {
                    stripper.startPage = it
                    stripper.endPage = it
                    stripper.getText(doc).contains("UniqueMarker")
                }.map { it - 1 }
            }
            val newStart = elapsedRealtime()
            val result = runBlocking { searchPdf(context, file, "UniqueMarker") }
            Log.i("ORMeasure", "PDF300 baseline=" + (newStart-oldStart) + " singlePass=" + (elapsedRealtime()-newStart) + " PSS=" + Debug.getPss() + " bytes=" + file.length())
            assertEquals(listOf(299), expected)
            assertEquals(expected, result.hits.map { it.page })
        } finally { file.delete() }
    }

    @Test fun passwordRequired() {
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("locked", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                doc.addPage(PDPage())
                doc.protect(StandardProtectionPolicy("fixture-owner", "fixture-reader", AccessPermission()))
                doc.save(file)
            }
            assertThrows(InvalidPasswordException::class.java) { openTextPdf(context, file).close() }
            assertThrows(InvalidPasswordException::class.java) {
                GoogleSession.allow()
                runBlocking { ScanBook.forFile(context,file).run(context,file,false,false) { _,_ -> } }
            }
        } finally { file.delete() }
    }
}
