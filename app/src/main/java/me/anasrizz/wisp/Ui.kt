package me.anasrizz.wisp

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout

/** Material Expressive look. Colours come from the wallpaper on Android 12 and newer. */
object Ui {
    var BG = Color.parseColor("#141318")
    var CARD = Color.parseColor("#211F26")
    var TONAL = Color.parseColor("#36343B")
    var ACCENT = Color.parseColor("#D0BCFF")
    var ON_ACCENT = Color.parseColor("#381E72")

    fun load(context: Context) {
        if (Build.VERSION.SDK_INT < 31) return
        BG = context.getColor(android.R.color.system_neutral1_900)
        CARD = context.getColor(android.R.color.system_neutral1_800)
        TONAL = context.getColor(android.R.color.system_neutral2_700)
        ACCENT = context.getColor(android.R.color.system_accent1_200)
        ON_ACCENT = context.getColor(android.R.color.system_accent1_800)
    }

    fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()

    fun round(color: Int, radius: Float = 72f) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

    fun field(edit: EditText) = edit.apply {
        background = round(TONAL, 56f)
        setPadding(48, 36, 48, 36)
        setTextColor(Color.WHITE)
        setHintTextColor(Color.LTGRAY)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 8, 0, 8) }
    }

    /** Solid accent for the main action, tonal for everything else. */
    fun button(context: Context, label: String, run: () -> Unit) = Button(context).apply {
        val primary = label in listOf("Update now", "Go", "Clear everything now", "Keep watching")
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(if (primary) ON_ACCENT else ACCENT)
        stateListAnimator = null
        setPadding(48, 24, 48, 24)
        background = RippleDrawable(ColorStateList.valueOf(Color.WHITE), round(if (primary) ACCENT else TONAL), null)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 8, 0, 8) }
        setOnClickListener { scaleX = .95f; scaleY = .95f; animate().scaleX(1f).scaleY(1f).setDuration(150); run() }
    }
}
