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
import org.json.JSONObject

@Composable
internal fun BookDetails(
    book: LocalBook, onBack: () -> Unit, onRead: (Boolean) -> Unit,
    update: ((LocalBook) -> LocalBook) -> Unit, collection: () -> Unit,
    chooseCover: () -> Unit, notes: () -> Unit, remove: () -> Unit
) {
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
                        Text(if (editor) "Отмена" else "‹ Назад")
                    }
                    Text(if (editor) "Сведения" else if (document) "О документе" else "О книге",
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (!editor) Button(onClick = { onRead(false) }) { Text("Читать") }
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
                        if (bitmap != null) Image(bitmap.asImageBitmap(), "Обложка", Modifier.fillMaxSize())
                        else Box(contentAlignment = Alignment.Center) {
                            Text(book.format.uppercase(), style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                    Text(book.title, style = MaterialTheme.typography.headlineSmall)
                    Text(book.author.ifBlank { "Автор неизвестен" })
                    Text("Серия: " + book.series.ifBlank { "не указана" } + book.number.takeIf { it.isNotBlank() }?.let { " · № $it" }.orEmpty())
                    val percent = bookPercent(context, book)
                    if (percent != null) LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text((percent?.let { "Прочитано $it%" } ?: "Прогресс неизвестен") + " · " +
                        if (last > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(last))
                        else "Нет даты чтения")
                    Text(book.format.uppercase() + " · " + (size?.let { android.text.format.Formatter.formatFileSize(context, it) } ?: "Размер неизвестен"))
                    Text(if (uri.scheme == "file") uri.path.orEmpty() else
                        (uri.authority ?: "Поставщик") + " · " + (uri.lastPathSegment ?: "Путь недоступен"),
                        style = MaterialTheme.typography.bodySmall)
                    Text("Коллекция: " + book.collection.ifBlank { "не выбрана" })
                    Text("Заметка / отзыв", style = MaterialTheme.typography.titleMedium)
                    Text(book.review.ifBlank { "Пока нет заметки" })
                    FilledTonalButton(onClick = { editor = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Изменить сведения и найти обложку")
                    }
                    HorizontalDivider()
                    Text("Мини-помощник", style = MaterialTheme.typography.titleMedium)
                    Text("Сведения и обложки ищутся только по запросу. Анализ текста работает на устройстве.",
                        style = MaterialTheme.typography.bodySmall)
                    if (book.format != "pdf") OutlinedButton(onClick = { onRead(true) }) { Text("Проверить главы и текст") }
                    else Text("В PDF доступен поиск сведений. Анализ глав требует текстовой книги.")
                    Row {
                        TextButton(onClick = { update { it.copy(favorite = !it.favorite) } }) {
                            Text(if (book.favorite) "★ В избранном" else "☆ В избранное")
                        }
                        TextButton(onClick = { update { it.copy(finished = !it.finished) } }) {
                            Text(if (book.finished) "Снять отметку" else "Прочитано")
                        }
                    }
                    Row {
                        TextButton(onClick = collection) { Text("Коллекция") }
                        TextButton(onClick = chooseCover) { Text("Обложка с устройства") }
                    }
                    if (book.format != "pdf") TextButton(onClick = notes) { Text("Закладки и цитаты") }
                    TextButton(onClick = {
                        shareError = runCatching { shareBook(context, book) }.isFailure
                    }) { Text("Поделиться файлом…") }
                    if (shareError) Text("Не удалось предоставить доступ к файлу.")
                    TextButton(onClick = remove) { Text("Убрать из библиотеки…", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
private fun BookEditor(book: LocalBook, save: ((LocalBook) -> LocalBook) -> Unit) {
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
    val hints by produceState<BookHints?>(null, book.uri) {
        value = withContext(Dispatchers.IO) { readHints(context, book) }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(title, { title = it }, label = { Text("Название") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(author, { author = it }, label = { Text("Автор") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(series, { series = it }, Modifier.weight(2f), label = { Text("Серия") })
            OutlinedTextField(number, { number = it }, Modifier.weight(1f), label = { Text("Номер") })
        }
        OutlinedTextField(review, { review = it }, label = { Text("Заметка / отзыв") }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { pickCover.launch("image/*") }) { Text("Выбрать свою обложку") }
        cover?.let {
            Image(it.asImageBitmap(), "Выбранная обложка", Modifier.height(128.dp))
            TextButton(onClick = { cover = null }) { Text("Оставить прежнюю обложку") }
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
                    error = "Не удалось сохранить. Попробуйте без обложки."
                } finally { saving = false }
            }
        }) { Text("Сохранить на устройстве") }
        if (error.isNotBlank()) Text(error)
        HorizontalDivider()
        Text("Мини-помощник", style = MaterialTheme.typography.titleMedium)
        val local = hints
        if (local == null) LinearProgressIndicator() else {
            if (local.title.isNotBlank() || local.author.isNotBlank() || local.series.isNotBlank()) {
                Text("Предположение по файлу · " + listOf(local.title, local.author, local.series, local.number)
                    .filter { it.isNotBlank() }.joinToString(" · "))
                TextButton(onClick = {
                    title = local.title.ifBlank { title }
                    author = local.author.ifBlank { author }
                    series = local.series.ifBlank { series }
                    number = local.number.ifBlank { number }
                }) { Text("Подставить в форму") }
            }
            CatalogPanel(local, title, author) { match, bitmap ->
                title = match.title
                author = match.author.ifBlank { author }
                if (match.series.isNotBlank() && match.series != series) {
                    series = match.series
                    number = ""
                }
                cover = bitmap
                error = "Проверьте выбранные данные выше и нажмите «Сохранить на устройстве»."
            }
        }
    }
}

@Composable
private fun CatalogPanel(
    hints: BookHints, title: String, author: String, select: (CatalogMatch, Bitmap?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var isbn by remember { mutableStateOf(hints.isbn) }
    Text("Open Library не ищет по фрагменту текста. Проверьте поля запроса. Книга остаётся на устройстве.")
    var submitted by remember { mutableStateOf(BookHints()) }
    var queryTitle by remember { mutableStateOf(hints.title) }
    var queryAuthor by remember { mutableStateOf(hints.author) }
    var matches by remember { mutableStateOf(emptyList<CatalogMatch>()) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Text("Open Library получит только ISBN или указанные ниже название и автора. Для обложек и серий запрашиваются идентификаторы каталога.")
    OutlinedTextField(isbn, { isbn = it.trim() }, label = { Text("ISBN без дефисов (если известен)") }, singleLine = true)
    if (isbn.isBlank()) {
        OutlinedTextField(queryTitle, { queryTitle = it }, label = { Text("Отправить название") }, singleLine = true)
        OutlinedTextField(queryAuthor, { queryAuthor = it }, label = { Text("Отправить автора (необязательно)") }, singleLine = true)
        TextButton(onClick = { queryTitle = searchField(title); queryAuthor = searchField(author) }) { Text("Взять из формы") }
    }
    val query = runCatching { catalogQuery(isbn, queryTitle, queryAuthor) }.getOrNull()
    if (query == null) Text("Проверьте ISBN или введите название без пути к файлу.")
    Button(enabled = query != null && !busy, onClick = {
        val request = query ?: return@Button
        submitted = BookHints(queryTitle.trim(), queryAuthor.trim(), isbn = isbn)
        busy = true
        matches = emptyList()
        status = "Поиск…"
        scope.launch {
            try {
                matches = withContext(Dispatchers.IO) { catalogRequest { searchCatalog(request, ::catalogBytes) } }
                status = if (matches.isEmpty()) "Совпадений нет. Можно заполнить сведения вручную."
                    else "Возможные совпадения. Выбор заполнит форму, проверьте её перед сохранением."
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                status = "Каталог недоступен. Ручное редактирование работает без сети."
            } finally { busy = false }
        }
    }) { Text("Найти сведения") }
    if (status.isNotBlank()) Text(status)
    matches.forEach { match ->
        key(match) {
            val bitmap by produceState<Bitmap?>(null, match.cover) {
                match.cover?.let { id ->
                    value = withContext(Dispatchers.IO) {
                        catalogRequest { runCatching {
                            decodeThumbnail(catalogBytes("https://covers.openlibrary.org/b/id/$id-M.jpg?default=false"))
                        }.getOrNull() }
                    }
                }
            }
            var editionSeries by remember { mutableStateOf(match.series) }
            var checking by remember { mutableStateOf(false) }
            var checked by remember { mutableStateOf(false) }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    bitmap?.let { Image(it.asImageBitmap(), "Обложка Open Library", Modifier.height(125.dp)) }
                    Text(match.title, style = MaterialTheme.typography.titleMedium)
                    Text(match.author.ifBlank { "Автор не указан" })
                    Text(when {
                        submitted.isbn.isNotBlank() -> "Кандидат по ISBN · проверьте издание"
                        submitted.title.equals(match.title, true) && submitted.author.isNotBlank() &&
                            submitted.author.equals(match.author, true) -> "Совпали название и автор"
                        submitted.title.equals(match.title, true) -> "Совпало название · проверьте автора"
                        else -> "Низкая уверенность · проверьте вручную"
                    })
                    Text(match.source, style = MaterialTheme.typography.bodySmall)
                    if (editionSeries.isNotBlank()) Text("Серия: $editionSeries")
                    else if (match.edition.isNotBlank() && !checked) {
                        TextButton(enabled = !checking, onClick = {
                            checking = true
                            scope.launch {
                                editionSeries = withContext(Dispatchers.IO) {
                                    catalogRequest { runCatching {
                                        val bytes = catalogBytes("https://openlibrary.org/books/${match.edition}.json")
                                        JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("series")?.optString(0).orEmpty().take(120)
                                    }.getOrDefault("") }
                                }
                                checked = true
                                checking = false
                            }
                        }) { Text(if (checking) "Проверяю…" else "Проверить серию издания") }
                    } else Text("Нет сведений о серии")
                    TextButton(onClick = { select(match.copy(series = editionSeries), bitmap) }) {
                        Text(if (bitmap == null) "Выбрать сведения" else "Выбрать с обложкой")
                    }
                }
            }
        }
    }
}
