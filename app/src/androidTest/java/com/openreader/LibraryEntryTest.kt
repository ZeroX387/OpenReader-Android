package com.openreader

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.openreader.pdf.SimplePdfActivity
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LibraryEntryTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun cardActionsAndResumeOnFreshInstall() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("openreader", Context.MODE_PRIVATE)
        org.junit.Assume.assumeTrue(prefs.all.isEmpty())
        val file = File(context.filesDir, "fixture.txt")
        val intro = "Содержание\nГлава 1Берег далёкого моря и очень длинное название первой главы\nАри\nГлава 2 Море\nРг\n"
        file.writeText(intro + "Глава 1\nНачало текста.\nГлава 2\nПример  строки." + "\nЕщё одна строка для проверки страниц в электронной книге.".repeat(170))
        val uri = Uri.fromFile(file).toString()
        val key = "page_char_" + uri.hashCode()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        prefs.edit().putString("language", "ru").putString("last_seen_version", version).putInt(key, 12)
            .putString("books", """[{"uri":"$uri","title":"Fixture","format":"txt","length":46}]""").commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun await(matcher: SemanticsMatcher) {
                ui.waitUntil(30000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            }
            await(hasTestTag("readCover"))
            ui.onNodeWithContentDescription("Поиск").performClick()
            ui.onNodeWithTag("libraryQuery").performTextInput("missing")
            ui.onNodeWithTag("readCover").assertDoesNotExist()
            ui.onNodeWithTag("libraryQuery").performTextReplacement("FiXtUrE")
            await(hasTestTag("readCover"))
            ui.onNodeWithContentDescription("Отменить поиск").performClick()
            ui.onNodeWithTag("libraryQuery").assertDoesNotExist()
            ui.onNodeWithText("Сканировать ▾").performScrollTo().performClick()
            ui.onNodeWithText("+ Выбрать папку").assertExists()
            ui.onNodeWithText("Сканировать ▴").performClick()
            ui.onNodeWithContentDescription("В избранное").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Убрать из избранного").assertExists()
            ui.onNodeWithText("О книге").assertDoesNotExist()
            ui.onNodeWithContentDescription("Добавить в коллекцию").performScrollTo().performClick()
            ui.onNodeWithText("Название коллекции").assertExists()
            ui.onNodeWithText("О книге").assertDoesNotExist()
            ui.onNodeWithText("Отмена").performClick()
            ui.onNodeWithContentDescription("Меню книги").performScrollTo().performClick()
            ui.onNodeWithText("Изменить название и автора").assertExists()
            ui.onNodeWithText("О книге").assertDoesNotExist()
            ui.onNodeWithText("Изменить название и автора").performClick()
            await(hasText("Сведения о книге"))
            ui.onNodeWithText("Отмена").performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithText("Изменить название и автора").fetchSemanticsNodes().isEmpty() }
            ui.onNodeWithText("Fixture", useUnmergedTree = true).performScrollTo().performTouchInput { click() }
            await(hasText("О книге"))
            ui.onNodeWithText("Читать").assertExists()
            ui.onNodeWithText("Мини-помощник").assertDoesNotExist()
            ui.onNodeWithText("Изменить сведения и обложку").performScrollTo().performClick()
            ui.onNodeWithText("Выбрать свою обложку").assertExists()
            ui.onNodeWithText("Найти сведения").assertDoesNotExist()
            ui.onNodeWithText("Отмена").performClick()
            assertEquals(12, prefs.getInt(key, -1))
            ui.onNodeWithText("‹ Назад").performClick()
            val libraryStart = android.os.SystemClock.elapsedRealtime()
            ui.onNodeWithTag("readCover").performScrollTo().performTouchInput { click() }
            await(hasText("Начало текста.", substring = true))
            android.util.Log.i("ORMeasure", "library TXT ms=" + (android.os.SystemClock.elapsedRealtime() - libraryStart))
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            ui.waitUntil(15000) {
                layouts.clear()
                if (ui.onAllNodesWithText("Начало текста.", substring = true).fetchSemanticsNodes().isEmpty()) false
                else {
                    ui.onNodeWithText("Начало текста.", substring = true)
                        .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    layouts.single().layoutInput.text.paragraphStyles.any {
                        it.start == intro.indexOf("Глава 1") && it.item.textIndent?.restLine?.value == 18f
                    }
                }
            }
            val layout = layouts.single()
            val row = layout.getLineForOffset(intro.indexOf("Глава 1"))
            val continuation = layout.getLineForOffset(intro.indexOf("первой главы"))
            assertTrue(row > 0 && continuation > row)
            // Android line bounds can include the leading margin. Compare actual glyph boxes.
            fun glyphLeft(line: Int) = layout.getBoundingBox(layout.getLineStart(line)).left
            assertTrue("first=${glyphLeft(row)} wrapped=${glyphLeft(continuation)}",
                glyphLeft(continuation) > glyphLeft(row))
            assertTrue(layout.getLineForOffset(intro.indexOf("Ари")) > continuation)
            assertFalse(layout.didOverflowWidth)
            assertEquals(uri, prefs.getString("active_book_uri", null))
            assertEquals(12, prefs.getInt(key, -1))
            fun press(code: Int) {
                scenario.onActivity { activity ->
                    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                }
                ui.waitForIdle()
            }
            fun settings() {
                ui.onNodeWithContentDescription("Настройки").performClick()
                await(hasText("Перелистывание кнопками"))
            }
            fun closeSettings() {
                ui.onNodeWithText("Готово").performClick()
                ui.waitUntil(10000) { ui.onAllNodesWithText("Готово").fetchSemanticsNodes().isEmpty() }
                var state = ""
                try {
                    ui.waitUntil(20000) {
                        var focused = false
                        scenario.onActivity {
                            val ready = it.pageTurn?.invoke(0)
                            state = "focus=${it.hasWindowFocus()} ready=$ready"
                            focused = it.hasWindowFocus() && ready == true
                        }
                        focused
                    }
                } catch (timeout: androidx.compose.ui.test.ComposeTimeoutException) {
                    throw AssertionError(state, timeout)
                }
            }
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(12, prefs.getInt(key, -1))
            ui.onNodeWithTag("readingArea").performTouchInput { click() }
            settings()
            val fold = ui.onNodeWithText("Книжное перелистывание")
            ui.waitForIdle()
            fold.performScrollTo().performClick()
            ui.waitUntil(5000) { prefs.contains("page_fold") }
            assertEquals(!BuildConfig.HAS_TRANSLATION, prefs.getBoolean("page_fold", BuildConfig.HAS_TRANSLATION))
            ui.waitForIdle()
            fold.performClick()
            ui.waitUntil(5000) { prefs.getBoolean("page_fold", !BuildConfig.HAS_TRANSLATION) == BuildConfig.HAS_TRANSLATION }
            assertEquals(BuildConfig.HAS_TRANSLATION, prefs.getBoolean("page_fold", !BuildConfig.HAS_TRANSLATION))
            ui.onNodeWithText("Перелистывание кнопками").assertIsOff().performClick()
            assertTrue(prefs.getBoolean(PAGE_KEYS, false))
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(12, prefs.getInt(key, -1))
            closeSettings()
            press(KeyEvent.KEYCODE_PAGE_UP)
            assertEquals(12, prefs.getInt(key, -1))
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            val second = prefs.getInt(key, -1)
            scenario.onActivity {
                assertTrue("Expected second page, got $second, focus=${it.hasWindowFocus()}, editor=${it.currentFocus?.onCheckIsTextEditor()}, ready=${it.pageTurn?.invoke(0)}, enabled=${prefs.getBoolean(PAGE_KEYS, false)}", second > 12)
            }
            press(KeyEvent.KEYCODE_VOLUME_UP)
            assertEquals(0, prefs.getInt(key, -1))
            press(KeyEvent.KEYCODE_VOLUME_DOWN)
            assertEquals(second, prefs.getInt(key, -1))
            settings()
            ui.onNodeWithText("Обратное направление").performScrollTo().performClick()
            assertTrue(prefs.getBoolean(REVERSE_PAGE_KEYS, false))
            closeSettings()
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(0, prefs.getInt(key, -1))
            settings()
            ui.onNodeWithText("Обратное направление").performScrollTo().performClick()
            ui.onNodeWithText("Перелистывание кнопками").performScrollTo().performClick()
            closeSettings()
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(0, prefs.getInt(key, -1))
            settings()
            ui.onNodeWithText("Перелистывание кнопками").performScrollTo().performClick()
            closeSettings()
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(second, prefs.getInt(key, -1))
            ui.onNodeWithContentDescription("Оглавление").performClick()
            ui.onNodeWithText("● Глава 2").performClick()
            assertEquals(file.readText().lastIndexOf("Глава 2"), prefs.getInt(key, -1))
            ui.onNodeWithTag("readingArea").assertIsDisplayed()
            ui.onNodeWithContentDescription("Озвучить").performClick()
            await(hasText("Закрыть"))
            val missing = hasText("Установите офлайн-голос", substring = true)
            val offline = hasText("Локальный голос Android")
            await(missing or offline)
            if (ui.onAllNodes(offline).fetchSemanticsNodes().isEmpty()) {
                android.util.Log.i("ORMeasure", "TTS unavailable: no local voice")
                ui.onNodeWithText("Закрыть").performClick()
            } else {
                val initial = prefs.getInt(key, -1)
                ui.onNode(hasText("Озвучить") and hasClickAction()).performClick()
                ui.waitUntil(15000) { SpeechService.active?.generatedAudio == true ||
                    ui.onAllNodesWithText("Не удалось начать", substring = true).fetchSemanticsNodes().isNotEmpty() }
                assertTrue(SpeechService.active?.generatedAudio == true)
                android.util.Log.i("ORMeasure", "TTS offline PCM received")
                ui.onNodeWithContentDescription("Озвучить").performClick()
                ui.onNodeWithText("Пауза").performClick()
                ui.onNodeWithText("Продолжить").performClick()
                ui.onNodeWithContentDescription("Озвучить").performClick()
                ui.onNodeWithText("Остановить").performScrollTo().performClick()
                assertNull(SpeechService.active)
                ui.onNodeWithContentDescription("Оглавление").performClick()
                ui.onNodeWithText("● Глава 2").performClick()
                assertEquals(initial, prefs.getInt(key, -1))
            }
            ui.onNodeWithContentDescription("Ещё").performClick()
            ui.onNodeWithText("Цитаты").assertExists()
            ui.onNodeWithText("Мини-помощник").assertDoesNotExist()
            ui.onNodeWithText("Определить по тексту").assertDoesNotExist()
            if (BuildConfig.HAS_TRANSLATION) {
                ui.onNodeWithText("Перевести с помощью Google").performClick()
                await(hasText("Перевести с помощью Google · Отрывок"))
                ui.onNodeWithText("Перевести с помощью Google · Весь текст / продолжить").assertExists()
                ui.onNodeWithTag("googleBadge").performScrollTo().assertIsDisplayed()
                press(KeyEvent.KEYCODE_PAGE_DOWN)
                assertEquals(file.readText().lastIndexOf("Глава 2"), prefs.getInt(key, -1))
                ui.onNodeWithText("Закрыть").performClick()
            } else {
                ui.onNodeWithText("Перевести", substring = true).assertDoesNotExist()
                ui.onNodeWithTag("googleBadge").assertDoesNotExist()
            }
            assertEquals(file.readText().lastIndexOf("Глава 2"), prefs.getInt(key, -1))
        }
        val prose = "Page 1. The quiet river passes through a valley where tall trees shade the winding road."
        val reading = ReadingProfile(style = PageStyle(left=24,right=24,top=28),size=19f,spacing=1.3f,indent=16f)
        reading.write(prefs)
        var reference: Triple<Float,Float,Int>? = null
        fun compareProse(kind: String) {
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            val node = ui.onAllNodesWithText("The quiet river",substring=true)[0]
            node.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            val input = layout.layoutInput
            val offset = input.text.text.indexOf("The quiet river")
            val rect = node.fetchSemanticsNode().boundsInWindow
            val glyph = layout.getBoundingBox(offset)
            android.util.Log.i("ORMeasure","ProseCompare $kind size=" + input.style.fontSize + " x=" + (rect.left+glyph.left) + " y=" + (rect.top+glyph.top) + " width=" + layout.size.width + " align=" + input.style.textAlign)
            val first = reference ?: Triple(rect.left+glyph.left,rect.top+glyph.top,layout.size.width)
            reference = first
            assertEquals(first.first,rect.left+glyph.left,3f)
            assertEquals(first.second,rect.top+glyph.top,3f)
            assertTrue(kotlin.math.abs(first.third-layout.size.width) <= 3)
            assertEquals(androidx.compose.ui.text.style.TextAlign.Justify,input.style.textAlign)
            assertEquals(19f,input.style.fontSize.value,0.01f)
            assertFalse(layout.didOverflowWidth)
        }
        for (action in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) {
            val name = action.substringAfterLast('.')
            val docx = File(context.filesDir, "$name.docx")
            java.util.zip.ZipOutputStream(docx.outputStream()).use { zip ->
                fun part(path: String, xml: String) {
                    zip.putNextEntry(java.util.zip.ZipEntry(path))
                    zip.write(xml.toByteArray())
                    zip.closeEntry()
                }
                part("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
                part("_rels/.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
                part("word/document.xml", """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>$prose</w:t></w:r></w:p><w:p><w:r><w:t>Document $name ready</w:t></w:r></w:p></w:body></w:document>""")
            }
            context.getSharedPreferences("shared_books", 0).edit().putString(name, docx.canonicalPath).commit()
            val source = Uri.parse("content://${context.packageName}.bookshare/$name")
            val mime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            val external = Intent(action).setPackage(context.packageName).apply {
                if (action == Intent.ACTION_VIEW) setDataAndType(source, mime)
                else { type = mime; putExtra(Intent.EXTRA_STREAM, source) }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            assertNotNull(external.resolveActivity(context.packageManager))
            val started = android.os.SystemClock.elapsedRealtime()
            ActivityScenario.launch<MainActivity>(external).use {
                ui.waitUntil(30000) { ui.onAllNodesWithText("Document $name ready", substring = true).fetchSemanticsNodes().isNotEmpty() }
                android.util.Log.i("ORMeasure", "$name DOCX ms=" + (android.os.SystemClock.elapsedRealtime() - started))
                compareProse("DOCX")
                assertTrue(decodeBooks(prefs.getString("books", null)!!).any { it.format == "docx" })
            }
        }
        val titleBytes = "Fixture".toByteArray(StandardCharsets.UTF_8)
        val body = "<mbp:pagebreak/><p>$prose</p>"
            .toByteArray(StandardCharsets.UTF_8)
        val record0Size = 264 + titleBytes.size
        val record0 = ByteBuffer.allocate(record0Size).order(ByteOrder.BIG_ENDIAN)
        record0.putShort(0, 1) // PalmDOC: uncompressed
        record0.putShort(8, 1) // one text record
        record0.putShort(10, 4096)
        record0.putShort(12, 0) // no encryption
        record0.position(16)
        record0.put("MOBI".toByteArray(StandardCharsets.US_ASCII))
        record0.putInt(20, 232) // MOBI header length
        record0.putInt(24, 2) // book type
        record0.putInt(28, 65001) // UTF-8
        record0.putInt(32, 1234) // unique id
        record0.putInt(36, 6) // MOBI 6
        record0.putInt(84, 264) // title offset
        record0.putInt(88, titleBytes.size)
        record0.put(94, 0) // locale region
        record0.put(95, 9) // English language
        record0.putInt(108, 0) // resource start
        record0.putInt(112, 0)
        record0.putInt(116, 0)
        record0.putInt(128, 0) // no EXTH
        record0.putInt(240, 0) // no trailing entry flags
        record0.putInt(244, -1) // no INDX
        record0.position(264)
        record0.put(titleBytes)

        val tableEnd = 78 + 2 * 8
        val record1Offset = tableEnd + record0Size
        val fileBytes = ByteBuffer.allocate(record1Offset + body.size).order(ByteOrder.BIG_ENDIAN)
        fileBytes.put("OpenReader MOBI fixture".toByteArray(StandardCharsets.US_ASCII))
        fileBytes.position(60)
        fileBytes.put("BOOK".toByteArray(StandardCharsets.US_ASCII))
        fileBytes.put("MOBI".toByteArray(StandardCharsets.US_ASCII))
        fileBytes.putShort(76, 2)
        fileBytes.position(78)
        fileBytes.putInt(tableEnd)
        fileBytes.putInt(0)
        fileBytes.putInt(record1Offset)
        fileBytes.putInt(0)
        fileBytes.position(tableEnd)
        fileBytes.put(record0.array())
        fileBytes.put(body)

        val mobi = File(context.filesDir,"compare.mobi")
        mobi.writeBytes(fileBytes.array())
        context.getSharedPreferences("shared_books",0).edit().putString("compare",mobi.canonicalPath).commit()
        val mobiIntent = Intent(Intent.ACTION_VIEW).setPackage(context.packageName).apply {
            setDataAndType(Uri.parse("content://${context.packageName}.bookshare/compare"),"application/x-mobipocket-ebook")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ActivityScenario.launch<MainActivity>(mobiIntent).use {
            ui.waitUntil(30000) { ui.onAllNodesWithText("The quiet river",substring=true).fetchSemanticsNodes().isNotEmpty() }
            compareProse("MOBI")
        }
        // External ACTION_VIEW, then resume the imported copy via its library cover.
        val word = File(context.filesDir, "LongWord.doc")
        java.util.zip.ZipOutputStream(word.outputStream().buffered()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("word/document.xml"))
            fun xml(s: String) = zip.write(s.toByteArray())
            xml("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            val padding = ("<!--" + "x".repeat(8192) + "-->").toByteArray()
            repeat(1350) { zip.write(padding) }
            for (heading in listOf("Chapter 7","ABC Chapter 8","Chapter 9")) {
                xml("<w:p><w:r><w:t>$heading</w:t></w:r></w:p>")
                repeat(100) { xml("<w:p><w:r><w:t>Another line in this test document.</w:t></w:r></w:p>") }
            }
            xml("</w:body></w:document>")
            zip.closeEntry()
        }
        context.getSharedPreferences("shared_books",0).edit().putString("longword",word.canonicalPath).commit()
        val open = Intent(Intent.ACTION_VIEW).setPackage(context.packageName).apply {
            setDataAndType(Uri.parse("content://${context.packageName}.bookshare/longword"),"application/msword")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        fun waitText(value: String) {
            ui.waitUntil(40000) { ui.onAllNodesWithText(value, substring = true).fetchSemanticsNodes().isNotEmpty() }
        }
        var position = 0
        var positionKey = ""
        ActivityScenario.launch<MainActivity>(open).use { scenario ->
            waitText("Chapter 7")
            val added = decodeBooks(prefs.getString("books",null)!!).first { it.format == "doc" }
            positionKey = "page_char_" + added.uri.hashCode()
            ui.waitUntil(30000) {
                var ready = false
                scenario.onActivity { ready = it.pageTurn != null }
                ready
            }
            ui.onNodeWithTag("readingArea").performTouchInput { click() }
            fun docPress(code: Int) {
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
                ui.waitForIdle()
            }
            val start = prefs.getInt(positionKey,0)
            prefs.edit().putBoolean(PAGE_KEYS,false).commit()
            docPress(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(start,prefs.getInt(positionKey,0))
            prefs.edit().putBoolean(PAGE_KEYS,true).commit()
            docPress(KeyEvent.KEYCODE_PAGE_DOWN)
            ui.waitUntil(10000) { prefs.getInt(positionKey,0) > start }
            val next = prefs.getInt(positionKey,0)
            docPress(KeyEvent.KEYCODE_PAGE_UP)
            ui.waitUntil(10000) { prefs.getInt(positionKey,0) == start }
            prefs.edit().putBoolean(REVERSE_PAGE_KEYS,true).commit()
            docPress(KeyEvent.KEYCODE_VOLUME_UP)
            ui.waitUntil(10000) { prefs.getInt(positionKey,0) == next }
            docPress(KeyEvent.KEYCODE_VOLUME_DOWN)
            ui.waitUntil(10000) { prefs.getInt(positionKey,0) == start }
            prefs.edit().putBoolean(REVERSE_PAGE_KEYS,false).commit()
            for (heading in listOf("ABC Chapter 8","Chapter 9")) {
                ui.onNodeWithContentDescription("Оглавление").performClick()
                waitText(heading)
                ui.onNodeWithText(heading).performClick()
                ui.waitUntil(10000) { prefs.getInt(positionKey,0) > position }
                position = prefs.getInt(positionKey,0)
                waitText(heading)
            }
        }
        assertEquals("Position on exit",position,prefs.getInt(positionKey,-1))
        prefs.edit().remove("active_book_uri").commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            ui.waitUntil(30000) { ui.onAllNodesWithTag("readCover").fetchSemanticsNodes().isNotEmpty() }
            ui.onAllNodesWithTag("readCover")[0].performClick()
            waitText("Chapter 9")
            assertEquals("Position on resume",position,prefs.getInt(positionKey,-1))
            ui.onNodeWithTag("readingArea").performTouchInput { click() }
            ui.onNodeWithContentDescription("Оглавление").performClick()
            waitText("● Chapter 9")
        }
        val pdf = File(context.filesDir, "keys.pdf")
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context)
        PDDocument().use { doc ->
            for (number in 1..64) {
                val page = PDPage(PDRectangle(if (number % 2 == 0) 680f else 300f,450f))
                doc.addPage(page)
                PDPageContentStream(doc,page).use { out ->
                    if (number == 2) {
                        val bitmap = android.graphics.Bitmap.createBitmap(80,80,android.graphics.Bitmap.Config.RGB_565)
                        out.drawImage(JPEGFactory.createFromImage(doc,bitmap),0f,0f)
                        bitmap.recycle()
                    } else {
                        out.beginText()
                        out.setFont(PDType1Font.HELVETICA,6f)
                        out.newLineAtOffset(20f,370f)
                        if (number == 3) {
                            out.showText("Left column")
                            out.newLineAtOffset(150f,0f)
                            out.showText("Right column")
                        } else out.showText(if (number == 1) prose else "Page $number")
                        out.endText()
                    }
                    for (i in 0..10) {
                        out.moveTo(20f,120f+i*20)
                        out.lineTo(270f,120f+i*20)
                        out.stroke()
                    }
                }
            }
            doc.save(pdf)
        }
        context.getSharedPreferences("shared_books", 0).edit().putString("pdf-fixture", pdf.canonicalPath).commit()
        val pdfUri = Uri.parse("content://${context.packageName}.bookshare/pdf-fixture")
        context.contentResolver.openInputStream(pdfUri)!!.use { assertEquals(37, it.read()) }
        val pages = context.getSharedPreferences("pdf_progress", 0)
        val pageKey = "page_" + pdfUri.toString().hashCode()
        val intent = Intent(context, SimplePdfActivity::class.java).apply {
            data = pdfUri
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pdfStarted = android.os.SystemClock.elapsedRealtime()
        ActivityScenario.launch<SimplePdfActivity>(intent).use { scenario ->
            fun turn(code: Int, expected: Int) {
                var state = ""
                try {
                    ui.waitUntil(20000) {
                        var ready = false
                        scenario.onActivity { activity ->
                            val visible = activity.displayedPage
                            ready = activity.hasWindowFocus() && visible >= 0
                            state = "page=$visible focus=${activity.hasWindowFocus()} progress=${pages.all} uri=${activity.intent.data}"
                        }
                        ready
                    }
                } catch (timeout: androidx.compose.ui.test.ComposeTimeoutException) {
                    throw AssertionError(state, timeout)
                }
                scenario.onActivity { activity ->
                    val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                    assertTrue("$state enabled=${prefs.getBoolean(PAGE_KEYS, false)} editor=${activity.currentFocus?.onCheckIsTextEditor()}", handled)
                }
                ui.waitUntil(20000) {
                    var displayed = false
                    scenario.onActivity { displayed = it.displayedPage == expected }
                    displayed && pages.getInt(pageKey, -1) == expected
                }
            }
            turn(KeyEvent.KEYCODE_PAGE_UP, 0)
            android.util.Log.i("ORMeasure", "PDF 64 pages ms=" + (android.os.SystemClock.elapsedRealtime() - pdfStarted))
            android.util.Log.i("ORMeasure", "PDF first PSS KiB=" + android.os.Debug.getPss())
            turn(KeyEvent.KEYCODE_PAGE_DOWN, 1)
            turn(KeyEvent.KEYCODE_PAGE_UP, 0)
            prefs.edit().putBoolean(REVERSE_PAGE_KEYS,true).commit()
            turn(KeyEvent.KEYCODE_VOLUME_UP,1)
            turn(KeyEvent.KEYCODE_VOLUME_DOWN,0)
            prefs.edit().putBoolean(REVERSE_PAGE_KEYS,false).commit()
            prefs.edit().putBoolean(PAGE_KEYS,false).commit()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_PAGE_DOWN)
            ui.waitForIdle()
            scenario.onActivity { assertEquals(0,it.displayedPage) }
            prefs.edit().putBoolean(PAGE_KEYS,true).commit()
            reading.write(prefs,scope=localScope(pdfUri.toString()))
            ReadingProfile(size=15f).write(prefs)
            android.util.Log.i("ORMeasure", "PDF return PSS KiB=" + android.os.Debug.getPss())
            scenario.onActivity { it.toggleReaderBars() }
            fun pdfOptions() {
                ui.onNodeWithContentDescription(context.readerLabels().getString(R.string.ui_settings)).performClick()
            }
            pdfOptions()
            val labels = context.readerLabels()
            val baseline = mutableListOf<Float>()
            scenario.onActivity { baseline.addAll(it.viewportSnapshot) }
            ui.onNodeWithText(labels.getString(R.string.pdf_flow)).performScrollTo().performClick()
            ui.onNodeWithTag("pdfRead").performClick()
            ui.waitUntil(30000) { ui.onAllNodesWithTag("pdfText").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("pdfText").assertTextContains("Page 1",substring=true)
            compareProse("PDF")
            fun flowPress(code: Int, expected: Int) {
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
                ui.waitUntil(15000) { pages.getInt(pageKey,-1) == expected &&
                    (if (expected == 1) ui.onAllNodesWithText(labels.getString(R.string.pdf_warning))
                     else ui.onAllNodesWithTag("pdfText")).fetchSemanticsNodes().isNotEmpty() }
                ui.waitForIdle()
                assertEquals(expected,pages.getInt(pageKey,-1))
            }
            prefs.edit().putBoolean(PAGE_KEYS,false).commit()
            flowPress(KeyEvent.KEYCODE_PAGE_DOWN,0)
            prefs.edit().putBoolean(PAGE_KEYS,true).commit()
            flowPress(KeyEvent.KEYCODE_PAGE_DOWN,1)
            flowPress(KeyEvent.KEYCODE_VOLUME_DOWN,2)
            ui.onNodeWithTag("pdfText").assertTextContains("Right column",substring=true)
            flowPress(KeyEvent.KEYCODE_PAGE_UP,1)
            flowPress(KeyEvent.KEYCODE_VOLUME_UP,0)
            prefs.edit().putBoolean(REVERSE_PAGE_KEYS,true).commit()
            flowPress(KeyEvent.KEYCODE_VOLUME_UP,1)
            flowPress(KeyEvent.KEYCODE_PAGE_DOWN,0)
            prefs.edit().putBoolean(REVERSE_PAGE_KEYS,false).commit()
            android.util.Log.i("ORMeasure","FlowKey controls OK")
            ui.onNodeWithTag("pdfOriginal").performClick()
            scenario.onActivity { assertEquals(baseline,it.viewportSnapshot) }
            pdfOptions()
            val scan = ui.onNodeWithText(context.readerLabels().getString(R.string.scan_mode))
            scan.performScrollTo().performClick()
            scan.assertIsSelected()
            ui.onNodeWithText(context.readerLabels().getString(R.string.fit_ink)).performScrollTo().performClick()
            ui.waitUntil(10000) {
                var fitted = false
                scenario.onActivity { fitted = it.viewportSnapshot[2] > 1f }
                fitted
            }
            pdfOptions()
            ui.onNodeWithText(context.readerLabels().getString(R.string.reset_crop)).performScrollTo().performClick()
            scenario.onActivity { assertEquals(1f,it.viewportSnapshot[2]) }
        }
    }
}
