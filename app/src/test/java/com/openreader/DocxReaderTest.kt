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
        assertTrue(document.text.contains("Ячейка 1\\tЯчейка 2"))
        assertFalse(document.text.contains("Удалённый текст"))
        assertTrue(document.blocks.any { it.type == DocumentBlockType.HEADING })
        assertTrue(document.blocks.any { it.type == DocumentBlockType.LIST_ITEM })
        assertTrue(document.blocks.any { it.type == DocumentBlockType.TABLE })
        assertTrue(document.styles.any { it.bold })
        assertTrue(document.styles.any { it.italic })
        assertTrue(document.styles.any { it.underline })
        assertTrue(document.styles.any { it.strikeThrough })
    }
    @Test
    fun keepsEmbeddedImageRelationshipAsAResourceBlock() {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p><w:r><w:t>До рисунка</w:t></w:r>
                  <w:r><w:drawing><a:blip r:embed="rId5"/></w:drawing></w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val resource = DocumentResource("docx:rId5", "image/png", "/cache/image.png")

        val document = parseDocxXml(
            xml,
            KXmlParser(),
            mapOf("rId5" to resource)
        )

        assertTrue(document.blocks.any {
            it.type == DocumentBlockType.IMAGE && it.resourceId == "docx:rId5" &&
                it.range.end == it.range.start + 1
        })
        assertTrue(document.text.contains('\uFFFC'))
        assertTrue(document.resources.any { it.id == "docx:rId5" })
    }

}
