package com.andrerinas.openheadunit.tabruta

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [29, 36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class LateBordersTest {
    private val main get() = shadowOf(Looper.getMainLooper())
    private val frameWidth = 800
    private val frameHeight = 480
    private inner class Decoder : TextureView(RuntimeEnvironment.getApplication()) {
        var attempts = 0
        var valid = true
        var edge = 0
        var extraRight = 1
        var changing = false
        var fill = 0xff202124.toInt()
        var allocations = 0
        var lastBuffer: Bitmap? = null
        override fun isAvailable() = valid
        override fun isAttachedToWindow() = true
        override fun getWindowVisibility() = View.VISIBLE
        override fun getBitmap(bitmap: Bitmap): Bitmap {
            attempts++
            if (bitmap !== lastBuffer) allocations++
            lastBuffer = bitmap
            val row = IntArray(frameWidth) { 0xff000000.toInt() }
            bitmap.eraseColor(0xff000000.toInt())
            val current = if (changing && attempts % 2 == 1) 10 else edge
            if (current > 0) {
                row.fill(fill, current, row.size - current - extraRight)
                for (y in current until frameHeight - current) bitmap.setPixels(row, 0, frameWidth, 0, y, frameWidth, 1)
            }
            return bitmap
        }
    }

    private fun wrap(video: Decoder) = StreamBorders(video).apply {
        layout(0, 0, frameWidth, frameHeight)
        video.layout(0, 0, frameWidth, frameHeight)
    }

    private fun advance(ms: Long) = main.idleFor(Duration.ofMillis(ms))
    private fun pumpUntil(condition: () -> Boolean) {
        // The bitmap reader uses a real worker. Give its callback turns on the paused main looper.
        val end = System.nanoTime() + 8_000_000_000L
        while (!condition() && System.nanoTime() < end) {
            Thread.sleep(3)
            advance(10)
        }
        assertTrue("Timed out waiting for the video worker", condition())
    }

    @Test fun aMapAfterSixSecondsGetsOneAnimatedZoomAndNeverMovesUnderAFinger() {
        val video = Decoder()
        val layer = wrap(video)
        var reveals = 0
        try {
            assertTrue(layer.hold { reveals++ })
            advance(170)
            assertEquals(1, reveals)
            assertEquals(1, layer.childCount)
            assertEquals(1f, layer.scaleX, 0f)
            assertFalse(layer.hold { fail("Second reveal") })
            advance(6000)
            layer.onMotion(MotionEvent.ACTION_DOWN)
            video.edge = 6
            pumpUntil { layer.fit != null }
            val target = requireNotNull(layer.fit)
            assertEquals(BorderFit(800, 480, 5, 5, 5, 5), target)
            assertEquals(1f, layer.scaleX, 0f)
            assertEquals(0f, layer.inputX(0f, 800f), 0f)
            assertEquals(1, video.allocations)
            assertTrue(video.lastBuffer!!.isRecycled)
            val count = video.attempts
            // Do not let Robolectric auto-advance the entire animation within one idle().
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
            fun frames(count: Int) = repeat(count) { advance(10) }
            layer.onMotion(MotionEvent.ACTION_UP)
            if (ValueAnimator.areAnimatorsEnabled()) {
                frames(14)
                assertTrue("Expected partial zoom at 140 ms, got ${layer.scaleX} of ${target.zoomX}",
                    layer.scaleX > 1f && layer.scaleX < target.zoomX)
                assertEquals(layer.inputX(0f, 800f), layer.inputY(0f, 480f), .001f)
                assertEquals(0f, layer.translationX, .001f)
                val originalX = 135f
                val mapped = (originalX - 400f) * layer.scaleX + 400f + layer.translationX
                assertEquals(originalX, layer.inputX(mapped, 800f), .001f)
                layer.onMotion(MotionEvent.ACTION_DOWN)
                val paused = layer.scaleX
                frames(17)
                assertEquals(paused, layer.scaleX, 0.00001f)
                layer.onMotion(MotionEvent.ACTION_CANCEL)
            }
            frames(95)
            assertEquals(target.zoomX, layer.scaleX, .0001f)
            assertEquals(5f, layer.inputX(0f, 800f), .001f)
            assertEquals(795f, layer.inputX(800f, 800f), .001f)
            video.edge = 1
            advance(45000)
            assertEquals(count, video.attempts)
            assertEquals(1, reveals)
            assertEquals(target, layer.fit)
        } finally {
            layer.close()
            ShadowChoreographer.setPaused(false)
        }
    }

    @Test fun singlePixelBorderKeepsFullSizeAndOriginalTouchCoordinates() {
        val video = Decoder().apply { edge = 1; extraRight = 0 }
        val layer = wrap(video)
        try {
            var reveals = 0
            layer.hold { reveals++ }
            pumpUntil { video.attempts >= 2 }
            advance(30001)
            assertEquals(1, reveals)
            assertNull(layer.fit)
            assertEquals(1f, layer.scaleX, 0f)
            assertEquals(1f, layer.scaleY, 0f)
            assertEquals(799f, layer.inputX(799f, 800f), 0f)
        } finally { layer.close() }
    }

    @Test fun delayedSurfaceBecomesAvailableWellAfterTheFirstDecoderNotification() {
        val video = Decoder().apply { valid = false }
        val layer = wrap(video)
        var ready = 0
        try {
            layer.hold { ready++ }
            advance(20000)
            assertEquals(1, ready)
            assertEquals(0, video.attempts)
            video.valid = true
            video.edge = 4
            advance(1510)
            pumpUntil { layer.fit != null }
            advance(900)
            assertEquals(3f, layer.inputY(0f, 480f), .001f)
            assertEquals(1, ready)
        } finally { layer.close() }
    }

    @Test fun aChangingSplashCannotExhaustTheChecksBeforeADarkMapAppears() {
        val video = Decoder().apply {
            edge = 4
            changing = true
        }
        val layer = wrap(video)
        try {
            var reveals = 0
            layer.hold { reveals++ }
            pumpUntil { video.attempts >= 12 }
            assertNull(layer.fit)
            assertEquals(1, reveals)
            video.changing = false
            video.fill = 0xff121415.toInt()
            video.extraRight = 8
            pumpUntil { layer.fit != null }
            assertEquals(BorderFit(800, 480, 3, 3, 3, 3), layer.fit)
            assertEquals(1, reveals)
            advance(900)
            assertEquals(layer.inputX(0f, 800f), layer.inputY(0f, 480f), .001f)
        } finally { layer.close() }
    }

    @Test fun startupDeadlineAndDisposalRejectAllLateFrames() {
        val video = Decoder().apply { valid = false }
        val layer = wrap(video)
        var ready = 0
        val start = SystemClock.uptimeMillis()
        layer.hold { ready++ }
        advance(30001)
        assertTrue(SystemClock.uptimeMillis() >= start + 30000)
        video.valid = true
        video.edge = 7
        advance(10000)
        assertNull(layer.fit)
        assertEquals(1, ready)
        assertEquals(0, video.attempts)
        assertEquals(1f, layer.scaleX, 0f)
        layer.close()
    }
}
