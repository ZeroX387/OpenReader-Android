package com.openreader

import androidx.compose.material.icons.outlined.*

import android.content.Context
import android.graphics.Typeface
import android.graphics.BitmapFactory
import android.net.Uri
import org.xmlpull.v1.XmlPullParser
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import android.text.Html
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.animation.core.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

class MainActivity : ComponentActivity() {
    private val readerKeys = ReaderKeys()
    internal var pageTurn: ((Int) -> Boolean)? = null

    // Override the public Activity/Window.Callback method to handle keys before Compose.
    // AndroidX Core marks its implementation restricted. Only forward unhandled events to super.
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        readerKeys.dispatch(this, event) { pageTurn?.invoke(it) == true } || super.dispatchKeyEvent(event)

    private var externalBook by mutableStateOf<Uri?>(null)
    private fun acceptIntent(incoming: android.content.Intent?) {
        externalBook = when (incoming?.action) {
            android.content.Intent.ACTION_VIEW -> incoming.data
            android.content.Intent.ACTION_SEND -> {
                if (android.os.Build.VERSION.SDK_INT >= 33)
                    incoming.getParcelableExtra(android.content.Intent.EXTRA_STREAM, Uri::class.java)
                else incoming.getParcelableExtra<Uri>(android.content.Intent.EXTRA_STREAM)
            }
            else -> null
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        val themePreference = getSharedPreferences("openreader", Context.MODE_PRIVATE)
            .getString("theme", "system") ?: "system"
        val systemNight = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        setTheme(
            if (themePreference == "dark" || (themePreference == "system" && systemNight))
                R.style.OpenReaderTheme_Dark
            else R.style.OpenReaderTheme_Light
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) acceptIntent(intent)
        setContent { UiLanguage { OpenReaderApp(externalBook) } }
    }
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptIntent(intent)
    }
}

internal val coverBitmapCache: android.util.LruCache<String, android.graphics.Bitmap> = object : android.util.LruCache<String, android.graphics.Bitmap>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: android.graphics.Bitmap): Int = value.byteCount
}

internal object ReaderSessionCache {
    @Volatile private var cachedUri: String? = null
    @Volatile private var cachedText: String = ""
    @Volatile private var cachedItalicRanges: List<TextRange> = emptyList()
    @Volatile private var cachedInlineStyles: List<InlineStyleRange> = emptyList()
    @Volatile private var cachedBlocks: List<DocumentBlock> = emptyList()
    @Volatile private var cachedResources: List<DocumentResource> = emptyList()

    fun get(uri: String?): String? =
        if (uri != null && cachedUri == uri && cachedText.isNotEmpty()) cachedText else null

    fun getItalicRanges(uri: String?): List<TextRange>? =
        if (uri != null && cachedUri == uri && cachedText.isNotEmpty()) cachedItalicRanges else null

    fun getInlineStyles(uri: String?): List<InlineStyleRange>? =
        if (uri != null && cachedUri == uri && cachedText.isNotEmpty()) cachedInlineStyles else null

    fun getBlocks(uri: String?): List<DocumentBlock>? =
        if (uri != null && cachedUri == uri && cachedText.isNotEmpty()) cachedBlocks else null

    fun getResources(uri: String?): List<DocumentResource>? =
        if (uri != null && cachedUri == uri && cachedText.isNotEmpty()) cachedResources else null

    fun put(
        uri: String?,
        text: String,
        italicRanges: List<TextRange>? = null,
        inlineStyles: List<InlineStyleRange>? = null,
        blocks: List<DocumentBlock>? = null,
        resources: List<DocumentResource>? = null
    ) {
        if (uri == null || text.isEmpty()) return
        cachedText = text
        if (italicRanges != null) cachedItalicRanges = italicRanges
        if (inlineStyles != null) cachedInlineStyles = inlineStyles
        if (blocks != null) cachedBlocks = blocks
        if (resources != null) cachedResources = resources
        cachedUri = uri
    }

    fun clear() {
        cachedUri = null
        cachedText = ""
        cachedItalicRanges = emptyList()
        cachedInlineStyles = emptyList()
        cachedBlocks = emptyList()
        cachedResources = emptyList()
    }
}

private fun migrateSavedImageOffsets(
    context: Context,
    bookUri: String,
    oldTextLength: Int,
    newTextLength: Int,
    imageBlocks: List<DocumentBlock>
) {
    val insertedCount = imageBlocks.count {
        it.type == DocumentBlockType.IMAGE && it.range.end == it.range.start + 1
    }
    if (oldTextLength <= 0 || insertedCount == 0 ||
        newTextLength - oldTextLength != insertedCount
    ) return

    val prefs = context.getSharedPreferences("openreader", Context.MODE_PRIVATE)
    val hash = bookUri.hashCode()
    val editor = prefs.edit()
    val pageKey = "page_char_$hash"
    val jumpKey = "jump_$hash"
    val savedPage = prefs.getInt(pageKey, 0)
    if (savedPage >= 0) editor.putInt(pageKey, mapLegacyImageOffset(savedPage, imageBlocks))
    val jump = prefs.getInt(jumpKey, -1)
    if (jump >= 0) editor.putInt(jumpKey, mapLegacyImageOffset(jump, imageBlocks))

    val bookmarksKey = "bookmarks_$hash"
    try {
        val oldBookmarks = org.json.JSONArray(prefs.getString(bookmarksKey, "[]") ?: "[]")
        val updated = org.json.JSONArray()
        for (index in 0 until oldBookmarks.length()) {
            updated.put(mapLegacyImageOffset(oldBookmarks.optInt(index), imageBlocks))
        }
        editor.putString(bookmarksKey, updated.toString())
    } catch (_: Exception) { }

    val quotesKey = "quotes_$hash"
    try {
        val oldQuotes = org.json.JSONArray(prefs.getString(quotesKey, "[]") ?: "[]")
        for (index in 0 until oldQuotes.length()) {
            val quote = oldQuotes.optJSONObject(index) ?: continue
            val oldPosition = quote.optInt("position", -1)
            if (oldPosition >= 0) {
                quote.put("position", mapLegacyImageOffset(oldPosition, imageBlocks))
            }
        }
        editor.putString(quotesKey, oldQuotes.toString())
    } catch (_: Exception) { }

    editor.apply()
    val corrections = loadWordCorrections(context, bookUri)
    if (corrections.any { it.scope == "local" && it.position >= 0 }) {
        saveWordCorrections(
            context,
            bookUri,
            corrections.map { correction ->
                if (correction.scope == "local" && correction.position >= 0) {
                    correction.copy(position = mapLegacyImageOffset(correction.position, imageBlocks))
                } else correction
            }
        )
    }
}

private fun loadBooks(context: Context): List<LocalBook> {
    val prefs = context.getSharedPreferences("openreader", Context.MODE_PRIVATE)
    val saved = prefs.getString("books", "[]") ?: "[]"
    return try {
        decodeBooks(saved)
    } catch (_: Exception) { emptyList() }
}

