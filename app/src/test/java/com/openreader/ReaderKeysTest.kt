package com.openreader

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test

class ReaderKeysTest {
    @Test fun eachPressTurnsOnceAndOwnsItsReleaseAcrossLoading() {
        val keys = ReaderKeys()
        val turns = mutableListOf<Int>()
        fun event(code: Int, action: Int, repeat: Int = 0, ready: Boolean = true, reverse: Boolean = false) =
            keys.route(4, code, action, repeat, true, reverse) {
                if (ready) turns.add(it) else false
            }
        for (reverse in listOf(false, true)) {
            for (key in listOf(KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
                    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN)) {
                assertTrue(event(key, KeyEvent.ACTION_DOWN, reverse = reverse))
                assertTrue(event(key, KeyEvent.ACTION_DOWN, repeat = 1))
                assertTrue(event(key, KeyEvent.ACTION_UP, ready = false))
                assertFalse(event(key, KeyEvent.ACTION_UP))
            }
        }
        assertEquals(listOf(-1, 1, -1, 1, 1, -1, 1, -1), turns)
    }

    @Test fun disabledUnfocusedAndUnrelatedKeysAreNotClaimed() {
        val keys = ReaderKeys()
        for (code in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER,
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_DPAD_DOWN)) {
            assertFalse(keys.route(1, code, KeyEvent.ACTION_DOWN, 0, true, false) { error("wrong key") })
        }
        val code = KeyEvent.KEYCODE_VOLUME_UP
        assertFalse(keys.route(1, code, KeyEvent.ACTION_DOWN, 0, false, false) { error("disabled") })
        assertFalse(keys.route(1, code, KeyEvent.ACTION_DOWN, 0, true, false) { false })
        assertFalse(keys.route(1, code, KeyEvent.ACTION_DOWN, 2, true, false) { error("held elsewhere") })
        assertFalse(keys.route(1, code, KeyEvent.ACTION_UP, 0, true, false) { error("orphan up") })
    }

    @Test fun noDuplicateNavigationAtBookEdges() {
        assertNull(pageTarget(0, 0, 1))
        assertNull(pageTarget(0, 1, 1))
        assertNull(pageTarget(0, 5, -1))
        assertNull(pageTarget(4, 5, 1))
        assertEquals(1, pageTarget(0, 5, 1))
        assertEquals(3, pageTarget(4, 5, -1))
    }
}
