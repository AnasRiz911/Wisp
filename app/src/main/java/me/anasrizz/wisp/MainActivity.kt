package me.anasrizz.wisp

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.io.File
import org.json.JSONObject
import org.mozilla.geckoview.*

/**
 * One private tab. No cookies, no downloads, no history, nothing in the background.
 * Everything is wiped when the app is left, when it starts, and after 5 minutes without use.
 */
class MainActivity : ComponentActivity() {
    companion object {
        private var instance: GeckoRuntime? = null
        var blocker = "starting"
        var mediaBridge = "starting"

        fun runtime(context: android.content.Context) = instance ?: GeckoRuntime.create(context.applicationContext,
            GeckoRuntimeSettings.Builder()
                .contentBlocking(ContentBlocking.Settings.Builder()
                    .antiTracking(ContentBlocking.AntiTracking.STRICT)
                    .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                    .strictSocialTrackingProtection(true)
                    .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_NONE)
                    .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_NONE)
                    .build())
                .globalPrivacyControlEnabled(true)
                .remoteDebuggingEnabled(false)
                .aboutConfigEnabled(false)
                .build()).also { instance = it }
    }

    private lateinit var session: GeckoSession
    private lateinit var landing: View
    private lateinit var address: TextView
    private lateinit var bar: ProgressBar
    private lateinit var toolbar: View
    private lateinit var sheet: PlayerSheet
    private var canGoBack = false
    private var fullScreen = false
    private var current = ""
    private var allowOnce: String? = null
    private var askedAt = 0L
    private var lastTouch = 0L
    private var lastActive = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("wisp", MODE_PRIVATE) }

    // Media: files with a plain address play in the app's own player (with a cache); streams the page builds itself are steered.
    private var exo: ExoPlayer? = null
    private var mediaCache: SimpleCache? = null
    private var gecko: GeckoMedia? = null
    private var mediaPort: WebExtension.Port? = null

    /** Fixed, with no setting to turn it off. Shorter in test builds so it can be checked. */
    private val idleLimit = if (BuildConfig.SHOTS) 20_000L else 300_000L

    private val idleCheck = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            if (playing()) lastActive = now // watching something counts as using the app
            if (now - lastActive >= idleLimit) { wipe(); lastActive = now }
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        applySecure()
        val rt = runtime(this)
        session = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(true).useTrackingProtection(true)
            .suspendMediaWhenInactive(true).build())

        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = ColorStateList.valueOf(Ui.ACCENT); visibility = View.GONE
        }
        val view = GeckoView(this)
        landing = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Ui.BG)
            addView(ImageView(context).apply { setImageResource(R.drawable.logo) }, LinearLayout.LayoutParams(360, 360))
            addView(TextView(context).apply { text = "Wisp"; textSize = 32f; setTextColor(Ui.ACCENT); gravity = Gravity.CENTER })
            addView(TextView(context).apply {
                text = "Nothing is saved.\nEverything is wiped when you leave."
                textSize = 15f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER; setPadding(0, 24, 0, 0)
            })
        }
        address = TextView(this).apply {
            text = "Search or enter address"; textSize = 15f; setTextColor(Color.LTGRAY); maxLines = 1
            gravity = Gravity.CENTER_VERTICAL; setPadding(40, 0, 40, 0); background = Ui.round(Ui.TONAL, 100f)
            setOnClickListener { enterAddress() }
        }
        fun icon(res: Int, label: String, run: () -> Unit) = ImageView(this).apply {
            setImageResource(res); setColorFilter(Color.WHITE); contentDescription = label
            setPadding(26, 26, 26, 26); setOnClickListener { run() }
        }
        toolbar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.round(Ui.CARD, 120f)
            setPadding(16, 12, 16, 12)
            addView(icon(R.drawable.ic_back, "Back") { if (canGoBack) session.goBack() }, LinearLayout.LayoutParams(112, 112))
            addView(address, LinearLayout.LayoutParams(0, 112, 1f).apply { setMargins(8, 0, 8, 0) })
            addView(icon(R.drawable.ic_reload, "Reload") { session.reload() }, LinearLayout.LayoutParams(112, 112))
            addView(icon(R.drawable.ic_clear, "Clear everything") { wipe() }, LinearLayout.LayoutParams(112, 112))
            addView(icon(R.drawable.ic_menu, "Menu") { menu() }, LinearLayout.LayoutParams(112, 112))
        }
        sheet = PlayerSheet(this)
        sheet.onClose = { closeMedia() }
        sheet.onFullscreen = { on -> playerFullscreen(on) }
        val page = FrameLayout(this).apply {
            addView(view)
            addView(landing)
            addView(sheet, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(16, 0, 16, 8) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Ui.BG)
            addView(bar, LinearLayout.LayoutParams(-1, 8))
            addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(toolbar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(24, 8, 24, 16) })
        })

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(s: GeckoSession, value: Boolean) { canGoBack = value }
            override fun onLocationChange(s: GeckoSession, url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                current = url.orEmpty()
                val blank = current.isEmpty() || current == "about:blank"
                landing.visibility = if (blank) View.VISIBLE else View.GONE
                address.text = if (blank) "Search or enter address" else Uri.parse(current).host ?: current
            }
            // Only web pages may load, and a page may not send you to another site unless you chose to go.
            override fun onLoadRequest(s: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val uri = request.uri
                fun answer(ok: Boolean) = GeckoResult.fromValue(if (ok) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
                val scheme = Uri.parse(uri).scheme
                if (uri == "about:blank") return answer(true)
                if (scheme != "http" && scheme != "https") return answer(false)
                if (uri == allowOnce) { allowOnce = null; return answer(true) }
                val from = request.triggerUri?.takeIf { it.startsWith("http") } ?: current.takeIf { it.startsWith("http") }
                val person = !request.isRedirect && (request.isDirectNavigation || touchedRecently())
                if (!crossSite(from, uri) || person) return answer(true)
                confirm(from, uri)
                return answer(false)
            }
            override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val from = current.takeIf { it.startsWith("http") }
                if (!crossSite(from, uri) || touchedRecently()) { allowOnce = uri; s.loadUri(uri) } else confirm(from, uri)
                return null
            }
            override fun onLoadError(s: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                Sheet(this@MainActivity, "Can't load page", "Check your connection and try again.")
                    .button("Try again") { s.loadUri(uri ?: "about:blank") }.button("Close").show()
                return null
            }
        }
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(s: GeckoSession, url: String) { bar.visibility = View.VISIBLE }
            override fun onProgressChange(s: GeckoSession, progress: Int) { bar.progress = progress }
            override fun onPageStop(s: GeckoSession, success: Boolean) { bar.visibility = View.GONE }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            // Downloads are not supported, so they are ignored.
            override fun onExternalResponse(s: GeckoSession, response: WebResponse) {
                Toast.makeText(this@MainActivity, "Downloads are turned off", Toast.LENGTH_SHORT).show()
            }
            override fun onFullScreen(s: GeckoSession, on: Boolean) {
                fullScreen = on
                toolbar.visibility = if (on) View.GONE else View.VISIBLE
                requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                bars(!on)
            }
        }
        // Every video or sound the page starts is shown in the app's own player.
        session.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onPlay(s: GeckoSession, m: MediaSession) {
                if (exo != null) { m.pause(); return } // the app's player already has it
                val g = gecko?.takeIf { it.session === m } ?: GeckoMedia(m, "Playing").also { gecko = it }
                g.isPlaying = true
                sheet.show(g)
            }
            override fun onPause(s: GeckoSession, m: MediaSession) { if (exo == null) gecko?.isPlaying = false }
            override fun onMetadata(s: GeckoSession, m: MediaSession, data: MediaSession.Metadata) {
                if (exo == null) data.title?.takeIf { it.isNotBlank() }?.let { gecko?.title = it }
            }
            override fun onPositionState(s: GeckoSession, m: MediaSession, state: MediaSession.PositionState) {
                if (exo == null) gecko?.update(state)
            }
            override fun onStop(s: GeckoSession, m: MediaSession) { if (exo == null) { gecko = null; sheet.hide() } }
            override fun onDeactivated(s: GeckoSession, m: MediaSession) { if (exo == null) { gecko = null; sheet.hide() } }
        }

        session.open(rt)
        view.setSession(session)
        wipe()
        val extensions = rt.webExtensionController
        // Both extensions must be allowed in private tabs, or they would do nothing here.
        extensions.ensureBuiltIn("resource://android/assets/ublock/", "uBlock0@raymondhill.net").accept({ ext ->
            if (ext != null) extensions.setAllowedInPrivateBrowsing(ext, true).accept({ blocker = "on" }, { blocker = "failed: ${it?.message}" })
        }, { blocker = "failed: ${it?.message}" })
        extensions.ensureBuiltIn("resource://android/assets/wispmedia/", "media@wisp.anasrizz.me").accept({ ext ->
            if (ext == null) return@accept
            ext.setMessageDelegate(mediaDelegate, "wisp")
            extensions.setAllowedInPrivateBrowsing(ext, true).accept({ mediaBridge = "on" }, { mediaBridge = "failed: ${it?.message}" })
        }, { mediaBridge = "failed: ${it?.message}" })

        onBackPressedDispatcher.addCallback(this) {
            when {
                sheet.fullscreen -> sheet.setFullscreen(false)
                fullScreen -> session.exitFullScreen()
                canGoBack -> session.goBack()
                current.isNotEmpty() && current != "about:blank" -> wipe()
                else -> finish()
            }
        }
        if (prefs.getBoolean("auto", true)) Updates.check(this)
        handle(intent)
    }

    private val mediaDelegate = object : WebExtension.MessageDelegate {
        override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            val json = message as? JSONObject
            val ok = json != null && json.optString("type") == "media" &&
                playFile(json.optString("src"), json.optDouble("time", 0.0), json.optBoolean("video"), json.optString("title"), json.optString("page"))
            return GeckoResult.fromValue<Any>(JSONObject().put("ok", ok))
        }
        override fun onConnect(port: WebExtension.Port) { mediaPort = port }
    }

    private fun tellPages(resume: Boolean, seconds: Double) {
        runCatching { mediaPort?.postMessage(JSONObject().put("cmd", "release").put("resume", resume).put("time", seconds)) }
    }

    private fun playFile(src: String, time: Double, video: Boolean, title: String, page: String): Boolean {
        if (!src.startsWith("http://") && !src.startsWith("https://")) return false
        releaseExo()
        gecko = null
        val cache = mediaCache ?: SimpleCache(File(cacheDir, "media"), LeastRecentlyUsedCacheEvictor(256L shl 20),
            StandaloneDatabaseProvider(this)).also { mediaCache = it }
        val pageUri = Uri.parse(page)
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
            .setUserAgent("Mozilla/5.0 (Android 14; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0")
            .setDefaultRequestProperties(mapOf("Referer" to "${pageUri.scheme}://${pageUri.host}/"))
        val data = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(http)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val player = ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(data))
            // Buffers further ahead than the default, so playback survives a weak connection.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 120_000, 1_500, 3_000).build())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // The app could not play it (for example it needs cookies): give it back to the page.
                val at = player.currentPosition / 1000.0
                releaseExo(); sheet.hide(); tellPages(true, at)
            }
            override fun onVideoSizeChanged(size: VideoSize) { sheet.videoSize(size.width, size.height) }
        })
        player.setVideoSurfaceView(sheet.surface)
        player.setMediaItem(MediaItem.fromUri(src))
        player.prepare()
        if (time > 1) player.seekTo((time * 1000).toLong())
        player.play()
        exo = player
        sheet.show(ExoMedia(player, title.ifBlank { src }, video))
        return true
    }

    private fun releaseExo() { exo?.release(); exo = null }

    /** Closing the player stops whatever it was playing. */
    private fun closeMedia() {
        val at = (exo?.currentPosition ?: 0L) / 1000.0
        val hadFile = exo != null
        gecko?.pause()
        gecko = null
        releaseExo()
        if (sheet.fullscreen) sheet.setFullscreen(false)
        sheet.hide()
        if (hadFile) tellPages(false, at)
    }

    private fun playing() = exo?.isPlaying == true || gecko?.playing == true

    private fun playerFullscreen(on: Boolean) {
        toolbar.visibility = if (on) View.GONE else View.VISIBLE
        val wide = (exo?.videoSize?.let { it.width >= it.height }) ?: true
        requestedOrientation = if (on && wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        (sheet.layoutParams as FrameLayout.LayoutParams).apply {
            height = if (on) FrameLayout.LayoutParams.MATCH_PARENT else FrameLayout.LayoutParams.WRAP_CONTENT
            setMargins(if (on) 0 else 16, 0, if (on) 0 else 16, if (on) 0 else 8)
        }
        sheet.requestLayout()
        bars(!on)
    }

    private fun bars(show: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.run {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (show) show(WindowInsets.Type.systemBars()) else hide(WindowInsets.Type.systemBars())
        }
    }

    // --- Moving between sites needs your say-so ---

    private fun host(url: String?) = Uri.parse(url ?: "").host?.lowercase()
    /** Rough site name: the last two parts of the host, or three for endings like .co.uk. */
    private fun site(host: String?): String? {
        val parts = host?.split('.') ?: return null
        if (parts.size <= 2) return host
        val last = parts.last()
        val three = last.length == 2 && parts[parts.size - 2] in listOf("co", "com", "org", "net", "gov", "ac", "edu")
        return parts.takeLast(if (three) 3 else 2).joinToString(".")
    }
    private fun crossSite(from: String?, to: String) = from != null && site(host(from)) != site(host(to))
    private fun touchedRecently() = SystemClock.elapsedRealtime() - lastTouch < 2_000

    private fun confirm(from: String?, to: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - askedAt < 1_000) return // one question at a time
        askedAt = now
        Sheet(this, "Open another site?", "${host(from) ?: "This page"} wants to open:\n$to\n\nNothing opens until you choose.")
            .button("Go there") { allowOnce = to; session.loadUri(to) }
            .button("Stay here").show()
    }

    // --- Leaving, idling and wiping ---

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastTouch = SystemClock.elapsedRealtime()
        lastActive = lastTouch
        return super.dispatchTouchEvent(ev)
    }

    override fun onUserInteraction() { lastActive = SystemClock.elapsedRealtime() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(intent: Intent) {
        intent.dataString?.takeIf { it.startsWith("http") }?.let { session.loadUri(it) }
    }

    private fun applySecure() {
        // Hides the page in the recent-apps view and stops screenshots.
        if (prefs.getBoolean("secure", !BuildConfig.SHOTS)) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** Forgets the page, history, cookies, site data, media and caches. */
    private fun wipe(done: () -> Unit = {}) {
        closeMedia()
        session.loadUri("about:blank")
        session.purgeHistory()
        mediaCache?.release(); mediaCache = null
        // The downloaded update is kept so a cancelled install does not need a second download.
        listOf(cacheDir, codeCacheDir, externalCacheDir).filterNotNull().forEach { dir ->
            dir.listFiles()?.filterNot { it.name.startsWith("update-") }?.forEach { it.deleteRecursively() }
        }
        runtime(this).storageController.clearData(StorageController.ClearFlags.ALL).accept({ done() }, { done() })
    }

    private fun menu() {
        val auto = prefs.getBoolean("auto", true)
        val secure = prefs.getBoolean("secure", !BuildConfig.SHOTS)
        val desktop = session.settings.userAgentMode == GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
        val script = session.settings.allowJavascript
        Sheet(this, "Wisp ${BuildConfig.VERSION_NAME}", "uBlock Origin: $blocker\nPlayer link: $mediaBridge\nCookies: blocked\nDownloads: off\n" +
            "History: none\nBackground: never\nAuto-clear after: 5 minutes idle")
            .button("Clear everything now") { wipe() }
            .button("Desktop site: ${if (desktop) "On" else "Off"}") {
                session.settings.userAgentMode = if (desktop) GeckoSessionSettings.USER_AGENT_MODE_MOBILE else GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                session.settings.viewportMode = if (desktop) GeckoSessionSettings.VIEWPORT_MODE_MOBILE else GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                session.reload()
            }
            .button("JavaScript: ${if (script) "On" else "Off"}") { session.settings.allowJavascript = !script; session.reload() }
            .button("Hide in recent apps: ${if (secure) "On" else "Off"}") {
                prefs.edit().putBoolean("secure", !secure).apply(); applySecure()
            }
            .button("Check for update") { Updates.check(this, true) }
            .button("Check on start: ${if (auto) "On" else "Off"}") { prefs.edit().putBoolean("auto", !auto).apply() }
            .button("About and privacy") {
                Sheet(this, "About Wisp", "Wisp keeps nothing: no cookies, no history, no downloads, no accounts, no analytics. " +
                    "Everything is erased when you leave the app, when it starts, and after 5 minutes without use. " +
                    "Nothing runs in the background, and media stops when you leave.\n\n" +
                    "Videos and sounds play in Wisp's own player. A page cannot send you to another site without asking you first.\n\n" +
                    "The only thing it contacts besides the sites you visit is GitHub, to look for updates " +
                    "(you can turn that off). Sites still see your IP address, so this is not a VPN.\n\n" +
                    "Includes uBlock Origin by Raymond Hill (GPLv3) and Mozilla GeckoView (MPL 2.0).\n\n" +
                    "Developer: Anas Rizwan, anasrizz@proton.me").button("OK").show()
            }
            .button("Close").show()
    }

    override fun onResume() {
        super.onResume()
        session.setActive(true)
        lastActive = SystemClock.elapsedRealtime()
        handler.removeCallbacks(idleCheck)
        handler.postDelayed(idleCheck, 5_000)
    }

    // Leaving the app ends it: media stops, everything is wiped, and the process is closed so nothing stays in the background.
    override fun onStop() {
        if (!isChangingConfigurations) {
            handler.removeCallbacks(idleCheck)
            session.setActive(false)
            wipe {
                // The installer needs the app to stay until it is done.
                if (!Updates.installing) {
                    finishAndRemoveTask()
                    handler.postDelayed({ Process.killProcess(Process.myPid()) }, 400)
                }
            }
        }
        super.onStop()
    }

    override fun onDestroy() { releaseExo(); session.close(); super.onDestroy() }
}
