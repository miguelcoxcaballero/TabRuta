package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import com.andrerinas.openheadunit.view.GlProjectionView
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Wrap only the video. The normal projection scale, the dimmer, touch overlay and loading
 * screen stay independent. A black cover blocks the very first buffer, including on warm start.
 */
internal class StreamBorders(private val video: View, previous: BorderFit? = null) : FrameLayout(video.context) {
    companion object {
        private const val KEY = "remove_android_auto_black_borders"
        private const val MAX_WAIT_MS = 480L
        fun enabled(ctx: Context) = ctx.getSharedPreferences("tabruta", Context.MODE_PRIVATE).getBoolean(KEY, false)
        fun setEnabled(ctx: Context, value: Boolean) {
            ctx.getSharedPreferences("tabruta", Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cover = View(context).apply { setBackgroundColor(Color.BLACK) }
    private var reveal: (() -> Unit)? = null
    private var settled = false
    private var closed = false
    private val timeout = Runnable { finish(null) }
    private val uncover: Runnable = object : Runnable {
        override fun run() {
            if (!closed && reveal != null) {
                main.removeCallbacks(this)
                removeView(cover)
                val ready = reveal
                reveal = null
                ready?.invoke()
            }
        }
    }
    var fit: BorderFit? = previous
        private set

    init {
        addView(video)
        if (previous != null) {
            settled = true
            adjust()
        } else addView(cover, LayoutParams(-1, -1))
    }

    /** All first-frame paths (decoder, watchdog and reconnect) share a single decision. */
    fun hold(onReady: () -> Unit): Boolean {
        if (closed) return true
        if (reveal != null) return true
        if (settled) return false
        reveal = onReady
        main.postDelayed(timeout, MAX_WAIT_MS)
        scope.launch {
            var last: BorderFit? = null
            repeat(5) { index ->
                if (index > 0) delay(40L + index * 10)
                val candidate = try { sample() }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { null }
                    catch (_: OutOfMemoryError) { return@launch finish(null) }
                if (!isActive || settled || closed) return@launch
                if (candidate != null) {
                    val safe = last?.confirmedBy(candidate)
                    if (safe != null) return@launch finish(safe)
                }
                last = candidate
            }
            finish(null)
        }
        return true
    }

    private fun finish(result: BorderFit?) {
        if (settled || closed) return
        settled = true
        main.removeCallbacks(timeout)
        scope.cancel()
        fit = result
        if (result == null) return uncover.run()
        adjust()
        // Latch the transform in a traversal while still covered. No animated zoom or late retry.
        postOnAnimation { if (!closed) postOnAnimation(uncover) }
        main.postDelayed(uncover, 100)
    }

    private fun adjust() {
        val trim = fit ?: return
        scaleX = trim.zoomX
        scaleY = trim.zoomY
        translationX = trim.offsetX(width * abs(video.scaleX).coerceAtMost(1f))
        translationY = trim.offsetY(height * abs(video.scaleY).coerceAtMost(1f))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        adjust()
    }

    fun inputX(x: Float, width: Float) = fit?.inputX(x, width, translationX) ?: x
    fun inputY(y: Float, height: Float) = fit?.inputY(y, height, translationY) ?: y

    fun close() {
        closed = true
        main.removeCallbacks(timeout)
        main.removeCallbacks(uncover)
        removeCallbacks(uncover)
        reveal = null
        scope.cancel()
    }

    /** PixelCopy reads the video surface itself, never the window with the cover on top.
     * A late callback still owns its bitmap until the copy returns, even after cancellation.
     */
    private suspend fun sample(): BorderFit? {
        if (!video.isAttachedToWindow) return null
        val surface = (video as? SurfaceView)?.holder
        val texture = video as? TextureView
        val sw = surface?.surfaceFrame?.width() ?: video.width
        val sh = surface?.surfaceFrame?.height() ?: video.height
        val sx = video.scaleX
        val sy = video.scaleY
        if (sw <= 0 || sh <= 0 || (surface?.surface?.isValid != true && texture?.isAvailable != true)) return null
        val fraction = minOf(1f, 1920f / maxOf(sw, sh))
        val w = (sw * fraction).roundToInt()
        val h = (sh * fraction).roundToInt()
        val buffer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val ok = if (surface != null) {
                val source = surface.surface
                withContext(Dispatchers.IO) {
                    suspendCoroutine { done ->
                        PixelCopy.request(source, buffer, { status -> done.resume(status == PixelCopy.SUCCESS) }, main)
                    }
                }
            } else texture?.getBitmap(buffer) != null
            if (!ok) return null
            val result = withContext(Dispatchers.Default) {
                BlackBorderDetector.measure(w, h, sx, sy, video is GlProjectionView, buffer::getPixel)
            }
            return result?.takeIf { video.scaleX == sx && video.scaleY == sy }
        } finally {
            buffer.recycle()
        }
    }
}
