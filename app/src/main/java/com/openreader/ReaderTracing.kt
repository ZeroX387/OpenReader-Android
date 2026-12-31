package com.openreader

import android.os.Trace

internal object OpenTiming {
    @Volatile var observer: ((String,Long) -> Unit)? = null
    fun mark(key: String, started: Long) {
        if (BuildConfig.DEBUG) observer?.invoke(key,android.os.SystemClock.elapsedRealtime()-started)
    }
}

/** Small named trace sections for Android Studio System Trace profiling. */
internal fun <T> traceReaderSection(name: String, block: () -> T): T {
    if (!BuildConfig.DEBUG) return block()
    fun recordHeap() {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val runtime = Runtime.getRuntime()
            Trace.setCounter(
                "OR.heap.used.bytes",
                runtime.totalMemory() - runtime.freeMemory()
            )
        }
    }
    val started = android.os.SystemClock.elapsedRealtime()
    recordHeap()
    Trace.beginSection(name.take(120))
    return try {
        block()
    } finally {
        Trace.endSection()
        OpenTiming.mark(name,started)
        recordHeap()
    }
}
