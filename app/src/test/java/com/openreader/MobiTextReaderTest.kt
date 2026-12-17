package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MobiTextReaderTest {
    @Test
    fun detectsPngFromItsSignature() {
        val pngHeader = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        assertEquals("image/png", detectMobiImageMimeType("kindle:embed:1", pngHeader))
    }

    @Test
    fun prefersDeclaredSupportedMimeType() {
        assertEquals(
            "image/jpeg",
            detectMobiImageMimeType("kindle:embed:1?mime=image/jpeg", byteArrayOf(1, 2, 3))
        )
    }

    @Test
    fun rejectsUnknownImagePayloads() {
        assertNull(detectMobiImageMimeType("kindle:embed:1", byteArrayOf(1, 2, 3)))
    }
}
