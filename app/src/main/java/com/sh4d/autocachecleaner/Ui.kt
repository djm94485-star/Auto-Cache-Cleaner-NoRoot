package com.sh4d.autocachecleaner

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

object Palette {
    val bg = Color.parseColor("#0C1A14")
    val surface = Color.parseColor("#1A2E24")
    val glass = Color.parseColor("#17BEE2BE")
    val rim = Color.parseColor("#2BDCF5DC")
    val ink = Color.parseColor("#F1F6EE")
    val mute = Color.parseColor("#A7BBAC")
    val mint = Color.parseColor("#CFE3B4")
    val onMint = Color.parseColor("#17301D")
    val error = Color.parseColor("#FF9D92")
}

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Context.shape(fill: Int, radius: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
    setStroke(dp(1), stroke)
}

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

fun Context.text(value: String, size: Float = 14f, color: Int = Palette.ink, serif: Boolean = false) = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(color)
    if (serif) typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
}

fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f, top: Int = 0) =
    LinearLayout.LayoutParams(w, h, weight).apply { topMargin = top }

fun Context.card(title: String? = null) = column().apply {
    background = shape(Palette.glass, 24, Palette.rim)
    setPadding(dp(18), dp(16), dp(18), dp(16))
    if (title != null) addView(text(title, 18f, serif = true))
}

/** Shrinks a little while pressed. */
fun View.pressable() {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
        }
        false
    }
}

fun Context.button(label: String, primary: Boolean = true, onClick: () -> Unit) = text(label, 15f, if (primary) Palette.onMint else Palette.ink).apply {
    typeface = Typeface.DEFAULT_BOLD
    gravity = Gravity.CENTER
    minHeight = dp(50)
    setPadding(dp(18), 0, dp(18), 0)
    background = RippleDrawable(
        ColorStateList.valueOf(Color.parseColor("#33FFFFFF")),
        shape(if (primary) Palette.mint else Palette.glass, 99, if (primary) Color.TRANSPARENT else Palette.rim), null
    )
    isClickable = true
    isFocusable = true
    setOnClickListener { onClick() }
    pressable()
}

fun Context.toggle(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) = row().apply {
    minimumHeight = dp(58)
    addView(column().apply {
        addView(text(title, 15f))
        if (sub.isNotEmpty()) addView(text(sub, 12f, Palette.mute))
    }, lp(0, weight = 1f))
    addView(Switch(context).apply {
        isChecked = checked
        minHeight = context.dp(48)
        contentDescription = title
        val on = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(on, intArrayOf(Palette.mint, Palette.mute))
        trackTintList = ColorStateList(on, intArrayOf(Palette.mint, Palette.rim))
        setOnCheckedChangeListener { _, v -> onChange(v) }
    })
}
