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

/** Run the same test source before and after adb install -r on a disposable emulator. */
class UpgradeTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun preserveLibrary() {
        val phase = InstrumentationRegistry.getArguments().getString("phase") ?: return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("openreader", 0)
        val file = File(context.filesDir, "upgrade.txt")
        val text = (1133..1150).joinToString("\n") { "Глава $it" } +
            "\nNota bene\nПредисловие переводчика\nВступление.\nhttps://example.org\nГлава 947\nВызов на дом\nНачало рассказа.\nГлава 948\nДа!"
        val uri = Uri.fromFile(file).toString()
        val hash = uri.hashCode()
        val key = "page_char_$hash"
        val cover = File(context.filesDir, "saved.png")
        val index = File(context.filesDir, "structure/" + structureKey(uri) + ".index")
        fun version() = java.io.DataInputStream(index.inputStream()).use { it.readUTF().substringBefore(':') }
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
            assertEquals("v4", version())
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            if (phase == "after") {
                ui.waitUntil(20000) { ui.onAllNodesWithText("Понятно").fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithText("Понятно").performClick()
            }
            ui.waitUntil(30000) {
                index.isFile && version() == (if (phase == "before") "v4" else "v5") &&
                    ui.onAllNodesWithText("Глава 1133", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            ui.waitUntil(10000) {
                var ready = false
                scenario.onActivity { ready = it.hasWindowFocus() && it.pageTurn != null }
                ready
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
            ui.onNodeWithTag("readingArea").performTouchInput { click() }
            ui.waitUntil(10000) {
                ui.onAllNodesWithContentDescription("Оглавление").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithContentDescription("Оглавление").performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithText("Глава 947").fetchSemanticsNodes().isNotEmpty() }
            ui.onNode(hasText("Глава 1150", substring = true) and hasAnyAncestor(isDialog())).assertDoesNotExist()
            if (phase == "after") {
                ui.onNodeWithText("Глава 947").performClick()
                assertEquals(text.indexOf("Глава 947"), prefs.getInt(key, -1))
            }
            val mime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            for (action in listOf(android.content.Intent.ACTION_VIEW, android.content.Intent.ACTION_SEND)) {
                val probe = android.content.Intent(action).setPackage(context.packageName)
                if (action == android.content.Intent.ACTION_VIEW) probe.setDataAndType(Uri.parse("content://fixture/doc"), mime)
                else probe.type = mime
                assertNotNull(probe.resolveActivity(context.packageManager))
            }
        }
    }
}
