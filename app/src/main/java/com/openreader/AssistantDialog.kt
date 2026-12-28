package com.openreader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun AssistantDialog(
    report: Structure?, styled: Boolean, dismiss: () -> Unit,
    details: () -> Unit, toggleStyle: () -> Unit, rebuild: () -> Unit, suggest: (Suggestion) -> Unit
) {
    var edits by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Мини-помощник") }, text = {
        Column {
            TextButton(onClick = details) { Text("О книге · найти сведения и обложку") }
            val data = report
            if (data == null) LinearProgressIndicator()
            else {
                TextButton(onClick = toggleStyle) {
                    Text(if (styled) "Сбросить оформление" else "Оформить заголовки и содержание")
                }
                TextButton(onClick = rebuild) { Text("Пересчитать и вернуть скрытые главы") }
                TextButton(onClick = { edits = !edits }) { Text("Правки · ${data.suggestions.size}") }
                if (edits) {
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
