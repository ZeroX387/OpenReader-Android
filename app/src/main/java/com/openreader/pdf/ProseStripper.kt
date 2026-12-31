package com.openreader.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.StringWriter

/** Fail closed to the original reader on uncertain structure. No OCR or network here. */
internal class ProseStripper(
    private val checkpoint: () -> Unit,
    private val append: (Int,String,PDImageXObject?) -> Unit
) : PDFTextStripper() {
    private val output = StringWriter()
    private var characters = 0
    private var pages = 0
    private var gaps = 0
    private var width = 0f
    private val rows = HashMap<Int,MutableList<TextPosition>>()
    private var glyphs = 0
    private var pictures = 0
    private var complex = 0

    fun extract(doc: PDDocument) {
        require(doc.currentAccessPermission.canExtractContent() && doc.numberOfPages in 1..2000)
        sortByPosition = true
        lineSeparator = " "
        paragraphEnd = "\n"
        writeText(doc,output)
        require(characters >= 280 && pages * 2 >= doc.numberOfPages && complex * 30 <= doc.numberOfPages)
    }

    override fun processTextPosition(text: TextPosition) {
        require(++glyphs <= 40000)
        if (text.unicode.isNotBlank()) rows.getOrPut(text.yDirAdj.toInt()) { mutableListOf() }.add(text)
        super.processTextPosition(text)
    }

    override fun processPage(page: PDPage) {
        checkpoint()
        require(page.rotation == 0)
        val n = currentPageNo - 1
        rows.clear()
        width = page.cropBox.width
        gaps = 0
        glyphs = 0
        output.buffer.setLength(0)
        super.processPage(page)
        val value = output.toString().trim()
        val resources = page.resources
        val objects = resources?.xObjectNames?.map { resources.getXObject(it) }.orEmpty()
        if (value.isBlank()) {
            // Permit a cover and otherwise empty separators. Never drop a scanned body page.
            require((n == 0 && objects.singleOrNull() is PDImageXObject) ||
                (objects.isEmpty() && glyphs == 0 && page.contentStreams.asSequence().all { it.stream.length < 2048 }))
            return
        }
        for (row in rows.values) {
            row.sortBy { it.xDirAdj }
            for (i in 1 until row.size) {
                val last = row[i-1]
                if (row[i].xDirAdj - last.xDirAdj - last.widthDirAdj > width * .09f) gaps++
            }
        }
        if (gaps >= 2) {
            require(++complex <= 12)
            append(n,"",null)
            return
        }
        require( '\uFFFD' !in value && value.count { it.isISOControl() && it != '\n' && it != '\r' } <= value.length / 300)
        require(objects.size <= 1)
        val image = objects.firstOrNull()?.let {
            require(it is PDImageXObject && it.width in 1..384 && it.height in 1..384 && ++pictures <= 40)
            it
        }
        characters += value.length
        require(characters <= 2500000)
        if (value.count { it.isLetter() } >= 100 && value.count { it.isWhitespace() } >= 12) pages++
        append(n,value,image)
    }
}
