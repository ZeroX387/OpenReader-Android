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
import com.openreader.bookTextStyle
import com.openreader.styledPage
import androidx.compose.ui.unit.dp

import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openreader.R
import com.openreader.ReaderKeys
import com.openreader.PAGE_KEYS
import com.openreader.REVERSE_PAGE_KEYS
import com.openreader.localScope
import com.openreader.ProfileDialog
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.openreader.ReadingProfile
import com.openreader.readingFamily
import com.openreader.uiString
import com.openreader.ui.ReaderBottomBar

import java.io.File
import kotlinx.coroutines.*

internal fun joinProseLines(source: String) = source.replace(
    Regex("""(?<=[\p{L},])\r?\n(?=\p{Ll})"""), " "
)

@Composable
internal fun PdfFlow(file: File, uri: String, document: String?, page: Int, count: Int,
                     close: () -> Unit, go: (Int) -> Unit, initial: String? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("openreader", Context.MODE_PRIVATE) }
    val pdf = remember { context.getSharedPreferences("pdf_progress", Context.MODE_PRIVATE) }
    val own = remember(uri) { localScope(uri) }
    var personal by remember(uri) { mutableStateOf(prefs.contains(own + "font_size")) }
    var profile by remember(uri) { mutableStateOf(ReadingProfile.load(prefs,null,if (personal) own else "")) }
    var editing by remember { mutableStateOf(false) }
    val style = profile.style
    val fontPath = prefs.getString((if (personal) own else "") + "custom_reader_font_path","").orEmpty()
    val font = readingFamily(profile.font,fontPath)
    val size = profile.size
    fun save(next: ReadingProfile) {
        next.write(prefs,scope = own)
        prefs.edit().putString(own + "custom_reader_font_path",fontPath).apply()
        personal = true
        profile = next
    }
    var join by remember { mutableStateOf(pdf.getBoolean("join_$document",true)) }
    var options by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var book by remember(file) { mutableStateOf<ScanBook?>(null) }
    var cacheError by remember { mutableStateOf(false) }
    LaunchedEffect(file) {
        try { book = ScanBook.forFile(context,file) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { cacheError = true }
    }
    var task by remember(page) { mutableStateOf<Job?>(null) }
    var notice by remember { mutableStateOf(true) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        if (editing) ProfileDialog(prefs,profile,fontPath,{ editing = false }) {
            save(it)
            editing = false
        }
        Surface(Modifier.fillMaxSize(), color = style.background, contentColor = style.foreground) {
            Column(Modifier.safeDrawingPadding()) {
                if (options) book?.let { cache ->
                    OcrOptions(cache,file,page,count,{ options = false },{ revision++ })
                }
                key(page,revision) {
                    var raw by remember { mutableStateOf<String?>(null) }
                    var error by remember { mutableStateOf(false) }
                    var attempted by remember { mutableStateOf(false) }
                    var recognized by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()
                    LaunchedEffect(file,page,book,cacheError,join,notice) {
                        if (notice) return@LaunchedEffect
                        val cache = book
                        if (cache == null && !cacheError) return@LaunchedEffect
                        try {
                            val loaded = withContext(Dispatchers.IO) {
                                openTextPdf(context,file).use { doc ->
                                    val cached = cache?.cached(doc,page)
                                    if (cached != null) cached to true
                                    else (initial?.takeIf { revision == 0 && !join } ?: pageLayer(doc,page,join)) to false
                                }
                            }
                            raw = loaded.first
                            recognized = loaded.second
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = true }
                    }
                    val slot = document?.let { "flowScroll_${it}_${page}_${size}_$join" }
                    val scroll = rememberScrollState(if (slot == null) 0 else pdf.getInt(slot,0))
                    FlowKeys(!notice && !options && !editing && task == null && raw != null) { delta ->
                        val start = scroll.value
                        if (!raw.isNullOrBlank() && (if (delta > 0) scroll.canScrollForward else scroll.canScrollBackward)) {
                            val step = (scroll.viewportSize * .9f).toInt().coerceAtLeast(1)
                            scope.launch { scroll.scrollTo((start + delta * step).coerceIn(0,scroll.maxValue)) }
                        } else if (page + delta in 0 until count) go(page + delta)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val value = raw
                        when {
                            notice -> Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                                Text(uiString(R.string.pdf_flow_note))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(personal, { on ->
                                        if (on) save(profile) else {
                                            val editor = prefs.edit()
                                            prefs.all.keys.filter { it.startsWith(own) }.forEach { editor.remove(it) }
                                            editor.apply()
                                            personal = false
                                            profile = ReadingProfile.load(prefs,null)
                                        }
                                    })
                                    Text(uiString(R.string.personal))
                                }
                                TextButton({ editing = true }) { Text(uiString(R.string.profiles)) }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(join, { join = it; pdf.edit().putBoolean("join_$document",it).apply() })
                                    Text(uiString(R.string.pdf_join))
                                }
                                Button({ notice = false }, Modifier.testTag("pdfRead")) { Text(uiString(R.string.pdf_flow)) }
                            }
                            error -> Text(uiString(R.string.act_protected),Modifier.padding(16.dp))
                            value == null -> Text(uiString(R.string.rc_loading),Modifier.padding(16.dp))
                            value.isBlank() -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                                val installed = russianModel(context).isFile
                                Text(uiString(R.string.pdf_warning))
                                if (attempted || cacheError) Text(uiString(R.string.scan_failed))
                                if (task != null) {
                                    Text(uiString(R.string.rc_loading))
                                    TextButton({ task?.cancel(); task = null }) { Text(uiString(R.string.ui_cancel)) }
                                } else for (ru in listOf(false,true)) {
                                    TextButton({
                                        attempted = false
                                        task = scope.launch {
                                            try {
                                                raw = requireNotNull(book).single(context,file,page,ru,ru && !installed)
                                                recognized = true
                                            } catch (e: CancellationException) { throw e }
                                            catch (_: Exception) { raw = "" }
                                            attempted = true
                                            task = null
                                        }
                                    }) { Text(uiString(if (!ru && com.openreader.BuildConfig.STORE) R.string.store_english else if (!ru) R.string.scan_latin else if (installed) R.string.ocr_ru else R.string.ocr_install)) }
                                }
                            }
                            else -> {
                                val shown = remember(value,join,recognized) { if (join && recognized) joinProseLines(value) else value }
                                DisposableEffect(scroll,slot) {
                                    onDispose { if (slot != null) pdf.edit().putInt(slot,scroll.value).apply() }
                                }
                                Column(Modifier.fillMaxSize().padding(style.padding).verticalScroll(scroll)) {
                                    if (recognized) Text(uiString(R.string.scan_result))
                                    SelectionContainer {
                                        val annotated = remember(shown,profile) {
                                            styledPage(shown, paragraphIndentSp = if (profile.indentEnabled) profile.indent else 0f)
                                        }
                                        Text(annotated, Modifier.fillMaxWidth().testTag("pdfText"), color = style.foreground,
                                            style = bookTextStyle(font,size,profile.spacing,profile.alignment,profile.hyphens))
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(close, Modifier.weight(1f).testTag("pdfOriginal")) { Text(uiString(R.string.pdf_original)) }
                        TextButton({ options = true }, enabled = book != null && task == null, modifier = Modifier.testTag("ocrTools")) { Text("OCR") }
                        for (step in listOf(-1,1)) TextButton({
                            save(profile.copy(size = (size + step).coerceIn(12f,32f)))
                        }, enabled = size + step in 12f..32f) { Text(if (step < 0) "A−" else "A+") }
                    }
                    if (!notice) ReaderBottomBar(page,count,{go(page-1)},{go(page+1)},go)
                }
            }
        }
    }
}

