package com.openreader.pdf

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*

private const val SIZE = 3_861_738L
private const val HASH = "e16e5e036cce1d9ec2b00063cf8b54472625b9e14d893a169e2b0dedeb4df225"
private const val SOURCE = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/rus.traineddata"

internal fun russianModel(context: Context) = File(context.noBackupFilesDir, "ocr-4.1/tessdata/rus.traineddata")

private suspend fun verify(model: File): Boolean {
    if (!model.isFile || model.length() != SIZE) return false
    val digest = MessageDigest.getInstance("SHA-256")
    model.inputStream().use { input ->
        val buffer = ByteArray(32768)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') } == HASH
}

internal suspend fun installRussianModel(context: Context, source: InputStream) {
    val model = russianModel(context)
    val dir = requireNotNull(model.parentFile)
    dir.mkdirs()
    val tmp = File.createTempFile("model", ".part", dir)
    try {
        tmp.outputStream().use { output ->
            val buffer = ByteArray(32768)
            var bytes = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = source.read(buffer)
                if (n < 0) break
                bytes += n
                check(bytes <= SIZE)
                output.write(buffer, 0, n)
            }
        }
        check(verify(tmp))
        currentCoroutineContext().ensureActive()
        check(tmp.renameTo(model))
    } finally { tmp.delete() }
}

internal suspend fun prepareRussianModel(context: Context, download: Boolean) {
    if (verify(russianModel(context))) return
    check(download)
    val connection = URL(SOURCE).openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        check(connection.responseCode == 200)
        connection.inputStream.use { installRussianModel(context, it) }
    } finally { connection.disconnect() }
}

internal suspend fun recognizeRussian(context: Context, bitmap: Bitmap): String {
    val engine = TessBaseAPI()
    try {
        val dir = requireNotNull(russianModel(context).parentFile?.parentFile)
        check(engine.init(dir.absolutePath, "rus"))
        engine.setImage(bitmap)
        currentCoroutineContext().ensureActive()
        val text = engine.getUTF8Text().orEmpty().trim()
        currentCoroutineContext().ensureActive()
        return text
    } finally { engine.recycle() }
}
