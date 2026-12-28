package com.openreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser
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
    fun detectsUtf16WithoutBomFromXmlSignature() {
        val xml = """<?xml version="1.0" encoding="UTF-16"?><FictionBook>Текст</FictionBook>"""
        assertEquals(xml, decodeFb2Bytes(xml.toByteArray(Charsets.UTF_16LE)))
        assertEquals(xml, decodeFb2Bytes(xml.toByteArray(Charsets.UTF_16BE)))
    }

    @Test
    fun fallsBackToUtf8ForUnknownDeclaredCharset() {
        val xml = "<?xml version=\"1.0\" encoding=\"unknown-charset\"?><FictionBook>Текст</FictionBook>"
        assertEquals(xml, decodeFb2Bytes(xml.toByteArray(Charsets.UTF_8)))
    }
    @Test
    fun parsesFb2StructureAndInlineFormatting() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"
                xmlns:xlink="http://www.w3.org/1999/xlink">
              <description>
                <title-info>
                  <book-title>Тестовая книга</book-title>
                  <author><first-name>Иван</first-name><last-name>Автор</last-name></author>
                  <annotation><p>Краткая аннотация</p></annotation>
                </title-info>
              </description>
              <body>
                <section>
                  <title><p>Глава первая</p></title>
                  <p>Обычный <emphasis>курсив</emphasis> <strong>жирный</strong>
                     <strikethrough>зачёркнутый</strikethrough>
                     <a xlink:href="#note">ссылка</a></p>
                  <list><p>Элемент списка</p></list>
                  <epigraph><p>Цитата</p></epigraph>
                  <p>Изображение <image xlink:href="#cover"/></p>
                  <table><tr><td>Ячейка А</td><td>Ячейка Б</td></tr></table>
                </section>
              </body>
            </FictionBook>
        """.trimIndent()

        val document = parseFb2Xml(xml, KXmlParser())

        assertEquals("Тестовая книга", document.title)
        assertEquals("Иван Автор", document.authors)
        assertEquals("Краткая аннотация", document.annotation)
        assertTrue(document.blocks.any { it.type == DocumentBlockType.HEADING })
        assertTrue(analyzeBook(document.text, document.blocks).chapters.isNotEmpty())
        assertTrue(document.blocks.any { it.type == DocumentBlockType.LIST_ITEM })
        assertTrue(document.blocks.any { it.type == DocumentBlockType.BLOCK_QUOTE })
        assertTrue(document.blocks.any { it.type == DocumentBlockType.IMAGE && it.range.end == it.range.start + 1 })
        assertTrue(document.body.contains('\uFFFC'))
        assertTrue(document.body.contains("Ячейка А\tЯчейка Б"))
        assertTrue(document.blocks.any { it.type == DocumentBlockType.TABLE })
        assertTrue(document.styles.any { it.italic })
        assertTrue(document.styles.any { it.bold })
        assertTrue(document.styles.any { it.strikeThrough })
        assertTrue(document.styles.any { it.link == "#note" })
        assertTrue(document.resources.any { it.id == "fb2:cover" })
    }

    @Test
    fun decodesReferencedBinaryImageAndUsesStoredResourceKey() {
        val xml = """
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"
                         xmlns:xlink="http://www.w3.org/1999/xlink">
              <body><section><p>Перед рисунком <image xlink:href="#cover"/></p></section></body>
              <binary id="cover" content-type="image/png">YWJj</binary>
            </FictionBook>
        """.trimIndent()
        var receivedId = ""
        var receivedMime = ""
        var receivedBytes = byteArrayOf()

        val document = parseFb2Xml(
            xml,
            KXmlParser(),
            resourceWriter = { id, mime, bytes ->
                receivedId = id
                receivedMime = mime
                receivedBytes = bytes
                "/cache/cover.png"
            }
        )

        assertEquals("cover", receivedId)
        assertEquals("image/png", receivedMime)
        assertEquals("abc", receivedBytes.toString(Charsets.UTF_8))
        assertTrue(document.resources.any {
            it.id == "fb2:cover" && it.cacheKey == "/cache/cover.png"
        })
    }

}
