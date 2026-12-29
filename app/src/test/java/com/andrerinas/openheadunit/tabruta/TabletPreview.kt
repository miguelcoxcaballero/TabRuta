package com.andrerinas.openheadunit.tabruta

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import java.io.File

/** Render a real Android view at the physical size of the tablet's screen. */
internal fun TabletHome.preview(name: String, width: Int = 2560, height: Int = 1600) {
    measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
    layout(0, 0, width, height)
    val out = File("build/reports/preview/$name.png")
    requireNotNull(out.parentFile).mkdirs()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    try {
        draw(Canvas(bitmap))
        out.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } finally {
        bitmap.recycle()
    }
}
