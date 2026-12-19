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
import org.mozilla.geckoview.*

/**
 * One private tab. No cookies, no downloads, no history. Everything is wiped when the app is left
 * and again when it starts, so a killed app leaves nothing behind either.
 */
class MainActivity : ComponentActivity() {
    companion object {
        private var instance: GeckoRuntime? = null
        var blocker = "starting"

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
    private var canGoBack = false
    private var fullScreen = false
    private var current = ""
    private val prefs by lazy { getSharedPreferences("wisp", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        applySecure()
        val rt = runtime(this)
        session = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(true).useTrackingProtection(true)
            .suspendMediaWhenInactive(true).build())

        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT); visibility = View.GONE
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
        val page = FrameLayout(this).apply { addView(view); addView(landing) }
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
            // Only web pages may load: no intent:, market:, file: or javascript: links.
            override fun onLoadRequest(s: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val scheme = Uri.parse(request.uri).scheme
                return GeckoResult.fromValue(if (scheme == "http" || scheme == "https" || request.uri == "about:blank") AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            }
            override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession>? { s.loadUri(uri); return null }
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
                if (Build.VERSION.SDK_INT >= 30) window.insetsController?.run {
                    systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    if (on) hide(WindowInsets.Type.systemBars()) else show(WindowInsets.Type.systemBars())
                }
            }
        }

        session.open(rt)
        view.setSession(session)
        wipe()
        // uBlock Origin must be told it may run in private tabs, or it would do nothing here.
        val extensions = rt.webExtensionController
        extensions.ensureBuiltIn("resource://android/assets/ublock/", "uBlock0@raymondhill.net").accept({ ext ->
            if (ext != null) extensions.setAllowedInPrivateBrowsing(ext, true).accept({ blocker = "on" }, { blocker = "failed: ${it?.message}" })
        }, { blocker = "failed: ${it?.message}" })

        onBackPressedDispatcher.addCallback(this) {
            when {
                fullScreen -> session.exitFullScreen()
                canGoBack -> session.goBack()
                current.isNotEmpty() && current != "about:blank" -> wipe()
                else -> finish()
            }
        }
        if (prefs.getBoolean("auto", true)) Updates.check(this)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(intent: Intent) {
        intent.dataString?.takeIf { it.startsWith("http") }?.let { session.loadUri(it) }
    }

    private fun applySecure() {
        // Hides the page in the recent-apps view and stops screenshots.
        if (prefs.getBoolean("secure", true) && !Build.FINGERPRINT.contains("generic")) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** Forgets the page, history, cookies, site data and caches. */
    private fun wipe() {
        session.loadUri("about:blank")
        session.purgeHistory()
        runtime(this).storageController.clearData(StorageController.ClearFlags.ALL)
        // The downloaded update is kept so a cancelled install does not need a second download.
        listOf(cacheDir, codeCacheDir, externalCacheDir).filterNotNull().forEach { dir ->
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
        session.loadUri(url)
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
        Sheet(this, "Wisp ${BuildConfig.VERSION_NAME}", "uBlock Origin: $blocker\nCookies: blocked\nDownloads: off\nHistory: none")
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
                    "Everything is erased when you leave the app and when it starts.\n\n" +
                    "The only thing it contacts besides the sites you visit is GitHub, to look for updates " +
                    "(you can turn that off). Sites still see your IP address, so this is not a VPN.\n\n" +
                    "Includes uBlock Origin by Raymond Hill (GPLv3) and Mozilla GeckoView (MPL 2.0).\n\n" +
                    "Developer: Anas Rizwan, anasrizz@proton.me").button("OK").show()
            }
            .button("Close").show()
    }

    override fun onResume() { super.onResume(); session.setActive(true) }

    // Leaving the app wipes it, so nothing is left in the background.
    override fun onStop() {
        if (!isChangingConfigurations) { session.setActive(false); wipe() }
        super.onStop()
    }

    override fun onDestroy() { session.close(); super.onDestroy() }
}
