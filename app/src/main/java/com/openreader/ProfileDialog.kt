package com.openreader

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

@Composable
internal fun ProfileDialog(
    prefs: SharedPreferences, current: ReadingProfile, fontPath: String,
    close: () -> Unit, applyProfile: (ReadingProfile) -> Unit
) {
    var draft by remember { mutableStateOf(current) }
    val style = draft.style
    fun update(value: PageStyle) { draft = draft.copy(style = value) }
    var saveSlot by remember { mutableStateOf<Int?>(null) }
    var editPaper by remember { mutableStateOf(true) }
    var editColors by remember { mutableStateOf(false) }
    val names = remember { mutableStateListOf(*Array(3) { prefs.getString("profile.$it.name", null) }) }
    val scroll = rememberScrollState()
    var reveal by remember { mutableIntStateOf(0) }
    LaunchedEffect(reveal) { if (reveal > 0) scroll.scrollTo(0) }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = close, modifier = Modifier.testTag("profileCancel")) {
                        Text(uiString(R.string.ui_cancel))
                    }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { applyProfile(draft) }, enabled = style.readable,
                        modifier = Modifier.testTag("profileApply")) { Text(uiString(R.string.profile_apply)) }
                }
                Column(Modifier.weight(1f).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(uiString(R.string.profiles), style = MaterialTheme.typography.headlineSmall)
                    Text(uiString(R.string.ui_preview), style = MaterialTheme.typography.labelLarge)
                    Text(uiString(R.string.rc_example), color = style.foreground,
                        modifier = Modifier.fillMaxWidth().background(style.background).padding(style.padding),
                        fontFamily = readingFamily(draft.font, fontPath), fontSize = draft.size.sp,
                        lineHeight = (draft.size * draft.spacing).sp,
                        style = LocalTextStyle.current.copy(textIndent = TextIndent(if (draft.indentEnabled) draft.indent.sp else 0.sp)),
                        textAlign = when (draft.alignment) {
                            "end" -> TextAlign.End
                            "center" -> TextAlign.Center
                            "start" -> TextAlign.Start
                            else -> TextAlign.Justify
                        })
                    TextButton(onClick = { draft = ReadingProfile(); editColors = false; reveal++ },
                        modifier = Modifier.testTag("profileReset")) { Text(uiString(R.string.profile_reset)) }
                    HorizontalDivider()
                    Text(uiString(R.string.profile_margins), style = MaterialTheme.typography.titleMedium)
                    MarginSlider(R.string.rc_left, style.left, "marginLeft") { update(style.copy(left = it)) }
                    MarginSlider(R.string.rc_right, style.right, "marginRight") { update(style.copy(right = it)) }
                    MarginSlider(R.string.profile_top, style.top, "marginTop") { update(style.copy(top = it)) }
                    MarginSlider(R.string.profile_bottom, style.bottom, "marginBottom") { update(style.copy(bottom = it)) }
                    Row(Modifier.fillMaxWidth().testTag("profileProgress").toggleable(style.progress, role = Role.Switch) {
                        update(style.copy(progress = it))
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Text(uiString(R.string.profile_progress), Modifier.weight(1f))
                        Switch(style.progress, onCheckedChange = null)
                    }
                    HorizontalDivider()
                    OutlinedButton(onClick = { editColors = !editColors }, modifier = Modifier.testTag("editColors")) {
                        Text(uiString(R.string.profile_colors))
                    }
                    if (editColors) {
                        Row {
                            FilterChip(editPaper, { editPaper = true }, { Text(uiString(R.string.rc_paper)) })
                            Spacer(Modifier.width(8.dp))
                            FilterChip(!editPaper, { editPaper = false }, { Text(uiString(R.string.profile_ink)) })
                        }
                        val rgb = if (editPaper) style.paperRgb else style.inkRgb
                        Text("#%06X".format(rgb), Modifier.fillMaxWidth().background(style.background)
                            .padding(12.dp), color = style.foreground, style = MaterialTheme.typography.titleLarge)
                        listOf("R", "G", "B").forEachIndexed { i, label ->
                            val shift = (2 - i) * 8
                            val value = (rgb shr shift) and 255
                            Text("$label  $value")
                            Slider(value.toFloat(), { level ->
                                val result = (rgb and (255 shl shift).inv()) or (level.roundToInt() shl shift)
                                update(if (editPaper) style.copy(paper = result) else style.copy(ink = result))
                            }, valueRange = 0f..255f, modifier = Modifier.testTag("channel$label"))
                        }
                        TextButton(onClick = { update(style.copy(paper = null, ink = null)) }) {
                            Text(uiString(R.string.profile_palette))
                        }
                    }
                    Text(uiString(R.string.profile_contrast) + " " + "%.2f".format(style.contrast) +
                        " / " + if (monochrome) "7.0" else "4.5",
                        color = if (style.readable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                    if (!style.readable) Text(uiString(R.string.profile_low), color = MaterialTheme.colorScheme.error)
                    HorizontalDivider()
                    Text(uiString(R.string.profile_help), style = MaterialTheme.typography.bodyMedium)
                    names.forEachIndexed { i, name ->
                        Text(name ?: (uiString(R.string.profile_slot) + " " + (i + 1)), style = MaterialTheme.typography.titleMedium)
                        Row {
                            TextButton(onClick = { saveSlot = i }, enabled = style.readable,
                                modifier = Modifier.weight(1f).testTag("profileSave$i")) { Text(uiString(R.string.ui_save)) }
                            TextButton(enabled = name != null, onClick = {
                                draft = ReadingProfile.load(prefs, i)
                                reveal++
                            }, modifier = Modifier.weight(1f).testTag("profileLoad$i")) { Text(uiString(R.string.profile_load)) }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
        saveSlot?.let { i ->
            var name by remember(i) { mutableStateOf(names[i].orEmpty()) }
            AlertDialog(onDismissRequest = { saveSlot = null }, title = {
                Text(uiString(if (names[i] == null) R.string.profile_slot else R.string.profile_replace))
            }, text = {
                OutlinedTextField(name, { name = it.take(40) }, singleLine = true,
                    label = { Text(uiString(R.string.ui_title)) }, modifier = Modifier.testTag("profileName"))
            }, confirmButton = {
                TextButton(enabled = name.isNotBlank(), modifier = Modifier.testTag("profileConfirm"), onClick = {
                    draft.write(prefs, i, name.trim())
                    names[i] = name.trim()
                    saveSlot = null
                }) { Text(uiString(R.string.ui_save)) }
            }, dismissButton = { TextButton(onClick = { saveSlot = null }) { Text(uiString(R.string.ui_cancel)) } })
        }
    }
}

@Composable
private fun MarginSlider(label: Int, value: Int, tag: String, change: (Int) -> Unit) {
    Text(uiString(label) + "  $value dp")
    Slider(value.toFloat(), { change(it.roundToInt()) }, valueRange = 0f..56f,
        modifier = Modifier.testTag(tag))
}
