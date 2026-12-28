package com.openreader

import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Run the same test APK before and after adb install -r on a disposable emulator. */
class UpgradeTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun preserveLibrary() {
        val phase = InstrumentationRegistry.getArguments().getString("phase") ?: return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("openreader", 0)
        val file = File(context.filesDir, "upgrade.txt")
        val text = "Глава 1\nГлава 2\nГлава 1\nНачало рассказа.\nГлава 2\nДа!"
        val uri = Uri.fromFile(file).toString()
        val hash = uri.hashCode()
        val key = "page_char_$hash"
        val cover = File(context.filesDir, "saved.png")
        val index = File(context.filesDir, "structure/" + structureKey(uri) + ".index")
        if (phase == "before") {
            check(!file.exists())
            file.writeText(text)
            cover.outputStream().use {
                android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
                    .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            val book = LocalBook(uri, "Принятое название", author = "Автор", coverUri = Uri.fromFile(cover).toString(),
                collection = "Полка", review = "Отзыв", length = text.length)
            val manual = LocalBook("content://fixture/manual", "Мой заголовок", manual = true)
            val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
            context.getSharedPreferences("content_matches", 0).edit()
                .putString("undo_" + structureKey(uri), encodeBooks(listOf(book))).commit()
            check(prefs.edit().putString("last_seen_version", version).putString("language", "ru")
                .putString("books", encodeBooks(listOf(book, manual))).putString("active_book_uri", uri)
                .putInt(key, 12).putBoolean("reader_page_keys", true)
                .putString("bookmarks_$hash", "[12]").commit())
        } else {
            assertTrue(index.isFile)
            assertEquals(prefs.getLong("testIndexTime", -1), index.lastModified())
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            ui.waitUntil(30000) {
                index.isFile && ui.onAllNodesWithText("Начало рассказа.", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            val books = decodeBooks(prefs.getString("books", null)!!)
            val saved = books.first { it.uri == uri }
            assertEquals("Принятое название", saved.title)
            assertEquals("Автор", saved.author)
            assertEquals("Полка", saved.collection)
            assertEquals("Отзыв", saved.review)
            assertEquals(Uri.fromFile(cover).toString(), saved.coverUri)
            assertTrue(cover.length() > 0)
            assertTrue(books.any { it.manual && it.title == "Мой заголовок" })
            assertEquals(text, file.readText())
            assertEquals(12, prefs.getInt(key, -1))
            assertEquals("[12]", prefs.getString("bookmarks_$hash", null))
            assertTrue(prefs.getBoolean("reader_page_keys", false))
            if (phase == "before") {
                check(prefs.edit().putLong("testIndexTime", index.lastModified()).commit())
            } else {
                ui.onNodeWithTag("readingArea").performTouchInput { click() }
                ui.onNodeWithContentDescription("Оглавление").performClick()
                ui.onNodeWithText("Глава 2").performClick()
                assertEquals(text.lastIndexOf("Глава 2"), prefs.getInt(key, -1))
                assertEquals(prefs.getLong("testIndexTime", -1), index.lastModified())
            }
        }
    }
}
