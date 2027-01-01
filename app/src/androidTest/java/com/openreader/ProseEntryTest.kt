package com.openreader

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.test.*

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.openreader.pdf.ProseStripper
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File
import java.util.zip.*
import org.junit.*

class ProseEntryTest {
    @get:Rule val ui = readerComposeRule()

    @Test fun filesAndLibrary() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "prose") return
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx)
        val prefs = ctx.getSharedPreferences("openreader",0)
        val version = ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName
        prefs.edit().putBoolean(PAGE_KEYS,true).putString("last_seen_version",version).commit()
        val lines = List(96) { "along the quiet river a warm breeze carried the scent of pine past marker $it." }
        fun pdf(kind: Int) = PDDocument().apply {
            val shared = if (kind == 6) {
                val bitmap = Bitmap.createBitmap(24,24,Bitmap.Config.RGB_565)
                try { JPEGFactory.createFromImage(this,bitmap) } finally { bitmap.recycle() }
            } else null
            repeat(if (kind == 0 || kind >= 3) 16 else 1) { i ->
                val sheet = PDPage()
                if (kind == 5 && i == 2) sheet.rotation = 90
                addPage(sheet)
                PDPageContentStream(this,sheet).use { out ->
                    if (kind == 2 || (kind == 3 && i == 2)) {
                        val b = Bitmap.createBitmap(80,80,Bitmap.Config.RGB_565)
                        out.drawImage(JPEGFactory.createFromImage(this,b),0f,0f)
                        b.recycle()
                    } else {
                        if (shared != null) out.drawImage(shared,25f,700f)
                        out.beginText()
                        out.setFont(PDType1Font.HELVETICA,11f)
                        out.newLineAtOffset(45f,650f)
                        repeat(6) { row ->
                            if (kind == 1 || (kind == 4 && i == 2)) {
                                out.showText(lines[row].take(34))
                                out.newLineAtOffset(310f,0f)
                                out.showText(lines[row].takeLast(34))
                                out.newLineAtOffset(-310f,-14f)
                            } else {
                                out.showText(if (kind == 6) lines[6*i+row].replace("quiet river","blue lake") else lines[6*i+row])
                                out.newLineAtOffset(0f,-14f)
                            }
                        }
                        out.endText()
                    }
                }
            }
        }
        for (kind in 1..2) pdf(kind).use { doc ->
            check(runCatching { ProseStripper({},{_,_,_->}).extract(doc) }.isFailure)
        }
        // One raster, two-column or rotated sheet must not force the other 15 into fixed layout.
        for (kind in 3..5) pdf(kind).use { doc ->
            val anchors = mutableListOf<Int>()
            ProseStripper({}) { n, text, _ ->
                check(if (n == 2) text.isEmpty() else "marker ${6*n}." in text)
                anchors += n
            }.extract(doc)
            check(anchors == (0..15).toList())
            val mixed = File(ctx.filesDir,"mixed-$kind.pdf")
            doc.save(mixed)
            val result = kotlinx.coroutines.runBlocking {
                com.openreader.pdf.readPdfProse(ctx,Uri.fromFile(mixed))
            }
            check(result.resources.single().id == "inset2")
            check(result.text.indexOf("marker 11.") in 0 until result.text.indexOf("marker 18."))
            check(result.text.contains("marker 95."))
            fun reopen() = kotlinx.coroutines.runBlocking {
                com.openreader.pdf.readPdfProse(ctx,Uri.fromFile(mixed))
            }
            check(reopen() === result)
            val inset = File(result.resources.single().cacheKey)
            check(inset.delete())
            check(reopen().text == result.text && inset.length() > 0)
        }
        pdf(6).use { doc ->
            val repeated = File(ctx.filesDir,"repeated.pdf")
            doc.save(repeated)
            val result = kotlinx.coroutines.runBlocking {
                com.openreader.pdf.readPdfProse(ctx,Uri.fromFile(repeated))
            }
            check(result.resources.size == 16)
            check(result.resources.all { File(it.cacheKey).length() > 0 })
            check(result.text.contains("marker 0.") && result.text.contains("marker 95."))
            check(result.blocks.count { it.marker?.startsWith("pdfSource:") == true } == 16)
        }
        val pdf = File(ctx.filesDir,"river.pdf")
        pdf(0).use { it.save(pdf) }
        val word = File(ctx.filesDir,"river.docx")
        ZipOutputStream(word.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            val paragraphs = lines.chunked(6).joinToString("") { "<w:p><w:r><w:t>"+it.joinToString(" ")+"</w:t></w:r></w:p>" }
            zip.write("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$paragraphs</w:body></w:document>""".toByteArray())
            zip.closeEntry()
        }
        fun await(m: SemanticsMatcher) = ui.waitUntil(40000) { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        fun capture(label: String): Bitmap {
            ui.waitForIdle()
            Thread.sleep(900)
            val bitmap = inst.uiAutomation.takeScreenshot()
            File(ctx.filesDir,"$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            return bitmap
        }
        var first: Bitmap? = null
        var expected = -1
        for (file in listOf(word,pdf)) {
            prefs.edit().remove("active_book_uri").commit()
            ctx.getSharedPreferences("shared_books",0).edit().putString("river",file.canonicalPath).commit()
            val uri = Uri.parse("content://${ctx.packageName}.bookshare/river")
            val intent = Intent(Intent.ACTION_VIEW).setPackage(ctx.packageName).apply {
                setDataAndType(uri,ctx.contentResolver.getType(uri))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val ready = java.util.concurrent.atomic.AtomicBoolean()
            OpenTiming.observer = { name,_ -> if (name == "OR.paginate") ready.set(true) }
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                await(hasText("marker 0.",substring=true))
                val book = decodeBooks(prefs.getString("books",null)!!).first { it.format == file.extension }
                val key = "page_char_" + book.uri.hashCode()
                try { ui.waitUntil(60000) { ready.get() } } finally { OpenTiming.observer = null }
                ui.mainClock.advanceTimeBy(600)
                ui.waitForIdle()
                scenario.onActivity { check(it.hasWindowFocus()) }
                val shot = capture(file.extension)
                val pixels = IntArray(shot.width)
                val rows = (0 until shot.height).filter { y ->
                    shot.getPixels(pixels,0,shot.width,0,y,shot.width,1)
                    pixels.count { it != pixels[0] } > 20
                }
                android.util.Log.i("ORMeasure","ProseFull ${file.extension} ${shot.width}x${shot.height} rows=${rows.size} first=${rows.first()} last=${rows.last()} equal=${first?.sameAs(shot)}")
                check(rows.size > shot.height/4 && rows.first() < shot.height/8 && rows.last() > shot.height*4/5)
                if (first == null) first = shot else check(first!!.sameAs(shot))
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_PAGE_DOWN)
                ui.waitForIdle()
                ui.waitUntil(10000) { prefs.getInt(key,0)>0 }
                val offset = prefs.getInt(key,0)
                android.util.Log.i("ORMeasure","ProseFull offset=$offset")
                check(offset > lines.take(6).joinToString(" ").length)
                if (expected < 0) expected = offset else check(expected == offset)
            }
        }
        prefs.edit().remove("active_book_uri").commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            await(hasTestTag("readCover"))
            ui.onAllNodesWithTag("readCover")[0].performClick()
            await(hasText("quiet river",substring=true))
            capture("resumed")
            ui.onNodeWithTag("readingArea").performTouchInput { click() }
            ui.onNodeWithTag("originalPdf").performClick()
            val book = decodeBooks(prefs.getString("books",null)!!).first { it.format == "pdf" }
            val key = book.uri.hashCode()
            val pdfPrefs = ctx.getSharedPreferences("pdf_progress",0)
            ui.waitUntil(10000) { pdfPrefs.getBoolean("original_$key",false) }
            android.util.Log.i("ORMeasure","ProseFull resume=" + prefs.getInt("page_char_$key",0) + " source=" + pdfPrefs.getInt("page_$key",0))
            check(pdfPrefs.getInt("page_$key",0) > 0)
            check(prefs.getInt("page_char_$key",0) == expected)
            capture("original")
            inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await(hasTestTag("readCover"))
            ui.onAllNodesWithTag("readCover")[0].performClick()
            Thread.sleep(1400)
            check(pdfPrefs.getBoolean("original_$key",false))
            inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        }
        // A reused XObject must reach the common reader from ACTION_VIEW and from the library.
        prefs.edit().remove("active_book_uri").commit()
        val sharedFile = File(ctx.filesDir,"repeated.pdf")
        ctx.getSharedPreferences("shared_books",0).edit().putString("repeated",sharedFile.canonicalPath).commit()
        val sharedUri = Uri.parse("content://${ctx.packageName}.bookshare/repeated")
        val openShared = Intent(Intent.ACTION_VIEW).setPackage(ctx.packageName).apply {
            setDataAndType(sharedUri,"application/pdf")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ReaderSessionCache.clear()
        ActivityScenario.launch<MainActivity>(openShared).use {
            await(hasTestTag("readingArea"))
            await(hasText("blue lake",substring=true))
        }
        prefs.edit().remove("active_book_uri").commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            await(hasTestTag("readCover"))
            ui.onAllNodesWithTag("readCover")[0].performClick()
            await(hasTestTag("readingArea"))
            await(hasText("blue lake",substring=true))
        }
    }
}
