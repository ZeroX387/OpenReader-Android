package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

class XmlEncodingTest {
    @Test
    fun decodesUtf8WithBom() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            """<?xml version="1.0" encoding="UTF-8"?><root>Текст</root>""".toByteArray(Charsets.UTF_8)
        assertEquals("""<?xml version="1.0" encoding="UTF-8"?><root>Текст</root>""", decodeXmlBytes(bytes))
    }

    @Test
    fun decodesUtf16LeWithBom() {
        val xml = """<?xml version="1.0" encoding="UTF-16"?><root>Текст</root>"""
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + xml.toByteArray(Charset.forName("UTF-16LE"))
        assertEquals(xml, decodeXmlBytes(bytes))
    }

    @Test
    fun detectsUtf16BeWithoutBom() {
        val xml = """<?xml version="1.0" encoding="UTF-16"?><root>Текст</root>"""
        assertEquals(xml, decodeXmlBytes(xml.toByteArray(Charset.forName("UTF-16BE"))))
    }

    @Test
    fun honorsDeclaredWindows1251Encoding() {
        val xml = """<?xml version="1.0" encoding="windows-1251"?><root>Текст</root>"""
        assertEquals(xml, decodeXmlBytes(xml.toByteArray(Charset.forName("windows-1251"))))
    }
}
