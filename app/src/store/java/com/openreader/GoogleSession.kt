package com.openreader

// Store uses local Tesseract directly.
internal object GoogleSession {
    const val allowed = true
    fun allow() = Unit
}
