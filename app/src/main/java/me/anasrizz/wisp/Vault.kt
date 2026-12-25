package me.anasrizz.wisp

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted storage for media the user chooses to keep. Each file has its own random AES-256 key. That key is
 * wrapped by a hardware-backed Android Keystore key that can only be used within 60 seconds of the user
 * confirming their screen lock. Files are split into 64 KB AES-GCM chunks so they can be played and seeked
 * without ever writing a decrypted copy to disk. Keys exist in memory only while the vault is open.
 */
object Vault {
    private const val ALIAS = "wisp_vault"
    private const val CHUNK = 64 * 1024
    private const val TAG = 16
    private val MAGIC = byteArrayOf('W'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte(), 0)
    private const val HEADER = 4 + 12 + 48 + 8

    class Entry(val id: String, val file: File, val key: SecretKey, val prefix: ByteArray, val dataEnd: Long,
        val size: Long, val title: String, val mime: String, val page: String = "", val disk: Long = 0L)

    private val unlocked = HashMap<String, Entry>()

    /** Preview picture and details of a saved file. Kept in memory only and forgotten when the vault locks. */
    class Info(val thumb: Bitmap?, val durationMs: Long, val width: Int, val height: Int)
    private val infos = java.util.concurrent.ConcurrentHashMap<String, Info>()
    fun info(id: String): Info? = infos[id]

    /** True while a saved video is open in the player. Phones have very few video decoders, so previews wait their turn. */
    @Volatile var playing = false

    fun dir(context: Context) = File(context.filesDir, "vault").apply { mkdirs() }

    /** Forgets every key. Called whenever the app is left, wiped or idle. */
    fun lock() { unlocked.clear(); infos.clear() }

    fun entry(id: String) = unlocked[id]

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setUserAuthenticationRequired(true).setUserAuthenticationValidityDurationSeconds(60).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    private fun iv(prefix: ByteArray, index: Int) = ByteBuffer.allocate(12).put(prefix).putInt(index).array()

