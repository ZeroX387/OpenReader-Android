package com.openreader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.*
import com.openreader.pdf.openTextPdf
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

internal suspend fun <T> withModel(from: String, to: String, action: suspend (Translator) -> T): T =
    withContext(Dispatchers.IO) {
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
internal fun TranslationDialog(english: Boolean, excerpt: String, book: String?, pdf: File?, chapters: List<ReaderChapter> = emptyList(), close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun t(ru: String, en: String) = if (english) en else ru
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
                status = t("Копия сохранена", "Copy saved")
            } catch (_: Exception) { status = t("Ошибка записи", "Could not save") }
            finally { job = null }
        }
    }
    val export = rememberLauncherForActivityResult(CreateDocument("text/plain")) { save(it, false) }
    val htmlExport = rememberLauncherForActivityResult(CreateDocument("text/html")) { save(it, true) }
    fun start(whole: Boolean) {
        val selection = field.selection
        val source = if (selection.collapsed) field.text else field.text.substring(selection.min, selection.max)
        ready = null
        status = t("Подготовка модели…", "Preparing model…")
        job = scope.launch {
            try {
                val result = withModel(from, to) { model ->
                    if (!whole) return@withModel model.convert(source) to null
                    suspend fun process(pages: Sequence<String>) =
                        translatedCopy(File(context.cacheDir, "translations"), "$from-$to", pages, { n ->
                            if (n == 1 || n % 10 == 0) scope.launch {
                                status = t("Переведено блоков", "Blocks translated") + " $n"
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
                    t("Копия готова", "Copy ready") to copy
                }
                ensureActive()
                ready = result.second
                status = result.first
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) {
                status = t("Не удалось перевести. Проверьте модель, сеть и доступ к тексту.",
                    "Translation failed. Check model, network and text access.")
            } finally { job = null }
        }
    }
    AlertDialog(onDismissRequest = { job?.cancel(); close() },
        title = { Text(t("Перевод", "Translation")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(t("Выделите часть текста или переведите весь показанный отрывок.",
                    "Select text or translate the entire excerpt shown."))
                OutlinedTextField(field, { field = it }, readOnly = true, maxLines = 5)
                @Composable fun language(label: String, code: String, set: (String) -> Unit) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        TextButton(enabled = job == null, onClick = { expanded = true }) { Text("$label $code ▾") }
                        DropdownMenu(expanded, { expanded = false }) {
                            listOf("ru", "en", "zh", "de", "es", "fr", "ja").forEach { item ->
                                DropdownMenuItem(text = { Text(java.util.Locale.forLanguageTag(item).displayName) },
                                    onClick = { set(item); status = ""; ready = null; expanded = false })
                            }
                        }
                    }
                }
                Row {
                    language(t("С", "From"), from) { from = it }
                    language(t("На", "To"), to) { to = it }
                }
                Text(t("При запуске Google ML Kit скачает нужные модели (около 30 МБ каждая). Текст обрабатывается на устройстве. Возможна отправка технических данных Google.",
                    "Starting downloads missing Google ML Kit models (about 30 MB each). Text stays on device. Google may receive technical diagnostics."))
                if (pdf != null) Text(t("Только текст PDF без сканов и вёрстки.", "PDF text only, no scans or layout."))
                if (job == null) {
                    Button(enabled = from != to, onClick = { start(false) }) { Text(t("Перевести отрывок", "Translate excerpt")) }
                    Button(enabled = from != to, onClick = { start(true) }) {
                        Text(t("Весь текст в TXT / продолжить", "Entire text to TXT / resume"))
                    }
                    if (book != null && ready != null && chapters.isNotEmpty()) {
                        TextButton(onClick = { htmlExport.launch("translation-$to.html") }) {
                            Text(t("Сохранить HTML с главами", "Save HTML with chapters"))
                        }
                    }
                    ready?.let { TextButton(onClick = { export.launch("translation-$to.txt") }) {
                        Text(t("Сохранить копию", "Save copy"))
                    } }
                } else LinearProgressIndicator()
                Text(status)
                Text("Translated by Google", style = MaterialTheme.typography.labelSmall)
                var terms by remember { mutableStateOf(false) }
                TextButton(onClick = { terms = !terms }) { Text(t("О машинном переводе", "Translation disclaimer")) }
                if (terms) Text("THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE. GOOGLE DISCLAIMS ALL WARRANTIES RELATED TO THE TRANSLATIONS, EXPRESS OR IMPLIED, INCLUDING ANY WARRANTIES OF ACCURACY, RELIABILITY, AND ANY IMPLIED WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.")
            }
        }, confirmButton = { TextButton(onClick = { job?.cancel(); close() }) {
            Text(if (job == null) t("Закрыть", "Close") else t("Отмена", "Cancel"))
        } })
}
