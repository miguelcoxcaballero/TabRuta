package com.andrerinas.openheadunit.tabruta

import kotlin.math.abs
import kotlin.math.roundToInt

/** Coordinates inside the part of the video left by the projection's normal fit. */
internal data class BorderFit(
    val width: Int, val height: Int, val left: Int, val top: Int, val right: Int, val bottom: Int
) {
    val zoomX get() = width.toFloat() / (width - left - right)
    val zoomY get() = height.toFloat() / (height - top - bottom)
    fun offsetX(contentWidth: Float) = (right - left) * .5f * contentWidth / (width - left - right)
    fun offsetY(contentHeight: Float) = (bottom - top) * .5f * contentHeight / (height - top - bottom)

    /** Only remove pixels confirmed black on both reads. */
    fun confirmedBy(next: BorderFit): BorderFit? {
        if (width != next.width || height != next.height ||
            abs(left - next.left) > 1 || abs(right - next.right) > 1 ||
            abs(top - next.top) > 1 || abs(bottom - next.bottom) > 1) return null
        return BorderFit(width, height, minOf(left, next.left), minOf(top, next.top),
            minOf(right, next.right), minOf(bottom, next.bottom))
    }

    fun inputX(x: Float, size: Float, offset: Float) = inverse(x, size, offset, zoomX)
    fun inputY(y: Float, size: Float, offset: Float) = inverse(y, size, offset, zoomY)

    companion object {
        fun inverse(value: Float, size: Float, offset: Float, scale: Float): Float =
            size / 2 + (value - size / 2 - offset) / scale
    }
}

/** Measure straight sections only. An isolated codec speckle isn't a UI boundary. */
internal object BlackBorderDetector {
    private const val SAMPLES = 160
    private data class Band(val depth: Int, val transition: Boolean)
    data class Area(val x: Int, val y: Int, val w: Int, val h: Int) {
        val limit = (minOf(w, h) * .03f).toInt().coerceAtMost(48)
        val rows get() = limit + 4
    }

    fun visible(width: Int, height: Int, sx: Float, sy: Float, composited: Boolean): Area? {
        // SurfaceView and TextureView yield the decoder image. GLES already applied its fit.
        if (!sx.isFinite() || !sy.isFinite() || sx == 0f || sy == 0f) return null
        fun inset(size: Int, factor: Float): Int {
            val visible = if (composited) minOf(1f, abs(factor)) else 1f / maxOf(1f, abs(factor))
            return ((1f - visible) * size * .5f).roundToInt()
        }
        val x0 = inset(width, sx)
        val y0 = inset(height, sy)
        val w = width - 2 * x0
        val h = height - 2 * y0
        if (minOf(w, h) < 200) return null
        return Area(x0, y0, w, h)
    }

    fun measure(width: Int, height: Int, scaleX: Float, scaleY: Float, composited: Boolean,
                pixel: (Int, Int) -> Int): BorderFit? {
        val a = visible(width, height, scaleX, scaleY, composited) ?: return null
        return detect(a, scaleX < 0 && !composited) { x, y -> pixel(a.x + x, a.y + y) }
    }

    fun detect(a: Area, mirror: Boolean, pixel: (Int, Int) -> Int): BorderFit? {
        val w = a.w
        val h = a.h
        fun scan(vertical: Boolean, far: Boolean): Band {
            val span = if (vertical) h else w
            val edge = if (vertical) w else h
            val skip = span / 10
            var depth = 0
            var contrast = 0
            for (d in 0 until a.rows) {
                val normal = if (far) edge - 1 - d else d
                var lit = 0
                var bright = 0
                var run = 0
                var adjacent = false
                for (i in 0 until SAMPLES) {
                    val t = skip + i * (span - 2 * skip - 1) / (SAMPLES - 1)
                    val color = if (vertical) pixel(normal, t) else pixel(t, normal)
                    val red = color ushr 16 and 255
                    val green = color ushr 8 and 255
                    val blue = color and 255
                    val peak = maxOf(red, green, blue)
                    val chroma = peak - minOf(red, green, blue)
                    // With 4:2:0 video the last black pixel can share chroma with the map.
                    // Ignore a tint only if both its weighted brightness and peak are low.
                    if (peak <= 29 && red * 3 + green * 6 + blue <= 155) {
                        run = 0
                        continue
                    }
                    if (peak > 21 || chroma > 11) {
                        lit++
                        if (++run >= 2) adjacent = true
                    } else run = 0
                    if (peak >= 24 || chroma > 16) bright++
                }
                if (d == depth && lit <= 2 && !adjacent) {
                    depth++
                    if (depth > a.limit) break
                } else {
                    if (depth == 0) return Band(0, false)
                    // Do not count a dark panel, a single edge highlight or isolated text as a map.
                    if (bright >= SAMPLES / 10) contrast++
                    if (contrast >= 2) return Band(depth, true)
                    if (d >= depth + 3) break
                }
            }
            return Band(depth, false)
        }

        val l = scan(true, false)
        val r = scan(true, true)
        val t = scan(false, false)
        val b = scan(false, true)
        val bands = listOf(l, r, t, b)
        val known = bands.filter { it.transition }
        if (known.size < 2) return null
        // Two black letterbox bars alone are not a frame. If the renderer has already
        // clipped one pair, keep it at zero and measure only the remaining visible pair.
        val flushX = a.x > 0 && l.depth == 0 && r.depth == 0 && t.transition && b.transition
        val flushY = a.y > 0 && t.depth == 0 && b.depth == 0 && l.transition && r.transition
        if (bands.any { it.depth == 0 } && !flushX && !flushY) return null

        val narrow = known.minOf { it.depth }
        if (known.size == 2 && known.maxOf { it.depth } > narrow * 2 + 1) return null
        fun safe(side: Band, opposite: Band): Int {
            // Android Auto can put a solid black taskbar on one or two sides. A dark
            // extension can support a measured thickness, but never enlarge it.
            if (side.transition) return side.depth
            val reference = if (opposite.transition) opposite.depth else narrow
            return minOf(side.depth, reference)
        }
        val left = safe(l, r)
        val right = safe(r, l)
        val top = safe(t, b)
        val bottom = safe(b, t)
        if (abs(left - right) > maxOf(2, minOf(left, right) / 2) ||
            abs(top - bottom) > maxOf(2, minOf(top, bottom) / 2)) return null
        return if (mirror) BorderFit(w, h, right, top, left, bottom)
            else BorderFit(w, h, left, top, right, bottom)
    }
}
