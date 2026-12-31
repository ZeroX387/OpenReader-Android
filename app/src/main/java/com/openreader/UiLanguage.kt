package com.openreader

import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

private val LocalStrings = compositionLocalOf<Resources?> { null }

@Composable
internal fun UiLanguage(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val prefs = remember(context) { context.getSharedPreferences("openreader", 0) }
    var language by remember { mutableStateOf(prefs.getString("language", "system")) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "language") language = p.getString(key, "system")
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val strings = remember(config, language) {
        val locale = when (language) {
            "ru" -> Locale.forLanguageTag("ru")
            "en" -> Locale.ENGLISH
            "es", "de", "fr", "zh", "ja" -> Locale.forLanguageTag(language ?: "en")
            else -> config.locales[0]
        }
        context.createConfigurationContext(Configuration(config).apply { setLocale(locale) }).resources
    }
    CompositionLocalProvider(LocalStrings provides strings, content = content)
}

@Composable
internal fun uiResources(): Resources = LocalStrings.current ?: LocalContext.current.resources

@Composable
internal fun uiString(id: Int): String = (LocalStrings.current ?: LocalContext.current.resources).getString(id)

@Composable
internal fun bookCount(count: Int): String =
    (LocalStrings.current ?: LocalContext.current.resources).getQuantityString(R.plurals.books_count, count, count)

// Older parsers report diagnostics in several languages. Never show raw paths, XML or stack traces.
internal fun importProblem(resources: Resources, cause: Throwable): String {
    val detail = cause.message.orEmpty().lowercase(Locale.ROOT)
    val id = when {
        cause is WebPageInsteadOfWord -> R.string.word_web
        cause is OutOfMemoryError -> R.string.rc_oom
        cause is kotlinx.coroutines.TimeoutCancellationException -> R.string.rc_time
        cause is SecurityException || cause is java.io.FileNotFoundException -> R.string.rc_access
        cause is StackOverflowError -> R.string.rc_structure
        "worddocument" in detail -> R.string.rc_doc_missing
        "до версии 97" in detail -> R.string.rc_doc_old
        "зашифр" in detail || "encrypted" in detail || "защищ" in detail -> R.string.rc_protected
        "слишком больш" in detail || "слишком много" in detail || "exceed" in detail ||
            "лимит" in detail || "limit" in detail || "превыш" in detail -> R.string.rc_size
        "zip" in detail && ("word" in detail || "docx" in detail) -> R.string.rc_doc_zip
        "не поддерживается" in detail -> R.string.rc_unsupported
        "не найден текст" in detail || "не найден основной" in detail || "пуст." in detail ||
            "no readable" in detail || "не найдены читаемые" in detail -> R.string.rc_empty
        "структур" in detail || "spine" in detail || "manifest" in detail || "поврежд" in detail -> R.string.rc_structure
        else -> R.string.rc_file
    }
    return resources.getString(id)
}

internal fun android.content.Context.readerLabels(): Resources {
    val tag = getSharedPreferences("openreader", 0).getString("language", "system")
    if (tag == null || tag == "system") return resources
    return createConfigurationContext(Configuration(resources.configuration).apply {
        setLocale(Locale.forLanguageTag(tag))
    }).resources
}
