package com.andrerinas.openheadunit.tabruta

import kotlin.math.abs
import kotlin.math.roundToInt

/** Coordinates in the visible part of the video, after the normal fit and negotiated margins. */
internal data class BorderFit(
    val width: Int, val height: Int, val left: Int, val top: Int, val right: Int, val bottom: Int
) {
    val zoomX get() = width.toFloat() / (width - left - right)
    val zoomY get() = height.toFloat() / (height - top - bottom)
    fun offsetX(contentWidth: Float) = (right - left) * 0.5f * contentWidth / (width - left - right)
    fun offsetY(contentHeight: Float) = (bottom - top) * 0.5f * contentHeight / (height - top - bottom)

    /** Only remove pixels confirmed black on both frames. */
    fun confirmedBy(next: BorderFit): BorderFit? {
        if (width != next.width || height != next.height ||
            abs(left - next.left) > 1 || abs(right - next.right) > 1 ||
            abs(top - next.top) > 1 || abs(bottom - next.bottom) > 1) return null
        return BorderFit(width, height, minOf(left, next.left), minOf(top, next.top),
            minOf(right, next.right), minOf(bottom, next.bottom))
    }

    fun inputX(x: Float, size: Float, offset: Float) = size / 2 + (x - size / 2 - offset) / zoomX
    fun inputY(y: Float, size: Float, offset: Float) = size / 2 + (y - size / 2 - offset) / zoomY
}

/** Only straight edges count. Rounded black corners never contribute to the depth. */
internal object BlackBorderDetector {
    private const val SAMPLES = 160
    private data class Band(val depth: Int, val transition: Boolean)

    fun measure(width: Int, height: Int, scaleX: Float, scaleY: Float, composited: Boolean,
                pixel: (Int, Int) -> Int): BorderFit? {
        // PixelCopy reads the source buffer, except on GLES which renders its own fit first.
        fun inset(size: Int, factor: Float): Int {
            val visible = if (composited) minOf(1f, abs(factor)) else 1f / maxOf(1f, abs(factor))
            return ((1f - visible) * size * .5f).roundToInt()
        }
        if (!scaleX.isFinite() || !scaleY.isFinite() || scaleX == 0f || scaleY == 0f) return null
        val x0 = inset(width, scaleX)
        val y0 = inset(height, scaleY)
        val w = width - 2 * x0
        val h = height - 2 * y0
        if (minOf(w, h) < 200) return null
        val limit = (minOf(w, h) * .03f).toInt().coerceAtMost(48)
        fun scan(vertical: Boolean, far: Boolean): Band {
            val span = if (vertical) h else w
            val edge = if (vertical) w else h
            val skip = span / 10
            var depth = 0
            var contrast = 0
            for (d in 0..limit + 2) {
                val normal = if (far) edge - 1 - d else d
                var lit = 0
                var peak = 0
                for (i in 0 until SAMPLES) {
                    val t = skip + i * (span - 2 * skip - 1) / (SAMPLES - 1)
                    val color = if (vertical) pixel(x0 + normal, y0 + t) else pixel(x0 + t, y0 + normal)
                    val intensity = maxOf(color ushr 16 and 255, color ushr 8 and 255, color and 255)
                    if (intensity > 16) lit++
                    if (intensity > 23) peak++
                }
                if (depth == d && lit == 0) {
                    depth++
                    if (depth > limit) break
                } else {
                    if (depth == 0) return Band(0, false)
                    if (peak >= SAMPLES / 8) contrast++
                    if (contrast >= 2) return Band(depth, true)
                    if (d >= depth + 2) break
                }
            }
            return Band(depth, false)
        }
        val l = scan(true, false)
        val r = scan(true, true)
        val t = scan(false, false)
        val b = scan(false, true)
        val bands = listOf(l, r, t, b)
        if (bands.any { it.depth == 0 } || bands.count { it.transition } < 3) return null
        // A dark navigation bar may touch one side. Never zoom through it to find a bright icon.
        fun safe(a: Band, opposite: Band) = if (a.transition) a.depth else minOf(a.depth, opposite.depth)
        val left = safe(l, r)
        val right = safe(r, l)
        val top = safe(t, b)
        val bottom = safe(b, t)
        if (abs(left - right) > maxOf(2, minOf(left, right) / 2) ||
            abs(top - bottom) > maxOf(2, minOf(top, bottom) / 2)) return null
        return if (scaleX < 0 && !composited) BorderFit(w, h, right, top, left, bottom)
            else BorderFit(w, h, left, top, right, bottom)
    }
}
