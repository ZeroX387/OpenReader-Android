package com.openreader

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanControls(
    folders: Set<String>, books: androidx.compose.runtime.snapshots.SnapshotStateList<LocalBook>,
    add: () -> Unit, pick: () -> Unit, message: String, report: (String) -> Unit
) {
    val strings = uiResources()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var explain by remember { mutableStateOf(false) }
    val denied = strings.getString(R.string.reader_permission_denied_add_a_book_manually_or_sele)
    fun scan(all: Boolean) {
        if (job != null) return
        job = scope.launch {
            report(strings.getString(R.string.reader_searching_for_books))
            try {
                val (result, roots) = withContext(Dispatchers.IO) {
                    val roots = sharedVolumes(context)
                    var last = 0L
                    val progress = { checked: Int, count: Int ->
                        ensureActive()
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - last > 250) {
                            last = now
                            report(strings.getString(R.string.reader_checked_s_found_s, checked, count))
                        }
                    }
                    val result = if (all) walkSharedBooks(roots.values, hasSharedAccess(context), progress) {
                        Uri.fromFile(it).toString()
                    } else scanBookFoldersDetailed(context, folders, progress)
                    result to roots
                }
                // Rebase on the current list if an edit finished during the background scan.
                while (true) {
                    val snapshot = books.toList()
                    val (newBooks, encoded) = withContext(Dispatchers.Default) {
                        val seen = snapshot.mapTo(hashSetOf()) { bookIdentity(it.uri, roots) }
                        val additions = result.books.filter { seen.add(bookIdentity(it.uri, roots)) }
                            .map { LocalBook(it.uri, it.title, it.format, addedAt = System.currentTimeMillis()) }
                        additions to if (additions.isEmpty()) null else encodeBooks(snapshot + additions)
                    }
                    ensureActive()
                    if (snapshot != books.toList()) continue
                    if (encoded != null) {
                        context.getSharedPreferences("openreader", 0).edit().putString("books", encoded).apply()
                        books.addAll(newBooks)
                    }
                    report(strings.getString(R.string.reader_found_s_new_s, result.books.size, newBooks.size) +
                        buildList {
                            if (result.depthLimitReached) add(strings.getString(R.string.rc_depth))
                            if (result.bookLimitReached) add(strings.getString(R.string.rc_limit))
                            if (result.inaccessibleFolderCount > 0) add(strings.getString(R.string.rc_folders) + " " + result.inaccessibleFolderCount)
                        }.joinToString(". "))
                    break
                }
            } catch (cancelled: CancellationException) {
                report(strings.getString(R.string.reader_search_cancelled_no_books_added))
                throw cancelled
            } catch (_: Exception) {
                report(strings.getString(R.string.reader_could_not_complete_search_check_permissions_o))
            } finally { job = null }
        }
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (hasSharedAccess(context)) scan(true) else report(denied)
    }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) scan(true) else report(denied)
    }
    var expanded by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = add) { Text(strings.getString(R.string.nav_add)) }
        TextButton(enabled = job == null, onClick = { expanded = !expanded }) {
            Text(strings.getString(R.string.ui_scan) + if (expanded) " ▴" else " ▾")
        }
    }
    if (expanded || job != null) {
        Text("TXT · FB2 · FB2.ZIP · EPUB · PDF · DOC · DOCX · ODT · RTF · MD · HTML · CBZ · MOBI · AZW3",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = pick, enabled = job == null) { Text(strings.getString(R.string.reader_select_folder)) }
            Button(onClick = { scan(false) }, enabled = job == null && folders.isNotEmpty()) { Text(com.openreader.uiString(com.openreader.R.string.ui_scan)) }
        }
        if (job == null) OutlinedButton(onClick = { explain = true }) { Text(com.openreader.uiString(com.openreader.R.string.ui_search_phone_and_sd_card)) }
        else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = { job?.cancel() }) { Text(com.openreader.uiString(com.openreader.R.string.ui_cancel_search)) }
        }
        if (folders.isNotEmpty()) Text(com.openreader.uiString(com.openreader.R.string.ui_folders_to_scan) + ": ${folders.size}", style = MaterialTheme.typography.bodySmall)
    }
    if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text(com.openreader.uiString(com.openreader.R.string.ui_search_all_storage)) },
        text = { Text(strings.getString(R.string.reader_android_may_ask_for_all_files_access_the_scan)) },
        confirmButton = { TextButton(onClick = {
            explain = false
            when {
                hasSharedAccess(context) -> scan(true)
                Build.VERSION.SDK_INT < 30 -> legacy.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                else -> try {
                    settings.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                } catch (_: Exception) {
                    try { settings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    catch (_: Exception) { report(denied) }
                }
            }
        }) { Text(com.openreader.uiString(com.openreader.R.string.ui_continue)) } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text(com.openreader.uiString(com.openreader.R.string.ui_cancel)) } }
    )
}
