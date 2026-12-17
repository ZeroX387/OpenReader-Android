package com.openreader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser

class DocxReaderTest {
    @Test
    fun parsesWordStylesBlocksAndTrackedDeletions() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                  <w:r><w:t>Заголовок</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr>
                  <w:r><w:t>Элемент списка</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:rPr><w:b/><w:i/><w:u w:val="single"/><w:strike/></w:rPr>
                    <w:t>Форматированный текст</w:t></w:r>
                </w:p>
                <w:del><w:r><w:delText>Удалённый текст</w:delText></w:r></w:del>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Ячейка 1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Ячейка 2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val document = parseDocxXml(xml, KXmlParser())

        assertTrue(document.text.contains("Заголовок"))
        assertTrue(document.text.contains("Элемент списка"))
        assertTrue(document.text.contains("Ячейка 1"))
        assertFalse(document.text.contains("Удалённый текст"))
        assertTrue(document.blocks.any { it.type == DocumentBlockType.HEADING })
        assertTrue(document.blocks.any { it.type == DocumentBlockType.LIST_ITEM })
        assertTrue(document.blocks.any { it.type == DocumentBlockType.TABLE })
        assertTrue(document.styles.any { it.bold })
        assertTrue(document.styles.any { it.italic })
        assertTrue(document.styles.any { it.underline })
        assertTrue(document.styles.any { it.strikeThrough })
    }
}
