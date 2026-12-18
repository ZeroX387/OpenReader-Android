package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

class TxtReaderTest {
    @Test
    fun decodesUtf8Text() {
        val bytes = "Привет, мир".toByteArray(Charsets.UTF_8)
        assertEquals("Привет, мир", decodeTxtBytes(bytes))
    }

    @Test
    fun skipsUtf8Bom() {
        val payload = "Книга".toByteArray(Charsets.UTF_8)
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + payload
        assertEquals("Книга", decodeTxtBytes(bytes))
    }

    @Test
    fun fallsBackToWindows1251ForLegacyCyrillic() {
        val bytes = "Старый текст".toByteArray(Charset.forName("windows-1251"))
        assertEquals("Старый текст", decodeTxtBytes(bytes))
    }

    @Test
    fun emptyFileDecodesToEmptyText() {
        assertEquals("", decodeTxtBytes(byteArrayOf()))
    }

    @Test
    fun decodesUtf16LeWithBom() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            "Текст".toByteArray(Charset.forName("UTF-16LE"))
        assertEquals("Текст", decodeTxtBytes(bytes))
    }

    @Test
    fun decodesUtf16BeWithBom() {
        val bytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
            "Текст".toByteArray(Charset.forName("UTF-16BE"))
        assertEquals("Текст", decodeTxtBytes(bytes))
    }

    @Test
    fun detectsUtf16LeWithoutBom() {
        val bytes = "Текст".toByteArray(Charset.forName("UTF-16LE"))
        assertEquals("Текст", decodeTxtBytes(bytes))
    }

    @Test
    fun detectsUtf16BeWithoutBom() {
        val bytes = "Текст".toByteArray(Charset.forName("UTF-16BE"))
        assertEquals("Текст", decodeTxtBytes(bytes))
    }
}
