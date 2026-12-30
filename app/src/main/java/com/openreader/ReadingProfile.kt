package com.openreader

import android.content.SharedPreferences
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.pow

// Keep the fixed-layout PDF palette and the user's installed font file separate.
internal data class PageStyle(
    val left: Int = 32, val top: Int = 32, val right: Int = 32, val bottom: Int = 16,
    val progress: Boolean = !monochrome,
    val theme: String = "paper",
    val paper: Int? = null, val ink: Int? = null
) {
    val padding get() = PaddingValues(left.dp, top.dp, right.dp, bottom.dp)
    val paperRgb get() = paper ?: when (theme) {
        "dark" -> 0x181818
        "sepia" -> 0xF1E3C8
        "light" -> 0xFFFFFF
        else -> 0xFAF7F0
    }
    val inkRgb get() = ink ?: when (theme) {
        "dark" -> 0xFFFFFF
        "sepia" -> 0x302719
        else -> 0x242424
    }
    val background get() = Color(paperRgb or 0xFF000000.toInt())
    val foreground get() = Color(inkRgb or 0xFF000000.toInt())
    val contrast get() = contrastRatio(paperRgb, inkRgb)
    val readable get() = contrast >= if (monochrome) 7.0 else 4.5

    fun write(editor: SharedPreferences.Editor, prefix: String) {
        editor.putInt(prefix + "left", left).putInt(prefix + "right", right)
            .putInt(prefix + "top", top).putInt(prefix + "bottom", bottom)
            .putBoolean(prefix + "progress", progress).putString(prefix + "palette", theme)
            .putInt(prefix + "paper", paper ?: -1).putInt(prefix + "ink", ink ?: -1)
    }

    companion object {
        fun read(p: SharedPreferences, prefix: String = "flow."): PageStyle {
            fun rgb(key: String) = p.getInt(prefix + key, -1).takeIf { it in 0..0xFFFFFF }
            val preset = p.getString(prefix + "palette", null) ?: p.getString("reader_theme", "paper") ?: "paper"
            val style = PageStyle(
                p.getInt(prefix + "left", 32).coerceIn(0, 56),
                p.getInt(prefix + "top", 32).coerceIn(0, 56),
                p.getInt(prefix + "right", 32).coerceIn(0, 56),
                p.getInt(prefix + "bottom", 16).coerceIn(0, 56),
                p.getBoolean(prefix + "progress", !monochrome), preset, rgb("paper"), rgb("ink"))
            return if (style.readable) style else style.copy(paper = null, ink = null)
        }
    }
}

internal fun contrastRatio(a: Int, b: Int): Double {
    fun channel(v: Int): Double {
        val c = (v and 255) / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    fun luminance(c: Int) = 0.2126 * channel(c shr 16) + 0.7152 * channel(c shr 8) + 0.0722 * channel(c)
    val l = luminance(a)
    val r = luminance(b)
    return (maxOf(l, r) + 0.05) / (minOf(l, r) + 0.05)
}

internal data class ReadingProfile(
    val style: PageStyle = PageStyle(),
    val size: Float = 18f, val font: String = "merriweather", val spacing: Float = 1.2f,
    val alignment: String = "justify", val hyphens: Boolean = true,
    val indentEnabled: Boolean = true, val indent: Float = 12f
) {
    fun write(p: SharedPreferences, slot: Int? = null, name: String = "", scope: String = "") {
        require(style.readable)
        val key = if (slot == null) scope else "profile.$slot."
        val editor = p.edit()
        if (slot != null) editor.putString(key + "name", name)
        style.write(editor, if (slot == null) scope + "flow." else key)
        editor.putFloat(key + "font_size", size).putString(key + "reader_font", font)
            .putFloat(key + "reader_spacing", spacing).putString(key + "text_alignment", alignment)
            .putBoolean(key + "hyphenation_enabled", hyphens)
            .putBoolean(key + "paragraph_indent_enabled", indentEnabled)
            .putFloat(key + "paragraph_indent_sp", indent).apply()
    }

    companion object {
        fun load(p: SharedPreferences, slot: Int?, scope: String = ""): ReadingProfile {
            val k = if (slot == null) scope else "profile.$slot."
            return ReadingProfile(PageStyle.read(p, if (slot == null) scope + "flow." else k), p.getFloat(k + "font_size", 18f).coerceIn(12f, 32f),
                p.getString(k + "reader_font", null) ?: "merriweather",
                p.getFloat(k + "reader_spacing", 1.2f).coerceIn(1.1f, 2f),
                p.getString(k + "text_alignment", null) ?: "justify",
                p.getBoolean(k + "hyphenation_enabled", true),
                p.getBoolean(k + "paragraph_indent_enabled", true),
                p.getFloat(k + "paragraph_indent_sp", 12f).coerceIn(8f, 32f))
        }
    }
}

internal fun localScope(uri: String) = "own." + digestId(uri.byteInputStream()) + "."

internal fun pageAt(starts: List<Int>, position: Int): Int {
    val index = starts.binarySearch(position)
    return if (index >= 0) index else (-index - 2).coerceAtLeast(0)
}
