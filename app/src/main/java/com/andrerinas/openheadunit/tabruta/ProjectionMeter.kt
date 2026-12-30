package com.andrerinas.openheadunit.tabruta

import android.os.Build
import android.view.Surface
import kotlin.math.roundToInt

/**
 * Count complete picture access units before decoding, and MediaCodec frame callbacks at their
 * presentation timestamps. Use the same time base and window on both sides. A callback may be
 * batched on the main looper, so allow 300 ms for its arrival. Never count vsyncs as pictures.
 */
internal class FrameWindow {
    private val bins = 32
    private val ticks = LongArray(bins) { Long.MIN_VALUE }
    private val input = IntArray(bins)
    private val output = IntArray(bins)
    private var first = Long.MAX_VALUE
    private var hasFeedback = false
    private var endedAt = Long.MAX_VALUE

    data class Result(val received: Int, val rendered: Int?) {
        fun label() = "Entrada $received · Salida ${rendered ?: "—"} fps"
    }

    private fun tick(ns: Long) = Math.floorDiv(ns, 100_000_000L)

    @Synchronized fun record(ns: Long, incoming: Boolean, count: Int = 1) {
        if (endedAt != Long.MAX_VALUE || count <= 0) return
        val t = tick(ns)
        val index = t.toInt() and (bins - 1)
        if (ticks[index] > t) return // very late callback from an older lap
        if (ticks[index] != t) {
            input[index] = 0
            output[index] = 0
            ticks[index] = t
        }
        if (incoming) {
            first = minOf(first, t)
            input[index] += count
        } else {
            hasFeedback = true
            output[index] += count
        }
    }

    @Synchronized fun finish(now: Long) {
        endedAt = minOf(endedAt, tick(now))
    }

    @Synchronized fun sample(now: Long): Result? {
        val end = minOf(endedAt, tick(now) - 3)
        if (first == Long.MAX_VALUE || end <= first + 4) return null
        val start = maxOf(first, end - 20)
        var a = 0
        var b = 0
        for (t in start until end) {
            val i = t.toInt() and (bins - 1)
            if (ticks[i] == t) {
                a += input[i]
                b += output[i]
            }
        }
        val factor = 10.0 / (end - start)
        return Result((a * factor).roundToInt(), if (hasFeedback) (b * factor).roundToInt() else null)
    }
}

internal object ProjectionMeter {
    @Volatile private var window: FrameWindow? = null
    @Volatile private var decoder = ""
    @Volatile private var format = ""

    fun begin() {
        decoder = ""
        format = ""
        window = FrameWindow()
    }

    fun finish() { window?.finish(System.nanoTime()) }

    fun input(timeNs: Long) { window?.record(timeNs, true) }
    fun rendered(timeNs: Long, count: Int = 1) { window?.record(timeNs, false, count) }

    fun configure(surface: Surface, direct: Boolean, width: Int, height: Int, fps: Int, name: String) {
        decoder = name
        format = "$width × $height · $fps fps negociados"
        // Android 10 supports the stream itself, but has no per-surface rate hint.
        if (direct && fps > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Match the projected stream. Leave refresh selection to Android if changing
            // the mode would blank the display, or if the surface has just been retired.
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    surface.setFrameRate(fps.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                        Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
                } else {
                    surface.setFrameRate(fps.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                }
            } catch (_: RuntimeException) { /* optional compositor hint */ }
        }
    }

    fun label() = window?.sample(System.nanoTime())?.label() ?: "Entrada — · Salida — fps"

    fun diagnostics() = if (format.isBlank()) "Aún no se ha recibido vídeo."
        else "Vídeo · $format\nDecodificador · $decoder\n${label()}"
}
