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
    @Test
    fun remapsSemanticBlocksAndKeepsZeroWidthImageAnchors() {
        val source = "before word after"
        val ranges = listOf(
            TextRange(7, 11),
            TextRange(12, 12)
        )

        val changed = replaceWholeWordWithRanges(source, "word", "longer", ranges)

        assertEquals("before longer after", changed.first)
        assertEquals(TextRange(7, 13), changed.second[0])
        assertEquals(TextRange(14, 14), changed.second[1])
    }


    @Test fun sourceAnchorsSurviveRuleChanges() {
        val shelf = listOf(WordCorrection("cat","kitten"))
        val book = listOf(WordCorrection("cat","feline"),WordCorrection("cat","lynx",4,"local"))
        for (format in listOf("txt","fb2","epub","doc","docx","rtf","mobi","azw3","odt","md","html","pdf")) {
            val source = ReadingDocument("cat cat cat catalog",sourceFormat=format,
                styles=listOf(InlineStyleRange(TextRange(4,7),italic=true)))
            val result = renderCorrections(source,book,shelf)
            assertEquals("feline lynx feline catalog",result.text)
            assertEquals(TextRange(7,11),result.styles.single().range)
            assertEquals(4,result.offsets.original(7))
            assertEquals(12,result.offsets.display(8))
            assertEquals("kitten lynx kitten catalog",renderCorrections(source,book.drop(1),shelf).text)
            assertEquals(source.text,renderCorrections(source,emptyList(),emptyList()).text)
        }
    }

    @Test fun migrateDisplayedPosition() {
        val source = ReadingDocument("cat cat cat")
        val old = listOf(WordCorrection("cat","kitten"),WordCorrection("kitten","tiger",7,"local",false))
        val rules = anchorLegacy(source,old,emptyList())
        assertEquals(4,rules.last().position)
        assertEquals("kitten tiger kitten",renderCorrections(source,rules,emptyList()).text)
        assertEquals("cat tiger cat",renderCorrections(source,rules.drop(1),emptyList()).text)
    }

    @Test fun largeRepeatedText() {
        val source = ReadingDocument("river riverboat river. ".repeat(50000))
        val before = System.nanoTime()
        val result = renderCorrections(source,emptyList(),listOf(WordCorrection("river","waterway")))
        val elapsed = (System.nanoTime()-before)/1000000
        println("Editor chars="+source.text.length+" result="+result.text.length+" ms="+elapsed)
        assertEquals("waterway riverboat waterway. ".repeat(50000),result.text)
        assertEquals(source.text.length,result.offsets.original(result.text.length))
    }
}
