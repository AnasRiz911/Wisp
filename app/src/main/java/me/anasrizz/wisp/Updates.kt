package me.anasrizz.wisp

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File
import java.net.URL
import org.json.JSONObject

object Updates {
    private const val API = "https://api.github.com/repos/AnasRiz911/Wisp/releases/latest"
    class Release(val name: String, val code: Int, val notes: String, val apk: String, val apkSize: Long,
        val patch: String?, val patchSize: Long) {
        val download get() = if (patch != null) patchSize else apkSize
    }

    /** Set by "Later"; cleared each time the app starts. */
    var postponed = false

    /** True while Android's installer is open, so leaving the app does not close it. */
    @Volatile var installing = false

    /** Returns the latest release if it is newer, null if current. Throws if offline. */
    fun newer(): Release? {
        val json = JSONObject(URL(API).openConnection().apply { connectTimeout = 10000; readTimeout = 10000 }
            .getInputStream().bufferedReader().readText())
        val version = json.getString("tag_name").removePrefix("v")
        val (a, b, c) = version.split(".").map { it.toInt() }
        val code = a * 10000 + b * 100 + c
        if (code <= BuildConfig.VERSION_CODE) return null
        val assets = json.getJSONArray("assets").let { list -> (0 until list.length()).map { list.getJSONObject(it) } }
        val apk = assets.first { it.getString("name").endsWith(".apk") }
        // A patch only fits the exact version it was made from.
        val patch = assets.firstOrNull { it.getString("name") == "z-from-${BuildConfig.VERSION_CODE}.yzp" }
        return Release(version, code, json.optString("body"), apk.getString("browser_download_url"), apk.getLong("size"),
            patch?.getString("browser_download_url"), patch?.getLong("size") ?: 0)
    }

    private var sheet: Sheet? = null
    private var checked = 0L
    private var pending = false
    /** One download at a time, even if the sheet is closed and reopened. */
    private val busy = java.util.concurrent.atomic.AtomicBoolean()

    fun check(activity: Activity, manual: Boolean = false) {
        if (sheet?.showing == true && sheet?.owner == activity) return
        // GitHub limits anonymous requests, so automatic checks run at most every 30 minutes.
        val now = android.os.SystemClock.elapsedRealtime()
        if (!manual && postponed) return
        if (!manual && !pending && checked != 0L && now - checked < 1_800_000) return
        checked = now
        val waiting = if (manual) Sheet(activity, "Checking for update").also { it.progress(); it.show() } else null
        sheet = waiting
        Thread {
            val result = runCatching { newer() }
            activity.runOnUiThread {
                waiting?.dismiss()
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (sheet?.showing == true && sheet?.owner == activity) return@runOnUiThread
                val release = result.getOrNull()
                pending = release != null
                if (release != null) offer(activity, release)
                else if (manual) sheet = Sheet(activity, if (result.isSuccess) "You're up to date" else "Could not check",
                    if (result.isSuccess) "Wisp ${BuildConfig.VERSION_NAME} is the latest version." else "Check your connection and try again.")
                    .button("OK").show()
            }
        }.start()
    }

    private fun offer(activity: Activity, release: Release) {
        val size = "%.1f MB".format(release.download / 1048576.0)
        val notes = "Build ${release.code} · $size download\n\n" + release.notes.replace("\r", "").trim()
        val offer = Sheet(activity, "Wisp ${release.name}", notes, false)
        var bar: android.widget.ProgressBar? = null
        offer.button("Update now", false) {
            if (!busy.compareAndSet(false, true)) {
                offer.message("Already downloading. Android will ask to install when it finishes.")
                return@button
            }
            offer.message("Downloading…")
            if (bar == null) bar = offer.progress()
            Thread {
                var shown = -1
                installing = true
                val result = runCatching {
                    install(activity.applicationContext, release) { done, total ->
                        val percent = if (total > 0) (done * 100 / total).toInt() else -1
                        if (percent != shown) {
                            shown = percent
                            activity.runOnUiThread {
                                bar?.isIndeterminate = percent < 0
                                bar?.progress = percent.coerceAtLeast(0)
                                offer.message(if (percent < 0) "Downloading…"
                                    else "Downloading… $percent% (${done / 1_048_576} of ${total / 1_048_576} MB)")
                            }
                        }
                    }
                }
                activity.runOnUiThread {
                    busy.set(false)
                    if (result.isFailure) installing = false
                    offer.message(if (result.isSuccess) "Downloaded. Tap Update now to open the installer again."
                        else "Download failed. Tap Update now to retry.")
                }
            }.start()
        }
        offer.button("Later") { postponed = true }
        sheet = offer.show()
    }

    /** Downloads a patch when one fits, otherwise the whole APK, then hands the APK to Android. */
    private fun install(context: Context, release: Release, progress: (Long, Long) -> Unit) {
        // Kept until the new version runs, so a cancelled install needs no second download.
        val apk = File(context.cacheDir, "update-${release.code}.apk")
        if (apk.length() != release.apkSize) {
            val ready = File(context.cacheDir, "update.tmp")
            val part = File(context.cacheDir, "update.part")
            val patched = release.patch != null && runCatching {
                download(release.patch, part, progress)
                part.inputStream().use { Patch.apply(File(context.applicationInfo.sourceDir), it, ready) }
            }.isSuccess
            if (!patched) download(release.apk, ready, progress)
            part.delete()
            require(ready.renameTo(apk)) { "Could not save the update" }
        }
        val installer = context.packageManager.packageInstaller
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        installer.openSession(id).use { session ->
            session.openWrite("wisp", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags).intentSender)
        }
    }

    /** Removes downloads that are already installed. */
    fun cleanUp(context: Context) {
        context.cacheDir.listFiles()?.forEach {
            val code = it.name.removePrefix("update-").removeSuffix(".apk").toIntOrNull()
            if (code != null && code <= BuildConfig.VERSION_CODE) it.delete()
        }
    }

    private fun download(url: String, file: File, progress: (Long, Long) -> Unit) {
        val connection = URL(url).openConnection().apply { connectTimeout = 15000; readTimeout = 30000 }
        val total = connection.contentLengthLong
        var done = 0L
        connection.getInputStream().use { input ->
            file.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                    done += count
                    progress(done, total)
                }
            }
        }
        require(total < 0 || done == total) { "Download was cut off" }
    }
}

class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) Updates.installing = false
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            if (status != PackageInstaller.STATUS_SUCCESS) android.widget.Toast.makeText(context,
                if (status == PackageInstaller.STATUS_FAILURE_ABORTED) "Install cancelled. Tap Update now to continue."
                else "Update not installed: " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
                android.widget.Toast.LENGTH_LONG).show()
            return
        }
        intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
