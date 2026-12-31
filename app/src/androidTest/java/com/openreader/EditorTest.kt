package com.openreader

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.*

class EditorTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun scopeAndUndo() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "editor") return
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val prefs = ctx.getSharedPreferences("openreader",0)
        val file = File(ctx.filesDir,"editor.txt")
        val text = "river river river and a small boat.\n".repeat(240)
        file.writeText(text)
        val book = LocalBook(android.net.Uri.fromFile(file).toString(),"River",collection="North")
        val version = ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName
        prefs.edit().putString("last_seen_version",version).putString("language","ru")
            .putString("books",encodeBooks(listOf(book))).commit()
        fun waitFor(m: SemanticsMatcher) = ui.waitUntil(20000) { ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
        fun ready(s: String) {
            waitFor(hasText(s,substring=true))
            ui.waitForIdle()
        }
        fun edit(word: String,local: Boolean = false) {
            ui.onNodeWithTag("readingArea").performTouchInput { click() }
            ui.onNodeWithTag("editPencil").performClick()
            ui.onNodeWithTag(if(local) "editOnce" else "editEvery").performClick()
            ui.waitForIdle()
            val node = ui.onAllNodesWithText("small boat",substring=true)[0]
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(results) }
            val layout = results.single()
            val center = layout.getBoundingBox(layout.layoutInput.text.text.indexOf(word)+1).center
            node.performTouchInput { click(center) }
            waitFor(hasTestTag("editorOriginal"))
            ui.onNodeWithTag("editorOriginal").assertTextEquals(word)
        }
        fun save(word: String) {
            ui.onNodeWithTag("editorDraft").performTextReplacement(word)
            ui.onNodeWithTag("editorSave").performClick()
            ui.waitUntil(15000) { ui.onAllNodesWithTag("editorSave").fetchSemanticsNodes().isEmpty() }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor(hasTestTag("readCover"))
            ui.onNodeWithTag("readCover").performClick()
            ready("river river")
            edit("river")
            ui.onNodeWithTag("editorDraft").performTextReplacement("draft")
            ui.onNodeWithTag("editorOriginal").assertTextEquals("river")
            ui.onNodeWithTag("editorClose").performClick()
            check(loadWordCorrections(ctx,book.uri).isEmpty())
            ready("river river")
            edit("river",true)
            save("stream")
            ready("stream river river")
            edit("river")
            ui.onNodeWithTag("editorShelf").performScrollTo().performClick()
            ui.waitForIdle()
            Thread.sleep(400)
            File(ctx.filesDir,"editor.png").outputStream().use { inst.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it) }
            save("lake")
            ready("stream lake lake")
            fun opened(uri: String,collection: String) = applyWordCorrectionsToDocument(ctx,uri,ReadingDocument(text),collection).text
            check(opened("later","North").startsWith("lake lake lake"))
            check(opened("later","north") == text)
            check(opened("later","South") == text)
            check(opened(book.uri,"South").startsWith("stream river river"))
            saveCollectionWordCorrections(ctx,"South",listOf(WordCorrection("river","pond")))
            check(opened("later","South").startsWith("pond pond pond"))
            edit("lake")
            save("bay")
            ready("stream bay bay")
            check(opened("later","North").startsWith("lake lake"))
            edit("bay")
            ui.onNodeWithTag("editorUndo").performScrollTo().performClick()
            ready("stream lake lake")
            edit("lake")
            ui.onNodeWithTag("editorShelf").performScrollTo().performClick()
            ui.onNodeWithTag("editorUndo").performScrollTo().performClick()
            ready("stream river river")
            check(opened("later","North") == text)
            check(opened("later","South").startsWith("pond pond pond"))
            check(file.readText() == text)
            android.util.Log.i("ORMeasure","Editor scope and undo OK")
        }
    }
}
