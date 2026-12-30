package com.openreader

import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class ProfileUiTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun previewAndRestore() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "profiles") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("openreader", 0)
        check(prefs.all.isEmpty())
        val file = File(context.filesDir, "layout.txt")
        file.writeText("A quiet day by the sea. ".repeat(600))
        val uri = Uri.fromFile(file).toString()
        val anchor = "page_char_" + uri.hashCode()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        prefs.edit().putString("language", "ru").putString("last_seen_version", version)
            .putString("reader_theme", "sepia").putFloat("font_size", 22f)
            .putString("books", encodeBooks(listOf(LocalBook(uri, "Тест", length = file.length().toInt()))))
            .putString("active_book_uri", uri).putInt(anchor, 15).commit()

        fun waitFor(m: SemanticsMatcher) {
            ui.waitUntil(30000) { ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
        }
        fun clickTag(tag: String) {
            waitFor(hasTestTag(tag))
            ui.onNodeWithTag(tag).performScrollTo().performClick()
            ui.waitForIdle()
        }
        fun slider(tag: String, value: Float) {
            ui.onNodeWithTag(tag).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
            ui.waitForIdle()
        }
        fun openOptions() {
            waitFor(hasText("quiet", substring = true))
            if (ui.onAllNodesWithContentDescription("Настройки").fetchSemanticsNodes().isEmpty())
                ui.onNodeWithTag("readingArea").performTouchInput { click() }
            ui.onNodeWithContentDescription("Настройки").performClick()
            clickTag("profiles")
            waitFor(hasTestTag("profileApply"))
        }
        fun saveImage(name: String) {
            Thread.sleep(500)
            val b = instrumentation.uiAutomation.takeScreenshot()
            File(context.filesDir, "$name.png").outputStream().use {
                check(b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }
            b.recycle()
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openOptions()
            saveImage("profiles")
            slider("marginLeft", 20f)
            slider("marginRight", 24f)
            slider("marginTop", 40f)
            slider("marginBottom", 12f)
            clickTag("profileProgress")
            clickTag("editColors")
            slider("channelR", 0f)
            slider("channelG", 0f)
            slider("channelB", 0f)
            ui.onNodeWithTag("profileApply").assertIsNotEnabled()
            slider("channelR", 255f)
            slider("channelG", 250f)
            slider("channelB", 235f)
            ui.onNodeWithTag("profileApply").assertIsEnabled()
            clickTag("profileSave0")
            waitFor(hasTestTag("profileName"))
            ui.onNodeWithTag("profileName").performTextInput("Вечер")
            ui.onNodeWithTag("profileConfirm").performClick()
            ui.waitUntil(5000) { prefs.contains("profile.0.name") }
            assertFalse(prefs.contains("flow.left"))
            assertEquals(15, prefs.getInt(anchor, -1))
            ui.onNodeWithTag("profileCancel").performClick()
            clickTag("profiles")
            clickTag("profileLoad0")
            ui.onNodeWithTag("profileApply").performClick()
            ui.waitUntil(5000) { prefs.getInt("flow.left", -1) == 20 }
            scenario.recreate()
            waitFor(hasText("quiet", substring = true))
            val style = PageStyle.read(prefs)
            assertEquals(PageStyle(20, 40, 24, 12, monochrome, "sepia", 0xFFFAEB), style)
            val bounds = ui.onNodeWithText("quiet", substring = true).fetchSemanticsNode().boundsInWindow
            val density = context.resources.displayMetrics.density
            assertEquals(20 * density, bounds.left, 1f)
            assertEquals(40 * density, bounds.top, 1f)
            assertEquals(15, prefs.getInt(anchor, -1))
            saveImage("custom")
            openOptions()
            clickTag("profileReset")
            ui.onNodeWithTag("profileApply").performClick()
            ui.waitUntil(5000) { prefs.getInt("flow.left", -1) == 32 }
            assertEquals(PageStyle(), PageStyle.read(prefs))
            assertEquals(18f, prefs.getFloat("font_size", 0f), 0f)
            assertEquals("sepia", prefs.getString("reader_theme", null))
            assertEquals(style, ReadingProfile.load(prefs, 0).style)
            openOptions()
            ui.onNodeWithTag("profileCancel").performClick()
            clickTag("personal")
            clickTag("profiles")
            clickTag("profileLoad0")
            ui.onNodeWithTag("profileApply").performClick()
            val ownKey = localScope(uri)
            ui.waitUntil(5000) { prefs.getInt(ownKey + "flow.left", -1) == 20 }
            assertEquals(32, prefs.getInt("flow.left", -1))
            scenario.recreate()
            waitFor(hasText("quiet", substring = true))
            assertEquals(20 * density, ui.onNodeWithText("quiet", substring = true).fetchSemanticsNode().boundsInWindow.left, 1f)
            openOptions()
            ui.onNodeWithTag("profileCancel").performClick()
            clickTag("personal")
            assertFalse(prefs.contains(ownKey + "font_size"))
            assertEquals(15, prefs.getInt(anchor, -1))
        }
    }
}
