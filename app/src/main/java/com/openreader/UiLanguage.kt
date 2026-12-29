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
