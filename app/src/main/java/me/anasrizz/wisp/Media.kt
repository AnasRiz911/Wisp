package me.anasrizz.wisp

import android.net.Uri
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A media link the page itself used, with the headers it used, so the site lets Wisp's player in too. */
class Cand(val url: String, val kind: String, val size: Long, val hdr: Map<String, String>) {
    companion object {
        fun parse(a: JSONArray?): List<Cand> {
            val out = ArrayList<Cand>()
            if (a == null) return out
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val u = o.optString("url")
                if (!u.startsWith("https://")) continue
                val h = HashMap<String, String>()
                o.optJSONObject("hdr")?.let { j -> val it = j.keys(); while (it.hasNext()) { val k = it.next(); h[k] = j.optString(k) } }
                out.add(Cand(u, o.optString("kind"), o.optLong("size"), h))
            }
            return out
        }
    }
}

/** One thing the user can save: a video file, or one quality of a stream. */
class Opt(val label: String, val cand: Cand, val url: String, val hls: Boolean)

fun human(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> "%d KB".format(b shr 10)
    else -> "$b B"
}

object Net {
    private const val UA = "Mozilla/5.0 (Android 14; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0"

    fun open(url: String, c: Cand, page: String, range: String? = null): HttpURLConnection {
        val u = URL(url)
        val con = u.openConnection() as HttpURLConnection
        con.connectTimeout = 15000; con.readTimeout = 25000; con.instanceFollowRedirects = true
        val sameHost = u.host == URL(c.url).host
        val p = Uri.parse(page)
        con.setRequestProperty("User-Agent", c.hdr["User-Agent"] ?: UA)
        con.setRequestProperty("Referer", c.hdr["Referer"] ?: page)
        con.setRequestProperty("Origin", c.hdr["Origin"] ?: "${p.scheme}://${p.authority}")
        for ((k, v) in c.hdr) {
            if (k.equals("user-agent", true) || k.equals("referer", true) || k.equals("origin", true)) continue
            // Logins and cookies only go to the host they belong to, never to a different server.
            if (!sameHost && (k.equals("cookie", true) || k.equals("authorization", true))) continue
            con.setRequestProperty(k, v)
        }
        if (range != null) con.setRequestProperty("Range", range)
        return con
    }

    fun ok(con: HttpURLConnection) {
        val code = con.responseCode
        if (code !in 200..299) throw IOException("The site answered HTTP $code")
    }

    fun bytes(url: String, c: Cand, page: String, max: Int = 4_000_000): ByteArray {
        val con = open(url, c, page)
        try {
            ok(con)
            val out = ByteArrayOutputStream()
            con.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) throw IOException("Playlist too large")
                }
            }
            return out.toByteArray()
        } finally { con.disconnect() }
    }
}

/** Reads HLS playlists and downloads a whole (non-live) stream by joining its pieces. */
object Hls {
    class Variant(val url: String, val bandwidth: Long, val height: Int, val noSound: Boolean, val codecs: String = "")

    /** True when the phone can decode this video format in hardware. Software decoding of HEVC, VP9 or AV1 is slow and jittery on most phones. */
    fun hardwareOk(codecs: String): Boolean {
        val video = codecs.split(',').map { it.trim().lowercase() }.firstOrNull { c -> listOf("avc", "hvc", "hev", "vp0", "vp9", "av01").any { c.startsWith(it) } } ?: return true
        val mime = when {
            video.startsWith("avc") -> "video/avc"
            video.startsWith("hvc") || video.startsWith("hev") -> "video/hevc"
            video.startsWith("vp08") -> "video/x-vnd.on2.vp8"
            video.startsWith("vp09") || video.startsWith("vp9") -> "video/x-vnd.on2.vp9"
            video.startsWith("av01") -> "video/av01"
            else -> return true
        }
        return runCatching {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { i ->
                !i.isEncoder && i.supportedTypes.any { it.equals(mime, true) } &&
                    (android.os.Build.VERSION.SDK_INT < 29 || i.isHardwareAccelerated)
            }
        }.getOrDefault(true)
    }
    class Seg(val url: String, val offset: Long, val length: Long, val keyUrl: String?, val iv: ByteArray?, val seq: Long)
    class Media(val segs: List<Seg>, val init: Seg?, val live: Boolean, val durSec: Double)

