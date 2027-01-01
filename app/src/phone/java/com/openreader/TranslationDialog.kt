package com.openreader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.*
import com.openreader.pdf.openTextPdf
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

internal suspend fun <T> withModel(context: android.content.Context, from: String, to: String, action: suspend (Translator) -> T): T =
    withContext(Dispatchers.IO) {
        GoogleSession.initialize(context)
        val client = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from)
            .setTargetLanguage(to).build())
        try {
            Tasks.await(client.downloadModelIfNeeded(), 5, TimeUnit.MINUTES)
            ensureActive()
            action(client)
        } finally { client.close() }
    }

internal fun Translator.convert(text: String): String =
    Tasks.await(translate(text), 60, TimeUnit.SECONDS)

@Composable
internal fun AttributedResult(status: String) {
    val image = remember {
        val bytes = java.util.Base64.getDecoder().decode(googleBadge)
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
    }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.background(Color.White).padding(6.dp)) {
            Image(image, "powered by Google Translate",
                Modifier.widthIn(max = 176.dp).fillMaxWidth().aspectRatio(11f).testTag("googleBadge"))
        }
        Text(status, Modifier.testTag("translationResult"))
    }
}

@Composable
internal fun TranslationDialog(english: Boolean, excerpt: String, book: String?, pdf: File?, chapters: List<ReaderChapter> = emptyList(), close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = uiResources()
    var from by remember { mutableStateOf(if (english) "ru" else "en") }
    var to by remember { mutableStateOf(if (english) "en" else "ru") }
    var field by remember { mutableStateOf(TextFieldValue(excerpt)) }
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf<File?>(null) }
    fun save(uri: android.net.Uri?, html: Boolean) {
        val file = ready
        if (uri != null && file != null) job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
                        if (html) exportChapterHtml(requireNotNull(book), chapters, file, out)
                        else file.inputStream().use { it.copyTo(out) }
                    }
                }
                status = strings.getString(R.string.rc_saved_copy)
            } catch (_: Exception) { status = strings.getString(R.string.rc_write_error) }
            finally { job = null }
        }
    }
    val export = rememberLauncherForActivityResult(CreateDocument("text/plain")) { save(it, false) }
    val htmlExport = rememberLauncherForActivityResult(CreateDocument("text/html")) { save(it, true) }
    val requestGoogle = rememberGoogleRequest()
    fun start(whole: Boolean) {
        val selection = field.selection
        val source = if (selection.collapsed) field.text else field.text.substring(selection.min, selection.max)
        ready = null
        status = strings.getString(R.string.rc_preparing)
        job = scope.launch {
            try {
                val result = withModel(context, from, to) { model ->
                    if (!whole) return@withModel model.convert(source) to null
                    suspend fun process(pages: Sequence<String>) =
                        translatedCopy(File(context.cacheDir, "translations"), "$from-$to", pages, { n ->
                            if (n == 1 || n % 10 == 0) scope.launch {
                                status = strings.getString(R.string.rc_blocks) + " $n"
                            }
                        }) { model.convert(it) }
                    val copy = if (pdf == null) process(sequenceOf(requireNotNull(book)))
                    else openTextPdf(context, pdf).use { doc ->
                        require(doc.currentAccessPermission.canExtractContent())
                        val stripper = PDFTextStripper()
                        process((1..doc.numberOfPages).asSequence().map { page ->
                            stripper.startPage = page
                            stripper.endPage = page
                            stripper.getText(doc)
                        })
                    }
                    strings.getString(R.string.rc_ready) to copy
                }
                ensureActive()
                ready = result.second
                status = result.first
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) {
                status = strings.getString(R.string.rc_translation_error)
            } finally { job = null }
        }
    }
    AlertDialog(onDismissRequest = { job?.cancel(); close() },
        title = { Text(strings.getString(R.string.rc_translation)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(strings.getString(R.string.rc_selection))
                OutlinedTextField(field, { field = it }, readOnly = true, maxLines = 5)
                @Composable fun language(label: String, code: String, set: (String) -> Unit) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        TextButton(enabled = job == null, onClick = { expanded = true }) { Text("$label $code ▾") }
                        DropdownMenu(expanded, { expanded = false }) {
                            listOf("ru", "en", "zh", "de", "es", "fr", "ja").forEach { item ->
                                DropdownMenuItem(text = { Text(java.util.Locale.forLanguageTag(item).getDisplayName(strings.configuration.locales[0])) },
                                    onClick = { set(item); status = ""; ready = null; expanded = false })
                            }
                        }
                    }
                }
                Row {
                    language(strings.getString(R.string.rc_from), from) { from = it }
                    language(strings.getString(R.string.rc_to), to) { to = it }
                }
                Text(strings.getString(R.string.rc_download))
                if (pdf != null) Text(strings.getString(R.string.rc_text_only))
                if (job == null) {
                    Button(enabled = from != to, onClick = { requestGoogle { start(false) } }) { Text(strings.getString(R.string.rc_excerpt)) }
                    Button(enabled = from != to, onClick = { requestGoogle { start(true) } }) {
                        Text(strings.getString(R.string.rc_whole))
                    }
                    if (book != null && ready != null && chapters.isNotEmpty()) {
                        TextButton(onClick = { htmlExport.launch("translation-$to.html") }) {
                            Text(strings.getString(R.string.rc_html))
                        }
                    }
                    ready?.let { TextButton(onClick = { export.launch("translation-$to.txt") }) {
                        Text(strings.getString(R.string.rc_copy))
                    } }
                } else LinearProgressIndicator()
                AttributedResult(status)
                var terms by remember { mutableStateOf(false) }
                TextButton(onClick = { terms = !terms }) { Text(strings.getString(R.string.rc_disclaimer)) }
                if (terms) {
                    Text(strings.getString(R.string.google_help))
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        val help = "https://cloud.google.com/translate"
                        Text(help, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable {
                                try {
                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse(help)))
                                } catch (_: android.content.ActivityNotFoundException) {
                                    // The address stays selectable even without a browser.
                                } catch (_: SecurityException) {
                                    // A managed device may disallow external links.
                                }
                            })
                    }
                    Text("THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE. GOOGLE DISCLAIMS ALL WARRANTIES RELATED TO THE TRANSLATIONS, EXPRESS OR IMPLIED, INCLUDING ANY WARRANTIES OF ACCURACY, RELIABILITY, AND ANY IMPLIED WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.")
                }
            }
        }, confirmButton = { TextButton(onClick = { job?.cancel(); close() }) {
            Text(if (job == null) strings.getString(R.string.ui_close) else strings.getString(R.string.ui_cancel))
        } })
}
