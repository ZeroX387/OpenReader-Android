package com.openreader

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.*
import org.junit.Test

class TranslationProbe {
    @Test fun realModel() {
        val phase = InstrumentationRegistry.getArguments().getString("phase")
        if (phase != "model" && phase != "offline") return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        runBlocking {
            GoogleSession.allow()
            withModel(context, "en", "ru") { model ->
                if (phase == "offline") {
                    val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
                    check(cm.activeNetwork == null)
                    val dir = File(context.cacheDir, "resume-probe")
                    val source = (1..60).joinToString("\n") { number ->
                        "Chapter $number\n" + ("The cat is sleeping under the tree.\n".repeat(80))
                    }
                    var calls = 0
                    val interrupted = launch {
                        translatedCopy(dir, "en-ru", sequenceOf(source), {
                            if (it == 50) cancel()
                        }) { calls++; model.convert(it) }
                    }
                    interrupted.join()
                    check(interrupted.isCancelled && calls > 0)
                    var blocks = 0
                    val copy = translatedCopy(dir, "en-ru", sequenceOf(source), { blocks = it }) {
                        check(it != "Chapter 1")
                        calls++
                        model.convert(it)
                    }
                    check(blocks == 4860) { "Expected 4860 blocks, got $blocks" }
                    val headings = Regex("(?m)^Chapter [0-9]+").findAll(source).map {
                        ReaderChapter(it.value, it.range.first, 1)
                    }.toList()
                    val html = File(dir, "copy.html")
                    exportChapterHtml(source, headings, copy, html.outputStream())
                    check(html.useLines { lines -> lines.count { it.startsWith("<h1>") } } == 60)
                    check(copy.useLines { lines -> lines.count { line -> line.any { it in 'А'..'я' } } } >= 4800)
                    android.util.Log.i("ORMeasure", "offline blocks=$blocks calls=$calls html=" + html.length())
                    return@withModel
                }
                val fragment = model.convert("Hello, world!")
                check(fragment.any { it in 'А'..'я' })
                val book = sequenceOf("Chapter one\nThe cat is sleeping.\n\nChapter two\nThe cat is awake.")
                val copy = translatedCopy(File(context.cacheDir, "probe"), "en-ru", book, {}) { model.convert(it) }
                check(copy.readLines().count { line -> line.any { it in 'А'..'я' } } == 4)
                println(fragment + "\n" + copy.readText())
            }
        }
    }
}
