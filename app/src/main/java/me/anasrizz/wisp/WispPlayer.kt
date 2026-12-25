package me.anasrizz.wisp

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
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
    var decoder by mutableStateOf("")                   // name of the video decoder in use
    var softwareDecoding by mutableStateOf(false)        // true when only a slow software decoder could be used
    var player by mutableStateOf<ExoPlayer?>(null)
    var send: ((JSONObject) -> Unit)? = null
    var texture: android.view.TextureView? = null
    var aspect by mutableFloatStateOf(0f)

    /** A small picture of what is on screen now (for the vault list), or null when there is none. */
    fun grabFrame(): ByteArray? {
        val tv = texture ?: return null
        if (mirror || audio || !tv.isAvailable || tv.width == 0) return null
        val w = 480; val h = (w * tv.height / tv.width.toFloat()).toInt().coerceAtLeast(1)
        val bmp = tv.getBitmap(w, h) ?: return null
        val o = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 72, o)
        return o.toByteArray()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            player?.let {
                pos = it.currentPosition
                dur = if (it.duration == C.TIME_UNSET) 0L else it.duration
                buffered = it.bufferedPosition
                playing = it.isPlaying
                buffering = it.playbackState == Player.STATE_BUFFERING
                if (catching) {
                    if (it.currentPosition >= catchTarget - 250 || it.playbackState == Player.STATE_ENDED) stopCatching(it)
                    else pos = it.currentPosition
                }
            }
            if (open) handler.postDelayed(this, 250)
        }
    }

    private fun cmd(c: String, build: JSONObject.() -> Unit = {}) { send?.invoke(JSONObject().put("c", c).apply(build)) }

    var onFail: (() -> Unit)? = null
    var onSave: (() -> Unit)? = null
    var onUseSite: (() -> Unit)? = null
    var canSave by mutableStateOf(false)
    var fromVault by mutableStateOf(false)
    var saveOptions: List<Cand> = emptyList()
    var savePage = ""
    private var sniffed = false
    private var queue = ArrayList<Cand>()
    private var gen = 0
    private var started = false

    private fun saveable(list: List<Cand>) {
        saveOptions = list.filter { it.kind == "hls" || it.kind == "file" }
        canSave = saveOptions.isNotEmpty()
    }

    /** Links the page used for its own video. Tried in order; if none plays, the page's own player is shown instead. */
    fun openSniffed(cands: List<Cand>, page: String, name: String, isAudio: Boolean, startSec: Double, speed: Float) {
        sniffed = true; savePage = page; saveable(cands)
        release(); fromVault = false
        error = null; mirror = false; audio = isAudio; title = name.ifBlank { cands.firstOrNull()?.url?.substringAfterLast('/')?.substringBefore('?').orEmpty() }
        open = true; muted = false; loop = false
        val g = ++gen
        // With several playlists, the one that lists every quality goes first (it also carries the sound).
        Thread {
            val ordered = runCatching { Hls.order(cands, page) }.getOrDefault(cands)
            handler.post { if (g == gen && open) begin(ordered, page, startSec, speed) }
        }.start()
    }

    /** A plain video or audio file the page played directly. */
    fun openDirect(src: String, page: String, name: String, isAudio: Boolean, startSec: Double, speed: Float) {
        sniffed = false; savePage = page
        val c = Cand(src, "file", 0L, mapOf("Referer" to page))
        saveable(listOf(c))
        release(); fromVault = false
        error = null; mirror = false; audio = isAudio; title = name.ifBlank { src.substringAfterLast('/').substringBefore('?') }
        open = true; muted = false; loop = false
        begin(listOf(c), page, startSec, speed)
    }

    private fun begin(list: List<Cand>, page: String, startSec: Double, speed: Float) {
        queue = ArrayList(list)
        rate = speed.coerceIn(0.25f, 3f)
        next(page, startSec)
    }

    /** If the phone's hardware decoder refuses a video (busy, or a format it cannot handle), try the next decoder, including Android's software ones. */
    private fun renderers() = DefaultRenderersFactory(act).setEnableDecoderFallback(true)

    /** Notes which decoder the phone picked. Software decoding is slow, so streams are lowered to 480p and the user is told. */
    private fun watchDecoder(p: ExoPlayer, adaptive: Boolean) {
        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                val soft = decoderName.startsWith("c2.android.") || decoderName.startsWith("OMX.google.") || decoderName.contains(".sw.", true)
                decoder = decoderName; softwareDecoding = soft
                if (!soft) return
                if (adaptive && maxHeight == 0) {
                    maxHeight = 480
                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, 480).build()
                }
                android.widget.Toast.makeText(act, if (adaptive) "This phone can only decode this video in software, so Wisp lowered it to 480p to keep it smooth."
                    else "This phone can only decode this video in software, so it may play slowly. Videos in H.264 play smoothly.", android.widget.Toast.LENGTH_LONG).show()
            }
        })
    }

    private fun decoderProblem(e: PlaybackException) = e.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
        e.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED || e.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES

    private fun decoderMessage(e: PlaybackException): String {
        val init = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<MediaCodecRenderer.DecoderInitializationException>().firstOrNull()
        val kind = init?.mimeType?.let { " ($it)" } ?: ""
        return when (e.errorCode) {
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "This video is too large or detailed for this phone's video decoder$kind."
            else -> "This phone's video decoder could not start for this file$kind. Close other apps that play video and open it again."
        }
    }

    private fun describe(e: PlaybackException): String {
        if (decoderProblem(e)) return decoderMessage(e)
        val http = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        return when {
            http == 401 || http == 403 -> "The site refused Wisp's player (HTTP $http)."
            http != null -> "The site answered with an error (HTTP $http)."
            e.errorCode in 6000..6999 -> "This video is copy-protected (DRM), so only the site's own player can show it."
            else -> "This media can't be played (${e.errorCodeName})."
        }
    }

    /** Starts the next link in the list, or hands over to the page's own player when there are none left. */
    private fun next(page: String, startSec: Double, last: PlaybackException? = null) {
        val c = queue.removeFirstOrNull()
        if (c == null) {
            release()
            if (sniffed) { sniffed = false; onFail?.invoke() } else error = last?.let { describe(it) } ?: "This media can't be played."
            return
        }
        release()
        val g = ++gen; started = false
        val ua = c.hdr["User-Agent"]
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(15000).setReadTimeoutMs(20000)
            .apply { if (ua != null) setUserAgent(ua) }
        val u = android.net.Uri.parse(page)
        val base = android.net.Uri.parse(c.url).host
        val resolver = ResolvingDataSource.Resolver { spec ->
            val h = HashMap<String, String>(spec.httpRequestHeaders)
            val same = spec.uri.host == base
            h.putIfAbsent("Referer", c.hdr["Referer"] ?: page)
            h.putIfAbsent("Origin", c.hdr["Origin"] ?: "${u.scheme}://${u.authority}")
            for ((k, v) in c.hdr) {
                if (k.equals("user-agent", true) || k.equals("referer", true) || k.equals("origin", true)) continue
                // Cookies and logins only go back to the server they came from.
                if (!same && (k.equals("cookie", true) || k.equals("authorization", true))) continue
                h.putIfAbsent(k, v)
            }
            spec.buildUpon().setHttpRequestHeaders(h).build()
        }
        // No disk cache at all: the read-ahead buffer lives in memory only and disappears with the player.
        val data = ResolvingDataSource.Factory(DefaultDataSource.Factory(act, http), resolver)
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 120_000, 1_500, 4_000)
            .setTargetBufferBytes(64 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build()
        val p = ExoPlayer.Builder(act, renderers()).setMediaSourceFactory(DefaultMediaSourceFactory(data)).setLoadControl(load)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(if (audio) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
        // Streams that offer several formats: prefer H.264, which every phone decodes in hardware.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265, MimeTypes.VIDEO_VP9, MimeTypes.VIDEO_AV1).build()
        watchDecoder(p, c.kind != "file")
        p.addListener(object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { if (g == gen) next(page, p.currentPosition / 1000.0, e) }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) started = true
                if (state == Player.STATE_ENDED && !loop) playing = false
            }
            override fun onVideoSizeChanged(v: VideoSize) { if (v.width > 0 && v.height > 0) { aspect = v.width * v.pixelWidthHeightRatio / v.height; if (audio) audio = false } }
        })
        val item = MediaItem.Builder().setUri(c.url).apply {
            when (c.kind) { "hls" -> setMimeType(MimeTypes.APPLICATION_M3U8); "dash" -> setMimeType(MimeTypes.APPLICATION_MPD) }
        }.build()
        p.setMediaItem(item, (startSec * 1000).toLong().coerceAtLeast(0))
        p.setPlaybackSpeed(rate)
        p.prepare(); p.playWhenReady = true
        player = p; open = true
        handler.removeCallbacks(tick); handler.post(tick)
        // A link that never starts (blocked, expired) is given up after 20 seconds and the next one is tried.
        handler.postDelayed({ if (g == gen && open && !started && player === p && error == null) next(page, startSec) }, 20_000)
    }

    fun openVault(e: Vault.Entry) {
        release()
        Vault.playing = true; decoderRetries = 0
        error = null; mirror = false; canSave = false; saveOptions = emptyList(); fromVault = true
        audio = e.mime.startsWith("audio"); title = e.title
        val p = ExoPlayer.Builder(act, renderers()).setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(Vault.Source.factory))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(if (audio) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
        watchDecoder(p, false)
        p.addListener(object : Player.Listener {
            override fun onPlayerError(er: PlaybackException) {
                // A busy or refusing decoder is often just bad timing: give it a moment and try again before giving up.
                if (decoderProblem(er) && decoderRetries < 3 && player === p) {
                    decoderRetries++
                    handler.postDelayed({ if (player === p && open) { p.prepare(); p.playWhenReady = true } }, 500L * decoderRetries)
                    return
                }
                error = if (decoderProblem(er)) decoderMessage(er) else "This saved file can't be played (${er.errorCodeName}). Unlock the vault again."
            }
            override fun onVideoSizeChanged(v: VideoSize) { if (v.width > 0 && v.height > 0) { aspect = v.width * v.pixelWidthHeightRatio / v.height; if (audio) audio = false } }
        })
        p.setMediaItem(MediaItem.Builder().setUri(Vault.uri(e)).setMimeType(e.mime.ifBlank { MimeTypes.VIDEO_MP4 }).build())
        rate = 1f; p.prepare(); p.playWhenReady = true
        player = p; open = true; muted = false; loop = false
        handler.removeCallbacks(tick); handler.post(tick)
    }

    fun openMirror(isAudio: Boolean, name: String, cands: List<Cand> = emptyList(), page: String = "") {
        release(); fromVault = false
        savePage = page; saveable(cands)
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
    // Fallback for files with no time index: restart if needed, then race ahead silently to the wanted spot.
    var catching by mutableStateOf(false)
    var catchTarget by mutableLongStateOf(0L)
    private var resumeAfter = true

    fun seekTo(ms: Long) {
        if (mirror) { pos = ms; cmd("seek") { put("t", ms / 1000.0) }; return }
        val pl = player ?: return
        val target = ms.coerceIn(0, if (dur > 0) dur else Long.MAX_VALUE)
        if (pl.playbackState == Player.STATE_READY && !pl.isCurrentMediaItemSeekable) { catchUp(pl, target); return }
        stopCatching(pl)
        pos = target; pl.seekTo(target)
    }

    private fun catchUp(pl: ExoPlayer, target: Long) {
        if (!catching) resumeAfter = pl.playWhenReady
        if (target < pl.currentPosition - 300) pl.seekTo(0)   // can't go back, so start over and race forward
        catchTarget = target; pos = target; catching = true
        pl.volume = 0f; pl.setPlaybackSpeed(16f); pl.playWhenReady = true
    }

    private fun stopCatching(pl: ExoPlayer) {
        if (!catching) return
        catching = false
        pl.setPlaybackSpeed(rate); pl.volume = if (muted) 0f else 1f; pl.playWhenReady = resumeAfter
    }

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

    private var decoderRetries = 0

    private fun release() {
        gen++
        Vault.playing = false; softwareDecoding = false; decoder = ""
        catching = false
        handler.removeCallbacks(tick)
        player?.run { stop(); release() }
        player = null; playing = false; buffering = false; aspect = 0f
    }

    /** Stops everything and frees the memory buffer. */
    fun close() {
        if (mirror) { cmd("pause"); cmd("detach") }
        else if (open) send?.invoke(JSONObject().put("c", "closed").put("t", pos / 1000.0))
        release()
        open = false; mirror = false; error = null; canSave = false; saveOptions = emptyList(); queue.clear(); sniffed = false
        Vault.lock()
    }
}
