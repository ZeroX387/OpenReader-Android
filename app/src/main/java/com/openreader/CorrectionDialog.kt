package com.openreader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun CorrectionDialog(book: LocalBook, source: ReadingDocument, original: String,
                              selected: String, position: Int, local: Boolean,
                              close: () -> Unit, applied: (CorrectedReadingDocument) -> Unit) {
    val context = LocalContext.current
    val labels = context.readerLabels()
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var shared by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val rules by produceState<Pair<List<WordCorrection>,List<WordCorrection>>?>(null,book.uri,book.collection) {
        value = withContext(Dispatchers.IO) {
            loadWordCorrections(context,book.uri) to loadCollectionWordCorrections(context,book.collection)
        }
    }
    val count by produceState<Int?>(null,original,local) {
        if (!local) value = withContext(Dispatchers.Default) { countWholeWordOccurrences(source.text,original) }
    }
    val personal = rules?.first.orEmpty()
    val shelf = rules?.second.orEmpty()
    val existing = (if (shared) shelf else personal).firstOrNull {
        it.original.equals(original,true) && if (local) it.scope == "local" && it.position == position else it.scope != "local"
    }
    fun commit(remove: Boolean) {
        if (saving || rules == null) return
        saving = true
        failed = false
        val collection = shared
        val updated = (if (collection) shelf else personal).filterNot { it == existing }.toMutableList()
        if (!remove) updated += WordCorrection(original,draft.trim(),if (collection) -1 else position,if (local) "local" else "global")
        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    if (collection) renderCorrections(source,personal,updated)
                    else renderCorrections(source,updated,shelf)
                }
                withContext(Dispatchers.IO) {
                    if (collection) saveCollectionWordCorrections(context,book.collection,updated)
                    else saveWordCorrections(context,book.uri,updated)
                    ReaderSessionCache.clear()
                }
                applied(result)
                android.widget.Toast.makeText(context,labels.getString(if (remove) R.string.act_deleted else R.string.act_saved),android.widget.Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { failed = true }
            finally { saving = false }
        }
    }
    AlertDialog(onDismissRequest = { if (!saving) close() },
        title = {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(uiString(if (local) R.string.act_local else if(shared) R.string.rc_global_edit else R.string.act_every),
                    Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                IconButton(close,Modifier.testTag("editorClose"),enabled=!saving) {
                    Icon(Icons.Outlined.Close,uiString(R.string.ui_cancel))
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(uiString(R.string.ui_original_word),style=MaterialTheme.typography.labelMedium)
                        Text(selected,Modifier.testTag("editorOriginal"),style=MaterialTheme.typography.titleLarge)
                        if (original != selected) Text("← $original",style=MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedTextField(draft,{draft=it},Modifier.fillMaxWidth().testTag("editorDraft"),enabled=!saving,
                    label={Text(uiString(R.string.ui_new_word))}, singleLine=true)
                if (local) Text(uiString(R.string.act_single))
                else {
                    if (book.collection.isBlank()) Text(uiString(R.string.edit_book)) else {
                        for (isShelf in listOf(false,true)) {
                            Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                                .testTag(if(isShelf) "editorShelf" else "editorBook")
                                .selectable(shared==isShelf,enabled=!saving,role=Role.RadioButton,onClick={shared=isShelf}),
                                verticalAlignment=Alignment.CenterVertically) {
                                RadioButton(shared==isShelf,null)
                                Spacer(Modifier.width(10.dp))
                                Text(if (isShelf) labels.getString(R.string.edit_shelf,book.collection) else uiString(R.string.edit_book))
                            }
                        }
                    }
                    Text(uiString(R.string.edit_count)+" "+(count?.toString() ?: "…"),style=MaterialTheme.typography.bodySmall)
                    if (shared) {
                        Text(uiString(R.string.rc_global_help),style=MaterialTheme.typography.bodySmall)
                        if (personal.any { it.scope != "local" && it.original.equals(original,true) })
                            Text(uiString(R.string.edit_override),color=MaterialTheme.colorScheme.primary)
                    }
                }
                if (existing != null) {
                    Text("«${existing.original}» → «${existing.replacement}»")
                    TextButton({commit(true)},Modifier.testTag("editorUndo"),enabled=!saving) {
                        Text(uiString(R.string.ui_delete_correction))
                    }
                }
                if (failed) Text(uiString(R.string.rc_write_error),color=MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton({commit(false)},Modifier.testTag("editorSave"),enabled=rules!=null && !saving &&
                draft.isNotBlank() && !draft.trim().equals(original,true) &&
                !draft.trim().equals(existing?.replacement,true)) { Text(uiString(R.string.ui_save)) }
        },
        dismissButton = { TextButton(close,enabled=!saving) { Text(uiString(R.string.ui_cancel)) } })
}
