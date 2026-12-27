// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Notification
import android.app.NotificationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import app.chronotif.core.AlertClock
import app.chronotif.core.Attention
import app.chronotif.core.Kind
import app.chronotif.core.Level
import app.chronotif.core.MessageStamp
import app.chronotif.core.Meta

class Entry(
    val sbn: StatusBarNotification,
    var ranking: Ranking,
    override val alertTime: Long,
    override val arrivesInNew: Boolean = false,
    /** What [seen] was for the post this one replaces. */
    private val seenBefore: Map<MessageStamp, Int> = emptyMap(),
) : Meta {
    val key: String get() = sbn.key
    val n: Notification get() = sbn.notification
    val pkg: String get() = sbn.packageName
    /** One app for one user. */
    val appId = "${sbn.packageName}|${sbn.user.hashCode()}"
    override val kind = Content.kind(sbn)
    /** Read from the messages when first asked for, rather than on every post. */
    override val onlyOwn by lazy { Content.onlyOwn(sbn.notification) }
    val clearable: Boolean get() = sbn.isClearable
    /**
     * Every message this chat has listed so far, with how often at most, read ones its app dropped
     * since included: [NotifStore] tells a new message from one listed again by it. Worked out once
     * the chat is posted again or cleared; the newest [SEEN_KEPT] are kept.
     */
    internal val seen: Map<MessageStamp, Int> by lazy {
        val all = HashMap(seenBefore)
        for ((message, count) in Content.incomingStamps(sbn.notification)) all.merge(message, count, ::maxOf)
        if (all.size <= SEEN_KEPT) all
        else all.entries.sortedByDescending { it.key.time }.take(SEEN_KEPT).associate { it.key to it.value }
    }
    val isSummary get() = n.flags and Notification.FLAG_GROUP_SUMMARY != 0
    /**
     * Includes the system's auto-grouping, so its empty summaries can be hidden too. Android can group
     * a notification after it was posted, and then only the ranking says so, not [sbn].
     */
    val groupId: String? get() = ranking.overrideGroupKey ?: if (sbn.isGroup) sbn.groupKey else null
    /** The app's channel; a conversation's own channel counts as the channel it was split from. */
    val channelId: String get() = ranking.channel?.let { it.parentChannelId ?: it.id } ?: n.channelId ?: ""
    /** Unknown for a conversation's own channel, whose name is the conversation's. */
    val channelName: String? get() = ranking.channel?.takeIf { it.parentChannelId == null }?.name?.toString()
    /** A made-up notification Chronotif draws itself, as the Tutorial does: never Android's, so nothing acts on it there. */
    val isSample: Boolean get() = pkg.startsWith(SAMPLE_PREFIX)

    companion object {
        /** The package prefix of made-up notifications. */
        const val SAMPLE_PREFIX = "app.chronotif.sample."
        private const val SEEN_KEPT = 200
    }
}

/**
 * In-memory mirror of the active notifications, fed by [ListenerService].
 * Everything runs on the main thread (listener callbacks are delivered there).
 * The entries live only in memory; [put] keeps when each app last notified and when a refreshed
 * notification really arrived, and reads returning snoozes, through [Prefs], and remembers the channels it sees in [SeenChannels].
 */
object NotifStore {
    private val entries = LinkedHashMap<String, Entry>()
    /** Message cards swiped away, by notification key. Android can't remove one message, so only we hide it. */
    private val hidden = HashMap<String, MutableSet<String>>()
    /** Each notification whose Mark as read, Archive or Delete button Chronotif pressed, by key ([pressed]). */
    private val presses = HashMap<String, Press>()
    /** Notifications the app posted again after such a press: its confirmation, hidden until it goes (ADR 0080). */
    private val confirming = HashSet<String>()
    /** Notifications whose card was swiped or cleared away, by key, until Android takes them away ([hideUntilGone]). */
    private val swiped = HashMap<String, Swiped>()
    private val clock = AlertClock()
    private val listeners = ArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val notify = Runnable { listeners.toList().forEach { it() } }

    var connected = false
        private set

