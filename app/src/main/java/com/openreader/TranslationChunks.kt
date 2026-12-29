package com.openreader

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*

internal fun translationChunks(text: String): Sequence<String> = sequence {
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 1200, text.length)
        if (end < text.length) {
            val split = text.lastIndexOfAny(charArrayOf('\n', ' ', '。', '.', '?', '!'), end - 1)
            if (split > start + 300) end = split + 1
            if (text[end - 1].isHighSurrogate()) end--
        }
        yield(text.substring(start, end))
        start = end
    }
}

// Cache completed chunks only. Content and language pair are part of the key.
internal suspend fun translatedCopy(dir: File, pair: String, pages: Sequence<String>,
                                    progress: (Int) -> Unit, translate: suspend (String) -> String): File {
    dir.mkdirs()
    val output = File.createTempFile("translated-", ".txt", dir)
    var done = 0
    try {
        output.bufferedWriter().use { writer ->
            writer.appendLine("Translated by Google · $pair").appendLine()
            for (page in pages) {
                currentCoroutineContext().ensureActive()
                for (chunk in translationChunks(page)) {
                    currentCoroutineContext().ensureActive()
                    var first = true
                    for (line in chunk.splitToSequence('\n')) {
                        if (!first) writer.appendLine()
                        first = false
                        val clean = line.trim()
                        if (clean.isEmpty()) {
                            writer.append(line)
                        } else {
                            writer.append(line.takeWhile { it.isWhitespace() })
                            val key = MessageDigest.getInstance("SHA-256").digest("$pair\n$clean".toByteArray())
                                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
                            val cached = File(dir, key)
                            if (!cached.exists()) {
                                currentCoroutineContext().ensureActive()
                                val result = translate(clean)
                                require(result.isNotBlank())
                                val tmp = File.createTempFile("part", ".tmp", dir)
                                try {
                                    tmp.writeText(result)
                                    check(tmp.renameTo(cached) || cached.exists())
                                } finally { tmp.delete() }
                            }
                            writer.append(cached.readText())
                            writer.append(line.takeLastWhile { it.isWhitespace() })
                            done++
                            progress(done)
                        }

                    }
                }
                writer.appendLine()
            }
        }
        require(done > 0)
        return output
    } catch (e: Throwable) { output.delete(); throw e }
}
