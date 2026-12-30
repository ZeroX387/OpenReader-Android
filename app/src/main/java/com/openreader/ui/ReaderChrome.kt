package com.openreader.ui

import com.openreader.R
import com.openreader.uiString
import com.openreader.PAGE_KEYS
import com.openreader.REVERSE_PAGE_KEYS
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily

/** Shared visual chrome for every OpenReader format. */
@Composable
fun ReaderTopBar(
    title: String,
    fontSize: Float,
    textAlignment: String = "justify",
    onAlignmentChange: (String) -> Unit = {},
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onQuotes: () -> Unit,
    onTranslate: (() -> Unit)? = null,
    onDecreaseText: () -> Unit,
    onSettings: () -> Unit,
    onIncreaseText: () -> Unit,
    modifier: Modifier = Modifier,
    showTextSizeControls: Boolean = true,
    showQuotesAction: Boolean = true,
    onSearch: (() -> Unit)? = null,
    onEditWord: ((String) -> Unit)? = null,
    correctionMenuOpen: Boolean = false,
    onCorrectionMenuChange: (Boolean) -> Unit = {},
    onContents: (() -> Unit)? = null,
    english: Boolean = false
) {
    fun label(ru: String, en: String) = if (english) en else ru
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints {
            val compact = showQuotesAction && maxWidth < 440.dp
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = com.openreader.uiString(com.openreader.R.string.nav_back))
                    }
                    Text(
                        text = title,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (onEditWord != null) {
                        Box {
                            IconButton(onClick = { onCorrectionMenuChange(true) }) {
                                Icon(Icons.Outlined.Edit, contentDescription = com.openreader.uiString(com.openreader.R.string.nav_correct))
                            }
                            DropdownMenu(
                                expanded = correctionMenuOpen,
                                onDismissRequest = { onCorrectionMenuChange(false) }
                            ) {
                                DropdownMenuItem(
                                    leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                    text = {
                                        Column {
                                            Text(uiString(R.string.rc_local_edit))
                                            Text(uiString(R.string.rc_selected_only),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    },
                                    onClick = { onEditWord("local") }
                                )
                                DropdownMenuItem(
                                    leadingIcon = { Icon(Icons.Outlined.FindReplace, null) },
                                    text = {
                                        Column {
                                            Text(uiString(R.string.rc_global_edit))
                                            Text(uiString(R.string.rc_all_matches),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    },
                                    onClick = { onEditWord("global") }
                                )
                            }
                        }
                    }
                    IconButton(onClick = onBookmark) {
                        Icon(Icons.Outlined.BookmarkBorder, contentDescription = com.openreader.uiString(com.openreader.R.string.nav_bookmark))
                    }
                    if (!compact && onSearch != null) IconButton(onClick = onSearch) {
                        Icon(Icons.Outlined.Search, contentDescription = com.openreader.uiString(com.openreader.R.string.nav_search))
                    }
                    if (onContents != null) IconButton(onClick = onContents) {
                        Icon(Icons.Outlined.FormatListBulleted, contentDescription = com.openreader.uiString(com.openreader.R.string.nav_contents))
                    }
                    if (showQuotesAction) {
                        var menuOpen by remember { androidx.compose.runtime.mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = com.openreader.uiString(com.openreader.R.string.nav_more))
                            }
                            androidx.compose.material3.DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false }
                            ) {
                                if (compact && onSearch != null) DropdownMenuItem(
                                    text = { Text(uiString(R.string.nav_search)) },
                                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                                    onClick = { menuOpen = false; onSearch() }
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(com.openreader.uiString(com.openreader.R.string.nav_quotes)) },
                                    leadingIcon = { Icon(Icons.Outlined.FormatQuote, null) },
                                    onClick = { menuOpen = false; onQuotes() }
                                )
                                onTranslate?.let { action ->
                                    DropdownMenuItem(text = { Text(com.openreader.uiString(com.openreader.R.string.nav_translate)) },
                                        onClick = { menuOpen = false; action() })
                                }
                            }
                        }
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = com.openreader.uiString(com.openreader.R.string.ui_settings))
                    }
                }
                if (showTextSizeControls) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val alignmentMenuExpanded = remember { androidx.compose.runtime.mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { alignmentMenuExpanded.value = true }) {
                                val (icon, labelId) = when (textAlignment) {
                                    "start" -> Icons.Outlined.FormatAlignLeft to R.string.rc_left
                                    "center" -> Icons.Outlined.FormatAlignCenter to R.string.rc_center
                                    "end" -> Icons.Outlined.FormatAlignRight to R.string.rc_right
                                    else -> Icons.Outlined.FormatAlignJustify to R.string.rc_justify
                                }
                                Icon(icon, uiString(labelId))
                            }
                            androidx.compose.material3.DropdownMenu(
                                expanded = alignmentMenuExpanded.value,
                                onDismissRequest = { alignmentMenuExpanded.value = false }
                            ) {
                                listOf(
                                    "start" to uiString(R.string.rc_left),
                                    "center" to uiString(R.string.rc_center),
                                    "end" to uiString(R.string.rc_right),
                                    "justify" to uiString(R.string.rc_justify)
                                ).forEach { (value, label) ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(label) },
                                        onClick = {
                                            onAlignmentChange(value)
                                            alignmentMenuExpanded.value = false
                                        }
                                    )
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = onDecreaseText) { Text("A−") }
                            Text(
                                text = fontSize.toInt().toString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = onIncreaseText) { Text("A+") }
                        }
                    }
                }
            }
        }
    }
}

