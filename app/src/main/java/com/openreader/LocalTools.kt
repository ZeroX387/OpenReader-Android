package com.openreader

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private class SaveLocal : ActivityResultContracts.CreateDocument("application/octet-stream") {
    override fun createIntent(context: Context, input: String) =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private class ReadLocal : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>) =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@Composable
internal fun LocalTools(books: List<LocalBook>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Transfer.Plan?>(null) }
    val failure = uiString(R.string.transfer_error)
    val skipped = uiString(R.string.skipped_files)
    val done = uiString(R.string.ui_done)
    fun transfer(uri: Uri?, export: Boolean) {
        if (uri == null || busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                val archive = Transfer(context, books.toList())
                if (export) {
                    val missing = withContext(Dispatchers.IO) {
                        val data = java.io.ByteArrayOutputStream()
                        val count = archive.export(data)
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { data.writeTo(it) }
                        count
                    }
                    message = "$done · $skipped $missing"
                } else pending = withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { archive.inspect(it) }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = failure }
            finally { busy = false }
        }
    }
    val save = rememberLauncherForActivityResult(remember { SaveLocal() }) { transfer(it,true) }
    val open = rememberLauncherForActivityResult(remember { ReadLocal() }) { transfer(it,false) }
    Text(uiString(R.string.transfer_hint), style = MaterialTheme.typography.bodySmall)
    TextButton({ save.launch("OpenReader.orb") }, enabled = !busy, modifier = Modifier.testTag("backupOut")) {
        Text(uiString(R.string.backup_out))
    }
    TextButton({ open.launch(arrayOf("*/*")) }, enabled = !busy, modifier = Modifier.testTag("backupIn")) {
        Text(uiString(R.string.backup_in))
    }
    if (busy) {
        AlertDialog(onDismissRequest = {}, text = { Column {
            Text(uiString(R.string.rc_loading))
            if (!monochrome) LinearProgressIndicator()
        } }, confirmButton = {})
    }
    if (message.isNotEmpty()) Text(message)
    pending?.let { plan ->
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(uiString(R.string.backup_in)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(uiString(R.string.matched_books) + " " + plan.matched + " · $skipped " + plan.skipped)
                Text(uiString(R.string.transfer_confirm))
            } }, confirmButton = { TextButton({
                pending = null
                busy = true
                scope.launch {
                    withContext(Dispatchers.IO) { plan.apply() }
                    busy = false
                    (context as? Activity)?.recreate()
                }
            }) { Text(uiString(R.string.profile_apply)) } }, dismissButton = {
                TextButton({ pending = null }) { Text(uiString(R.string.ui_cancel)) }
            })
    }
    val label = uiString(R.string.report_issue)
    TextButton({
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        report = "OpenReader $version · Android API " + android.os.Build.VERSION.SDK_INT + "\n\n"
    }, Modifier.testTag("issue")) { Text(label) }
    report?.let { draft ->
        AlertDialog(onDismissRequest = { report = null }, title = { Text(label) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(uiString(R.string.issue_hint))
                OutlinedTextField(draft, { report = it.take(4000) }, Modifier.fillMaxWidth().heightIn(min = 120.dp).testTag("issueBody"))
            } }, confirmButton = { TextButton({
                context.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("OpenReader", draft))
                report = null
            }) { Text(uiString(R.string.ui_copy)) } }, dismissButton = {
                TextButton({ report = null }, Modifier.testTag("closeIssue")) { Text(uiString(R.string.ui_close)) }
            })
    }
    HorizontalDivider()
}
