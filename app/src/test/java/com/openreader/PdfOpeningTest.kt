package com.openreader.pdf

import org.junit.Assert.*
import org.junit.Test

class PdfOpeningTest {
    @Test fun tabsAreSpacesButCorruptionIsNotHidden() {
        assertEquals("раз два три",pdfLayerText("раз\tдва\tтри"))
        assertEquals("a\u0002b\uFFFD",pdfLayerText("a\u0002b\uFFFD"))
    }

    @Test fun publishOnlyOnceAfterClosedChunk() {
        val sent = mutableListOf<String>()
        val start = PdfOpening { sent.add(it) }
        start.accept("A".repeat(12000),false)
        assertTrue(sent.isEmpty())
        start.accept("next\tword",false)
        start.accept("ignored",false)
        assertEquals("A".repeat(12000)+" next word",sent.single())
    }

    @Test fun neverSkipFixedOrIllustratedPage() {
        for (image in listOf(true,false)) {
            val start = PdfOpening { fail("incomplete preview") }
            start.accept(if (image) "caption" else "",image)
            start.accept("A".repeat(14000),false)
        }
    }
}
