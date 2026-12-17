package com.openreader

import android.os.Trace

/** Small named trace sections for Android Studio System Trace profiling. */
internal inline fun <T> traceReaderSection(name: String, block: () -> T): T {
    Trace.beginSection(name.take(120))
    return try {
        block()
    } finally {
        Trace.endSection()
    }
}
