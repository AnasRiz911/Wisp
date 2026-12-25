package me.anasrizz.wisp

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle

/**
 * The only thing Wisp ever puts on the clipboard is a link you tap "Copy" for. Wisp never looks at what is on the clipboard.
 * The copy is marked sensitive (Android hides the preview) and is removed again after 30 seconds, unless you copied something else meanwhile.
 */
object Clip {
    private val main = Handler(Looper.getMainLooper())
    private var clear: Runnable? = null
    private var watcher: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var ours = false

    fun copy(context: Context, text: String) {
        val cm = context.applicationContext.getSystemService(ClipboardManager::class.java)
        stop(cm)
        val clip = ClipData.newPlainText("", text)
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        // Watch first, so the change we cause ourselves is told apart from a later copy made by someone else.
        val l = ClipboardManager.OnPrimaryClipChangedListener { if (ours) ours = false else stop(cm) }
        watcher = l; cm.addPrimaryClipChangedListener(l)
        ours = true
        cm.setPrimaryClip(clip)
        val r = Runnable {
            stop(cm)
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
        }
        clear = r; main.postDelayed(r, 30_000)
    }

    private fun stop(cm: ClipboardManager) {
        clear?.let { main.removeCallbacks(it) }; clear = null
        watcher?.let { cm.removePrimaryClipChangedListener(it) }; watcher = null
        ours = false
    }
}