    private fun aes(mode: Int, key: SecretKey, iv: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(128, iv)) }

    class Writer internal constructor(private val file: File, private val key: ByteArray, private val prefix: ByteArray, header: ByteArray) {
        private val out = file.outputStream().buffered().also { it.write(header) }
        private val k = SecretKeySpec(key, "AES")
        private val buf = ByteArray(CHUNK)
        private var fill = 0
        private var chunk = 0
        var size = 0L
            private set

        fun write(b: ByteArray, off: Int, len: Int) {
            var o = off; var left = len
            while (left > 0) {
                val n = minOf(left, CHUNK - fill)
                System.arraycopy(b, o, buf, fill, n); fill += n; o += n; left -= n; size += n
                if (fill == CHUNK) flush()
            }
        }
        private fun flush() {
            if (fill == 0) return
            out.write(aes(Cipher.ENCRYPT_MODE, k, iv(prefix, chunk++)).doFinal(buf, 0, fill)); fill = 0
        }
        fun finish(title: String, mime: String, page: String = "") {
            flush()
            val meta = JSONObject().put("title", title).put("mime", mime).put("size", size).put("page", page).toString().toByteArray()
            val enc = aes(Cipher.ENCRYPT_MODE, k, iv(prefix, -1)).doFinal(meta)
            out.write(enc); out.write(ByteBuffer.allocate(4).putInt(enc.size).array()); out.close()
        }
        fun abort() { runCatching { out.close() }; file.delete() }
    }

    /** Needs the screen lock confirmed within the last 60 seconds. */
    fun begin(context: Context): Writer {
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val prefix = ByteArray(8).also { SecureRandom().nextBytes(it) }
        val wrap = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, masterKey()) }
        val wrapped = wrap.doFinal(key)
        val header = ByteBuffer.allocate(HEADER).put(MAGIC).put(wrap.iv).put(wrapped).put(prefix).array()
        return Writer(File(dir(context), java.util.UUID.randomUUID().toString() + ".wv"), key, prefix, header)
    }

    /** Needs the screen lock confirmed within the last 60 seconds. Unlocks every file and returns them. */
    fun unlock(context: Context): List<Entry> {
        unlocked.clear()
        val master = masterKey()
        for (f in dir(context).listFiles { x -> x.name.endsWith(".wv") }.orEmpty()) {
            runCatching {
                RandomAccessFile(f, "r").use { r ->
                    val head = ByteArray(HEADER).also { r.readFully(it) }
                    require(head.copyOfRange(0, 4).contentEquals(MAGIC))
                    val wrapIv = head.copyOfRange(4, 16); val wrapped = head.copyOfRange(16, 64); val prefix = head.copyOfRange(64, 72)
                    val key = SecretKeySpec(aes(Cipher.DECRYPT_MODE, master, wrapIv).doFinal(wrapped), "AES")
                    val total = r.length()
                    r.seek(total - 4); val flen = r.readInt()
                    val enc = ByteArray(flen).also { r.seek(total - 4 - flen); r.readFully(it) }
                    val meta = JSONObject(String(aes(Cipher.DECRYPT_MODE, key, iv(prefix, -1)).doFinal(enc)))
                    val e = Entry(f.name.removeSuffix(".wv"), f, key, prefix, total - 4 - flen, meta.getLong("size"),
                        meta.optString("title", "Video"), meta.optString("mime"), meta.optString("page"), total)
                    unlocked[e.id] = e
                }
            }
        }
        return unlocked.values.sortedBy { it.title.lowercase() }
    }

    fun delete(e: Entry) { unlocked.remove(e.id); infos.remove(e.id); e.file.delete() }
    fun deleteAll(context: Context) { unlocked.clear(); infos.clear(); dir(context).listFiles()?.forEach { it.delete() } }
    fun uri(e: Entry): Uri = Uri.parse("wispvault://${e.id}")

    private fun chunkAt(en: Entry, raf: RandomAccessFile, index: Int): ByteArray {
        val start = HEADER + index.toLong() * (CHUNK + TAG)
        val plainLen = minOf(CHUNK.toLong(), en.size - index.toLong() * CHUNK).toInt()
        val enc = ByteArray(plainLen + TAG)
        raf.seek(start); raf.readFully(enc)
        return aes(Cipher.DECRYPT_MODE, en.key, iv(en.prefix, index)).doFinal(enc)
    }

    /** Lets Android read a frame and the length straight from the encrypted file. Decrypts in memory only. */
    private class Reader(private val en: Entry) : MediaDataSource() {
        private val raf = RandomAccessFile(en.file, "r")
        private var cached = -1
        private var plain = ByteArray(0)

        @Synchronized override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= en.size) return -1
            var pos = position; var o = offset
            var left = minOf(size.toLong(), en.size - position).toInt(); var got = 0
            while (left > 0) {
                val index = (pos / CHUNK).toInt()
                if (index != cached) { plain = chunkAt(en, raf, index); cached = index }
                val inChunk = (pos % CHUNK).toInt()
                val n = minOf(left, plain.size - inChunk)
                System.arraycopy(plain, inChunk, buffer, o, n)
                pos += n; o += n; left -= n; got += n
            }
            return got
        }
        override fun getSize() = en.size
        override fun close() { runCatching { raf.close() }; plain = ByteArray(0); cached = -1 }
    }

    /** Preview picture, length and resolution. Slow, so call it off the main thread. */
    fun loadInfo(e: Entry): Info {
        infos[e.id]?.let { return it }
        var waited = 0
        while (playing && waited++ < 40) Thread.sleep(150)
        if (playing) return Info(null, 0, 0, 0) // still playing: try again next time, don't remember this
        val r = MediaMetadataRetriever()
        val src = Reader(e)
        var info = Info(null, 0, 0, 0)
        try {
            r.setDataSource(src)
            fun meta(k: Int) = r.extractMetadata(k)?.toLongOrNull() ?: 0L
            val dur = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)
            var w = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            var h = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            val rot = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt()
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            var bmp: Bitmap? = null
            if (w > 0) {
                bmp = r.getFrameAtTime(minOf(dur / 8, 5000L) * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: r.getFrameAtTime(0)
                if (bmp != null && bmp.width > 480) bmp = Bitmap.createScaledBitmap(bmp, 480, maxOf(1, bmp.height * 480 / bmp.width), true)
            }
            info = Info(bmp, dur, w, h)
        } catch (e: Exception) {
        } finally {
            runCatching { r.release() }; src.close()
        }
        infos[e.id] = info
        return info
    }

    /** Reads and decrypts on demand, so nothing decrypted is ever written to disk. */
    class Source : BaseDataSource(false) {
        private var raf: RandomAccessFile? = null
        private var e: Entry? = null
        private var uri: Uri? = null
        private var pos = 0L
        private var left = 0L
        private var cached = -1
        private var plain = ByteArray(0)

        override fun open(spec: DataSpec): Long {
            transferInitializing(spec)
            uri = spec.uri
            val en = unlocked[spec.uri.host] ?: throw java.io.IOException("Vault is locked")
            e = en; raf = RandomAccessFile(en.file, "r")
            pos = spec.position
            left = if (spec.length == C.LENGTH_UNSET.toLong()) en.size - pos else minOf(spec.length, en.size - pos)
            transferStarted(spec)
            return left
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (left <= 0) return C.RESULT_END_OF_INPUT
            val en = e!!
            val index = (pos / CHUNK).toInt()
            if (index != cached) { plain = chunkAt(en, raf!!, index); cached = index }
            val inChunk = (pos % CHUNK).toInt()
            val n = minOf(len.toLong(), left, (plain.size - inChunk).toLong()).toInt()
            System.arraycopy(plain, inChunk, b, off, n)
            pos += n; left -= n
            bytesTransferred(n)
            return n
        }

        override fun getUri() = uri
        override fun close() {
            runCatching { raf?.close() }; raf = null
            if (e != null) { e = null; transferEnded() }
            plain = ByteArray(0); cached = -1
        }
        companion object { val factory = DataSource.Factory { Source() } }
    }
}
