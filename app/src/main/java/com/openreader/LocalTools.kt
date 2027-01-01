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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
    TextButton({ save.launch("OpenLekt.orb") }, enabled = !busy, modifier = Modifier.testTag("backupOut")) {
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
}

internal const val SUPPORT_EMAIL = "OpenLekt.app@yandex.ru"

internal fun supportMail(subject: String, draft: String) =
    Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto",SUPPORT_EMAIL,null)).apply {
        require(SUPPORT_EMAIL.isNotBlank())
        putExtra(Intent.EXTRA_SUBJECT, "OpenLekt · $subject")
        putExtra(Intent.EXTRA_TEXT,draft)
    }

@Composable
internal fun ProjectSupport(version: String, licenses: () -> Unit) {
    val context = LocalContext.current
    var report by remember { mutableStateOf<String?>(null) }
    var documents by remember { mutableStateOf(false) }
    Text(uiString(R.string.support_project),Modifier.testTag("supportTitle").semantics { heading() },
        style=MaterialTheme.typography.titleMedium)
    Text("OpenLekt $version",Modifier.testTag("supportVersion"),style=MaterialTheme.typography.bodyMedium)
    TextButton(licenses,Modifier.heightIn(min=48.dp).testTag("supportLicenses")) { Text(uiString(R.string.rc_license)) }
    TextButton({documents=true},Modifier.heightIn(min=48.dp).testTag("supportDocs")) { Text(uiString(R.string.support_docs)) }
    var legal by remember { mutableStateOf<String?>(null) }
    for ((kind, title) in listOf("terms" to R.string.legal_terms, "privacy" to R.string.legal_privacy)) {
        TextButton({ legal = kind }, Modifier.heightIn(min=48.dp).testTag("legal_$kind")) {
            Text(uiString(title))
        }
    }
    legal?.let { kind ->
        val initial = legalLanguage(context.readerLabels().configuration.locales[0].language)
        var lang by remember(kind, initial) { mutableStateOf(initial) }
        AlertDialog(onDismissRequest = { legal = null },
            title = { Text(uiString(if (kind == "terms") R.string.legal_terms else R.string.legal_privacy)) },
            text = {
                Column {
                    Row {
                        for (code in listOf("ru","en")) {
                            TextButton({ lang = code }, enabled = lang != code, modifier = Modifier.testTag("legalLang_$code")) {
                                Text(if (code == "ru") "Русский" else "English")
                            }
                        }
                    }
                    key(kind, lang) {
                        val body by produceState<String?>(null, kind, lang) {
                            value = withContext(Dispatchers.IO) {
                                readLegalDocument(kind, lang) { context.assets.open(it) }
                            }
                        }
                        val content = body
                        if (content == null) CircularProgressIndicator()
                        else Text(content, Modifier.verticalScroll(rememberScrollState()).testTag("legalBody"))
                    }
                }
            },
            confirmButton = { TextButton({ legal = null }, Modifier.testTag("legalClose")) {
                Text(uiString(R.string.ui_close))
            } })
    }
    if (documents) AlertDialog(onDismissRequest = { documents=false },
        title = { Text(uiString(R.string.support_docs)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(uiString(R.string.support_data))
            if (SUPPORT_EMAIL.isNotBlank()) Text(uiString(R.string.support_feedback))
            Text(uiString(R.string.nav_updates),Modifier.semantics { heading() },style=MaterialTheme.typography.titleSmall)
            Text(uiString(R.string.support_update))
        } },
        confirmButton = { TextButton({ documents=false },Modifier.testTag("supportBack")) { Text(uiString(R.string.ui_close)) } })
    val label = uiString(R.string.report_issue)
    var noClient by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    fun copy(text: String) {
        context.getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(android.content.ClipData.newPlainText("OpenLekt",text))
    }
    fun composeMail(text: String) {
        noClient = false
        try { context.startActivity(supportMail(label,text)) }
        catch (_: android.content.ActivityNotFoundException) { noClient = true }
        catch (_: SecurityException) { noClient = true }
    }
    if (SUPPORT_EMAIL.isNotBlank()) {
    TextButton({ composeMail("") },Modifier.heightIn(min=48.dp).testTag("supportAddress")) { Text(SUPPORT_EMAIL) }
    TextButton({ copy(SUPPORT_EMAIL); copied = true },Modifier.heightIn(min=48.dp).testTag("copyAddress")) {
        Text(uiString(if (copied) R.string.support_copied else R.string.support_copy))
    }
    }
    if (noClient && report == null) Text(uiString(R.string.support_missing),Modifier.testTag("mailMissing"))
    TextButton({
        noClient = false
        report = "OpenLekt $version · Android API " + android.os.Build.VERSION.SDK_INT + "\n\n"
    }, Modifier.heightIn(min=48.dp).testTag("issue")) { Text(label) }
    report?.let { draft ->
        AlertDialog(onDismissRequest = { report = null }, title = { Text(label) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (SUPPORT_EMAIL.isNotBlank()) Text(SUPPORT_EMAIL)
                if (SUPPORT_EMAIL.isNotBlank()) Text(uiString(R.string.support_feedback))
                Text(uiString(R.string.issue_hint),Modifier.padding(vertical=8.dp))
                OutlinedTextField(draft, { report = it.take(4000) }, Modifier.fillMaxWidth().heightIn(min = 120.dp).testTag("issueBody"),label={Text(label)})
                TextButton({ copy(draft); report = null },Modifier.testTag("copyReport")) {
                    Text(uiString(R.string.ui_copy))
                }
                if (noClient) Text(uiString(R.string.support_missing),Modifier.testTag("draftMissing"))
            } }, confirmButton = {
                if (SUPPORT_EMAIL.isNotBlank()) TextButton({ composeMail(draft) },Modifier.testTag("draftMail")) { Text(uiString(R.string.support_mail)) }
            }, dismissButton = {
                TextButton({ report = null }, Modifier.testTag("closeIssue")) { Text(uiString(R.string.ui_close)) }
            })
    }
    Text(uiString(R.string.support_update),style=MaterialTheme.typography.bodySmall)
}
