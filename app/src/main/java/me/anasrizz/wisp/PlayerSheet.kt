package me.anasrizz.wisp

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** The app's one media player, in Material 3 Expressive. Everything that plays shows up here. */
class PlayerSheet(context: Context) : LinearLayout(context) {
    val surface = SurfaceView(context)
    private val titleView = TextView(context).apply { textSize = 15f; setTextColor(Color.WHITE); maxLines = 2; setPadding(8, 8, 8, 0) }
    private val bar = WavyBar(context)
    private val position = TextView(context).apply { textSize = 12f; setTextColor(Color.LTGRAY) }
    private val length = TextView(context).apply { textSize = 12f; setTextColor(Color.LTGRAY); gravity = Gravity.END }
    private val playButton: Button
    private val speedButton: Button
    private val muteButton: Button
    private val loopButton: Button
    private val fullButton: Button
    var media: Media? = null
        private set
    var fullscreen = false
        private set
    var onFullscreen: (Boolean) -> Unit = {}
    var onClose: () -> Unit = {}
    private val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    private val frame = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
    private val dp = resources.displayMetrics.density

    private fun chip(text: String, run: () -> Unit) = Button(context).apply {
        this.text = text; isAllCaps = false; textSize = 13f; setTextColor(Ui.ACCENT); stateListAnimator = null
        minWidth = 0; minimumWidth = 0; setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
        background = RippleDrawable(ColorStateList.valueOf(Color.WHITE), Ui.round(Ui.TONAL, 80f), null)
        layoutParams = LayoutParams(0, (40 * dp).toInt(), 1f).apply { setMargins(4, 4, 4, 4) }
        setOnClickListener { run(); refresh() }
    }

    private fun round(text: String, weight: Float, filled: Boolean, run: () -> Unit) = Button(context).apply {
        this.text = text; isAllCaps = false; textSize = 16f; stateListAnimator = null
        setTextColor(if (filled) Ui.ON_ACCENT else Ui.ACCENT)
        background = RippleDrawable(ColorStateList.valueOf(Color.WHITE), Ui.round(if (filled) Ui.ACCENT else Ui.TONAL, 120f), null)
        layoutParams = LayoutParams(0, (56 * dp).toInt(), weight).apply { setMargins(6, 6, 6, 6) }
        setOnClickListener { scaleX = .94f; scaleY = .94f; animate().scaleX(1f).scaleY(1f).setDuration(150); run(); refresh() }
    }

    init {
        orientation = VERTICAL
        background = Ui.round(Ui.CARD, 96f)
        setPadding(24, 24, 24, 16)
        visibility = GONE
        elevation = 24f
        frame.addView(surface, FrameLayout.LayoutParams(-1, -1))
        addView(frame, LayoutParams(-1, 0))
        addView(titleView, LayoutParams(-1, -2))
        addView(bar, LayoutParams(-1, -2))
        addView(LinearLayout(context).apply {
            setPadding(24, 0, 24, 0)
            addView(position, LayoutParams(0, -2, 1f)); addView(length, LayoutParams(0, -2, 1f))
        })
        val back = round("−10 s", 1f, false) { media?.let { it.seekTo((it.position - 10_000).coerceAtLeast(0)) } }
        playButton = round("Pause", 1.6f, true) { media?.let { if (it.playing) it.pause() else it.play() } }
        val forward = round("+10 s", 1f, false) { media?.let { it.seekTo(it.position + 10_000) } }
        addView(LinearLayout(context).apply { addView(back); addView(playButton); addView(forward) })
        speedButton = chip("1×") { media?.let { m -> m.speed = speeds[(speeds.indexOfFirst { kotlin.math.abs(it - m.speed) < 0.01f } + 1) % speeds.size] } }
        muteButton = chip("Mute") { media?.let { it.muted = !it.muted } }
        loopButton = chip("Loop") { media?.let { if (it.canLoop) it.loop = !it.loop } }
        fullButton = chip("Full") { setFullscreen(!fullscreen) }
        val close = chip("Close") { onClose() }
        addView(LinearLayout(context).apply { listOf(speedButton, muteButton, loopButton, fullButton, close).forEach { addView(it) } })
        bar.onSeek = { fraction -> media?.let { m -> if (m.duration > 0) m.seekTo((m.duration * fraction).toLong()) } }
    }

    private val tick = object : Runnable { override fun run() { refresh(); postDelayed(this, 250) } }

    fun show(m: Media) {
        media = m
        titleView.text = m.title
        val video = m is ExoMedia && m.isVideo
        frame.visibility = if (video) VISIBLE else GONE
        surface.visibility = if (video) VISIBLE else GONE
        loopButton.visibility = if (m.canLoop) VISIBLE else GONE
        visibility = VISIBLE
        removeCallbacks(tick); post(tick)
    }

    fun hide() {
        media = null
        visibility = GONE
        removeCallbacks(tick)
        if (fullscreen) setFullscreen(false)
    }

    /** A video is 16:9 until its real shape is known. */
    fun videoSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val maxHeight = (resources.displayMetrics.heightPixels * if (fullscreen) 0.8 else 0.4).toInt()
        val w = if (this.width > 0) this.width - 48 else resources.displayMetrics.widthPixels - 96
        (frame.layoutParams as LayoutParams).height = minOf(maxHeight, w * height / width)
        frame.requestLayout()
    }

    fun setFullscreen(on: Boolean) {
        fullscreen = on
        fullButton.text = if (on) "Exit full" else "Full"
        onFullscreen(on)
        media?.let { m -> if (m is ExoMedia) m.player.videoSize.let { videoSize(it.width, it.height) } }
    }

    private fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    fun refresh() {
        val m = media ?: return
        val duration = m.duration
        position.text = clock(m.position)
        length.text = if (duration > 0) clock(duration) else "live"
        bar.progress = if (duration > 0) m.position.toFloat() / duration else 0f
        bar.rippling = m.playing
        playButton.text = if (m.playing) "Pause" else if (duration > 0 && m.position >= duration - 500) "Replay" else "Play"
        speedButton.text = "%s×".format(("%.2f".format(m.speed)).trimEnd('0').trimEnd('.'))
        muteButton.text = if (m.muted) "Unmute" else "Mute"
        loopButton.text = if (m.loop) "Loop on" else "Loop"
        titleView.text = m.title
    }
}
