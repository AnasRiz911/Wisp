package me.anasrizz.wisp

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import org.json.JSONObject

/**
 * Wisp's own media player. Direct video and audio files and streams play here in ExoPlayer with an
 * in-memory read-ahead buffer (nothing is cached on disk). Media that a page builds in memory stays in the page and is controlled from here.
 * Nothing plays in the background: [close] is called whenever the app is left.
 */
class WispPlayer(private val act: MainActivity) {
    var open by mutableStateOf(false)
    var mirror by mutableStateOf(false)
    var audio by mutableStateOf(false)
    var title by mutableStateOf("")
    var pos by mutableLongStateOf(0L)
    var dur by mutableLongStateOf(0L)
    var buffered by mutableLongStateOf(0L)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var rate by mutableFloatStateOf(1f)
    var muted by mutableStateOf(false)
    var loop by mutableStateOf(false)
    var fit by mutableIntStateOf(0)          // 0 fit, 1 zoom, 2 fill
    var captions by mutableStateOf(false)
    var maxHeight by mutableIntStateOf(0)    // 0 = automatic
    var error by mutableStateOf<String?>(null)
    var player by mutableStateOf<ExoPlayer?>(null)
    var send: ((JSONObject) -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            player?.let {
                pos = it.currentPosition
                dur = if (it.duration == C.TIME_UNSET) 0L else it.duration
                buffered = it.bufferedPosition
                playing = it.isPlaying
                buffering = it.playbackState == Player.STATE_BUFFERING
            }
            if (open) handler.postDelayed(this, 250)
        }
    }

    private fun cmd(c: String, build: JSONObject.() -> Unit = {}) { send?.invoke(JSONObject().put("c", c).apply(build)) }

    var onFail: (() -> Unit)? = null
    var onSave: (() -> Unit)? = null
    var canSave by mutableStateOf(false)
    var saveUrl = ""; var savePage = ""
    private var sniffed = false

    fun openDirect(src: String, page: String, name: String, isAudio: Boolean, startSec: Double, speed: Float, hint: String = "", fromPage: Boolean = false) {
        sniffed = fromPage
        canSave = hint != "hls" && hint != "dash" && !src.contains(".m3u8", true) && !src.contains(".mpd", true)
        saveUrl = src; savePage = page
        release()
        error = null; mirror = false; audio = isAudio; title = name.ifBlank { src.substringAfterLast('/').substringBefore('?') }
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(15000).setReadTimeoutMs(20000)
            .setDefaultRequestProperties(mapOf("Referer" to page, "Origin" to android.net.Uri.parse(page).let { u -> "${u.scheme}://${u.authority}" }))
        // No disk cache at all: the read-ahead buffer lives in memory only and disappears with the player.
        val data = DefaultDataSource.Factory(act, http)
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 120_000, 1_500, 4_000)
            .setTargetBufferBytes(64 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build()
        val p = ExoPlayer.Builder(act).setMediaSourceFactory(DefaultMediaSourceFactory(data)).setLoadControl(load)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(if (isAudio) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { if (sniffed) { sniffed = false; onFail?.invoke() } else error = "This media can't be played (${e.errorCodeName})" }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED && !loop) playing = false }
            override fun onVideoSizeChanged(v: VideoSize) { if (v.width > 0 && v.height > 0 && audio) audio = false }
        })
        val item = MediaItem.Builder().setUri(src).apply {
            when (hint) { "hls" -> setMimeType(MimeTypes.APPLICATION_M3U8); "dash" -> setMimeType(MimeTypes.APPLICATION_MPD) }
        }.build()
        p.setMediaItem(item, (startSec * 1000).toLong().coerceAtLeast(0))
        rate = speed.coerceIn(0.25f, 3f); p.setPlaybackSpeed(rate)
        p.prepare(); p.playWhenReady = true
        player = p; open = true; muted = false; loop = false
        handler.removeCallbacks(tick); handler.post(tick)
    }

    fun openVault(e: Vault.Entry) {
        release()
        error = null; mirror = false; canSave = false
        audio = e.mime.startsWith("audio"); title = e.title
        val p = ExoPlayer.Builder(act).setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(Vault.Source.factory))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(if (audio) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(er: PlaybackException) { error = "This saved file can't be played (${er.errorCodeName}). Unlock the vault again." }
            override fun onVideoSizeChanged(v: VideoSize) { if (v.width > 0 && v.height > 0 && audio) audio = false }
        })
        p.setMediaItem(MediaItem.Builder().setUri(Vault.uri(e)).setMimeType(e.mime.ifBlank { MimeTypes.VIDEO_MP4 }).build())
        rate = 1f; p.prepare(); p.playWhenReady = true
        player = p; open = true; muted = false; loop = false
        handler.removeCallbacks(tick); handler.post(tick)
    }

    fun openMirror(isAudio: Boolean, name: String) {
        release()
        mirror = true; audio = isAudio; title = name; error = null; open = true; pos = 0; dur = 0
    }

    fun onState(m: JSONObject) {
        if (!mirror || !open) return
        pos = (m.optDouble("pos", 0.0) * 1000).toLong(); dur = (m.optDouble("dur", 0.0) * 1000).toLong()
        playing = !m.optBoolean("paused", true); buffering = m.optBoolean("wait", false)
        rate = m.optDouble("rate", 1.0).toFloat(); muted = m.optBoolean("muted"); loop = m.optBoolean("loop")
        if (m.optBoolean("ended") && !loop) close()
    }

    fun toggle() {
        if (mirror) { cmd(if (playing) "pause" else "play"); return }
        player?.let { if (it.playbackState == Player.STATE_ENDED) it.seekTo(0); it.playWhenReady = !it.isPlaying }
    }
    fun seekTo(ms: Long) { pos = ms; if (mirror) cmd("seek") { put("t", ms / 1000.0) } else player?.seekTo(ms.coerceIn(0, if (dur > 0) dur else Long.MAX_VALUE)) }
    fun seekBy(ms: Long) = seekTo((pos + ms).coerceAtLeast(0))
    fun speed(r: Float) { rate = r; if (mirror) cmd("rate") { put("r", r.toDouble()) } else player?.setPlaybackSpeed(r) }
    fun mute(on: Boolean) { muted = on; if (mirror) cmd("mute") { put("m", on) } else player?.volume = if (on) 0f else 1f }
    fun loopTo(on: Boolean) { loop = on; if (mirror) cmd("loop") { put("l", on) } else player?.repeatMode = if (on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    fun fitTo(i: Int) { fit = i; if (mirror) cmd("fit") { put("f", arrayOf("contain", "cover", "fill")[i]) } }
    fun showCaptions(on: Boolean) {
        captions = on
        player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on).build() }
    }
    fun setQuality(h: Int) {
        maxHeight = h
        player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, if (h == 0) Int.MAX_VALUE else h).build() }
    }

    private fun release() {
        handler.removeCallbacks(tick)
        player?.run { stop(); release() }
        player = null; playing = false; buffering = false
    }

    /** Stops everything and frees the memory buffer. */
    fun close() {
        if (mirror) { cmd("pause"); cmd("detach") }
        else if (open) send?.invoke(JSONObject().put("c", "closed").put("t", pos / 1000.0))
        release()
        open = false; mirror = false; error = null; canSave = false
        Vault.lock()
    }
}
