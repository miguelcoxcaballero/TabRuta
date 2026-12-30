package com.andrerinas.openheadunit.tabruta

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.min

class BlackBorderDetectorTest {
    private fun image(w: Int, h: Int, l: Int, t: Int, r: Int, b: Int, curve: Int = 0,
                      sx: Float = 1f, sy: Float = 1f, gl: Boolean = false, dark: Boolean = false) =
        BlackBorderDetector.measure(w, h, sx, sy, gl) { x, y ->
            val xx = min(x - l, w - 1 - r - x)
            val yy = min(y - t, h - 1 - b - y)
            val dx = (curve - xx).coerceAtLeast(0)
            val dy = (curve - yy).coerceAtLeast(0)
            if (xx < 0 || yy < 0 || dx * dx + dy * dy > curve * curve)
                ((x + y) % 11) * 0x010101
            else if (dark) 0x121313 else 0x202124
        }

    @Test fun thinBlackFrameAndCurvedCornersAtCommonVideoSizes() {
        for ((w, h) in listOf(800 to 480, 1280 to 720, 1920 to 1080, 2560 to 1600)) {
            for (edge in listOf(1, 4, 10)) {
                assertEquals(BorderFit(w, h, edge, edge, edge, edge),
                    image(w, h, edge, edge, edge, edge, curve = h / 10))
            }
        }
    }

    @Test fun ignoresBlankFramesOneSidedBarsAlreadyFlushCornersAndUncertainScenes() {
        assertNull(BlackBorderDetector.measure(1280, 720, 1f, 1f, false) { _, _ -> 0 })
        assertNull(image(1280, 720, 0, 0, 0, 0, curve = 45))
        assertNull(image(1280, 720, 0, 10, 0, 10))
        assertNull(image(1280, 720, 14, 0, 14, 0))
        assertNull(image(1280, 720, 9, 9, 9, 9, dark = true))
        assertNull(image(1280, 720, 100, 50, 100, 50))
        assertNull(image(1280, 720, 1, 5, 12, 5))
        assertNull(image(1280, 720, 4, 2, 4, 12))
    }

    @Test fun doesNotCountADarkNavigationBarAsAnExtraThickBorder() {
        assertEquals(BorderFit(1280, 720, 4, 5, 4, 5), image(1280, 720, 4, 5, 4, 90))
    }

    @Test fun accountsForExistingFillMarginsAndCompositedPaddingExactlyOnce() {
        val expected = BorderFit(1600, 1080, 5, 6, 5, 6)
        assertEquals(expected, image(1920, 1080, 165, 6, 165, 6, sx = 1.2f))
        assertEquals(expected, image(1920, 1080, 165, 6, 165, 6, sx = 1600f / 1920, gl = true))
        assertEquals(expected, image(1600, 1080, 5, 6, 5, 6, sx = .8f))
        assertNull(image(1920, 1080, 160, 0, 160, 0, sx = 1.2f))
    }

    @Test fun mirroredVideoAndAsymmetricFitKeepEdgesAndTouchesAligned() {
        val fit = image(1280, 720, 4, 5, 5, 6, sx = -1f)!!
        assertEquals(BorderFit(1280, 720, 5, 5, 4, 6), fit)
        val w = 2560f
        val h = 1600f
        val tx = fit.offsetX(w)
        val ty = fit.offsetY(h)
        assertEquals(10f, fit.inputX(0f, w, tx), .001f)
        assertEquals(w - 8, fit.inputX(w, w, tx), .001f)
        assertEquals(5f * h / 720, fit.inputY(0f, h, ty), .001f)
        assertEquals(h - 6f * h / 720, fit.inputY(h, h, ty), .001f)
        for (pos in 1..99) {
            val x = pos * w / 100f
            val y = pos * h / 100f
            assertEquals(x, fit.inputX(w / 2 + (x - w / 2) * fit.zoomX + tx, w, tx), .001f)
            assertEquals(y, fit.inputY(h / 2 + (y - h / 2) * fit.zoomY + ty, h, ty), .001f)
        }
    }

    @Test fun refusesInconsistentFramesAndUsesOnlyTheCommonBlackArea() {
        val a = BorderFit(1920, 1080, 6, 4, 6, 4)
        assertNull(a.confirmedBy(a.copy(width = 1280)))
        assertNull(a.confirmedBy(a.copy(bottom = 9)))
        assertEquals(a.copy(left = 5), a.confirmedBy(a.copy(left = 5, top = 5)))
    }
}
