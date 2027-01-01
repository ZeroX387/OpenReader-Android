package com.openreader.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.openreader.*
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val PDF_SOURCE = "pdfSource:"
internal const val RETURN_PROSE = "returnProse"

internal suspend fun readPdfProse(context: Context, uri: Uri): ReadingDocument {
    if (uri.scheme == "file") return importProse(context, File(requireNotNull(uri.path)),uri)
    val copy = File.createTempFile("prose-", ".pdf",context.cacheDir)
    try {
        context.contentResolver.openInputStream(uri)!!.use { input ->
            copy.outputStream().use { out ->
                val buf = ByteArray(65536)
                var size = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    size += n
                    require(size <= 512L shl 20)
                    out.write(buf,0,n)
                }
            }
        }
        return importProse(context,copy,uri)
    } finally { copy.delete() }
}

private suspend fun importProse(context: Context, file: File, uri: Uri): ReadingDocument {
    val job = currentCoroutineContext()
    val text = StringBuilder()
    val blocks = mutableListOf<DocumentBlock>()
    val images = mutableListOf<DocumentResource>()
    lateinit var dir: File
    // PDFBox owns and soft-caches XObject bitmaps, including those shared across sheets.
    // Only recycle our own PdfRenderer rasters, never a borrowed bitmap.
    val saved = java.util.IdentityHashMap<PDImageXObject,File>()
    fun picture(n: Int, bitmap: Bitmap?, shared: PDImageXObject? = null) {
        val target = saved[shared] ?: run {
            dir.mkdirs()
            val png = File(dir,"$n.png")
            png.outputStream().use { check(requireNotNull(bitmap).compress(Bitmap.CompressFormat.PNG,100,it)) }
            if (shared != null) saved[shared] = png
            png
        }
        val id = "inset$n"
        images += DocumentResource(id,"image/png",target.absolutePath)
        blocks += DocumentBlock(DocumentBlockType.IMAGE, TextRange(text.length,text.length+1),resourceId=id)
        text.append('\uFFFC').append('\n')
    }
    return openTextPdf(context,file).use { doc ->
        require(doc.currentAccessPermission.canExtractContent() && doc.numberOfPages in 1..2000)
        val cacheKey = if (!doc.isEncrypted && file.length() in 1L..16_777_216L)
            "pdf-prose:" + uri + ":" + file.inputStream().use(::digestId) else null
        job.ensureActive()
        ReaderSessionCache.get(cacheKey)?.let { cached ->
            if (cached.resources.all { File(it.cacheKey).let { path -> path.isFile && path.length() > 0 } }) {
                return@use cached
            }
        }
        // A changed file at the same URI must not overwrite the last cached book’s inserts.
        dir = File(context.cacheDir,"pdf-insets/" + digestId((cacheKey ?: uri.toString()).byteInputStream()))

        // Validate before rasterising. No PdfRenderer needed for plain digital books.
        val sheets = mutableListOf<Triple<Int,String,PDImageXObject?>>()
        ProseStripper({ job.ensureActive() }) { n, raw, image ->
            sheets += Triple(n, raw, image)
        }.extract(doc)
        val spaces = Regex("[ \t]+")
        fun assemble(renderer: PdfRenderer?) {
            for ((n, raw, image) in sheets) {
                job.ensureActive()
                val reuse = image != null && saved.containsKey(image)
                val inset = if (reuse) null else try { image?.image } catch (e: java.io.IOException) { null }
                val fixed = raw.isEmpty() || (image != null && !reuse && inset == null)
                val prose = raw.replace('\u00a0',' ').replace(spaces," ").trim()
                val continuation = !fixed && image == null && prose.firstOrNull()?.isLowerCase() == true &&
                    text.lastOrNull()?.let { it.isLetter() || it == ',' } == true
                if (text.isNotEmpty()) text.append(if (continuation) ' ' else '\n')
                val start = text.length
                if (fixed) {
                    requireNotNull(renderer).openPage(n).use { page ->
                        val scale = 1500f / maxOf(page.width,page.height)
                        val bitmap = Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),
                            (page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                        try {
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            picture(n,bitmap)
                        } finally { bitmap.recycle() }
                    }
                } else {
                    if (image != null) picture(n,inset,image)
                    text.append(prose)
                }
                blocks += DocumentBlock(DocumentBlockType.PARAGRAPH,TextRange(start,start+1),marker=PDF_SOURCE+n)
            }
        }
        if (sheets.any { it.second.isEmpty() || it.third != null }) {
            withScanRenderer(file) { assemble(it) }
        } else assemble(null)
        sheets.clear()
        val key = uri.toString().hashCode()
        context.getSharedPreferences("pdf_progress",0).edit().putInt("pages_$key",doc.numberOfPages).apply()
        val prose = text.toString()
        ReadingDocument(prose, sourceFormat="pdf", resources=images,
            blocks=(paragraphBlocks(prose)+blocks).sortedBy { it.range.start }
        ).also { ReaderSessionCache.put(cacheKey,it) }
    }
}