private fun suggestedTitle(raw: String, fallback: String): String {
    val lines = raw.lineSequence().take(45).map { it.trim() }.filter { it.isNotEmpty() }.toList()
    val labeled = lines.firstNotNullOfOrNull { line ->
        Regex("""^(?:название|название книги|заглавие|title)\s*[:：]\s*(.+)$""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.get(1)?.trim()?.takeIf { it.length in 2..100 }
    }
    return labeled ?: fallback
}

private fun saveBooks(context: Context, books: List<LocalBook>) {
    context.getSharedPreferences("openreader", Context.MODE_PRIVATE)
        .edit().putString("books", encodeBooks(books)).apply()
}

private fun nameHintDisplayName(context: Context, uri: Uri): String {
    return context.contentResolver.query(
        uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
    )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        ?: uri.lastPathSegment.orEmpty()
}
private fun nameHintFb2(context: Context, uri: Uri): Boolean {
    val displayName = context.contentResolver.query(
        uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
    )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    return (displayName ?: uri.lastPathSegment.orEmpty()).endsWith(".fb2", ignoreCase = true)
}

private fun readTxt(context: Context, uri: Uri): String {
    val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            if (output.size() + n > 5_000_000) error("Файл слишком большой для этой тестовой версии (максимум 5 МБ).")
            output.write(buffer, 0, n)
        }
        output.toByteArray()
    } ?: error("Не удалось открыть файл.")
    val offset = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
        bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
    return try {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()
    } catch (_: Exception) {
        String(bytes, charset("windows-1251"))
    }
}

private fun bookTextCacheFile(context: Context, bookUri: String): java.io.File {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(bookUri.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }
    val directory = java.io.File(context.filesDir, "reader_text_cache").apply { mkdirs() }
    return java.io.File(directory, "$digest.txt")
}

private fun bookItalicRangesCacheFile(context: Context, bookUri: String): java.io.File {
    val textFile = bookTextCacheFile(context, bookUri)
    return java.io.File(textFile.parentFile, textFile.nameWithoutExtension + ".styles.json")
}

private fun readCachedItalicRanges(context: Context, bookUri: String): List<TextRange>? = try {
    val file = bookItalicRangesCacheFile(context, bookUri)
    if (!file.isFile) null else {
        val array = org.json.JSONArray(file.readText(Charsets.UTF_8))
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val start = item.optInt("start", -1)
            val end = item.optInt("end", -1)
            if (start >= 0 && end > start) TextRange(start, end) else null
        }
    }
} catch (_: Exception) {
    null
}

private fun readCachedBookText(context: Context, bookUri: String): String? = try {
    val file = bookTextCacheFile(context, bookUri)
    if (file.isFile && file.length() > 0L) file.readText(Charsets.UTF_8) else null
} catch (_: Exception) {
    null
}

private fun saveCachedBookText(
    context: Context,
    bookUri: String,
    text: String,
    italicRanges: List<TextRange>
) {
    try {
        val target = bookTextCacheFile(context, bookUri)
        val temporary = java.io.File(target.parentFile, target.name + ".tmp")
        temporary.writeText(text, Charsets.UTF_8)
        if (!temporary.renameTo(target)) {
            target.writeText(text, Charsets.UTF_8)
            temporary.delete()
        }
        val styles = org.json.JSONArray()
        italicRanges.forEach { range ->
            styles.put(org.json.JSONObject().put("start", range.start).put("end", range.end))
        }
        bookItalicRangesCacheFile(context, bookUri).writeText(styles.toString(), Charsets.UTF_8)
    } catch (_: Exception) {
        // The reader must remain usable even if the optional text cache cannot be written.
    }
}

internal fun cleanBookText(raw: String): String {
    if (!Regex("</?(?:p|br|div|html|body|a)\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw)) return raw
    return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
        .replace(Regex("\\n{3,}"), "\n\n").trim()
}

private data class ReaderPageMap(
    val starts: List<Int>,
    val topOffsets: List<Float>,
    val visibleHeights: List<Float>,
    val layoutStarts: List<Int> = emptyList(),
    val layoutEnds: List<Int> = emptyList(),
    val leftAlignedParagraphs: Map<Int, List<TextRange>> = emptyMap(),
    val forceStartAlignment: Boolean = false
)

internal data class ReaderLineMetrics(
    val startOffset: Int,
    val top: Float,
    val bottom: Float
)

/**
 * Split a measured text layout into non-overlapping pages.
 * Each page starts at the first line that did not fit on the previous page;
 * an over-height line is kept intact on its own page rather than being repeated.
 */
internal fun calculateReaderPageStarts(
    lines: List<ReaderLineMetrics>,
    pageHeightPx: Float
): List<Int> {
    if (lines.isEmpty()) return listOf(0)
    if (pageHeightPx <= 0f) return listOf(lines.first().startOffset)

    val starts = mutableListOf(lines.first().startOffset)
    var pageFirstLine = 0
    while (pageFirstLine < lines.size) {
        val pageTop = lines[pageFirstLine].top
        var nextLine = pageFirstLine + 1
        while (nextLine < lines.size &&
            lines[nextLine].bottom - pageTop <= pageHeightPx
        ) {
            nextLine++
        }
        if (nextLine >= lines.size) break
        starts.add(lines[nextLine].startOffset)
        pageFirstLine = nextLine
    }
    return starts.distinct()
}

/** Height of complete lines on each page. The following page owns the next line. */
internal fun calculateReaderPageHeights(
    lines: List<ReaderLineMetrics>,
    starts: List<Int>,
    pageHeightPx: Float
): List<Float> {
    if (lines.isEmpty()) return starts.map { 0f }
    var line = 0
    return starts.mapIndexed { page, start ->
        while (line < lines.lastIndex && lines[line].startOffset < start) line++
        val first = line
        val nextStart = starts.getOrNull(page + 1)
        while (line < lines.lastIndex &&
            (nextStart == null || lines[line + 1].startOffset < nextStart)) line++
        (lines[line].bottom - lines[first].top).coerceIn(0f, pageHeightPx.coerceAtLeast(0f))
    }
}

private fun createReaderPageMap(
    layout: TextLayoutResult,
    heightPx: Int,
    textLength: Int = Int.MAX_VALUE
): ReaderPageMap {
    val lines = (0 until layout.lineCount).filter { layout.getLineStart(it) < textLength }.map { index ->
        ReaderLineMetrics(
            startOffset = layout.getLineStart(index),
            top = layout.getLineTop(index),
            bottom = layout.getLineBottom(index)
        )
    }
    val starts = calculateReaderPageStarts(lines, heightPx.toFloat())
    val tops = starts.map { start ->
        val safeOffset = start.coerceIn(0, (layout.layoutInput.text.length - 1).coerceAtLeast(0))
        layout.getLineTop(layout.getLineForOffset(safeOffset))
    }
    return ReaderPageMap(starts, tops, calculateReaderPageHeights(lines, starts, heightPx.toFloat()))
}

/** Measure bounded layouts and retain their boundaries for identical page rendering. */
private fun createChunkedPageMap(
    content: String,
    italicRanges: List<TextRange>,
    inlineStyles: List<InlineStyleRange>,
    blocks: List<DocumentBlock>,
    resources: List<DocumentResource>,
    indent: Float,
    style: TextStyle,
    widthPx: Int,
    heightPx: Int,
    measurer: androidx.compose.ui.text.TextMeasurer,
    checkCancelled: () -> Unit
): ReaderPageMap {
    val starts = mutableListOf<Int>()
    val tops = mutableListOf<Float>()
    val heights = mutableListOf<Float>()
    val layoutStarts = mutableListOf<Int>()
    val layoutEnds = mutableListOf<Int>()
    val leftAlignedParagraphs = mutableMapOf<Int, List<TextRange>>()
    val blockIndex = ReaderBlockIndex(blocks)
    for (chunk in readerLayoutChunks(content)) {
        checkCancelled()
        val chunkBlocks = blockIndex.overlapping(chunk)
        val chunkStyles = inlineStyles.filter { it.range.start < chunk.end && it.range.end > chunk.start }
        val chunkItalics = italicRanges.filter { it.start < chunk.end && it.end > chunk.start }
        val chunkText = content.substring(chunk.start, chunk.end)
        val annotated = styledPage(
                chunkText, chunk.start, chunkItalics, indent,
                startsAtParagraphBoundary = chunk.start == 0 || content[chunk.start - 1] == '\n',
                inlineStyles = chunkStyles, semanticBlocks = chunkBlocks, imageResources = resources
            )
        val placeholders = bookImagePlaceholders(chunk.start, chunk.end - chunk.start, chunkBlocks)
        val leftAligned = if (style.textAlign == TextAlign.Justify) {
            val natural = measurer.measure(
                text = annotated,
                style = style.copy(textAlign = TextAlign.Start),
                constraints = Constraints(minWidth = widthPx, maxWidth = widthPx),
                placeholders = placeholders
            )
            val lines = (0 until natural.lineCount).map { line ->
                ReaderNaturalLine(natural.getLineStart(line), natural.getLineEnd(line), natural.getLineRight(line))
            }
            readerLeftAlignedParagraphs(chunkText, lines, widthPx.toFloat()).map {
                TextRange(it.start + chunk.start, it.end + chunk.start)
            }
        } else emptyList()
        if (leftAligned.isNotEmpty()) leftAlignedParagraphs[chunk.start] = leftAligned
        val finalText = if (leftAligned.isEmpty()) annotated else styledPage(
            chunkText, chunk.start, chunkItalics, indent,
            startsAtParagraphBoundary = chunk.start == 0 || content[chunk.start - 1] == '\n',
            inlineStyles = chunkStyles, semanticBlocks = chunkBlocks, imageResources = resources,
            leftAlignedParagraphs = leftAligned
        )
        val layout = measurer.measure(
            text = finalText,
            style = style,
            constraints = Constraints(minWidth = widthPx, maxWidth = widthPx),
            placeholders = placeholders
        )
        // Leave a small rounding allowance for font rasterization at the viewport edge.
        val map = createReaderPageMap(layout, (heightPx - 2).coerceAtLeast(1), chunk.end - chunk.start)
        starts.addAll(map.starts.map { it + chunk.start })
        tops.addAll(map.topOffsets)
        heights.addAll(map.visibleHeights)
        repeat(map.starts.size) {
            layoutStarts += chunk.start
            layoutEnds += chunk.end
        }
    }
    return ReaderPageMap(starts.ifEmpty { listOf(0) }, tops, heights, layoutStarts, layoutEnds, leftAlignedParagraphs)
}

@Composable
private fun LibraryLoadingState(
    message: String,
    background: androidx.compose.ui.graphics.Color,
    foreground: androidx.compose.ui.graphics.Color
) {
    Box(
        Modifier.fillMaxSize().background(background)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = {}),
        contentAlignment = Alignment.Center
    ) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            LibraryLoadingIcon(foreground)
            Text(message, color = foreground, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if (!monochrome) LinearProgressIndicator(
                modifier = Modifier.width(180.dp),
                color = foreground,
                trackColor = foreground.copy(alpha = 0.22f)
            )
        }
    }
}

@Composable
private fun LibraryLoadingIcon(color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.White) {
    androidx.compose.foundation.Canvas(Modifier.size(44.dp)) {
        val stroke = 2.dp.toPx()
        val corner = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
        drawRoundRect(color, androidx.compose.ui.geometry.Offset(size.width * 0.12f, size.height * 0.12f), androidx.compose.ui.geometry.Size(size.width * 0.20f, size.height * 0.66f), corner, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        drawRoundRect(color, androidx.compose.ui.geometry.Offset(size.width * 0.39f, size.height * 0.22f), androidx.compose.ui.geometry.Size(size.width * 0.20f, size.height * 0.56f), corner, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        drawRoundRect(color, androidx.compose.ui.geometry.Offset(size.width * 0.66f, size.height * 0.08f), androidx.compose.ui.geometry.Size(size.width * 0.20f, size.height * 0.70f), corner, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        drawLine(color, androidx.compose.ui.geometry.Offset(size.width * 0.06f, size.height * 0.86f), androidx.compose.ui.geometry.Offset(size.width * 0.94f, size.height * 0.86f), strokeWidth = stroke)
    }
}

@Composable
private fun ReaderLoadingState(
    message: String,
    background: androidx.compose.ui.graphics.Color,
    foreground: androidx.compose.ui.graphics.Color
) = LibraryLoadingState(message, background, foreground)

@Composable
private fun ClosingBookState(
    message: String,
    background: androidx.compose.ui.graphics.Color,
    foreground: androidx.compose.ui.graphics.Color
) = LibraryLoadingState(message, background, foreground)

// A zero-width replacement for paragraph separators. Its length is identical
// to the original newline, so saved character offsets remain unchanged.
private const val PARAGRAPH_TERMINATOR = '\u200B'

private fun decodeBookImage(path: String): androidx.compose.ui.graphics.ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
        BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
        )?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

internal fun bookImagePlaceholders(
    pageStart: Int,
    pageLength: Int,
    blocks: List<DocumentBlock>
): List<androidx.compose.ui.text.AnnotatedString.Range<Placeholder>> {
    return blocks.asSequence()
        .filter { it.type == DocumentBlockType.IMAGE && !it.resourceId.isNullOrBlank() }
        .mapNotNull { block ->
            val start = block.range.start - pageStart
            val end = block.range.end - pageStart
            if (start >= 0 && end == start + 1 && end <= pageLength) {
                androidx.compose.ui.text.AnnotatedString.Range(
                    Placeholder(12.em, 9.em, PlaceholderVerticalAlign.Center),
                    start,
                    end
                )
            } else null
        }
        .toList()
}

@Composable
private fun rememberBookInlineContent(
    resources: List<DocumentResource>,
    blocks: List<DocumentBlock>,
    visibleStart: Int,
    visibleEnd: Int
): Map<String, InlineTextContent> {
    val resourcesById = resources.associateBy { it.id }
    val imageIds = blocks.asSequence()
        .filter { it.type == DocumentBlockType.IMAGE }
        .mapNotNull { it.resourceId }
        .distinct()
        .toList()
    val visibleIds = blocks.asSequence()
        .filter { it.type == DocumentBlockType.IMAGE && it.range.start < visibleEnd && it.range.end > visibleStart }
        .mapNotNull { it.resourceId }
        .toSet()
    return remember(resources, imageIds, visibleIds) {
        imageIds.associateWith { imageId ->
            val resource = resourcesById[imageId]
            InlineTextContent(
                Placeholder(12.em, 9.em, PlaceholderVerticalAlign.Center)
            ) { _ ->
                // Keep the same measured placeholder throughout the document, but decode
                // only images on the current page. Off-page bitmaps can then be released.
                if (imageId in visibleIds) {
                    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
                        initialValue = null,
                        key1 = resource?.cacheKey
                    ) {
                        value = resource?.let {
                            withContext(Dispatchers.IO) { decodeBookImage(it.cacheKey) }
                        }
                    }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap!!,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text("▧", modifier = Modifier.fillMaxSize(), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

internal fun styledPage(
    pageText: String,
    pageStart: Int = 0,
    italicRanges: List<TextRange> = emptyList(),
    paragraphIndentSp: Float = 0f,
    startsAtParagraphBoundary: Boolean = true,
    inlineStyles: List<InlineStyleRange> = emptyList(),
    semanticBlocks: List<DocumentBlock> = emptyList(),
    imageResources: List<DocumentResource> = emptyList(),
    searchHighlight: TextRange? = null,
    leftAlignedParagraphs: List<TextRange> = emptyList()
) = buildAnnotatedString {
    val imageAnchors = semanticBlocks
        .filter { it.type == DocumentBlockType.IMAGE && !it.resourceId.isNullOrBlank() }
        .mapNotNull { block ->
            val start = (block.range.start - pageStart).coerceIn(0, pageText.length)
            val end = (block.range.end - pageStart).coerceIn(start, pageText.length)
            if (end == start + 1) start to block.resourceId!! else null
        }
        .distinctBy { it.first }
        .sortedBy { it.first }

    val indentedBlocks = semanticBlocks.filter {
        it.type == DocumentBlockType.BLOCK_QUOTE || it.type == DocumentBlockType.LIST_ITEM
    }.sortedBy { it.range.start }
    val splitParagraphs = semanticBlocks.any { it.marker == "contents" } || paragraphIndentSp > 0f || indentedBlocks.isNotEmpty() || leftAlignedParagraphs.isNotEmpty()
    val shown = if (splitParagraphs) {
        pageText.replace('\n', PARAGRAPH_TERMINATOR)
    } else {
        pageText
    }

    fun appendDisplayRange(start: Int, end: Int) {
        var cursor = start
        imageAnchors.filter { it.first >= start && it.first < end }.forEach { (anchor, id) ->
            if (anchor < cursor) return@forEach
            append(shown.substring(cursor, anchor))
            appendInlineContent(id, "\uFFFC")
            cursor = anchor + 1
        }
        append(shown.substring(cursor, end))
    }

    appendDisplayRange(0, shown.length)
    val entries = semanticBlocks.filter { it.marker == "contents" }.associateBy { it.range.start }
    for (block in semanticBlocks) {
        if (block.marker != "contents" && block.type != DocumentBlockType.HEADING) continue
        val start = block.range.start - pageStart
        val end = (block.range.end - pageStart).coerceAtMost(pageText.length)
        if (start !in pageText.indices || end <= start) continue
        val label = chapterPrefix.find(pageText.substring(start, end)) ?: continue
        val boundary = start + label.value.length
        addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, boundary)
        if (boundary < end && pageText[boundary].isLetter()) {
            addStyle(SpanStyle(letterSpacing = 0.44f.em), boundary - 1, boundary)
        }
    }

    // Each original paragraph gets its own ParagraphStyle range. The newline
    // is represented by a zero-width character inside that range, avoiding an
    // additional empty Compose paragraph at the end of every styled range.
    if (splitParagraphs) {
        var paragraphStart = 0
        var nextBlock = 0
        val activeBlocks = mutableListOf<DocumentBlock>()
        while (paragraphStart < pageText.length) {
            val newline = pageText.indexOf('\n', paragraphStart)
            val textEnd = if (newline >= 0) newline else pageText.length
            val paragraphEnd = if (newline >= 0) newline + 1 else pageText.length
            val hasText = (paragraphStart until textEnd)
                .any { !pageText[it].isWhitespace() }
            val isParagraphStart = paragraphStart > 0 || startsAtParagraphBoundary
            val documentStart = pageStart + paragraphStart
            val documentEnd = pageStart + textEnd
            activeBlocks.removeAll { it.range.end <= documentStart }
            while (nextBlock < indentedBlocks.size && indentedBlocks[nextBlock].range.start < documentEnd) {
                val block = indentedBlocks[nextBlock++]
                if (block.range.end > documentStart) activeBlocks += block
            }
            val entry = entries[documentStart]
            val blockIndent = when {
                entry != null -> (entry.level - 1).coerceIn(0, 3) * 10f
                activeBlocks.any { it.type == DocumentBlockType.LIST_ITEM } -> 18f
                activeBlocks.any { it.type == DocumentBlockType.BLOCK_QUOTE } -> 14f
                else -> 0f
            }
            val firstIndent = blockIndent + if (entry == null && isParagraphStart && hasText) paragraphIndentSp else 0f

            addStyle(
                androidx.compose.ui.text.ParagraphStyle(
                    textAlign = if (entry != null) {
                        if (entry.level == 0) TextAlign.Center else TextAlign.Start
                    } else if (leftAlignedParagraphs.any {
                        documentStart >= it.start && documentStart < it.end
                    }) TextAlign.Start else TextAlign.Unspecified,
                    textIndent = androidx.compose.ui.text.style.TextIndent(
                        firstLine = firstIndent.sp,
                        restLine = (blockIndent + if (entry != null && entry.level > 0) 18f else 0f).sp
                    )
                ),
                paragraphStart,
                paragraphEnd
            )
            paragraphStart = paragraphEnd
        }
    }

    // Preserve italics imported from EPUB <i>/<em> and FB2 <emphasis>.
    // The replacement separator has the same length, so these offsets still match.
    italicRanges.forEach { range ->
        val start = (range.start - pageStart).coerceIn(0, pageText.length)
        val end = (range.end - pageStart).coerceIn(start, pageText.length)
        if (end > start) addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
    }
    // Semantic block styling is applied as presentation only: the source text and
    // character offsets remain unchanged for pagination, quotes and corrections.
    semanticBlocks.forEach { block ->
        val start = (block.range.start - pageStart).coerceIn(0, pageText.length)
        val end = (block.range.end - pageStart).coerceIn(start, pageText.length)
        if (end > start) {
            when (block.type) {
                DocumentBlockType.HEADING -> {
                    val headingScale = when (block.level.coerceIn(1, 6)) {
                        1 -> 1.28f
                        2 -> 1.18f
                        3 -> 1.10f
                        else -> 1.04f
                    }
                    addStyle(
                        SpanStyle(
                            fontWeight = FontWeight.Bold,
                            fontSize = headingScale.em
                        ),
                        start,
                        end
                    )
                }
                DocumentBlockType.BLOCK_QUOTE -> {
                    addStyle(
                        SpanStyle(
                            fontStyle = FontStyle.Italic,
                            background = androidx.compose.ui.graphics.Color(0x14000000)
                        ),
                        start,
                        end
                    )
                }
                DocumentBlockType.TABLE -> {
                    addStyle(
                        SpanStyle(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            fontSize = 0.9f.em,
                            background = androidx.compose.ui.graphics.Color(0x10000000)
                        ),
                        start,
                        end
                    )
                }
                else -> Unit
            }
        }
    }

    inlineStyles.forEach { semantic ->
        val start = (semantic.range.start - pageStart).coerceIn(0, pageText.length)
        val end = (semantic.range.end - pageStart).coerceIn(start, pageText.length)
        if (end > start) {
            val decorations = buildList {
                if (semantic.underline || semantic.link != null) add(androidx.compose.ui.text.style.TextDecoration.Underline)
                if (semantic.strikeThrough) add(androidx.compose.ui.text.style.TextDecoration.LineThrough)
            }
            addStyle(
                SpanStyle(
                    fontWeight = if (semantic.bold) FontWeight.Bold else null,
                    fontStyle = if (semantic.italic) FontStyle.Italic else null,
                    textDecoration = decorations.takeIf { it.isNotEmpty() }?.let {
                        androidx.compose.ui.text.style.TextDecoration.combine(it)
                    }
                ),
                start,
                end
            )
        }
    }
    searchHighlight?.let { range ->
        val start = (range.start - pageStart).coerceIn(0, pageText.length)
        val end = (range.end - pageStart).coerceIn(start, pageText.length)
        if (end > start) addStyle(
            SpanStyle(background = androidx.compose.ui.graphics.Color(0x80FFC44D)), start, end
        )
    }
}
/** Draw list markers, quote rails and table rules without changing source offsets. */
private fun Modifier.drawSemanticDecorations(
    layout: TextLayoutResult?,
    displayedText: String,
    blocks: List<DocumentBlock>,
    pageStart: Int = 0,
    verticalOffsetPx: Float = 0f,
    ink: androidx.compose.ui.graphics.Color
): Modifier = drawBehind {
    val measured = layout ?: return@drawBehind
    val markerX = 4.dp.toPx()
    val ruleX = 3.dp.toPx()
    val ruleWidth = 1.dp.toPx()
    val subtleInk = ink.copy(alpha = 0.42f)

    blocks.forEach { block ->
        val start = (block.range.start - pageStart).coerceIn(0, displayedText.length)
        val end = (block.range.end - pageStart).coerceIn(start, displayedText.length)
        if (end <= start || measured.lineCount == 0) return@forEach
        val firstLine = measured.getLineForOffset(start.coerceAtMost(measured.layoutInput.text.length))
        val lastLine = measured.getLineForOffset((end - 1).coerceAtMost(measured.layoutInput.text.length))
        val top = measured.getLineTop(firstLine) - verticalOffsetPx
        val bottom = measured.getLineBottom(lastLine) - verticalOffsetPx

        when (block.type) {
            DocumentBlockType.LIST_ITEM -> {
                val marker = block.marker ?: "•"
                if (marker == "•") {
                    val centerY = (measured.getLineTop(firstLine) + measured.getLineBottom(firstLine)) / 2f - verticalOffsetPx
                    drawCircle(
                        color = ink.copy(alpha = 0.8f),
                        radius = 2.dp.toPx(),
                        center = androidx.compose.ui.geometry.Offset(markerX, centerY)
                    )
                } else {
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = ink.toArgb()
                        textSize = 14.sp.toPx()
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        marker,
                        0f,
                        measured.getLineBaseline(firstLine) - verticalOffsetPx,
                        paint
                    )
                }
            }
            DocumentBlockType.BLOCK_QUOTE -> {
                drawLine(
                    color = subtleInk,
                    start = androidx.compose.ui.geometry.Offset(ruleX, top),
                    end = androidx.compose.ui.geometry.Offset(ruleX, bottom),
                    strokeWidth = 2.dp.toPx()
                )
            }
            DocumentBlockType.TABLE -> {
                for (line in firstLine..lastLine) {
                    val lineTop = measured.getLineTop(line) - verticalOffsetPx
                    val lineBottom = measured.getLineBottom(line) - verticalOffsetPx
                    drawLine(
                        color = subtleInk,
                        start = androidx.compose.ui.geometry.Offset(0f, lineTop),
                        end = androidx.compose.ui.geometry.Offset(size.width, lineTop),
                        strokeWidth = ruleWidth
                    )
                    if (line == lastLine) {
                        drawLine(
                            color = subtleInk,
                            start = androidx.compose.ui.geometry.Offset(0f, lineBottom),
                            end = androidx.compose.ui.geometry.Offset(size.width, lineBottom),
                            strokeWidth = ruleWidth
                        )
                    }
                }
                for (index in start until end) {
                    if (displayedText[index] == '\t') {
                        val line = measured.getLineForOffset(index)
                        val cursor = measured.getCursorRect(index)
                        drawLine(
                            color = subtleInk,
                            start = androidx.compose.ui.geometry.Offset(cursor.left, measured.getLineTop(line) - verticalOffsetPx),
                            end = androidx.compose.ui.geometry.Offset(cursor.left, measured.getLineBottom(line) - verticalOffsetPx),
                            strokeWidth = ruleWidth
                        )
                    }
                }
            }
            else -> Unit
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenReaderApp(externalBook: Uri? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("openreader", Context.MODE_PRIVATE) }
    val libraryScope = rememberCoroutineScope()
    var scanFolders by remember {
        mutableStateOf((prefs.getStringSet("book_folders", emptySet()) ?: emptySet()).toSet())
    }
    var detailsUri by rememberSaveable { mutableStateOf<String?>(null) }
    var visibleBooks by rememberSaveable { mutableIntStateOf(40) }
    var scanMessage by remember { mutableStateOf("") }
    val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.coerceAtLeast(320)
    var languageChoice by remember { mutableStateOf(prefs.getString("language", "system") ?: "system") }
    val systemLanguage = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val labels = uiResources()
    val quoteLabel = uiString(R.string.ui_quote)
    val englishUi = (if (languageChoice == "system") systemLanguage else languageChoice) != "ru"
    fun tr(ru: String, en: String) = if (englishUi) en else ru
    val books = remember { mutableStateListOf<LocalBook>() }
    var booksLoaded by remember { mutableStateOf(false) }
    val startupPhrases = listOf(labels.getString(R.string.rc_library), labels.getString(R.string.rc_library_alt))
    val openingBookPhrases = listOf(labels.getString(R.string.rc_open_book), labels.getString(R.string.rc_open_alt))
    val closingBookPhrases = listOf(labels.getString(R.string.rc_close_book), labels.getString(R.string.rc_close_alt))
    val startupMessage = rememberSaveable(labels.configuration.locales[0].language) {
        val previousStartupMessage = prefs.getString("last_startup_loading_phrase", null)
        startupPhrases.filter { it != previousStartupMessage }.random().also { chosen ->
            prefs.edit().putString("last_startup_loading_phrase", chosen).apply()
        }
    }
    var openingMessage by remember { mutableStateOf(openingBookPhrases.random()) }
    var closingMessage by remember { mutableStateOf(closingBookPhrases.random()) }
    LaunchedEffect(Unit) {
        val storedBooks = withContext(Dispatchers.IO) { loadBooks(context) }
        books.addAll(storedBooks)
        booksLoaded = true
    }
    var notesBook by remember { mutableStateOf<LocalBook?>(null) }
    var notesMode by remember { mutableStateOf("Закладки") }
    var quoteDraft by remember { mutableStateOf("") }
    var quotePosition by remember { mutableIntStateOf(0) }
    var bookmarkPosition by remember { mutableIntStateOf(0) }
    var quoteEditor by remember { mutableStateOf(false) }
    var wordToCorrect by remember { mutableStateOf<String?>(null) }
    var correctionDraft by remember { mutableStateOf("") }
    var correctionPosition by remember { mutableIntStateOf(-1) }
    var correctionScope by rememberSaveable { mutableStateOf("global") }
    var historyRefresh by remember { mutableIntStateOf(0) }
    var historyScopeTab by remember { mutableStateOf("global") }
    var historyEditingBook by remember { mutableStateOf<LocalBook?>(null) }
    var historyEditingOriginal by remember { mutableStateOf("") }
    var historyPosition by remember { mutableIntStateOf(-1) }
    var historyEditingScope by remember { mutableStateOf("global") }
    var historyDraft by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) }
    // Keep the library's position stable while the reader changes system-bar insets.
    val libraryScrollState = rememberScrollState()
    val libraryNavigationInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var savedLibraryScrollPosition by rememberSaveable { mutableIntStateOf(0) }
    var libraryWasAtBottom by rememberSaveable { mutableStateOf(false) }
    var libraryTransitioning by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(prefs.getString("sort_mode", "Добавление") ?: "Добавление") }
    var libraryQuery by remember { mutableStateOf("") }
    var searchingLibrary by remember { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    var newCollection by remember { mutableStateOf("") }
    var collectionDialog by remember { mutableStateOf(false) }
    var collectionTarget by remember { mutableStateOf<LocalBook?>(null) }
    var collectionName by remember { mutableStateOf("") }
    var selectedCollectionName by rememberSaveable { mutableStateOf<String?>(null) }
    var currentBookUri by rememberSaveable { mutableStateOf(prefs.getString("active_book_uri", null)) }
    var navigationMode by remember(currentBookUri) { mutableStateOf<ReaderNavigationMode?>(null) }
    var searchHighlight by remember(currentBookUri) { mutableStateOf<TextRange?>(null) }
    var wordCorrectionEditMode by rememberSaveable(currentBookUri) { mutableStateOf(false) }
    var showCorrectionModePicker by remember(currentBookUri) { mutableStateOf(false) }
    LaunchedEffect(libraryScrollState, currentBookUri, libraryTransitioning) {
        if (!libraryTransitioning && currentBookUri == null) {
            snapshotFlow { libraryScrollState.value }.collect { offset ->
                savedLibraryScrollPosition = offset
                libraryWasAtBottom = libraryScrollState.maxValue > 0 &&
                    offset >= libraryScrollState.maxValue - 2
            }
        }
    }
    LaunchedEffect(currentBookUri) {
        if (currentBookUri == null && libraryTransitioning) {
            // Wait briefly for the system bars and app bar to settle before
            // revealing the library. Keep this short to avoid a noticeable blank frame.
            var previous: Pair<Int, Int>? = null
            var stableFrames = 0
            for (frame in 0 until 12) {
                withFrameNanos { }
                val metrics = libraryScrollState.viewportSize to libraryScrollState.maxValue
                if (metrics.first > 0 && metrics == previous) stableFrames++ else stableFrames = 0
                previous = metrics
                if (stableFrames >= 2) break
            }
            if (libraryWasAtBottom) {
                libraryScrollState.scrollTo(libraryScrollState.maxValue)
            } else {
                libraryScrollState.scrollTo(savedLibraryScrollPosition.coerceIn(0, libraryScrollState.maxValue))
            }
            libraryTransitioning = false
        }
    }
    val currentBook = books.firstOrNull { it.uri == currentBookUri }
    DisposableEffect(currentBookUri) {
        val activity = context as? ComponentActivity
        val controller = activity?.let { WindowInsetsControllerCompat(it.window, it.window.decorView) }
        if (currentBookUri != null) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    // Restore the cached text immediately so reopening an already-read book does not
    // show an unnecessary loading delay. Read the cache only once per selected URI.
    // Disk cache reads happen on IO, never while composing the first frame.
    var content by remember(currentBookUri) {
        mutableStateOf(ReaderSessionCache.get(currentBookUri) ?: "")
    }
    var italicRanges by remember(currentBookUri) {
        mutableStateOf(ReaderSessionCache.getItalicRanges(currentBookUri) ?: emptyList())
    }
    var inlineStyles by remember(currentBookUri) {
        mutableStateOf(ReaderSessionCache.getInlineStyles(currentBookUri) ?: emptyList())
    }
    var semanticBlocks by remember(currentBookUri) {
        mutableStateOf(ReaderSessionCache.getBlocks(currentBookUri) ?: emptyList())
    }
    var semanticResources by remember(currentBookUri) {
        mutableStateOf(ReaderSessionCache.getResources(currentBookUri) ?: emptyList())
    }
    var loadedBookUri by remember(currentBookUri) {
        mutableStateOf(if (ReaderSessionCache.get(currentBookUri) != null) currentBookUri else null)
    }
    var error by remember { mutableStateOf<String?>(null) }
    var editingBook by remember { mutableStateOf<LocalBook?>(null) }
    var editedTitle by remember { mutableStateOf("") }
    var editedAuthor by remember { mutableStateOf("") }
    var menuBookUri by remember { mutableStateOf<String?>(null) }
    var coverTargetUri by remember { mutableStateOf<String?>(null) }
    var bookToRemove by remember { mutableStateOf<LocalBook?>(null) }
    val bookScope = remember(currentBookUri) { localScope(currentBookUri.orEmpty()) }
    var personal by remember(currentBookUri) { mutableStateOf(prefs.contains(bookScope + "font_size")) }
    val scopeKey = if (personal) bookScope else ""
    var fontSize by remember(currentBookUri, scopeKey) { mutableFloatStateOf(prefs.getFloat(scopeKey + "font_size", 18f)) }
    var selectedFont by remember(currentBookUri, scopeKey) { mutableStateOf(prefs.getString(scopeKey + "reader_font", "merriweather") ?: "merriweather") }
    var customFontPath by remember(currentBookUri, scopeKey) { mutableStateOf(prefs.getString(scopeKey + "custom_reader_font_path", "") ?: "") }
    var paginationRevision by remember { mutableIntStateOf(0) }
    var textAlignment by remember(currentBookUri, scopeKey) { mutableStateOf(prefs.getString(scopeKey + "text_alignment", "justify") ?: "justify") }
    var hyphenationEnabled by remember(currentBookUri, scopeKey) { mutableStateOf(prefs.getBoolean(scopeKey + "hyphenation_enabled", true)) }
    var paragraphIndentEnabled by remember(currentBookUri, scopeKey) { mutableStateOf(prefs.getBoolean(scopeKey + "paragraph_indent_enabled", true)) }
    var paragraphIndent by remember(currentBookUri, scopeKey) { mutableFloatStateOf(prefs.getFloat(scopeKey + "paragraph_indent_sp", 12f).coerceIn(8f, 32f)) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showReaderSettings by remember { mutableStateOf(false) }
    var pageStyle by remember(currentBookUri, scopeKey) { mutableStateOf(PageStyle.read(prefs, scopeKey + "flow.")) }
    var profileOpen by remember { mutableStateOf(false) }
    val readerTheme = pageStyle.theme
    var readerSpacing by remember(currentBookUri, scopeKey) { mutableFloatStateOf(prefs.getFloat(scopeKey + "reader_spacing", 1.2f)) }
    val readerBackground = pageStyle.background
    val readerInk = pageStyle.foreground
    var themeChoice by remember { mutableStateOf(prefs.getString("theme", "system") ?: "system") }
    val isDark = when (themeChoice) {
        "dark" -> true
        "light" -> false
        else -> (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
    val libraryColors = remember(isDark) { bookColors(isDark) }
    val appLoadingBackground = libraryColors.background
    val appLoadingForeground = libraryColors.onBackground
    val appVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    var availableUpdate by remember { mutableStateOf<String?>(null) }
    var updateStatus by remember { mutableStateOf("") }
    var updateCheck by remember { mutableIntStateOf(0) }
    LaunchedEffect(updateCheck) {
        if (!BuildConfig.DEBUG || updateCheck == 0) return@LaunchedEffect
        updateStatus = tr("Проверяем...", "Checking…")
        try {
            val latest = withContext(Dispatchers.IO) {
                val connection = java.net.URL("https://api.github.com/repos/ZeroX387/OpenReader-Android/releases?per_page=10").openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "OpenReader-Android")
                connection.setRequestProperty("Cache-Control", "no-cache")
                try {
                    if (connection.responseCode != 200) error("GitHub HTTP " + connection.responseCode)
                    org.json.JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
                        .let { releases -> (0 until releases.length()).map { releases.getJSONObject(it) }.firstOrNull { !it.optBoolean("draft") }?.optString("tag_name") ?: "" }.removePrefix("v")
                } finally { connection.disconnect() }
            }
            val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
            fun numbers(v: String) = v.removePrefix("v").substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }
            val a = numbers(latest)
            val b = numbers(installed)
            val firstDifference = (0..2).firstOrNull { a.getOrElse(it) { 0 } != b.getOrElse(it) { 0 } }
            if (latest.isBlank()) {
                updateStatus = tr("Не удалось получить номер последней версии", "Latest version unavailable")
            } else if (firstDifference != null && a.getOrElse(firstDifference) { 0 } > b.getOrElse(firstDifference) { 0 }) {
                updateStatus = tr("Доступна версия $latest (установлена $installed)", "$latest available (installed $installed)")
                if (prefs.getString("update_notice_seen", "") != latest) availableUpdate = latest
            } else {
                updateStatus = tr("Установлена актуальная версия $installed", "Up to date ($installed)")
            }
        } catch (e: Exception) {
            updateStatus = tr("Не удалось проверить обновления", "Update check failed")
        }
    }
    // Release notes belong to the installed version, never to a fixed old announcement.
    val releaseNotes = mapOf(
        "0.4.3" to "Улучшены названия и авторы EPUB, импортированных из других приложений. Исправлено отображение переносов строк. Добавлена проверка обновлений.",
        "0.4.4" to "В настройках появился выбор языка: как в системе, русский или английский. Начат перевод интерфейса.",
        "0.4.5" to "Улучшен расчёт страниц и межстрочных интервалов. Добавлен запас пространства, чтобы последняя строка не обрезалась.",
        "0.4.6" to "Исправлено окно «Что нового»: теперь описание соответствует установленной версии, а не повторяет старое обновление.",
        "0.4.7" to "Книжные поля со всех четырёх сторон. Название книги и кнопка назад скрываются вместе с панелью управления.",
        "0.4.8" to "Уменьшен нижний отступ страницы, чтобы на экране помещалось больше текста.",
        "0.4.9" to "Первый этап книжной типографики: выравнивание по ширине и улучшенная разбивка строк. Полноценные абзацные отступы и единый движок вёрстки ещё в разработке.",
        "0.4.10" to "Теперь окно «Что нового» показывает изменения всех пропущенных версий. Счётчик страниц стал незаметнее и получил цвет книжной страницы.",
        "0.4.11" to "В оформлении книги появился живой предпросмотр размера шрифта и межстрочного интервала, а также кнопка возврата к стандартным значениям.",
        "0.4.12-beta" to "Добавлена пометка beta. Начата подготовка общего движка чтения для всех форматов книг.",
        "0.4.13-beta" to "Начата общая архитектура чтения: EPUB, FB2 и текстовые файлы теперь передают содержимое через единый ReadingDocument.",
        "0.4.14-beta" to "Исправлены разрывы слов отдельными страницами, добавлен предпросмотр симметричных боковых полей и ограничение их размеров.",
        "0.4.15-beta" to "Добавлен запас высоты для нижних элементов букв и включены шрифтовые отступы, чтобы текст не обрезался при минимальном интервале.",
        "0.4.16-beta" to "Кнопка Назад на телефоне возвращает из книги в библиотеку. Боковые поля: 16–40 dp, стандарт — 24 dp.",
        "0.4.18-beta" to "Изменена ширина книжной колонки и согласованы настройки боковых полей. В панели чтения вместо подписи размера текста показывается его текущее числовое значение.",
        "0.4.17-beta" to "Адаптивные боковые поля: начальная ширина книжной области подбирается по ширине экрана, как на образце."
    )
    // Include every release since the last version the reader actually opened.
    fun versionParts(version: String) = version.removePrefix("v").substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }
    fun compareVersions(a: String, b: String): Int {
        val left = versionParts(a)
        val right = versionParts(b)
        for (index in 0 until maxOf(left.size, right.size)) {
            val difference = left.getOrElse(index) { 0 }.compareTo(right.getOrElse(index) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }
    val previousVersion = prefs.getString("last_seen_version", null)
    val missedReleaseNotes = releaseNotes.entries
        .filter { (version, _) ->
            compareVersions(version, appVersion) <= 0 &&
                (previousVersion == null && version == appVersion ||
                    previousVersion != null && compareVersions(version, previousVersion) > 0)
        }
        .sortedWith { a, b -> compareVersions(a.key, b.key) }
    val currentReleaseNotes = if (appVersion.startsWith("0.4.20-rc9")) labels.getString(if (BuildConfig.HAS_TRANSLATION) R.string.rc_summary else R.string.eink_summary) else if (missedReleaseNotes.isEmpty()) {
        releaseNotes[appVersion] ?: "Обновление OpenReader $appVersion."
    } else missedReleaseNotes.joinToString("\n\n") { (version, description) -> "$version — $description" }
    var showWhatsNew by remember { mutableStateOf(prefs.getString("last_seen_version", null) != appVersion) }

    BackHandler(enabled = currentBookUri != null && !showReaderSettings && !showWhatsNew) {
        savedLibraryScrollPosition = libraryScrollState.value
        libraryWasAtBottom = libraryScrollState.maxValue > 0 &&
            libraryScrollState.value >= libraryScrollState.maxValue - 2
        closingMessage = closingBookPhrases.random()
        libraryTransitioning = true
        currentBookUri = null
        content = ""
    }
    fun cancelWordSelection() {
        wordCorrectionEditMode = false
        showCorrectionModePicker = false
        correctionPosition = -1
        correctionDraft = ""
        wordToCorrect = null
    }
    BackHandler(enabled = wordCorrectionEditMode) { cancelWordSelection() }

    val pdfPrefs = remember { context.getSharedPreferences("pdf_progress",0) }
    var pendingOriginal by rememberSaveable { mutableStateOf<String?>(null) }
    val original = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = pendingOriginal
        pendingOriginal = null
        if (uri != null && result.resultCode == android.app.Activity.RESULT_OK) {
            pdfPrefs.edit().remove("original_" + uri.hashCode()).putBoolean("fromSheet_" + uri.hashCode(),true).apply()
            currentBookUri = uri
        }
    }
    fun showOriginal(book: LocalBook) {
        pendingOriginal = book.uri
        currentBookUri = null
        prefs.edit().remove("active_book_uri").apply()
        original.launch(android.content.Intent(context, com.openreader.pdf.SimplePdfActivity::class.java).apply {
            data = Uri.parse(book.uri)
            putExtra("book_title",book.title)
            putExtra(com.openreader.pdf.RETURN_PROSE,true)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    fun openBook(book: LocalBook) {
        savedLibraryScrollPosition = libraryScrollState.value
        libraryWasAtBottom = libraryScrollState.maxValue > 0 &&
            libraryScrollState.value >= libraryScrollState.maxValue - 2
        error = null
        openingMessage = openingBookPhrases.random()
        libraryTransitioning = true
        currentBookUri = book.uri
    }

    LaunchedEffect(currentBookUri) {
        if (currentBookUri.isNullOrBlank()) {
            prefs.edit().remove("active_book_uri").apply()
        } else {
            prefs.edit().putString("active_book_uri", currentBookUri).apply()
        }
    }

    LaunchedEffect(currentBookUri, booksLoaded) {
        if (!booksLoaded) return@LaunchedEffect
        val book = books.firstOrNull { it.uri == currentBookUri }
        if (book == null) {
            content = ""
            italicRanges = emptyList()
            loadedBookUri = null
        } else if (book.format == "pdf" && pdfPrefs.getBoolean("original_" + book.uri.hashCode(),false)) {
            showOriginal(book)
            return@LaunchedEffect
        } else if (book.format == "cbz") {
            currentBookUri = null
            prefs.edit().remove("active_book_uri").apply()
            content = ""
            italicRanges = emptyList()
            context.startActivity(
                android.content.Intent(context, com.openreader.pdf.SimplePdfActivity::class.java).apply {
                    data = Uri.parse(book.uri)
                    putExtra("book_title", book.title)
                    putExtra("comic", book.format == "cbz")
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            )
            return@LaunchedEffect
        } else if (loadedBookUri != book.uri) {
            try {
                val (loaded, correctedDocument) = withContext(Dispatchers.IO) {
                    val usesTextCache = book.format == "txt"
                    val cachedText = if (usesTextCache) readCachedBookText(context, book.uri) else null
                    val cachedItalicRanges = if (usesTextCache) readCachedItalicRanges(context, book.uri) else null
                    val loaded = if (cachedText != null && cachedItalicRanges != null) {
                        ReadingDocument(
                            cachedText,
                            sourceFormat = book.format,
                            italicRanges = cachedItalicRanges ?: emptyList()
                        )
                    } else {
                    val parsed = if (book.format == "pdf") {
                        com.openreader.pdf.readPdfProse(context,Uri.parse(book.uri))
                    } else traceReaderSection("OR.parse") {
                        if (book.format == "epub") {
                        val doc = readEpub(context, Uri.parse(book.uri))
                        ReadingDocument(doc.text, doc.title, doc.author, "epub", doc.italicRanges, doc.blocks, doc.styles, doc.resources)
                    } else if (book.format in setOf("md", "html", "odt")) {
                        readExtra(context, Uri.parse(book.uri), book.format)
                    } else if (book.format == "docx") {
                        readDocxText(context, Uri.parse(book.uri))
                    } else if (book.format == "doc" || book.format == "rtf") {
                        readLegacyDocText(context, Uri.parse(book.uri))
                    } else if (book.format == "mobi" || book.format == "azw3") {
                        val doc = readMobiText(context, Uri.parse(book.uri))
                        ReadingDocument(
                            doc.text, doc.title, doc.author, book.format, doc.italicRanges,
                            doc.blocks, doc.styles, doc.resources
                        )
                    } else if (book.format == "fb2" || book.format == "fbz") {
                        val doc = readFb2(context, Uri.parse(book.uri), book.format == "fbz")
                        val prefix = if (doc.annotation.isNotBlank()) "Аннотация\n\n${cleanBookText(doc.annotation)}\n\n" else ""
                        val shiftedRanges = doc.italicRanges.map { TextRange(it.start + prefix.length, it.end + prefix.length) }
                        val shiftedStyles = doc.styles.map { style ->
                            style.copy(range = TextRange(style.range.start + prefix.length, style.range.end + prefix.length))
                        }
                        val shiftedBlocks = doc.blocks.map { block ->
                            block.copy(range = TextRange(block.range.start + prefix.length, block.range.end + prefix.length))
                        }.toMutableList()
                        if (prefix.isNotBlank()) {
                            shiftedBlocks.add(
                                0,
                                DocumentBlock(
                                    DocumentBlockType.HEADING,
                                    TextRange(0, "Аннотация".length),
                                    level = 1
                                )
                            )
                        }
                        ReadingDocument(
                            prefix + doc.body,
                            doc.title,
                            doc.authors,
                            "fb2",
                            shiftedRanges,
                            shiftedBlocks,
                            shiftedStyles,
                            doc.resources
                        )
                        } else readTxtDocument(context, Uri.parse(book.uri))
                    }
                    val validated = traceReaderSection("OR.validate") { parsed.validated() }
                    if (usesTextCache) saveCachedBookText(context, book.uri, validated.text, validated.italicRanges)
                    validated
                    }
                    // Normalize once and remap all importer-provided semantic ranges together.
                    // Corrections remain a separate text layer and do not mutate source metadata.
                    val normalizedDocument = traceReaderSection("OR.normalize") {
                        // The EPUB importer already normalizes its text and all ranges.
                        if (book.format == "epub") loaded else normalizeReadingDocument(loaded)
                    }
                    if (book.format == "epub") {
                        // EPUB character offsets are valid only for the exact imported spine text.
                        // Older builds did not store a text signature, so their saved offset cannot
                        // be proven compatible with the current package and must start at the beginning.
                        val hash = book.uri.hashCode()
                        val signatureKey = "epub_text_signature_$hash"
                        val currentSignature = epubTextSignature(normalizedDocument.text)
                        val previousSignature = prefs.getString(signatureKey, null)
                        if (previousSignature != currentSignature) {
                            prefs.edit()
                                .putInt("page_char_$hash", 0)
                                .putInt("jump_$hash", -1)
                                .putString(signatureKey, currentSignature)
                                .apply()
                        }
                    }
                    if (usesTextCache && (normalizedDocument.text != loaded.text ||
                        normalizedDocument.italicRanges != loaded.italicRanges
                    )) {
                        saveCachedBookText(
                            context, book.uri, normalizedDocument.text, normalizedDocument.italicRanges
                        )
                    }
                    val corrected = traceReaderSection("OR.corrections") {
                        applyWordCorrectionsToDocument(
                            context, book.uri, normalizedDocument, book.collection
                        )
                    }
                    normalizedDocument to corrected
                }
                if (book.format == "pdf") {
                    val hash = book.uri.hashCode()
                    val sheet = pdfPrefs.getInt("page_$hash",0)
                    val requested = prefs.getInt("page_char_$hash",0)
                    val anchors = correctedDocument.blocks.filter { it.marker?.startsWith(com.openreader.pdf.PDF_SOURCE) == true }
                    fun pageOf(block: DocumentBlock) = block.marker!!.substringAfter(':').toInt()
                    val savedSheet = anchors.lastOrNull { it.range.start <= requested }?.let { pageOf(it) }
                    val fromSheet = pdfPrefs.getBoolean("fromSheet_$hash",false) || !prefs.contains("page_char_$hash")
                    if (fromSheet && sheet != savedSheet && prefs.getInt("jump_$hash",-1) < 0) {
                        val target = anchors.firstOrNull { pageOf(it) >= sheet } ?: anchors.lastOrNull()
                        prefs.edit().putInt("page_char_$hash",target?.range?.start ?: 0).apply()
                    }
                    pdfPrefs.edit().remove("fromSheet_$hash").apply()
                }
                content = correctedDocument.text
                inlineStyles = correctedDocument.styles
                semanticBlocks = correctedDocument.blocks
                semanticResources = loaded.resources
                italicRanges = correctedDocument.styles.filter { it.italic }.map { it.range }
                if (book.format != "pdf") ReaderSessionCache.put(book.uri, content, italicRanges, inlineStyles, semanticBlocks, semanticResources)
                val loadedIndex = books.indexOfFirst { it.uri == book.uri }
                if (loadedIndex >= 0 && books[loadedIndex].length != loaded.text.length) {
                    migrateSavedImageOffsets(
                        context,
                        book.uri,
                        books[loadedIndex].length,
                        loaded.text.length,
                        loaded.blocks
                    )
                    books[loadedIndex] = books[loadedIndex].copy(length = loaded.text.length)
                    saveBooks(context, books)
                }
                loadedBookUri = book.uri
                // A confirmed pre-674 title must survive another EPUB/FB2 import.
                if (!book.manual && !context.getSharedPreferences("content_matches", 0)
                        .contains("undo_" + structureKey(book.uri)) && (book.format == "fb2" || book.format == "epub")) {
                    val sourceName = nameHintDisplayName(context, Uri.parse(book.uri)).substringBeforeLast(".")
                    if (book.title == sourceName || book.title.startsWith("openreader_") || book.author.isBlank()) {
                        val index = books.indexOfFirst { it.uri == book.uri }
                        if (index >= 0) {
                            books[index] = books[index].copy(title = if ((book.title == sourceName || book.title.startsWith("openreader_")) && loaded.title.isNotBlank()) loaded.title else book.title, author = loaded.author.ifBlank { book.author })
                            saveBooks(context, books)
                        }
                    }
                }
            } catch (e: Throwable) {
                if (e !is Exception && e !is OutOfMemoryError && e !is StackOverflowError) throw e
                if (e !is kotlinx.coroutines.CancellationException) {
                    // Log the failure type without file names, book content or exception messages.
                    if (com.openreader.BuildConfig.DEBUG) android.util.Log.e("OpenReaderReader", "Import failed (${book.format}): ${e.javaClass.simpleName}")
                }
                // LaunchedEffect is cancelled when its key changes or it leaves composition.
                // Do not turn normal cancellation into a visible file-opening error.
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException
                ) throw e

                if (book.format == "pdf") {
                    // Prefer selectable/reflowable text for digital PDFs. If extraction fails
                    // (for example, an image-only scan), keep the existing page-rendering reader.
                    currentBookUri = null
                    prefs.edit().remove("active_book_uri").apply()
                    content = ""
                    italicRanges = emptyList()
                    inlineStyles = emptyList()
                    semanticBlocks = emptyList()
                    semanticResources = emptyList()
                    context.startActivity(
                        android.content.Intent(context, com.openreader.pdf.SimplePdfActivity::class.java).apply {
                            data = Uri.parse(book.uri)
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    )
                    return@LaunchedEffect
                }

                currentBookUri = null
                content = ""
                italicRanges = emptyList()
                inlineStyles = emptyList()
                semanticBlocks = emptyList()
                semanticResources = emptyList()
                error = book.format.uppercase() + " · " + importProblem(labels, e)
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                scanFolders = scanFolders + uri.toString()
                prefs.edit().putStringSet("book_folders", scanFolders.toSet()).apply()
                scanMessage = labels.getString(R.string.rc_folder_ok)
            } catch (e: Exception) {
                error = labels.getString(R.string.rc_access)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                val mime = context.contentResolver.getType(uri) ?: ""
                val displayName = nameHintDisplayName(context, uri)
                val extra = extraFormat(displayName, mime)
                val isFb2 = mime.contains("fb2", true) || nameHintFb2(context, uri)
                val isEpub = mime.contains("epub", true) || displayName.endsWith(".epub", ignoreCase = true)
                val isPdf = mime.contains("pdf", true) || displayName.endsWith(".pdf", ignoreCase = true)
                val isDocx = mime.contains("wordprocessingml", true) || displayName.endsWith(".docx", ignoreCase = true)
                val isRtf = displayName.endsWith(".rtf", ignoreCase = true) || mime.contains("rtf", true)
                val isDoc = mime.contains("msword", true) || displayName.endsWith(".doc", ignoreCase = true)
                val isMobi = displayName.endsWith(".mobi", true) || displayName.endsWith(".prc", true)
                val isAzw3 = displayName.endsWith(".azw3", true) || displayName.endsWith(".azw", true)
                require(extra != null || isFb2 || isEpub || isPdf || isDocx || isRtf || isDoc || isMobi || isAzw3 || mime.startsWith("text/") || mime == "application/octet-stream" || mime.isBlank()) {
                    "Этот формат пока не поддерживается. Сейчас доступны TXT, FB2, FB2.ZIP, EPUB, PDF, DOC, DOCX, ODT, RTF, MD, HTML, CBZ, MOBI, AZW3."
                }
                val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: labels.getString(R.string.rc_book) + " TXT"
                val roots = sharedVolumes(context)
                val identity = bookIdentity(uri.toString(), roots)
                val broadAccess = hasSharedAccess(context)
                val existing = books.firstOrNull { it.uri == uri.toString() } ?: books.firstOrNull {
                    bookIdentity(it.uri, roots) == identity && (broadAccess || !it.uri.startsWith("file:"))
                }
                val proposed = existing?.title ?: name.substringBeforeLast(".").ifBlank { name }
                val format = extra ?: when { isEpub -> "epub"; isFb2 -> "fb2"; isPdf -> "pdf"; isDocx -> "docx"; isRtf -> "rtf"; isDoc -> "doc"; isMobi -> "mobi"; isAzw3 -> "azw3"; else -> "txt" }
                val book = existing ?: LocalBook(uri.toString(), proposed, format, addedAt = System.currentTimeMillis())
                if (existing != null) {
                    books[books.indexOf(existing)] = book
                    saveBooks(context, books)
                } else {
                    books.add(0, book)
                    saveBooks(context, books)
                }
                openBook(book)
            } catch (e: Exception) {
                error = importProblem(labels, e)
            }
        }
    }

    LaunchedEffect(externalBook, booksLoaded) {
        if (externalBook != null && booksLoaded) {
            try {
                val imported = withContext(Dispatchers.IO) {
                    val filename = nameHintDisplayName(context, externalBook).ifBlank { labels.getString(R.string.rc_book) }
                    val format = extraFormat(filename, context.contentResolver.getType(externalBook).orEmpty()) ?: when {
                        filename.endsWith(".epub", true) || context.contentResolver.getType(externalBook)?.contains("epub", true) == true -> "epub"
                        filename.endsWith(".fb2", true) || context.contentResolver.getType(externalBook)?.contains("fb2", true) == true -> "fb2"
                        filename.endsWith(".pdf", true) || context.contentResolver.getType(externalBook)?.contains("pdf", true) == true -> "pdf"
                        filename.endsWith(".docx", true) || context.contentResolver.getType(externalBook)?.contains("wordprocessingml", true) == true -> "docx"
                        filename.endsWith(".rtf", true) || context.contentResolver.getType(externalBook)?.contains("rtf", true) == true -> "rtf"
                        filename.endsWith(".doc", true) || context.contentResolver.getType(externalBook)?.contains("msword", true) == true -> "doc"
                        filename.endsWith(".mobi", true) || filename.endsWith(".prc", true) -> "mobi"
                        filename.endsWith(".azw3", true) || filename.endsWith(".azw", true) -> "azw3"
                        else -> {
                            val signature = context.contentResolver.openInputStream(externalBook)?.use { input ->
                                ByteArray(4).also { input.read(it) }
                            }
                            if (signature != null && signature.size == 4 &&
                                signature[0] == 80.toByte() && signature[1] == 75.toByte() &&
                                signature[2] == 3.toByte() && signature[3] == 4.toByte()) {
                                if (filename.endsWith(".docx", true)) "docx" else "epub"
                            } else if (signature != null && signature.size >= 4 && signature[0] == 37.toByte() && signature[1] == 80.toByte() && signature[2] == 68.toByte() && signature[3] == 70.toByte()) "pdf" else "txt"
                        }
                    }
                    val folder = java.io.File(context.filesDir, "imported_books").apply { mkdirs() }
                    val suffix = if (format in setOf("md","html","odt","fbz","cbz")) ".$format" else when (format) { "epub" -> ".epub"; "fb2" -> ".fb2"; "pdf" -> ".pdf"; "docx" -> ".docx"; "doc" -> ".doc"; "rtf" -> ".rtf"; "mobi" -> ".mobi"; "azw3" -> ".azw3"; else -> ".txt" }
                    val file = java.io.File.createTempFile("openreader_", suffix, folder)
                    try {
                        context.contentResolver.openInputStream(externalBook)?.use { source ->
                            file.outputStream().use { target ->
                                val buffer = ByteArray(8192)
                                var total = 0L
                                while (true) {
                                    val count = source.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    val limit = if (format == "pdf" || format == "cbz") 512 else 35
                                    if (total > limit * 1_000_000L) error(tr("Лимит файла — $limit МБ.", "File limit: $limit MB."))
                                    target.write(buffer, 0, count)
                                }
                            }
                        } ?: error("Не удалось прочитать выбранный файл.")
                    } catch (e: Exception) { file.delete(); throw e }
                    LocalBook(Uri.fromFile(file).toString(), if (format == "epub") "openreader_" + file.nameWithoutExtension else filename.substringBeforeLast('.').ifBlank { filename }, format, addedAt = System.currentTimeMillis())
                }
                books.add(0, imported)
                saveBooks(context, books)
                openBook(imported)
            } catch (e: Exception) {
                // Preserve coroutine cancellation; it is not an import failure.
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = importProblem(labels, e)
            }
        }
    }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val name = nameHintDisplayName(context, uri)
                val extension = name.substringAfterLast('.', "").lowercase()
                require(extension == "ttf" || extension == "otf") { "Выберите файл шрифта TTF или OTF." }
                val directory = java.io.File(context.filesDir, "reader_fonts").apply { mkdirs() }
                val target = java.io.File(directory, "${scopeKey}custom_reader_font.$extension")
                context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                    ?: error("Не удалось прочитать файл шрифта.")
                Typeface.createFromFile(target)
                customFontPath = target.absolutePath
                selectedFont = "custom"
                prefs.edit().putString(scopeKey + "custom_reader_font_path", target.absolutePath).putString(scopeKey + "reader_font", "custom").apply()
                paginationRevision++
            } catch (e: Exception) {
                error = labels.getString(R.string.rc_font)
            }
        }
    }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = coverTargetUri
        if (uri != null && target != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val index = books.indexOfFirst { it.uri == target }
                if (index >= 0) { books[index] = books[index].copy(coverUri = uri.toString(), manual = true); saveBooks(context, books) }
            } catch (e: Exception) { error = labels.getString(R.string.rc_cover) }
        }
        coverTargetUri = null
    }

    var folds by remember { mutableStateOf(prefs.getBoolean("page_fold", !monochrome)) }
    var showControls by remember(currentBookUri) { mutableStateOf(false) }
    BookTheme(if (currentBook == null) libraryColors else remember(readerTheme) { bookColors(readerTheme == "dark", PageStyle(theme = readerTheme).background) }) {
        val drawerState = rememberDrawerState(DrawerValue.Closed)
        val drawerScope = rememberCoroutineScope()
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = currentBook == null,
            drawerContent = {
                ModalDrawerSheet {
                    Text("OpenReader", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(24.dp))
                    HorizontalDivider()
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        listOf(
                            Triple(Icons.Outlined.LibraryBooks, labels.getString(R.string.nav_library), 0),
                            Triple(Icons.Outlined.Star, labels.getString(R.string.nav_favorites), 1),
                            Triple(Icons.Outlined.CollectionsBookmark, labels.getString(R.string.ui_collections), 2),
                            Triple(Icons.Outlined.DoneAll, labels.getString(R.string.nav_finished), 3),
                            Triple(Icons.Outlined.BookmarkBorder, labels.getString(R.string.ui_bookmarks_and_quotes), 4),
                            Triple(Icons.Outlined.History, labels.getString(R.string.nav_history), 5)
                        ).forEach { (symbol, label, index) ->
                            NavigationDrawerItem(
                                label = { Text(label) },
                                icon = { Icon(symbol, null) },
                                selected = selectedTab == index,
                                onClick = { selectedTab = index; drawerScope.launch { drawerState.close() } },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                            )
                        }
                        HorizontalDivider(Modifier.padding(vertical = 12.dp))
                        NavigationDrawerItem(
                            label = { Text(com.openreader.uiString(com.openreader.R.string.ui_settings)) },
                            icon = { Icon(Icons.Outlined.Settings, null) },
                            selected = false,
                            onClick = { drawerScope.launch { drawerState.close() }; showSettings = true },
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
            }
        ) {
        Scaffold(
            // Reading uses the entire window. Only the overlay controls avoid the camera.
            contentWindowInsets = if (currentBook != null) WindowInsets(0, 0, 0, 0)
                else ScaffoldDefaults.contentWindowInsets,
            topBar = {
                if (currentBook == null && booksLoaded && !libraryTransitioning) {
                    TopAppBar(
                        title = { Text("OpenReader", style = MaterialTheme.typography.titleLarge) },
                        navigationIcon = {
                            IconButton(modifier = Modifier.semantics { contentDescription = labels.getString(R.string.nav_library) }, onClick = { drawerScope.launch { drawerState.open() } }) {
                                Icon(Icons.Outlined.Menu, null)
                            }
                        },
                        actions = {
                            if (selectedTab == 0) IconButton(onClick = {
                                searchingLibrary = !searchingLibrary
                                if (!searchingLibrary) libraryQuery = ""
                            }) {
                                Icon(if (searchingLibrary) Icons.Outlined.Close else Icons.Outlined.Search,
                                    labels.getString(if (searchingLibrary) R.string.ui_cancel_search else R.string.nav_search))
                            }
                            IconButton(modifier = Modifier.testTag("librarySettings").semantics { contentDescription = labels.getString(R.string.ui_settings) }, onClick = { showSettings = true }) {
                                Icon(Icons.Outlined.Settings, null)
                            }
                        }
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            Column(Modifier.fillMaxSize()) {
                if (currentBook != null) {
                    val book = currentBook!!
                    LaunchedEffect(loadedBookUri, book.uri) {
                        if (loadedBookUri == book.uri && content.isNotEmpty()) {
                            prefs.edit().putLong("lastRead_" + book.uri.hashCode(), System.currentTimeMillis()).apply()
                        }
                    }
                    val sourceBlocks = semanticBlocks
                    val indexKey = remember(book.uri) { "toc_" + structureKey(book.uri) }
                    var hidden by remember(indexKey, content) {
                        mutableStateOf(prefs.getStringSet(indexKey + "_hidden", emptySet()).orEmpty().toSet())
                    }
                    val index by key(book.uri, content, sourceBlocks) {
                        produceState<Structure?>(null, loadedBookUri) {
                            if (loadedBookUri == book.uri && content.isNotEmpty()) {
                                val source = content
                                value = withContext(Dispatchers.IO) {
                                    savedStructure(java.io.File(context.filesDir, "structure"), book.uri, source, sourceBlocks)
                                }
                            }
                        }
                    }
                    val report = remember(index, hidden) {
                        index?.let { data -> data.copy(chapters = data.chapters.filterNot { "${it.offset}:${it.title}" in hidden }) }
                    }
                    // Preserve the existing inline contents layout, including the legacy opt-out.
                    val semanticBlocks = remember(sourceBlocks, index) {
                        index?.takeIf { prefs.getBoolean(indexKey, true) }
                            ?.let { inlineContents(sourceBlocks, it.entries) } ?: sourceBlocks
                    }
                    val positionKey = "page_char_" + book.uri.hashCode()
                    var charPosition by rememberSaveable(book.uri) {
                        mutableIntStateOf(
                            (prefs.getInt("jump_" + book.uri.hashCode(), -1)
                                .takeIf { it >= 0 }
                                ?: prefs.getInt(positionKey, 0)).coerceAtLeast(0)
                        )
                    }
                    // Reload migrated progress only after the importer has produced the new text model.
                    LaunchedEffect(book.uri, loadedBookUri) {
                        if (loadedBookUri == book.uri) {
                            val jumpKey = "jump_" + book.uri.hashCode()
                            val pendingJump = prefs.getInt(jumpKey, -1)
                            charPosition = if (pendingJump >= 0) {
                                pendingJump
                            } else {
                                prefs.getInt(positionKey, charPosition)
                            }.coerceAtLeast(0)
                            if (pendingJump >= 0) prefs.edit()
                                .putInt(positionKey, charPosition).putInt(jumpKey, -1).apply()
                        }
                    }

                    val density = LocalDensity.current
                    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
                    Box(Modifier.fillMaxSize()) {
                        // Measure the exact inner viewport using the same padding modifier as
                        // the clipped text layer. This avoids estimating its size from the outer slot.
                        var readerContentViewportSize by remember(book.uri) {
                            mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)
                        }
                        val widthPx = readerContentViewportSize.width
                        val heightPx = readerContentViewportSize.height
                        val readerFontFamily = readingFamily(selectedFont, customFontPath)
                        // Material3 Text merges its style with LocalTextStyle.current.
                        // Pagination must measure the exact same effective style that Text renders.
                        val readerTextStyle = bookTextStyle(readerFontFamily, fontSize, readerSpacing, textAlignment, hyphenationEnabled)
                        // Wait until the window dimensions settle (system bars, keyboard,
                        // split-screen and returning from Recents can all resize the reader).
                        var stableBounds by remember { mutableStateOf<Pair<Int, Int>?>(null) }
                        LaunchedEffect(widthPx, heightPx) {
                            stableBounds = null
                            kotlinx.coroutines.delay(250)
                            stableBounds = widthPx to heightPx
                        }
                        val boundsStable = stableBounds == (widthPx to heightPx)

                        // Pagination depends only on stable layout inputs, never on the current page.
                        // This keeps page boundaries stable while moving forward or backward.
                        val indentSizeForLayout = if (paragraphIndentEnabled) paragraphIndent else 0f
                        // The overlay controls never change the text viewport. Reuse
                        // pagination through temporary height changes such as the keyboard.
                        val paginationStyleKey = remember(
                            content, italicRanges, inlineStyles, semanticBlocks, readerTextStyle,
                            indentSizeForLayout, widthPx, paginationRevision, book.format
                        ) { Any() }
                        val pageMapCache = remember(paginationStyleKey) { linkedMapOf<Int, ReaderPageMap>() }
                        var paginationError by remember(paginationStyleKey, heightPx) { mutableStateOf<String?>(null) }
                        val pageMap by key(content, italicRanges, inlineStyles, semanticBlocks, widthPx, heightPx, readerTextStyle, indentSizeForLayout, boundsStable, paginationRevision, book.format) {
                            produceState<ReaderPageMap?>(initialValue = pageMapCache[heightPx], content, italicRanges, inlineStyles, semanticBlocks, widthPx, heightPx, readerTextStyle, indentSizeForLayout, boundsStable, paginationRevision) {
                                if (value == null && boundsStable && widthPx > 0 && heightPx > 0) {
                                    val measuredMap = try { withContext(Dispatchers.Default) {
                                        val calculationContext = currentCoroutineContext()
                                        traceReaderSection("OR.paginate") {
                                            fun measurePages(style: TextStyle) = createChunkedPageMap(
                                                content, italicRanges, inlineStyles, semanticBlocks,
                                                semanticResources, indentSizeForLayout, style,
                                                widthPx, heightPx, textMeasurer,
                                                checkCancelled = { calculationContext.ensureActive() }
                                            )
                                            try {
                                                measurePages(readerTextStyle)
                                            } catch (e: Exception) {
                                                if (e is kotlinx.coroutines.CancellationException ||
                                                    readerTextStyle.textAlign != TextAlign.Justify) throw e
                                                if (com.openreader.BuildConfig.DEBUG) android.util.Log.w("OpenReader", "Justification fallback: ${e.javaClass.simpleName}")
                                                measurePages(readerTextStyle.copy(textAlign = TextAlign.Start))
                                                    .copy(forceStartAlignment = true)
                                            }
                                        }
                                    } } catch (e: Throwable) {
                                        if (e is kotlinx.coroutines.CancellationException) throw e
                                        if (e !is Exception && e !is OutOfMemoryError && e !is StackOverflowError) throw e
                                        if (com.openreader.BuildConfig.DEBUG) android.util.Log.e("OpenReader", "Pagination failed: ${e.javaClass.simpleName}")
                                        paginationError = if (e is OutOfMemoryError) {
                                            labels.getString(R.string.rc_oom)
                                        } else labels.getString(R.string.rc_layout)
                                        return@produceState
                                    }
                                    if (pageMapCache.size >= 4) pageMapCache.remove(pageMapCache.keys.first())
                                    pageMapCache[heightPx] = measuredMap
                                    value = measuredMap
                                }
                            }
                        }
                        val safePosition = charPosition.coerceIn(0, content.length)
                        val sheets = remember(sourceBlocks) {
                            if (book.format == "pdf") sourceBlocks.filter { it.marker?.startsWith(com.openreader.pdf.PDF_SOURCE) == true }
                            else emptyList()
                        }
                        fun sourcePage(offset: Int) = sheets.lastOrNull { it.range.start <= offset }?.marker?.substringAfter(':')?.toIntOrNull()
                        val sheet = sourcePage(safePosition)
                        fun saveOffset(offset: Int) {
                            prefs.edit().putInt(positionKey,offset).apply()
                            sourcePage(offset)?.let { pdfPrefs.edit().putInt("page_" + book.uri.hashCode(),it).apply() }
                        }
                        LaunchedEffect(sheet,loadedBookUri) {
                            if (sheet != null && loadedBookUri == book.uri && prefs.getInt(positionKey,0) == safePosition)
                                pdfPrefs.edit().putInt("page_" + book.uri.hashCode(),sheet).apply()
                        }
                        var lastReadyPageMap by remember(book.uri) { mutableStateOf<ReaderPageMap?>(null) }
                        var lastReadyStyleKey by remember(book.uri) { mutableStateOf<Any?>(null) }
                        LaunchedEffect(pageMap, paginationStyleKey) {
                            if (pageMap != null) {
                                lastReadyPageMap = pageMap
                                lastReadyStyleKey = paginationStyleKey
                            }
                        }
                        val displayPageMap = pageMap
                            ?: lastReadyPageMap.takeIf { lastReadyStyleKey === paginationStyleKey }
                        val displayStarts = displayPageMap?.starts
                        val page = displayStarts?.binarySearch(safePosition)?.let {
                            if (it >= 0) it else (-it - 2).coerceAtLeast(0)
                        } ?: 0
                        var previousPage by remember(displayPageMap, folds) { mutableStateOf<Int?>(null) }
                        var pull by remember(displayPageMap, page, folds, widthPx, heightPx, wordCorrectionEditMode) {
                            mutableStateOf<Pull?>(null)
                        }
                        var turnStart by remember(book.uri) { mutableFloatStateOf(0f) }
                        var turn by remember(book.uri) { mutableStateOf(0) }
                        var speechMenu by remember(book.uri) { mutableStateOf(false) }
                        val speech = rememberNarrator(content, book.uri) { start, _ ->
                            if (charPosition != start) {
                                charPosition = start
                                saveOffset(start)
                            }
                        }
                        if (speechMenu) SpeechMenu(speech, safePosition) { speechMenu = false }
                        fun moveTo(index: Int, start: Float = 0f) {
                            val pages = displayStarts ?: return
                            val target = index.coerceIn(0, pages.lastIndex)
                            val origin = pageAt(pages, charPosition)
                            if (target == origin) return
                            speech.stop()
                            turnStart = start
                            previousPage = if (folds && android.animation.ValueAnimator.areAnimatorsEnabled())
                                origin else null
                            turn = (kotlin.math.abs(turn) + 1) * if (pages[target] > charPosition) 1 else -1
                            searchHighlight = null
                            charPosition = pages[target]
                            // Persist the current position without blocking the UI thread.
                            saveOffset(charPosition)
                        }
                        var translating by remember(book.uri) { mutableStateOf(false) }
                        if (BuildConfig.HAS_TRANSLATION && translating) TranslationDialog(englishUi, content.substring(safePosition,
                            minOf(content.length, safePosition + 1800)), content, null, report?.chapters.orEmpty()) { translating = false }
                        val host = context as? MainActivity
                        DisposableEffect(host, book.uri, pageMap, boundsStable, folds) {
                            val starts = pageMap?.starts
                            if (host != null && boundsStable && !starts.isNullOrEmpty()) {
                                host.pageTurn = turn@{ delta ->
                                    if (currentBookUri != book.uri || loadedBookUri != book.uri ||
                                        content.isEmpty() || pageMap?.starts !== starts ||
                                        wordCorrectionEditMode || showCorrectionModePicker || wordToCorrect != null ||
                                        speechMenu || showReaderSettings || showSettings || showWhatsNew || quoteEditor ||
                                        translating || navigationMode != null || notesBook != null ||
                                        availableUpdate != null || error != null
                                    ) return@turn false
                                    // Read live state even for two presses before the next composition.
                                    val current = pageAt(starts, charPosition)
                                    pageTarget(current, starts.size, delta)?.let { moveTo(it) }
                                    true
                                }
                            }
                            onDispose { host?.pageTurn = null }
                        }
                        // Turns, speech and navigation persist their own offsets. Disposing an
                        // older composition must never overwrite a newer destination.
                        Box(Modifier.fillMaxSize()) {
                            if (showControls || showCorrectionModePicker) {
                                com.openreader.ui.ReaderTopBar(
                                    title = book.title, author = book.author,
                                    originalPdf = if (sheet == null) null else ({
                                        speech.stop()
                                        val hash = book.uri.hashCode()
                                        pdfPrefs.edit().putInt("page_$hash",sheet).putBoolean("original_$hash",true).apply()
                                        showOriginal(book)
                                    }),
                                    fontSize = fontSize,
                                    textAlignment = textAlignment,
                                    onAlignmentChange = {
                                        textAlignment = it
                                        paginationRevision++
                                        prefs.edit().putString(scopeKey + "text_alignment", it).apply()
                                    },
                                    onBack = {
                                        savedLibraryScrollPosition = libraryScrollState.value
                                        libraryWasAtBottom = libraryScrollState.maxValue > 0 &&
                                            libraryScrollState.value >= libraryScrollState.maxValue - 2
                                        closingMessage = closingBookPhrases.random()
                                        libraryTransitioning = true
                                        currentBookUri = null
                                        content = ""
                                    },
                                    onBookmark = {
                                        val key = "bookmarks_" + book.uri.hashCode()
                                        val items = org.json.JSONArray(prefs.getString(key, "[]") ?: "[]")
                                        if ((0 until items.length()).none { items.optInt(it) == charPosition }) {
                                            items.put(charPosition)
                                            prefs.edit().putString(key, items.toString()).apply()
                                        }
                                        notesBook = book
                                        notesMode = "Закладки"
                                    },
                                    onQuotes = {
                                        wordCorrectionEditMode = false
                                        quotePosition = charPosition
                                        quoteDraft = ""
                                        quoteEditor = true
                                    },
                                    onDecreaseText = {
                                        fontSize = (fontSize - 1).coerceAtLeast(12f)
                                        paginationRevision++
                                        prefs.edit().putFloat(scopeKey + "font_size", fontSize).apply()
                                    },
                                    onSettings = { showReaderSettings = true },
                                    onSpeech = { speechMenu = true },
                                    onTranslate = if (BuildConfig.HAS_TRANSLATION) ({ translating = true }) else null,
                                    onContents = { navigationMode = ReaderNavigationMode.CONTENTS },
                                    onSearch = { navigationMode = ReaderNavigationMode.SEARCH },
                                    english = englishUi,
                                    correctionMenuOpen = showCorrectionModePicker,
                                    onCorrectionMenuChange = { open ->
                                        showCorrectionModePicker = open
                                        showControls = false
                                    },
                                    onEditWord = { scope ->
                                        speech.stop()
                                        correctionScope = scope
                                        showCorrectionModePicker = false
                                        wordCorrectionEditMode = true
                                    },
                                    onIncreaseText = {
                                        fontSize = (fontSize + 1).coerceAtMost(32f)
                                        paginationRevision++
                                        prefs.edit().putFloat(scopeKey + "font_size", fontSize).apply()
                                    },
                                    // Keep the pencil as a popup anchor while both bars are hidden.
                                    modifier = Modifier.align(Alignment.TopCenter).zIndex(1f)
                                        .alpha(if (showCorrectionModePicker) 0f else 1f)
                                )
                            }
                            Box(
                                Modifier.fillMaxSize()
                                    .background(readerBackground).testTag("readingArea")
                                    .pointerInput(displayPageMap, page, folds, widthPx, heightPx, wordCorrectionEditMode) {
                                        if (displayStarts != null && !wordCorrectionEditMode) {
                                            trackPage(page, displayStarts.size, folds, { preview ->
                                                previousPage = null
                                                pull = preview
                                            }, { target, fraction -> moveTo(target, fraction) })
                                        }
                                    }
                                    .pointerInput(displayStarts, page, showControls, wordCorrectionEditMode) {
                                        if (!wordCorrectionEditMode) {
                                            detectTapGestures { tap ->
                                                when {
                                                    tap.x < size.width * 0.25f -> moveTo(page - 1)
                                                    tap.x > size.width * 0.75f -> moveTo(page + 1)
                                                    else -> showControls = !showControls
                                                }
                                            }
                                        }
                                    }
                            ) {
                                // This measurement layer is always composed, including while the
                                // loading state is visible, so pagination never waits on its own Text.
                                Box(
                                    Modifier.fillMaxSize()
                                        .padding(pageStyle.padding)
                                        .onSizeChanged { size ->
                                            if (readerContentViewportSize != size) readerContentViewportSize = size
                                        }
                                )
                                if (loadedBookUri == book.uri && content.isNotEmpty() && displayStarts != null) {
                                    PageFold(page, previousPage, turn, folds, readerBackground, pull, turnStart,
                                        { if (pull === it) pull = null }) { page ->
                                        var pageTextLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
                                        val pageTopPx = displayPageMap?.topOffsets?.getOrNull(page) ?: 0f
                                        val pageVisibleHeightPx = displayPageMap?.visibleHeights?.getOrNull(page) ?: heightPx.toFloat()
                                        // Render the same bounded layout used for measurement. Reflowing
                                        // a page substring can move its final line outside the viewport.
                                        val layoutStart = displayPageMap?.layoutStarts?.getOrNull(page) ?: 0
                                        val layoutEnd = displayPageMap?.layoutEnds?.getOrNull(page) ?: content.length
                                        val layoutText = remember(content, layoutStart, layoutEnd) { content.substring(layoutStart, layoutEnd) }
                                        val pageStart = displayStarts.getOrNull(page) ?: layoutStart
                                        val pageEnd = displayStarts.getOrNull(page + 1) ?: content.length
                                        val layoutBlocks = remember(semanticBlocks, layoutStart, layoutEnd) {
                                            semanticBlocks.filter { it.range.start < layoutEnd && it.range.end > layoutStart }
                                        }
                                        val layoutStyles = remember(inlineStyles, layoutStart, layoutEnd) {
                                            inlineStyles.filter { it.range.start < layoutEnd && it.range.end > layoutStart }
                                        }
                                        val layoutItalics = remember(italicRanges, layoutStart, layoutEnd) {
                                            italicRanges.filter { it.start < layoutEnd && it.end > layoutStart }
                                        }
                                            Box(
                                                Modifier.fillMaxSize()
                                                    .padding(pageStyle.padding)
                                            ) {
                                                Box(
                                                    Modifier.fillMaxWidth()
                                                        .height(with(density) {
                                                            (kotlin.math.ceil(pageVisibleHeightPx).toInt() + 2).coerceAtLeast(1).toDp()
                                                        })
                                                        .graphicsLayer { clip = true }
                                                ) {
                                                Text(
                                                    styledPage(
                                                        layoutText, layoutStart, layoutItalics, indentSizeForLayout,
                                                        startsAtParagraphBoundary = layoutStart == 0 || content[layoutStart - 1] == '\n',
                                                        inlineStyles = layoutStyles,
                                                        semanticBlocks = layoutBlocks,
                                                        imageResources = semanticResources,
                                                        searchHighlight = speech.highlight ?: searchHighlight,
                                                        leftAlignedParagraphs = displayPageMap?.leftAlignedParagraphs?.get(layoutStart).orEmpty()
                                                    ),
                                                    inlineContent = rememberBookInlineContent(
                                                        semanticResources, layoutBlocks, pageStart, pageEnd
                                                    ),
                                                    color = readerInk,
                                                    style = if (displayPageMap?.forceStartAlignment == true)
                                                        readerTextStyle.copy(textAlign = TextAlign.Start) else readerTextStyle,
                                                    onTextLayout = { pageTextLayout = it },
                                                    modifier = Modifier.fillMaxWidth()
                                                        .wrapContentHeight(align = Alignment.Top, unbounded = true)
                                                        .drawSemanticDecorations(
                                                            pageTextLayout, layoutText, layoutBlocks,
                                                            pageStart = layoutStart, verticalOffsetPx = pageTopPx, ink = readerInk
                                                        )
                                                        .graphicsLayer { translationY = -pageTopPx }
                                                        .pointerInput(wordCorrectionEditMode, page, pageTopPx) {
                                                            if (wordCorrectionEditMode) {
                                                                detectTapGestures { tap ->
                                                                    val offset = pageTextLayout?.getOffsetForPosition(tap)
                                                                    val selected = offset?.let { wordAt(layoutText, it) }
                                                                    if (selected != null) {
                                                                        wordToCorrect = selected
                                                                        correctionPosition = layoutStart + wordStartAt(layoutText, offset ?: 0)
                                                                        correctionDraft = ""
                                                                        wordCorrectionEditMode = false
                                                                    }
                                                                }
                                                            }
                                                        }
                                                )
                                                }
                                            }
                                    }
                                } else if (paginationError != null) {
                                    Text(
                                        paginationError.orEmpty(),
                                        color = readerInk,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.align(Alignment.Center).padding(24.dp)
                                    )
                                } else {
                                    ReaderLoadingState(openingMessage, readerBackground, readerInk)
                                }
                            }
                            if (wordCorrectionEditMode) {
                                FilledIconButton(
                                    onClick = { cancelWordSelection() },
                                    modifier = Modifier.align(Alignment.TopEnd).zIndex(2f)
                                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                        .padding(8.dp).size(48.dp),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = readerInk, contentColor = readerBackground
                                    )
                                ) {
                                    Icon(Icons.Outlined.Close, labels.getString(R.string.act_cancel))
                                }
                            }
                            if (!showControls && pageStyle.progress && !displayStarts.isNullOrEmpty()) {
                                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((page + 1f) / displayStarts.size)
                                    .height(1.dp).background(readerInk.copy(alpha = 0.45f)))
                            }
                            if (showControls) {
                                com.openreader.ui.ReaderBottomBar(
                                    pageIndex = page,
                                    pageCount = if (loadedBookUri == book.uri && content.isNotEmpty()) (displayStarts?.size ?: 1) else 0,
                                    onPrevious = { moveTo(page - 1) },
                                    onNext = { moveTo(page + 1) },
                                    onSelectPage = { moveTo(it) },
                                    english = englishUi,
                                    modifier = Modifier.align(Alignment.BottomCenter).zIndex(1f)
                                        .windowInsetsPadding(WindowInsets.safeDrawing.only(
                                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                                )
                            }
                        }
                        navigationMode?.let { mode ->
                            ReaderNavigationDialog(
                                mode = mode,
                                text = content,
                                report = report,
                                position = safePosition,
                                restoreHidden = if (hidden.isEmpty()) null else ({
                                    hidden = emptySet()
                                    prefs.edit().remove(indexKey + "_hidden").apply()
                                }),
                                hide = { chapter ->
                                    hidden = hidden + "${chapter.offset}:${chapter.title}"
                                    prefs.edit().putStringSet(indexKey + "_hidden", hidden).apply()
                                },
                                english = englishUi,
                                onDismiss = { navigationMode = null },
                                onNavigate = { offset, highlight ->
                                    speech.stop()
                                    charPosition = offset.coerceIn(0, content.length)
                                    searchHighlight = highlight
                                    saveOffset(charPosition)
                                    navigationMode = null
                                }
                            )
                        }

                    }
                } else if (!booksLoaded) {
                    LibraryLoadingState(startupMessage, appLoadingBackground, appLoadingForeground)
                } else {
                    Column(
                        Modifier.fillMaxSize()
                            // Keep the changing viewport hidden until its final scroll offset is restored.
                            .alpha(if (libraryTransitioning) 0f else 1f)
                            .verticalScroll(libraryScrollState)
                            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + libraryNavigationInset),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            labels.getString(listOf(R.string.nav_mine, R.string.nav_favorites, R.string.ui_collections, R.string.nav_finished, R.string.ui_bookmarks_and_quotes, R.string.nav_history)[selectedTab]),
                            style = MaterialTheme.typography.headlineMedium
                        )
                        if (selectedTab == 0) {
                            if (searchingLibrary) OutlinedTextField(
                                value = libraryQuery, onValueChange = { libraryQuery = it },
                                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("libraryQuery"),
                                label = { Text(labels.getString(R.string.nav_search)) })
                            ScanControls(scanFolders, books, { picker.launch(arrayOf("*/*")) },
                                { folderPicker.launch(null) }, scanMessage) { scanMessage = it }
                            HorizontalDivider()
                            if (booksLoaded && books.isEmpty()) {
                                Text(com.openreader.uiString(com.openreader.R.string.ui_no_books_yet_use_the_button_above_to_add_a_book))
                            }
                        }
                        if (selectedTab == 2) {
                            val collectionNames = (
                                (prefs.getStringSet("collections", emptySet()) ?: emptySet()) +
                                    books.map { it.collection }.filter { it.isNotBlank() }
                                ).filter { it.isNotBlank() }.distinct().sorted()
                            if (selectedCollectionName == null) {
                                    OutlinedButton(onClick = { collectionDialog = true }) {
                                    Text(labels.getString(R.string.nav_create))
                                }
                                if (collectionNames.isEmpty()) {
                                    Text(com.openreader.uiString(com.openreader.R.string.ui_no_collections_yet_create_a_collection_and_add_b))
                                }
                                collectionNames.forEach { name ->
                                    val count = books.count { it.collection == name }
                                    Card(
                                        onClick = { selectedCollectionName = name },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column {
                                                Text(name, style = MaterialTheme.typography.titleMedium)
                                                Text(com.openreader.bookCount(count), style = MaterialTheme.typography.bodySmall)
                                            }
                                            Text("›", style = MaterialTheme.typography.headlineMedium)
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(onClick = { selectedCollectionName = null }) {
                                        Text("‹ " + labels.getString(R.string.ui_collections))
                                    }
                                    Text(selectedCollectionName!!, style = MaterialTheme.typography.titleMedium)
                                }
                                OutlinedButton(onClick = { collectionDialog = true }) {
                                    Text(labels.getString(R.string.nav_create))
                                }
                            }
                        }
                        if (selectedTab != 0 || books.isNotEmpty()) {
                            fun sortLabel(value: String) = when (value) {
                                "Название" -> labels.getString(R.string.ui_title)
                                "Автор" -> labels.getString(R.string.ui_author)
                                "Жанр" -> labels.getString(R.string.nav_genre)
                                "Формат" -> labels.getString(R.string.nav_format)
                                "Прогресс" -> labels.getString(R.string.nav_progress)
                                else -> labels.getString(R.string.nav_added)
                            }
                            val sortedBooks = when (sortMode) {
                                "Название" -> books.sortedBy { it.title.lowercase() }
                                "Автор" -> books.sortedWith(compareBy<LocalBook> { it.author.lowercase() }.thenBy { it.title.lowercase() })
                                "Формат" -> books.sortedWith(compareBy<LocalBook> { it.format }.thenBy { it.title.lowercase() })
                                "Прогресс" -> books.sortedByDescending { b -> if (b.finished) 100 else if (b.length > 0) (prefs.getInt("page_char_" + b.uri.hashCode(), 0).toLong() * 100 / b.length).toInt() else 0 }
                                "Жанр" -> books.sortedBy { it.genre.lowercase() }
                                else -> books.sortedByDescending { it.addedAt }
                            }
                            if (selectedTab == 0) {
                                Box {
                                    TextButton(onClick = { sortExpanded = true }) { Text(com.openreader.uiString(com.openreader.R.string.ui_sort_by) + sortLabel(sortMode) + " ▾") }
                                    DropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                                        listOf("Добавление", "Название", "Автор", "Жанр", "Формат", "Прогресс").forEach { option ->
                                            DropdownMenuItem(text = { Text(sortLabel(option)) }, onClick = {
                                                sortMode = option; prefs.edit().putString("sort_mode", option).apply(); sortExpanded = false
                                            })
                                        }
                                    }
                                }
                            }
                            val query = libraryQuery.trim()
                            val listed = sortedBooks.filter { (selectedTab == 0 && !it.finished &&
                                (query.isEmpty() || it.title.contains(query, true) || it.author.contains(query, true) || it.format.contains(query, true))) || (selectedTab == 1 && it.favorite) || (selectedTab == 3 && it.finished) || (selectedTab == 2 && selectedCollectionName != null && it.collection == selectedCollectionName) }
                            if (selectedTab == 0 && query.isNotEmpty() && listed.isEmpty()) Text(com.openreader.bookCount(0))
                            listed.take(visibleBooks).forEach { book ->
                                key(book.uri) {
                                OutlinedCard(onClick = { detailsUri = book.uri }, modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                                    BoxWithConstraints(Modifier.fillMaxWidth().padding(bookGap)) {
                                        val coverWidth = (maxWidth - 204.dp).coerceIn(48.dp, 92.dp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(bookGap), verticalAlignment = Alignment.CenterVertically) {
                                            val cover by produceState<android.graphics.Bitmap?>(initialValue = null, book.uri, book.format, book.coverUri) {
                                                val cacheKey = book.coverUri.ifBlank { book.uri }
                                                value = coverBitmapCache.get(cacheKey) ?: withContext(Dispatchers.IO) {
                                                    val decoded = if (book.coverUri.isNotBlank()) {
                                                        safeCover(context, book.coverUri)
                                                    } else if (book.format == "fb2") {
                                                        loadFb2Cover(context, Uri.parse(book.uri))
                                                    } else null
                                                    if (decoded != null) coverBitmapCache.put(cacheKey, decoded)
                                                    decoded
                                                }
                                            }
                                            val coverAlpha by animateFloatAsState(
                                                targetValue = if (cover != null) 1f else 0f,
                                                animationSpec = tween(if (monochrome) 0 else 180),
                                                label = "coverFade"
                                            )
                                            Box(
                                                Modifier.width(coverWidth).height(128.dp).testTag("readCover")
                                                    .clickable(onClickLabel = labels.getString(R.string.ui_read)) { openBook(book) }
                                                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(6.dp)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (cover != null) {
                                                    Image(
                                                        bitmap = cover!!.asImageBitmap(),
                                                        contentDescription = labels.getString(R.string.nav_cover),
                                                        modifier = Modifier.fillMaxSize().alpha(coverAlpha),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                } else {
                                                    BookSpine(book.title)
                                                }
                                            }
                                            Column {
                                                Text(book.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                                if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(book.format.uppercase(), style = MaterialTheme.typography.labelSmall)
                                                 if (book.collection.isNotBlank()) {
                                                     Text(com.openreader.uiString(com.openreader.R.string.ui_collection) + ": ${book.collection}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                 }
                                                val percent = bookPercent(context, book) ?: 0
                                                LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                                                Text(com.openreader.uiString(com.openreader.R.string.ui_read_progress) + ": $percent%", style = MaterialTheme.typography.bodySmall)
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    IconButton(onClick = {
                                                        val i = books.indexOfFirst { it.uri == book.uri }
                                                        if (i >= 0) { books[i] = books[i].copy(favorite = !books[i].favorite); saveBooks(context, books) }
                                                    }) {
                                                        Icon(
                                                            imageVector = if (book.favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                                                            contentDescription = if (book.favorite) labels.getString(R.string.nav_unstar) else labels.getString(R.string.nav_star),
                                                            tint = if (book.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                        )
                                                    }
                                                    IconButton(onClick = {
                                                        val i = books.indexOfFirst { it.uri == book.uri }
                                                        if (i >= 0) { books[i] = books[i].copy(finished = !books[i].finished); saveBooks(context, books) }
                                                    }) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.DoneAll,
                                                            contentDescription = if (book.finished) labels.getString(R.string.nav_unread) else labels.getString(R.string.nav_read),
                                                            tint = if (book.finished) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                        )
                                                    }
                                                    IconButton(onClick = {
                                                        collectionTarget = book
                                                        collectionName = book.collection
                                                    }) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.LibraryBooks,
                                                            contentDescription = labels.getString(R.string.ui_add_to_collection),
                                                            tint = MaterialTheme.colorScheme.onSurface
                                                        )
                                                    }
                                                    Box {
                                                        IconButton(onClick = { menuBookUri = book.uri }) {
                                                            Icon(
                                                                imageVector = Icons.Outlined.MoreVert,
                                                                contentDescription = labels.getString(R.string.nav_menu)
                                                            )
                                                        }
                                                        DropdownMenu(expanded = menuBookUri == book.uri, onDismissRequest = { menuBookUri = null }) {
                                                        DropdownMenuItem(text = { Text(com.openreader.uiString(com.openreader.R.string.ui_edit_title_and_author)) }, onClick = {
                                                            editingBook = book; editedTitle = book.title; editedAuthor = book.author; menuBookUri = null
                                                        })
                                                        DropdownMenuItem(text = { Text(com.openreader.uiString(com.openreader.R.string.ui_change_cover)) }, onClick = {
                                                            menuBookUri = null; coverTargetUri = book.uri; coverPicker.launch(arrayOf("image/*"))
                                                        })
                                                        DropdownMenuItem(text = { Text(com.openreader.uiString(com.openreader.R.string.ui_bookmarks_and_quotes)) }, onClick = {
                                                            notesBook = book; notesMode = "Закладки"; menuBookUri = null
                                                        })
                                                        DropdownMenuItem(text = { Text(com.openreader.uiString(com.openreader.R.string.ui_add_to_collection)) }, onClick = {
                                                            collectionTarget = book; collectionName = book.collection; menuBookUri = null
                                                        })
                                                        DropdownMenuItem(text = { Text(com.openreader.uiString(com.openreader.R.string.ui_remove_from_library)) }, onClick = {
                                                            menuBookUri = null; bookToRemove = book
                                                        })
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                }
                            }
                            if (listed.size > visibleBooks) {
                                TextButton(onClick = { visibleBooks += 40 }) { Text(com.openreader.uiString(com.openreader.R.string.ui_show_more_remaining) + " ${listed.size - visibleBooks}") }
                            }
                        }
                        if (selectedTab == 4) {
                            var notesRefresh by remember { mutableIntStateOf(0) }
                            val allBookmarkRows = books.flatMap { sourceBook ->
                                val array = org.json.JSONArray(prefs.getString("bookmarks_" + sourceBook.uri.hashCode(), "[]") ?: "[]")
                                (0 until array.length()).mapNotNull { index ->
                                    val value = array.opt(index)
                                    val position = if (value is org.json.JSONObject) value.optInt("position", -1) else (value as? Number)?.toInt() ?: -1
                                    if (position < 0) null else Triple(sourceBook, position, index)
                                }
                            }
                            val allQuoteRows = books.flatMap { sourceBook ->
                                val array = org.json.JSONArray(prefs.getString("quotes_" + sourceBook.uri.hashCode(), "[]") ?: "[]")
                                (0 until array.length()).mapNotNull { index ->
                                    val entry = array.optJSONObject(index) ?: return@mapNotNull null
                                    Triple(sourceBook, entry, index)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = notesMode == "Закладки", onClick = { notesMode = "Закладки" }, label = { Text(notesRefresh.let { labels.getString(R.string.act_bookmarks) + " (${allBookmarkRows.size})" }) })
                                FilterChip(selected = notesMode == "Цитаты", onClick = { notesMode = "Цитаты" }, label = { Text(notesRefresh.let { labels.getString(R.string.nav_quotes) + " (${allQuoteRows.size})" }) })
                            }
                            if (notesMode == "Закладки") {
                                if (allBookmarkRows.isEmpty()) Text(com.openreader.uiString(com.openreader.R.string.ui_no_bookmarks_yet_add_one_while_reading))
                                allBookmarkRows.forEach { (sourceBook, position, index) ->
                                    val key = "bookmarks_" + sourceBook.uri.hashCode()
                                    val data = org.json.JSONArray(prefs.getString(key, "[]") ?: "[]")
                                    val raw = data.opt(index)
                                    val label = if (raw is org.json.JSONObject) raw.optString("label").ifBlank { labels.getString(R.string.nav_bookmark) } else labels.getString(R.string.nav_bookmark)
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(label, style = MaterialTheme.typography.titleMedium)
                                            Text(sourceBook.title, style = MaterialTheme.typography.bodyMedium)
                                            Text(com.openreader.uiString(com.openreader.R.string.ui_book_position) + ": $position", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                TextButton(onClick = {
                                                    prefs.edit().putInt("jump_" + sourceBook.uri.hashCode(), position).apply()
                                                    currentBookUri = sourceBook.uri
                                                }) { Text(com.openreader.uiString(com.openreader.R.string.ui_open)) }
                                                TextButton(onClick = {
                                                    val updated = org.json.JSONArray()
                                                    for (j in 0 until data.length()) if (j != index) updated.put(data.opt(j))
                                                    prefs.edit().putString(key, updated.toString()).apply()
                                                    notesRefresh++
                                                }) { Text(com.openreader.uiString(com.openreader.R.string.ui_delete)) }
                                            }
                                        }
                                    }
                                }
                            } else {
                                if (allQuoteRows.isEmpty()) Text(com.openreader.uiString(com.openreader.R.string.ui_no_quotes_yet_select_and_save_a_passage_while_re))
                                allQuoteRows.forEach { (sourceBook, entry, index) ->
                                    val key = "quotes_" + sourceBook.uri.hashCode()
                                    val data = org.json.JSONArray(prefs.getString(key, "[]") ?: "[]")
                                    val position = entry.optInt("position", 0)
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("«" + entry.optString("text") + "»", style = MaterialTheme.typography.bodyLarge)
                                            Text(sourceBook.title, style = MaterialTheme.typography.bodyMedium)
                                            Text(com.openreader.uiString(com.openreader.R.string.ui_book_position) + ": $position", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                TextButton(onClick = {
                                                    prefs.edit().putInt("jump_" + sourceBook.uri.hashCode(), position).apply()
                                                    currentBookUri = sourceBook.uri
                                                }) { Text(com.openreader.uiString(com.openreader.R.string.ui_open)) }
                                                TextButton(onClick = {
                                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(quoteLabel, entry.optString("text")))
                                                }) { Text(com.openreader.uiString(com.openreader.R.string.ui_copy)) }
                                                TextButton(onClick = {
                                                    val updated = org.json.JSONArray()
                                                    for (j in 0 until data.length()) if (j != index) updated.put(data.opt(j))
                                                    prefs.edit().putString(key, updated.toString()).apply()
                                                    notesRefresh++
                                                }) { Text(com.openreader.uiString(com.openreader.R.string.ui_delete)) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (selectedTab == 5) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                            val sources = books.toList()
                            val allCorrections by produceState<List<Pair<LocalBook, WordCorrection>>>(
                                emptyList(), sources, historyRefresh
                            ) {
                                value = withContext(Dispatchers.IO) {
                                    sources.flatMap { sourceBook ->
                                        ensureActive()
                                        loadWordCorrections(context, sourceBook.uri).map { sourceBook to it }
                                    }
                                }
                            }
                            val visibleCorrections = allCorrections.filter { it.second.scope == historyScopeTab }
                            TabRow(selectedTabIndex = if (historyScopeTab == "local") 0 else 1) {
                                Tab(
                                    selected = historyScopeTab == "local",
                                    onClick = { historyScopeTab = "local" },
                                    text = { Text(com.openreader.uiString(com.openreader.R.string.ui_local_corrections) + " (${allCorrections.count { it.second.scope == "local" }})") }
                                )
                                Tab(
                                    selected = historyScopeTab == "global",
                                    onClick = { historyScopeTab = "global" },
                                    text = { Text(com.openreader.uiString(com.openreader.R.string.ui_throughout_the_book) + " (${allCorrections.count { it.second.scope != "local" }})") }
                                )
                            }
                            Text(
                                if (historyScopeTab == "local")
                                    labels.getString(R.string.rc_local_help)
                                else
                                    labels.getString(R.string.rc_global_help),

                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (visibleCorrections.isEmpty()) {
                                Text(
                                    if (historyScopeTab == "local")
                                        labels.getString(R.string.rc_empty_local)
                                    else
                                        labels.getString(R.string.rc_empty_global)
                                )
                            }
                            visibleCorrections.forEach { (sourceBook, correction) ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(sourceBook.title, style = MaterialTheme.typography.titleMedium)
                                        Text("«${correction.original}» → «${correction.replacement}»", style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            if (correction.position >= 0) labels.getString(R.string.ui_book_position) + " ${correction.position}"
                                            else labels.getString(R.string.rc_old),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(
                                                enabled = correction.position >= 0,
                                                onClick = {
                                                    prefs.edit()
                                                        .putInt("page_char_" + sourceBook.uri.hashCode(), correction.position)
                                                        .putInt("jump_" + sourceBook.uri.hashCode(), correction.position)
                                                        .apply()
                                                    currentBookUri = sourceBook.uri
                                                }
                                            ) { Text(com.openreader.uiString(com.openreader.R.string.ui_go_to_location)) }
                                            TextButton(onClick = {
                                                historyEditingBook = sourceBook
                                                historyEditingOriginal = correction.original
                                                historyEditingScope = correction.scope
                                                historyPosition = correction.position
                                                historyDraft = correction.replacement
                                            }) { Text(com.openreader.uiString(com.openreader.R.string.ui_edit)) }
                                            TextButton(onClick = {
                                                val remaining = loadWordCorrections(context, sourceBook.uri)
                                                    .filterNot { it == correction }
                                                saveWordCorrections(context, sourceBook.uri, remaining)
                                                ReaderSessionCache.clear()
                                                if (correction.scope != "local") {
                                                    removeCollectionGlobalCorrection(context, sourceBook.collection, correction.original)
                                                }
                                                historyRefresh++
                                            }) { Text(com.openreader.uiString(com.openreader.R.string.ui_delete)) }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
            }
            if (currentBookUri == null && libraryTransitioning) {
                ClosingBookState(closingMessage, appLoadingBackground, appLoadingForeground)
            }
            }
        }
        }
        books.firstOrNull { it.uri == detailsUri && currentBookUri == null }?.let { target ->
            key(target.uri) {
                BookDetails(target, onBack = { detailsUri = null },
                    onRead = {
                        detailsUri = null
                        openBook(target)
                    },
                    update = { transform ->
                        val index = books.indexOfFirst { it.uri == target.uri }
                        if (index >= 0) {
                            books[index] = transform(books[index])
                            saveBooks(context, books)
                        }
                    },
                    collection = { collectionTarget = target; collectionName = target.collection },
                    chooseCover = { coverTargetUri = target.uri; coverPicker.launch(arrayOf("image/*")) },
                    notes = { notesBook = target; notesMode = "Закладки" },
                    remove = { bookToRemove = target })
            }
        }
        if (collectionDialog) {
            AlertDialog(
                onDismissRequest = { collectionDialog = false },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_new_collection)) },
                text = { OutlinedTextField(value = newCollection, onValueChange = { newCollection = it }, label = { Text(com.openreader.uiString(com.openreader.R.string.ui_title)) }) },
                confirmButton = { TextButton(onClick = {
                    if (newCollection.isNotBlank()) {
                        prefs.edit().putStringSet("collections", (prefs.getStringSet("collections", emptySet()) ?: emptySet()) + newCollection.trim()).apply()
                        selectedCollectionName = newCollection.trim()
                    }
                    collectionDialog = false; newCollection = ""
                }) { Text(com.openreader.uiString(com.openreader.R.string.ui_create)) } },
                dismissButton = { TextButton(onClick = { collectionDialog = false }) { Text(com.openreader.uiString(com.openreader.R.string.ui_cancel)) } }
            )
        }
        if (collectionTarget != null) {
            val target = collectionTarget!!
            AlertDialog(
                onDismissRequest = { collectionTarget = null },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_collection_for) + target.title + "»") },
                text = {
                    Column {
                        OutlinedTextField(value = collectionName, onValueChange = { collectionName = it }, label = { Text(com.openreader.uiString(com.openreader.R.string.ui_collection_name)) })
                        (prefs.getStringSet("collections", emptySet()) ?: emptySet()).forEach { name ->
                            TextButton(onClick = { collectionName = name }) { Text(name) }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = {
                    val i = books.indexOfFirst { it.uri == target.uri }
                    if (i >= 0) {
                        books[i] = books[i].copy(collection = collectionName.trim())
                        if (collectionName.isNotBlank()) {
                            prefs.edit().putStringSet("collections", (prefs.getStringSet("collections", emptySet()) ?: emptySet()) + collectionName.trim()).apply()
                        }
                        saveBooks(context, books)
                        addBookGlobalCorrectionsToCollection(context, target.uri, collectionName.trim())
                        ReaderSessionCache.clear()
                    }
                    collectionTarget = null
                }) { Text(com.openreader.uiString(com.openreader.R.string.ui_save)) } },
                dismissButton = { TextButton(onClick = { collectionTarget = null }) { Text(com.openreader.uiString(com.openreader.R.string.ui_cancel)) } }
            )
        }
        if (wordToCorrect != null && currentBook != null) {
            val selectedWord = wordToCorrect!!
            val editingBook = currentBook!!
            val savedCorrections = remember(editingBook.uri, selectedWord) {
                loadWordCorrections(context, editingBook.uri)
            }
            fun matchesSelection(rule: WordCorrection) = rule.scope == correctionScope &&
                (correctionScope != "local" || rule.position == correctionPosition)
            val existingCorrection = savedCorrections.firstOrNull {
                matchesSelection(it) && it.replacement.equals(selectedWord, ignoreCase = true)
            }
            val matchCount by produceState<Int?>(null, content, selectedWord, correctionScope) {
                if (correctionScope != "local") {
                    val source = content
                    value = withContext(Dispatchers.Default) { countWholeWordOccurrences(source, selectedWord) }
                }
            }
            var saving by remember { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { if (!saving) cancelWordSelection() },
                title = { Text(if (correctionScope == "local") labels.getString(R.string.act_local) else labels.getString(R.string.act_every)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = correctionDraft,
                            enabled = !saving,
                            onValueChange = { correctionDraft = it },
                            label = { Text(com.openreader.uiString(com.openreader.R.string.ui_new_word)) },
                            singleLine = true
                        )
                        Text(if (correctionScope == "local") labels.getString(R.string.act_single) else labels.getString(R.string.act_matches) + " ${matchCount?.toString() ?: "…"}", style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !saving && correctionDraft.trim().isNotEmpty() &&
                            !correctionDraft.trim().equals(selectedWord, ignoreCase = true),
                        onClick = {
                            val replacement = correctionDraft.trim()
                            if (saving) return@TextButton
                            saving = true
                            val bookUri = editingBook.uri
                            val source = content
                            val styles = inlineStyles
                            val blocks = semanticBlocks
                            val scope = correctionScope
                            val selectedPosition = correctionPosition
                            val original = existingCorrection?.original ?: selectedWord
                            val rule = WordCorrection(original, replacement, selectedPosition, scope)
                            val updated = savedCorrections.filterNot {
                                matchesSelection(it) && it.original.equals(original, ignoreCase = true)
                            } + rule
                            libraryScope.launch {
                                try {
                                    val corrected = withContext(Dispatchers.Default) {
                                        val ranges = styles.map { it.range } + blocks.map { it.range }
                                        val (newText, mapped) = if (scope == "local")
                                            replaceWordAtPositionWithRanges(source, selectedWord, replacement, selectedPosition, ranges)
                                        else replaceWholeWordWithRanges(source, selectedWord, replacement, ranges)
                                        CorrectedReadingDocument(
                                            newText,
                                            styles.mapIndexed { i, item -> item.copy(range = mapped[i]) },
                                            blocks.mapIndexed { i, item -> item.copy(range = mapped[styles.size + i]) }
                                        )
                                    }
                                    withContext(Dispatchers.IO) {
                                        saveWordCorrections(context, bookUri, updated)
                                        if (scope != "local") saveGlobalCorrectionToCollection(
                                            context, editingBook.collection, rule.copy(position = -1)
                                        )
                                    }
                                    ReaderSessionCache.clear()
                                    if (currentBookUri != bookUri) return@launch
                                    content = corrected.text
                                    inlineStyles = corrected.styles
                                    semanticBlocks = corrected.blocks
                                    italicRanges = inlineStyles.filter { it.italic }.map { it.range }
                                    ReaderSessionCache.put(bookUri, content, italicRanges, inlineStyles, semanticBlocks, semanticResources)
                                    cancelWordSelection()
                                    android.widget.Toast.makeText(context, labels.getString(R.string.act_saved), android.widget.Toast.LENGTH_SHORT).show()
                                } catch (e: Exception) {
                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                    error = labels.getString(R.string.rc_write_error)
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    ) { Text(com.openreader.uiString(com.openreader.R.string.ui_save)) }
                },
                dismissButton = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!saving && existingCorrection != null) {
                            TextButton(onClick = {
                                val bookUri = currentBook!!.uri
                                try {
                                    val remaining = savedCorrections.filterNot {
                                        it == existingCorrection
                                    }
                                    saveWordCorrections(context, bookUri, remaining)
                                    if (existingCorrection.scope != "local") {
                                        removeCollectionGlobalCorrection(context, currentBook!!.collection, existingCorrection.original)
                                        ReaderSessionCache.clear()
                                    }
                                    val originalText = readCachedBookText(context, bookUri) ?: content
                                    val originalRanges = readCachedItalicRanges(context, bookUri) ?: emptyList()
                                    val corrected = applyWordCorrectionsWithRanges(context, bookUri, originalText, originalRanges, currentBook!!.collection)
                                    content = corrected.first
                                    italicRanges = corrected.second
                                    ReaderSessionCache.put(bookUri, content, italicRanges)
                                    wordToCorrect = null
                                    correctionDraft = ""
                                    android.widget.Toast.makeText(context, labels.getString(R.string.act_deleted), android.widget.Toast.LENGTH_SHORT).show()
                                } catch (e: Exception) {
                                    error = labels.getString(R.string.rc_write_error)
                                }
                            }) { Text(com.openreader.uiString(com.openreader.R.string.ui_delete_correction)) }
                        }
                        TextButton(enabled = !saving, onClick = { cancelWordSelection() }) { Text(com.openreader.uiString(com.openreader.R.string.ui_cancel)) }
                    }
                }
            )
        }
        if (historyEditingBook != null) {
            val targetBook = historyEditingBook!!
            AlertDialog(
                onDismissRequest = { historyEditingBook = null; historyDraft = "" },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_edit_correction)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(targetBook.title, style = MaterialTheme.typography.bodySmall)
                        Text(com.openreader.uiString(com.openreader.R.string.ui_original_word) + ": «${historyEditingOriginal}»")
                        OutlinedTextField(
                            value = historyDraft,
                            onValueChange = { historyDraft = it },
                            label = { Text(com.openreader.uiString(com.openreader.R.string.ui_new_replacement)) },
                            singleLine = true
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = historyDraft.isNotBlank() &&
                            !historyDraft.trim().equals(historyEditingOriginal, ignoreCase = true),
                        onClick = {
                            val current = loadWordCorrections(context, targetBook.uri)
                            val updated = current.map { item ->
                                if (item.scope == historyEditingScope && (item.scope != "local" || item.position == historyPosition) &&
                                    item.original.equals(historyEditingOriginal, ignoreCase = true))
                                    item.copy(replacement = historyDraft.trim())
                                else item
                            }
                            saveWordCorrections(context, targetBook.uri, updated)
                            ReaderSessionCache.clear()
                            if (historyEditingScope != "local") {
                                saveGlobalCorrectionToCollection(
                                    context, targetBook.collection,
                                    WordCorrection(historyEditingOriginal, historyDraft.trim(), -1, "global")
                                )
                                ReaderSessionCache.clear()
                            }
                            historyEditingBook = null
                            historyDraft = ""
                            historyRefresh++
                        }
                    ) { Text(com.openreader.uiString(com.openreader.R.string.ui_save)) }
                },
                dismissButton = {
                    TextButton(onClick = { historyEditingBook = null; historyDraft = "" }) {
                        Text(com.openreader.uiString(com.openreader.R.string.ui_cancel))
                    }
                }
            )
        }
        if (quoteEditor && currentBook != null) {
            val book = currentBook!!
            AlertDialog(
                onDismissRequest = { quoteEditor = false },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_save_quote)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(com.openreader.uiString(com.openreader.R.string.ui_copy_a_passage_from_the_text_below_and_paste_it_))
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(content.drop(quotePosition.coerceIn(0, content.length)).take(1500), modifier = Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()))
                        }
                        OutlinedTextField(value = quoteDraft, onValueChange = { quoteDraft = it }, label = { Text(com.openreader.uiString(com.openreader.R.string.ui_quote_text)) }, minLines = 2, maxLines = 5)
                    }
                },
                confirmButton = { TextButton(enabled = quoteDraft.isNotBlank(), onClick = {
                    val key = "quotes_" + book.uri.hashCode()
                    val items = org.json.JSONArray(prefs.getString(key, "[]") ?: "[]")
                    items.put(org.json.JSONObject().put("position", quotePosition).put("text", quoteDraft.trim()))
                    prefs.edit().putString(key, items.toString()).apply()
                    quoteEditor = false
                }) { Text(com.openreader.uiString(com.openreader.R.string.ui_save)) } },
                dismissButton = { TextButton(onClick = { quoteEditor = false }) { Text(com.openreader.uiString(com.openreader.R.string.ui_cancel)) } }
            )
        }
        if (notesBook != null) {
            val target = notesBook!!
            val bookmarks = org.json.JSONArray(prefs.getString("bookmarks_" + target.uri.hashCode(), "[]") ?: "[]")
            val quotes = org.json.JSONArray(prefs.getString("quotes_" + target.uri.hashCode(), "[]") ?: "[]")
            AlertDialog(
                onDismissRequest = { notesBook = null },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_bookmarks_and_quotes_alt) + target.title) },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        Row {
                            TextButton(onClick = { notesMode = "Закладки" }) { Text(labels.getString(R.string.act_bookmarks)) }
                            TextButton(onClick = { notesMode = "Цитаты" }) { Text(labels.getString(R.string.nav_quotes)) }
                        }
                        if (notesMode == "Закладки") {
                            if (bookmarks.length() == 0) Text(com.openreader.uiString(com.openreader.R.string.ui_no_bookmarks_yet))
                            for (i in 0 until bookmarks.length()) {
                                val pos = bookmarks.optInt(i)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(modifier = Modifier.weight(1f), onClick = {
                                        prefs.edit().putInt("page_char_" + target.uri.hashCode(), pos).putInt("jump_" + target.uri.hashCode(), pos).apply()
                                        currentBookUri = target.uri
                                        bookmarkPosition = pos
                                        notesBook = null
                                    }) { Text(com.openreader.uiString(com.openreader.R.string.ui_location) + (i + 1) + " · " + pos) }
                                    TextButton(onClick = {
                                        val updated = org.json.JSONArray()
                                        for (j in 0 until bookmarks.length()) if (j != i) updated.put(bookmarks.optInt(j))
                                        prefs.edit().putString("bookmarks_" + target.uri.hashCode(), updated.toString()).apply()
                                        notesBook = null
                                    }) { Text("✕") }
                                }
                            }
                        } else {
                            if (quotes.length() == 0) Text(com.openreader.uiString(com.openreader.R.string.ui_no_quotes_yet))
                            for (i in 0 until quotes.length()) {
                                val entry = quotes.optJSONObject(i) ?: continue
                                Text(entry.optString("text"))
                                Row {
                                    TextButton(onClick = {
                                        val pos = entry.optInt("position")
                                        prefs.edit().putInt("page_char_" + target.uri.hashCode(), pos).putInt("jump_" + target.uri.hashCode(), pos).apply()
                                        currentBookUri = target.uri; bookmarkPosition = pos; notesBook = null
                                    }) { Text(com.openreader.uiString(com.openreader.R.string.ui_go_to)) }
                                    TextButton(onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(quoteLabel, entry.optString("text")))
                                    }) { Text(com.openreader.uiString(com.openreader.R.string.ui_copy)) }
                                    TextButton(onClick = {
                                        val updated = org.json.JSONArray()
                                        for (j in 0 until quotes.length()) if (j != i) updated.put(quotes.getJSONObject(j))
                                        prefs.edit().putString("quotes_" + target.uri.hashCode(), updated.toString()).apply()
                                        notesBook = null
                                    }) { Text("✕") }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { notesBook = null }) { Text(com.openreader.uiString(com.openreader.R.string.ui_close)) } }
            )
        }
        if (bookToRemove != null) {
            val target = bookToRemove!!
            AlertDialog(
                onDismissRequest = { bookToRemove = null },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_remove_book)) },
                text = { Text("«" + target.title + "»\n" + labels.getString(R.string.act_remove)) },
                confirmButton = {
                    TextButton(onClick = {
                        books.removeAll { it.uri == target.uri }
                        detailsUri = null
                        saveBooks(context, books)
                        if (currentBookUri == target.uri) currentBookUri = null
                        bookToRemove = null
                    }) { Text(com.openreader.uiString(com.openreader.R.string.ui_remove)) }
                },
                dismissButton = { TextButton(onClick = { bookToRemove = null }) { Text(com.openreader.uiString(com.openreader.R.string.ui_cancel)) } }
            )
        }
        if (BuildConfig.DEBUG && availableUpdate != null && !showWhatsNew) {
            AlertDialog(
                onDismissRequest = { prefs.edit().putString("update_notice_seen", availableUpdate).apply(); availableUpdate = null },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_update_available)) },
                text = { Text(com.openreader.uiString(com.openreader.R.string.ui_a_new_version_of_openreader_is_available_downloa)) },
                confirmButton = {
                    TextButton(onClick = {
                        val version = availableUpdate
                        prefs.edit().putString("update_notice_seen", version).apply()
                        availableUpdate = null
                        if (version != null) {
                            val url = "https://github.com/ZeroX387/OpenReader-Android/releases/tag/v" + version
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }) { Text(com.openreader.uiString(com.openreader.R.string.ui_download)) }
                },
                dismissButton = { TextButton(onClick = { prefs.edit().putString("update_notice_seen", availableUpdate).apply(); availableUpdate = null }) { Text(com.openreader.uiString(com.openreader.R.string.ui_later)) } }
            )
        }
        if (showWhatsNew) {
            AlertDialog(
                onDismissRequest = {
                    prefs.edit().putString("last_seen_version", appVersion).apply()
                    showWhatsNew = false
                },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_new_in_openreader) + " $appVersion") },
                text = { Text(currentReleaseNotes) },
                confirmButton = {
                    TextButton(onClick = {
                        prefs.edit().putString("last_seen_version", appVersion).apply()
                        showWhatsNew = false
                    }) { Text(com.openreader.uiString(com.openreader.R.string.ui_got_it)) }
                }
            )
        }
        if (showReaderSettings && profileOpen) {
            ProfileDialog(prefs, ReadingProfile(pageStyle, fontSize, selectedFont, readerSpacing, textAlignment,
                hyphenationEnabled, paragraphIndentEnabled, paragraphIndent), customFontPath, { profileOpen = false }) { profile ->
                profile.write(prefs, scope = scopeKey)
                pageStyle = profile.style
                fontSize = profile.size
                selectedFont = profile.font
                readerSpacing = profile.spacing
                textAlignment = profile.alignment
                hyphenationEnabled = profile.hyphens
                paragraphIndentEnabled = profile.indentEnabled
                paragraphIndent = profile.indent
                profileOpen = false
                showReaderSettings = false
            }
        } else if (showReaderSettings) {
            AlertDialog(
                onDismissRequest = { showReaderSettings = false },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_reading_appearance)) },
                text = {
                    Column(
                        Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())
                    ) {
                        Row(Modifier.fillMaxWidth().toggleable(folds, role = androidx.compose.ui.semantics.Role.Switch) {
                            folds = it
                            prefs.edit().putBoolean("page_fold", folds).apply()
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(labels.getString(R.string.fold))
                                if (!folds) Text(labels.getString(R.string.instant), style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = folds, onCheckedChange = null)
                        }
                        com.openreader.ui.ReaderAppearanceSettings(
                            readerTheme = readerTheme,
                            fontSize = fontSize,
                            fontChoice = selectedFont,
                            hasCustomFont = customFontPath.isNotBlank() && java.io.File(customFontPath).isFile,
                            customFontPath = customFontPath,
                            onFontChoiceChange = {
                                selectedFont = it
                                paginationRevision++
                                prefs.edit().putString(scopeKey + "reader_font", it).apply()
                            },
                            onChooseCustomFont = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream")) },
                            readerSpacing = readerSpacing,
                            style = pageStyle,
                            bookOptions = {
                                Row(Modifier.fillMaxWidth().testTag("personal").toggleable(personal, role = androidx.compose.ui.semantics.Role.Switch) { enabled ->
                                    if (enabled) {
                                        ReadingProfile(pageStyle, fontSize, selectedFont, readerSpacing, textAlignment,
                                            hyphenationEnabled, paragraphIndentEnabled, paragraphIndent).write(prefs, scope = bookScope)
                                        prefs.edit().putString(bookScope + "custom_reader_font_path", customFontPath).apply()
                                    } else {
                                        val editor = prefs.edit()
                                        prefs.all.keys.filter { it.startsWith(bookScope) }.forEach { editor.remove(it) }
                                        editor.apply()
                                    }
                                    personal = enabled
                                }, verticalAlignment = Alignment.CenterVertically) {
                                    Text(uiString(R.string.personal), Modifier.weight(1f))
                                    Switch(personal, null)
                                }
                            },
                            onProfiles = { profileOpen = true },
                            hyphenationEnabled = hyphenationEnabled,
                            onHyphenationChange = {
                                hyphenationEnabled = it
                                paginationRevision++
                                prefs.edit().putBoolean(scopeKey + "hyphenation_enabled", it).apply()
                            },
                            paragraphIndentEnabled = paragraphIndentEnabled,
                            paragraphIndent = paragraphIndent,
                            onParagraphIndentEnabledChange = {
                                paragraphIndentEnabled = it
                                paginationRevision++
                                prefs.edit().putBoolean(scopeKey + "paragraph_indent_enabled", it).apply()
                            },
                            onParagraphIndentChange = {
                                paragraphIndent = it
                                paginationRevision++
                                prefs.edit().putFloat(scopeKey + "paragraph_indent_sp", it).apply()
                            },
                            onThemeChange = {
                                pageStyle = pageStyle.copy(theme = it, paper = null, ink = null)
                                val editor = prefs.edit()
                                if (!personal) editor.putString("reader_theme", it)
                                pageStyle.write(editor, scopeKey + "flow.")
                                editor.apply()
                            },
                            onFontSizeChange = {
                                fontSize = it
                                paginationRevision++
                                prefs.edit().putFloat(scopeKey + "font_size", it).apply()
                            },
                            onSpacingChange = {
                                readerSpacing = it
                                paginationRevision++
                                prefs.edit().putFloat(scopeKey + "reader_spacing", it).apply()
                            }
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { showReaderSettings = false }) { Text(com.openreader.uiString(com.openreader.R.string.ui_done)) } }
            )
        }
        var showLicenses by remember { mutableStateOf(false) }
        if (showLicenses) {
            val notices by produceState(emptyList<String>(), context) {
                value = withContext(Dispatchers.IO) {
                    buildList<String> {
                        fun appendPages(input: java.io.InputStream) {
                            input.bufferedReader().useLines { lines ->
                                val page = StringBuilder()
                                for (line in lines) {
                                    page.appendLine(line)
                                    if (page.length >= 1800) {
                                        add(page.toString())
                                        page.clear()
                                    }
                                }
                                if (page.isNotEmpty()) add(page.toString())
                            }
                        }
                        appendPages(context.resources.openRawResource(R.raw.third_party))
                        if (editionNotice.isNotBlank()) add(editionNotice)
                        appendPages(context.resources.openRawResource(R.raw.merriweather_license))
                        appendPages(context.assets.open("dependency_notices.txt"))
                    }
                }
            }
            AlertDialog(onDismissRequest = { showLicenses = false },
                title = { Text(labels.getString(R.string.rc_license)) },
                text = {
                    androidx.compose.foundation.lazy.LazyColumn {
                        items(notices.size) { index -> Text(notices[index]) }
                    }
                },
                confirmButton = { TextButton(onClick = { showLicenses = false }) { Text(labels.getString(R.string.ui_close)) } })
        } else if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text(labels.getString(R.string.ui_settings)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(labels.getString(R.string.nav_appearance))
                        listOf("system" to labels.getString(R.string.nav_system), "light" to labels.getString(R.string.nav_light), "dark" to labels.getString(R.string.nav_dark)).forEach { (value, label) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = themeChoice == value, onClick = {
                                    themeChoice = value
                                    prefs.edit().putString("theme", value).apply()
                                })
                                Text(label, modifier = Modifier.clickable {
                                    themeChoice = value
                                    prefs.edit().putString("theme", value).apply()
                                })
                            }
                        }
                        HorizontalDivider()
                        Text(labels.getString(R.string.nav_language))
                        val languages = linkedMapOf("system" to labels.getString(R.string.nav_system),
                            "ru" to "Русский", "en" to "English", "es" to "Español", "de" to "Deutsch",
                            "fr" to "Français", "zh" to "简体中文", "ja" to "日本語")
                        var languageExpanded by remember { mutableStateOf(false) }
                        OutlinedButton(modifier = Modifier.testTag("chooseLanguage"), onClick = { languageExpanded = true }) {
                            Text(languages[languageChoice].orEmpty() + " ▾")
                        }
                        DropdownMenu(expanded = languageExpanded, onDismissRequest = { languageExpanded = false }) {
                            languages.forEach { (code, label) ->
                                DropdownMenuItem(modifier = Modifier.testTag("lang_$code"), text = { Text(label) }, onClick = {
                                    languageChoice = code
                                    prefs.edit().putString("language", code).apply()
                                    languageExpanded = false
                                })
                            }
                        }
                        HorizontalDivider()
                        TextButton(onClick = { showLicenses = true }) { Text(labels.getString(R.string.rc_license)) }
                        LocalTools(books)
                        if (BuildConfig.DEBUG) {
                            Text(labels.getString(R.string.nav_updates))
                            Text(updateStatus.ifBlank { labels.getString(R.string.nav_unchecked) }, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = { updateCheck++ }) { Text(labels.getString(R.string.nav_check)) }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text(labels.getString(R.string.ui_done)) } }
            )
        }
        if (editingBook != null) {
            AlertDialog(
                onDismissRequest = { editingBook = null },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_book_details)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(value = editedTitle, onValueChange = { editedTitle = it }, label = { Text(com.openreader.uiString(com.openreader.R.string.ui_title)) }, singleLine = true)
                        OutlinedTextField(value = editedAuthor, onValueChange = { editedAuthor = it }, label = { Text(com.openreader.uiString(com.openreader.R.string.ui_author)) }, singleLine = true)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val original = editingBook
                        val newTitle = editedTitle.trim()
                        if (original != null && newTitle.isNotEmpty()) {
                            val index = books.indexOfFirst { it.uri == original.uri }
                            if (index >= 0) books[index] = books[index].copy(title = newTitle, author = editedAuthor.trim(), manual = true)
                            // The selected book is derived from the updated library list.
                            saveBooks(context, books)
                            editingBook = null
                        }
                    }) { Text(com.openreader.uiString(com.openreader.R.string.ui_save)) }
                },
                dismissButton = { TextButton(onClick = { editingBook = null }) { Text(com.openreader.uiString(com.openreader.R.string.ui_cancel)) } }
            )
        }
        if (error != null) {
            AlertDialog(
                onDismissRequest = { error = null },
                title = { Text(com.openreader.uiString(com.openreader.R.string.ui_unable_to_open_file)) },
                text = { Text(error ?: "") },
                confirmButton = { TextButton(onClick = { error = null }) { Text(com.openreader.uiString(com.openreader.R.string.ui_got_it)) } }
            )
        }
    }
}
}

@Composable
internal fun readingFamily(selectedFont: String, customFontPath: String): FontFamily =
    remember(selectedFont, customFontPath) {
        when (selectedFont) {
            "merriweather" -> FontFamily(
                Font(R.font.merriweather_regular, FontWeight.Normal),
                Font(R.font.merriweather_italic, FontWeight.Normal, FontStyle.Italic),
                Font(R.font.merriweather_bold, FontWeight.Bold),
                Font(R.font.merriweather_bold_italic, FontWeight.Bold, FontStyle.Italic)
            )
            "sans" -> FontFamily(Typeface.create("sans-serif", Typeface.NORMAL))
            "sans-condensed" -> FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))
            "sans-light" -> FontFamily(Typeface.create("sans-serif-light", Typeface.NORMAL))
            "sans-medium" -> FontFamily(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            "sans-black" -> FontFamily(Typeface.create("sans-serif-black", Typeface.NORMAL))
            "mono" -> FontFamily(Typeface.create("monospace", Typeface.NORMAL))
            "casual" -> FontFamily(Typeface.create("casual", Typeface.NORMAL))
            "cursive" -> FontFamily(Typeface.create("cursive", Typeface.NORMAL))
            "custom" -> try {
                if (customFontPath.isNotBlank()) FontFamily(Typeface.createFromFile(customFontPath)) else FontFamily.Serif
            } catch (_: Exception) { FontFamily.Serif }
            else -> FontFamily.Serif
        }
    }


@Composable
internal fun bookTextStyle(readerFontFamily: FontFamily, fontSize: Float, readerSpacing: Float,
                           textAlignment: String, hyphenationEnabled: Boolean): TextStyle = LocalTextStyle.current.merge(
    TextStyle(
        fontFamily = readerFontFamily,
        fontSize = fontSize.sp,
        lineHeight = (fontSize * readerSpacing).sp,
        textAlign = when (textAlignment) {
            "start" -> TextAlign.Start
            "center" -> TextAlign.Center
            "end" -> TextAlign.End
            else -> TextAlign.Justify
        },
        lineBreak = androidx.compose.ui.text.style.LineBreak.Paragraph,
        hyphens = if (hyphenationEnabled) androidx.compose.ui.text.style.Hyphens.Auto
            else androidx.compose.ui.text.style.Hyphens.None,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
)
