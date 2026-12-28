package com.openreader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AssistantDialog(
    text: String, blocks: List<DocumentBlock>, dismiss: () -> Unit,
    navigate: (Int) -> Unit, suggest: (Suggestion) -> Unit
) {
    val report by produceState<Structure?>(null, text, blocks) {
        value = withContext(Dispatchers.Default) { analyzeBook(text, blocks) }
    }
    var edits by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Мини-помощник") }, text = {
        Column {
            val data = report
            if (data == null) LinearProgressIndicator()
            else {
                Text("Анализ на устройстве. Проверьте результат перед применением.", style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(onClick = { edits = false }) { Text("Главы · ${data.chapters.size}") }
                    TextButton(onClick = { edits = true }) { Text("Правки · ${data.suggestions.size}") }
                }
                if (!edits) {
                    if (data.uncertain) Text("Надёжную последовательность глав определить не удалось.")
                    if (data.skipped > 0) Text("Пропущены вероятные строки оглавления: ${data.skipped}")
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(data.chapters, key = { it.offset }) { chapter ->
                            TextButton(onClick = { navigate(chapter.offset) }) { Text(chapter.title) }
                        }
                    }
                } else {
                    Text("Первые 30 возможных лишних пробелов и мягких переносов. Подтверждение — через карандаш. Отмена сохранённой правки — в истории.", style = MaterialTheme.typography.bodySmall)
                    if (data.suggestions.isEmpty()) Text("Подозрительных мест не найдено.")
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(data.suggestions, key = { it.offset }) { suggestion ->
                            TextButton(onClick = { suggest(suggestion) }) {
                                Text(suggestion.original.replace(" ", "·").replace("\u00ad", "¬") + " → " + suggestion.replacement)
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("Закрыть") } })
}
