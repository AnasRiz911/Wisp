package me.anasrizz.wisp

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import org.mozilla.geckoview.MediaSession

/** What the on-screen player needs from whatever is playing. */
interface Media {
    val isVideo: Boolean
    var title: String
    val playing: Boolean
    val position: Long // ms
    val duration: Long // ms, 0 when unknown
    var speed: Float
    var muted: Boolean
    var loop: Boolean
    val canLoop: Boolean
    fun play()
    fun pause()
    fun seekTo(ms: Long)
}

/** A file played by the app itself, with a cache that is erased with everything else. */
class ExoMedia(val player: ExoPlayer, override var title: String, override val isVideo: Boolean) : Media {
    override val playing get() = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
    override val position get() = player.currentPosition
    override val duration get() = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
    override var speed: Float
        get() = player.playbackParameters.speed
        set(value) { player.setPlaybackSpeed(value) }
    override var muted: Boolean
        get() = player.volume == 0f
        set(value) { player.volume = if (value) 0f else 1f }
    override var loop: Boolean
        get() = player.repeatMode == Player.REPEAT_MODE_ONE
        set(value) { player.repeatMode = if (value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    override val canLoop = true
    override fun play() { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() }
    override fun pause() = player.pause()
    override fun seekTo(ms: Long) = player.seekTo(ms)
}

/** A stream the page plays itself (no plain address); the app steers it through the browser. */
class GeckoMedia(val session: MediaSession, override var title: String) : Media {
    private var at = SystemClock.elapsedRealtime()
    private var base = 0.0
    private var total = 0.0
    private var rate = 1.0
    var isPlaying = true
    var mutedNow = false

    fun update(state: MediaSession.PositionState) {
        base = state.position
        total = if (state.duration.isFinite()) state.duration else 0.0
        rate = if (state.playbackRate > 0) state.playbackRate else 1.0
        at = SystemClock.elapsedRealtime()
    }

    override val isVideo = false
    override val playing get() = isPlaying
    override val position get() = ((base + if (isPlaying) (SystemClock.elapsedRealtime() - at) / 1000.0 * rate else 0.0) * 1000).toLong().coerceAtLeast(0)
    override val duration get() = (total * 1000).toLong()
    override var speed: Float
        get() = rate.toFloat()
        set(value) { rate = value.toDouble(); session.setPlaybackRate(rate) }
    override var muted: Boolean
        get() = mutedNow
        set(value) { mutedNow = value; session.setMuted(value) }
    override var loop = false
    override val canLoop = false
    override fun play() { isPlaying = true; session.play() }
    override fun pause() { base = position / 1000.0; at = SystemClock.elapsedRealtime(); isPlaying = false; session.pause() }
    override fun seekTo(ms: Long) { base = ms / 1000.0; at = SystemClock.elapsedRealtime(); session.seekTo(ms / 1000.0, false) }
}
