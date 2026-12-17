package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Test

class WordCorrectionsTest {
    @Test
    fun remapsInlineStylesWhenCorrectionChangesWordLength() {
        val source = "A word and word."
        val styles = listOf(
            InlineStyleRange(TextRange(2, 6), italic = true),
            InlineStyleRange(TextRange(11, 15), bold = true)
        )

        val changed = replaceWholeWordWithRanges(
            source,
            "word",
            "longer",
            styles.map { it.range }
        )
        val remappedStyles = styles.zip(changed.second).map { (style, range) ->
            style.copy(range = range)
        }

        assertEquals("A longer and longer.", changed.first)
        assertEquals(TextRange(2, 8), remappedStyles[0].range)
        assertEquals(TextRange(13, 19), remappedStyles[1].range)
        assertEquals(true, remappedStyles[0].italic)
        assertEquals(true, remappedStyles[1].bold)
    }
}
