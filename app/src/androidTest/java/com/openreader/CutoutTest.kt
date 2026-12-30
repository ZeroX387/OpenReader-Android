package com.openreader

import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CutoutTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun russianVoice() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "voice35") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val text = "Алёна видит замок на горе. На двери замок! Где мука? Какая мука ждать! Я плачу за билет и плачу от счастья.\n— Пётр, ты здесь?\n" + "Однажды над рекой взошла луна. ".repeat(120)
        val narrator = Narrator(context, text) { _, _ -> }
        fun shell(command: String) = android.os.ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText() }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            try {
                scenario.onActivity { narrator.prepare() }
                ui.waitUntil(18000) { narrator.ready }
                val ru = narrator.voices.firstOrNull { it.locale.language == "ru" }
                if (ru == null) {
                    android.util.Log.i("ORMeasure", "API35 no installed local ru voice")
                    return
                }
                scenario.onActivity {
                    narrator.chooseVoice(ru, false)
                    narrator.voices.firstOrNull { it != ru && it.locale.language == "ru" }?.let { narrator.chooseVoice(it,true) }
                    narrator.preview(context.getString(R.string.tts_sample), ru)
                }
                ui.waitUntil(15000) { narrator.generatedAudio }
                scenario.onActivity {
                    narrator.pause()
                    assertNull(narrator.highlight)
                    narrator.play(0)
                }
                ui.waitUntil(15000) { narrator.generatedAudio }
                shell("input keyevent KEYCODE_SLEEP")
                Thread.sleep(1800)
                assertTrue(narrator.playing)
                shell("input keyevent KEYCODE_MEDIA_PAUSE")
                ui.waitUntil(6000) { !narrator.playing }
                shell("input keyevent KEYCODE_WAKEUP")
                shell("wm dismiss-keyguard")
                Thread.sleep(1500)
                scenario.onActivity { narrator.play(0) }
                ui.waitUntil(15000) { narrator.generatedAudio }
                android.util.Log.i("ORMeasure", "API35 local ru PCM, sleep, media pause, resume OK")
            } finally {
                instrumentation.runOnMainSync { narrator.dispose() }
            }
        }
    }

    @Test fun toolbar() {
        val shape = InstrumentationRegistry.getArguments().getString("shape") ?: return
        val baseline = InstrumentationRegistry.getArguments().getString("baseline") == "685"
        if (android.os.Build.VERSION.SDK_INT < 30) return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("openreader", 0)
        val file = File(context.filesDir, "camera.txt")
        file.writeText("Chapter 1\n" + "A morning on a peaceful lake. ".repeat(500))
        val uri = Uri.fromFile(file).toString()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        prefs.edit().putString("language", "ru").putString("last_seen_version", version)
            .putString("books", encodeBooks(listOf(LocalBook(uri, "У озера", length = file.length().toInt()))))
            .putString("active_book_uri", uri).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val landscape = shape.endsWith("-1")
            scenario.onActivity {
                it.requestedOrientation = if (landscape) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            ui.waitUntil(15000) {
                var matches = false
                scenario.onActivity {
                    val decor = it.window.decorView
                    matches = decor.width > 0 && decor.height > 0 && (decor.width > decor.height) == landscape
                }
                matches
            }
            ui.waitUntil(30000) { ui.onAllNodesWithText("peaceful", substring = true).fetchSemanticsNodes().isNotEmpty() }
            val area = ui.onNodeWithTag("readingArea")
            Thread.sleep(500)
            val bounds = area.fetchSemanticsNode().boundsInWindow
            fun geometry(): String {
                val text = ui.onNodeWithText("peaceful", substring = true)
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                text.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                return "${area.fetchSemanticsNode().boundsInWindow} ${text.fetchSemanticsNode().boundsInWindow} ${layout.getBoundingBox(0)} ${layout.size}"
            }
            fun capture(name: String) {
                ui.waitForIdle()
                Thread.sleep(300)
                val bitmap = instrumentation.uiAutomation.takeScreenshot()
                File(context.filesDir, "$name.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
                bitmap.recycle()
            }
            capture("full")
            val closed = geometry()
            area.performTouchInput { click() }
            ui.onNodeWithContentDescription("Настройки").assertIsDisplayed()
            Thread.sleep(500)
            fun counter(): String = ui.onNode(hasText(" / ", substring = true))
                .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text
            val pages = counter()
            assertTrue(pages.startsWith("1 / ") && pages.substringAfter(" / ").toInt() > 1)
            assertEquals(closed, geometry())
            File(context.filesDir, "geometry.txt").writeText("$closed pages=$pages")
            android.util.Log.i("ORMeasure", "viewport $shape baseline=$baseline $closed pages=$pages")
            capture("camera")
            val buttons = if (baseline) emptyList() else listOf("Назад", "Озвучить", "Поиск", "Оглавление", "Настройки", "Ещё")
                .map { ui.onNode(hasContentDescription(it) and hasAnyAncestor(hasTestTag("readerToolbar")))
                    .assertIsDisplayed().fetchSemanticsNode().boundsInWindow }
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                val root = decor.rootWindowInsets
                val safe = root.getInsets(android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.statusBars())
                android.util.Log.i("ORMeasure", "camera $shape $safe ${root.displayCutout?.boundingRects} $bounds $buttons")
                assertEquals(landscape, decor.width > decor.height)
                if (!shape.startsWith("none")) assertNotNull(root.displayCutout)
                if (!baseline) {
                    assertEquals(0f, bounds.left, 1f)
                    assertEquals(0f, bounds.top, 1f)
                    assertEquals(decor.width.toFloat(), bounds.right, 1f)
                    assertEquals(decor.height.toFloat(), bounds.bottom, 1f)
                }
                buttons.forEach {
                    assertTrue(it.top >= safe.top - 1 && it.left >= safe.left - 1 &&
                        it.right <= decor.width - safe.right + 1)
                }
            }
            assertEquals(bounds, area.fetchSemanticsNode().boundsInWindow)
            area.performTouchInput { click() }
            capture("restored")
            assertEquals(closed, geometry())
            if (!baseline) {
                val textBounds = ui.onNodeWithText("peaceful", substring = true).fetchSemanticsNode().boundsInWindow
                val inset = 32f * context.resources.displayMetrics.density
                assertEquals(inset, textBounds.top, 1f)
                assertEquals(inset, textBounds.left, 1f)
                assertEquals(bounds.width - inset, textBounds.right, 1f)
            }
            area.performTouchInput { click() }
            ui.waitForIdle()
            assertEquals(pages, counter())
        }
    }
}
