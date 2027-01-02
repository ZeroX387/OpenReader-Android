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
    private var pageCount = 0

    fun extract(doc: PDDocument) {
        require(doc.currentAccessPermission.canExtractContent() && doc.numberOfPages in 1..2000)
        pageCount = doc.numberOfPages
        sortByPosition = true
        lineSeparator = " "
        paragraphEnd = "\n"
        writeText(doc,output)
        require(characters >= 280 && pages * 2 >= doc.numberOfPages)
    }

    override fun processTextPosition(text: TextPosition) {
        require(++glyphs <= 40000)
        if (text.unicode.isNotBlank()) rows.getOrPut(text.yDirAdj.toInt()) { mutableListOf() }.add(text)
        super.processTextPosition(text)
    }

    override fun processPage(page: PDPage) {
        checkpoint()
        val n = currentPageNo - 1
        fun original() {
            // Bound raster work. Reject scan-heavy documents before rendering any bitmaps.
            require(++complex <= minOf(40, pageCount / 2))
            append(n,"",null)
        }
        if (page.rotation != 0) return original()
        rows.clear()
        width = page.cropBox.width
        gaps = 0
        glyphs = 0
        output.buffer.setLength(0)
        super.processPage(page)
        // Some ToUnicode maps use U+0009 for word spacing. Normalize before the corruption guard.
        val value = pdfLayerText(output.toString())
        val resources = page.resources
        val names = resources?.xObjectNames?.take(2).orEmpty()
        if (names.size > 1) return original()
        val obj = names.firstOrNull()?.let { resources?.getXObject(it) }
        if (value.isBlank()) {
            // Keep the historical cover/blank offsets for existing bookmarks.
            if (n == 0 && obj is PDImageXObject) return
            if (names.isEmpty() && glyphs == 0 && page.contentStreams.asSequence().all { it.stream.length < 2048 }) return
            return original()
        }
        for (row in rows.values) {
            row.sortBy { it.xDirAdj }
            for (i in 1 until row.size) {
                val last = row[i-1]
                if (row[i].xDirAdj - last.xDirAdj - last.widthDirAdj > width * .09f) gaps++
            }
        }
        if (gaps >= 2 || '\uFFFD' in value ||
            value.count { it.isISOControl() && it != '\n' && it != '\r' } > value.length / 300
        ) return original()
        val image = obj as? PDImageXObject
        if (names.isNotEmpty() && (image == null || image.width !in 1..384 ||
                image.height !in 1..384 || ++pictures > 40)) return original()
        characters += value.length
        require(characters <= 2500000)
        if (value.count { it.isLetter() } >= 100 && value.count { it.isWhitespace() } >= 12) pages++
        append(n,value,image)
    }
}

internal fun pdfLayerText(raw: String) = raw.replace('\t', ' ').trim()

internal fun pdfSeparator(previous: Char?, next: Char?) =
    if (next?.isLowerCase() == true && previous != null && (previous.isLetter() || previous == ',')) ' ' else '\n'

private val pdfSpaces = Regex("[ \\t]+")
internal fun String.pdfParagraph() = replace('\u00a0',' ').replace(pdfSpaces," ").trim()

/** Read-only preview. Never publish an incomplete layout chunk or skip an illustration. */
internal class PdfOpening(private val publish: (String) -> Unit) {
    private val buffer = StringBuilder()
    private var done = false
    fun accept(raw: String, illustrated: Boolean) {
        if (done) return
        if (illustrated || raw.isEmpty()) { done = true; return }
        val prose = raw.pdfParagraph()
        if (buffer.isNotEmpty()) buffer.append(pdfSeparator(buffer.last(),prose.firstOrNull()))
        buffer.append(prose)
        if (buffer.length > 12000) {
            done = true
            publish(buffer.toString())
        }
    }
}
