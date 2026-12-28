package com.openreader

import android.content.Context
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
        file.writeText("Глава 1\nНачало текста.\nГлава 2\nПример  строки.")
        val uri = Uri.fromFile(file).toString()
        val key = "page_char_" + uri.hashCode()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        prefs.edit().putString("last_seen_version", version).putInt(key, 12)
            .putString("books", """[{"uri":"$uri","title":"Fixture","format":"txt","length":46}]""").commit()
        ActivityScenario.launch(MainActivity::class.java).use {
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
            assertEquals(12, prefs.getInt(key, -1))
            ui.onNodeWithText("‹ Назад").performClick()
            ui.onNodeWithTag("readCover").performScrollTo().performTouchInput { click() }
            await(hasText("Начало текста.", substring = true))
            assertEquals(uri, prefs.getString("active_book_uri", null))
            assertEquals(12, prefs.getInt(key, -1))
        }
    }
}
