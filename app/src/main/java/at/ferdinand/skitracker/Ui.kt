package at.ferdinand.skitracker

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

const val MATCH = -1
const val WRAP = -2

object C {
    val BG = 0xFF0A101C.toInt()
    val NAV = 0xFF0E1626.toInt()
    val CARD = 0xFF131C2E.toInt()
    val CARD_T = 0xE6131C2E.toInt()
    val LINE = 0xFF22304A.toInt()
    val TEXT = 0xFFEAF0F8.toInt()
    val SUB = 0xFF8A9BB5.toInt()
    val ACCENT = 0xFF3DA5FF.toInt()
    val ACCENT_DARK = 0xFF1E5FA8.toInt()
    val RED = 0xFFFF4D5E.toInt()
    val GREEN = 0xFF2EE59D.toInt()
    val LIME = 0xFF9BE15D.toInt()
    val YELLOW = 0xFFFFC94D.toInt()
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density + 0.5f).toInt()

fun Context.round(color: Int, radiusDp: Number, strokeColor: Int = 0) = GradientDrawable().apply {
    setColor(color); cornerRadius = dp(radiusDp).toFloat()
    if (strokeColor != 0) setStroke(dp(1), strokeColor)
}

fun Context.text(s: String, sp: Float, color: Int = C.TEXT, bold: Boolean = false) = TextView(this).apply {
    text = s; textSize = sp; setTextColor(color)
    typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.create("sans-serif", Typeface.NORMAL)
}

fun Context.pill(label: String, onClick: (TextView) -> Unit) = text(label, 13f, C.TEXT, true).apply {
    gravity = Gravity.CENTER
    setPadding(dp(12), dp(9), dp(12), dp(9))
    background = round(C.CARD_T, 20, C.LINE)
    setOnClickListener { onClick(this) }
}

fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

fun fmt(v: Double, d: Int = 1): String = if (v.isNaN()) "–" else String.format(Locale.GERMAN, "%,.${d}f", v)
