package io.github.mayziran.chooseupdate

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView

object Palette {
    const val BG = 0xFF0B0F14.toInt()
    const val SURFACE = 0xFF141A22.toInt()
    const val SURFACE_2 = 0xFF1B2330.toInt()
    const val SURFACE_3 = 0xFF222C3A.toInt()
    const val BORDER = 0xFF2A3646.toInt()
    const val TEXT = 0xFFE9F0F8.toInt()
    const val MUTED = 0xFF8E9BAC.toInt()
    const val FAINT = 0xFF667385.toInt()
    const val ACCENT = 0xFF66A3FF.toInt()
    const val ACCENT_DARK = 0xFF10233F.toInt()
    const val PLAY = 0xFF4ADE80.toInt()
    const val OFFICIAL = 0xFFFFB86B.toInt()
    const val WARN = 0xFFFF7A7A.toInt()
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun Context.roundedBackground(
    fill: Int,
    radiusDp: Int,
    stroke: Int? = null,
    strokeWidthDp: Int = 1,
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = dp(radiusDp).toFloat()
    setColor(fill)
    if (stroke != null) setStroke(dp(strokeWidthDp), stroke)
}

fun Context.ripple(shape: GradientDrawable, color: Int = 0x33FFFFFF): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(color), shape, null)

fun Context.text(
    value: CharSequence = "",
    sizeSp: Float = 14f,
    color: Int = Palette.TEXT,
    medium: Boolean = false,
): TextView = TextView(this).apply {
    text = value
    textSize = sizeSp
    setTextColor(color)
    includeFontPadding = false
    if (medium) {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}

fun Context.card(radiusDp: Int = 20): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(15), dp(13), dp(15), dp(13))
    background = roundedBackground(Palette.SURFACE, radiusDp, Palette.BORDER)
}

fun Context.sectionLabel(value: String): TextView = text(value, 12f, Palette.MUTED, true).apply {
    letterSpacing = 0.08f
    setPadding(dp(4), dp(14), dp(4), dp(6))
}

fun Context.pill(
    value: String,
    selected: Boolean,
    accent: Int = Palette.ACCENT,
    onClick: (() -> Unit)? = null,
): TextView = text(
    value = value,
    sizeSp = 13f,
    color = if (selected) Palette.BG else Palette.MUTED,
    medium = true,
).apply {
    gravity = Gravity.CENTER
    setPadding(dp(12), dp(7), dp(12), dp(7))
    val shape = roundedBackground(
        fill = if (selected) accent else Palette.SURFACE_2,
        radiusDp = 999,
        stroke = if (selected) null else Palette.BORDER,
    )
    background = ripple(shape)
    isClickable = onClick != null
    isFocusable = onClick != null
    if (onClick != null) setOnClickListener { onClick() }
}

fun Context.ghostButton(value: String, onClick: () -> Unit): TextView =
    text(value, 13f, Palette.TEXT, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = ripple(
            roundedBackground(Palette.SURFACE_2, 999, Palette.BORDER),
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

fun Context.primaryButton(value: String, onClick: () -> Unit): TextView =
    text(value, 14f, Palette.BG, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(9), dp(16), dp(9))
        background = ripple(roundedBackground(Palette.ACCENT, 999))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

fun Context.letterAvatar(label: String, packageName: String, sizeDp: Int = 38): TextView {
    val colors = intArrayOf(
        0xFF2B5F8A.toInt(),
        0xFF3D5A80.toInt(),
        0xFF5B4B8A.toInt(),
        0xFF7A4B62.toInt(),
        0xFF2F6B5A.toInt(),
        0xFF7A5A2F.toInt(),
    )
    val index = ((packageName.hashCode() and Int.MAX_VALUE) % colors.size)
    val first = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    return text(first, sizeDp * 0.4f, Palette.TEXT, true).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(colors[index])
        }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }
}

fun Context.space(heightDp: Int): Space = Space(this).apply {
    layoutParams = LinearLayout.LayoutParams(1, dp(heightDp))
}

fun View.margin(
    left: Int = 0,
    top: Int = 0,
    right: Int = 0,
    bottom: Int = 0,
): View {
    val params = layoutParams as? LinearLayout.LayoutParams
        ?: LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
    params.setMargins(left, top, right, bottom)
    layoutParams = params
    return this
}

fun Context.horizontal(gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        this.gravity = gravity
    }

fun Context.vertical(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
}

fun Context.weighted(view: View, weight: Float): View {
    view.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
    return view
}
