package com.openreader.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.sqrt

private val scanLock = Mutex()

/** One local OCR request at a time. An in-flight native call can finish after dismissal. */
internal suspend fun scanPage(context: Context, file: File, index: Int, russian: Boolean = false, download: Boolean = false): String = withContext(Dispatchers.IO) {
    openTextPdf(context, file).use { doc ->
        check(doc.currentAccessPermission.canExtractContent())
        ensureActive()
        if (russian) prepareRussianModel(context, download)
        withScanRenderer(file) { renderer -> recognizePermittedPage(context,renderer,index,russian,doc) }
    }
}

internal suspend fun <T> withScanRenderer(file: File, block: suspend (PdfRenderer) -> T): T =
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { renderer -> block(renderer) }
    }

internal suspend fun recognizePermittedPage(context: Context, renderer: PdfRenderer, index: Int,
        russian: Boolean, doc: com.tom_roush.pdfbox.pdmodel.PDDocument): String = scanLock.withLock {
    check(doc.currentAccessPermission.canExtractContent())
    renderer.openPage(index).use { page ->
        val w = page.width.toDouble()
        val h = page.height.toDouble()
        require(w > 0 && h > 0)
        val scale = minOf(2048 / maxOf(w, h), sqrt(1_600_000 / (w * h)))
        val image = Bitmap.createBitmap((w * scale).toInt().coerceAtLeast(1),
            (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(Color.WHITE)
            page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            currentCoroutineContext().ensureActive()
            if (russian) return@withLock recognizeRussian(context, image)
            val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val result = Tasks.await(reader.process(InputImage.fromBitmap(image, 0)))
                currentCoroutineContext().ensureActive()
                result.text.trim()
            } finally { reader.close() }
        } finally { image.recycle() }
    }
}
