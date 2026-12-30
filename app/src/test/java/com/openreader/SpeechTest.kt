package com.openreader

import org.junit.Assert.*
import org.junit.Test

class SpeechTest {
    @Test fun punctuationAndRoles() {
        val sample = "А. П. Ёлкин заплатил 3.50.\n— Замок?! Ещё один…\nВечер."
        val first = nextSpeech(sample,0)!!
        assertEquals("А. П. Ёлкин заплатил 3.50.",sample.substring(0,first.end))
        val question = nextSpeech(sample,first.end)!!
        assertEquals("— Замок?!",sample.substring(question.start,question.end))
        assertTrue(dialogueAt(sample,question.start))
        assertTrue(dialogueAt(sample,sample.indexOf("Ещё")))
        assertFalse(dialogueAt(sample,sample.indexOf("Вечер")))
    }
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
