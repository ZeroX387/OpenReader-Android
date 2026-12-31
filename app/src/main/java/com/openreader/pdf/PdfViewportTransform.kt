package com.openreader.pdf

import kotlin.math.max

/**
 * Viewport geometry in pixels. The PDF bitmap is initially fitted to the viewport width.
 */
data class PdfViewportGeometry(
    val viewWidth: Float,
    val viewHeight: Float,
    val bitmapWidth: Float,
    val bitmapHeight: Float,
    val fitToPage: Boolean = false
) {
    init {
        require(viewWidth > 0f && viewHeight > 0f)
        require(bitmapWidth > 0f && bitmapHeight > 0f)
    }

    val baseScale: Float get() = if (fitToPage) {
        minOf(viewWidth / bitmapWidth, viewHeight / bitmapHeight)
    } else {
        viewWidth / bitmapWidth
    }
    val baseWidth: Float get() = bitmapWidth * baseScale
    val baseHeight: Float get() = bitmapHeight * baseScale
}

data class PdfViewportState(
    val zoom: Float = 1f,
    /** 0 = leading edge, 1 = trailing edge. */
    val panX: Float = 0f,
    /** 0 = top, 1 = bottom. */
    val panY: Float = 0f
)

data class PdfViewportOffset(val x: Float, val y: Float)

object PdfViewportTransform {
    fun normalized(state: PdfViewportState): PdfViewportState = PdfViewportState(
        zoom = state.zoom.coerceIn(1f, 4f),
        panX = state.panX.coerceIn(0f, 1f),
        panY = state.panY.coerceIn(0f, 1f)
    )

    fun offset(state: PdfViewportState, geometry: PdfViewportGeometry): PdfViewportOffset {
        val safe = normalized(state)
        val scaledWidth = geometry.baseWidth * safe.zoom
        val scaledHeight = geometry.baseHeight * safe.zoom
        val overflowX = max(0f, scaledWidth - geometry.viewWidth)
        val overflowY = max(0f, scaledHeight - geometry.viewHeight)
        val x = if (overflowX > 0f) -safe.panX * overflowX else (geometry.viewWidth - scaledWidth) / 2f
        val y = if (overflowY > 0f) {
            -safe.panY * overflowY
        } else {
            (geometry.viewHeight - scaledHeight) / 2f
        }
        return PdfViewportOffset(x, y)
    }

    /**
     * GestureDetector reports distance as previous pointer position minus current position.
     * Positive distance therefore moves the image toward the leading/top edge.
     */
    fun panBy(
        state: PdfViewportState,
        geometry: PdfViewportGeometry,
        distanceX: Float,
        distanceY: Float
    ): PdfViewportState {
        val safe = normalized(state)
        val scaledWidth = geometry.baseWidth * safe.zoom
        val scaledHeight = geometry.baseHeight * safe.zoom
        val overflowX = max(0f, scaledWidth - geometry.viewWidth)
        val overflowY = max(0f, scaledHeight - geometry.viewHeight)
        return normalized(
            safe.copy(
                panX = if (overflowX > 0f) safe.panX + distanceX / overflowX else 0f,
                panY = if (overflowY > 0f) safe.panY + distanceY / overflowY else 0f
            )
        )
    }

    /** Keeps the PDF point under the pinch focus stationary while changing zoom. */
    fun zoomAt(
        state: PdfViewportState,
        geometry: PdfViewportGeometry,
        requestedZoom: Float,
        focusX: Float,
        focusY: Float
    ): PdfViewportState {
        val old = normalized(state)
        val nextZoom = requestedZoom.coerceIn(1f, 4f)
        val oldOffset = offset(old, geometry)
        val oldScale = geometry.baseScale * old.zoom
        val imageX = (focusX - oldOffset.x) / oldScale
        val imageY = (focusY - oldOffset.y) / oldScale
        val nextScale = geometry.baseScale * nextZoom
        val nextOffsetX = focusX - imageX * nextScale
        val nextOffsetY = focusY - imageY * nextScale
        val nextOverflowX = max(0f, geometry.baseWidth * nextZoom - geometry.viewWidth)
        val nextOverflowY = max(0f, geometry.baseHeight * nextZoom - geometry.viewHeight)
        return normalized(
            PdfViewportState(
                zoom = nextZoom,
                panX = if (nextOverflowX > 0f) -nextOffsetX / nextOverflowX else 0f,
                panY = if (nextOverflowY > 0f) -nextOffsetY / nextOverflowY else 0f
            )
        )
    }