    fun get(key: String): Entry? = entries[key]

    /**
     * A press at [at], which counts the time the phone sleeps, on a notification whose latest incoming message was [message], which
     * had [buttons] and said [signature]; both null when it was gone already.
     */
    private class Press(val at: Long, val message: MessageStamp?, val buttons: List<Notification.Action>?, val signature: Int?)

    /** How long after a press the app's repost of that notification counts as its confirmation. */
    const val CONFIRMATION_MS = 10_000L

    /**
     * Chronotif pressed [key]'s Mark as read, Archive or Delete button. Gmail answers by posting the
     * same notification again as "Marked as read" with Undo, then removes it a few seconds later. A
     * repost within [CONFIRMATION_MS] of the press is hidden everywhere until then (ADR 0080), even
     * one the app first cancelled. The timer stops while the phone sleeps, so [put] checks the time
     * itself. A confirmation still there after it is cancelled in Android (ADR
     * 0100); any other repost shows again. A repost with a new incoming message, with other words and
     * the notification's own buttons, or in a chat's place, such as a missed call, is a real arrival
     * and shows.
     */
    fun pressed(key: String) {
        val was = entries[key]?.n
        val press = Press(SystemClock.elapsedRealtime(), was?.let(Content::incomingMessage), was?.actions?.asList(), was?.let(Content::signature))
        presses[key] = press
        main.postDelayed({
            if (presses[key] !== press) return@postDelayed
            presses -= key
            if (!confirming.remove(key)) return@postDelayed
            val e = entries[key] ?: return@postDelayed
            if (e.clearable && isConfirmation(e.n, press)) {
                // Left up by the app: it goes, and only shows if Android won't take it away.
                hideUntilGone(e, 900)
                Act.dismiss(e)
                return@postDelayed
            }
            // Shown now: it counts as the app notifying, as any other post does.
            noteNotified(e)
            changed()
        }, CONFIRMATION_MS)
    }

    /**
     * Whether [n], a repost of the notification pressed in [press], is taken for the app's answer: it
     * lists no messages and has none of the buttons that notification had. A mail has them. This can't
     * tell an answer from anything else without buttons that the app posts under the same key.
     */
    private fun isConfirmation(n: Notification, press: Press): Boolean =
        press.buttons != null && Content.incomingMessage(n) == null && !keepsButton(n, press)

    private fun keepsButton(n: Notification, press: Press): Boolean =
        press.buttons.orEmpty().any { AppButtons.same(n, it) != null }

    /**
     * A notification as it was swiped away: its newest incoming message, or what it said when it has
     * none. [cleared] are its messages when it was cleared, and [seen] all it had shown by then
     * ([Entry.seen]), null when what the swipe did can't be undone. Hidden for as long as it's the one in
     * [swiped] ([holds]).
     */
    class Swiped internal constructor(
        val key: String,
        internal val message: MessageStamp?,
        internal val signature: Int,
        internal val cleared: Set<String>,
        internal val seen: Map<MessageStamp, Int>?,
    )

    /**
     * [e]'s card was swiped or cleared away: it's hidden everywhere, the counts included, while
     * Android or the app takes it away, which WhatsApp does a few seconds after Mark as read. Still
     * there after [waitMs], it shows again. Reposts that only refresh it, such as a player's progress,
     * stay hidden; one that brings something new ([news]), such as a new message, shows at once.
     * With [cleared], only the new messages then show, not the ones that were cleared. [untouched] is
     * for a swipe whose action still waits (ADR 0105): all of the chat shows again. Returns what
     * hides it, for [holds], or null when it wasn't hidden.
     */
    fun hideUntilGone(e: Entry, waitMs: Long, cleared: Boolean = false, untouched: Boolean = false): Swiped? {
        val now = entries[e.key] ?: return null
        swiped.remove(e.key)?.let(main::removeCallbacksAndMessages)
        val s = Swiped(e.key, Content.incomingMessage(e.n), Content.signature(e.n),
            if (cleared) Content.incomingIds(e.n).toSet() else emptySet(), if (cleared || untouched) e.seen else null)
        // Posted again during the swipe: the user never saw what's there now.
        if (now !== e && news(now.n, s, arrived = now.alertTime > e.alertTime, alerted = alerts(now, since = e))) {
            hideCleared(e.key, s)
            return null
        }
        swiped[e.key] = s
        // The lists and counts look again once it's due, whatever is open by then.
        main.postAtTime({ if (swiped.remove(e.key) != null) changed() }, s, SystemClock.uptimeMillis() + waitMs)
        changed()
        return s
    }

