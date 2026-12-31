package com.openreader.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfViewportTransformTest {
    @Test fun fitPreservesFaintEdgesAndBlankPages() {
        assertEquals(null, inkBounds(60,80) { _, row -> row.fill(-1) })
        val box = inkBounds(600,1000) { y, row ->
            row.fill(-1)
            if (y == 120) row[60] = 0xfffefefe.toInt()
            if (y == 820) row[480] = 0xff000000.toInt()
        }!!
        assertEquals(InkBox(54,114,487,827), box)
        for (g in listOf(portrait, portrait.copy(viewWidth=600f,viewHeight=400f,fitToPage=true))) {
            val state = fitBounds(g,box)
            val offset = PdfViewportTransform.offset(state,g)
            val scale = state.zoom * g.baseScale
            assertTrue(offset.x + 60*scale >= 0 && offset.y + 120*scale >= 0)
            assertTrue(offset.x + 481*scale <= g.viewWidth && offset.y + 821*scale <= g.viewHeight)
        }
    }

    @Test fun fitHeightPreservesAspectAndSupportsPanning() {
        val bounds = InkBox(100,200,500,800)
        val page = PdfViewportGeometry(400f,900f,600f,1000f)
        val state = fitBounds(page,bounds,true)
        assertEquals(900f,600 * state.zoom * page.baseScale,0.01f)
        assertTrue(state.panX in 0f..1f)
        assertTrue(state.panY in 0f..1f)
    }

    @Test fun joinsOnlyOptionalProseWraps() {
        assertEquals("First line continues.\nNext\n\nend",joinProseLines("First line\ncontinues.\nNext\n\nend"))
    }

    private val portrait = PdfViewportGeometry(
        viewWidth = 400f,
        viewHeight = 600f,
        bitmapWidth = 600f,
        bitmapHeight = 1000f
    )

    @Test
    fun fitWidthAllowsVerticalPanForTallPages() {
        val start = PdfViewportState()
        val moved = PdfViewportTransform.panBy(start, portrait, distanceX = 0f, distanceY = 250f)

        assertEquals(1f, moved.zoom, 0.0001f)
        assertEquals(0f, moved.panX, 0.0001f)
        assertTrue(moved.panY > 0f)
        assertTrue(PdfViewportTransform.canPan(moved, portrait))
        assertTrue(PdfViewportTransform.offset(moved, portrait).y < 0f)
    }

    @Test
    fun panIsClampedToPageEdges() {
        val moved = PdfViewportTransform.panBy(
            PdfViewportState(zoom = 2f),
            portrait,
            distanceX = 100_000f,
            distanceY = 100_000f
        )

        assertEquals(1f, moved.panX, 0.0001f)
        assertEquals(1f, moved.panY, 0.0001f)
        val offset = PdfViewportTransform.offset(moved, portrait)
        assertTrue(offset.x <= 0f)
        assertTrue(offset.y <= 0f)
    }

    @Test
    fun zoomKeepsPointUnderFocusStationaryWhenNotClamped() {
        val initial = PdfViewportState()
        val focusX = 175f
        val focusY = 320f
        val beforeOffset = PdfViewportTransform.offset(initial, portrait)
        val beforeScale = portrait.baseScale * initial.zoom
        val imageX = (focusX - beforeOffset.x) / beforeScale
        val imageY = (focusY - beforeOffset.y) / beforeScale

        val zoomed = PdfViewportTransform.zoomAt(initial, portrait, 2f, focusX, focusY)
        val afterOffset = PdfViewportTransform.offset(zoomed, portrait)
        val afterScale = portrait.baseScale * zoomed.zoom

        assertEquals(focusX, imageX * afterScale + afterOffset.x, 0.01f)
        assertEquals(focusY, imageY * afterScale + afterOffset.y, 0.01f)
    }

    @Test
    fun legacyPanIsMigratedIntoNormalizedCoordinates() {
        val migrated = PdfViewportTransform.fromLegacy(
            zoom = 2f,
            legacyPanX = -0.2f,
            legacyPanY = -0.15f,
            geometry = portrait
        )

        assertTrue(migrated.panX in 0f..1f)
        assertTrue(migrated.panY in 0f..1f)
        assertEquals(2f, migrated.zoom, 0.0001f)
    }

    @Test
    fun fitScaleResetsHorizontalPanButKeepsValidVerticalPosition() {
        val zoomed = PdfViewportState(zoom = 2f, panX = 0.7f, panY = 0.8f)
        val fit = PdfViewportTransform.zoomAt(zoomed, portrait, 1f, 200f, 350f)

        assertEquals(1f, fit.zoom, 0.0001f)
        assertEquals(0f, fit.panX, 0.0001f)
        assertTrue(fit.panY in 0f..1f)
    }

    @Test
    fun fitToPageShowsWholePortraitPageAndCentersIt() {
        val fitGeometry = portrait.copy(fitToPage = true)
        val offset = PdfViewportTransform.offset(PdfViewportState(), fitGeometry)

        assertEquals(0f, fitGeometry.baseHeight - fitGeometry.viewHeight, 0.0001f)
        assertEquals((fitGeometry.viewWidth - fitGeometry.baseWidth) / 2f, offset.x, 0.0001f)
        assertEquals(0f, offset.y, 0.0001f)
        assertTrue(!PdfViewportTransform.canPan(PdfViewportState(), fitGeometry))
    }

    @Test
    fun fitWidthUsesAvailableSpaceWithoutChangingPageProportions() {
        val geometry = PdfViewportGeometry(480f, 800f, 600f, 900f)
        assertEquals(480f, geometry.baseWidth, 0.0001f)
        assertEquals(720f, geometry.baseHeight, 0.0001f)
        assertEquals(40f, PdfViewportTransform.offset(PdfViewportState(), geometry).y, 0.0001f)
    }

    @Test
    fun doubleTapZoomCanReturnToFitWidth() {
        val zoomed = PdfViewportTransform.zoomAt(PdfViewportState(), portrait, 2f, 200f, 300f)
        val fitted = PdfViewportTransform.zoomAt(zoomed, portrait, 1f, 200f, 300f)
        assertEquals(2f, zoomed.zoom, 0.0001f)
        assertEquals(1f, fitted.zoom, 0.0001f)
        assertEquals(0f, fitted.panX, 0.0001f)
    }
}
