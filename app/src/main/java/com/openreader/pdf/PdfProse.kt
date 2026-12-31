package com.openreader.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.openreader.*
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
    val dir = File(context.cacheDir,"pdf-insets/" + digestId(uri.toString().byteInputStream()))
    fun picture(n: Int, bitmap: Bitmap) {
        try {
            dir.mkdirs()
            val target = File(dir,"$n.png")
            target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
            val id = "inset$n"
            images += DocumentResource(id,"image/png",target.absolutePath)
            blocks += DocumentBlock(DocumentBlockType.IMAGE, TextRange(text.length,text.length+1),resourceId=id)
            text.append('\uFFFC').append('\n')
        } finally { bitmap.recycle() }
    }
    return openTextPdf(context,file).use { doc ->
        require(doc.currentAccessPermission.canExtractContent() && doc.numberOfPages in 1..2000)
        val cacheKey = if (!doc.isEncrypted && file.length() in 1L..16_777_216L)
            "pdf-prose:" + uri + ":" + file.inputStream().use(::digestId) else null
        job.ensureActive()
        ReaderSessionCache.get(cacheKey)?.let { return@use it }

        withScanRenderer(file) { renderer ->
            ProseStripper({ job.ensureActive() }) { n, raw, image ->
                val prose = raw.replace('\u00a0',' ').replace(Regex("[ \\t]+")," ").trim()
                val continuation = image == null && prose.firstOrNull()?.isLowerCase() == true &&
                    text.lastOrNull()?.let { it.isLetter() || it == ',' } == true
                if (text.isNotEmpty()) text.append(if (continuation) ' ' else '\n')
                val start = text.length
                if (raw.isEmpty()) {
                    renderer.openPage(n).use { page ->
                        val scale = 1500f / maxOf(page.width,page.height)
                        val bitmap = Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),
                            (page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        picture(n,bitmap)
                    }
                } else {
                    if (image != null) picture(n,requireNotNull(image.image))
                    text.append(prose)
                }
                blocks += DocumentBlock(DocumentBlockType.PARAGRAPH,TextRange(start,start+1),marker=PDF_SOURCE+n)
            }.extract(doc)
        }
        val key = uri.toString().hashCode()
        context.getSharedPreferences("pdf_progress",0).edit().putInt("pages_$key",doc.numberOfPages).apply()
        val prose = text.toString()
        ReadingDocument(prose, sourceFormat="pdf", resources=images,
            blocks=(paragraphBlocks(prose)+blocks).sortedBy { it.range.start }
        ).also { ReaderSessionCache.put(cacheKey,it) }
    }
}