    /** [key] got a new message after it was cleared: the ones cleared stay away. */
    private fun hideCleared(key: String, s: Swiped) {
        if (s.cleared.isNotEmpty()) hidden.getOrPut(key) { HashSet() } += s.cleared
    }

    /** Undoes the [hideUntilGone] that gave [s], and [hideMessage] for [messages] of [key]. */
    fun showAgain(key: String, s: Swiped?, messages: Set<String>) {
        if (s != null && holds(s)) {
            swiped.remove(key)
            main.removeCallbacksAndMessages(s)
            // Asked for back, so a button pressed on it before the clear no longer hides it either.
            presses -= key
            confirming -= key
        }
        hidden[key]?.let { if (it.removeAll(messages) && it.isEmpty()) hidden.remove(key) }
        changed()
    }

    /** Whether [key]'s card is hidden by [hideUntilGone] now. */
    fun isHiding(key: String): Boolean = key in swiped && key in entries

    /** Whether [s] still hides its card: nothing new came for it, and nothing else was done with it since. */
    fun holds(s: Swiped): Boolean = swiped[s.key] === s && s.key in entries

    /**
     * Whether [n] brings something [s] didn't show: a newer incoming message, for a notification
     * without messages other words, or anything that [arrived] by [AlertClock], such as the same
     * words alerting again (ADR 0086). While the swipe can be undone every message it hadn't shown yet counts,
     * one that reached the phone late included. A player's or a download's progress, or a chat posted
     * again without its read message, isn't.
     */
    private fun news(n: Notification, s: Swiped, arrived: Boolean, alerted: Boolean): Boolean {
        val message = Content.incomingMessage(n)
        val was = s.message
        // Something else took the chat's place, such as a missed call.
        if (message == null && was != null) return !Content.isChat(n)
        if (s.seen != null) {
            val listed = Content.incomingStamps(n, activeOnly = true)
            if (listed.isNotEmpty()) return listed.any { (m, count) -> count > (s.seen[m] ?: 0) }
        }
        // A chat app that gives no message times: alerting again is all that tells the same words sent twice.
        if (message != null && message.time == 0L && s.cleared.isEmpty() && alerted) return true
        if (arrived || was == null && message != null) return true
        if (message == null || was == null) return Content.signature(n) != s.signature
        return newer(message, was)
    }

    private fun newer(message: MessageStamp, was: MessageStamp) =
        message.time > was.time || message.time == was.time && message.signature != was.signature

    /** Whether [e] was posted after [since], in its place, and Android alerted for it again (ADR 0086). */
    private fun alerts(e: Entry, since: Entry): Boolean = e.sbn.postTime > since.sbn.postTime &&
        e.ranking.importance >= NotificationManager.IMPORTANCE_DEFAULT && e.n.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0

    fun hiddenMessages(key: String): Set<String> = hidden[key].orEmpty()

    fun hideMessage(key: String, messageId: String) {
        if (hidden.getOrPut(key) { HashSet() }.add(messageId)) changed()
    }

    /**
     * What the UI shows: group summaries with children, suspended apps, DND-hidden ones, Excluded
     * apps and channels (ADR 0032) and an app's confirmation of a pressed button ([pressed]) drop
     * out. [includeExcluded] is only for safety checks, such as not covering an Excluded app's alarm.
     */
    fun visible(includeExcluded: Boolean = false): List<Entry> {
        val groupsWithChildren = HashSet<String>()
        for (e in entries.values) if (!e.isSummary) e.groupId?.let(groupsWithChildren::add)
        return entries.values.filter { e ->
            !DemoMode.hides(e.pkg) &&
                !e.ranking.isSuspended &&
                e.ranking.suppressedVisualEffects and
                android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST == 0 &&
                !(e.isSummary && e.groupId in groupsWithChildren) &&
                e.key !in confirming &&
                !isHiding(e.key) &&
                (includeExcluded || Prefs.levelOf(e).level != Level.EXCLUDED)
        }
    }

