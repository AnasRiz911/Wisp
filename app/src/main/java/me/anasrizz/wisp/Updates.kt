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

    /** Numbers of the running update download. Kept here so the panel can be closed and opened again without losing them. */
    private class Live {
        @Volatile var state = 0 // 0 idle, 1 downloading, 2 downloaded, 3 failed
        @Volatile var done = 0L
        @Volatile var total = -1L
        @Volatile var speed = 0.0
        @Volatile var stage = ""
        @Volatile var started = 0L
        @Volatile var render: (() -> Unit)? = null
    }
    private val live = Live()

    /** GitHub release notes come as markdown; show them as plain readable text. */
    private fun notesText(raw: String): CharSequence {
        val out = android.text.SpannableStringBuilder()
        for (line0 in raw.replace("\r", "").lines()) {
            var line = line0.trim()
            if (line.isEmpty()) { if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append("\n"); continue }
            val head = line.startsWith("#")
            val bullet = line.startsWith("- ") || line.startsWith("* ")
            line = line.trimStart('#').trim().removePrefix("- ").removePrefix("* ")
                .replace(Regex("\\[([^\\]]*)\\]\\([^)]*\\)"), "$1").replace("**", "").replace("`", "")
            val start = out.length
            out.append(if (bullet) "•  " else "").append(line).append("\n")
            if (head) out.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, out.length - 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return out
    }

    private fun offer(activity: Activity, release: Release) {
        fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
        fun size(b: Long) = android.text.format.Formatter.formatShortFileSize(activity, b)
        fun clock(sec: Long) = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
        fun label(text: String, sp: Float, color: Int, bold: Boolean = false) = android.widget.TextView(activity).apply {
            this.text = text; textSize = sp; setTextColor(color); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        val offer = Sheet(activity, "Update available", "", false)
        offer.hideMessage()
        offer.add(label("Wisp ${BuildConfig.VERSION_NAME}  →  ${release.name}", 18f, android.graphics.Color.WHITE, true).apply { setPadding(0, dp(6), 0, dp(2)) })
        offer.add(label((if (release.patch != null) "Small patch · " else "Full update · ") + size(release.download) + " · build ${release.code}",
            13f, android.graphics.Color.LTGRAY).apply { setPadding(0, 0, 0, dp(14)) })

        // What's new: scrolls on its own and never grows taller than a part of the screen, so the buttons stay in view.
        val notesBox = object : android.widget.ScrollView(activity) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, android.view.View.MeasureSpec.makeMeasureSpec(dp(230), android.view.View.MeasureSpec.AT_MOST))
        }.apply {
            background = Ui.round(Ui.TONAL, 48f); setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(label("", 14f, android.graphics.Color.WHITE).also { it.text = notesText(release.notes.ifBlank { "Fixes and improvements." }); it.setLineSpacing(0f, 1.15f) })
            layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
        }
        offer.add(notesBox)

        // Download panel: squiggly progress, percent, amount, speed and time left.
        val wave = WavyProgressView(activity)
        val pct = label("0%", 30f, Ui.ACCENT, true)
        val amount = label("", 15f, android.graphics.Color.WHITE)
        val speed = label("", 14f, Ui.ACCENT)
        val left = label("", 14f, Ui.ACCENT).apply { gravity = android.view.Gravity.END }
        val stage = label("", 13f, android.graphics.Color.LTGRAY).apply { setPadding(0, dp(6), 0, 0) }
        val panel = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL; visibility = android.view.View.GONE; setPadding(0, dp(4), 0, dp(8))
            val top = android.widget.LinearLayout(activity).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
            top.addView(pct, android.widget.LinearLayout.LayoutParams(0, -2, 1f)); top.addView(amount)
            addView(top); addView(wave, android.widget.LinearLayout.LayoutParams(-1, -2))
            val row = android.widget.LinearLayout(activity).apply { setPadding(0, dp(4), 0, 0) }
            row.addView(speed, android.widget.LinearLayout.LayoutParams(0, -2, 1f)); row.addView(left, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            addView(row); addView(stage)
        }
        offer.add(panel)

        fun render() {
            val l = live
            panel.visibility = if (l.state != 0) android.view.View.VISIBLE else android.view.View.GONE
            notesBox.visibility = if (l.state != 0) android.view.View.GONE else android.view.View.VISIBLE
            val done = l.done; val total = l.total
            wave.fraction = if (l.state == 2) 1f else if (total > 0) done.toFloat() / total else -1f
            pct.text = if (l.state == 2) "100%" else if (total > 0) "${(done * 100 / total).coerceIn(0, 100)}%" else "…"
            amount.text = if (total > 0) "${size(done)} of ${size(total)}" else if (done > 0) "${size(done)} downloaded" else ""
            val elapsed = if (l.started > 0) (System.nanoTime() - l.started) / 1_000_000_000L else 0L
            speed.text = if (l.state == 1) "⚡ " + (if (l.speed > 1) size(l.speed.toLong()) + "/s" else "starting…") else ""
            left.text = when {
                l.state == 1 && total > 0 && l.speed > 1 -> "⏱ ${clock(((total - done) / l.speed).toLong())} left"
                l.state == 1 -> "⏱ ${clock(elapsed)} so far"
                else -> ""
            }
            stage.text = l.stage
        }

        offer.button("Update now", false) {
            if (!busy.compareAndSet(false, true)) return@button
            live.state = 1; live.done = 0; live.total = -1; live.speed = 0.0; live.stage = "Starting…"; live.started = System.nanoTime()
            live.render = { activity.runOnUiThread { if (!activity.isDestroyed) render() } }
            render()
            Thread {
                var lastUi = 0L; var lastT = System.nanoTime(); var lastDone = 0L
                val result = runCatching {
                    install(activity.applicationContext, release, { done, total ->
                        live.done = done; live.total = total
                        val now = System.nanoTime()
                        if (done < lastDone) { lastDone = 0; lastT = now; live.speed = 0.0 } // restarted with the full file
                        if (now - lastT > 250_000_000L) {
                            val inst = (done - lastDone) / ((now - lastT) / 1e9)
                            live.speed = if (live.speed == 0.0) inst else live.speed * 0.7 + inst * 0.3
                            lastT = now; lastDone = done
                        }
                        if (now - lastUi > 120_000_000L) { lastUi = now; live.render?.invoke() }
                    }, { text -> live.stage = text; live.render?.invoke() })
                }
                busy.set(false)
                live.state = if (result.isSuccess) 2 else 3
                live.stage = if (result.isSuccess) "Downloaded. Android will ask to install. Tap Update now to open the installer again."
                    else "Download failed (${result.exceptionOrNull()?.message ?: "no connection"}). Tap Update now to retry."
                live.render?.invoke()
            }.start()
        }
        offer.button("Later") { postponed = true }
        offer.onDismiss { live.render = null }
        sheet = offer.show()
        if (live.state != 0) { live.render = { activity.runOnUiThread { if (!activity.isDestroyed) render() } }; render() }
    }

    /** Downloads a patch when one fits, otherwise the whole APK, then hands the APK to Android. */
    private fun install(context: Context, release: Release, progress: (Long, Long) -> Unit, stage: (String) -> Unit) {
        // Kept until the new version runs, so a cancelled install needs no second download.
        val apk = File(context.cacheDir, "update-${release.code}.apk")
        if (apk.length() != release.apkSize) {
            val ready = File(context.cacheDir, "update.tmp")
            val part = File(context.cacheDir, "update.part")
            val patched = release.patch != null && runCatching {
                stage("Downloading small patch")
                download(release.patch, part, progress)
                stage("Applying patch")
                part.inputStream().use { Patch.apply(File(context.applicationInfo.sourceDir), it, ready) }
            }.isSuccess
            if (!patched) { stage("Downloading full update"); download(release.apk, ready, progress) }
            part.delete()
            require(ready.renameTo(apk)) { "Could not save the update" }
        }
        stage("Handing over to Android's installer")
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
