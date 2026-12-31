package com.openreader.pdf

import android.content.Context
import com.openreader.digestId
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.*

internal fun pageLayer(doc: PDDocument, page: Int, join: Boolean = false): String {
    check(doc.currentAccessPermission.canExtractContent())
    return PDFTextStripper().apply {
        startPage = page + 1
        endPage = page + 1
        if (join) { lineSeparator = " "; paragraphEnd = "\n" }
    }.getText(doc).trim().also { require(it.length <= 200000) }
}

// One page-tree walk. Pages without content streams never reach processPage.
internal suspend fun scanTargets(doc: PDDocument, cached: (Int) -> Boolean): BooleanArray {
    check(doc.currentAccessPermission.canExtractContent())
    val job = currentCoroutineContext()
    val needed = BooleanArray(doc.numberOfPages) { i ->
        job.ensureActive()
        !cached(i)
    }
    if (needed.none { it }) return needed
    val output = java.io.StringWriter()
    val stripper = object : PDFTextStripper() {
        override fun processPage(page: com.tom_roush.pdfbox.pdmodel.PDPage) {
            job.ensureActive()
            val index = currentPageNo - 1
            if (!needed[index]) return
            output.buffer.setLength(0)
            super.processPage(page)
            needed[index] = output.buffer.isBlank()
        }
    }
    stripper.writeText(doc,output)
    return needed
}

internal class ScanBook private constructor(private val root: File) {
    companion object {
        suspend fun forFile(context: Context, file: File): ScanBook = withContext(Dispatchers.IO) {
            val id = file.inputStream().use { digestId(it) }
            ScanBook(File(context.noBackupFilesDir, "pages-v1/$id"))
        }
    }

    private fun slot(page: Int) = File(root,"$page.txt")
    fun clear() { if (root.exists()) check(root.deleteRecursively()) }

    private fun save(page: Int, text: String) {
        require(text.length <= 200000 && text.isNotBlank())
        check(root.isDirectory || root.mkdirs())
        val tmp = File.createTempFile("page-", ".part", root)
        try {
            tmp.writeText(text)
            Files.move(tmp.toPath(),slot(page).toPath(),StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    fun cached(doc: PDDocument, page: Int): String? {
        check(doc.currentAccessPermission.canExtractContent())
        return slot(page).takeIf { it.isFile && it.length() in 1..800000L }?.readText()
    }

    suspend fun single(context: Context, file: File, page: Int, russian: Boolean, download: Boolean): String =
        withContext(Dispatchers.IO) {
            val text = scanPage(context,file,page,russian,download)
            ensureActive()
            if (text.isNotBlank()) save(page,text)
            text
        }

    // A failed or cancelled page never consumes its checkpoint. Existing layers remain authoritative.
    suspend fun run(context: Context, file: File, russian: Boolean, download: Boolean,
                    progress: suspend (Int,Int) -> Unit) = withContext(Dispatchers.IO) {
        openTextPdf(context,file).use { doc ->
            check(doc.currentAccessPermission.canExtractContent())
            var failed = 0
            var prepared = false
            val targets = try {
                scanTargets(doc) { slot(it).let { f -> f.isFile && f.length() in 1..800000L } }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { null } // isolate a malformed page using the original extraction path
            withScanRenderer(file) { renderer ->
                for (i in 0 until doc.numberOfPages) {
                    ensureActive()
                    if (targets?.get(i) ?: (cached(doc,i) == null)) {
                        val blank = try { targets != null || pageLayer(doc,i).isBlank() }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { failed++; false }
                        if (blank) {
                            if (russian && !prepared) {
                                prepareRussianModel(context, download)
                                prepared = true
                            }
                            val value = try { recognizePermittedPage(context,renderer,i,russian,doc) }
                                catch (e: CancellationException) { throw e }
                                catch (_: Exception) { "" }
                            ensureActive()
                            if (value.isBlank() || value.length > 200000) failed++ else save(i,value)
                        }
                    }
                    progress(i+1,failed)
                }
            }
        }
    }
}
