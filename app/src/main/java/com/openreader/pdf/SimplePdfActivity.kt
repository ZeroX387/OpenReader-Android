package com.openreader.pdf

import com.openreader.readerLabels

import com.openreader.traceReaderSection
import com.openreader.ReaderKeys
import com.openreader.pageTarget

import androidx.activity.ComponentActivity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.view.GestureDetector
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import android.widget.Toast
import android.util.LruCache
import java.util.concurrent.Executors
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Lightweight paged PDF reader based on Android's PdfRenderer.
 * PdfRenderer is accessed only from one worker thread because it permits
 * only one open page at a time.
 */
class SimplePdfActivity : ComponentActivity() {
    private val readerKeys = ReaderKeys()
    private var showAppearanceSettings by mutableStateOf(false)
    private var flowSource: Pair<Int,String>? = null
    private var showFlow by mutableStateOf(false)
    private var showContents by mutableStateOf(false)
    private var showSearch by mutableStateOf(false)
    private var showBookmarks by mutableStateOf(false)
    internal var displayedPage = -1
        private set

    // Override the public Activity/Window.Callback method to handle keys before Compose.
    // AndroidX Core marks its implementation restricted. Only forward unhandled events to super.
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        readerKeys.dispatch(this, event) { delta ->
            if (destroyed || displayedPage != currentPage || showAppearanceSettings ||
                showFlow || showContents || showSearch || showBookmarks || pageCount <= 0
            ) false else {
                pageTarget(currentPage, pageCount, delta)?.let { showPage(it) }
                true
            }
        } || super.dispatchKeyEvent(event)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val rendererExecutor = Executors.newSingleThreadExecutor()
    private val rendererLock = Any()
    private val pageCache = object : LruCache<Int, Bitmap>(minOf(12L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount
    }

    @Volatile private var destroyed = false
    @Volatile private var requestedPage = 0
    private var comic: ComicArchive? = null
    private var renderer: PdfRenderer? = null
    private var fileDescriptor: android.os.ParcelFileDescriptor? = null
    private var openedPdfFile: File? = null
    // Only this temporary provider copy is ever owned/deleted by the activity.
    private var providerCopy: File? = null
    private var pageCount = 0
    private var currentPage = 0
    private var renderGeneration = 0
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var fitToPage by mutableStateOf(false)
    private val pageIndexState = mutableIntStateOf(0)
    private val pageCountState = mutableIntStateOf(0)
    private val scan = mutableStateOf(false)
    private val zoomState = mutableFloatStateOf(1f)

    private lateinit var pageView: ImageView
    private lateinit var progress: ProgressBar
    private lateinit var bottomBar: View
    private lateinit var topBar: View
    private lateinit var scaleDetector: ScaleGestureDetector
    private lateinit var gestureDetector: GestureDetector

    private var pageBackground = Color.rgb(250, 247, 240)
    // Give fixed-layout pages as much screen width as possible.
    private val horizontalPaddingDp = 0
    private val topPaddingDp = 0
    private val bottomPaddingDp = 0
    private val readerThemeState = mutableStateOf("paper")
    private val progressPrefs by lazy { getSharedPreferences("pdf_progress", MODE_PRIVATE) }
    private val documentKey: String
        get() = (intent.data?.toString() ?: "unknown").hashCode().toString()
    private val progressKey: String
        get() = "page_" + documentKey
    private fun transformSuffix(page: Int) = documentKey + "_" + page + if (fitToPage) "_fit" else ""
    private fun zoomKey(page: Int) = "zoom_" + transformSuffix(page)
    private fun panXKey(page: Int) = "pan_x_" + transformSuffix(page)
    private fun panYKey(page: Int) = "pan_y_" + transformSuffix(page)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enterImmersiveMode()
        val appearancePrefs = getSharedPreferences("openreader", MODE_PRIVATE)
        readerThemeState.value = appearancePrefs.getString("reader_theme", "paper") ?: "paper"
        fitToPage = progressPrefs.getBoolean("fit_$documentKey", progressPrefs.getBoolean("pdf_fit_to_page", false))
        pageBackground = pdfBackgroundFor(readerThemeState.value)

        val uri = intent.data ?: intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (uri == null) {
            Toast.makeText(this, readerLabels().getString(com.openreader.R.string.rc_file), Toast.LENGTH_LONG).show()
            finish()
            return
        }

        if (savedInstanceState == null && intent.getBooleanExtra("proseFallback",false)) {
            Toast.makeText(this, readerLabels().getString(com.openreader.R.string.pdf_original_hint),
                Toast.LENGTH_LONG).show()
        }
        scan.value = progressPrefs.getBoolean("scan_" + documentKey, false)
        pageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.MATRIX
            setBackgroundColor(pdfPaper())
            contentDescription = this@SimplePdfActivity.readerLabels().getString(com.openreader.R.string.pdf_toggle_controls)
            setOnClickListener { toggleReaderBars() }
            // onSingleTapConfirmed calls performClick after excluding pinches and double taps.
            val gestures = View.OnTouchListener { _, event -> handlePageTouch(event) }
            setOnTouchListener(gestures)
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                val sizeChanged = (right - left) != (oldRight - oldLeft) ||
                    (bottom - top) != (oldBottom - oldTop)
                if (sizeChanged && drawable != null) applyCurrentImageMatrix()
            }
        }
        progress = ProgressBar(this)
        topBar = ComposeView(this).apply {
            setContent { com.openreader.UiLanguage {
                var bookmarks by remember { mutableStateOf(emptyList<Int>()) }
                val appearancePrefs = getSharedPreferences("openreader", MODE_PRIVATE)
                val language = appearancePrefs.getString("language", "system") ?: "system"
                val english = (if (language == "system") resources.configuration.locales[0].language else language) != "ru"
                var fontSize by androidx.compose.runtime.remember { mutableFloatStateOf(appearancePrefs.getFloat("font_size", 19f)) }
                var readerSpacing by androidx.compose.runtime.remember { mutableFloatStateOf(appearancePrefs.getFloat("reader_spacing", 1.5f)) }
                com.openreader.BookTheme(colors = pdfColors(readerThemeState.value)) {
                    Surface {
                        com.openreader.ui.ReaderTopBar(
                            title = intent.getStringExtra("book_title") ?: "PDF",
                            fontSize = fontSize,
                            onBack = { finish() },
                            onBookmark = {
                                val key = "bookmarks_" + progressKey
                                bookmarks = progressPrefs.getStringSet(key, emptySet()).orEmpty()
                                    .mapNotNull { it.toIntOrNull() }.filter { it in 0 until pageCount }.sorted()
                                showBookmarks = true
                            },
                            onQuotes = {},
                            onDecreaseText = {},
                            onSettings = { showAppearanceSettings = true },
                            onIncreaseText = {},
                            showTextSizeControls = false,
                            showQuotesAction = false,
                            readPdfText = if (pageCountState.intValue > 0 && comic == null) ({
                                if (intent.getBooleanExtra(RETURN_PROSE,false)) {
                                    setResult(android.app.Activity.RESULT_OK)
                                    finish()
                                } else showFlow = true
                            }) else null,
                            onContents = if (pageCountState.intValue > 0 && comic == null) ({ showContents = true }) else null,
                            onSearch = if (pageCountState.intValue > 0 && comic == null) ({ showSearch = true }) else null,
                            english = english
                        )
                    }
                    if (showFlow) openedPdfFile?.let { file ->
                        PdfFlow(file, intent.data.toString(), documentKey, pageIndexState.intValue, pageCount,
                            close = { showFlow = false; flowSource = null }, go = { showPage(it) },
                            initial = flowSource?.takeIf { it.first == pageIndexState.intValue }?.second)
                    }
                    if (showContents) openedPdfFile?.let { file ->
                        PdfContents(this@SimplePdfActivity, file, pageIndexState.intValue, pageCount, english,
                            { showContents = false }, { showContents = false; showPage(it) }) { value ->
                            flowSource = pageIndexState.intValue to value
                            showContents = false
                            showFlow = true
                        }
                    }
                    if (showSearch) {
                        openedPdfFile?.let { file ->
                            PdfSearchDialog(this@SimplePdfActivity, file, english,
                                onDismiss = { showSearch = false },
                                onPage = { showSearch = false; showPage(it) })
                        }
                    }
                    if (showBookmarks) {
                        AlertDialog(
                            onDismissRequest = { showBookmarks = false },
                            title = { Text(com.openreader.uiString(com.openreader.R.string.act_pdfbookmarks)) },
                            text = {
                                Column(
                                    Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (bookmarks.isEmpty()) Text(com.openreader.uiString(com.openreader.R.string.ui_no_bookmarks_yet))
                                    bookmarks.forEach { page ->
                                        Text(
                                            com.openreader.uiString(com.openreader.R.string.act_page) + " ${page + 1}",
                                            Modifier.fillMaxWidth().clickable {
                                                showBookmarks = false
                                                showPage(page)
                                            }.padding(vertical = 10.dp)
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    val key = "bookmarks_" + progressKey
                                    bookmarks = (bookmarks + currentPage).distinct().sorted()
                                    progressPrefs.edit().putStringSet(key, bookmarks.map { it.toString() }.toSet()).apply()
                                    showBookmarks = false
                                }, enabled = pageCount > 0) {
                                    Text(com.openreader.uiString(com.openreader.R.string.act_current))
                                }
                            },
                            dismissButton = { TextButton(onClick = { showBookmarks = false }) { Text(com.openreader.uiString(com.openreader.R.string.ui_close)) } }
                        )
                    }
                    if (showAppearanceSettings) {
                        AlertDialog(
                            onDismissRequest = { showAppearanceSettings = false },
                            title = { Text(com.openreader.uiString(com.openreader.R.string.act_settings)) },
                            text = {
                                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                    if (comic == null && openedPdfFile != null) TextButton(onClick = {
                                        showAppearanceSettings = false
                                        if (intent.getBooleanExtra(RETURN_PROSE,false)) {
                                            setResult(android.app.Activity.RESULT_OK)
                                            finish()
                                        } else showFlow = true
                                    }) { Text(com.openreader.uiString(com.openreader.R.string.pdf_flow)) }
                                    if (openedPdfFile != null && intent.getBooleanExtra(RETURN_PROSE,false)) {
                                        TextButton(onClick = {
                                            showAppearanceSettings = false
                                            showFlow = true
                                        }) { Text(com.openreader.uiString(com.openreader.R.string.pdf_ocr_options)) }
                                    }
                                    TextButton(onClick = { showAppearanceSettings = false; fitInk(true) }) {
                                        Text(com.openreader.uiString(com.openreader.R.string.pdf_height))
                                    }
                                    TextButton(onClick = { showAppearanceSettings = false; fitInk() }) {
                                        Text(com.openreader.uiString(com.openreader.R.string.fit_ink))
                                    }
                                    TextButton(onClick = {
                                        zoom = 1f
                                        panX = 0f
                                        panY = 0f
                                        applyCurrentImageMatrix()
                                        savePageTransform()
                                        showAppearanceSettings = false
                                    }) { Text(com.openreader.uiString(com.openreader.R.string.reset_crop)) }
                                    androidx.compose.material3.FilterChip(selected = scan.value, onClick = {
                                        scan.value = !scan.value
                                        progressPrefs.edit().putBoolean("scan_" + documentKey, scan.value).apply()
                                        applyScan()
                                    }, label = { Text(com.openreader.uiString(com.openreader.R.string.scan_mode)) })
                                    Text(com.openreader.uiString(com.openreader.R.string.act_scale), style = MaterialTheme.typography.titleSmall)
                                    androidx.compose.foundation.layout.Row(
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                    ) {
                                        androidx.compose.material3.RadioButton(
                                            selected = !fitToPage,
                                            onClick = {
                                                updateFitMode(false)
                                            }
                                        )
                                        Text(com.openreader.uiString(com.openreader.R.string.act_width))
                                        androidx.compose.material3.RadioButton(
                                            selected = fitToPage,
                                            onClick = {
                                                updateFitMode(true)
                                            }
                                        )
                                        Text(com.openreader.uiString(com.openreader.R.string.act_fit))
                                    }
                                    com.openreader.ui.ReaderAppearanceSettings(
                                        readerTheme = readerThemeState.value,
                                        fontSize = fontSize,
                                        readerSpacing = readerSpacing,
                                        showTypography = false,
                                        onThemeChange = { value ->
                                            readerThemeState.value = value
                                            pageBackground = pdfBackgroundFor(value)
                                            pageView.setBackgroundColor(pdfPaper())
                                            (topBar.parent as? View)?.setBackgroundColor(pageBackground)
                                            appearancePrefs.edit().putString("reader_theme", value).apply()
                                        },
                                        onFontSizeChange = { fontSize = it; appearancePrefs.edit().putFloat("font_size", it).apply() },
                                        onSpacingChange = { readerSpacing = it; appearancePrefs.edit().putFloat("reader_spacing", it).apply() },
                                    )
                                }
                            },
                            confirmButton = { TextButton(onClick = { showAppearanceSettings = false }) { Text(com.openreader.uiString(com.openreader.R.string.ui_done)) } }
                        )
                    }
                }
            } }
        }

        bottomBar = ComposeView(this).apply {
            setContent { com.openreader.UiLanguage {
                com.openreader.BookTheme(colors = pdfColors(readerThemeState.value)) {
                    val english = (getSharedPreferences("openreader", MODE_PRIVATE).getString("language", "system")
                        .let { if (it == "system") resources.configuration.locales[0].language else it }) != "ru"
                    Surface {
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                TextButton(onClick = { changeZoom(zoom - 0.5f) }, enabled = zoomState.floatValue > 1f) { Text("−") }
                                TextButton(onClick = { changeZoom(1f) }) { Text("${(zoomState.floatValue * 100).toInt()}%") }
                                TextButton(onClick = { changeZoom(zoom + 0.5f) }, enabled = zoomState.floatValue < 4f) { Text("+") }
                                TextButton(onClick = {
                                    if (fitToPage) updateFitMode(false) else changeZoom(1f)
                                }) { Text(com.openreader.uiString(com.openreader.R.string.act_width)) }
                            }
                            com.openreader.ui.ReaderBottomBar(
                                pageIndex = pageIndexState.intValue,
                                pageCount = pageCountState.intValue,
                                onPrevious = { showPage(pageIndexState.intValue - 1) },
                                onNext = { showPage(pageIndexState.intValue + 1) },
                                onSelectPage = { showPage(it) },
                                english = english
                            )
                        }
                    }
                }
            } }
        }

        // Reserve the measured controls even when invisible so the page matrix,
        // pan and scale never change on a center tap.
        val pageContainer = FrameLayout(this).apply {
            addView(pageView, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            addView(progress, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        }
        val contentColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            val horizontalPaddingPx = dp(horizontalPaddingDp)
            setPadding(horizontalPaddingPx, dp(topPaddingDp), horizontalPaddingPx, dp(bottomPaddingDp))
            addView(topBar, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(pageContainer, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ))
            addView(bottomBar, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(pageBackground)
            addView(contentColumn, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        setContentView(root)
        // Keep reading area clear by default; a center tap reveals both bars.
        topBar.visibility = View.INVISIBLE
        bottomBar.visibility = View.INVISIBLE

        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val geometry = currentViewportGeometry() ?: return false
                val next = PdfViewportTransform.zoomAt(
                    PdfViewportState(zoom, panX, panY),
                    geometry,
                    zoom * detector.scaleFactor,
                    detector.focusX,
                    detector.focusY
                )
                zoom = next.zoom
                panX = next.panX
                panY = next.panY
                applyCurrentImageMatrix()
                return true
            }
        })
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onDoubleTap(e: MotionEvent): Boolean {
                changeZoom(if (zoom > 1.02f) 1f else 2f, e.x, e.y)
                return true
            }
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                val width = pageView.width.toFloat().coerceAtLeast(1f)
                when {
                    zoom > 1.02f -> pageView.performClick()
                    e.x < width * 0.28f -> {
                        showPage(currentPage - 1)
                    }
                    e.x > width * 0.72f -> {
                        showPage(currentPage + 1)
                    }
                    else -> pageView.performClick()
                }
                return true
            }
            override fun onFling(
                e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float
            ): Boolean {
                val start = e1 ?: return false
                if (zoom > 1.02f) return false
                val dx = e2.x - start.x
                val dy = e2.y - start.y
                if (abs(dx) > dp(64) && abs(dx) > abs(dy) * 1.2f && abs(velocityX) > dp(250)) {
                    showPage(if (dx < 0) currentPage + 1 else currentPage - 1)
                    return true
                }
                return false
            }
            override fun onScroll(
                e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float
            ): Boolean {
                val geometry = currentViewportGeometry() ?: return false
                val current = PdfViewportState(zoom, panX, panY)
                if (!PdfViewportTransform.canPan(current, geometry)) return false
                val next = PdfViewportTransform.panBy(current, geometry, distanceX, distanceY)
                panX = next.panX
                panY = next.panY
                applyCurrentImageMatrix()
                return true
            }
        })

        openPdf(uri)
    }


    private fun pdfColors(theme: String): androidx.compose.material3.ColorScheme {
        val dark = theme == "dark"
        val paper = ComposeColor(pdfBackgroundFor(theme))
        return com.openreader.bookColors(dark, paper)
    }

    // Keep dark PDF ink legible without flattening cached bitmaps onto a theme color.
    private fun pdfPaper() = if (readerThemeState.value == "dark") Color.WHITE else pageBackground

    private fun pdfBackgroundFor(theme: String): Int = when (theme) {
        "dark" -> Color.rgb(24, 24, 24)
        "sepia" -> Color.rgb(241, 227, 200)
        "light" -> Color.WHITE
        else -> Color.rgb(250, 247, 240)
    }

    private fun openPdf(uri: Uri) {
        progress.visibility = View.VISIBLE
        rendererExecutor.execute {
            try {
                // Library files are already seekable. Providers may return a pipe.
                val localFile = if (uri.scheme == "file") {
                    File(requireNotNull(uri.path))
                } else {
                    val directory = File(cacheDir, "pdf_cache").apply { mkdirs() }
                    val copy = File.createTempFile("openreader_", ".pdf", directory)
                    providerCopy = copy
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(copy).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            while (!destroyed) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                require(total <= (512L shl 20))
                                output.write(buffer, 0, n)
                            }
                        }
                        if (destroyed) return@execute
                    } ?: error("Не удалось прочитать PDF-файл.")
                    copy
                }

                if (intent.getBooleanExtra("comic", false)) {
                    val archive = ComicArchive(localFile)
                    comic = archive
                    pageCount = archive.count
                } else {
                    val descriptor = android.os.ParcelFileDescriptor.open(
                        localFile,
                        android.os.ParcelFileDescriptor.MODE_READ_ONLY
                    )
                    val opened = try {
                        traceReaderSection("OR.pdf.open") { PdfRenderer(descriptor) }
                    } catch (openError: Throwable) {
                        descriptor.close()
                        throw openError
                    }
                    openedPdfFile = localFile
                    if (opened.pageCount <= 0) {
                        opened.close()
                        descriptor.close()
                        error("В PDF нет страниц.")
                    }
                    synchronized(rendererLock) {
                        fileDescriptor = descriptor
                        renderer = opened
                        pageCount = opened.pageCount
                    }
                }
                val saved = progressPrefs.getInt(progressKey, 0).coerceIn(0, pageCount - 1)
                mainHandler.post {
                    if (destroyed) return@post
                    pageCountState.intValue = pageCount
                    showPage(saved)
                }
            } catch (error: Throwable) {
                if (com.openreader.BuildConfig.DEBUG) android.util.Log.e("OpenReaderPDF", "Open failed " + error.javaClass.simpleName)
                mainHandler.post {
                    if (!destroyed) {
                        progress.visibility = View.GONE
                        pageView.visibility = View.GONE
                        val root = pageView.parent as? FrameLayout
                        val detail = readerLabels().getString(if (error is SecurityException)
                            com.openreader.R.string.rc_protected else com.openreader.R.string.rc_file)
                        val message = TextView(this).apply {
                            text = detail
                            textSize = 16f
                            gravity = Gravity.CENTER
                            setPadding(dp(28), dp(28), dp(28), dp(28))
                            setTextColor(if (readerThemeState.value == "dark") Color.WHITE else Color.DKGRAY)
                            setBackgroundColor(pageBackground)
                        }
                        root?.addView(message, FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        ))
                        topBar.visibility = View.VISIBLE
                        topBar.bringToFront()
                    }
                }
            }
        }
    }

    private fun showPage(index: Int) {
        if (destroyed || pageCount <= 0 || index !in 0 until pageCount || index == displayedPage) return
        val safeIndex = index.coerceIn(0, pageCount - 1)
        displayedPage = -1
        currentPage = safeIndex
        pageIndexState.intValue = safeIndex
        requestedPage = safeIndex
        renderGeneration++
        val generation = renderGeneration
        zoom = progressPrefs.getFloat(zoomKey(safeIndex), 1f).coerceIn(1f, 4f)
        getSharedPreferences("openreader", MODE_PRIVATE).edit().putLong("lastRead_" + documentKey, System.currentTimeMillis()).apply()
        progress.visibility = View.VISIBLE

        val cached = pageCache.get(safeIndex)
        if (cached != null && !cached.isRecycled) {
            displayBitmap(cached)
            progress.visibility = View.GONE
            rendererExecutor.execute { prefetchNeighbors(safeIndex) }
            return
        }

        rendererExecutor.execute {
            try {
                if (destroyed || requestedPage != safeIndex) return@execute
                val bitmap = renderPageBitmap(safeIndex)
                if (bitmap != null) {
                    pageCache.put(safeIndex, bitmap)
                    mainHandler.post {
                        if (!destroyed && generation == renderGeneration) {
                            displayBitmap(bitmap)
                            progress.visibility = View.GONE
                        }
                    }
                    prefetchNeighbors(safeIndex)
                }
            } catch (error: Throwable) {
                mainHandler.post {
                    if (!destroyed && generation == renderGeneration) {
                        progress.visibility = View.GONE
                        Toast.makeText(this, readerLabels().getString(com.openreader.R.string.rc_read_page), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun renderPageBitmap(index: Int): Bitmap? = synchronized(rendererLock) {
        comic?.let { return@synchronized it.render(index) }
        val activeRenderer = renderer ?: return@synchronized null
        if (index !in 0 until activeRenderer.pageCount) return@synchronized null
        activeRenderer.openPage(index).use { page ->
            val display = resources.displayMetrics
            require(page.width > 0 && page.height > 0)
            // Render to the available width after the page inset on both sides.
            var width = (display.widthPixels - dp(horizontalPaddingDp * 2)).coerceAtLeast(1)
            var height = (width.toDouble() * page.height / page.width).toInt().coerceAtLeast(1)
            val maxSide = 4096
            val maxPixels = minOf(1_800_000L, Runtime.getRuntime().maxMemory() / 48)
            if (height > maxSide) {
                height = maxSide
                width = (height.toDouble() * page.width / page.height).toInt().coerceAtLeast(1)
            }
            val pixels = width.toLong() * height
            if (pixels > maxPixels) {
                val factor = kotlin.math.sqrt(maxPixels.toDouble() / pixels)
                width = (width * factor).toInt().coerceAtLeast(1)
                height = (height * factor).toInt().coerceAtLeast(1)
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            // Transparent PDF pages typically contain black ink. Keep the
            // raster independent of the controls theme, including cached pages.
            bitmap.eraseColor(Color.TRANSPARENT)
            traceReaderSection("OR.pdf.render") {
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
            bitmap
        }
    }

    private fun prefetchNeighbors(center: Int) {
        val candidates = listOf(center + 1, center - 1)
        for (index in candidates) {
            if (destroyed || index !in 0 until pageCount || pageCache.get(index) != null) continue
            try {
                if (requestedPage != center) return
                val bitmap = renderPageBitmap(index) ?: continue
                pageCache.put(index, bitmap)
            } catch (_: OutOfMemoryError) {
                pageCache.evictAll()
                return
            } catch (_: Exception) {
                // Prefetch is optional; the requested page remains usable.
            }
        }
    }

    private fun displayBitmap(bitmap: Bitmap) {
        val generation = renderGeneration
        pageView.setImageBitmap(bitmap)
        applyScan()
        pageView.post {
            if (!destroyed && generation == renderGeneration) {
                displayedPage = currentPage
                progressPrefs.edit().putInt(progressKey, currentPage).putInt("pages_" + documentKey, pageCount).apply()
                restorePageTransform()
            }
        }
    }

    private fun transformVersionKey(page: Int) = "transform_v2_" + transformSuffix(page)

    private fun savePageTransform() {
        if (displayedPage != currentPage || !::pageView.isInitialized || pageView.width <= 0 || pageView.height <= 0) return
        val safe = PdfViewportTransform.normalized(PdfViewportState(zoom, panX, panY))
        zoom = safe.zoom
        panX = safe.panX
        panY = safe.panY
        progressPrefs.edit()
            .putFloat(zoomKey(currentPage), safe.zoom)
            .putFloat(panXKey(currentPage), safe.panX)
            .putFloat(panYKey(currentPage), safe.panY)
            .putBoolean(transformVersionKey(currentPage), true)
            .apply()
    }

    private fun updateFitMode(enabled: Boolean) {
        if (fitToPage == enabled) return
        fitToPage = enabled
        progressPrefs.edit().putBoolean("fit_$documentKey", enabled).apply()
        zoom = 1f
        panX = 0f
        panY = 0f
        if (displayedPage == currentPage) {
            applyCurrentImageMatrix()
            savePageTransform()
        }
    }

    private fun currentViewportGeometry(): PdfViewportGeometry? {
        val drawable = pageView.drawable ?: return null
        val width = pageView.width.toFloat()
        val height = pageView.height.toFloat()
        if (width <= 0f || height <= 0f || drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) {
            return null
        }
        return PdfViewportGeometry(
            viewWidth = width,
            viewHeight = height,
            bitmapWidth = drawable.intrinsicWidth.toFloat(),
            bitmapHeight = drawable.intrinsicHeight.toFloat(),
            fitToPage = fitToPage
        )
    }

    private fun applyCurrentImageMatrix() {
        val geometry = currentViewportGeometry() ?: return
        val state = PdfViewportTransform.normalized(PdfViewportState(zoom, panX, panY))
        zoomState.floatValue = state.zoom
        val offset = PdfViewportTransform.offset(state, geometry)
        val scale = geometry.baseScale * state.zoom
        pageView.imageMatrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(offset.x, offset.y)
        }
    }

    private fun changeZoom(
        requested: Float,
        focusX: Float = pageView.width / 2f,
        focusY: Float = pageView.height / 2f
    ) {
        val geometry = currentViewportGeometry() ?: return
        val state = PdfViewportTransform.zoomAt(
            PdfViewportState(zoom, panX, panY), geometry, requested, focusX, focusY
        )
        zoom = state.zoom
        panX = state.panX
        panY = state.panY
        applyCurrentImageMatrix()
        savePageTransform()
    }

    private fun applyScan() {
        if (!scan.value) pageView.clearColorFilter()
        else pageView.colorFilter = android.graphics.ColorMatrixColorFilter(floatArrayOf(
            .40f,.80f,.15f,0f,-44f,
            .40f,.80f,.15f,0f,-44f,
            .40f,.80f,.15f,0f,-44f,
            0f,0f,0f,1f,0f))
    }

    private fun fitInk(byHeight: Boolean = false) {
        if (displayedPage != currentPage) return
        val bitmap = (pageView.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return
        val generation = renderGeneration
        val before = PdfViewportState(zoom, panX, panY)
        val mode = fitToPage
        rendererExecutor.execute {
            val bounds = inkBounds(bitmap.width, bitmap.height) { y, row ->
                bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
            } ?: return@execute
            runOnUiThread {
                if (destroyed || generation != renderGeneration || fitToPage != mode ||
                    before != PdfViewportState(zoom, panX, panY)) return@runOnUiThread
                val g = currentViewportGeometry() ?: return@runOnUiThread
                val target = fitBounds(g, bounds, byHeight)
                zoom = target.zoom
                panX = target.panX
                panY = target.panY
                applyCurrentImageMatrix()
                savePageTransform()
            }
        }
    }

    private fun restorePageTransform() {
        val geometry = currentViewportGeometry() ?: return
        val savedZoom = progressPrefs.getFloat(zoomKey(currentPage), 1f).coerceIn(1f, 4f)
        val savedPanX = progressPrefs.getFloat(panXKey(currentPage), 0f)
        val savedPanY = progressPrefs.getFloat(panYKey(currentPage), 0f)
        val state = if (progressPrefs.getBoolean(transformVersionKey(currentPage), false)) {
            PdfViewportTransform.normalized(PdfViewportState(savedZoom, savedPanX, savedPanY))
        } else {
            PdfViewportTransform.fromLegacy(savedZoom, savedPanX, savedPanY, geometry)
        }
        zoom = state.zoom
        panX = state.panX
        panY = state.panY
        applyCurrentImageMatrix()
        if (!progressPrefs.getBoolean(transformVersionKey(currentPage), false)) {
            savePageTransform()
        }
    }

    internal val cachedBytes get() = pageCache.size()
    internal val viewportSnapshot get() = listOf(pageView.width.toFloat(), pageView.height.toFloat(), zoom, panX, panY)
    internal fun toggleReaderBars() {
        val visible = topBar.visibility != View.VISIBLE
        topBar.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        bottomBar.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    private fun handlePageTouch(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) savePageTransform()
        return true
    }

    private fun makeButton(label: String, action: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 28f
        gravity = Gravity.CENTER
        setTextColor(0xFFFFB74D.toInt())
        setOnClickListener { action() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun enterImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode()
    }

    override fun onPause() {
        savePageTransform()
        super.onPause()
    }

    override fun onDestroy() {
        destroyed = true
        rendererExecutor.execute {
            synchronized(rendererLock) {
                try { renderer?.close() } catch (_: Exception) {}
                try { fileDescriptor?.close() } catch (_: Exception) {}
                runCatching { comic?.close() }
                comic = null
                renderer = null
                fileDescriptor = null
                providerCopy?.let { file ->
                    try { file.delete() } catch (_: Exception) {}
                }
                providerCopy = null
                openedPdfFile = null
            }
        }
        rendererExecutor.shutdown()
        super.onDestroy()
    }
}
