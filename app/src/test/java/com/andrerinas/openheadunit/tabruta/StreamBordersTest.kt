package com.andrerinas.openheadunit.tabruta

import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [29, 36])
@LooperMode(LooperMode.Mode.PAUSED)
class StreamBordersTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val main get() = shadowOf(Looper.getMainLooper())

    @Test fun noFramesReleasesOnceAtOriginalScaleAndNeverRestarts() {
        val wrap = StreamBorders(View(ctx))
        var count = 0
        assertEquals(2, wrap.childCount)
        assertTrue(wrap.hold { count++ })
        assertTrue(wrap.hold { fail("Duplicate first frame") })
        main.idleFor(Duration.ofMillis(600))
        assertEquals(1, count)
        assertEquals(1, wrap.childCount)
        assertNull(wrap.fit)
        assertEquals(1f, wrap.scaleX, 0f)
        assertEquals(56f, wrap.inputX(56f, 200f), 0f)
        assertFalse(wrap.hold { fail("Late zoom") })
        wrap.close()
    }

    @Test fun discardedRendererCannotUncoverItsReplacement() {
        val wrap = StreamBorders(View(ctx))
        assertTrue(wrap.hold { fail("Old callback") })
        wrap.close()
        main.idleFor(Duration.ofSeconds(1))
        assertNull(wrap.fit)
    }

    @Test fun rendererReplacementAppliesPreviousTransformBeforeDraw() {
        val fit = BorderFit(1280, 720, 5, 4, 6, 5)
        val target = View(ctx)
        val wrap = StreamBorders(target, fit)
        FrameLayout(ctx).addView(wrap)
        wrap.layout(0, 0, 1280, 720)
        assertEquals(fit.common().zoomX, wrap.scaleX, 0f)
        assertEquals(fit.common().zoomY, wrap.scaleY, 0f)
        assertEquals(1f, target.scaleX, 0f)
        assertEquals(4f, wrap.inputX(0f, 1280f), .001f)
        assertEquals(4f, wrap.inputY(0f, 720f), .001f)
        assertFalse(wrap.hold { fail("Must reuse the decision") })
        wrap.close()
    }
}