    /**
     * The clearable summaries of [gone]'s group when no other notification is left in it. An
     * Excluded app's or channel's is left alone, as clearing never touches those (ADR 0032).
     */
    fun emptiedSummaries(gone: Entry): List<Entry> {
        val group = gone.groupId ?: return emptyList()
        val left = entries.values.filter { it.groupId == group && it.key != gone.key }
        return if (gone.isSummary || left.any { !it.isSummary }) emptyList()
            else left.filter { it.clearable && Prefs.levelOf(it).level != Level.EXCLUDED }
    }

    /**
     * [gone] left its group. When that was the app's answer to a button Chronotif pressed ([pressed])
     * and only the group's summary is left, the summary would show as one more card until the app
     * takes it away too. It's hidden for what is left of [CONFIRMATION_MS], then cancelled (ADR 0104).
     */
    private fun hideLeftSummary(gone: Entry) {
        val press = presses[gone.key] ?: return
        val left = press.at + CONFIRMATION_MS - SystemClock.elapsedRealtime()
        if (left <= 0) return
        for (summary in emptiedSummaries(gone)) {
            // Longer than the wait, so it doesn't show while Android takes it away.
            val hidden = hideUntilGone(summary, left + 900) ?: continue
            main.postDelayed({ if (holds(hidden)) get(hidden.key)?.let(Act::dismiss) }, left)
        }
    }

    /**
     * Whether cancelling [e] would take along notifications not in [going]: Android cancels a group
     * with its summary, so one that arrived just before would go unseen.
     */
    fun takesOthers(e: Entry, going: Set<String>): Boolean = e.isSummary && e.groupId != null &&
        entries.values.any { !it.isSummary && it.groupId == e.groupId && it.key !in going }

    /** How many notifications show something in New ([showsNew]): the edge handle's and the tile's count. */
    fun newCount(): Int = handleCounts(withPending = false).new

    /** The edge handle's New and Pending counts, from one pass over what shows. */
    class HandleCounts(val new: Int, val pending: Int)

    /**
     * How many notifications show something New ([newCount]) and, with [withPending], how many are
     * Pending ([isPending]) at [now]. Pending is left at 0 without it, saving a look at each pin.
     */
    fun handleCounts(withPending: Boolean, now: Long = System.currentTimeMillis()): HandleCounts {
        val lastCheck = Prefs.lastCheck
        var new = 0
        var pending = 0
        for (e in visible()) {
            if (showsNew(e, lastCheck)) new++
            if (withPending && isPending(e, now)) pending++
        }
        return HandleCounts(new, pending)
    }

    /**
     * Whether [e] waits to be cleared (ADR 0055): a notification in Priority, New or Earlier that shows
     * anything, one per conversation. Running work, Media players and calls don't, since the user
     * can't clear them, nor does a Pinned card, kept on purpose.
     */
    fun isPending(e: Entry, now: Long): Boolean =
        e.kind == Kind.NOTIFICATION && Prefs.pinnedUntil(e.key) <= now && showsAnything(e)

    /**
     * Whether [e] shows something that arrived since the last check ([Attention.showsNew]), New or
     * Priority: a conversation whose new messages were all swiped away doesn't, even with older ones left.
     */
    fun showsNew(e: Entry, lastCheck: Long): Boolean {
        val level = Prefs.levelOf(e)
        if (!Attention.isNew(e, lastCheck, level)) return false
        // Nothing swiped away: a New notification always shows its newest message.
        val h = hidden[e.key] ?: return true
        return Attention.showsNew(e, lastCheck, Content.incoming(e.n), time = { it.time }, hidden = { it.id in h }, level = level)
    }

