package me.anasrizz.wisp

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.*

/** Bottom sheet used for every dialog in the app. */
class Sheet(activity: Activity, title: String, message: String = "", cancelable: Boolean = true) {
    private val dialog = Dialog(activity)
    private val box = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.round(Ui.CARD, 96f)
        setPadding(64, 56, 64, 48)
    }
    private val body = TextView(activity).apply { text = message; textSize = 15f; setTextColor(Color.WHITE); setPadding(0, 16, 0, 32) }
    val showing get() = dialog.isShowing
    val owner = activity

    init {
        box.addView(TextView(activity).apply { text = title; textSize = 24f; setTextColor(Ui.ACCENT) })
        box.addView(body)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        // Scrolls as a whole, so buttons stay reachable under long content.
        dialog.setContentView(ScrollView(activity).apply { addView(box) })
        dialog.setCancelable(cancelable)
        dialog.window?.run { setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); setGravity(Gravity.BOTTOM) }
    }

    fun message(text: String) { body.text = text }
    fun add(v: View) = apply { box.addView(v) }
    fun hideMessage() { body.visibility = View.GONE }
    fun addTop(v: View) = apply { box.addView(v, 1) }
    fun onDismiss(run: () -> Unit) = apply { dialog.setOnDismissListener { run() } }
    fun progress() = ProgressBar(owner, null, android.R.attr.progressBarStyleHorizontal).also {
        it.isIndeterminate = true
        box.addView(it)
    }
    fun input(hint: String, value: String = "", multiline: Boolean = false) = EditText(owner).also {
        it.hint = hint
        it.setText(value)
        it.setTextColor(Color.WHITE)
        it.setHintTextColor(Color.GRAY)
        it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            (if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        it.maxLines = 8
        it.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        it.imeOptions = it.imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        box.addView(Ui.field(it))
    }
    fun button(label: String, close: Boolean = true, run: () -> Unit = {}) = apply {
        box.addView(Ui.button(owner, label) { if (close) dismiss(); run() })
    }
    fun show() = apply {
        dialog.show()
        dialog.window?.setLayout(-1, -2)
    }
    fun dismiss() { if (dialog.isShowing && !owner.isDestroyed) dialog.dismiss() }
}
