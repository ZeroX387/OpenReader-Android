package com.openreader.mobi

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MobiBinaryIntegrationTest {
    @Test
    fun readsMinimalPalmDatabaseMobi6FileEndToEnd() {
        val titleBytes = "Fixture".toByteArray(StandardCharsets.UTF_8)
        val body = "<mbp:pagebreak/><p>OpenReader integration fixture</p>"
            .toByteArray(StandardCharsets.UTF_8)
        val record0Size = 264 + titleBytes.size
        val record0 = ByteBuffer.allocate(record0Size).order(ByteOrder.BIG_ENDIAN)
        record0.putShort(0, 1) // PalmDOC: uncompressed
        record0.putShort(8, 1) // one text record
        record0.putShort(10, 4096)
        record0.putShort(12, 0) // no encryption
        record0.position(16)
        record0.put("MOBI".toByteArray(StandardCharsets.US_ASCII))
        record0.putInt(20, 232) // MOBI header length
        record0.putInt(24, 2) // book type
        record0.putInt(28, 65001) // UTF-8
        record0.putInt(32, 1234) // unique id
        record0.putInt(36, 6) // MOBI 6
        record0.putInt(84, 264) // title offset
        record0.putInt(88, titleBytes.size)
        record0.put(94, 0) // locale region
        record0.put(95, 9) // English language
        record0.putInt(108, 0) // resource start
        record0.putInt(112, 0)
        record0.putInt(116, 0)
        record0.putInt(128, 0) // no EXTH
        record0.putInt(240, 0) // no trailing entry flags
        record0.putInt(244, -1) // no INDX
        record0.position(264)
        record0.put(titleBytes)

        val tableEnd = 78 + 2 * 8
        val record1Offset = tableEnd + record0Size
        val fileBytes = ByteBuffer.allocate(record1Offset + body.size).order(ByteOrder.BIG_ENDIAN)
        fileBytes.put("OpenReader MOBI fixture".toByteArray(StandardCharsets.US_ASCII))
        fileBytes.position(60)
        fileBytes.put("BOOK".toByteArray(StandardCharsets.US_ASCII))
        fileBytes.put("MOBI".toByteArray(StandardCharsets.US_ASCII))
        fileBytes.putShort(76, 2)
        fileBytes.position(78)
        fileBytes.putInt(tableEnd)
        fileBytes.putInt(0)
        fileBytes.putInt(record1Offset)
        fileBytes.putInt(0)
        fileBytes.position(tableEnd)
        fileBytes.put(record0.array())
        fileBytes.put(body)

        val file = File.createTempFile("openreader-mobi-fixture", ".mobi")
        try {
            file.writeBytes(fileBytes.array())
            val book = MobiReader().readMobi(file)
            try {
                assertEquals("Fixture", book.metadata.title)
                val kf6Book = book as KF6Book
                assertTrue(kf6Book.sections.size >= 2)
                val text = kf6Book.sections.joinToString("") { kf6Book.getSectionText(it) }
                assertTrue(text.contains("OpenReader integration fixture"))

                val expectedBytes = body
                assertEquals(
                    String(expectedBytes, StandardCharsets.UTF_8),
                    String(book.readTextBytes(0, expectedBytes.size), StandardCharsets.UTF_8)
                )
                try {
                    book.readTextBytes(expectedBytes.size, 1)
                    throw AssertionError("Out-of-range MOBI text reads must fail")
                } catch (_: IllegalArgumentException) {
                    // Expected: range is outside the decompressed text.
                }

                // Skipping exactly to EOF must not attempt to open a non-existent text record.
                val stream = book.getTextRecordInputStream()
                val remaining = stream.available()
                assertTrue(remaining > 0)
                assertEquals(remaining.toLong(), stream.skip(remaining.toLong()))
                assertEquals(-1, stream.read())
                assertEquals(0, stream.available())
            } finally {
                book.close()
            }
        } finally {
            file.delete()
        }
    }
}
