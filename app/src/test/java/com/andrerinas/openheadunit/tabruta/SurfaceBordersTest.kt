package com.andrerinas.openheadunit.tabruta

import android.graphics.Bitmap
import com.andrerinas.openheadunit.decoder.video.VideoSize
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*

/** Use the actual SurfaceView path. Only SurfaceFlinger's copy of the decoder buffer is simulated. */
@Implements(PixelCopy::class)
class DecoderCopy {
    companion object {
        @Volatile var available = false
        @Volatile var calls = 0
        @Volatile var observed: Surface? = null
        @Volatile var callback: Runnable? = null
        @Volatile var inFlight: Bitmap? = null

        @JvmStatic @Implementation
        fun request(source: Surface, dest: Bitmap, listener: PixelCopy.OnPixelCopyFinishedListener, handler: Handler) {
            calls++
            observed = source
            inFlight = dest
            val status = if (available) {
                val w = dest.width
                val h = dest.height
                val pixels = IntArray(w * h) { 0xff101213.toInt() }
                for (y in 5 until h - 5) pixels.fill(0xff242526.toInt(), y * w + 5, (y + 1) * w - 5)
                dest.setPixels(pixels, 0, w, 0, 0, w, h)
                PixelCopy.SUCCESS
            } else PixelCopy.ERROR_SOURCE_NO_DATA
            callback = Runnable { handler.post { listener.onPixelCopyFinished(status) } }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [29, 36], shadows = [DecoderCopy::class])
@LooperMode(LooperMode.Mode.PAUSED)
class SurfaceBordersTest {
    private val main get() = shadowOf(Looper.getMainLooper())
    private fun pumpUntil(done: () -> Boolean) {
        val end = System.nanoTime() + 8_000_000_000L
        while (!done() && System.nanoTime() < end) {
            Thread.sleep(4)
            main.idle()
        }
        assertTrue(done())
    }
    private fun advance(ms: Long) = main.idleFor(java.time.Duration.ofMillis(ms))
    private fun complete() {
        pumpUntil { DecoderCopy.callback != null }
        val work = requireNotNull(DecoderCopy.callback)
        DecoderCopy.callback = null
        work.run()
    }
    private fun simulate(decoded: VideoSize? = null, block: (StreamBorders, Surface) -> Unit) {
        DecoderCopy.calls = 0
        DecoderCopy.available = false
        DecoderCopy.callback = null
        DecoderCopy.inFlight = null
        val texture = SurfaceTexture(1)
        val source = Surface(texture)
        val video = object : SurfaceView(RuntimeEnvironment.getApplication()) {
            override fun isAttachedToWindow() = true
            override fun getWindowVisibility() = View.VISIBLE
            override fun getHolder() = object : SurfaceHolder by super.getHolder() {
                override fun getSurfaceFrame() = if (decoded == null) Rect(0, 0, 1280, 720) else Rect(0, 0, 2560, 1600)
                override fun getSurface() = source
            }
        }
        val layer = StreamBorders(video, decoderSize = { decoded })
        try {
            assertTrue(source.isValid)
            layer.layout(0, 0, 2560, 1600)
            video.layout(0, 0, 2560, 1600)
            block(layer, source)
        } finally {
            layer.close()
            source.release()
            texture.release()
            DecoderCopy.observed = null
            DecoderCopy.inFlight = null
            DecoderCopy.callback = null
        }
    }

    @Test fun handlesDecoderWithoutDataThenMeasuresItsSurfaceEvenWhenTheWindowIsLarger() = simulate { layer, source ->
        var revealed = 0
        layer.hold { revealed++ }
        complete()
        main.idle()
        advance(2000)
        pumpUntil { DecoderCopy.callback != null }
        assertSame(source, DecoderCopy.observed)
        assertEquals(1, revealed)
        assertNull(layer.fit)
        DecoderCopy.available = true
        val end = System.nanoTime() + 8_000_000_000L
        while (layer.fit == null && System.nanoTime() < end) {
            if (DecoderCopy.callback != null) complete()
            Thread.sleep(4)
            advance(15)
        }
        assertEquals(BorderFit(2560, 1600, 7, 7, 7, 7), layer.fit)
        advance(1000)
        assertEquals(7f, layer.inputX(0f, 2560f), .002f)
        assertTrue(DecoderCopy.inFlight!!.isRecycled)
        assertEquals(1, revealed)
    }

    @Test fun sampleTheNegotiatedSurfaceAcrossProfilesOnATenInchTablet() {
        val modes = listOf(
            Picture.SAFE to VideoSize(1280, 720), Picture.COOL to VideoSize(1280, 720),
            Picture.BALANCED to VideoSize(1920, 1080), Picture.SHARP to VideoSize(2560, 1440),
            Picture.ADAPTIVE to VideoSize(1280, 720), Picture.ADAPTIVE to VideoSize(1920, 1080),
            Picture.ADAPTIVE to VideoSize(2560, 1440)
        )
        assertEquals(Picture.entries.toSet(), modes.map { it.first }.toSet())
        for ((mode, size) in modes) simulate(size) { layer, _ ->
            DecoderCopy.available = true
            layer.hold {}
            pumpUntil { DecoderCopy.callback != null }
            val bitmap = requireNotNull(DecoderCopy.inFlight)
            assertEquals(size.width, bitmap.width)
            assertEquals(size.height, bitmap.height)
            val end = System.nanoTime() + 8_000_000_000L
            while (layer.fit == null && System.nanoTime() < end) {
                if (DecoderCopy.callback != null) complete()
                Thread.sleep(4)
                advance(15)
            }
            val n = when (size.height) { 720 -> 7; 1080 -> 4; else -> 3 }
            assertEquals(mode.title, BorderFit(2560, 1600, n, n, n, n), layer.fit)
            advance(1000)
            assertEquals(n.toFloat(), layer.inputX(0f, 2560f), .002f)
            assertEquals(n.toFloat(), layer.inputY(0f, 1600f), .002f)
            assertEquals(2560f - n, layer.inputX(2560f, 2560f), .002f)
            assertEquals(1600f - n, layer.inputY(1600f, 1600f), .002f)
            assertTrue(bitmap.isRecycled)
        }
    }

    @Test fun disposalWaitsForAnOutstandingPixelCopyAndNeverRevealsTheOldWindow() = simulate { layer, _ ->
        layer.hold { fail("Stale renderer") }
        pumpUntil { DecoderCopy.callback != null }
        layer.close()
        assertFalse(DecoderCopy.inFlight!!.isRecycled)
        complete()
        pumpUntil { DecoderCopy.inFlight!!.isRecycled }
        assertNull(layer.fit)
        assertEquals(1, DecoderCopy.calls)
    }
}
