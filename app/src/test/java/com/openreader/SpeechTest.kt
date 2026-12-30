package com.openreader

import org.junit.Assert.*
import org.junit.Test

class SpeechTest {
    @Test fun boundedSpeech() {
        val text = "  Один. 二！ " + "a".repeat(319) + "😀" + "b".repeat(6000)
        var offset = 0
        val parts = mutableListOf<String>()
        while (true) {
            val r = nextSpeech(text, offset) ?: break
            assertTrue(r.start >= offset && r.end > r.start && r.end - r.start <= 320)
            assertFalse(text[r.end - 1].isHighSurrogate())
            parts.add(text.substring(r.start, r.end))
            offset = r.end
        }
        assertEquals("Один.", parts.first())
        assertEquals(text.replace(" ", ""), parts.joinToString(""))
        assertNull(nextSpeech("  ", 0))
    }
}