    /** Whether [e] shows anything at all: not a conversation whose every message was swiped away. */
    fun showsAnything(e: Entry): Boolean {
        val h = hidden[e.key] ?: return true
        val ids = Content.incomingIds(e.n)
        return ids.isEmpty() || !h.containsAll(ids)
    }

    /**
     * Starts over with [active], the notifications showing now, or null when Android wouldn't say.
     * One stamped ahead of the clock, which was set back since, arrives now when it came after the
     * last check, and just before it when it was checked.
     */
    fun connect(active: Array<StatusBarNotification>?, map: RankingMap) {
        connected = true
        flushRefreshed()
        entries.clear()
        forgetPresses()
        active?.let { all -> hidden.keys.retainAll(all.map { it.key }.toSet()) }
        clock.clear(System.currentTimeMillis(), Prefs.refreshed)
        val now = System.currentTimeMillis()
        val seen = Prefs.lastCheck
        Prefs.clockSetBack(now)
        active?.sortedBy { it.postTime }?.forEach { put(it, map, if (it.postTime > seen) now else now - 1) }
        // Without a list, nothing says these notifications are gone.
        if (active != null) {
            Prefs.forgetOpened(entries.keys)
            Prefs.forgetPins(entries.keys)
        }
        changed()
    }

    /** Whether the clock was set back past a notification's arrival or the last check. */
    fun aheadOfClock(now: Long = System.currentTimeMillis()): Boolean =
        Prefs.aheadOf(now) || entries.values.any { it.alertTime > now }

    fun disconnect() {
        connected = false
        flushRefreshed()
        entries.clear()
        forgetPresses()
        hidden.clear()
        clock.clear()
        changed()
    }

    fun post(sbn: StatusBarNotification, map: RankingMap) {
        put(sbn, map)
        UndoClear.posted(sbn.key)
        changed()
    }

    fun remove(key: String, map: RankingMap?) {
        val gone = entries.remove(key)
        hidden.remove(key)
        swiped.remove(key)?.let(main::removeCallbacksAndMessages)
        // The press stays until its time is up: an app may cancel first and then post its confirmation.
        confirming.remove(key)
        clock.onRemoved(key)
        if (Prefs.openedAt(key) != 0L) Prefs.forgetOpened(entries.keys)
        // A snoozed card keeps its pin for when it comes back.
        if (Prefs.pinnedUntil(key) != 0L) Prefs.forgetPins(entries.keys)
        map?.let(::rerank)
        gone?.let(::hideLeftSummary)
        changed()
    }

    fun rank(map: RankingMap) {
        rerank(map)
        changed()
    }

    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    /**
     * Coalesces bursts (apps often post several notifications at once) into one UI update. The queued
     * update itself is the only record that one is pending, so a dropped queue can't leave updates stuck.
     */
    fun changed() {
        if (main.hasCallbacks(notify)) return
        main.post(notify)
    }

    /** Demo mode: forgets everything it hides, so nothing can draw a real notification. */
    fun dropDemoHidden() {
        entries.values.removeAll { DemoMode.hides(it.pkg) }
        changed()
    }

    private fun forgetPresses() {
        presses.clear()
        confirming.clear()
        swiped.values.forEach(main::removeCallbacksAndMessages)
        swiped.clear()
    }

