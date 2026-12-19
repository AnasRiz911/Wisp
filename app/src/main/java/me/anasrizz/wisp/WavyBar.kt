package me.anasrizz.wisp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.sin

/** The squiggly progress line of Material 3 Expressive: it ripples while playing and flattens when paused. */
class WavyBar(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 5 * dp }
    private val rest = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 5 * dp }
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var phase = 0f
    private var amplitude = 0f
    private var dragging = false
    private var shown = 0f

    var progress = 0f
        set(value) { if (!dragging) { field = value.coerceIn(0f, 1f); invalidate() } }
    var rippling = false
        set(value) { field = value; invalidate() }
    var onSeek: ((Float) -> Unit)? = null

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (44 * dp).toInt())

    override fun onDraw(canvas: Canvas) {
        wave.color = Ui.ACCENT; rest.color = Ui.TONAL; thumb.color = Ui.ACCENT
        val pad = 14 * dp
        val width = width - 2 * pad
        val cy = height / 2f
        val x = pad + (if (dragging) shown else progress) * width
        val gap = 8 * dp
        val target = if (rippling || dragging) 4 * dp else 0f
        amplitude += (target - amplitude) * 0.15f
        phase += if (rippling) 0.14f else 0.03f
        path.reset()
        var px = pad
        path.moveTo(px, cy + amplitude * sin(-phase))
        while (px < x - gap) { px += 3 * dp; path.lineTo(px, cy + amplitude * sin(((px - pad) / (26 * dp)) * 2 * PI.toFloat() - phase)) }
        canvas.drawPath(path, wave)
        if (x + gap < pad + width) canvas.drawLine(x + gap, cy, pad + width, cy, rest)
        canvas.drawRoundRect(RectF(x - 3 * dp, cy - 14 * dp, x + 3 * dp, cy + 14 * dp), 3 * dp, 3 * dp, thumb)
        // Keep animating only while something is moving.
        if (rippling || dragging || amplitude > 0.3f) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pad = 14 * dp
        val fraction = ((event.x - pad) / (width - 2 * pad)).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragging = true; shown = fraction; parent.requestDisallowInterceptTouchEvent(true); invalidate() }
            MotionEvent.ACTION_MOVE -> { shown = fraction; invalidate() }
            MotionEvent.ACTION_UP -> { dragging = false; progress = fraction; onSeek?.invoke(fraction) }
            MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}
