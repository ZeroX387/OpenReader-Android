package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

class Fb2ReaderTest {
    @Test
    fun decodesUtf8ByDefault() {
        val xml = "<?xml version=\"1.0\"?><FictionBook>Привет</FictionBook>"
        assertEquals(xml, decodeFb2Bytes(xml.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun respectsWindows1251Declaration() {
        val xml = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><FictionBook>Привет</FictionBook>"
        val bytes = xml.toByteArray(Charset.forName("windows-1251"))
        assertEquals(xml, decodeFb2Bytes(bytes))
    }

    @Test
    fun detectsUtf16LittleEndianBom() {
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-16\"?><FictionBook>Текст</FictionBook>"
        val payload = xml.toByteArray(Charsets.UTF_16LE)
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + payload
        assertEquals(xml, decodeFb2Bytes(bytes))
    }

    @Test
    fun fallsBackToUtf8ForUnknownDeclaredCharset() {
        val xml = "<?xml version=\"1.0\" encoding=\"unknown-charset\"?><FictionBook>Текст</FictionBook>"
        assertEquals(xml, decodeFb2Bytes(xml.toByteArray(Charsets.UTF_8)))
    }
}