    private fun put(sbn: StatusBarNotification, map: RankingMap, latest: Long = Long.MAX_VALUE) {
        if (DemoMode.hides(sbn.packageName)) return
        val n = sbn.notification
        presses[sbn.key]?.let { press ->
            val message = Content.incomingMessage(n)
            // Without its newest message, only the older ones are left: still its answer to the press.
            val answers = message == null || press.message != null && !newer(message, press.message)
            val late = SystemClock.elapsedRealtime() - press.at > CONFIRMATION_MS
            // A chat keeps its buttons when it's posted again without its read messages, so they say nothing there.
            val another = message == null && if (press.message != null) !Content.isChat(n)
                else keepsButton(n, press) && Content.signature(n) != press.signature
            if (!late && !another && answers) confirming += sbn.key
            else {
                // A new message, another mail or a missed call, or too long after the press: that's no confirmation.
                presses -= sbn.key
                confirming -= sbn.key
            }
        }
        val live = Content.kind(sbn) != Kind.NOTIFICATION
        val quiet = n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 || live
        // Back from a snooze: Android reposts it with its old post time, but it arrives now.
        val returned = Prefs.unsnooze(sbn.key)
        val postTime = if (returned) maxOf(sbn.postTime, System.currentTimeMillis()) else minOf(sbn.postTime, latest)
        val ranking = rankingOf(sbn.key, map)
        val alertTime = clock.onPosted(sbn.key, postTime, Content.signature(n), quiet,
            conversation = !live && Content.isConversation(n),
            message = Content.incomingMessage(n), returned = returned,
            alerting = ranking.importance >= NotificationManager.IMPORTANCE_DEFAULT)
        val last = entries.remove(sbn.key)
        val e = Entry(sbn, ranking, alertTime, arrivesInNew(sbn, alertTime), last?.seen.orEmpty())
        swiped[sbn.key]?.let {
            if (!news(n, it, arrived = last != null && alertTime > last.alertTime, alerted = last != null && alerts(e, since = last))) return@let
            swiped.remove(sbn.key)
            main.removeCallbacksAndMessages(it)
            hideCleared(sbn.key, it)
        }
        entries[sbn.key] = e
        // An app's confirmation may be posted outside the group its notification was in.
        if (last != null && last.groupId != e.groupId) hideLeftSummary(last)
        SeenChannels.note(e)
        if (e.key !in confirming) noteNotified(e)
        if (e.kind == Kind.NOTIFICATION && alertTime < postTime && !main.hasCallbacks(saveRefreshed)) {
            main.postDelayed(saveRefreshed, SAVE_REFRESHED_MS)
        }
    }

    /** Some apps refresh every second, so refreshes are saved together, at most this often. */
    private const val SAVE_REFRESHED_MS = 10_000L

    /** Keeps the arrival times of refreshed notifications, so a checked one stays in Earlier after a restart. */
    private val saveRefreshed = Runnable {
        val refreshed = clock.refreshed().filterKeys { entries[it]?.kind == Kind.NOTIFICATION }
        if (refreshed != Prefs.refreshed) Prefs.refreshed = refreshed
    }

    private fun flushRefreshed() {
        if (!main.hasCallbacks(saveRefreshed)) return
        main.removeCallbacks(saveRefreshed)
        saveRefreshed.run()
    }

    /**
     * Whether [sbn] is Running work Android itself posted (Android System or System UI, such as USB
     * debugging) that arrived after this rule came in, so it shows in New at its time (ADR 0090).
     * Android's warning that Chronotif draws over other apps isn't news: the user turned that on.
     */
    private fun arrivesInNew(sbn: StatusBarNotification, alertTime: Long): Boolean =
        Content.kind(sbn) == Kind.RUNNING &&
            sbn.packageName in SYSTEM_PACKAGES &&
            sbn.tag != OWN_OVERLAY_WARNING &&
            alertTime > Prefs.runningInNewSince

    /** Android System and System UI: Android's own notifications, the same on every phone. */
    private val SYSTEM_PACKAGES = setOf("android", "com.android.systemui")

    /** The tag of Android's "displaying over other apps" warning for this build of Chronotif. */
    private const val OWN_OVERLAY_WARNING = "com.android.server.wm.AlertWindowNotification - ${BuildConfig.APPLICATION_ID}"

    /** Search suggests the apps that notified most recently; calls, players, Running and Chronotif itself aren't suggestions. */
    private fun noteNotified(e: Entry) {
        if (e.kind == Kind.NOTIFICATION && e.pkg != BuildConfig.APPLICATION_ID) Prefs.notified(e.appId, e.alertTime)
    }

    private fun rerank(map: RankingMap) {
        for (e in entries.values) {
            e.ranking = rankingOf(e.key, map)
            SeenChannels.note(e)
        }
    }

    private fun rankingOf(key: String, map: RankingMap) = Ranking().also { map.getRanking(key, it) }
}
