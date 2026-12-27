// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import app.chronotif.core.SwipeAction

/**
 * The last clear, while it can still be undone (ADR 0099). Android can't bring back a notification
 * it cancelled, so a clear hides its cards at once and Android is asked to cancel them only when
 * the Undo time is up, the Panel or lock-screen view closes, or the next clear begins. The keys
 * waiting are also kept in [Prefs], so a clear cut short by Chronotif's process ending is finished
 * once the listener connects again ([resume]). A notification that got something new since is no
 * longer the clear's, whatever happens to it next. Used on the main thread.
 *
 * A swipe's Mark as read, Archive or Snooze waits the same way, as a [Later] (ADR 0105). Those
 * aren't kept in [Prefs]: cut short, nothing was done yet and the card is simply still there.
 */
object UndoClear {
    /** What a swipe set to something else than Clear still has to do to [e], which [run] gets as it is by then. */
    class Later(val e: Entry, val run: (Entry) -> Unit)

    /** A clear of [count] cards, or another swipe action on them, still undoable. */
    class Offer internal constructor(
        val count: Int,
        /** What was done to all of them, or null for a stack whose cards didn't all get the same. */
        val done: SwipeAction?,
        /** What to run instead of cancelling, by key. */
        internal val later: Map<String, (Entry) -> Unit>,
        /** What hides each notification, by key. */
        internal val hides: Map<String, NotifStore.Swiped>,
        /** The messages this clear hid, by notification key. */
        internal val messages: Map<String, Set<String>>,
        internal val cancel: (List<Entry>) -> Unit,
    ) {
        /** The notifications still to be dealt with, as they are now. */
        internal fun left(): List<Entry> = hides.values.filter(NotifStore::holds).mapNotNull { NotifStore.get(it.key) }

        /** The messages Undo would show again: none in a card that was swiped away since. */
        internal fun backIn(key: String): Set<String> =
            if (NotifStore.isHiding(key) && hides[key]?.let(NotifStore::holds) != true) emptySet() else messages[key].orEmpty()
    }

    private var current: Offer? = null
    private val main = Handler(Looper.getMainLooper())
    private val timeUp = Runnable { finish() }

    /** What Undo would bring back now: null once the apps took it all away, or posted something new in its place. */
    val offer: Offer? get() = current?.takeIf { o ->
        // A summary with a new notification in its group wouldn't show.
        o.left().any { !NotifStore.takesOthers(it, o.hides.keys) } ||
            o.messages.keys.any { NotifStore.hiddenMessages(it).any(o.backIn(it)::contains) }
    }

    /** Whether [key]'s card or some of its messages would come back with Undo. */
    fun holds(key: String): Boolean = current?.let { key in it.hides || key in it.messages } == true

    /**
     * Hides [entries]' cards and [messages] (by notification key) for [undoMs], then has [cancel]
     * take away the notifications still hidden. One that got something new meanwhile shows it and
     * stays. [later] is hidden the same way, and each one still hidden is run instead; a new
     * message in one brings back all of its card, since nothing was done to it. Finishes the clear before it.
     */
    fun start(
        entries: List<Entry>, messages: Map<String, Set<String>>, count: Int, undoMs: Long,
        later: List<Later> = emptyList(), done: SwipeAction? = SwipeAction.CLEAR, cancel: (List<Entry>) -> Unit,
    ) {
        finish()
        val clearable = entries.filter { it.clearable }
        // A cleared chat's messages count as cleared even if a new one brings the chat back.
        val said = messages + clearable.associate { it.key to messages[it.key].orEmpty() + Content.incomingIds(it.n) }
        val hiding = said.mapValues { (key, ids) -> ids - NotifStore.hiddenMessages(key) }.filterValues { it.isNotEmpty() }
        for ((key, ids) in messages) ids.forEach { NotifStore.hideMessage(key, it) }
        // Longer than the Undo time, so its end is always [finish]'s.
        val hides = clearable.mapNotNull { NotifStore.hideUntilGone(it, undoMs + GONE_MS, cleared = true) } +
            later.mapNotNull { NotifStore.hideUntilGone(it.e, undoMs + GONE_MS, untouched = true) }
        current = Offer(count, done, later.associate { it.e.key to it.run }, hides.associateBy { it.key }, hiding, cancel).also(::keep)
        main.postDelayed(timeUp, undoMs)
    }

    /** [key] was posted again: a silent refresh is still to be cancelled after a restart, news isn't. */
    fun posted(key: String) {
        current?.takeIf { key in it.hides }?.let(::keep)
    }

    private fun keep(o: Offer) {
        Prefs.clearing = o.left().filter { it.key !in o.later }.mapTo(HashSet()) { mark(it.sbn) }
    }

    /** Brings back what the last clear took. */
    fun undo() {
        val o = current ?: return
        current = null
        main.removeCallbacks(timeUp)
        Prefs.clearing = emptySet()
        val back = (o.hides.keys + o.messages.keys).associateWith(o::backIn)
        for ((key, ids) in back) NotifStore.showAgain(key, o.hides[key], ids)
    }

    /** Ends the chance to undo: the notifications go for good, and what waited is done. */
    fun finish() {
        val o = current ?: return
        current = null
        main.removeCallbacks(timeUp)
        val (waiting, left) = o.left().partition { it.key in o.later }
        // Hidden from now, not from the clear: this may run late, after the main thread was busy.
        left.forEach { NotifStore.hideUntilGone(it, GONE_MS, cleared = true) }
        if (left.isNotEmpty()) o.cancel(left)
        // Not on a summary with a new notification in its group: that one would be marked or snoozed unseen.
        waiting.filterNot { NotifStore.takesOthers(it, o.hides.keys) }.forEach { o.later.getValue(it.key)(it) }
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
