package com.openreader.pdf

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlinx.coroutines.*

internal fun openTextPdf(context: Context, file: File): PDDocument {
    PDFBoxResourceLoader.init(context.applicationContext)
    return PDDocument.load(file, MemoryUsageSetting.setupMixed(8L shl 20, 512L shl 20).setTempDir(context.cacheDir))
}

internal data class PdfSection(val page: Int, val title: String, val depth: Int)

internal suspend fun pdfSections(doc: PDDocument): List<PdfSection> {
    val result = mutableListOf<PdfSection>()
    val visited = mutableSetOf<Any>()
    suspend fun visit(first: PDOutlineItem?, depth: Int) {
        if (depth > 12) return
        var item = first
        while (item != null && visited.size < 2000) {
            currentCoroutineContext().ensureActive()
            val entry = item
            if (!visited.add(entry.cosObject)) break
            val page = runCatching { entry.findDestinationPage(doc)?.let { doc.pages.indexOf(it) } }.getOrNull()
            if (page != null && page in 0 until doc.numberOfPages) {
                result += PdfSection(page, entry.title.orEmpty().take(200), depth)
            }
            visit(entry.firstChild, depth + 1)
            item = entry.nextSibling
        }
    }
    visit(doc.documentCatalog.documentOutline?.firstChild, 0)
    return result
}

@Composable
internal fun PdfContents(context: Context, file: File, page: Int, count: Int, english: Boolean,
                         close: () -> Unit, go: (Int) -> Unit, read: (String) -> Unit) {
    fun label(ru: String, en: String) = if (english) en else ru
    var text by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var scan by remember { mutableStateOf<Job?>(null) }
    var installed by remember { mutableStateOf(russianModel(context).isFile) }
    var attempted by remember { mutableStateOf(false) }
    var ocr by remember { mutableStateOf<String?>(null) }
    var translating by remember { mutableStateOf(false) }
    if (com.openreader.BuildConfig.HAS_TRANSLATION && translating) {
        com.openreader.TranslationDialog(english, (ocr ?: text).orEmpty().take(1800), ocr, file.takeIf { ocr == null }) { translating = false }
        return
    }
    var reading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var sections by remember { mutableStateOf<List<PdfSection>?>(null) }
    LaunchedEffect(file, reading) {
        error = false
        try {
            if (reading) text = withContext(Dispatchers.IO) {
                openTextPdf(context, file).use { doc ->
                    require(doc.currentAccessPermission.canExtractContent())
                    PDFTextStripper().apply { startPage = page + 1; endPage = page + 1 }.getText(doc).trim()
                }
            } else if (sections == null) sections = withContext(Dispatchers.IO) {
                openTextPdf(context, file).use { pdfSections(it) }
            }
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) { error = true }
    }
    AlertDialog(onDismissRequest = close,
        title = { Text(com.openreader.uiString(com.openreader.R.string.act_page) + " ${page + 1} / $count") },
        text = {
            Column {
                TextButton(enabled = scan == null, onClick = { reading = !reading }) {
                    Text(if (reading) com.openreader.uiString(com.openreader.R.string.nav_contents) else com.openreader.uiString(com.openreader.R.string.act_select))
                }
                if (error) Text(com.openreader.uiString(com.openreader.R.string.act_protected))
                if (reading) {
                    if (!error) text?.let { original ->
                        val value = ocr ?: original
                        if (value.isBlank()) {
                            if (scan != null) {
                                LinearProgressIndicator()
                                TextButton(onClick = { scan?.cancel(); scan = null }) {
                                    Text(com.openreader.uiString(com.openreader.R.string.ui_cancel))
                                }
                            } else {
                                if (attempted) Text(com.openreader.uiString(com.openreader.R.string.scan_failed))
                                val requestGoogle = com.openreader.rememberGoogleRequest()
                                fun start(russian: Boolean) {
                                    attempted = false
                                    scan = scope.launch {
                                        try {
                                            ocr = ScanBook.forFile(context,file).single(context, file, page, russian, russian && !installed).takeIf { it.isNotBlank() }
                                        } catch (e: CancellationException) { throw e }
                                          catch (_: Exception) { ocr = null }
                                        installed = russianModel(context).isFile
                                        attempted = true
                                        scan = null
                                    }
                                }
                                TextButton(onClick = { requestGoogle { start(false) } }) { Text(com.openreader.uiString(if (com.openreader.BuildConfig.STORE) com.openreader.R.string.store_english else com.openreader.R.string.scan_latin)) }
                                TextButton(onClick = { start(true) }) {
                                    Text(com.openreader.uiString(if (installed) com.openreader.R.string.ocr_ru else com.openreader.R.string.ocr_install))
                                }
                            }
                        } else {
                            val speech = com.openreader.rememberNarrator(value, page.toString()) { _, _ -> }
                            var menu by remember { mutableStateOf(false) }
                            if (menu) com.openreader.SpeechMenu(speech, 0) { menu = false }
                            TextButton(onClick = { read(value) }) { Text(com.openreader.uiString(com.openreader.R.string.pdf_flow)) }
                            TextButton(onClick = { menu = true }) { Text(com.openreader.uiString(com.openreader.R.string.listen)) }
                            if (ocr != null) Text(com.openreader.uiString(com.openreader.R.string.scan_result))
                            if (com.openreader.BuildConfig.HAS_TRANSLATION) TextButton(onClick = { translating = true }) {
                                Text(com.openreader.uiString(com.openreader.R.string.nav_translate))
                            }
                            SelectionContainer { Text(value, Modifier.verticalScroll(rememberScrollState())) }
                        }
                    } ?: LinearProgressIndicator()
                } else {
                    val rows = sections.orEmpty()
                    if (sections == null && !error) LinearProgressIndicator()
                    if (sections != null && rows.isEmpty()) Text(com.openreader.uiString(com.openreader.R.string.act_no_outline))
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(rows) { item ->
                            Text("${item.page + 1}  ${item.title}", Modifier.fillMaxWidth().clickable { go(item.page) }
                                .padding(start = (item.depth * 8).dp, top = 10.dp, bottom = 10.dp))
                        }
                        items(count) { index ->
                            Text((if (index == page) "● " else "") + com.openreader.uiString(com.openreader.R.string.act_page) + " ${index + 1}",
                                Modifier.fillMaxWidth().clickable { go(index) }.padding(vertical = 10.dp))
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = close) { Text(com.openreader.uiString(com.openreader.R.string.ui_close)) } })
}