/** Shared page navigation for reflowable and fixed-layout readers. */
@Composable
fun ReaderBottomBar(
    pageIndex: Int,
    pageCount: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
    english: Boolean = false
) {
    val safeCount = pageCount.coerceAtLeast(0)
    val safeIndex = if (safeCount > 0) pageIndex.coerceIn(0, safeCount - 1) else 0
    val sliderValue = remember(safeIndex, safeCount) { mutableFloatStateOf(safeIndex.toFloat()) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth.value < 376f * androidx.compose.ui.platform.LocalDensity.current.fontScale
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (compact) {
                        IconButton(onClick = onPrevious, enabled = safeCount > 0 && safeIndex > 0) {
                            Icon(Icons.Outlined.ChevronLeft, contentDescription = uiString(R.string.rc_previous))
                        }
                    } else TextButton(onClick = onPrevious, enabled = safeCount > 0 && safeIndex > 0) {
                        Icon(Icons.Outlined.ChevronLeft, contentDescription = null)
                        Text(uiString(R.string.rc_previous))
                    }
                    Text(
                        if (safeCount > 0) "${safeIndex + 1} / $safeCount" else uiString(R.string.rc_loading),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (compact) {
                        IconButton(onClick = onNext, enabled = safeCount > 0 && safeIndex < safeCount - 1) {
                            Icon(Icons.Outlined.ChevronRight, contentDescription = uiString(R.string.rc_next))
                        }
                    } else TextButton(onClick = onNext, enabled = safeCount > 0 && safeIndex < safeCount - 1) {
                        Text(uiString(R.string.rc_next))
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null)
                    }
                }
            }
            if (safeCount > 1) {
                androidx.compose.material3.Slider(
                    value = sliderValue.floatValue,
                    onValueChange = { sliderValue.floatValue = it },
                    onValueChangeFinished = { onSelectPage(sliderValue.floatValue.toInt().coerceIn(0, safeCount - 1)) },
                    valueRange = 0f..(safeCount - 1).toFloat()
                )
            }
        }
    }
}

