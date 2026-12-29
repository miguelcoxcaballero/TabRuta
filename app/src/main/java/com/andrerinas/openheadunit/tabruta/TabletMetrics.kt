package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.util.DisplayMetrics
import com.andrerinas.openheadunit.utils.DisplayTargets

/** Android 12+ also supplies non-visual configuration contexts when applying a locale. */
object TabletMetrics {
    @Suppress("DEPRECATION")
    fun read(context: Context, out: DisplayMetrics) {
        // Keep the correct panel when connected to DeX. A service or a localized
        // context may have no Display, so use the display manager and resources.
        val display = DisplayTargets.display(context, DisplayTargets.displayIdOf(context))
        if (display != null) {
            display.getRealMetrics(out)
            if (out.widthPixels > 0 && out.heightPixels > 0) return
        }
        out.setTo(context.resources.displayMetrics)
    }
}
