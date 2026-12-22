package me.anasrizz.wisp

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Live download panel: name, percent, bar, amount, speed, time left and time spent. */
class Transfer(private val a: Activity, name: String) {
    val view = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, Ui.dp(a, 8)) }
    private val pct = TextView(a).apply { textSize = 24f; setTypeface(typeface, Typeface.BOLD); setTextColor(Ui.ACCENT) }
    private val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000; isIndeterminate = true
        progressTintList = ColorStateList.valueOf(Ui.ACCENT); progressBackgroundTintList = ColorStateList.valueOf(Ui.TONAL)
        indeterminateTintList = ColorStateList.valueOf(Ui.ACCENT)
    }
    private val amount = text(15f, Color.WHITE)
    private val speed = text(14f, Ui.ACCENT)
    private val left = text(14f, Ui.ACCENT).apply { gravity = Gravity.END }
    private val foot = text(12f, Color.LTGRAY)

    init {
        val top = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(a).apply {
            text = name; textSize = 15f; setTextColor(Color.WHITE); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        top.addView(pct)
        view.addView(top)
        view.addView(bar, LinearLayout.LayoutParams(-1, Ui.dp(a, 12)).apply { setMargins(0, Ui.dp(a, 10), 0, Ui.dp(a, 10)) })
        view.addView(amount)
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6)) }
        row.addView(speed, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        view.addView(row)
        view.addView(foot)
        update(0, -1, 0.0, -1, 0)
    }

    /** One-line summary and bar position (0..1000, or -1 when the size is unknown) for the small floating indicator. */
    var line = "starting…"
        private set
    var permille = -1
        private set

    fun detach() { (view.parent as? android.view.ViewGroup)?.removeView(view) }

    private fun text(size: Float, color: Int) = TextView(a).apply { textSize = size; setTextColor(color) }
    private fun f(v: Long) = Formatter.formatShortFileSize(a, v)

    fun update(done: Long, total: Long, bytesPerSec: Double, etaSec: Long, elapsedSec: Long) {
        if (total > 0) {
            bar.isIndeterminate = false; bar.progress = (done * 1000 / total).toInt().coerceIn(0, 1000)
            pct.text = "${(done * 100 / total).coerceIn(0, 100)}%"; amount.text = "${f(done)} of ${f(total)}"
        } else {
            bar.isIndeterminate = true; pct.text = ""; amount.text = "${f(done)} downloaded"
        }
        speed.text = "⚡ " + (if (bytesPerSec > 1) f(bytesPerSec.toLong()) + "/s" else "starting…")
        left.text = if (etaSec >= 0) "⏱ ${VaultUi.time(etaSec * 1000)} left" else "⏱ ${VaultUi.time(elapsedSec * 1000)} so far"
        foot.text = "Elapsed ${VaultUi.time(elapsedSec * 1000)} · encrypted with AES-256 as it downloads"
        permille = if (total > 0) (done * 1000 / total).toInt().coerceIn(0, 1000) else -1
        line = listOfNotNull(if (total > 0) "${(done * 100 / total).coerceIn(0, 100)}%" else f(done),
            if (bytesPerSec > 1) f(bytesPerSec.toLong()) + "/s" else null, if (etaSec >= 0) VaultUi.time(etaSec * 1000) + " left" else null).joinToString(" · ")
    }
}
