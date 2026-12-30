package com.openreader

import org.junit.Assert.*
import org.junit.Test

class ContrastTest {
    @Test fun readablePairs() {
        assertEquals(21.0, contrastRatio(0, 0xffffff), 0.0001)
        assertEquals(1.0, contrastRatio(0x558877, 0x558877), 0.0001)
        assertTrue(contrastRatio(0x777777, 0xffffff) < 4.5)
        assertTrue(contrastRatio(0x767676, 0xffffff) > 4.5)
        assertTrue(listOf("light", "dark", "paper", "sepia").all { PageStyle(theme = it).readable })
        assertFalse(PageStyle(ink = 0xffffff, paper = 0xffffff).readable)
        assertEquals(listOf(32, 32, 32, 16), PageStyle().run { listOf(left, top, right, bottom) })
    }
}
