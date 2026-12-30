package com.andrerinas.openheadunit.tabruta

import android.graphics.Bitmap
import android.os.Handler
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import com.andrerinas.openheadunit.view.GlProjectionView
import com.andrerinas.openheadunit.decoder.video.VideoSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One reusable bitmap per short measurement, never a copy of the activity or its overlays. */
internal class BorderFrames(
    private val video: View,
    private val main: Handler,
    private val decoderSize: () -> VideoSize?,
) {
    private var reduced = false
    private var buffer: Bitmap? = null
    private var bands = IntArray(0)
    var reads = 0
        private set
    var details = ""
        private set
    var copyError: Int? = null
        private set

    /** The caller releases the bitmap only after PixelCopy has returned, even on cancellation. */
    suspend fun read(): BorderFit? {
        if (!video.isAttachedToWindow || video.windowVisibility != View.VISIBLE) return null
        val surface = (video as? SurfaceView)?.holder
        val texture = video as? TextureView
        val sw = surface?.surfaceFrame?.width() ?: video.width
        val sh = surface?.surfaceFrame?.height() ?: video.height
        val sx = video.scaleX
        val sy = video.scaleY
        val gl = video is GlProjectionView
        if (sw <= 0 || sh <= 0 || (surface?.surface?.isValid != true && texture?.isAvailable != true)) return null
        // A decoder buffer can be 2560 × 1440 while the View is 2560 × 1600. Copying
        // to the view's aspect ratio or reducing to 1080p blends thin dark edges away.
        // GLES alone already rendered the transformed picture into a panel-sized surface.
        fun size() = if (gl) null else decoderSize()?.takeIf { it.width > 0 && it.height > 0 }
        val decoded = size()
        val sourceWidth = decoded?.width ?: sw
        val sourceHeight = decoded?.height ?: sh
        val maxPixels = if (reduced) 1_440_000f else 4_096_000f
        val factor = minOf(1f, 2560f / maxOf(sourceWidth, sourceHeight),
            sqrt(maxPixels / sourceWidth / sourceHeight))
        val w = (sourceWidth * factor).roundToInt()
        val h = (sourceHeight * factor).roundToInt()
        val area = BlackBorderDetector.visible(w, h, sx, sy, gl) ?: return null
        val bitmap = buffer?.takeIf { it.width == w && it.height == h } ?: run {
            close()
            try {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { buffer = it }
            } catch (oom: OutOfMemoryError) {
                if (reduced || w * h <= 1_440_000) throw oom
                reduced = true
                return null
            }
        }
        if (surface != null) {
            val source = surface.surface
            val result = withContext(Dispatchers.IO) {
                suspendCoroutine<Int> { done ->
                    PixelCopy.request(source, bitmap, { status -> done.resume(status) }, main)
                }
            }
            if (result != PixelCopy.SUCCESS) {
                if (result == PixelCopy.ERROR_DESTINATION_INVALID) reduced = true
                copyError = result
                return null
            }
        } else if (texture?.getBitmap(bitmap) == null) return null

        val result = withContext(Dispatchers.Default) { measure(bitmap, area, sx < 0 && !gl) }
        if (decoded != size()) return null
        if (video.scaleX != sx || video.scaleY != sy || !video.isAttachedToWindow ||
            sw != (surface?.surfaceFrame?.width() ?: video.width) ||
            sh != (surface?.surfaceFrame?.height() ?: video.height)) return null
        reads++
        return result
    }

    /** Four bulk reads instead of thousands of getPixel calls on an older tablet. */
    private fun measure(bitmap: Bitmap, a: BlackBorderDetector.Area, mirror: Boolean): BorderFit? {
        val d = a.rows
        val left = 2 * a.w * d
        val right = left + a.h * d
        val needed = right + a.h * d
        if (bands.size < needed) bands = IntArray(needed)
        bitmap.getPixels(bands, 0, a.w, a.x, a.y, a.w, d)
        bitmap.getPixels(bands, a.w * d, a.w, a.x, a.y + a.h - d, a.w, d)
        bitmap.getPixels(bands, left, d, a.x, a.y, d, a.h)
        bitmap.getPixels(bands, right, d, a.x + a.w - d, a.y, d, a.h)
        return BlackBorderDetector.detect(a, mirror, adaptive = reads >= 2, diagnostic = { details = it }) { x, y ->
            when {
                y < d -> bands[y * a.w + x]
                y >= a.h - d -> bands[(2 * d + y - a.h) * a.w + x]
                x < d -> bands[left + y * d + x]
                else -> bands[right + y * d + x - a.w + d]
            }
        }
    }

    fun close() {
        buffer?.recycle()
        buffer = null
        bands = IntArray(0)
    }
}
