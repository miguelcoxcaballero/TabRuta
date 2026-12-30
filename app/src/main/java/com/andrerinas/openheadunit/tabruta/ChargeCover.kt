package com.andrerinas.openheadunit.tabruta

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.andrerinas.openheadunit.utils.ScreenPower
import kotlinx.coroutines.launch

/** Draw a complete first frame even before animations start or when motion is disabled. */
private class ChargeRing(context: Context) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private val turn = ObjectAnimator.ofFloat(this, ROTATION, 0f, 360f).apply {
        interpolator = LinearInterpolator()
        duration = 1_140L
        repeatCount = ValueAnimator.INFINITE
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = minOf(cx, cy) - stroke.strokeWidth
        if (r <= 0f) return
        stroke.color = 0xff3c4043.toInt()
        canvas.drawCircle(cx, cy, r, stroke)
        stroke.color = 0xffdadce0.toInt()
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 104f, false, stroke)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && ValueAnimator.areAnimatorsEnabled()) {
            if (!turn.isStarted) turn.start()
        } else turn.cancel()
    }

    override fun onDetachedFromWindow() {
        turn.cancel()
        super.onDetachedFromWindow()
    }
}

/** Opaque even in the light theme. No window permission and no replacement activity. */
internal class ChargeLoadingView(context: Context) : FrameLayout(context) {
    val indicator: View = ChargeRing(context).apply {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val hint = TextView(context).apply {
        text = "Toca para revisar la conexión"
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(0xffbdc1c6.toInt())
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        setBackgroundColor(Color.BLACK)
        addView(indicator, LayoutParams(context.px(38), context.px(38), Gravity.CENTER))
        addView(hint, LayoutParams(WRAP, WRAP, Gravity.CENTER))
        isFocusable = true
        isSoundEffectsEnabled = false
        setOnClickListener { ChargeLaunch.reveal() }
    }

    fun show(screen: ChargeLaunch.Screen) {
        indicator.visibility = if (screen == ChargeLaunch.Screen.LOADING) VISIBLE else GONE
        hint.visibility = if (screen == ChargeLaunch.Screen.ATTENTION) VISIBLE else GONE
        contentDescription = when (screen) {
            ChargeLaunch.Screen.LOADING -> "Conectando con Android Auto. Toca para ver TabRuta."
            ChargeLaunch.Screen.ATTENTION -> hint.text
            else -> "Mostrar TabRuta"
        }
    }
}

/**
 * Keep the real home and decoder attached underneath. The second window owns the surface
 * Android Auto needs to produce a first frame, so revealing details must not finish it.
 */
internal class ChargeCover private constructor(
    private val activity: ComponentActivity,
    private val videoSession: Long?
) : DefaultLifecycleObserver {
    private val content = activity.findViewById<ViewGroup>(android.R.id.content)
    private var top: View? = null
    private val hidden = mutableMapOf<View, Int>()
    private var localGesture = false
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { ChargeLaunch.reveal() }
    }

    init {
        activity.lifecycle.addObserver(this)
        activity.onBackPressedDispatcher.addCallback(activity, back)
        // Observe while stopped too. A charging broadcast can precede onStart and onResume.
        activity.lifecycleScope.launch { ChargeLaunch.screen.collect { render(it) } }
    }

    private fun render(state: ChargeLaunch.Screen) {
        val currentVideo = videoSession != null && videoSession == ChargeLaunch.session
        val next = when {
            videoSession != null && !currentVideo -> null
            ChargeLaunch.covering -> (top as? ChargeLoadingView ?: ChargeLoadingView(activity)).apply { show(state) }
            currentVideo && ChargeLaunch.details -> top as? TabletHome ?: waitingForVideo()
            else -> null
        }
        back.isEnabled = next is ChargeLoadingView
        if (next === top) return
        top?.let(content::removeView)
        top = next
        if (next == null) {
            hidden.forEach { (view, previous) -> view.importantForAccessibility = previous }
            hidden.clear()
        } else {
            for (i in 0 until content.childCount) {
                val child = content.getChildAt(i)
                if (child !in hidden) hidden[child] = child.importantForAccessibility
                child.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            content.addView(next, ViewGroup.LayoutParams(FULL, FULL))
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        if (videoSession == null && ChargeToConnect.phase.value == ChargePhase.PARKED &&
            ScreenPower.isInteractive(activity) == false) ChargeLaunch.reset(asleep = true)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        top?.let(content::removeView)
        top = null
        hidden.clear()
        back.remove()
    }

    private fun waitingForVideo() = TabletHome(activity).apply {
        showStarting()
        // Only an explicit navigation choice leaves the decoder window. Merely revealing
        // progress keeps it drawing and the first frame takes over automatically.
        fun open(action: (TabletHome) -> Unit) {
            nextAction = action
            AapProjectionActivity.returnToAppHome(activity)
        }
        onUsb = { open { it.showConnection() } }
        onExecution = { open { it.onExecution() } }
        onSettings = { open { it.onSettings() } }
        onAudio = { open { it.onAudio() } }
        onPower = { open { it.onPower() } }
        onHelp = { open { it.onHelp() } }
        onUpdates = { open { it.onUpdates() } }
        onAbout = { open { it.onAbout() } }
        onExit = { open { it.onExit() } }
    }

    /** Consume the whole gesture, including a finger lifted after the first frame. */
    fun consume(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) localGesture = top != null
        if (!localGesture) return false
        top?.let { view ->
            val origin = IntArray(2)
            view.getLocationInWindow(origin)
            val local = MotionEvent.obtain(event)
            try {
                local.offsetLocation(-origin[0].toFloat(), -origin[1].toFloat())
                view.dispatchTouchEvent(local)
            } finally { local.recycle() }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
            localGesture = false
        return true
    }

    fun firstFrame(): Boolean = !activity.isFinishing && !activity.isDestroyed &&
        videoSession?.let(ChargeLaunch::firstFrame) == true

    companion object {
        private var nextAction: ((TabletHome) -> Unit)? = null

        fun resume(home: TabletHome) {
            val action = nextAction ?: return
            nextAction = null
            if (!ChargeLaunch.details || ChargeToConnect.phase.value.waiting) return
            ChargeLaunch.reset()
            action(home)
        }

        fun home(activity: ComponentActivity) = ChargeCover(activity, null)
        fun video(activity: ComponentActivity): ChargeCover? =
            ChargeLaunch.session?.let { ChargeCover(activity, it) }
    }
}
