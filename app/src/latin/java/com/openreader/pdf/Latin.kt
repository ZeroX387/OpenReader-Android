package com.openreader.pdf

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

internal suspend fun latin(context: Context, image: Bitmap): String {
            com.openreader.GoogleSession.initialize(context)
            val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            return try {
                val result = Tasks.await(reader.process(InputImage.fromBitmap(image, 0)))
                currentCoroutineContext().ensureActive()
                result.text.trim()
            } finally { reader.close() }
}
