package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.andrerinas.openheadunit.R
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt

internal const val FULL = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
internal fun Context.px(n: Int) = (resources.displayMetrics.density * n).roundToInt()

/** The app's own controls use the tablet theme. Android Auto continues to draw its own content. */
internal class TabletDesign(val ctx: Context) {
    val surface = ctx.getColor(R.color.ruta_surface)
    val background = ctx.getColor(R.color.ruta_background)
    val item = ctx.getColor(R.color.ruta_item)
    val textColor = ctx.getColor(R.color.ruta_text)
    val secondary = ctx.getColor(R.color.ruta_secondary)
    val outline = ctx.getColor(R.color.ruta_outline)
    val blue = ctx.getColor(R.color.ruta_blue)
    val selected = ctx.getColor(R.color.ruta_selected)
    val onSelected = ctx.getColor(R.color.ruta_on_selected)
    val error = ctx.getColor(R.color.ruta_error)
    private val sans = ctx.resources.getFont(R.font.google_sans)
    private val medium = Typeface.create(sans, 500, false)
    val width = ctx.resources.configuration.screenWidthDp
    val height = ctx.resources.configuration.screenHeightDp
    val largeText = ctx.resources.configuration.fontScale > 1.35f
    val compact = width < 600 || width < 760 && largeText
    val drawer = width >= 920 && !largeText
    val sideWidth = when { compact -> 0; drawer -> if (width >= 1150) 264 else 244; else -> if (largeText) 124 else 100 }
    val paneWidth = width - sideWidth - if (compact) 0 else 16
    val innerPad = if (paneWidth >= 700) 40 else 22

    fun dp(value: Int) = ctx.px(value)
    fun lp(w: Int = FULL, h: Int = WRAP, weight: Float = 0f) = LinearLayout.LayoutParams(
        if (w > 0) dp(w) else w, if (h > 0) dp(h) else h, weight
    )
    fun vertical() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun row() = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
    fun spacer(height: Int = 0, weight: Float = 0f) = Space(ctx).apply {
        layoutParams = lp(1, height, weight)
    }
    fun divider() = View(ctx).apply {
        setBackgroundColor(outline)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    fun image(res: Int, size: Int, tint: Int? = secondary) = ImageView(ctx).apply {
        setImageResource(res)
        layoutParams = lp(size, size)
        if (tint != null) setColorFilter(tint)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    fun label(copy: String, size: Int, color: Int = textColor, weight: Int = 400, title: Boolean = false) =
        TextView(ctx).apply {
            text = copy
            textSize = size.toFloat()
            setTextColor(color)
            typeface = when {
                weight >= 500 -> medium
                title -> sans
                else -> Typeface.create("sans-serif", Typeface.NORMAL)
            }
            includeFontPadding = false
            setLineSpacing(0f, 1.12f)
        }

    fun rounded(fill: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
    }
    fun ripple(fill: Int = Color.TRANSPARENT, radius: Int = 24) = RippleDrawable(
        ColorStateList.valueOf((blue and 0xffffff) or 0x21000000),
        rounded(fill, radius), rounded(Color.WHITE, radius)
    )
    fun makeAction(view: View, radius: Int = 24, action: () -> Unit) {
        view.background = ripple(radius = radius)
        view.isFocusable = true
        view.setOnClickListener { action() }
    }

    /** A single accessible row. A missing subtitle never reserves a blank line. */
    inner class Action(icon: Int, title: String, detail: String, click: () -> Unit) {
        private val leading = image(icon, 24, blue)
        private val name = label(title, 17, weight = 500)
        private val caption = label(detail, 14, secondary).apply {
            visibility = if (detail.isBlank()) View.GONE else View.VISIBLE
        }
        private val arrow = image(R.drawable.ruta_chevron_right, 22)
        val view = row().apply {
            val inset = dp(if (compact) 16 else 20)
            setPadding(inset, dp(13), inset, dp(13))
            minimumHeight = dp(62)
            addView(leading)
            addView(vertical().apply {
                addView(name, lp())
                addView(caption, lp().apply { topMargin = dp(3) })
            }, lp(0, WRAP, 1f).apply {
                marginStart = dp(if (compact) 14 else 18)
                marginEnd = dp(8)
            })
            addView(arrow)
            makeAction(this, 8, click)
            ViewCompat.setScreenReaderFocusable(this, true)
        }
        fun detail(text: String) {
            caption.text = text
            caption.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        fun set(icon: Int, title: String, detail: String, tint: Int = blue, forward: Boolean = true) {
            leading.setImageResource(icon)
            leading.setColorFilter(tint)
            name.text = title
            this.detail(detail)
            arrow.visibility = if (forward) View.VISIBLE else View.GONE
        }
    }

    /** Keep related preferences together, with one shape and one background per section. */
    fun group(vararg rows: View, inset: Int = 20, fill: Int = item) = vertical().apply {
        background = rounded(fill, 20)
        clipToOutline = true
        rows.forEachIndexed { index, child ->
            if (index > 0) addView(divider(), lp(FULL, 1).apply {
                marginStart = dp(inset)
                marginEnd = dp(if (compact) 16 else 20)
            })
            addView(child, lp())
        }
    }

    fun title(text: String) = label(text, if (compact) 26 else 30, title = true).apply {
        ViewCompat.setAccessibilityHeading(this, true)
    }

    fun textButton(text: String, action: () -> Unit) = label(text, 15, blue, 500).apply {
        minimumHeight = dp(48)
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(8), dp(14), dp(8))
        makeAction(this, 24, action)
    }

    fun button(copy: String, icon: Int, click: () -> Unit) = MaterialButton(ctx,
        null, com.google.android.material.R.attr.materialButtonStyle).apply {
        isAllCaps = false
        text = copy
        textSize = 15f
        typeface = medium
        cornerRadius = dp(28)
        setIconResource(icon)
        iconSize = dp(20)
        iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
        iconPadding = dp(9)
        setTextColor(ctx.getColor(R.color.ruta_on_tonal))
        iconTint = ColorStateList.valueOf(ctx.getColor(R.color.ruta_on_tonal))
        backgroundTintList = ColorStateList.valueOf(ctx.getColor(R.color.ruta_tonal))
        minimumHeight = dp(54)
        elevation = 0f
        stateListAnimator = null
        setOnClickListener { click() }
    }

    fun scroll(content: LinearLayout) = ScrollView(ctx).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        addView(content, ViewGroup.LayoutParams(FULL, WRAP))
    }

    fun page(heading: String) = vertical().apply {
        setPadding(dp(innerPad), dp(if (compact) 16 else 30), dp(innerPad), dp(28))
        addView(title(heading), lp().apply { bottomMargin = dp(6) })
    }

    fun section(title: String) = label(title, 15, blue, weight = 500).apply {
        ViewCompat.setAccessibilityHeading(this, true)
        setPadding(dp(4), dp(20), dp(4), dp(9))
    }
    fun note(copy: String) = label(copy, 15, secondary).apply {
        setLineSpacing(dp(2).toFloat(), 1.08f)
        setPadding(0, dp(4), 0, dp(12))
    }
}
