// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.util.LruCache
import android.widget.Toast
import app.chronotif.Content
import app.chronotif.Entry
import app.chronotif.Lane
import app.chronotif.R
import app.chronotif.core.Kind
import app.chronotif.core.OneTimeCode

/** Copy code: a one-time code found in what a card shows, and copying it (ADR 0096). */
object CopyCode {
    internal val lane = Lane("chronotif-codes")
    private const val SENSITIVE = "android.content.extra.IS_SENSITIVE"
    /** What was found in a card's words, "" for no code. Kept in memory only, and used on the main thread. */
    private val found = LruCache<String, String>(100)

    /**
     * Hands [show] the code in [c], or null. Straight away when these words were read before; otherwise
     * null now, and once more from the main thread if reading them finds a code.
     */
    fun find(e: Entry, c: Content, show: (String?) -> Unit) {
        val text = if (c.redacted || e.kind != Kind.NOTIFICATION) null else text(c)
        val known = text?.let(found::get)
        show(known?.ifEmpty { null })
        if (text == null || known != null) return
        lane.run({ OneTimeCode.find(text).orEmpty() }) {
            found.put(text, it)
            if (it.isNotEmpty()) show(it)
        }
    }

    /**
     * A chat's latest incoming message, since an older one's code has been replaced and a code in the
     * user's Own reply is one they sent; otherwise the title too, because mail often has "Your code"
     * there and the number below. Null when it holds no digits.
     */
    private fun text(c: Content): String? {
        val text = if (c.messages.isNotEmpty()) (c.messages.lastOrNull { it.incoming } ?: return null).line.toString()
        else "${c.title}\n${c.bigText ?: c.text ?: ""}"
        return text.takeIf { t -> t.any(Char::isDigit) }
    }

    /** Copies [code], marked sensitive, and says so. */
    fun copy(context: Context, code: String) {
        copySensitive(context, context.getString(R.string.copy_code_label), code)
        // Android 13 shows its own confirmation.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.search_copied, Toast.LENGTH_SHORT).show()
    }

    /** Copies [text] marked sensitive, which hides it in the clipboard preview of Android 13 and later. */
    fun copySensitive(context: Context, label: String, text: String) {
        val clip = ClipData.newPlainText(label, text)
        // Android 13 made this name a constant; its guidance is to set it by name below that too, where
        // keyboards and clipboard apps read it.
        clip.description.extras = PersistableBundle().apply { putBoolean(SENSITIVE, true) }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }
}