@Composable
private fun OcrOptions(book: ScanBook, file: File, page: Int, count: Int, close: () -> Unit, refresh: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val fail = uiString(R.string.scan_failed)
    val skipped = uiString(R.string.skipped_files)
    val done = uiString(R.string.ui_done)
    val requestGoogle = com.openreader.rememberGoogleRequest()
    fun runAction(block: suspend () -> Unit) {
        if (job != null) return
        status = ""
        job = scope.launch {
            try {
                block()
                if (status.isBlank()) status = done
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = fail }
            finally { job = null; refresh() }
        }
    }
    AlertDialog(onDismissRequest = { if (job == null) close() },
        title = { Text(uiString(R.string.pdf_ocr_options)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            if (status.isNotEmpty()) Text(status)
            if (job != null) {
                Text(uiString(R.string.rc_loading))
                TextButton({ job?.cancel() }) { Text(uiString(R.string.ui_cancel)) }
            } else {
                Text(uiString(R.string.pdf_warning))
                val installed = russianModel(context).isFile
                for (all in listOf(false,true)) {
                    Text(uiString(if (all) R.string.pdf_batch else R.string.pdf_retry),
                        style = MaterialTheme.typography.titleMedium)
                    for (ru in listOf(false,true)) {
                        TextButton({
                            val action: () -> Unit = { runAction {
                                if (all) book.run(context,file,ru,ru && !installed) { i, failures ->
                                    withContext(Dispatchers.Main) { status = "$i / $count · $skipped $failures" }
                                } else if (book.single(context,file,page,ru,ru && !installed).isBlank()) status = fail
                            } }
                            if (ru) action() else requestGoogle(action)
                        },Modifier.testTag("scan-$all-$ru")) {
                            Text(if (ru && !installed) uiString(R.string.ocr_install) else if (ru) "Русский" else uiString(if (com.openreader.BuildConfig.STORE) R.string.store_english else R.string.pdf_latin))
                        }
                    }
                }
                TextButton({ confirmDelete = true }) { Text(uiString(R.string.pdf_clear_ocr)) }
            }
        } },
        confirmButton = { TextButton(close, enabled = job == null) { Text(uiString(R.string.ui_close)) } })
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text(uiString(R.string.pdf_clear_ocr)) },
        confirmButton = { TextButton({ confirmDelete = false; runAction { withContext(Dispatchers.IO) { book.clear() } } }) {
            Text(uiString(R.string.ui_delete))
        } }, dismissButton = { TextButton({ confirmDelete = false }) { Text(uiString(R.string.ui_cancel)) } })
}

// A Compose Dialog owns a separate Android window. Route only the active reading window.
@Composable
private fun FlowKeys(enabled: Boolean, turn: (Int) -> Unit) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val prefs = LocalContext.current.getSharedPreferences("openreader",0)
    val active by rememberUpdatedState(enabled)
    val action by rememberUpdatedState(turn)
    val keys = remember { ReaderKeys() }
    DisposableEffect(window) {
        val previous = window.callback
        val handler = object : android.view.Window.Callback by previous {
            override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                val eligible = active && window.decorView.hasWindowFocus() &&
                    window.currentFocus?.onCheckIsTextEditor() != true &&
                    event.hasNoModifiers() && !event.isCanceled && prefs.getBoolean(PAGE_KEYS,false)
                return keys.route(event.deviceId,event.keyCode,event.action,event.repeatCount,
                    eligible,prefs.getBoolean(REVERSE_PAGE_KEYS,false)) {
                    action(it)
                    true
                } || previous.dispatchKeyEvent(event)
            }
        }
        window.callback = handler
        onDispose { if (window.callback === handler) window.callback = previous }
    }
}
