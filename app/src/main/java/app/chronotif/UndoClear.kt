// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification

/**
 * The last clear, while it can still be undone (ADR 0099). Android can't bring back a notification
 * it cancelled, so a clear hides its cards at once and Android is asked to cancel them only when
 * the Undo time is up, the Panel or lock-screen view closes, or the next clear begins. The keys
 * waiting are also kept in [Prefs], so a clear cut short by Chronotif's process ending is finished
 * once the listener connects again ([resume]). Used on the main thread.
 */
object UndoClear {
    /** A clear of [count] cards, still undoable. */
    class Offer internal constructor(
        val count: Int,
        /** The notifications to cancel. */
        internal val keys: Set<String>,
        /** The messages this clear hid, by notification key. */
        internal val messages: Map<String, Set<String>>,
        internal val cancel: (List<Entry>) -> Unit,
    )

    private var current: Offer? = null
    private val main = Handler(Looper.getMainLooper())
    private val timeUp = Runnable { finish() }

    /** What Undo would bring back now: null once the apps took it all away, or posted something new in its place. */
    val offer: Offer? get() = current?.takeIf { o ->
        o.keys.any(NotifStore::isHiding) || o.messages.any { (key, ids) -> NotifStore.hiddenMessages(key).any(ids::contains) }
    }

    /** Whether [key]'s card or some of its messages would come back with Undo. */
    fun holds(key: String): Boolean = current?.let { key in it.keys || key in it.messages } == true

    /**
     * Hides [entries]' cards and [messages] (by notification key) for [undoMs], then has [cancel]
     * take away the notifications still hidden. One that got something new meanwhile shows it and
     * stays. Finishes the clear before it.
     */
    fun start(entries: List<Entry>, messages: Map<String, Set<String>>, count: Int, undoMs: Long, cancel: (List<Entry>) -> Unit) {
        finish()
        val clearable = entries.filter { it.clearable }
        // A cleared chat's messages count as cleared even if a new one brings the chat back.
        val said = messages + clearable.associate { it.key to messages[it.key].orEmpty() + Content.incomingIds(it.n) }
        val hiding = said.mapValues { (key, ids) -> ids - NotifStore.hiddenMessages(key) }.filterValues { it.isNotEmpty() }
        for ((key, ids) in messages) ids.forEach { NotifStore.hideMessage(key, it) }
        // Longer than the Undo time, so the card stays hidden while Android then takes it away.
        for (e in clearable) NotifStore.hideUntilGone(e, undoMs + GONE_MS, cleared = true)
        val keys = clearable.map { it.key }.filterTo(LinkedHashSet(), NotifStore::isHiding)
        current = Offer(count, keys, hiding, cancel)
        Prefs.clearing = keys.mapNotNull(NotifStore::get).mapTo(HashSet()) { mark(it.sbn) }
        main.postDelayed(timeUp, undoMs)
    }

    /** Brings back what the last clear took. */
    fun undo() {
        val o = current ?: return
        current = null
        main.removeCallbacks(timeUp)
        Prefs.clearing = emptySet()
        for (key in o.keys + o.messages.keys) NotifStore.showAgain(key, o.messages[key].orEmpty())
    }

    /** Ends the chance to undo: the notifications go for good. */
    fun finish() {
        val o = current ?: return
        current = null
        main.removeCallbacks(timeUp)
        val left = o.keys.filter(NotifStore::isHiding).mapNotNull(NotifStore::get)
        if (left.isNotEmpty()) o.cancel(left)
        Prefs.clearing = emptySet()
        NotifStore.changed()
    }

    /** The listener is gone, so nothing can be cancelled now: [resume] does it once it's back. */
    fun disconnected() {
        current = null
        main.removeCallbacks(timeUp)
    }

    /**
     * Finishes a clear that was cut short, now that [active] is what Android holds. A notification
     * posted again since is left alone, as it may say something new.
     */
    fun resume(active: Array<StatusBarNotification>?, cancel: (List<Entry>) -> Unit = Act::dismissAll) {
        val waiting = Prefs.clearing
        if (waiting.isEmpty() || active == null) return
        val left = active.filter { mark(it) in waiting }.mapNotNull { NotifStore.get(it.key) }
        left.forEach { NotifStore.hideUntilGone(it, GONE_MS) }
        if (left.isNotEmpty()) cancel(left)
        Prefs.clearing = emptySet()
    }

    private fun mark(sbn: StatusBarNotification) = "${sbn.postTime}\t${sbn.key}"

    /** How long Android may take to report a cancelled notification gone. */
    private const val GONE_MS = 900L
}
