package com.openreader

import android.app.Activity
import android.view.KeyEvent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

internal const val PAGE_KEYS = "reader_page_keys"
internal const val REVERSE_PAGE_KEYS = "reader_reverse_page_keys"

internal fun pageTarget(current: Int, count: Int, delta: Int): Int? =
    (current + delta).takeIf { current in 0 until count && it in 0 until count && it != current }

/** Own the release of a handled press, including when the next PDF page is still rendering. */
internal class ReaderKeys {
    private val pressed = mutableSetOf<Pair<Int, Int>>()

    fun dispatch(activity: Activity, event: KeyEvent, turn: (Int) -> Boolean): Boolean {
        if (direction(event.keyCode) == null) return false
        val prefs = activity.getSharedPreferences("openreader", 0)
        val enabled = prefs.getBoolean(PAGE_KEYS, false) && activity.hasWindowFocus() &&
            !activity.isFinishing && !activity.isDestroyed &&
            activity.currentFocus?.onCheckIsTextEditor() != true &&
            ViewCompat.getRootWindowInsets(activity.window.decorView)
                ?.isVisible(WindowInsetsCompat.Type.ime()) != true
        return route(event.deviceId, event.keyCode, event.action, event.repeatCount,
            enabled && event.hasNoModifiers() && !event.isCanceled,
            prefs.getBoolean(REVERSE_PAGE_KEYS, false), turn)
    }

    private fun direction(code: Int) = when (code) {
        KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_VOLUME_UP -> -1
        KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN -> 1
        else -> null
    }

    internal fun route(
        device: Int, code: Int, action: Int, repeat: Int,
        enabled: Boolean, reverse: Boolean, turn: (Int) -> Boolean
    ): Boolean {
        val delta = direction(code) ?: return false
        val key = device to code
        if (action == KeyEvent.ACTION_UP) return pressed.remove(key)
        if (action != KeyEvent.ACTION_DOWN) return false
        if (repeat > 0) return key in pressed
        pressed.remove(key)
        if (!enabled || !turn(if (reverse) -delta else delta)) return false
        pressed.add(key)
        return true
    }
}
