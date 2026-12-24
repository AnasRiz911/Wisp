package me.anasrizz.wisp

import android.app.Activity
import android.graphics.Color
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

/** The vault screen: a list with a preview picture, name, size and length for every saved file. */
object VaultUi {
    private val SORTS = listOf("Name", "Size", "Newest")

    fun time(ms: Long): String {
        val s = ms / 1000; val h = s / 3600; val m = s % 3600 / 60; val x = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, x) else "%d:%02d".format(m, x)
    }

    fun show(a: Activity, items: List<Vault.Entry>, play: (Vault.Entry) -> Unit) = Screen(a, items, play).open()

    private class Thumb(val frame: FrameLayout, val image: ImageView, val badge: TextView, val icon: TextView)

    private fun size(a: Activity, b: Long) = Formatter.formatShortFileSize(a, b)
    private fun date(e: Vault.Entry) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.file.lastModified()))
    private fun quality(i: Vault.Info?): String? { val m = minOf(i?.width ?: 0, i?.height ?: 0); return if (m > 0) "${m}p" else null }
    private fun label(a: Activity, e: Vault.Entry, i: Vault.Info?) = listOfNotNull(size(a, e.size), quality(i), date(e)).joinToString(" · ")

    private fun thumb(a: Activity, e: Vault.Entry, w: Int, h: Int, i: Vault.Info?): Thumb {
        val frame = FrameLayout(a).apply {
            layoutParams = LinearLayout.LayoutParams(w, h)
            background = Ui.round(Ui.CARD, 32f); outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
        }
        val img = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val icon = TextView(a).apply { text = if (e.mime.startsWith("audio")) "🎵" else "🎬"; textSize = 26f; gravity = Gravity.CENTER }
        val badge = TextView(a).apply {
            textSize = 11f; setTextColor(Color.WHITE); setPadding(12, 4, 12, 4)
            background = Ui.round(0xB0000000.toInt(), 24f); visibility = View.GONE
        }
        frame.addView(img, FrameLayout.LayoutParams(-1, -1))
        frame.addView(icon, FrameLayout.LayoutParams(-1, -1))
        frame.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, 8, 8) })
        return Thumb(frame, img, badge, icon).also { fill(it, i) }
    }

    private fun fill(t: Thumb, i: Vault.Info?) {
        if (i == null) return
        i.thumb?.let { t.image.setImageBitmap(it); t.icon.visibility = View.GONE }
        if (i.durationMs > 0) { t.badge.text = time(i.durationMs); t.badge.visibility = View.VISIBLE }
    }

    private class Screen(val a: Activity, val items: List<Vault.Entry>, val play: (Vault.Entry) -> Unit) {
        var sort = 0
        var selecting = false
        val picked = HashSet<String>()
        val thumbs = HashMap<String, Thumb>()
        val subs = HashMap<String, TextView>()
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val chipRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, Ui.dp(a, 12)) }
        lateinit var sheet: Sheet
        lateinit var del: Button

        fun open() {
            val total = items.sumOf { it.size }
            sheet = Sheet(a, "Encrypted vault", if (items.isEmpty())
                "Nothing saved yet. While a video plays, open the player's options and choose Save to encrypted vault."
            else "${items.size} saved · ${size(a, total)} of ${size(a, items.sumOf { it.disk })} stored on disk (${size(a, runCatching { android.os.StatFs(a.filesDir.path).availableBytes }.getOrDefault(0L))} free). Tap one to preview it. Long-press to select several. Only Wisp can play these, and only after your screen lock.")
            if (items.isNotEmpty()) {
                sheet.add(chipRow); chips()
                sheet.add(list)
                del = Ui.button(a, "Delete selected") { deleteSelected() }
                sheet.add(del)
                rebuild()
                sheet.button("Delete everything in the vault") {
                    Vault.deleteAll(a); Toast.makeText(a, "Vault emptied", Toast.LENGTH_SHORT).show()
                }
            }
            sheet.button("Close").show()
            if (items.isNotEmpty()) Thread {
                for (e in items) {
                    if (!sheet.showing) break
                    if (Vault.info(e.id) != null) continue
                    val i = runCatching { Vault.loadInfo(e) }.getOrNull() ?: continue
                    a.runOnUiThread { thumbs[e.id]?.let { fill(it, i) }; subs[e.id]?.text = label(a, e, i) }
                }
            }.start()
        }

        private fun chip(text: String, on: Boolean, run: () -> Unit) = TextView(a).apply {
            this.text = text; textSize = 14f
            setTextColor(if (on) Ui.ON_ACCENT else Ui.ACCENT)
            background = Ui.round(if (on) Ui.ACCENT else Ui.TONAL, 80f)
            setPadding(Ui.dp(a, 16), Ui.dp(a, 8), Ui.dp(a, 16), Ui.dp(a, 8))
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, 0, Ui.dp(a, 8), 0) }
            setOnClickListener { run() }
        }

        private fun chips() {
            chipRow.removeAllViews()
            SORTS.forEachIndexed { n, name -> chipRow.addView(chip(name, sort == n) { sort = n; chips(); rebuild() }) }
            chipRow.addView(chip(if (selecting) "Done" else "Select", selecting) { selecting = !selecting; picked.clear(); chips(); rebuild() })
        }

        private fun rebuild() {
            list.removeAllViews(); thumbs.clear(); subs.clear()
            val sorted = when (sort) {
                1 -> items.sortedByDescending { it.size }
                2 -> items.sortedByDescending { it.file.lastModified() }
                else -> items.sortedBy { it.title.lowercase() }
            }
            sorted.forEach { list.addView(row(it)) }
            del.visibility = if (selecting) View.VISIBLE else View.GONE
            del.text = "Delete selected (${picked.size})"
        }

        private fun row(e: Vault.Entry): View {
            val info = Vault.info(e.id)
            val r = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = Ui.round(Ui.TONAL, 48f); setPadding(Ui.dp(a, 8), Ui.dp(a, 8), Ui.dp(a, 8), Ui.dp(a, 8))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, Ui.dp(a, 8)) }
            }
            val th = thumb(a, e, Ui.dp(a, 120), Ui.dp(a, 72), info); thumbs[e.id] = th
            val col = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Ui.dp(a, 12) }
            }
            col.addView(TextView(a).apply { text = e.title; textSize = 15f; setTextColor(Color.WHITE); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            val sub = TextView(a).apply { text = label(a, e, info); textSize = 12f; setTextColor(Color.LTGRAY); setPadding(0, Ui.dp(a, 4), 0, 0) }
            subs[e.id] = sub; col.addView(sub)
            if (e.page.isNotEmpty()) col.addView(TextView(a).apply { text = e.page; textSize = 11f; setTextColor(Ui.ACCENT); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            r.addView(th.frame); r.addView(col)
            if (selecting) r.addView(TextView(a).apply {
                text = if (picked.contains(e.id)) "☑" else "☐"; textSize = 26f; setTextColor(Ui.ACCENT)
                setPadding(Ui.dp(a, 8), 0, Ui.dp(a, 4), 0)
            })
            r.setOnClickListener { if (selecting) { if (!picked.add(e.id)) picked.remove(e.id); rebuild() } else detail(e) }
            r.setOnLongClickListener { if (!selecting) { selecting = true; picked.add(e.id); chips(); rebuild() }; true }
            return r
        }

        private fun deleteSelected() {
            if (picked.isEmpty()) return
            val n = picked.size; val gone = HashSet(picked)
            sheet.dismiss()
            Sheet(a, "Delete $n video${if (n > 1) "s" else ""}?", "They will be permanently removed from the vault.")
                .button("Delete") {
                    items.filter { gone.contains(it.id) }.forEach { Vault.delete(it) }
                    Toast.makeText(a, "Deleted $n", Toast.LENGTH_SHORT).show()
                    show(a, items.filter { !gone.contains(it.id) }, play)
                }
                .button("Cancel") { show(a, items, play) }.show()
        }

        private fun details(e: Vault.Entry, i: Vault.Info?): String {
            val lines = ArrayList<String>()
            lines.add("Size: ${size(a, e.size)}")
            if (i != null && i.durationMs > 0) lines.add("Length: ${time(i.durationMs)}")
            if (i != null && i.width > 0) lines.add("Resolution: ${i.width}×${i.height}")
            if (e.mime.isNotBlank()) lines.add("Type: ${e.mime}")
            lines.add("Saved: ${date(e)}")
            lines.add("Stored on disk: ${size(a, e.disk)} (encrypted)")
            if (e.page.isNotEmpty()) lines.add("Source: ${e.page}")
            return lines.joinToString("\n") + "\n\nEncrypted with its own AES-256 key. Never stored decrypted."
        }

        private fun detail(e: Vault.Entry) {
            sheet.dismiss()
            val info = Vault.info(e.id)
            var reopen = true
            val d = Sheet(a, e.title, details(e, info))
            val th = thumb(a, e, -1, Ui.dp(a, 200), info)
            (th.frame.layoutParams as LinearLayout.LayoutParams).setMargins(0, 0, 0, Ui.dp(a, 12))
            if (!e.mime.startsWith("audio")) th.frame.addView(TextView(a).apply {
                text = "▶"; textSize = 46f; setTextColor(Color.WHITE); setShadowLayer(12f, 0f, 0f, Color.BLACK); gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
            th.frame.setOnClickListener { reopen = false; d.dismiss(); play(e) }
            d.addTop(th.frame)
            d.onDismiss { if (reopen) show(a, items, play) }
            d.button("Play", false) { reopen = false; d.dismiss(); play(e) }
            if (e.page.isNotEmpty()) d.button("Copy source link", false) {
                a.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Source", e.page))
                Toast.makeText(a, "Link copied", Toast.LENGTH_SHORT).show()
            }
            d.button("Delete", false) {
                reopen = false; d.dismiss()
                Sheet(a, "Delete this video?", "\"${e.title}\" will be permanently removed from the vault.")
                    .button("Delete") {
                        Vault.delete(e); Toast.makeText(a, "Deleted", Toast.LENGTH_SHORT).show()
                        show(a, items.filter { it.id != e.id }, play)
                    }
                    .button("Cancel") { show(a, items, play) }.show()
            }
            d.button("Close").show()
            if (info == null) Thread {
                val i = runCatching { Vault.loadInfo(e) }.getOrNull() ?: return@Thread
                a.runOnUiThread { if (d.showing) { fill(th, i); d.message(details(e, i)) } }
            }.start()
        }
    }
}
