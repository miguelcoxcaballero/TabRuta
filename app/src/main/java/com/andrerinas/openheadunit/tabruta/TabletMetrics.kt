package com.andrerinas.openheadunit.tabruta

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import com.andrerinas.openheadunit.utils.DisplayTargets

/** Android 12+ also supplies non-visual configuration contexts when applying a locale. */
object TabletMetrics {
    /** Use the activity's actual window, including when Samsung DeX is windowed. */
    fun windowBounds(activity: Activity): Rect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return activity.windowManager.currentWindowMetrics.bounds
        }
        val view = activity.window.decorView
        val fallback = activity.resources.displayMetrics
        val width = view.width.takeIf { it > 0 } ?: fallback.widthPixels
        val height = view.height.takeIf { it > 0 } ?: fallback.heightPixels
        return Rect(0, 0, width, height)
    }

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
