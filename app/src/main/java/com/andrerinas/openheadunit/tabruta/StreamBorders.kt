package com.andrerinas.openheadunit.tabruta

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import com.andrerinas.openheadunit.decoder.video.VideoSize
import kotlinx.coroutines.*

/**
 * Keep Android Auto's own scale and touch overlay independent. The fast path sets the
 * transform behind the loading screen. A late map gets one eased zoom, never a jump.
 */
internal class StreamBorders(
    private val video: View,
    previous: BorderFit? = null,
    private val decoderSize: () -> VideoSize? = { null },
    private val frameClock: () -> Long = { 0L }
) : FrameLayout(video.context) {
    companion object {
        private const val KEY = "remove_android_auto_black_borders"
        private const val COVER_MS = 160L
        private const val WINDOW_MS = 30_000L
        private const val ZOOM_MS = 460L
        // Sparse reads after the splash screen. An apparent edge gets a prompt second read.
        private val samples = longArrayOf(0, 75, 260, 520, 900, 1400, 2100, 3000, 4100, 5400,
            7000, 9000, 11500, 14000, 16500, 19000, 21500, 24000, 26500, 29500)
        private var report = "Sin medición en esta sesión"
        fun enabled(ctx: Context) = ctx.getSharedPreferences("tabruta", Context.MODE_PRIVATE).getBoolean(KEY, false)
        fun setEnabled(ctx: Context, value: Boolean) {
            ctx.getSharedPreferences("tabruta", Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
            report = "Pendiente de la próxima conexión"
        }
        fun diagnostics(ctx: Context) = "Bordes · " + if (enabled(ctx)) report else "Desactivado"
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cover = View(context).apply { setBackgroundColor(Color.BLACK) }
    private var reveal: (() -> Unit)? = null
    private var started = previous != null
    private var released = previous != null
    private var closed = false
    private var touching = false
    private var animation: ValueAnimator? = null
    private var fraction = if (previous == null) 0f else 1f
    private val uncover = Runnable { showVideo() }
    private val deadline = Runnable {
        report = "Sin ajuste · terminó el tiempo de medición"
        scope.cancel()
    }
    var fit: BorderFit? = previous
        private set

    init {
        addView(video)
        if (previous == null) addView(cover, LayoutParams(-1, -1)) else adjust()
    }

    /** Decoder, watchdog and reconnect share one startup. Sampling does not hold up the map. */
    fun hold(onReady: () -> Unit): Boolean {
        if (closed) return true
        if (started) return !released
        started = true
        reveal = onReady
        report = "Buscando el marco de Android Auto"
        main.postDelayed(uncover, COVER_MS)
        main.postDelayed(deadline, WINDOW_MS)
        scope.launch { measureStartup() }
        return true
    }

    private fun showVideo() {
        if (closed || released) return
        released = true
        main.removeCallbacks(uncover)
        removeView(cover)
        val ready = reveal
        reveal = null
        ready?.invoke()
    }

    private suspend fun measureStartup() {
        val reader = BorderFrames(video, main, decoderSize)
        val start = SystemClock.uptimeMillis()
        var lastReadAt = -1L
        var lastFrame = -1L
        var last: BorderFit? = null
        var matches = 0
        var checksInBurst = 0
        var index = 0
        var attempts = 0
        try {
            while (index < samples.size || last != null) {
                val now = SystemClock.uptimeMillis() - start
                // Near an edge, request at most two extra checks. A moving splash screen
                // must not spend the whole sampling budget before the map appears.
                val followUp = last != null && checksInBurst < 2
                if (!followUp && index == samples.size) break
                val due = if (followUp) now + 75L else samples[index++]
                checksInBurst = if (followUp) checksInBurst + 1 else 0
                if (due >= WINDOW_MS || attempts >= samples.size * 3) break
                delay((due - now).coerceAtLeast(0))
                currentCoroutineContext().ensureActive()
                val elapsed = SystemClock.uptimeMillis() - start
                if (closed || elapsed >= WINDOW_MS) break
                // A slow decoder might have crossed several scheduled points. Never catch up
                // by copying the exact same buffer in a burst.
                while (index < samples.size && samples[index] <= elapsed) index++
                val stamp = frameClock()
                if (last == null && stamp > 0 && stamp == lastFrame && elapsed - lastReadAt < 1900) continue
                val before = reader.reads
                attempts++
                val candidate = try { reader.read()?.common() }
                    catch (e: CancellationException) { throw e }
                    catch (_: RuntimeException) { null }
                currentCoroutineContext().ensureActive()
                if (closed || SystemClock.uptimeMillis() - start >= WINDOW_MS) break
                if (reader.reads > before) {
                    lastFrame = stamp
                    lastReadAt = elapsed
                }
                val shared = candidate?.let { last?.confirmedBy(it) }
                matches = when {
                    candidate == null || candidate.left == 0 -> 0
                    shared == null -> 1
                    else -> matches + 1
                }
                // More tolerant night/asymmetric detection runs only after the initial
                // reads. Ask for three matches there. If a crop cannot spare a pixel,
                // continue looking for the map instead of locking onto the splash.
                val required = if (reader.reads > 2) 3 else 2
                if (shared != null && matches >= required && width > 0 && height > 0) {
                    val safe = shared.onScreen(width, height).withSafetyMargin()
                    if (safe.left > 0) {
                        report = "${shared.width} × ${shared.height} · ${safe.left} px por lado · ${elapsed} ms"
                        applyOnce(safe)
                        return
                    }
                    matches = 0
                    showVideo()
                }
                last = if (matches > 0) shared ?: candidate else null
            }
            if (!closed) report = when {
                reader.reads > 0 -> "Sin margen común en ${reader.reads} lecturas · ${reader.details}"
                reader.copyError != null -> "No se pudo leer el vídeo (PixelCopy ${reader.copyError})."
                else -> "No se pudo leer la superficie de vídeo."
            }
        } catch (_: OutOfMemoryError) {
            report = "Memoria insuficiente para medir el vídeo."
        } finally {
            main.removeCallbacks(deadline)
            reader.close()
        }
    }

    private fun applyOnce(result: BorderFit) {
        if (closed || fit != null) return
        fit = result
        if (!released) {
            main.removeCallbacks(uncover)
            fraction = 1f
            adjust()
            // Let SurfaceFlinger latch the scaled buffer before dropping the black cover.
            postOnAnimation { if (!closed) postOnAnimation(uncover) }
            main.postDelayed(uncover, 80)
        } else if (!touching) animateFit()
    }

    private fun animateFit() {
        if (closed || fraction >= 1f || fit == null || animation != null) return
        if (!ValueAnimator.areAnimatorsEnabled()) {
            fraction = 1f
            adjust()
            return
        }
        animation = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ZOOM_MS
            interpolator = PathInterpolator(.4f, 0f, .2f, 1f)
            addUpdateListener {
                fraction = it.animatedValue as Float
                adjust()
                if (fraction >= 1f) animation = null
            }
        }
        animation?.start()
    }

    /** Never move a map or button out from under a finger. */
    fun onMotion(action: Int) {
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                touching = true
                animation?.pause()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                if (released) animation?.resume() ?: animateFit()
            }
        }
    }

    private fun adjust() {
        if (width <= 0 || height <= 0) return
        val trim = fit?.onScreen(width, height) ?: return
        // Animate the inset, not two independent scale factors. This also keeps
        // the four edges equidistant halfway through the animation.
        val removed = 2f * trim.left * fraction
        scaleX = width / (width - removed)
        scaleY = height / (height - removed)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        adjust()
    }

    // Input must follow the displayed transform, not the target of a running animation.
    fun inputX(x: Float, width: Float) = BorderFit.inverse(x, width, translationX, scaleX)
    fun inputY(y: Float, height: Float) = BorderFit.inverse(y, height, translationY, scaleY)

    fun close() {
        closed = true
        main.removeCallbacks(deadline)
        main.removeCallbacks(uncover)
        removeCallbacks(uncover)
        animation?.cancel()
        animation = null
        reveal = null
        scope.cancel()
    }
}
