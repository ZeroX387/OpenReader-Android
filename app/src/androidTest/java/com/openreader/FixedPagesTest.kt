package com.openreader

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.openreader.pdf.*
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class FixedPagesTest {
    @Test fun comicOrderAndBoundedDecode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val archive = File.createTempFile("comic", ".cbz", context.cacheDir)
        try {
            ZipOutputStream(archive.outputStream()).use { zip ->
                for ((n, color) in listOf(10 to Color.RED, 2 to Color.BLUE)) {
                    zip.putNextEntry(ZipEntry("pages/$n.png"))
                    val bitmap = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(color)
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip))
                    zip.closeEntry()
                }
            }
            ComicArchive(archive).use {
                assertEquals(2, it.count)
                assertEquals(Color.BLUE, it.render(0).getPixel(5, 5))
                assertEquals(Color.RED, it.render(1).getPixel(5, 5))
            }
        } finally { archive.delete() }
    }
}
