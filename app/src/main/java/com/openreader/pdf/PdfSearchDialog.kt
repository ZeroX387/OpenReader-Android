package com.openreader.pdf

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.openreader.searchReaderText
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDPage
import java.io.StringWriter
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class PdfSearchHit(val page: Int, val excerpt: String)
internal data class PdfSearchState(
    val query: String = "",
    val hits: List<PdfSearchHit> = emptyList(),
    val searching: Boolean = false,
    val hasText: Boolean = false,
    val failed: Boolean = false
)

/** Search is explicit and page-by-page. Opening a PDF still uses the fixed-page renderer. */
internal suspend fun searchPdf(context: Context, file: File, query: String): PdfSearchState =
    withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context.applicationContext)
        val hits = mutableListOf<PdfSearchHit>()
        var hasText = false
        openTextPdf(context, file).use { document ->
            require(document.currentAccessPermission.canExtractContent())
            val job = currentCoroutineContext()
            val buffer = StringWriter()
            val whitespace = Regex("\\s+")
            val stripper = object : PDFTextStripper() {
                override fun processPage(page: PDPage) {
                    job.ensureActive()
                    if (hits.size >= 200) return
                    buffer.buffer.setLength(0)
                    super.processPage(page)
                    val text = buffer.toString().replace(whitespace, " ").trim()
                    if (text.isNotEmpty()) hasText = true
                    searchReaderText(text, query, 200 - hits.size).forEach {
                        hits += PdfSearchHit(currentPageNo - 1, it.excerpt)
                    }
                }
            }
            stripper.writeText(document, buffer)
        }
        PdfSearchState(query = query, hits = hits, hasText = hasText)
    }

@Composable
internal fun PdfSearchDialog(
    context: Context,
    file: File,
    english: Boolean,
    onDismiss: () -> Unit,
    onPage: (Int) -> Unit
) {
    fun label(ru: String, en: String) = if (english) en else ru
    var query by rememberSaveable { mutableStateOf("") }
    val state by produceState(PdfSearchState(), file, query) {
        value = PdfSearchState(query = query, searching = query.isNotBlank())
        if (query.isNotBlank()) {
            delay(400)
            value = try {
                searchPdf(context, file, query.trim().replace(Regex("\\s+"), " "))
                    .copy(query = query)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PdfSearchState(query = query, failed = true)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(com.openreader.uiString(com.openreader.R.string.act_find)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text(com.openreader.uiString(com.openreader.R.string.act_query)) },
                    modifier = Modifier.fillMaxWidth()
                )
                when {
                    query.isBlank() -> Text(com.openreader.uiString(com.openreader.R.string.act_layer))
                    state.query != query || state.searching -> CircularProgressIndicator()
                    state.failed -> Text(com.openreader.uiString(com.openreader.R.string.act_error))
                    !state.hasText -> Text(com.openreader.uiString(com.openreader.R.string.act_scan))
                    state.hits.isEmpty() -> Text(com.openreader.uiString(com.openreader.R.string.act_none))
                    else -> {
                        Text(if (state.hits.size == 200) com.openreader.uiString(com.openreader.R.string.act_first)
                            else com.openreader.uiString(com.openreader.R.string.act_matches) + " " + state.hits.size)
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                            items(state.hits) { hit ->
                                Text(
                                    "${hit.page + 1}. ${hit.excerpt}",
                                    Modifier.fillMaxWidth().clickable { onPage(hit.page) }.padding(vertical = 10.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(com.openreader.uiString(com.openreader.R.string.ui_close)) } }
    )
}
