package com.openreader

import org.junit.Assert.assertTrue
import org.junit.Test

class EpubReaderTest {
    @Test
    fun parsesXhtmlStructureStylesLinksAndImageResources() {
        val xhtml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml"
                  xmlns:xlink="http://www.w3.org/1999/xlink">
              <body>
                <h1>Глава</h1>
                <p>Текст <strong>жирный</strong> <em>курсив</em>
                   <u>подчёркнутый</u> <s>зачёркнутый</s>
                   <a href="notes.xhtml#note">ссылка</a></p>
                <ul><li>Элемент списка</li></ul>
                <ol><li>Первый пункт</li><li>Второй пункт</li></ol>
                <blockquote><p>Цитата</p></blockquote>
                <table><tr><td>Ячейка 1</td><td>Ячейка 2</td></tr></table>
                <p><img src="../Images/pic.png" alt="Иллюстрация"/></p>
              </body>
            </html>
        """.trimIndent()

        val chapter = parseEpubXhtml(
            xhtml,
            "OEBPS/Text/chapter.xhtml",
            mapOf("OEBPS/Images/pic.png" to "image/png")
        )

        assertTrue(chapter.text.contains("Глава"))
        assertTrue(chapter.blocks.any { it.type == DocumentBlockType.HEADING })
        assertTrue(chapter.blocks.any { it.type == DocumentBlockType.LIST_ITEM })
        assertTrue(chapter.blocks.any { it.type == DocumentBlockType.BLOCK_QUOTE })
        assertTrue(chapter.blocks.any { it.type == DocumentBlockType.TABLE })
        assertTrue(chapter.blocks.any { it.type == DocumentBlockType.IMAGE && it.range.end == it.range.start + 1 })
        assertTrue(chapter.text.contains('\uFFFC'))
        assertTrue(chapter.text.contains("Ячейка 1\tЯчейка 2"))
        assertTrue(chapter.blocks.any { it.type == DocumentBlockType.LIST_ITEM && it.marker == "1." })
        assertTrue(chapter.blocks.any { it.type == DocumentBlockType.LIST_ITEM && it.marker == "2." })
        assertTrue(chapter.styles.any { it.bold })
        assertTrue(chapter.styles.any { it.italic })
        assertTrue(chapter.styles.any { it.underline })
        assertTrue(chapter.styles.any { it.strikeThrough })
        assertTrue(chapter.styles.any { it.link == "notes.xhtml#note" })
        assertTrue(chapter.resources.any {
            it.id == "epub:OEBPS/Images/pic.png" && it.mediaType == "image/png"
        })
    }

    @Test
    fun epubTextSignatureIsStableAndChangesWithText() {
        val original = "Первая глава\\nВторая глава"
        assertTrue(epubTextSignature(original) == epubTextSignature(original))
        assertTrue(epubTextSignature(original) != epubTextSignature("Вторая глава"))
    }

    @Test
    fun parsesXhtmlAfterUtf16XmlDeclarationHasBeenDecoded() {
        val xhtml = """<?xml version="1.0" encoding="UTF-16"?><html xmlns="http://www.w3.org/1999/xhtml"><body><p>Кириллица</p></body></html>"""
        val chapter = parseEpubXhtml(xhtml)
        assertTrue(chapter.text.contains("Кириллица"))
    }
}
