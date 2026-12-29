package com.openreader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

internal data class ScannedBook(
    val uri: String,
    val title: String,
    val format: String
)

internal data class BookScanResult(
    val books: List<ScannedBook>,
    val depthLimitReached: Boolean,
    val bookLimitReached: Boolean,
    val inaccessibleFolderCount: Int
)

private const val MAX_SCAN_DEPTH = 12
private const val MAX_SCANNED_BOOKS = 10_000

internal fun scanBookFolders(context: Context, treeUris: Set<String>): List<ScannedBook> =
    scanBookFoldersDetailed(context, treeUris).books

internal fun describeScanWarnings(result: BookScanResult): List<String> = buildList {
    if (result.depthLimitReached) add("достигнут лимит глубины 12 уровней")
    if (result.bookLimitReached) add("достигнут лимит 10 000 книг")
    if (result.inaccessibleFolderCount > 0) {
        add("не удалось прочитать папок: ${result.inaccessibleFolderCount}")
    }
}

internal val supportedBookFormats = mapOf(
        "txt" to "txt", "fb2" to "fb2", "epub" to "epub",
        "pdf" to "pdf", "doc" to "doc", "docx" to "docx", "rtf" to "rtf",
        "mobi" to "mobi", "prc" to "mobi", "azw" to "azw3", "azw3" to "azw3"
    )

internal fun scanBookFoldersDetailed(
    context: Context, treeUris: Set<String>, progress: (Int, Int) -> Unit = { _, _ -> }
): BookScanResult {
    val resolver = context.contentResolver
    val found = linkedMapOf<String, ScannedBook>()
    val visited = HashSet<String>()
    var depthLimitReached = false
    var bookLimitReached = false
    var inaccessibleFolderCount = 0

    var checked = 0
    fun walk(treeUri: Uri, parentId: String, depth: Int) {
        if (depth > MAX_SCAN_DEPTH) {
            depthLimitReached = true
            return
        }
        if (found.size >= MAX_SCANNED_BOOKS) {
            bookLimitReached = true
            return
        }

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val cursor = try {
            resolver.query(childrenUri, columns, null, null, null)
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            if (com.openreader.BuildConfig.DEBUG) android.util.Log.w("OpenReaderScanner", "Failed to query a selected folder: ${error.javaClass.simpleName}")
            inaccessibleFolderCount++
            return
        }
        if (cursor == null) {
            if (com.openreader.BuildConfig.DEBUG) android.util.Log.w("OpenReaderScanner", "ContentResolver returned a null folder cursor")
            inaccessibleFolderCount++
            return
        }

        cursor.use {
            val idColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            if (idColumn < 0 || nameColumn < 0) {
                if (com.openreader.BuildConfig.DEBUG) android.util.Log.w("OpenReaderScanner", "Folder cursor is missing required columns")
                inaccessibleFolderCount++
                return
            }
            while (cursor.moveToNext()) {
                progress(++checked, found.size)
                if (found.size >= MAX_SCANNED_BOOKS) {
                    bookLimitReached = true
                    break
                }
                val documentId = cursor.getString(idColumn) ?: continue
                val name = cursor.getString(nameColumn)?.trim().orEmpty()
                if (name.isBlank() || name.startsWith(".")) continue
                val mime = if (mimeColumn >= 0) cursor.getString(mimeColumn).orEmpty() else ""
                val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (skipSharedDirectory(name, parentId.substringAfterLast('/').substringAfterLast(':'))) continue
                    if (depth >= MAX_SCAN_DEPTH) {
                        depthLimitReached = true
                    } else if (visited.add("${treeUri.authority}:$documentId")) {
                        walk(treeUri, documentId, depth + 1)
                    }
                } else {
                    val extension = name.substringAfterLast('.', "").lowercase()
                    val format = extraFormat(name, mime) ?: supportedBookFormats[extension] ?: continue
                    val key = documentUri.toString()
                    found.putIfAbsent(key, ScannedBook(key, name.substringBeforeLast('.').ifBlank { name }, format))
                }
            }
        }
    }

    treeUris.forEach { raw ->
        try {
            val treeUri = Uri.parse(raw)
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            if (rootId.substringAfter(':').lowercase().let { path ->
                listOf("android/data", "android/obb", "android/sandbox").any { path == it || path.startsWith("$it/") }
            }) return@forEach
            walk(treeUri, rootId, 0)
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            if (com.openreader.BuildConfig.DEBUG) android.util.Log.w("OpenReaderScanner", "Failed to access a selected folder: ${error.javaClass.simpleName}")
            inaccessibleFolderCount++
        }
    }
    return BookScanResult(
        books = found.values.toList(),
        depthLimitReached = depthLimitReached,
        bookLimitReached = bookLimitReached,
        inaccessibleFolderCount = inaccessibleFolderCount
    )
}