    /**
     * Converts values written by the previous reader, where pan was stored as a fraction
     * of the viewport and could be negative or positive.
     */
    fun fromLegacy(
        zoom: Float,
        legacyPanX: Float,
        legacyPanY: Float,
        geometry: PdfViewportGeometry
    ): PdfViewportState {
        val safeZoom = zoom.coerceIn(1f, 4f)
        val scaledWidth = geometry.baseWidth * safeZoom
        val scaledHeight = geometry.baseHeight * safeZoom
        val centerX = geometry.viewWidth / 2f
        val centerY = geometry.viewHeight / 2f
        val legacyOffsetX = centerX + (0f - centerX) * safeZoom +
            legacyPanX.coerceIn(-2f, 2f) * geometry.viewWidth
        val baseOffsetY = ((geometry.viewHeight - geometry.baseHeight) / 2f).coerceAtLeast(0f)
        val legacyOffsetY = centerY + (baseOffsetY - centerY) * safeZoom +
            legacyPanY.coerceIn(-2f, 2f) * geometry.viewHeight
        val overflowX = max(0f, scaledWidth - geometry.viewWidth)
        val overflowY = max(0f, scaledHeight - geometry.viewHeight)
        return normalized(
            PdfViewportState(
                zoom = safeZoom,
                panX = if (overflowX > 0f) -legacyOffsetX / overflowX else 0f,
                panY = if (overflowY > 0f) -legacyOffsetY / overflowY else 0f
            )
        )
    }

    fun canPan(state: PdfViewportState, geometry: PdfViewportGeometry): Boolean {
        val safe = normalized(state)
        return geometry.baseWidth * safe.zoom > geometry.viewWidth + 1f ||
            geometry.baseHeight * safe.zoom > geometry.viewHeight + 1f
    }
}


// Preserve every non-white pixel, including isolated marks. Never alter the source bitmap.
internal data class InkBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

internal fun inkBounds(width: Int, height: Int, read: (Int, IntArray) -> Unit): InkBox? {
    val row = IntArray(width)
    var left = width
    var right = 0
    var top = height
    var bottom = 0
    for (y in 0 until height) {
        read(y, row)
        for (x in row.indices) {
            val pixel = row[x]
            if ((pixel ushr 24) == 0 || (pixel and 0xffffff) == 0xffffff) continue
            left = minOf(left, x)
            right = maxOf(right, x + 1)
            top = minOf(top, y)
            bottom = y + 1
        }
    }
    if (bottom == 0) return null
    val pad = maxOf(2, minOf(width, height) / 100)
    return InkBox(maxOf(0,left-pad), maxOf(0,top-pad), minOf(width,right+pad), minOf(height,bottom+pad))
}

internal fun fitBounds(g: PdfViewportGeometry, box: InkBox, byHeight: Boolean = false): PdfViewportState {
    val heightScale = g.viewHeight / (box.bottom-box.top)
    val scale = if (byHeight) heightScale else minOf(g.viewWidth / (box.right-box.left), heightScale)
    val zoom = (scale / g.baseScale).coerceIn(1f,4f)
    val factor = g.baseScale * zoom
    fun pan(start: Int, end: Int, size: Float, view: Float): Float {
        val overflow = size * factor - view
        if (overflow <= 0f) return 0f
        val extent = (end-start)*factor
        val focus = start*factor - maxOf(0f, (view-extent)/2)
        return (focus / overflow).coerceIn(0f,1f)
    }
    return PdfViewportState(zoom, pan(box.left,box.right,g.bitmapWidth,g.viewWidth),
        pan(box.top,box.bottom,g.bitmapHeight,g.viewHeight))
}
