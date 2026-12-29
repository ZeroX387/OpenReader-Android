package com.openreader

import android.content.*
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

// A receiver gets a temporary, read-only URI grant for one explicitly shared file.
// No filesystem path from the incoming request is ever resolved.
class BookShareProvider : ContentProvider() {
    override fun onCreate() = true
    private fun shared(uri: Uri): File {
        val path = context!!.getSharedPreferences("shared_books", 0)
            .getString(uri.lastPathSegment ?: throw FileNotFoundException(), null)
            ?: throw FileNotFoundException()
        val file = File(path)
        if (!file.isFile || file.canonicalFile != file.absoluteFile) throw FileNotFoundException()
        return file
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        return ParcelFileDescriptor.open(shared(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun getType(uri: Uri) = android.webkit.MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(shared(uri).extension.lowercase()) ?: "application/octet-stream"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor {
        val file = shared(uri)
        val columns = projection?.toList() ?: listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns.toTypedArray()).apply {
            addRow(columns.map { when (it) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            } })
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}

internal fun shareBook(context: Context, book: LocalBook) {
    val source = Uri.parse(book.uri)
    val shared = if (source.scheme == "file") {
        val file = File(requireNotNull(source.path))
        require(file.canRead() && file.isFile && file.absoluteFile == file.canonicalFile)
        val token = java.util.UUID.randomUUID().toString()
        context.getSharedPreferences("shared_books", 0).edit().putString(token, file.path).apply()
        Uri.parse("content://${context.packageName}.bookshare/$token")
    } else source
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = context.contentResolver.getType(shared) ?: "application/octet-stream"
        putExtra(Intent.EXTRA_STREAM, shared)
        clipData = ClipData.newRawUri("OpenReader", shared)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, context.readerLabels().getString(R.string.ui_share_file)))
}
