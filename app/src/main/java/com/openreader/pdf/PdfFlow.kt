package com.openreader.pdf

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openreader.R
import com.openreader.ReadingProfile
import com.openreader.readingFamily
import com.openreader.uiString
import com.openreader.ui.ReaderBottomBar
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlinx.coroutines.*

internal fun joinProseLines(source: String) = source.replace(
    Regex("""(?<=[\p{L},])\r?\n(?=\p{Ll})"""), " "
)

@Composable
internal fun PdfFlow(file: File, document: String?, page: Int, count: Int,
                     close: () -> Unit, go: (Int) -> Unit, initial: String? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("openreader", Context.MODE_PRIVATE) }
    val pdf = remember { context.getSharedPreferences("pdf_progress", Context.MODE_PRIVATE) }
    val profile = remember { ReadingProfile.load(prefs, null) }
    val style = profile.style
    val font = readingFamily(profile.font, prefs.getString("custom_reader_font_path", "").orEmpty())
    var size by remember { mutableFloatStateOf(pdf.getFloat("flow_size",profile.size).coerceIn(12f,32f)) }
    var join by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf(true) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = style.background, contentColor = style.foreground) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(close, Modifier.weight(1f).testTag("pdfOriginal")) { Text(uiString(R.string.pdf_original)) }
                    for (step in listOf(-1,1)) TextButton({
                        size = (size + step).coerceIn(12f,32f)
                        pdf.edit().putFloat("flow_size",size).apply()
                    }, enabled = size + step in 12f..32f) { Text(if (step < 0) "A−" else "A+") }
                }
                key(page) {
                    var raw by remember { mutableStateOf(initial) }
                    var error by remember { mutableStateOf(false) }
                    var attempted by remember { mutableStateOf(false) }
                    var recognized by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()
                    var task by remember { mutableStateOf<Job?>(null) }
                    LaunchedEffect(file,page) {
                        if (raw == null) try {
                            raw = withContext(Dispatchers.IO) {
                                openTextPdf(context,file).use { doc ->
                                    check(doc.currentAccessPermission.canExtractContent())
                                    PDFTextStripper().apply {
                                        startPage = page+1
                                        endPage = page+1
                                    }.getText(doc).trim().also { require(it.length <= 200000) }
                                }
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = true }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val value = raw
                        when {
                            notice -> Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                                Text(uiString(R.string.pdf_flow_note))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(join, { join = it })
                                    Text(uiString(R.string.pdf_join))
                                }
                                Button({ notice = false }, Modifier.testTag("pdfRead")) { Text(uiString(R.string.pdf_flow)) }
                            }
                            error -> Text(uiString(R.string.act_protected),Modifier.padding(16.dp))
                            value == null -> Text(uiString(R.string.rc_loading),Modifier.padding(16.dp))
                            value.isBlank() -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                                val installed = russianModel(context).isFile
                                if (attempted) Text(uiString(R.string.scan_failed))
                                if (task != null) {
                                    Text(uiString(R.string.rc_loading))
                                    TextButton({ task?.cancel(); task = null }) { Text(uiString(R.string.ui_cancel)) }
                                } else for (ru in listOf(false,true)) {
                                    TextButton({
                                        attempted = false
                                        task = scope.launch {
                                            try {
                                                raw = scanPage(context,file,page,ru,ru && !installed)
                                                recognized = true
                                            } catch (e: CancellationException) { throw e }
                                            catch (_: Exception) { raw = "" }
                                            attempted = true
                                            task = null
                                        }
                                    }) { Text(uiString(if (!ru) R.string.scan_latin else if (installed) R.string.ocr_ru else R.string.ocr_install)) }
                                }
                            }
                            else -> {
                                val shown = remember(value,join) { if (join) joinProseLines(value) else value }
                                val slot = document?.let { "flowScroll_${it}_${page}_${size}_$join" }
                                val scroll = rememberScrollState(if (slot == null) 0 else pdf.getInt(slot,0))
                                DisposableEffect(scroll,slot) {
                                    onDispose { if (slot != null) pdf.edit().putInt(slot,scroll.value).apply() }
                                }
                                Column(Modifier.fillMaxSize().padding(style.padding).verticalScroll(scroll)) {
                                    if (recognized) Text(uiString(R.string.scan_result))
                                    SelectionContainer {
                                        Text(shown, Modifier.fillMaxWidth().testTag("pdfText"),
                                            fontFamily = font, fontSize = size.sp, lineHeight = (size*profile.spacing).sp,
                                            textAlign = when (profile.alignment) {
                                                "center" -> TextAlign.Center
                                                "end" -> TextAlign.End
                                                "start" -> TextAlign.Start
                                                else -> TextAlign.Justify
                                            }, style = LocalTextStyle.current.copy(textIndent = TextIndent(
                                                if (profile.indentEnabled) profile.indent.sp else 0.sp)))
                                    }
                                }
                            }
                        }
                    }
                    if (!notice) ReaderBottomBar(page,count,{go(page-1)},{go(page+1)},go)
                }
            }
        }
    }
}
