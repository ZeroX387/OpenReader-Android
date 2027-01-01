package com.openreader

import android.content.Context
import com.google.mlkit.common.MlKit

internal object GoogleSession {
    @Volatile var allowed = false
        private set
    private var initialized = false
    fun allow() { allowed = true }

    @Synchronized fun initialize(context: Context) {
        check(allowed)
        if (!initialized) {
            MlKit.initialize(context.applicationContext)
            initialized = true
        }
    }
}
