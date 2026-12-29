package com.openreader

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*

@Composable
internal fun BookDetails(
    book: LocalBook, onBack: () -> Unit, onRead: () -> Unit,
    update: ((LocalBook) -> LocalBook) -> Unit, collection: () -> Unit,
    chooseCover: () -> Unit, notes: () -> Unit, remove: () -> Unit
) {
    val strings = uiResources()
    val context = LocalContext.current
    val uri = Uri.parse(book.uri)
    val document = book.format in setOf("pdf", "doc", "docx", "rtf")
    var editor by remember { mutableStateOf(false) }
    var shareError by remember { mutableStateOf(false) }
    val size by produceState<Long?>(null, book.uri) {
        value = withContext(Dispatchers.IO) { previewSize(context, uri) }
    }
    val cover by produceState<Bitmap?>(null, book.coverUri) {
        value = withContext(Dispatchers.IO) {
            if (book.coverUri.isNotEmpty()) safeCover(context, book.coverUri)
            else coverBitmapCache.get(book.uri)
        }
    }
    val last = context.getSharedPreferences("openreader", 0).getLong("lastRead_" + book.uri.hashCode(), 0)
    Dialog(onDismissRequest = { if (editor) editor = false else onBack() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (editor) editor = false else onBack() }) {
                        Text(if (editor) strings.getString(R.string.reader_cancel) else strings.getString(R.string.reader_back))
                    }
                    Text(if (editor) strings.getString(R.string.reader_details) else if (document) strings.getString(R.string.reader_about_this_document) else strings.getString(R.string.reader_about_this_book),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (!editor) Button(onClick = onRead) { Text(com.openreader.uiString(com.openreader.R.string.ui_read)) }
                }
                if (editor) BookEditor(book) { change ->
                    update(change)
                    editor = false
                } else Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(Modifier.align(Alignment.CenterHorizontally).size(148.dp, 204.dp),
                        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                        val bitmap = cover
                        if (bitmap != null) Image(bitmap.asImageBitmap(), strings.getString(R.string.reader_cover), Modifier.fillMaxSize())
                        else Box(contentAlignment = Alignment.Center) {
                            Text(book.format.uppercase(), style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                    Text(book.title, style = MaterialTheme.typography.headlineSmall)
                    Text(book.author.ifBlank { strings.getString(R.string.reader_unknown_author) })
                    Text(com.openreader.uiString(com.openreader.R.string.ui_series) + book.series.ifBlank { strings.getString(R.string.reader_not_specified) } + book.number.takeIf { it.isNotBlank() }?.let { " · № $it" }.orEmpty())
                    val percent = bookPercent(context, book)
                    if (percent != null) LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text((percent?.let { strings.getString(R.string.reader_reading_progress_s, it) } ?: strings.getString(R.string.reader_progress_unknown)) + " · " +
                        if (last > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(last))
                        else strings.getString(R.string.reader_no_reading_date))
                    Text(book.format.uppercase() + " · " + (size?.let { android.text.format.Formatter.formatFileSize(context, it) } ?: strings.getString(R.string.reader_unknown_size)))
                    Text(if (uri.scheme == "file") uri.path.orEmpty() else
                        (uri.authority ?: strings.getString(R.string.reader_provider)) + " · " + (uri.lastPathSegment ?: strings.getString(R.string.reader_path_unavailable)),
                        style = MaterialTheme.typography.bodySmall)
                    Text(com.openreader.uiString(com.openreader.R.string.ui_collection_alt) + book.collection.ifBlank { strings.getString(R.string.reader_none) })
                    Text(com.openreader.uiString(com.openreader.R.string.ui_note_review), style = MaterialTheme.typography.titleMedium)
                    Text(book.review.ifBlank { strings.getString(R.string.reader_no_notes_yet) })
                    FilledTonalButton(onClick = { editor = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(com.openreader.uiString(com.openreader.R.string.ui_edit_details_and_cover))
                    }
                    HorizontalDivider()
                    Row {
                        TextButton(onClick = { update { it.copy(favorite = !it.favorite) } }) {
                            Text(if (book.favorite) strings.getString(R.string.reader_in_favorites) else strings.getString(R.string.reader_add_to_favorites))
                        }
                        TextButton(onClick = { update { it.copy(finished = !it.finished) } }) {
                            Text(if (book.finished) strings.getString(R.string.reader_mark_unread) else strings.getString(R.string.reader_mark_as_read))
                        }
                    }
                    Row {
                        TextButton(onClick = collection) { Text(com.openreader.uiString(com.openreader.R.string.ui_collection)) }
                        TextButton(onClick = chooseCover) { Text(com.openreader.uiString(com.openreader.R.string.ui_cover_from_device)) }
                    }
                    if (book.format !in setOf("pdf", "cbz")) TextButton(onClick = notes) { Text(com.openreader.uiString(com.openreader.R.string.ui_bookmarks_and_quotes)) }
                    TextButton(onClick = {
                        shareError = runCatching { shareBook(context, book) }.isFailure
                    }) { Text(com.openreader.uiString(com.openreader.R.string.ui_share_file)) }
                    if (shareError) Text(com.openreader.uiString(com.openreader.R.string.ui_unable_to_share_file))
                    TextButton(onClick = remove) { Text(com.openreader.uiString(com.openreader.R.string.ui_remove_from_library_alt), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
private fun BookEditor(book: LocalBook, save: ((LocalBook) -> LocalBook) -> Unit) {
    val strings = uiResources()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(book.title) }
    var author by remember { mutableStateOf(book.author) }
    var series by remember { mutableStateOf(book.series) }
    var number by remember { mutableStateOf(book.number) }
    var review by remember { mutableStateOf(book.review) }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    val pickCover = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) scope.launch { cover = withContext(Dispatchers.IO) { safeCover(context, uri.toString()) } }
    }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(title, { title = it }, label = { Text(com.openreader.uiString(com.openreader.R.string.ui_title)) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(author, { author = it }, label = { Text(com.openreader.uiString(com.openreader.R.string.ui_author)) }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(series, { series = it }, Modifier.weight(2f), label = { Text(com.openreader.uiString(com.openreader.R.string.ui_series_alt)) })
            OutlinedTextField(number, { number = it }, Modifier.weight(1f), label = { Text(com.openreader.uiString(com.openreader.R.string.ui_number)) })
        }
        OutlinedTextField(review, { review = it }, label = { Text(com.openreader.uiString(com.openreader.R.string.ui_note_review)) }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { pickCover.launch("image/*") }) { Text(com.openreader.uiString(com.openreader.R.string.ui_choose_custom_cover)) }
        cover?.let {
            Image(it.asImageBitmap(), strings.getString(R.string.reader_selected_cover), Modifier.height(128.dp))
            TextButton(onClick = { cover = null }) { Text(com.openreader.uiString(com.openreader.R.string.ui_keep_current_cover)) }
        }
        Button(enabled = !saving && title.isNotBlank(), onClick = {
            saving = true
            val selected = cover
            val edited = book.copy(title = title.trim(), author = author.trim(), series = series.trim(),
                number = number.trim(), review = review, manual = true)
            scope.launch {
                try {
                    val local = withContext(Dispatchers.IO) {
                        selected?.let {
                            val folder = File(context.filesDir, "selected_covers").apply { mkdirs() }
                            val file = File.createTempFile("cover_", ".jpg", folder)
                            file.outputStream().use { out -> check(it.compress(Bitmap.CompressFormat.JPEG, 90, out)) }
                            Uri.fromFile(file).toString()
                        }
                    }
                    save { current -> edited.copy(coverUri = local ?: current.coverUri,
                        favorite = current.favorite, finished = current.finished, collection = current.collection,
                        length = current.length) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    error = strings.getString(R.string.reader_could_not_save_try_without_the_cover)
                } finally { saving = false }
            }
        }) { Text(com.openreader.uiString(com.openreader.R.string.ui_save_on_device)) }
        if (error.isNotBlank()) Text(error)
    }
}