@Composable
private fun PageKeySettings() {
    val prefs = LocalContext.current.getSharedPreferences("openreader", 0)
    var enabled by remember { mutableStateOf(prefs.getBoolean(PAGE_KEYS, false)) }
    var reverse by remember { mutableStateOf(prefs.getBoolean(REVERSE_PAGE_KEYS, false)) }
    Row(
        Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch) {
            enabled = it
            prefs.edit().putBoolean(PAGE_KEYS, it).apply()
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(com.openreader.uiString(com.openreader.R.string.ui_turn_pages_with_buttons), Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = null)
    }
    if (enabled) {
        Text(
            if (reverse) uiString(R.string.rc_reverse_keys)
            else uiString(R.string.rc_normal_keys),
            style = MaterialTheme.typography.bodySmall
        )
        Row(
            Modifier.fillMaxWidth().toggleable(reverse, role = Role.Switch) {
                reverse = it
                prefs.edit().putBoolean(REVERSE_PAGE_KEYS, it).apply()
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(com.openreader.uiString(com.openreader.R.string.ui_reverse_direction), Modifier.weight(1f))
            Switch(checked = reverse, onCheckedChange = null)
        }
    }
}

/** Shared appearance controls used by every reader format. */
@Composable
fun ReaderAppearanceSettings(
    readerTheme: String,
    fontSize: Float,
    fontChoice: String = "serif",
    hasCustomFont: Boolean = false,
    customFontPath: String = "",
    onFontChoiceChange: (String) -> Unit = {},
    onChooseCustomFont: () -> Unit = {},
    readerSpacing: Float,
    readerMargin: Float,
    defaultMargin: Float = 52f,
    onThemeChange: (String) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onSpacingChange: (Float) -> Unit,
    onMarginChange: (Float) -> Unit,
    hyphenationEnabled: Boolean = true,
    onHyphenationChange: (Boolean) -> Unit = {},
    paragraphIndentEnabled: Boolean = true,
    paragraphIndent: Float = 12f,
    onParagraphIndentEnabledChange: (Boolean) -> Unit = {},
    onParagraphIndentChange: (Float) -> Unit = {},
    showTypography: Boolean = true
) {
    val pageBackground = when (readerTheme) {
        "dark" -> androidx.compose.ui.graphics.Color(0xFF181818)
        "sepia" -> androidx.compose.ui.graphics.Color(0xFFF1E3C8)
        "light" -> androidx.compose.ui.graphics.Color.White
        else -> androidx.compose.ui.graphics.Color(0xFFFAF7F0)
    }
    val pageInk = if (readerTheme == "dark") androidx.compose.ui.graphics.Color.White
        else androidx.compose.ui.graphics.Color(0xFF242424)

    androidx.compose.foundation.layout.Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PageKeySettings()
        Text(com.openreader.uiString(com.openreader.R.string.ui_page_color), style = MaterialTheme.typography.titleSmall)
        listOf("paper" to uiString(R.string.rc_paper), "light" to uiString(R.string.rc_white), "sepia" to uiString(R.string.rc_sepia), "dark" to uiString(R.string.rc_dark)).forEach { (value, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.RadioButton(
                    selected = readerTheme == value,
                    onClick = { onThemeChange(value) }
                )
                Text(label, modifier = Modifier.weight(1f).then(Modifier.padding(vertical = 4.dp))
                    .background(pageBackground.copy(alpha = if (readerTheme == value) 0.18f else 0f))
                    .padding(4.dp)
                    .clickable { onThemeChange(value) })
            }
        }
        if (showTypography) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    Text(com.openreader.uiString(com.openreader.R.string.ui_hyphenation))
                    Text(
                        uiString(R.string.rc_hyphen),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                androidx.compose.material3.Switch(
                    checked = hyphenationEnabled,
                    onCheckedChange = onHyphenationChange
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(com.openreader.uiString(com.openreader.R.string.ui_paragraph_indent))
                androidx.compose.material3.Switch(
                    checked = paragraphIndentEnabled,
                    onCheckedChange = onParagraphIndentEnabledChange
                )
            }
            if (paragraphIndentEnabled) {
                Text(com.openreader.uiString(com.openreader.R.string.ui_first_line_indent) + ": ${paragraphIndent.toInt()} sp")
                androidx.compose.material3.Slider(
                    value = paragraphIndent,
                    onValueChange = onParagraphIndentChange,
                    valueRange = 8f..32f,
                    steps = 11
                )
            }
            Text(com.openreader.uiString(com.openreader.R.string.ui_text_font))
            val fontMenuExpanded = remember { androidx.compose.runtime.mutableStateOf(false) }
            val fontOptions = listOf(
                "merriweather" to "Merriweather",
                "serif" to "Noto Serif",
                "sans" to "Roboto",
                "sans-condensed" to "Roboto Condensed",
                "sans-light" to "Roboto Light",
                "sans-medium" to "Roboto Medium",
                "sans-black" to "Roboto Black",
                "mono" to "Roboto Mono",
                "casual" to "Casual",
                "cursive" to "Cursive"
            )
            Box {
                androidx.compose.material3.OutlinedButton(onClick = { fontMenuExpanded.value = true }) {
                    Text(
                        fontOptions.firstOrNull { it.first == fontChoice }?.second
                            ?: if (fontChoice == "custom" && hasCustomFont) uiString(R.string.ui_my_font) else "Merriweather"
                    )
                }
                androidx.compose.material3.DropdownMenu(
                    expanded = fontMenuExpanded.value,
                    onDismissRequest = { fontMenuExpanded.value = false }
                ) {
                    fontOptions.forEach { (value, label) ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(label) },
                            onClick = { onFontChoiceChange(value); fontMenuExpanded.value = false }
                        )
                    }
                    if (hasCustomFont) androidx.compose.material3.DropdownMenuItem(
                        text = { Text(com.openreader.uiString(com.openreader.R.string.ui_my_font)) },
                        onClick = { onFontChoiceChange("custom"); fontMenuExpanded.value = false }
                    )
                }
            }
            androidx.compose.material3.TextButton(onClick = onChooseCustomFont) { Text(com.openreader.uiString(com.openreader.R.string.ui_add_font_ttf_otf)) }
            Text(com.openreader.uiString(com.openreader.R.string.ui_font_size) + ": ${fontSize.toInt()} sp")
            androidx.compose.material3.Slider(value = fontSize, onValueChange = onFontSizeChange, valueRange = 12f..32f, steps = 19)
            Text(com.openreader.uiString(com.openreader.R.string.ui_line_spacing) + ": ${String.format(java.util.Locale.US, "%.2f", readerSpacing)}")
            androidx.compose.material3.Slider(value = readerSpacing, onValueChange = onSpacingChange, valueRange = 1.1f..2.0f)
            Text(com.openreader.uiString(com.openreader.R.string.ui_preview), style = MaterialTheme.typography.titleSmall)
            val previewTypeface = when (fontChoice) {
                "merriweather" -> null
                "serif" -> Typeface.create("serif", Typeface.NORMAL)
                "sans" -> Typeface.create("sans-serif", Typeface.NORMAL)
                "sans-condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
                "sans-light" -> Typeface.create("sans-serif-light", Typeface.NORMAL)
                "sans-medium" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
                "sans-black" -> Typeface.create("sans-serif-black", Typeface.NORMAL)
                "mono" -> Typeface.create("monospace", Typeface.NORMAL)
                "casual" -> Typeface.create("casual", Typeface.NORMAL)
                "cursive" -> Typeface.create("cursive", Typeface.NORMAL)
                "custom" -> try { if (customFontPath.isNotBlank()) Typeface.createFromFile(customFontPath) else Typeface.DEFAULT } catch (_: Exception) { Typeface.DEFAULT }
                else -> Typeface.DEFAULT
            }
            Text(
                uiString(R.string.rc_sample),
                fontFamily = if (fontChoice == "merriweather") androidx.compose.ui.text.font.FontFamily(
                    androidx.compose.ui.text.font.Font(R.font.merriweather_regular),
                    androidx.compose.ui.text.font.Font(R.font.merriweather_italic, androidx.compose.ui.text.font.FontWeight.Normal, androidx.compose.ui.text.font.FontStyle.Italic),
                    androidx.compose.ui.text.font.Font(R.font.merriweather_bold, androidx.compose.ui.text.font.FontWeight.Bold),
                    androidx.compose.ui.text.font.Font(R.font.merriweather_bold_italic, androidx.compose.ui.text.font.FontWeight.Bold, androidx.compose.ui.text.font.FontStyle.Italic)
                ) else FontFamily(previewTypeface ?: Typeface.DEFAULT),
                fontSize = fontSize.sp, lineHeight = (fontSize * readerSpacing).sp, color = pageInk,
                modifier = Modifier.fillMaxWidth().background(pageBackground).padding(12.dp)
            )
            androidx.compose.material3.TextButton(onClick = { onFontSizeChange(18f); onSpacingChange(1.2f) }) {
                Text(com.openreader.uiString(com.openreader.R.string.ui_restore_defaults_sp))
            }
            Text(com.openreader.uiString(com.openreader.R.string.ui_page_margins_are_dp_on_the_sides_and_top_and_dp_))
            Text(com.openreader.uiString(com.openreader.R.string.ui_the_same_margins_apply_to_all_reading_formats), style = MaterialTheme.typography.bodySmall)
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxWidth().background(pageBackground).padding(start = 32.dp, top = 32.dp, end = 32.dp, bottom = 16.dp)
            ) {
                Text(
                    uiString(R.string.rc_example),
                    fontSize = 14.sp, color = pageInk, lineHeight = 21.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Justify
                )
            }
        } else {
            Text(
                uiString(R.string.rc_fixed),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
