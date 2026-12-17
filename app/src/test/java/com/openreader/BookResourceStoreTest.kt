package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookResourceStoreTest {
    @Test
    fun detectsPngBySignatureWhenMimeTypeIsMissing() {
        val pngHeader = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        assertEquals("image/png", detectEmbeddedImageMimeType("application/octet-stream", pngHeader))
    }

    @Test
    fun rejectsUnsupportedAndUnknownPayloads() {
        assertNull(detectEmbeddedImageMimeType("image/svg+xml", byteArrayOf(1, 2, 3)))
        assertNull(detectEmbeddedImageMimeType("application/octet-stream", byteArrayOf(1, 2, 3)))
    }
}
