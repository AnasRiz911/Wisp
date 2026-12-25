package me.anasrizz.wisp

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.ComposeView
import org.json.JSONObject
import org.mozilla.geckoview.*

/**
 * One private tab. No cookies, no downloads, no history. Everything is wiped when the app is left
 * and again when it starts, so a killed app leaves nothing behind either.
 */
class MainActivity : ComponentActivity() {
    companion object {
        private var instance: GeckoRuntime? = null
        var blocker = "starting"
        var extensionsDone = false

        /** Engine settings, written fresh at every start. Everything that could reach the camera, microphone, location, sensors or clipboard is off, as are logs, telemetry and disk caches. */
        private const val GECKO_PREFS = """prefs:
  media.navigator.enabled: false
  media.navigator.permission.disabled: false
  media.getusermedia.browser.enabled: false
  media.getusermedia.screensharing.enabled: false
  media.peerconnection.enabled: false
  permissions.default.camera: 2
  permissions.default.microphone: 2
  permissions.default.geo: 2
  permissions.default.desktop-notification: 2
  permissions.default.xr: 2
  permissions.default.persistent-storage: 2
  geo.enabled: false
  geo.provider.network.url: ""
  geo.wifi.uri: ""
  dom.webnotifications.enabled: false
  dom.push.enabled: false
  device.sensors.enabled: false
  device.sensors.motion.enabled: false
  device.sensors.orientation.enabled: false
  device.sensors.ambientLight.enabled: false
  device.sensors.proximity.enabled: false
  dom.gamepad.enabled: false
  dom.webbluetooth.enabled: false
  dom.serial.enabled: false
  dom.netinfo.enabled: false
  dom.vr.enabled: false
  dom.battery.enabled: false
  dom.event.clipboardevents.enabled: false
  dom.events.asyncClipboard: false
  dom.events.asyncClipboard.clipboardItem: false
  dom.events.asyncClipboard.readText: false
  clipboard.autocopy: false
  browser.send_pings: false
  network.prefetch-next: false
  network.dns.disablePrefetch: true
  network.predictor.enabled: false
  toolkit.telemetry.enabled: false
  toolkit.telemetry.unified: false
  toolkit.telemetry.archive.enabled: false
  datareporting.healthreport.uploadEnabled: false
  datareporting.policy.dataSubmissionEnabled: false
  app.shield.optoutstudies.enabled: false
  browser.crashReports.unsubmittedCheck.enabled: false
  browser.tabs.crashReporting.sendReport: false
  browser.dom.window.dump.enabled: false
  devtools.console.stdout.content: false
  devtools.console.stdout.chrome: false
  browser.cache.disk.enable: false
  browser.cache.disk_cache_ssl: false
  browser.cache.offline.enable: false
  browser.privatebrowsing.autostart: true
  places.history.enabled: false
  browser.formfill.enable: false
  signon.rememberSignons: false
  signon.autofillForms: false
  extensions.formautofill.addresses.enabled: false
  extensions.formautofill.creditCards.enabled: false
"""

        private fun prefsFile(context: android.content.Context): String {
            val f = java.io.File(context.applicationContext.noBackupFilesDir, "engine.yaml")
            runCatching { f.writeText(GECKO_PREFS) }
            return f.absolutePath
        }

        fun runtime(context: android.content.Context) = instance ?: GeckoRuntime.create(context.applicationContext,
            GeckoRuntimeSettings.Builder()
                .configFilePath(prefsFile(context))
                .consoleOutput(false)
                .debugLogging(false)
                .contentBlocking(ContentBlocking.Settings.Builder()
                    .antiTracking(ContentBlocking.AntiTracking.STRICT)
                    .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                    .strictSocialTrackingProtection(true)
                    .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY)
                    .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY)
                    .build())
                .globalPrivacyControlEnabled(true)
                // Website names are looked up over an encrypted connection (DNS over HTTPS) and never in plain text,
                // and pages only load over HTTPS, so the network sees an encrypted stream, not what you ask for.
                .trustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_ONLY)
                .trustedRecursiveResolverUri("https://mozilla.cloudflare-dns.com/dns-query")
                .allowInsecureConnections(GeckoRuntimeSettings.HTTPS_ONLY)
                .remoteDebuggingEnabled(false)
                .aboutConfigEnabled(false)
                .build()).also { instance = it }
    }

    private lateinit var session: GeckoSession
    private lateinit var geckoView: GeckoView
    private lateinit var player: WispPlayer
    private var port: WebExtension.Port? = null
    private var mediaReady = false
    private var blockerReady = false
    private var queued: String? = null
    private var tor = false
    // Vault: the screen-lock prompt is a separate system screen, so leaving to it must not wipe or close Wisp.
    private var keepAlive = false
    private var afterAuth: (() -> Unit)? = null
    private var saving: Thread? = null
    private val gallery = GalleryState()
    private var chainUntil = 0L
    private val allowedSites = HashSet<String>()
    // Download indicator: 0 none, 1 full panel, 2 small floating pill, 3 hidden (download keeps going).
    private lateinit var rootFrame: FrameLayout
    private var dl: Transfer? = null
    private var dlSheet: Sheet? = null
    private var dlPill: LinearLayout? = null
    private var dlPillText: TextView? = null
    private var dlPillBar: ProgressBar? = null
    private var dlMode = 0
    @Volatile private var cancelSave = false
    private val authLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        keepAlive = false
        val run = afterAuth; afterAuth = null
        if (it.resultCode == RESULT_OK) run?.invoke()
    }
    private var netReady = false
    private lateinit var shield: ImageView
    private var trusted = ""
    private var asking = false
    private val idle = android.os.Handler(android.os.Looper.getMainLooper())
    // Fail-safe, always on, no setting: after 5 minutes without touch or playback everything is wiped.
    private val idleWipe = Runnable {
        if (player.open && player.playing) { resetIdle(); return@Runnable }
        bypass = false; Vault.lock(); wipe(); recheck(); Toast.makeText(this, "Wiped after 5 minutes of inactivity", Toast.LENGTH_LONG).show()
    }
    private fun resetIdle() { idle.removeCallbacks(idleWipe); idle.postDelayed(idleWipe, 5 * 60 * 1000L) }
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean { resetIdle(); return super.dispatchTouchEvent(ev) }
    override fun dispatchKeyEvent(ev: android.view.KeyEvent): Boolean { resetIdle(); return super.dispatchKeyEvent(ev) }
    private lateinit var landing: View
    private lateinit var address: TextView
    private lateinit var bar: ProgressBar
    private lateinit var toolbar: View
    private var canGoBack = false
    private var fullScreen = false
    private var current = ""
    private val prefs by lazy { getSharedPreferences("wisp", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        applySecure()
        val rt = runtime(this)
        tor = prefs.getBoolean("tor", false)
        routeJava()
        vpnOn = readVpn()
        player = WispPlayer(this)
        player.send = { m -> runCatching { port?.postMessage(m) } }
        player.onSave = { saveToVault() }
        player.onUseSite = { useSitePlayer(null) }
        // If a found stream will not play, the page's own video is shown under Wisp's controls instead.
        player.onFail = { player.close(); runCatching { port?.postMessage(JSONObject().put("c", "mirror")) } }

        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT); visibility = View.GONE
        }
        val view = GeckoView(this); geckoView = view
        landing = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Ui.BG)
            addView(ImageView(context).apply { setImageResource(R.drawable.logo) }, LinearLayout.LayoutParams(360, 360))
            addView(TextView(context).apply { text = "Wisp"; textSize = 32f; setTextColor(Ui.ACCENT); gravity = Gravity.CENTER })
            status = TextView(context).apply { textSize = 14f; gravity = Gravity.CENTER; setPadding(40, 0, 40, 24); setOnClickListener { protectSheet() } }
            addView(status)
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
            shield = icon(R.drawable.ic_shield, "Connection: tap to switch between direct and Tor") { protectSheet() }
            addView(shield, LinearLayout.LayoutParams(112, 112))
            addView(icon(R.drawable.ic_clear, "Clear everything") { wipe() }, LinearLayout.LayoutParams(112, 112))
            addView(icon(R.drawable.ic_menu, "Menu") { menu() }, LinearLayout.LayoutParams(112, 112))
        }
        val page = FrameLayout(this).apply { addView(view); addView(landing) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Ui.BG)
            addView(bar, LinearLayout.LayoutParams(-1, 8))
            addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(toolbar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(24, 8, 24, 16) })
        }
        rootFrame = FrameLayout(this).apply {
            addView(root, FrameLayout.LayoutParams(-1, -1))
            addView(ComposeView(context).apply {
                setContent {
                    Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                        PlayerHost(player)
                        VaultGallery(gallery,
                            onPlay = { e -> gallery.open = false; player.openVault(e) },
                            onDelete = { list -> list.forEach { Vault.delete(it) }; val ids = list.map { it.id }.toSet(); gallery.items = gallery.items.filter { it.id !in ids } },
                            onDeleteAll = { Vault.deleteAll(this@MainActivity); gallery.items = emptyList() })
                    }
                }
            }, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(rootFrame)

        session = buildSession()
        session.open(rt)
        view.setSession(session)
        wipe()
        // The page is not loaded until the blocker is ready, so the first page is already filtered.
        installExtensions(rt)
        cm.registerDefaultNetworkCallback(netCb)
        recheck()
        if (tor) orbotUp { orbotOk = it; recheck() }
        idle.postDelayed(poll, 3000)
        onBackPressedDispatcher.addCallback(this) {
            when {
                gallery.open -> gallery.open = false
                player.open -> player.close()
                fullScreen -> session.exitFullScreen()
                canGoBack -> session.goBack()
                current.isNotEmpty() && current != "about:blank" -> wipe()
                else -> finish()
            }
        }
        if (prefs.getBoolean("auto", true) && secure()) Updates.check(this)
        handle(intent)
    }


    private fun buildSession(): GeckoSession {
        val s0 = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(true).useTrackingProtection(true)
            .suspendMediaWhenInactive(true).build())
        // No site can ever use the camera, microphone, location or anything else that needs a permission. Every request is refused.
        s0.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: GeckoSession.PermissionDelegate.Callback) = callback.reject()
            override fun onContentPermissionRequest(session: GeckoSession, perm: GeckoSession.PermissionDelegate.ContentPermission): GeckoResult<Int>? =
                GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
            override fun onMediaPermissionRequest(session: GeckoSession, uri: String, video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?, callback: GeckoSession.PermissionDelegate.MediaCallback) = callback.reject()
        }
        s0.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(s: GeckoSession, value: Boolean) { canGoBack = value }
            override fun onLocationChange(s: GeckoSession, url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                current = url.orEmpty()
                val blank = current.isEmpty() || current == "about:blank"
                landing.visibility = if (blank) View.VISIBLE else View.GONE
                address.text = if (blank) "Search or enter address" else Uri.parse(current).host ?: current
            }
            // Only web pages may load. Automatic jumps to another site ask first.
            override fun onLoadRequest(s: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val uri = request.uri
                val scheme = Uri.parse(uri).scheme
                if (!(scheme == "http" || scheme == "https" || uri == "about:blank")) return GeckoResult.fromValue(AllowOrDeny.DENY)
                if (!secure() && uri != "about:blank") return GeckoResult.fromValue(AllowOrDeny.DENY)
                if (uri == "about:blank") return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                val site = siteOf(uri)
                val typed = request.isDirectNavigation
                val sameSite = site == trusted || site == siteOf(current)
                val byUser = request.hasUserGesture && !request.isRedirect
                val inChain = System.currentTimeMillis() < chainUntil
                if (typed || sameSite || byUser || trusted.isEmpty() || inChain || !prefs.getBoolean("ask", true) || site in allowedSites) {
                    if (typed || byUser || trusted.isEmpty()) trusted = site
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                }
                return askRedirect(uri, site)
            }
            override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                askRedirect(uri, siteOf(uri), "A page wants to open a new window").accept({ if (it == AllowOrDeny.ALLOW) session.loadUri(uri) }, {})
                return null
            }
            override fun onLoadError(s: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                Sheet(this@MainActivity, "Can't load page", if (tor) "Orbot may have stopped. Check it is connected." else "Check your connection and try again.")
                    .button("Try again") { s.loadUri(uri ?: "about:blank") }.button("Close").show()
                return null
            }
        }
        s0.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(s: GeckoSession, url: String) { bar.visibility = View.VISIBLE }
            override fun onProgressChange(s: GeckoSession, progress: Int) { bar.progress = progress }
            override fun onPageStop(s: GeckoSession, success: Boolean) { bar.visibility = View.GONE }
        }
        s0.contentDelegate = object : GeckoSession.ContentDelegate {
            // Downloads are not supported, so they are ignored.
            override fun onExternalResponse(s: GeckoSession, response: WebResponse) {
                Toast.makeText(this@MainActivity, "Downloads are turned off", Toast.LENGTH_SHORT).show()
            }
            override fun onFullScreen(s: GeckoSession, on: Boolean) {
                fullScreen = on
                toolbar.visibility = if (on) View.GONE else View.VISIBLE
                requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                if (Build.VERSION.SDK_INT >= 30) window.insetsController?.run {
                    systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    if (on) hide(WindowInsets.Type.systemBars()) else show(WindowInsets.Type.systemBars())
                }
            }
        }

        return s0
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun load(url: String, force: Boolean = false) {
        if (!secure() && !force) { queued = url; if (!locked) recheck() else protectSheet(); return }
        if (blockerReady && netReady) session.loadUri(url) else queued = url
    }

    private fun handle(intent: Intent) {
        intent.dataString?.takeIf { it.startsWith("http") }?.let { load(it) }
    }

    private fun applySecure() {
        // Hides the page in the recent-apps view and stops screenshots.
        if (prefs.getBoolean("secure", true)) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun installExtensions(rt: GeckoRuntime) {
        val ext = rt.webExtensionController
        if (extensionsDone) blockerReady = true
        // uBlock Origin must be told it may run in private tabs, or it would do nothing here.
        if (!extensionsDone) ext.ensureBuiltIn("resource://android/assets/ublock/", "uBlock0@raymondhill.net").accept({ e ->
            if (e == null) { blocker = "failed"; finishInstall(); return@accept }
            ext.setAllowedInPrivateBrowsing(e, true).accept({ blocker = "on"; finishInstall() }, { blocker = "failed: ${it?.message}"; finishInstall() })
        }, { blocker = "failed: ${it?.message}"; finishInstall() })
        ext.ensureBuiltIn("resource://android/assets/wispmedia/", "media@wisp.anasrizz.me").accept({ e ->
            if (e == null) return@accept
            e.setMessageDelegate(object : WebExtension.MessageDelegate {
                override fun onConnect(p: WebExtension.Port) {
                    port = p
                    runOnUiThread { applyNet(); applyCapture() }
                    p.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) { runOnUiThread { media(message) } }
                        override fun onDisconnect(port: WebExtension.Port) { if (this@MainActivity.port === port) this@MainActivity.port = null }
                    })
                }
            }, "wisp")
            ext.setAllowedInPrivateBrowsing(e, true).accept({ mediaReady = true }, {})
        }, {})
        // Never wait forever for the blocker; fall back after 8 seconds and say so in the menu.
        if (extensionsDone) return
        idle.postDelayed({ if (!tor && !netReady) netReady = true; if (!blockerReady) { blocker = "slow to start"; finishInstall() } else flush() }, 8000)
    }

    private fun finishInstall() {
        extensionsDone = true; blockerReady = true
        flush()
    }

    private fun flush() { if (blockerReady && netReady && secure()) queued?.let { queued = null; session.loadUri(it) } }

    private fun media(message: Any) {
        val m = message as? JSONObject ?: return
        when (m.optString("t")) {
            "open" -> {
                val cands = Cand.parse(m.optJSONArray("cands"))
                val audio = m.optString("kind") == "audio"
                if (m.optBoolean("sniffed") && cands.isNotEmpty())
                    player.openSniffed(cands, m.optString("page"), m.optString("title"), audio, m.optDouble("pos", 0.0), m.optDouble("rate", 1.0).toFloat())
                else player.openDirect(m.optString("src"), m.optString("page"), m.optString("title"), audio, m.optDouble("pos", 0.0), m.optDouble("rate", 1.0).toFloat())
            }
            "attach" -> player.openMirror(m.optString("kind") == "audio", m.optString("title"), Cand.parse(m.optJSONArray("cands")), m.optString("page"))
            "fight" -> useSitePlayer(m.optString("host").ifEmpty { null })
            "state" -> player.onState(m)
            "gone" -> if (player.mirror) player.close()
            "proxy" -> if (!m.optBoolean("ok") && tor) {
                // Without proxy support the pages could not be routed, so Tor mode is refused rather than leaking.
                tor = false; prefs.edit().putBoolean("tor", false).apply(); applyNet()
                Sheet(this, "Tor mode unavailable", "This version of the browser engine can't route pages through Orbot, so Wisp stays on a direct connection.").button("OK").show()
            }
        }
    }

    /** Forgets the page, history, cookies, site data and caches. */
    private fun wipe() {
        // Player and its cache go first so their files can be deleted.
        player.close()
        trusted = ""; current = ""; gallery.open = false; gallery.items = emptyList(); chainUntil = 0L; allowedSites.clear()
        // A fresh private tab drops all page storage. The blocker's own settings are not touched.
        val old = session
        session = buildSession().also { it.open(runtime(this)) }
        geckoView.setSession(session)
        old.close()
        landing.visibility = View.VISIBLE
        runtime(this).storageController.clearData(
            StorageController.ClearFlags.COOKIES or StorageController.ClearFlags.NETWORK_CACHE or
                StorageController.ClearFlags.IMAGE_CACHE or StorageController.ClearFlags.AUTH_SESSIONS)
        // The downloaded update is kept so a cancelled install does not need a second download.
        listOf(cacheDir, codeCacheDir, externalCacheDir, java.io.File(noBackupFilesDir, "media"), java.io.File(filesDir, "media")).filterNotNull().forEach { dir ->
            dir.listFiles()?.filterNot { it.name.startsWith("update-") }?.forEach { it.deleteRecursively() }
        }
    }

    private fun go(text: String) {
        val input = text.trim()
        if (input.isEmpty()) return
        val url = when {
            input.startsWith("http://") || input.startsWith("https://") -> input
            !input.contains(' ') && input.contains('.') -> "https://$input"
            else -> "https://duckduckgo.com/?q=" + Uri.encode(input)
        }
        trusted = siteOf(url); load(url)
    }

    private fun orbotUp(done: (Boolean) -> Unit) {
        Thread {
            val ok = try { java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", 9050), 1500) }; true } catch (e: Exception) { false }
            runOnUiThread { done(ok) }
        }.start()
    }

    /** Sends the mode to the page router, routes media and update traffic the same way, and tints the shield. */
    private fun applyNet() {
        routeJava()
        runCatching { port?.postMessage(JSONObject().put("c", "net").put("tor", tor)) }
        if (port != null) { netReady = true; flush() }
    }

    private fun routeJava() {
        val socks = java.net.Proxy(java.net.Proxy.Type.SOCKS, java.net.InetSocketAddress.createUnresolved("127.0.0.1", 9050))
        java.net.ProxySelector.setDefault(object : java.net.ProxySelector() {
            override fun select(u: java.net.URI?) = listOf(if (tor) socks else java.net.Proxy.NO_PROXY)
            override fun connectFailed(u: java.net.URI?, a: java.net.SocketAddress?, e: java.io.IOException?) {}
        })
    }

    // ---- Secure tunnel gate: pages only load through a VPN or Tor. Direct needs typed confirmation, per session. ----
    private var bypass = false
    private var locked = false
    private var orbotOk = false
    private var vpnOn = false
    private var gateSheet: Sheet? = null
    private lateinit var status: TextView
    private val cm by lazy { getSystemService(android.net.ConnectivityManager::class.java) }
    private val netCb = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: android.net.Network, c: android.net.NetworkCapabilities) {
            runOnUiThread { vpnOn = c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN); recheck() }
        }
        override fun onLost(n: android.net.Network) { runOnUiThread { vpnOn = readVpn(); recheck() } }
    }
    private val poll = object : Runnable {
        override fun run() { if (tor) orbotUp { orbotOk = it; recheck() }; idle.postDelayed(this, 3000) }
    }
    private fun readVpn() = cm.activeNetwork?.let { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) } == true
    private fun secure() = bypass || (if (tor) orbotOk else vpnOn)

    private fun recheck() {
        val ok = secure()
        status.text = when {
            bypass -> "UNPROTECTED (direct, confirmed by you)"
            ok && tor -> "Protected: Tor via Orbot"
            ok -> "Protected: VPN active"
            tor -> "Not protected: Orbot is not running. Nothing loads."
            else -> "Not protected: no VPN is on. Nothing loads."
        }
        status.setTextColor(if (ok && !bypass) Ui.ACCENT else Color.parseColor("#FFB4AB"))
        shield.setColorFilter(if (bypass) Color.parseColor("#FFB4AB") else if (ok) Ui.ACCENT else Color.GRAY)
        if (!ok && !locked) {
            // The tunnel dropped or was never there: stop everything now, before anything leaks.
            locked = true
            player.close(); session.loadUri("about:blank"); landing.visibility = View.VISIBLE
            protectSheet()
        } else if (ok && locked) {
            locked = false; gateSheet?.dismiss(); flush()
        }
    }

    private fun appOrGet(pkg: String, url: String) {
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) startActivity(launch) else load(url, true)
    }

    private fun protectSheet() {
        if (gateSheet?.showing == true) return
        val s = Sheet(this, if (secure()) "Connection" else "Not protected",
            "Wisp only browses through a secure tunnel: a VPN app, or Tor through Orbot. Right now: ${status.text}\n\nMode: ${if (tor) "Tor via Orbot" else "Phone VPN"}")
        s.button("Mode: ${if (tor) "switch to Phone VPN" else "switch to Tor (Orbot)"}") {
            tor = !tor; prefs.edit().putBoolean("tor", tor).apply(); applyNet(); wipe(); orbotUp { orbotOk = it; recheck() }; recheck()
        }
        s.button("Proton VPN (free, open source)") { appOrGet("ch.protonvpn.android", "https://protonvpn.com/download-android") }
        s.button("RiseupVPN (free, open source)") { appOrGet("se.leap.riseupvpn", "https://riseup.net/vpn") }
        s.button("Calyx VPN (free, open source)") { appOrGet("org.calyxinstitute.vpn", "https://calyxinstitute.org/projects/calyx-vpn") }
        s.button("Orbot (Tor, free, open source)") {
            sendBroadcast(Intent("org.torproject.android.intent.action.START").setPackage("org.torproject.android")
                .putExtra("org.torproject.android.intent.extra.PACKAGE_NAME", packageName))
            appOrGet("org.torproject.android", "https://guardianproject.info/apps/org.torproject.android/")
        }
        s.button("Phone VPN settings") { startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) }
        if (bypass) s.button("Turn unprotected mode off") { bypass = false; wipe(); recheck() }
        else s.button("Browse without protection...") { bypassSheet() }
        s.button("Close")
        gateSheet = s.show()
    }

    /** The only way to browse directly: type the exact words. Lasts until the app is left or wiped by inactivity. */
    private fun bypassSheet() {
        val b = Sheet(this, "Browse without protection?",
            "Your network, your internet provider and the sites you visit will see your real address and connection. " +
                "Type NO PROTECTION to continue.")
        val field = b.input("NO PROTECTION")
        b.button("Continue") {
            if (field.text.toString().trim().equals("NO PROTECTION", ignoreCase = true)) { bypass = true; recheck() }
            else Toast.makeText(this, "Not confirmed. Staying protected.", Toast.LENGTH_SHORT).show()
        }.button("Cancel").show()
    }

    // ---- Encrypted vault ----
    private fun authenticate(then: () -> Unit) {
        val km = getSystemService(android.app.KeyguardManager::class.java)
        val intent = if (km.isDeviceSecure) km.createConfirmDeviceCredentialIntent("Wisp vault", "Confirm it is you") else null
        if (intent == null) {
            Sheet(this, "Screen lock needed", "The vault is protected by your phone's screen lock. Set a PIN, pattern or password in Android settings first.").button("OK").show()
            return
        }
        afterAuth = then; keepAlive = true
        authLauncher.launch(intent)
    }

    private fun applyCapture() { runCatching { port?.postMessage(JSONObject().put("c", "capture").put("on", prefs.getBoolean("capture", true))) } }

    /** Gives the current site its own player back for the rest of this session. */
    private fun useSitePlayer(host: String?) {
        val h = host ?: Uri.parse(current).host ?: return
        player.close()
        runCatching { port?.postMessage(JSONObject().put("c", "skip").put("host", h)) }
        Toast.makeText(this, "$h now uses its own player until you leave Wisp", Toast.LENGTH_LONG).show()
    }

    /** Looks at what can be saved (files, or each quality of a stream), asks which one if there are several, then saves it. */
    private fun saveToVault() {
        if (dl != null) { Toast.makeText(this, "A save is already running", Toast.LENGTH_SHORT).show(); return }
        val page = player.savePage; val cands = player.saveOptions
        if (!secure() || cands.isEmpty()) return
        val name = player.title
        val wait = Sheet(this, "Looking for what can be saved", "One moment.", false).show()
        Thread {
            val opts = runCatching { Hls.options(cands, page) }.getOrDefault(emptyList())
            runOnUiThread {
                wait.dismiss()
                when {
                    opts.isEmpty() -> Sheet(this, "Can't save this one", "No video file or open stream was found for it. It may be copy-protected or built inside the page.").button("OK").show()
                    opts.size == 1 -> startSave(opts[0], page, name)
                    else -> {
                        val pick = Sheet(this, "Choose what to save", name)
                        opts.forEach { o -> pick.button(o.label) { startSave(o, page, name) } }
                        pick.button("Cancel").show()
                    }
                }
            }
        }.start()
    }

    private fun startSave(o: Opt, page: String, name: String) {
        authenticate {
            val writer = try { Vault.begin(this) } catch (e: Exception) {
                Sheet(this, "Can't use the vault", "Android would not create the vault key (${e.javaClass.simpleName}). A screen lock is required.").button("OK").show(); return@authenticate
            }
            cancelSave = false
            val label = name.ifBlank { "Saved media" }
            val panel = Transfer(this, label)
            dl = panel; showFull()
            saving = Thread {
                var ok = false; var why = ""; var summary = "Saved to the encrypted vault"
                val t0 = System.nanoTime()
                var lastUi = 0L; var lastT = t0; var lastDone = 0L; var speed = 0.0; var known = if (!o.hls) o.cand.size else -1L
                var finalSize = 0L
                val tick: (Long, Long) -> Unit = { done, total ->
                    if (total > 0) known = total
                    finalSize = done
                    val now = System.nanoTime()
                    if (now - lastUi > 250_000_000L) {
                        val inst = (done - lastDone) / ((now - lastT) / 1e9)
                        speed = if (speed == 0.0) inst else speed * 0.7 + inst * 0.3
                        lastT = now; lastDone = done; lastUi = now
                        val eta = if (known > done && speed > 1) ((known - done) / speed).toLong() else -1L
                        val d = done; val sp = speed; val t = known; val el = (now - t0) / 1_000_000_000L
                        runOnUiThread { panel.update(d, t, sp, eta, el); refreshPill() }
                    }
                }
                try {
                    val mime = if (o.hls) Hls.download(o.url, o.cand, page, writer::write, { cancelSave }, tick)
                    else Files.download(o.url, o.cand, page, writer::write, { cancelSave }, tick)
                    writer.finish(label, mime, page); ok = true
                    val noSkip = o.hls && mime == "video/mp4"
                    val secs = maxOf(1.0, (System.nanoTime() - t0) / 1e9)
                    summary = "Saved ${android.text.format.Formatter.formatShortFileSize(this, writer.size)} to the vault in ${VaultUi.time((secs * 1000).toLong())} (average ${android.text.format.Formatter.formatShortFileSize(this, (writer.size / secs).toLong())}/s)" + if (noSkip) ". Skipping ahead may not work in this file." else ""
                } catch (e: InterruptedException) { why = "Cancelled" } catch (e: Exception) { why = e.message ?: "Download failed" }
                if (!ok) writer.abort()
                runOnUiThread {
                    saving = null; endDownload()
                    if (ok) Toast.makeText(this, summary, Toast.LENGTH_LONG).show()
                    else if (why == "Cancelled") Toast.makeText(this, "Download cancelled", Toast.LENGTH_SHORT).show()
                    else Sheet(this, "Not saved", why).button("OK").show()
                }
            }.also { it.start() }
        }
    }

    /** Full download panel. Back or Keep watching turns it into the small pill so the video can keep playing. */
    private fun showFull() {
        val t = dl ?: return
        dlPill?.visibility = View.GONE; t.detach()
        val s = Sheet(this, "Saving to vault", "Encrypting as it downloads. Tap Keep watching and the video keeps playing while this continues. Leaving Wisp cancels it.", true)
        s.add(t.view)
        s.button("Keep watching", false) { dlMode = 2; s.dismiss(); showMini() }
        s.button("Hide indicator", false) {
            dlMode = 3; s.dismiss()
            Toast.makeText(this, "Download continues. Menu > Download progress shows it again.", Toast.LENGTH_LONG).show()
        }
        s.button("Cancel download", false) { cancelSave = true; dlMode = 0; s.dismiss() }
        s.onDismiss { if (dlMode == 1 && dl != null) { dlMode = 2; showMini() } }
        dlSheet = s; dlMode = 1; s.show()
    }

    private fun showMini() {
        if (dl == null) return
        val p = dlPill ?: LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(Ui.CARD, 48f); elevation = 16f
            setPadding(Ui.dp(context, 14), Ui.dp(context, 10), Ui.dp(context, 14), Ui.dp(context, 10))
            val txt = TextView(context).apply { textSize = 12f; setTextColor(Color.WHITE); maxLines = 1 }
            val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000; isIndeterminate = true
                progressTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Ui.TONAL)
                indeterminateTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
            }
            addView(txt); addView(bar, LinearLayout.LayoutParams(-1, Ui.dp(context, 5)).apply { topMargin = Ui.dp(context, 6) })
            dlPillText = txt; dlPillBar = bar
            setOnClickListener { showFull() }
            setOnLongClickListener {
                dlMode = 3; visibility = View.GONE
                Toast.makeText(context, "Indicator hidden. Menu > Download progress shows it again.", Toast.LENGTH_LONG).show(); true
            }
            rootFrame.addView(this, FrameLayout.LayoutParams(Ui.dp(context, 200), -2, Gravity.TOP or Gravity.END).apply { setMargins(0, Ui.dp(context, 56), Ui.dp(context, 12), 0) })
            dlPill = this
        }
        p.visibility = View.VISIBLE; p.bringToFront(); refreshPill()
    }

    private fun refreshPill() {
        val t = dl ?: return
        if (dlMode != 2) return
        dlPillText?.text = "⬇ " + t.line
        dlPillBar?.let { if (t.permille >= 0) { it.isIndeterminate = false; it.progress = t.permille } else it.isIndeterminate = true }
    }

    private fun endDownload() {
        dlMode = 0
        dlSheet?.dismiss(); dlSheet = null
        dlPill?.visibility = View.GONE
        dl = null
    }

    private fun openVault() = authenticate {
        gallery.items = try { Vault.unlock(this) } catch (e: Exception) { emptyList() }
        gallery.open = true
    }

    private fun siteOf(url: String): String {
        val host = Uri.parse(url).host ?: return ""
        val parts = host.split('.')
        return if (parts.size <= 2) host else parts.takeLast(if (parts.takeLast(2).first().length <= 3 && parts.last().length == 2) 3 else 2).joinToString(".")
    }

    /** Asks before a page sends you somewhere else on its own. */
    private fun askRedirect(uri: String, site: String, title: String = "Open another site?"): GeckoResult<AllowOrDeny> {
        val result = GeckoResult<AllowOrDeny>()
        if (asking || isFinishing) { result.complete(AllowOrDeny.DENY); return result }
        asking = true
        var answered = false
        fun answer(ok: Boolean, always: Boolean = false) {
            if (answered) return
            answered = true; asking = false
            if (ok) { trusted = site; chainUntil = System.currentTimeMillis() + 20_000L }
            if (ok && always) allowedSites.add(site)
            result.complete(if (ok) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        }
        val shown = if (uri.length > 120) uri.take(117) + "..." else uri
        Sheet(this, title, "This page is trying to go to:\n\n$shown\n\nIt was not something you tapped.", false)
            .button("Go there") { answer(true) }
            .button("Always allow this site") { answer(true, true) }
            .button("Stay here") { answer(false) }.show()
        return result
    }

    private fun enterAddress() {
        val sheet = Sheet(this, "Go to")
        val field = sheet.input("Search or enter address")
        field.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
        sheet.button("Go") { go(field.text.toString()) }.show()
        field.requestFocus()
    }

    private fun menu() {
        val auto = prefs.getBoolean("auto", true)
        val secure = prefs.getBoolean("secure", true)
        val desktop = session.settings.userAgentMode == GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
        val script = session.settings.allowJavascript
        Sheet(this, "Wisp ${BuildConfig.VERSION_NAME}", "${status.text}\nuBlock Origin: $blocker\nMedia: Wisp player\nDNS: encrypted (DoH), HTTPS only\nCookies: this site only, erased when you leave\nPage downloads: off\nHistory: none")
            .button("Encrypted vault") { openVault() }
            .apply { if (dl != null) button("Download progress") { showFull() } }
            .button("Connection and VPN") { protectSheet() }
            .button("Clear everything now") { wipe() }
            .button("Wisp video player: ${if (prefs.getBoolean("capture", true)) "On" else "Off (sites use their own)"}") {
                prefs.edit().putBoolean("capture", !prefs.getBoolean("capture", true)).apply(); applyCapture(); player.close()
            }
            .button("Ask before sites send you elsewhere: ${if (prefs.getBoolean("ask", true)) "On" else "Off"}") {
                prefs.edit().putBoolean("ask", !prefs.getBoolean("ask", true)).apply()
            }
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
                Sheet(this, "About Wisp", "Wisp keeps nothing: no cookies, no history, no page downloads, no accounts, no analytics. The only thing it can keep is media you choose to save in the encrypted vault. " +
                    "Everything is erased when you leave the app and when it starts.\n\n" +
                    "The only thing it contacts besides the sites you visit is GitHub, to look for updates " +
                    "(you can turn that off). Website names are looked up over encrypted DNS and pages load over HTTPS only, so your network cannot read what you visit or search, only which servers you connect to. Sites still see your IP address, so this is not a VPN: use a VPN as well if you need to hide it.\n\n" +
                    "Includes uBlock Origin by Raymond Hill (GPLv3) and Mozilla GeckoView (MPL 2.0).\n\n" +
                    "Developer: Anas Rizwan, anasrizz@proton.me").button("OK").show()
            }
            .button("Close").show()
    }

    override fun onResume() { super.onResume(); session.setActive(true); resetIdle() }

    // Leaving the app wipes it, so nothing is left in the background.
    override fun onStop() {
        if (!isChangingConfigurations && !keepAlive) {
            cancelSave = true; Vault.lock(); bypass = false; idle.removeCallbacks(idleWipe)
            session.setActive(false); wipe()
            // Nothing keeps running once you leave: the app closes itself.
            finishAndRemoveTask()
        }
        super.onStop()
    }

    override fun onDestroy() { runCatching { cm.unregisterNetworkCallback(netCb) }; idle.removeCallbacks(poll); idle.removeCallbacks(idleWipe); player.close(); session.close(); super.onDestroy() }
}