    private val ATTR = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)")
    private fun attrs(s: String): Map<String, String> = ATTR.findAll(s).associate { it.groupValues[1] to it.groupValues[2].trim('"') }
    private fun resolve(base: String, ref: String) = URL(URL(base), ref.trim()).toString()
    private fun hex(s: String): ByteArray = s.removePrefix("0x").removePrefix("0X").padStart(32, '0').chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    fun isMaster(text: String) = text.contains("#EXT-X-STREAM-INF")

    fun variants(text: String, base: String): List<Variant> {
        val separateAudio = text.lineSequence().any { it.startsWith("#EXT-X-MEDIA:") && attrs(it.substringAfter(':'))["TYPE"] == "AUDIO" && attrs(it.substringAfter(':')).containsKey("URI") }
        val out = ArrayList<Variant>()
        val lines = text.lines().map { it.trim() }
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            if (l.startsWith("#EXT-X-STREAM-INF:")) {
                val a = attrs(l.substringAfter(':'))
                var j = i + 1
                while (j < lines.size && (lines[j].isEmpty() || lines[j].startsWith("#"))) j++
                if (j < lines.size) {
                    val h = a["RESOLUTION"]?.substringAfter('x', "")?.toIntOrNull() ?: 0
                    out.add(Variant(resolve(base, lines[j]), a["BANDWIDTH"]?.toLongOrNull() ?: 0L, h, separateAudio && a.containsKey("AUDIO"), a["CODECS"].orEmpty()))
                    i = j
                }
            }
            i++
        }
        return out
    }

    fun media(text: String, base: String): Media {
        var first = 0L; var live = true; var dur = 0.0
        var keyUrl: String? = null; var iv: ByteArray? = null
        var init: Seg? = null
        var pendLen = -1L; var pendOff = -1L; var next = 0L
        val segs = ArrayList<Seg>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> first = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                line.startsWith("#EXT-X-ENDLIST") -> live = false
                line.startsWith("#EXTINF:") -> dur += line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                line.startsWith("#EXT-X-KEY:") -> {
                    val a = attrs(line.substringAfter(':'))
                    when (a["METHOD"]) {
                        "NONE", null -> { keyUrl = null; iv = null }
                        "AES-128" -> { keyUrl = resolve(base, a["URI"] ?: throw IOException("Stream key missing")); iv = a["IV"]?.let { hex(it) } }
                        else -> throw IOException("This stream is copy-protected, so it can't be saved")
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val a = attrs(line.substringAfter(':'))
                    val r = a["BYTERANGE"]?.split('@')
                    init = Seg(resolve(base, a["URI"] ?: throw IOException("Stream header missing")), r?.getOrNull(1)?.toLongOrNull() ?: 0L, r?.getOrNull(0)?.toLongOrNull() ?: -1L, null, null, 0)
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val p = line.substringAfter(':').trim().split('@')
                    pendLen = p[0].toLongOrNull() ?: -1L; pendOff = p.getOrNull(1)?.toLongOrNull() ?: -1L
                }
                line.startsWith("#") -> {}
                else -> {
                    var off = 0L; var len = -1L
                    if (pendLen >= 0) { off = if (pendOff >= 0) pendOff else next; len = pendLen; next = off + len }
                    pendLen = -1L; pendOff = -1L
                    segs.add(Seg(resolve(base, line), off, len, keyUrl, iv, first + segs.size))
                }
            }
        }
        return Media(segs, init, live, dur)
    }

    private fun mimeOfStream(m: Media): String {
        val u = (m.init ?: m.segs[0]).url.substringBefore('?').lowercase()
        return when {
            m.init != null || u.endsWith(".m4s") || u.endsWith(".mp4") || u.endsWith(".cmfv") -> "video/mp4"
            u.endsWith(".aac") -> "audio/aac"
            u.endsWith(".mp3") -> "audio/mpeg"
            u.endsWith(".m4a") || u.endsWith(".cmfa") -> "audio/mp4"
            else -> "video/mp2t"
        }
    }

    /**
     * Downloads every piece in order and hands the bytes to [write]. [tick] gets bytes received so far and a running
     * estimate of the total (or -1 until the first piece is done). Returns the media type.
     */
    fun download(playlist: String, c: Cand, page: String, write: (ByteArray, Int, Int) -> Unit,
                 cancelled: () -> Boolean, tick: (Long, Long) -> Unit): String {
        val m = media(String(Net.bytes(playlist, c, page)), playlist)
        if (m.live) throw IOException("Live streams can't be saved")
        if (m.segs.isEmpty()) throw IOException("The stream has no video in it")
        val keys = HashMap<String, ByteArray>()
        var written = 0L
        var received = 0L

        fun piece(s: Seg): ByteArray {
            var attempt = 0
            while (true) {
                if (cancelled()) throw InterruptedException()
                val before = received
                try {
                    val range = if (s.length >= 0) "bytes=${s.offset}-${s.offset + s.length - 1}" else null
                    val con = Net.open(s.url, c, page, range)
                    try {
                        Net.ok(con)
                        val out = ByteArrayOutputStream()
                        con.inputStream.use { input ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                if (cancelled()) throw InterruptedException()
                                val n = input.read(buf); if (n < 0) break
                                out.write(buf, 0, n); received += n
                                tick(received, -1)
                            }
                        }
                        var data = out.toByteArray()
                        if (s.keyUrl != null) {
                            val key = keys.getOrPut(s.keyUrl) { Net.bytes(s.keyUrl, c, page, 1024) }
                            val vec = s.iv ?: ByteArray(16).also { b -> var v = s.seq; for (i in 15 downTo 8) { b[i] = (v and 0xff).toByte(); v = v shr 8 } }
                            data = Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(vec)) }.doFinal(data)
                        }
                        return data
                    } finally { con.disconnect() }
                } catch (e: InterruptedException) { throw e
                } catch (e: Exception) {
                    received = before
                    if (++attempt >= 3) throw e
                    Thread.sleep(600L * attempt)
                }
            }
        }

        m.init?.let { val d = piece(it); write(d, 0, d.size); written += d.size }
        m.segs.forEachIndexed { i, s ->
            val d = piece(s)
            write(d, 0, d.size); written += d.size
            tick(written, written * m.segs.size / (i + 1))
        }
        return mimeOfStream(m)
    }

    /** What can be saved from each link found on the page: files as they are, streams by quality. */
    fun options(cands: List<Cand>, page: String): List<Opt> {
        val out = ArrayList<Opt>()
        for (c in cands.take(6)) {
            if (c.kind == "file") { out.add(Opt("Video file" + if (c.size > 0) " · ${human(c.size)}" else "", c, c.url, false)); continue }
            if (c.kind != "hls") continue
            runCatching {
                val t = String(Net.bytes(c.url, c, page))
                if (isMaster(t)) {
                    variants(t, c.url).sortedWith(compareByDescending<Variant> { hardwareOk(it.codecs) }.thenByDescending { it.height }.thenByDescending { it.bandwidth }).take(6).forEach { v ->
                        val q = if (v.height > 0) "${v.height}p" else "Stream"
                        val rate = if (v.bandwidth > 0) " · %.1f Mbps".format(v.bandwidth / 1_000_000.0) else ""
                        out.add(Opt("$q$rate" + (if (v.noSound) " · no sound" else "") + (if (hardwareOk(v.codecs)) "" else " · may be slow on this phone"), c, v.url, true))
                    }
                } else {
                    val m = media(t, c.url)
                    if (!m.live) out.add(Opt("Stream" + if (m.durSec > 0) " · ${(m.durSec / 60).toInt()} min" else "", c, c.url, true))
                }
            }
        }
        return out.distinctBy { it.url }
    }

    /** Puts playlists that list every quality (master playlists) first; those that only list pieces come after. */
    fun order(cands: List<Cand>, page: String): List<Cand> {
        if (cands.count { it.kind == "hls" } < 2) return cands
        val masters = cands.filter { c -> c.kind == "hls" && runCatching { isMaster(String(Net.bytes(c.url, c, page))) }.getOrDefault(false) }.toSet()
        return cands.sortedBy { c -> when { c in masters -> 0; c.kind == "hls" -> 1; c.kind == "dash" -> 2; else -> 3 } }
    }
}

object Files {
    fun mimeOf(url: String, given: String?): String {
        val g = given?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (g.startsWith("video/") || g.startsWith("audio/")) return g
        return when (url.substringBefore('?').substringAfterLast('.').lowercase()) {
            "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "ogg", "opus" -> "audio/ogg"; "flac" -> "audio/flac"
            "webm" -> "video/webm"; "mkv" -> "video/x-matroska"; "mov" -> "video/quicktime"
            else -> "video/mp4"
        }
    }

    fun download(url: String, c: Cand, page: String, write: (ByteArray, Int, Int) -> Unit,
                 cancelled: () -> Boolean, tick: (Long, Long) -> Unit): String {
        val con = Net.open(url, c, page)
        try {
            Net.ok(con)
            val total = con.contentLengthLong
            var done = 0L
            con.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    if (cancelled()) throw InterruptedException()
                    val n = input.read(buf); if (n < 0) break
                    write(buf, 0, n); done += n; tick(done, total)
                }
            }
            return mimeOf(url, con.contentType)
        } finally { con.disconnect() }
    }
}
