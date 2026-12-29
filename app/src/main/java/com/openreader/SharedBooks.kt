package com.openreader

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import java.io.File

internal fun hasSharedAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

@Suppress("DEPRECATION")
internal fun sharedVolumes(context: Context): Map<String, File> {
    if (Build.VERSION.SDK_INT >= 30) {
        return context.getSystemService(StorageManager::class.java)!!.storageVolumes.mapNotNull { volume ->
            val root = volume.directory ?: return@mapNotNull null
            (if (volume.isPrimary) "primary" else volume.uuid ?: root.name) to root
        }.toMap()
    }
    val primary = Environment.getExternalStorageDirectory()
    // Before API 30 the framework exposes a per-volume app directory, not getDirectory().
    val secondary = context.getExternalFilesDirs(null).filterNotNull().mapNotNull {
        val suffix = "/Android/data/${context.packageName}/files"
        if (!it.path.endsWith(suffix)) return@mapNotNull null
        val root = File(it.path.removeSuffix(suffix))
        if (root == primary) null else root.name to root
    }
    return secondary.toMap() + ("primary" to primary)
}

internal fun skipSharedDirectory(name: String, parent: String): Boolean =
    name.startsWith(".") || name.lowercase() in setOf("lost.dir", "thumbnails", "cache") ||
        (parent.equals("android", true) && name.lowercase() in setOf("data", "obb", "sandbox"))

internal fun walkSharedBooks(
    roots: Collection<File>, granted: Boolean, progress: (Int, Int) -> Unit,
    uriFor: (File) -> String
): BookScanResult {
    require(granted) { "Нет доступа. Выберите папку вручную." }
    val found = linkedMapOf<String, ScannedBook>()
    var skipped = 0
    var checked = 0
    val stack = java.util.ArrayDeque<File>()
    roots.distinct().forEach { stack.add(it) }
    val visited = hashSetOf<String>()
    while (stack.isNotEmpty()) {
        progress(checked, found.size)
        val dir = stack.removeLast()
        val files = try {
            if (!visited.add(dir.canonicalPath)) continue
            dir.listFiles()
        } catch (_: java.io.IOException) { null } catch (_: SecurityException) { null }
        if (files == null) { skipped++; continue }
        for (file in files) {
            progress(++checked, found.size)
            if (file.name.startsWith(".")) continue
            try {
                // Never follow symlinks, including links into inaccessible trees.
                if (file.canonicalFile != file.absoluteFile) continue
                if (file.isDirectory) {
                    if (!skipSharedDirectory(file.name, dir.name)) stack.add(file)
                    continue
                }
                val format = extraFormat(file.name) ?: supportedBookFormats[file.extension.lowercase()] ?: continue
                if (!file.isFile || !file.canRead()) continue
                val uri = uriFor(file)
                found.putIfAbsent(uri, ScannedBook(uri, file.nameWithoutExtension, format))
            } catch (_: SecurityException) { skipped++ } catch (_: java.io.IOException) { skipped++ }
        }
    }
    return BookScanResult(found.values.toList(), false, false, skipped)
}

internal fun bookIdentity(raw: String, roots: Map<String, File>): String {
    val uri = Uri.parse(raw)
    if (uri.scheme == "file") return uri.path ?: raw
    val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return raw
    if (uri.authority == "com.android.externalstorage.documents") {
        val root = roots.entries.firstOrNull { it.key.equals(id.substringBefore(':'), true) }?.value
        if (root != null) return File(root, id.substringAfter(':')).path
    }
    return "${uri.authority}:$id"
}
