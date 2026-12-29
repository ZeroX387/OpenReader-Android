package com.openreader

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test

class TranslationProbe {
    @Test fun realModel() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "model") return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        runBlocking {
            withModel("en", "ru") { model ->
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
