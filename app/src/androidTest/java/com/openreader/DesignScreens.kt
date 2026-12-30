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

class DesignScreens {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun capture() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "design") return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("openreader", Context.MODE_PRIVATE)
        check(prefs.all.isEmpty())
        val file = File(context.filesDir, "fixture.txt")
        val intro = "Содержание\nГлава 1Берег далёкого моря и очень длинное название первой главы\nАри\nГлава 2 Море\nРг\n"
        file.writeText(intro + "Глава 1\nНачало текста.\nГлава 2\nПример  строки." + "\nЕщё одна строка для проверки страниц в электронной книге.".repeat(170))
        val uri = Uri.fromFile(file).toString()
        val key = "page_char_" + uri.hashCode()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        prefs.edit().putString("language", "ru").putString("last_seen_version", version).putInt(key, 12).putFloat("font_size", 22f).putString("reader_theme", "sepia")
            .putString("books", """[{"uri":"$uri","title":"Далёкий берег","author":"А. Ветров","format":"txt","length":46}]""").commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun await(matcher: SemanticsMatcher) {
                ui.waitUntil(30000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            }
            fun shot(name: String) {
                ui.waitForIdle()
                Thread.sleep(650)
                val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                File(context.filesDir, "$name.png").outputStream().use {
                    check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
                bitmap.recycle()
            }
            await(hasTestTag("readCover"))
            shot("library")
            ui.onNodeWithTag("librarySettings").performClick()
            await(hasText("Готово"))
            shot("settings")
            ui.onNodeWithText("Готово").performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithText("Готово").fetchSemanticsNodes().isEmpty() }
            ui.onNodeWithText("Далёкий берег", useUnmergedTree = true).performScrollTo().performTouchInput { click() }
            await(hasText("О книге"))
            shot("details")
            ui.onNodeWithText("‹ Назад").performClick()
            ui.onNodeWithTag("readCover").performScrollTo().performTouchInput { click() }
            await(hasText("Начало текста.", substring = true))
            fun geometry(): String {
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                val text = ui.onNodeWithText("Начало текста.", substring = true)
                text.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                return "${text.fetchSemanticsNode().boundsInRoot} ${layout.getBoundingBox(intro.length)} ${layout.size} ${prefs.getInt(key, -1)}"
            }
            shot("full")
            val original = geometry()
            fun center() = ui.onNodeWithTag("readingArea").performTouchInput { click() }
            center()
            shot("reading")
            val open = geometry()
            center()
            shot("restored")
            val restored = geometry()
            android.util.Log.i("ORMeasure", "geometry $original open $open restored $restored")
            if (version.orEmpty().contains("rc8")) {
                assertEquals(original, open)
                assertEquals(original, restored)
                val area = ui.onNodeWithTag("readingArea")
                fun hold(percent: Int, reverse: Boolean = false) {
                    area.performTouchInput {
                        if (percent == 0) down(androidx.compose.ui.geometry.Offset(width * (if (reverse) .05f else .95f), height / 2f))
                        else moveTo(androidx.compose.ui.geometry.Offset(width * (if (reverse) .05f + percent / 100f
                            else .95f - percent / 100f), height / 2f), 75)
                    }
                }
                hold(0)
                for (percent in listOf(25, 50, 75)) {
                    hold(percent)
                    shot("drag$percent")
                    assertEquals(12, prefs.getInt(key, -1))
                    if (percent == 50) shot("held")
                }
                hold(5)
                area.performTouchInput { advanceEventTime(260); up() }
                shot("returned")
                assertEquals(12, prefs.getInt(key, -1))
                hold(0)
                hold(65)
                area.performTouchInput { advanceEventTime(240); up() }
                ui.waitUntil(5000) { prefs.getInt(key, -1) > 12 }
                val adjacent = prefs.getInt(key, -1)
                shot("adjacent")
                hold(0, true)
                hold(50, true)
                shot("backward")
                assertEquals(adjacent, prefs.getInt(key, -1))
                area.performTouchInput { advanceEventTime(240); up() }
                ui.waitUntil(5000) { prefs.getInt(key, -1) == 0 }
                shot("first")

                area.performTouchInput {
                    down(androidx.compose.ui.geometry.Offset(width * 0.85f, height / 2f))
                    moveTo(androidx.compose.ui.geometry.Offset(width * 0.4f, height / 2f))
                    cancel()
                }
                shot("cancelled")
                assertEquals(0, prefs.getInt(key, -1))
                area.performTouchInput { swipeLeft() }
                ui.waitUntil(5000) { prefs.getInt(key, -1) > 12 }
                Thread.sleep(600)
                ui.onNodeWithTag("readingArea").performTouchInput { swipeRight() }
                ui.waitUntil(5000) { prefs.getInt(key, -1) == 0 }
                Thread.sleep(600)
                area.performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.1f, height / 2f)) }
                assertEquals(0, prefs.getInt(key, -1))
                // Compose normally fast-forwards animations under test. Expose the actual intermediate frames.
                ui.mainClock.autoAdvance = false
                try {
                    area.performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.9f, height / 2f)) }
                    repeat(26) { frame ->
                        ui.mainClock.advanceTimeByFrame()
                        Thread.sleep(35)
                        if (frame == 10) shot("fold")
                    }
                } finally { ui.mainClock.autoAdvance = true }
                ui.waitUntil(5000) { prefs.getInt(key, -1) > 0 }
                val advanced = prefs.getInt(key, -1)
                assertEquals(adjacent, advanced)
                area.performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.1f, height / 2f)) }
                ui.waitUntil(5000) { prefs.getInt(key, -1) == 0 }
                Thread.sleep(500)
            }
            center()
            ui.onNodeWithContentDescription("Оглавление").performClick()
            shot("contents")
        }
    }
}
