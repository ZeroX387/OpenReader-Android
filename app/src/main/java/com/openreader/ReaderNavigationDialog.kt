package com.openreader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal enum class ReaderNavigationMode { CONTENTS, SEARCH }

/** The selected destination is a document offset, so it survives repagination. */
@Composable
internal fun ReaderNavigationDialog(
    mode: ReaderNavigationMode,
    text: String,
    restoreHidden: (() -> Unit)?,
    report: Structure?, position: Int, hide: (ReaderChapter) -> Unit,
    english: Boolean,
    onDismiss: () -> Unit,
    onNavigate: (Int, TextRange?) -> Unit
) {
    fun label(ru: String, en: String) = if (english) en else ru
    var query by rememberSaveable(mode) { mutableStateOf("") }
    val chapters = report?.chapters.orEmpty()
    val current = chapters.lastOrNull { it.offset <= position }
    val search by produceState("" to emptyList<ReaderSearchResult>(), mode, text, query) {
        value = "" to emptyList()
        if (mode == ReaderNavigationMode.SEARCH && query.isNotBlank()) {
            delay(150)
            value = query to withContext(Dispatchers.Default) { searchReaderText(text, query) }
        }
    }
    val results = if (search.first == query) search.second else emptyList()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (mode == ReaderNavigationMode.CONTENTS) label("Оглавление", "Contents") else label("Поиск в книге", "Search book"))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mode == ReaderNavigationMode.SEARCH) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(label("Слово или фраза", "Word or phrase")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                when {
                    mode == ReaderNavigationMode.CONTENTS && report == null -> Text(label("Анализ…", "Analyzing…"))
                    mode == ReaderNavigationMode.CONTENTS && chapters.isEmpty() ->
                        Text(label("Заголовки не найдены.", "No headings found."))
                    mode == ReaderNavigationMode.CONTENTS -> LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 360.dp)
                    ) {
                        items(chapters, key = { it.offset }) { chapter ->
                            Text(
                                (if (chapter == current) "● " else "") + chapter.title.replace(Regex("""(?<=\d)(?=\p{L})"""), " "),
                                Modifier.fillMaxWidth().clickable { onNavigate(chapter.offset, null) }
                                    .padding(start = ((chapter.level - 1) * 8).dp, top = 10.dp, bottom = 10.dp),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            if (chapter == current) TextButton(onClick = { hide(chapter) }) {
                                Text(label("Скрыть эту главу", "Hide this chapter"))
                            }
                        }
                    }
                    query.isBlank() -> Text(label("Введите текст для поиска.", "Enter text to search."))
                    results.isEmpty() -> Text(label("Совпадений пока нет.", "No matches yet."))
                    else -> {
                        Text(
                            if (results.size == 200) label("Первые 200 совпадений", "First 200 matches")
                            else label("Совпадений: ${results.size}", "Matches: ${results.size}"),
                            style = MaterialTheme.typography.labelMedium
                        )
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                            items(results, key = { it.range.start }) { result ->
                                Text(
                                    result.excerpt,
                                    Modifier.fillMaxWidth().clickable { onNavigate(result.range.start, result.range) }
                                        .padding(vertical = 10.dp),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (mode == ReaderNavigationMode.CONTENTS && restoreHidden != null) {
                TextButton(onClick = restoreHidden) { Text(label("Вернуть скрытые главы", "Restore hidden chapters")) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(label("Закрыть", "Close")) } }
    )
}
