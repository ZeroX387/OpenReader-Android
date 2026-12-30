package com.openreader

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*

internal fun translationChunks(text: String): Sequence<String> = sequence {
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 1200, text.length)
        if (end < text.length) {
            // Prefer a real paragraph boundary, then a sentence, then a word.
            // Search only within this chunk, even for a single multi-megabyte line.
            val window = text.substring(start, end)
            val split = start + (window.lastIndexOf('\n').takeIf { it >= 0 }
                ?: window.lastIndexOfAny(charArrayOf('。', '.', '?', '!')).takeIf { it > 300 }
                ?: window.lastIndexOf(' '))
            if (split >= start) end = split + 1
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
            writer.appendLine("Translated by Google · $pair · https://translate.google.com/").appendLine()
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
                            writer.append(cached.readText().replace('\n', ' ').replace('\r', ' '))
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

/** One source line maps to one translated line. Only trusted chapter offsets create headings. */
internal suspend fun exportChapterHtml(source: String, chapters: List<ReaderChapter>, copy: File,
                                       output: java.io.OutputStream) {
    val levels = chapters.associate { it.offset to it.level.coerceIn(1, 6) }
    fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    output.bufferedWriter().use { html ->
        html.appendLine("<!doctype html><meta charset=utf-8><title>Translated by Google</title>")
        html.appendLine("""<a href="https://translate.google.com/" rel="noreferrer"><img alt="powered by Google Translate" style="background:white;padding:8px;width:176px;max-width:85%;height:auto" src="data:image/png;base64,$googleBadge"></a>""")
        html.appendLine("<style>body{max-width:42em;margin:auto;padding:1em;overflow-wrap:anywhere}p{white-space:pre-wrap}</style>")
        copy.bufferedReader().use { input ->
            html.appendLine("<small>" + escape(requireNotNull(input.readLine())) + "</small>")
            input.readLine()
            var start = 0
            while (start < source.length) {
                currentCoroutineContext().ensureActive()
                val end = source.indexOf('\n', start).let { if (it < 0) source.length else it }
                var offset = start
                while (offset < end && source[offset].isWhitespace()) offset++
                val tag = (levels[start] ?: levels[offset])?.let { "h$it" } ?: "p"
                val line = requireNotNull(input.readLine())
                html.appendLine("<$tag>" + escape(line) + "</$tag>")
                start = end + 1
            }
        }
    }
}
