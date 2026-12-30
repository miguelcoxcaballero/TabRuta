package com.andrerinas.openheadunit.tabruta

import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, shadows = [SignedApplicationShadow::class],
    sdk = [29, 36], qualifiers = "es-rES-sw800dp-w1280dp-h800dp-land-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class ChargeCoverTest {
    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80))
    private fun window(block: (FragmentActivity, ViewGroup, View) -> Unit) {
        Robolectric.buildActivity(FragmentActivity::class.java).setup().use {
            val owner = it.get()
            owner.setTheme(R.style.Theme_TabRuta)
            val video = FrameLayout(owner)
            video.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            owner.setContentView(video)
            val root = owner.findViewById<ViewGroup>(android.R.id.content)
            settle()
            block(owner, root, video)
        }
    }
    private fun ViewGroup.top() = getChildAt(childCount - 1)
    private fun View.labels(): List<String> = when (this) {
        is TextView -> listOf(text.toString())
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).labels() }
        else -> emptyList()
    }
    private fun ChargeCover.touch(action: Int): Boolean {
        val ev = MotionEvent.obtain(1L, 2L, action, 50f, 50f, 0)
        return try { consume(ev) } finally { ev.recycle() }
    }

    @After fun clear() = ChargeLaunch.reset()

    @Test fun launcherHandoffRevealsTheVideoOnlyOnceTheFirstFrameIsReady() = window { owner, root, video ->
        assertNull(ChargeCover.video(owner))
        ChargeLaunch.start()
        val layer = requireNotNull(ChargeCover.video(owner))
        settle()
        assertTrue(root.top() is ChargeLoadingView)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, video.importantForAccessibility)
        assertTrue(layer.touch(MotionEvent.ACTION_DOWN))
        assertTrue(layer.firstFrame())
        settle()
        assertSame(video, root.top())
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, video.importantForAccessibility)
        assertTrue(layer.touch(MotionEvent.ACTION_UP))
        assertFalse(layer.touch(MotionEvent.ACTION_DOWN))
        assertFalse(layer.firstFrame())
    }

    @Test fun aFinishingWindowCannotUncoverItsReplacement() = window { owner, _, _ ->
        ChargeLaunch.start()
        val layer = requireNotNull(ChargeCover.video(owner))
        settle()
        owner.finish()
        assertFalse(layer.firstFrame())
        assertTrue(ChargeLaunch.covering)
    }

    @Test fun touchingWhileWaitingForVideoKeepsTheSurfaceAttached() = window { owner, root, video ->
        ChargeLaunch.start()
        val layer = requireNotNull(ChargeCover.video(owner))
        settle()
        assertTrue(layer.touch(MotionEvent.ACTION_DOWN))
        assertTrue(layer.touch(MotionEvent.ACTION_UP))
        settle()
        assertTrue(ChargeLaunch.details)
        assertTrue(root.top() is TabletHome)
        assertTrue(root.top().labels().contains("Conectando…"))
        assertSame(root, video.parent)
        assertTrue(video.isShown)
        assertFalse(owner.isFinishing)
        assertNull(shadowOf(owner).nextStartedActivity)
        assertTrue(layer.firstFrame())
        settle()
        assertSame(video, root.top())
        assertEquals(1, root.childCount)
    }

    @Test fun alreadyRevealedProgressDoesNotTurnBlackAgainDuringHandoff() = window { owner, root, video ->
        ChargeLaunch.start()
        ChargeLaunch.reveal()
        val layer = requireNotNull(ChargeCover.video(owner))
        settle()
        assertTrue(root.top() is TabletHome)
        assertTrue(layer.firstFrame())
        settle()
        assertSame(video, root.top())
    }

    @Test fun aManualWakeOnBatteryShowsSettingsAndAFailureLeavesATappableHint() = window { owner, root, home ->
        ChargeCover.home(owner)
        ChargeLaunch.reset(asleep = true)
        settle()
        assertFalse((root.top() as ChargeLoadingView).indicator.isShown)
        ChargeLaunch.manualWake()
        settle()
        assertSame(home, root.top())
        ChargeLaunch.start()
        ChargeLaunch.needsHelp()
        settle()
        val hint = root.top() as ChargeLoadingView
        assertFalse(hint.indicator.isShown)
        assertTrue(hint.labels().contains("Toca para revisar la conexión"))
        assertTrue(hint.performClick())
        settle()
        assertSame(home, root.top())
    }
}
