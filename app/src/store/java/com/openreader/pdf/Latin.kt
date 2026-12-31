package com.openreader.pdf

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.*

import java.io.File
import com.googlecode.tesseract.android.TessBaseAPI

// Called under scanLock. Publish only complete model files.
internal suspend fun latin(context: Context, image: Bitmap): String {
    val root = File(context.noBackupFilesDir,"eng-4.1")
    val model = File(root,"tessdata/eng.traineddata")
    if (!model.isFile) {
        model.parentFile!!.mkdirs()
        val tmp = File(root,"eng.part")
        try {
            context.assets.open("eng.traineddata").use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            }
            currentCoroutineContext().ensureActive()
            check(tmp.renameTo(model))
        } finally { tmp.delete() }
    }
    val engine = TessBaseAPI()
    try {
        check(engine.init(root.absolutePath,"eng"))
        engine.setImage(image)
        val result = engine.getUTF8Text().orEmpty().trim()
        currentCoroutineContext().ensureActive()
        return result
    } finally { engine.recycle() }
}
