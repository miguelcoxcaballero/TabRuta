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

    /** A taskbar can change on one side. Compare only the perimeter shared by all four. */
    fun common(): BorderFit {
        val n = minOf(left, top, right, bottom)
        return BorderFit(width, height, n, n, n, n)
    }

    /** Only remove pixels confirmed black on both reads. */
    fun confirmedBy(next: BorderFit): BorderFit? {
        if (width != next.width || height != next.height ||
            abs(left - next.left) > 1 || abs(right - next.right) > 1 ||
            abs(top - next.top) > 1 || abs(bottom - next.bottom) > 1) return null
        return BorderFit(width, height, minOf(left, next.left), minOf(top, next.top),
            minOf(right, next.right), minOf(bottom, next.bottom))
    }

    /** Guard the interpolation footprint. Never enlarge an estimate on a thin or flush side. */
    fun withSafetyMargin(): BorderFit {
        val allowance = ((minOf(width, height) + 359) / 480).coerceIn(1, 3)
        fun protect(depth: Int) = (depth - minOf(allowance, (depth + 2) / 3)).coerceAtLeast(0)
        return copy(left = protect(left), top = protect(top), right = protect(right), bottom = protect(bottom))
    }

    /** Use one physical inset even when the decoder and tablet have different pixel shapes. */
    fun onScreen(w: Int, h: Int): BorderFit {
        require(w > 0 && h > 0)
        val x = minOf(left, right).toLong() * w / width
        val y = minOf(top, bottom).toLong() * h / height
        val inset = minOf(x, y).toInt()
        return BorderFit(w, h, inset, inset, inset, inset)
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
    // Primitive coordinates keep the full-resolution perimeter check allocation-free.
    fun interface Pixel { operator fun invoke(x: Int, y: Int): Int }
    private const val SAMPLES = 160
    private const val SECTORS = 8
    private const val PER_SECTOR = SAMPLES / SECTORS

    // First find a clear black-to-content transition, then walk back towards the outside.
    // Low contrast details can precede the strong edge by several pixels. Compare short
    // stretches to their own outer black level, so a shadow counts but a codec speckle doesn't.
    private fun firstDetail(levels: IntArray, depth: Int): Int {
        // A single tinted row before a strong edge is normal YUV 4:2:0 bleed.
        for (d in 1 until (depth - 1)) {
            var changed = 0
            for (sector in 0 until SECTORS) {
                val base = levels[sector]
                val delta = levels[d * SECTORS + sector] - base
                val next = levels[(d + 1) * SECTORS + sector] - base
                if (delta >= 5 * PER_SECTOR && next >= 5 * PER_SECTOR ||
                    delta >= 10 * PER_SECTOR) changed++
            }
            if (changed >= 2) return d
        }
        return depth
    }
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

    fun detect(a: Area, mirror: Boolean, adaptive: Boolean = false,
               diagnostic: ((String) -> Unit)? = null, pixel: Pixel): BorderFit? {
        val w = a.w
        val h = a.h
        val outerLevels = IntArray(4)
        fun scan(vertical: Boolean, far: Boolean): Band {
            val span = if (vertical) h else w
            val edge = if (vertical) w else h
            val skip = span / 10
            val levels = IntArray(a.rows * SECTORS)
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
                    val light = red * 3 + green * 6 + blue
                    levels[d * SECTORS + i / PER_SECTOR] += minOf(32, (light + 5) / 10)
                    val peak = maxOf(red, green, blue)
                    val chroma = peak - minOf(red, green, blue)
                    // With 4:2:0 video the last black pixel can share chroma with the map.
                    // Ignore a tint only if both its weighted brightness and peak are low.
                    if (peak <= 29 && light <= 155) {
                        run = 0
                        continue
                    }
                    if (peak > 21 || chroma > 11) {
                        lit++
                        if (++run >= 2) adjacent = true
                    } else run = 0
                    if (peak >= 24 || chroma > 16) bright++
                }
                if (d == 0) {
                    val side = (if (vertical) 0 else 2) + if (far) 1 else 0
                    var sum = 0
                    for (sector in 0 until SECTORS) sum += levels[sector]
                    outerLevels[side] = sum / SAMPLES
                }
                // A dark/night map or a limited-range decoder may never cross an absolute
                // brightness threshold. Require a persistent step across two entire sectors.
                if (adaptive && d >= 2 && depth > 0) {
                    var steps = 0
                    for (sector in 0 until SECTORS) {
                        val base = levels[sector]
                        val first = levels[(d - 1) * SECTORS + sector] - base
                        val second = levels[d * SECTORS + sector] - base
                        if (first >= 8 * PER_SECTOR && second >= 8 * PER_SECTOR) steps++
                    }
                    if (steps >= 2) {
                        val edgeDepth = minOf(depth, d - 1)
                        return Band(firstDetail(levels, edgeDepth), true)
                    }
                }
                if (d == depth && lit <= 2 && !adjacent) {
                    depth++
                    if (depth > a.limit) break
                } else {
                    if (depth == 0) return Band(0, false)
                    // Do not count a dark panel, a single edge highlight or isolated text as a map.
                    if (bright >= SAMPLES / 10) contrast++
                    if (contrast >= 2) return Band(firstDetail(levels, depth), true)
                    if (d >= depth + 3) break
                }
            }
            return Band(depth, false)
        }

        // A small control or a rounded card can fall between two sample points.
        // Inspect every pixel that would be removed, including the corners. A run
        // of adjacent pixels can veto the crop but can never increase it.
        fun protectContent(vertical: Boolean, far: Boolean, proposed: Int): Int {
            val span = if (vertical) h else w
            val edge = if (vertical) w else h
            val darkThreshold = maxOf(12, outerLevels.min() + 9)
            for (d in 0 until proposed) {
                val normal = if (far) edge - 1 - d else d
                var run = 0
                var darkRun = 0
                for (t in 0 until span) {
                    val color = if (vertical) pixel(normal, t) else pixel(t, normal)
                    val red = color ushr 16 and 255
                    val green = color ushr 8 and 255
                    val blue = color and 255
                    val light = red * 3 + green * 6 + blue
                    val peak = maxOf(red, green, blue)
                    // The final tinted row next to the edge is already protected by
                    // the safety allowance. Preserve earlier night-mode outlines too.
                    if (d + 1 < proposed && light >= darkThreshold * 10 &&
                        peak - minOf(red, green, blue) <= 12) {
                        if (++darkRun >= 4) return d
                    } else darkRun = 0
                    if (light >= 225 || peak >= 36) {
                        if (++run >= 3) return d
                    } else run = 0
                }
            }
            return proposed
        }

        val l = scan(true, false)
        val r = scan(true, true)
        val t = scan(false, false)
        val b = scan(false, true)
        val bands = listOf(l, r, t, b)
        diagnostic?.invoke("${w} × ${h} · izq/der/arriba/abajo " +
            bands.joinToString("/") { if (it.transition) it.depth.toString() else "${it.depth}?" } + " px")
        val known = bands.filter { it.transition }
        if (known.size < 2) return null
        // An unmeasured side must share the black level of the actual frame. This
        // disambiguates two black bars against a dim, edge-to-edge map, even at RGB 16.
        val black = outerLevels.min()
        if (bands.indices.any { bands[it].depth > 0 && !bands[it].transition && outerLevels[it] > black + 5 }) return null
        // Two black letterbox bars alone are not a frame. If the renderer has already
        // clipped one pair, keep it at zero and measure only the remaining visible pair.
        val flushX = a.x > 0 && l.depth == 0 && r.depth == 0 && t.transition && b.transition
        val flushY = a.y > 0 && t.depth == 0 && b.depth == 0 && l.transition && r.transition
        if (bands.any { it.depth == 0 } && !flushX && !flushY) return null

        val narrow = known.minOf { it.depth }
        if (!adaptive && known.size == 2 && known.maxOf { it.depth } > narrow * 2 + 1) return null
        fun safe(side: Band, opposite: Band): Int {
            // Android Auto can put a solid black taskbar on one or two sides. A dark
            // extension can support a measured thickness, but never enlarge it.
            if (side.transition) return side.depth
            val reference = if (opposite.transition) opposite.depth else narrow
            return minOf(side.depth, reference)
        }
        val horizontal = safe(l, r) to safe(r, l)
        val vertical = safe(t, b) to safe(b, t)
        fun unequal(pair: Pair<Int, Int>): Boolean =
            abs(pair.first - pair.second) > maxOf(2, minOf(pair.first, pair.second) / 2)
        // In the later pass, extra black space on a taskbar no longer vetoes a *smaller*
        // verified frame. Its depth can only reduce the common trim. Require another read.
        if (!adaptive && (unequal(horizontal) || unequal(vertical))) return null
        val left = protectContent(true, false, horizontal.first)
        val right = protectContent(true, true, horizontal.second)
        val top = protectContent(false, false, vertical.first)
        val bottom = protectContent(false, true, vertical.second)
        return if (mirror) BorderFit(w, h, right, top, left, bottom)
            else BorderFit(w, h, left, top, right, bottom)
    }
}
