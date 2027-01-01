package com.openreader

internal fun legalLanguage(locale: String): String = if (locale == "ru") "ru" else "en"

internal fun readLegalDocument(kind: String, language: String, open: (String) -> java.io.InputStream): String {
    require(kind == "terms" || kind == "privacy")
    require(language == "ru" || language == "en")
    return open("legal/${kind}_$language.txt").bufferedReader().use { it.readText() }
}
