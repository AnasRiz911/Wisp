package me.anasrizz.wisp

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.LinearInterpolator

/** A squiggly progress line: the finished part waves, the rest is a flat track. A negative fraction means unknown, so the whole line waves. */
class WavyProgressView(context: Context) : View(context) {
    var fraction = -1f
        set(v) { field = v; invalidate() }
    private val d = context.resources.displayMetrics.density
    private val stroke = 5f * d
    private val amp = 5f * d
    private val wavelength = 28f * d
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = stroke; color = Ui.ACCENT }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = stroke; color = Ui.TONAL }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.ACCENT }
    private val path = Path()
    private var phase = 0f
    private var anim: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
            duration = 1400; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (44 * d).toInt())

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val cy = height / 2f; val pad = stroke
        val end = pad + (w - 2 * pad) * (if (fraction < 0f) 1f else fraction.coerceIn(0f, 1f))
        if (fraction in 0f..0.999f) c.drawLine(end, cy, w - pad, cy, track)
        path.rewind()
        var x = pad
        var y = cy
        path.moveTo(x, y)
        while (x <= end) {
            val ramp = ((x - pad) / (24f * d)).coerceIn(0f, 1f)
            y = cy + Math.sin(x / wavelength * 2.0 * Math.PI - phase).toFloat() * amp * ramp
            path.lineTo(x, y)
            x += 2f * d
        }
        c.drawPath(path, wave)
        if (fraction >= 0f) c.drawCircle(minOf(x, end), y, stroke * 0.9f, dot)
    }
}
