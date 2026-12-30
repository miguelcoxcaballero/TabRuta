package com.andrerinas.openheadunit.tabruta

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.RadioButton
import com.andrerinas.openheadunit.R

/** The setting changes only when the controller confirms the switch, never on touch-down. */
internal class SourceSelector(private val ui: TabletDesign, private val choose: (Boolean) -> Unit) {
    private var selectedSource: Boolean? = null
    private val states = mutableListOf<(Boolean) -> Unit>()
    val view = with(ui) {
        val roomy = paneWidth >= 640 && !largeText
        row().apply {
            gravity = Gravity.CENTER
            val side = dp(if (roomy) innerPad else 14)
            setPadding(side, dp(if (roomy) 22 else 10), side, dp(if (roomy) 4 else 8))
            if (roomy) addView(title("Conexión"), lp(0, WRAP, 1f))
            addView(row().apply {
                background = rounded(item, 32)
                val pad = dp(4)
                setPadding(pad, pad, pad, pad)
                addView(segment(false, "Móvil", R.drawable.ruta_phone), lp(0, WRAP, 1f))
                addView(segment(true, "Esta tablet", R.drawable.ruta_tablet), lp(0, WRAP, 1f))
            }, lp(when {
                roomy -> 328
                paneWidth < 412 || largeText -> FULL
                else -> 372
            }))
        }
    }

    init { select(false) }

    private fun segment(tablet: Boolean, text: String, art: Int) = with(ui) {
        val name = label(text, 15, secondary, 500).apply { gravity = Gravity.CENTER }
        val icon = image(art, 19)
        val showIcon = paneWidth >= 372 && !largeText
        row().apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(6), dp(7), dp(6), dp(7))
            if (showIcon) addView(icon, lp(19, 19).apply { marginEnd = dp(9) })
            addView(name, lp(WRAP))
            contentDescription = text
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = RadioButton::class.java.name
                    info.isCheckable = true
                    info.isChecked = host.isSelected
                }
            }
            makeAction(this) { if (!isSelected) choose(tablet) }
            states += { local ->
                isSelected = local == tablet
                val color = if (isSelected) onSelected else secondary
                name.setTextColor(color)
                icon.setColorFilter(color)
                background = ripple(if (isSelected) selected else Color.TRANSPARENT, 28)
            }
        }
    }

    fun select(local: Boolean) {
        if (selectedSource == local) return
        selectedSource = local
        states.forEach { it(local) }
    }
}
