package me.anasrizz.wisp

import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** Rebuilds a new APK from the installed one. The format is written by .github/tools/patch.py. */
object Patch {
    fun apply(old: File, patch: InputStream, out: File) {
        val input = DataInputStream(GZIPInputStream(patch).buffered())
        val magic = ByteArray(4).also { input.readFully(it) }
        require(magic.decodeToString() == "YZP1") { "Unknown patch" }
        val size = input.readLong()
        val expected = ByteArray(32).also { input.readFully(it) }
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var written = 0L
        RandomAccessFile(old, "r").use { source ->
            out.outputStream().buffered().use { target ->
                fun move(length: Int, read: (ByteArray, Int) -> Unit) {
                    var left = length
                    while (left > 0) {
                        val count = minOf(left, buffer.size)
                        read(buffer, count)
                        target.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        written += count
                        left -= count
                    }
                }
                while (true) {
                    when (input.readByte().toInt()) {
                        0 -> break
                        1 -> {
                            source.seek(input.readLong())
                            move(input.readInt()) { b, n -> source.readFully(b, 0, n) }
                        }
                        2 -> move(input.readInt()) { b, n -> input.readFully(b, 0, n) }
                        else -> error("Damaged patch")
                    }
                }
            }
        }
        require(written == size && digest.digest().contentEquals(expected)) { "Patched file does not match" }
    }
}
