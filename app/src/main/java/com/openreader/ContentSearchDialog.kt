package com.openreader

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun ContentSearchDialog(
    book: LocalBook, text: String, close: () -> Unit,
    update: (LocalBook) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = context.getSharedPreferences("content_matches", 0)
    val key = remember(book.uri) { structureKey(book.uri) }
    var status by remember(key) { mutableStateOf(prefs.getString(key, "").orEmpty()) }
    var undo by remember(key) { mutableStateOf(prefs.getString("undo_" + key, null)) }
    var busy by remember { mutableStateOf(false) }
    val request by produceState<Excerpts?>(null, text) {
        value = withContext(Dispatchers.Default) { excerpts(text) }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Определить по тексту") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status.isNotBlank()) Text(status)
            if (!busy && undo != null && !book.manual) {
                TextButton(onClick = {
                    val old = decodeBooks(requireNotNull(undo)).single()
                    update(book.copy(title = old.title, author = old.author, coverUri = old.coverUri, manual = true))
                    undo = null
                    status = "Восстановлены прежние сведения."
                    prefs.edit().remove("undo_" + key).putString(key, status).apply()
                }) { Text("Отменить автозамену") }
            }
            val input = request
            if (input == null || busy) LinearProgressIndicator()
            else if (input.phrases.isEmpty()) Text("Нет подходящих фраз. Используйте сведения в карточке книги.")
            else {
                Text("Викитека (" + input.language + ".wikisource.org) получит только эти фразы. В Open Library уйдёт найденное название для проверки обложки. Изображение может загрузиться с archive.org. Не отправляйте личные сведения.")
                input.phrases.forEach { Text("«" + it + "»", style = MaterialTheme.typography.bodyMedium) }
                Text(if (book.manual || book.series.isNotBlank() || book.number.isNotBlank())
                    "Автозамена отключена для ручных правок и серий."
                    else "При уверенном совпадении название и автор заменятся, проверенная обложка добавится, если её нет. Можно отменить.")
                Button(onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val (matches, image) = withContext(Dispatchers.IO) {
                                val items = identify(input) { url -> catalogRequest { catalogBytes(url) } }
                                val id = items.firstOrNull()?.cover
                                val local = if (id != null && book.coverUri.isBlank() && !book.manual &&
                                    book.series.isBlank() && book.number.isBlank()) {
                                    catalogRequest { runCatching {
                                        val bitmap = decodeThumbnail(catalogBytes("https://covers.openlibrary.org/b/id/$id-M.jpg?default=false"))
                                            ?: return@runCatching null
                                        val folder = File(context.filesDir, "selected_covers").apply { mkdirs() }
                                        val file = File(folder, "edition_$id.jpg")
                                        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                                        Uri.fromFile(file).toString()
                                    }.getOrNull() }
                                } else null
                                items to local
                            }
                            val selected = matches.firstOrNull()?.let { autoMetadata(book, it, image) } ?: book
                            val editor = prefs.edit()
                            status = when {
                                matches.isEmpty() -> "Совпадений в Викитеке нет."
                                selected != book -> {
                                    if (undo == null) undo = encodeBooks(listOf(book))
                                    editor.putString("undo_" + key, undo)
                                    update(selected)
                                    "Сохранено: " + selected.title + " · " + selected.author +
                                        if (image != null) " · с обложкой" else " · обложка не изменена"
                                }
                                else -> "Сведения не изменены. Кандидаты Викитеки"
                            } + matches.joinToString("") { "\n" + it.source + " · фраз: " + it.count }
                            editor.putString(key, status).apply()
                        } catch (e: CancellationException) { throw e }
                          catch (_: Exception) { status = "Поиск недоступен. Продолжайте чтение без сети." }
                        finally { busy = false }
                    }
                }) { Text("Разрешить поиск и автоопределение один раз") }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text(if (busy) "Отмена" else "Закрыть") } })
}
