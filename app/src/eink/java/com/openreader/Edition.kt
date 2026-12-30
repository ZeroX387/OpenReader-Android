package com.openreader

internal const val editionNotice = ""

// Shared call sites are gated by the compile-time flag. No translator is linked.
@androidx.compose.runtime.Composable
internal fun TranslationDialog(english: Boolean, excerpt: String, book: String?, pdf: java.io.File?,
    chapters: List<ReaderChapter> = emptyList(), close: () -> Unit) = Unit
