package com.openreader

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.graphics.pdf.PdfDocument
import com.openreader.pdf.SimplePdfActivity
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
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
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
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
            ui.onNodeWithTag("readCover").performScrollTo().performTouchInput { click() }
            await(hasText("Начало текста.", substring = true))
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
                ui.waitUntil(10000) {
                    var focused = false
                    scenario.onActivity { focused = it.hasWindowFocus() && it.pageTurn != null && it.pageTurn?.invoke(0) == true }
                    focused
                }
            }
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(12, prefs.getInt(key, -1))
            ui.onNodeWithTag("readingArea").performTouchInput { click() }
            settings()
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
            ui.onNodeWithText("Обратное направление").performClick()
            closeSettings()
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(0, prefs.getInt(key, -1))
            settings()
            ui.onNodeWithText("Обратное направление").performClick()
            ui.onNodeWithText("Перелистывание кнопками").performClick()
            closeSettings()
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(0, prefs.getInt(key, -1))
            settings()
            ui.onNodeWithText("Перелистывание кнопками").performClick()
            closeSettings()
            press(KeyEvent.KEYCODE_PAGE_DOWN)
            assertEquals(second, prefs.getInt(key, -1))
            ui.onNodeWithContentDescription("Оглавление").performClick()
            ui.onNodeWithText("● Глава 2").performClick()
            assertEquals(file.readText().lastIndexOf("Глава 2"), prefs.getInt(key, -1))
            ui.onNodeWithTag("readingArea").assertIsDisplayed()
            ui.onNodeWithContentDescription("Ещё").performClick()
            ui.onNodeWithText("Цитаты").assertExists()
            ui.onNodeWithText("Мини-помощник").assertDoesNotExist()
            ui.onNodeWithText("Определить по тексту").assertDoesNotExist()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertEquals(file.readText().lastIndexOf("Глава 2"), prefs.getInt(key, -1))
        }
        val pdf = File(context.filesDir, "keys.pdf")
        val doc = PdfDocument()
        try {
            for (number in 1..2) {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(300, 450, number).create())
                page.canvas.drawText("Page $number", 10f, 40f, android.graphics.Paint())
                doc.finishPage(page)
            }
            pdf.outputStream().use { doc.writeTo(it) }
        } finally { doc.close() }
        context.getSharedPreferences("shared_books", 0).edit().putString("pdf-fixture", pdf.canonicalPath).commit()
        val pdfUri = Uri.parse("content://${context.packageName}.bookshare/pdf-fixture")
        context.contentResolver.openInputStream(pdfUri)!!.use { assertEquals(37, it.read()) }
        val pages = context.getSharedPreferences("pdf_progress", 0)
        val pageKey = "page_" + pdfUri.toString().hashCode()
        val intent = Intent(context, SimplePdfActivity::class.java).apply {
            data = pdfUri
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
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
                    assertEquals(state, expected, pages.getInt(pageKey, -1))
                }
            }
            turn(KeyEvent.KEYCODE_PAGE_DOWN, 1)
            turn(KeyEvent.KEYCODE_PAGE_DOWN, 1)
            turn(KeyEvent.KEYCODE_PAGE_UP, 0)
        }
    }
}
