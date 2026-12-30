package com.openreader

import org.junit.Assert.*
import org.junit.Test

class PagePullTest {
    @Test fun slowReleaseFlingAndReversal() {
        assertFalse(completePull(0.25f, 0f))
        assertFalse(completePull(0.04f, 3f))
        assertTrue(completePull(0.25f, 1.5f))
        assertTrue(completePull(0.5f, 0f))
        assertTrue(completePull(0.75f, 0f))
        assertFalse(completePull(0.55f, -1.2f))
    }
}
