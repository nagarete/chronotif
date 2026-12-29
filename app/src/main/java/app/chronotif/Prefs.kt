// SPDX-License-Identifier: GPL-3.0-or-later

// The delegate operators are inlined to keep a KProperty per setting out of start-up, not for speed.
@file:Suppress("NOTHING_TO_INLINE")

package app.chronotif

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import app.chronotif.core.AppLevel
import app.chronotif.core.Appearance
import app.chronotif.core.HandleCount
import app.chronotif.core.Attention
import app.chronotif.core.Level
import app.chronotif.core.AlertClock
import app.chronotif.core.CardSize
import app.chronotif.core.LockClock
import kotlin.reflect.KProperty

/**
 * What's kept across restarts: the settings (App levels among them), the last-check watermark, when
 * apps last notified, when refreshed notifications arrived, snoozes, pins, open times, a clear
 * waiting for its Undo time, currency rates, and Usage data waiting to be sent.
 */
object Prefs {
    const val SHAPE_TAB = 0
    const val SHAPE_HALF_SMALL = 1
    const val SHAPE_HALF_LARGE = 2
    const val SHAPE_CIRCLE = 3
    /** A thin line in a wider, unseen touch area. */
    const val SHAPE_LINE = 4
    /** A rounded square with a ring inside, sitting whole just inside the edge. */
    const val SHAPE_BUTTON = 5
    const val COLOUR_GREY = 0
    const val COLOUR_WHITE = 1
    const val COLOUR_BLACK = 2
    /** The edge handle's usual colour made with the colour picker: [handleColourRgb] (ADR 0067). */
    const val COLOUR_CUSTOM = 3
    const val NEW_ACCENT = 0
    const val NEW_BLUE = 1
    const val NEW_GREEN = 2
    const val NEW_ORANGE = 3
    const val NEW_RED = 4
    const val NEW_PURPLE = 5
    /** The handle keeps its usual colour when something is New. */
    const val NEW_UNCHANGED = 6
    /** A colour made with the colour picker: [handleNewRgb] or [handlePendingRgb] (ADR 0067). */
    const val NEW_CUSTOM = 7
    /** The edge handle's Subtle style. */
    const val LOOK_FROSTED = 0
    /** The edge handle's Bold style. */
    const val LOOK_SOLID = 1
    /** The edge handle shows no count. */
    const val COUNT_OFF = 0
    /** The edge handle shows the New count. */
    const val COUNT_NEW = 1
    /** The edge handle shows the New count while anything is New, else the Pending count (ADR 0055). */
    const val COUNT_ALL = 2
    const val LOCK_OFF = 0
    const val LOCK_WHEN_NEW = 1
    const val LOCK_ALWAYS = 2

    /** The settings: the only file Android backs up (ADR 0030), named in `res/xml/backup_rules.xml` and `data_extraction_rules.xml`. */
    internal const val SETTINGS_FILE = "chronotif"
    private lateinit var sp: SharedPreferences

    /**
     * What belongs to this phone or comes from its notifications, never backed up (ADR 0030). A new
     * key goes here unless it's something the user chose.
     */
    internal const val STATE_FILE = "chronotif_state"
    private lateinit var state: SharedPreferences

    // A setting that is one saved value: its key, what it is until it's set, and whether it belongs to
    // this phone only ([state]). The operators are inlined into each property, so a read is one call
    // to the store and nothing is allocated.
    private class Flag(val key: String, val unset: Boolean, val onPhone: Boolean = false)
    private class Whole(val key: String, val unset: Int, val onPhone: Boolean = false)
    private class Moment(val key: String, val unset: Long, val onPhone: Boolean = false)
    private class Fraction(val key: String, val unset: Float, val onPhone: Boolean = false)
    private class Text(val key: String, val onPhone: Boolean = false)

    private fun at(onPhone: Boolean) = if (onPhone) state else sp

    private inline operator fun Flag.getValue(o: Any?, p: KProperty<*>): Boolean = at(onPhone).getBoolean(key, unset)
    private inline operator fun Flag.setValue(o: Any?, p: KProperty<*>, v: Boolean) = at(onPhone).edit().putBoolean(key, v).apply()
    private inline operator fun Whole.getValue(o: Any?, p: KProperty<*>): Int = at(onPhone).getInt(key, unset)
    private inline operator fun Whole.setValue(o: Any?, p: KProperty<*>, v: Int) = at(onPhone).edit().putInt(key, v).apply()
    private inline operator fun Moment.getValue(o: Any?, p: KProperty<*>): Long = at(onPhone).getLong(key, unset)
    private inline operator fun Moment.setValue(o: Any?, p: KProperty<*>, v: Long) = at(onPhone).edit().putLong(key, v).apply()
    private inline operator fun Fraction.getValue(o: Any?, p: KProperty<*>): Float = at(onPhone).getFloat(key, unset)
    private inline operator fun Fraction.setValue(o: Any?, p: KProperty<*>, v: Float) = at(onPhone).edit().putFloat(key, v).apply()
    private inline operator fun Text.getValue(o: Any?, p: KProperty<*>): String? = at(onPhone).getString(key, null)
    private inline operator fun Text.setValue(o: Any?, p: KProperty<*>, v: String?) = at(onPhone).edit().putString(key, v).apply()

    fun init(context: Context) {
        // Here rather than in App, because tests set up Prefs without App and read the version too.
        AppVersion.init(context)
        sp = context.applicationContext.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
        state = context.applicationContext.getSharedPreferences(STATE_FILE, Context.MODE_PRIVATE)
        notifiedMemo = null
        levels = null
        channels = null
        pins = null
        opened = null
        if (notifiedDirty) main.removeCallbacks(notifiedWrite)
        notifiedDirty = false
        // Asked at most once, and before the first marker is written, which would make a new install look old.
        val old = lazy(LazyThreadSafetyMode.NONE) { existingInstall() }
        keepOldDefaults(old)
        keepOldGestures(old)
        keepOldHold(old)
        keepOldOpacity(old)
        keepOldLook(old)
        splitCountFromLook()
        countFromSwitch()
        moveStateOut()
        // A fit made before the phone's model was saved with it was made on this phone.
        if (sp.contains(FINGERPRINT_TOP) && !sp.contains(FINGERPRINT_MODEL)) {
            sp.edit().putString(FINGERPRINT_MODEL, Build.MODEL).apply()
        }
        if (!state.contains(RUNNING_IN_NEW)) state.edit().putLong(RUNNING_IN_NEW, System.currentTimeMillis()).apply()
        // Starts the Support sheet's quiet first week from the first run of a version that has it.
        if (!sp.contains(SUPPORT_SINCE)) sp.edit().putLong(SUPPORT_SINCE, System.currentTimeMillis()).apply()
    }

    /**
     * Runs once per install, told by [marker]: an [old] one has [keep] write the defaults it had.
     * [old] is a package lookup, so it's only asked while a marker is missing.
     */
    private inline fun once(marker: String, old: Lazy<Boolean>, keep: (SharedPreferences.Editor) -> Unit) {
        if (sp.getBoolean(marker, false)) return
        val edit = sp.edit()
        if (old.value) keep(edit)
        edit.putBoolean(marker, true).apply()
    }

    /**
     * Two defaults changed in 0.2.7: the lock-screen view shows whenever there are notifications,
     * and Search's currency rates are on (ADR 0015). An install from before keeps what it had: its
     * first start after the update writes the old default into each of these it never set. A new
     * install, with nothing saved yet, gets the new ones. Runs once.
     */
    private fun keepOldDefaults(old: Lazy<Boolean>) = once(DEFAULTS_SETTLED, old) { edit ->
        if (!sp.contains("lock_mode")) edit.putInt("lock_mode", LOCK_WHEN_NEW)
        if (!sp.contains("currency_rates")) edit.putBoolean("currency_rates", false)
    }

    private const val DEFAULTS_SETTLED = "defaults_0_2_7"

    /** Updated from an older version, or with settings already saved (a restored backup, say). */
    private fun existingInstall() = !AppVersion.fresh || sp.all.isNotEmpty()

    /**
     * The edge handle's defaults changed in 0.3.3 (ADR 0024): tap and swipe inward open Search and
     * hold was Sleep until ADR 0107. An install from before keeps the map it had, written into each gesture it
     * never set, so nobody's handle changes under their finger. Runs once.
     */
    private fun keepOldGestures(old: Lazy<Boolean>) = once(GESTURES_SETTLED, old) { edit ->
        for (g in app.chronotif.core.HandleGesture.entries) {
            if (!sp.contains("handle_gesture_${g.key}")) edit.putString("handle_gesture_${g.key}", g.before.key)
        }
    }

    private const val GESTURES_SETTLED = "defaults_0_3_3"

    /**
     * On a new install a hold on the edge handle only moves it (ADR 0107). An install from before
     * keeps Sleep if it never set Hold; one from before 0.3.3 has its own from [keepOldGestures],
     * which runs first. Runs once.
     */
    private fun keepOldHold(old: Lazy<Boolean>) = once(HOLD_SETTLED, old) { edit ->
        val key = "handle_gesture_${app.chronotif.core.HandleGesture.HOLD.key}"
        if (!sp.contains(key)) edit.putString(key, app.chronotif.core.HandleAction.SLEEP.key)
    }

    private const val HOLD_SETTLED = "defaults_hold_none"

    /**
     * A new install's edge handle starts faint, at [HANDLE_OPACITY_NEW]. An install from before
     * keeps the full-strength handle it had until the user moves the slider. Runs once.
     */
    private fun keepOldOpacity(old: Lazy<Boolean>) = once(OPACITY_SETTLED, old) { edit ->
        if (!sp.contains("handle_opacity")) edit.putInt("handle_opacity", HANDLE_OPACITY_MAX)
    }

    private const val OPACITY_SETTLED = "defaults_handle_opacity"

    /**
     * A new install starts with the Blue accent and the Button handle (ADR 0084). An install from
     * before keeps the wallpaper's accent and the small half circle it had, written into each it
     * never set, so nobody's look changes on an update. Runs once.
     */
    private fun keepOldLook(old: Lazy<Boolean>) = once(LOOK_SETTLED, old) { edit ->
        if (!sp.contains("appearance_accent")) edit.putString("appearance_accent", Appearance.Accent.WALLPAPER.key)
        if (!sp.contains("handle_shape")) edit.putInt("handle_shape", SHAPE_HALF_SMALL)
    }

    private const val LOOK_SETTLED = "defaults_blue_button"

    /**
     * Before 0.3.5 the count was a third handle style, Subtle with count, saved as 2 in
     * handle_look. It is now Subtle with Count on New (ADR 0045), so the handle looks the same.
     */
    private fun splitCountFromLook() {
        if (sp.getInt("handle_look", LOOK_FROSTED) != 2) return
        sp.edit().putInt("handle_look", LOOK_FROSTED).putInt("handle_count_mode", COUNT_NEW).apply()
    }

    /**
     * Show count was a switch, saved as handle_count; Count is now Off, New or All (ADR 0055). On
     * becomes New, so the handle looks the same.
     */
    private fun countFromSwitch() {
        if (!sp.contains("handle_count")) return
        val on = sp.getBoolean("handle_count", false)
        sp.edit().putInt("handle_count_mode", if (on) COUNT_NEW else COUNT_OFF).remove("handle_count").apply()
    }

    /** What the settings file also held before [STATE_FILE] was split from it. */
    private val MOVED_OUT = listOf(
        "last_check", "snoozed", "pins", "opened", "last_notified", "clearing",
        "exchange_rates", "exchange_rates_at", "wider_rates", "wider_rates_at", "live_rates", "live_rates_at",
        "qr_tile_added", "superpowers_tile_added", "search_tile_added", "tutorial_place",
        "update_failed_version", "update_available", "update_offered", "update_daily_at",
        "update_outcome", "update_outcome_code", "update_outcome_manual",
        "running_in_new_since", "first_open",
        "usage_id", "usage_day", "usage_counts", "usage_speeds", "usage_crashes", "usage_batch", "usage_exits_seen",
        "usage_on_pending", "usage_setup_since", "usage_steps", "usage_steps_sent",
    )

    /**
     * Moves [MOVED_OUT] into its own file, once, on the first start after the update. Written to
     * disk before anything is removed, so a stop in between loses nothing; the mark goes with the
     * copies, so a second try only finishes the removal and never puts an old value back.
     */
    @android.annotation.SuppressLint("ApplySharedPref")
    private fun moveStateOut() {
        val left = MOVED_OUT.filter(sp::contains)
        if (left.isEmpty()) return
        if (!state.getBoolean(STATE_MOVED, false)) {
            val all = sp.all
            val copy = state.edit().putBoolean(STATE_MOVED, true).putBoolean("definitions_asked", definitions)
            for (key in left) when (val v = all[key]) {
                is Boolean -> copy.putBoolean(key, v)
                is Int -> copy.putInt(key, v)
                is Long -> copy.putLong(key, v)
                is String -> copy.putString(key, v)
                is Set<*> -> copy.putStringSet(key, v.mapTo(HashSet()) { it as String })
            }
            if (!copy.commit()) return
        }
        val edit = sp.edit()
        left.forEach(edit::remove)
        edit.commit()
    }

    private const val STATE_MOVED = "moved_from_settings"

    /** Wall-clock time up to which the user has seen notifications. */
    val lastCheck: Long get() = state.getLong("last_check", 0L)

    fun markChecked(seenUpTo: Long) {
        // Nothing seen can be later than now; a list drawn before the clock was set back may say so.
        val next = Attention.advance(lastCheck, minOf(seenUpTo, System.currentTimeMillis()))
        if (next != lastCheck) {
            state.edit().putLong("last_check", next).apply()
            NotifStore.changed()
        }
    }

    /** Whether something New is measured from is later than [now], as after the clock was set back. */
    fun aheadOf(now: Long): Boolean = lastCheck > now || runningInNewSince > now ||
        appLevels.values.any { it.since > now } || channelLevels.values.any { it.since > now }

    /**
     * After the clock was set back to [now], moves the last check and the times levels were set to
     * just before it: ahead of the clock they would keep everything out of New until it caught up.
     */
    fun clockSetBack(now: Long) {
        if (!aheadOf(now)) return
        val before = now - 1
        state.edit().putLong("last_check", minOf(lastCheck, before)).putLong(RUNNING_IN_NEW, minOf(runningInNewSince, before)).apply()
        if (appLevels.values.any { it.since > now }) keepLevels(appLevels.mapValues { (_, l) -> AppLevel(l.level, minOf(l.since, before)) })
        if (channelLevels.values.any { it.since > now }) keepChannels(channelLevels.mapValues { (_, c) -> ChannelLevel(c.level, minOf(c.since, before)) })
    }

    private const val SEP = '\u001F'

    /**
     * What the user made each app, by [Entry.appId] (ADR 0031), with when. An app that isn't here is
     * Normal. Kept as "appId␟LEVEL␟since" strings, read once and then cached.
     */
    val appLevels: Map<String, AppLevel>
        get() = levels ?: sp.getStringSet("app_levels", null).orEmpty().mapNotNull { s ->
            val (id, level, since) = s.split(SEP).takeIf { it.size == 3 } ?: return@mapNotNull null
            val l = runCatching { Level.valueOf(level) }.getOrNull() ?: return@mapNotNull null
            id to AppLevel(l, since.toLongOrNull() ?: 0L)
        }.toMap().also { levels = it }
    private var levels: Map<String, AppLevel>? = null

    fun appLevel(appId: String): AppLevel = appLevels[appId] ?: AppLevel.NORMAL

    /**
     * A channel's own level, or with a null [level] one following its app's, split no earlier than
     * [since] so that changing it back to its app's level brings nothing checked back up.
     */
    class ChannelLevel(val level: Level?, val since: Long)

    /** By "appId␟channelId". A channel that isn't here follows its app. */
    val channelLevels: Map<String, ChannelLevel>
        get() = channels ?: sp.getStringSet("channel_levels", null).orEmpty().mapNotNull { s ->
            val parts = s.split(SEP).takeIf { it.size == 4 } ?: return@mapNotNull null
            val l = if (parts[2] == "") null else runCatching { Level.valueOf(parts[2]) }.getOrNull() ?: return@mapNotNull null
            "${parts[0]}$SEP${parts[1]}" to ChannelLevel(l, parts[3].toLongOrNull() ?: 0L)
        }.toMap().also { channels = it }
    private var channels: Map<String, ChannelLevel>? = null

    /** The level [channelId] was given itself, or null while it follows its app. */
    fun channelLevel(appId: String, channelId: String): Level? = channelLevels[channelKey(appId, channelId)]?.level

    /**
     * What a notification on [channelId] is: its channel's own level, or its app's. An Excluded app
     * leaves all its channels out, whatever they were given, and they keep it for when it comes back.
     */
    fun levelOf(appId: String, channelId: String): AppLevel {
        val app = appLevel(appId)
        if (app.level == Level.EXCLUDED) return app
        val ch = channelLevels[channelKey(appId, channelId)] ?: return app
        return if (ch.level == null) AppLevel(app.level, maxOf(app.since, ch.since)) else AppLevel(ch.level, ch.since)
    }

    fun levelOf(e: Entry): AppLevel = levelOf(e.appId, e.channelId)

    /** Makes [appId] a [level] app now, moving its cards as [Attention.relevel] says. */
    fun setAppLevel(appId: String, level: Level, now: Long = System.currentTimeMillis()) {
        val from = appLevel(appId)
        val next = Attention.relevel(from, level, lastCheck, now)
        // A Normal app's own split matters only until the next check passes it.
        val kept = (appLevels + (appId to next)).filter { (_, l) -> l.level != Level.NORMAL || l.since > lastCheck }
        keepLevels(kept)
        // Excluding counts as a check of every channel's cards, those with a level of their own too
        // (ADR 0031); following channels take it from the app's split.
        if (level == Level.EXCLUDED && from.level != Level.EXCLUDED) {
            val prefix = channelKey(appId, "")
            val all = channelLevels
            if (all.any { (k, c) -> k.startsWith(prefix) && c.level != null }) keepChannels(all.mapValues { (k, c) ->
                if (k.startsWith(prefix) && c.level != null) ChannelLevel(c.level, maxOf(c.since, now)) else c
            })
        }
        NotifStore.changed()
    }

    private fun keepLevels(all: Map<String, AppLevel>) {
        levels = all
        sp.edit().putStringSet("app_levels", all.entries.map { (id, l) -> "$id$SEP${l.level}$SEP${l.since}" }.toSet()).apply()
    }

    /** Gives [channelId] its own [level] now, or with null makes it follow its app again. */
    fun setChannelLevel(appId: String, channelId: String, level: Level?, now: Long = System.currentTimeMillis()) {
        val key = channelKey(appId, channelId)
        val app = appLevel(appId)
        val next = Attention.relevel(levelOf(appId, channelId), level ?: app.level, lastCheck, now)
        val all = channelLevels.toMutableMap()
        // Following its app with nothing to hold back, a channel needs no entry.
        if (level == null && next.since <= app.since) all.remove(key) else all[key] = ChannelLevel(level, next.since)
        keepChannels(all)
        NotifStore.changed()
    }

    private fun keepChannels(all: Map<String, ChannelLevel>) {
        channels = all
        sp.edit().putStringSet("channel_levels", all.entries.map { (k, c) ->
            "$k$SEP${c.level?.name.orEmpty()}$SEP${c.since}"
        }.toSet()).apply()
    }

    private fun channelKey(appId: String, channelId: String) = "$appId$SEP$channelId"

    /** Priority time limit choices, in hours; 0 is Never. */
    val PRIORITY_LIMITS = listOf(4, 24, 72, 0)

    /** How long a Priority app's card may stay in Priority unopened, in hours; 0 is Never (ADR 0031). */
    var priorityLimitHours: Int
        get() = sp.getInt("priority_limit_hours", 24)
        set(v) {
            sp.edit().putInt("priority_limit_hours", v).apply()
            NotifStore.changed()
        }

    val priorityLimit: Long get() = priorityLimitHours.let { if (it == 0) Attention.NO_LIMIT else it * 3_600_000L }

    /** The end of a pin that lasts until the card is unpinned. */
    const val PIN_FOREVER = Long.MAX_VALUE

    /**
     * Pinned cards, as "until<TAB>key", kept across restarts (ADR 0031). Forgotten once the
     * notification is gone, unless it's only snoozed.
     */
    private fun pinTimes(): Map<String, Long> = pins ?: readTimes("pins").also { pins = it }
    private var pins: Map<String, Long>? = null

    fun pinnedUntil(key: String): Long = pinTimes()[key] ?: 0L

    fun pin(key: String, until: Long) = keepPins(pinTimes() + (key to until))

    fun unpin(key: String) {
        if (key in pinTimes()) keepPins(pinTimes() - key)
    }

    /** Forgets pins on notifications not in [active] and not snoozed, and pins that have ended. */
    fun forgetPins(active: Set<String>, now: Long = System.currentTimeMillis()) {
        val all = pinTimes()
        if (all.isEmpty()) return
        val snoozed = snoozes().mapTo(HashSet()) { it.substringAfter('\t') }
        val kept = all.filter { (k, until) -> until > now && (k in active || k in snoozed) }
        if (kept.size != all.size) keepPins(kept)
    }

    private fun keepPins(all: Map<String, Long>) {
        pins = all
        writeTimes("pins", all)
    }

    /**
     * When each notification was last opened from Chronotif, as "time<TAB>key", kept across restarts:
     * a Priority card stays up until it's opened (ADR 0031). Forgotten once the notification is gone.
     */
    private fun openedTimes(): Map<String, Long> = opened ?: readTimes("opened").also { opened = it }
    private var opened: Map<String, Long>? = null

    fun openedAt(key: String): Long = openedTimes()[key] ?: 0L

    fun markOpened(key: String, at: Long = System.currentTimeMillis()) = keepOpened(openedTimes() + (key to at))

    /** Forgets every notification not in [active]. */
    fun forgetOpened(active: Set<String>) {
        val all = openedTimes()
        if (all.keys.any { it !in active }) keepOpened(all.filterKeys { it in active })
    }

    private fun keepOpened(all: Map<String, Long>) {
        opened = all
        writeTimes("opened", all)
    }

    /** Refreshed notifications' post and arrival times by key ([AlertClock.refreshed]), as "arrival<TAB>post<TAB>key". */
    var refreshed: Map<String, AlertClock.Refreshed>
        get() = state.getStringSet("refreshed", null).orEmpty().mapNotNull { s ->
            val (arrival, post, key) = s.split('\t', limit = 3).takeIf { it.size == 3 } ?: return@mapNotNull null
            key to AlertClock.Refreshed(post.toLongOrNull() ?: return@mapNotNull null, arrival.toLongOrNull() ?: return@mapNotNull null)
        }.toMap()
        set(all) = state.edit().putStringSet("refreshed", all.map { (k, r) -> "${r.alertTime}\t${r.postTime}\t$k" }.toSet()).apply()

    /** A notification key to a time, kept as "time<TAB>key" strings under [name]. */
    private fun readTimes(name: String): Map<String, Long> = state.getStringSet(name, null).orEmpty().mapNotNull { s ->
        s.substringBefore('\t').toLongOrNull()?.let { s.substringAfter('\t') to it }
    }.toMap()

    private fun writeTimes(name: String, all: Map<String, Long>) {
        state.edit().putStringSet(name, all.entries.map { (k, t) -> "$t\t$k" }.toSet()).apply()
        NotifStore.changed()
    }

    /** Off stops Chronotif in the background, the listener and update checks included (ADR 0075); its settings are kept. */
    var enabled by Flag("enabled", true)

    /** One app's one-message chats from different people fold into one App stack; off, each chat stands alone (ADR 0049). */
    var stackChats by Flag("stack_chats", true)

    /**
     * The Held order (ADR 0068): while the Panel is open or the lock-screen view awake, a clear
     * leaves the other cards where they were until the next open or wake sorts again.
     */
    var keepOrder by Flag("keep_order", true)

    /** Swipe actions (ADR 0069): off, a swipe either way clears; on, [swipeLeft] and [swipeRight] say what it does. */
    var swipeActions by Flag("swipe_actions", false)

    var swipeLeft: app.chronotif.core.SwipeAction
        get() = app.chronotif.core.SwipeAction.of(sp.getString("swipe_left", null))
        set(v) = sp.edit().putString("swipe_left", v.key).apply()

    var swipeRight: app.chronotif.core.SwipeAction
        get() = app.chronotif.core.SwipeAction.of(sp.getString("swipe_right", null))
        set(v) = sp.edit().putString("swipe_right", v.key).apply()

    /** How long a swipe set to Snooze snoozes for: one of the Preview's own lengths or [swipeSnoozeMinutes], 1 hour unless changed. */
    var swipeSnooze: app.chronotif.core.SnoozeFor
        get() = sp.getString("swipe_snooze", null)
            ?.let { k -> app.chronotif.core.SnoozeFor.entries.firstOrNull { it.name == k } } ?: app.chronotif.core.SnoozeFor.HOUR_1
        set(v) = sp.edit().putString("swipe_snooze", v.name).apply()

    /** The Custom Snooze length in minutes (ADR 0094), kept while another length is picked. */
    var swipeSnoozeMinutes: Int
        get() = app.chronotif.core.Snooze.custom(sp.getInt("swipe_snooze_minutes", app.chronotif.core.Snooze.CUSTOM_START))
        set(v) = sp.edit().putInt("swipe_snooze_minutes", app.chronotif.core.Snooze.custom(v)).apply()

    /** Swiping a card sideways clears it; off, cards clear from their Preview or a section's Clear. */
    var swipeToClear by Flag("swipe_to_clear", true)

    /**
     * Notifications snoozed from Chronotif, as "until<TAB>key", kept across restarts: when Android
     * posts one again it has come back from its snooze and counts as New (ADR 0010).
     */
    private fun snoozes(): Set<String> = state.getStringSet("snoozed", null).orEmpty()

    fun snoozed(key: String, until: Long) {
        val kept = snoozes().filterNot { it.substringAfter('\t') == key } + "$until\t$key"
        state.edit().putStringSet("snoozed", kept.toSet()).apply()
    }

    /**
     * Whether [key] was snoozed, forgetting it. A snooze whose notification the app removed in the
     * meantime never comes back; it's dropped a day after it would have.
     */
    fun unsnooze(key: String, now: Long = System.currentTimeMillis()): Boolean {
        val all = snoozes()
        if (all.isEmpty()) return false
        var found = false
        val kept = all.filter { s ->
            val k = s.substringAfter('\t')
            val until = s.substringBefore('\t').toLongOrNull() ?: 0L
            if (k == key) found = true
            k != key && until + 86_400_000L > now
        }.toSet()
        if (kept != all) state.edit().putStringSet("snoozed", kept).apply()
        return found
    }

    /**
     * Notifications cleared but not yet cancelled in Android, as "post time<TAB>key", while the
     * clear can be undone (ADR 0099).
     */
    var clearing: Set<String>
        get() = state.getStringSet("clearing", null).orEmpty()
        set(v) = if (v.isEmpty()) state.edit().remove("clearing").apply() else state.edit().putStringSet("clearing", v).apply()

    /** The status-bar swipe; it also needs Chronotif's accessibility service turned on. */
    var statusSwipeEnabled by Flag("status_swipe_enabled", true)

    var handleEnabled by Flag("handle_enabled", true)

    var handleRight by Flag("handle_right", true)

    /** Vertical position of the handle as a fraction of screen height. */
    var handleY by Fraction("handle_y", 0.22f)

    /** What's new: the release notes already shown, as [app.chronotif.core.WhatsNew.key]s; null before any. */
    var whatsNewSeen: Set<String>?
        get() = sp.getStringSet("whats_new_seen", null)
        set(v) = sp.edit().putStringSet("whats_new_seen", v).apply()

    /** What's new: the version code last looked at, so the notes are read once per update. */
    var whatsNewCode by Moment("whats_new_code", 0L)

    private const val SUPPORT_SINCE = "support_since"

    /** When this install first ran a version with the Support sheet; [app.chronotif.core.SupportAsk] counts from it. */
    val supportSince: Long get() = sp.getLong(SUPPORT_SINCE, 0L)

    /** When the Support sheet last showed; 0 before it ever has. */
    var supportShown by Moment("support_shown", 0L)

    /** Support was tapped once, on the sheet or the Ko-fi button. Whether anyone paid, nothing here knows. */
    var supportTapped by Flag("support_tapped", false)

    /** The name of the settings section last open, reopened next time on a wide screen unless a permission is missing. */
    var settingsSection by Text("settings_section_name")

    /**
     * The Tab last open in a settings section, by the name of its title's string resource, so a
     * Tab added or moved later doesn't land on the wrong one.
     */
    fun settingsTab(section: String): String? = sp.getString("settings_tab_$section", null)

    fun setSettingsTab(section: String, tab: String) = sp.edit().putString("settings_tab_$section", tab).apply()

    /** Settings in light or dark: one of the THEME_ constants. */
    var settingsTheme by Whole("settings_theme", THEME_SYSTEM)

    /** The Panel's notification cards, in percent of their usual size (ADR 0065). */
    var cardSize: Int
        get() = sp.getInt("card_size", CardSize.DEFAULT).coerceIn(CardSize.MIN, CardSize.MAX)
        set(v) = sp.edit().putInt("card_size", v.coerceIn(CardSize.MIN, CardSize.MAX)).apply()

    /** Cards' corner radius in dp, in the Panel, Search and the lock-screen view (ADR 0088). */
    var cardCorner: Int
        get() = sp.getInt("appearance_card_corner", Appearance.CORNER_DEFAULT_DP).coerceIn(0, Appearance.CORNER_MAX_DP)
        set(v) = sp.edit().putInt("appearance_card_corner", v.coerceIn(0, Appearance.CORNER_MAX_DP)).apply()

    /**
     * How long Chronotif's own animations take: one of the ANIMATION_ constants. Android's
     * animation scale applies on top, so Remove animations still turns them off.
     */
    var animationSpeed by Whole("animation_speed", ANIMATION_QUICK)

    /** What [animationSpeed] multiplies each animation's length by. */
    val animationFactor: Float
        get() = when (animationSpeed) {
            ANIMATION_NORMAL -> 1.5f
            ANIMATION_RELAXED -> 2f
            else -> 1f
        }

    /**
     * Whether Stock is picked (ADR 0035). It isn't saved as numbers: the blur, dim, card opacity
     * and Card finish below are [Appearance.stock]'s for the phone, worked out at each read, so
     * a system update moves Stock with it. Changing any of them leaves Stock for Custom.
     */
    val stock: Boolean get() = sp.getBoolean("appearance_stock", false)

    /** The Style Stock stands for on this phone. */
    val stockStyle: Appearance.Style get() = Appearance.stock(SystemLook.hyperOs)

    /** Whether cards take the phone's own card colour: Stock on a phone it doesn't copy as Glass. */
    val systemCardColour: Boolean get() = stock && stockStyle.finish == Appearance.Finish.FLAT

    /** Stock's numbers saved as the user's own, so a change made under Stock starts from them. */
    private fun leaveStock() {
        if (stock) applyStyle(stockStyle)
    }

    /** The Backdrop's blur in percent of [Appearance.BLUR_MAX_DP] (ADR 0033). */
    var blur: Int
        get() = if (stock) stockStyle.blur else sp.getInt("appearance_blur", Appearance.BLUR_DEFAULT).coerceIn(0, 100)
        set(v) {
            leaveStock()
            sp.edit().putInt("appearance_blur", v.coerceIn(0, 100)).apply()
        }

    /**
     * A status-bar pull lays the Backdrop's blur from its start instead of fading it in once the
     * Panel has opened (ADR 0053). Not part of a Style.
     */
    var instantBlur by Flag("instant_blur", false)

    /** The Backdrop's dim in percent while it blurs; see [dimPlain] for without. */
    var dimBlurred: Int
        get() = if (stock) {
            stockStyle.dimBlurred
        } else {
            sp.getInt("appearance_dim_blurred", Appearance.DIM_BLURRED_DEFAULT).coerceIn(0, Appearance.DIM_MAX)
        }
        set(v) {
            leaveStock()
            sp.edit().putInt("appearance_dim_blurred", v.coerceIn(0, Appearance.DIM_MAX)).apply()
        }

    /** The Backdrop's dim in percent with no blur: turned down, or not offered by the phone right now. */
    var dimPlain: Int
        get() = if (stock) {
            stockStyle.dimPlain
        } else {
            sp.getInt("appearance_dim_plain", Appearance.DIM_PLAIN_DEFAULT).coerceIn(0, Appearance.DIM_MAX)
        }
        set(v) {
            leaveStock()
            sp.edit().putInt("appearance_dim_plain", v.coerceIn(0, Appearance.DIM_MAX)).apply()
        }

    /** How opaque cards are, in percent from [Appearance.OPACITY_MIN]. Not used under Glass. */
    var cardOpacity: Int
        get() = if (stock) {
            stockStyle.opacity
        } else {
            sp.getInt("appearance_card_opacity", Appearance.OPACITY_DEFAULT).coerceIn(Appearance.OPACITY_MIN, Appearance.OPACITY_MAX)
        }
        set(v) {
            leaveStock()
            sp.edit().putInt("appearance_card_opacity", v.coerceIn(Appearance.OPACITY_MIN, Appearance.OPACITY_MAX)).apply()
        }

    /** How cards are drawn: Flat, or Glass in place of the card colour and opacity (ADR 0035). */
    var finish: Appearance.Finish
        get() = if (stock) stockStyle.finish else Appearance.Finish.of(sp.getString("appearance_finish", null))
        set(v) {
            leaveStock()
            sp.edit().putString("appearance_finish", v.key).apply()
        }

    var accent: Appearance.Accent
        get() = sp.getString("appearance_accent", null)?.let(Appearance.Accent::of) ?: Appearance.Accent.BLUE
        set(v) = sp.edit().putString("appearance_accent", v.key).apply()

    /** The colour made with the picker; kept while another Accent colour is picked. */
    var accentCustom: Appearance.Custom
        get() = Appearance.Custom(
            sp.getInt("appearance_accent_hue", Appearance.Custom.DEFAULT.hue).coerceIn(0, 359),
            sp.getInt("appearance_accent_vividness", Appearance.Custom.DEFAULT.vividness).coerceIn(0, 100),
            sp.getInt("appearance_accent_shade", Appearance.Custom.DEFAULT.shade).coerceIn(0, 100),
            sp.getInt("appearance_accent_rgb", -1).takeIf { it >= 0 },
        )
        set(v) = sp.edit()
            .putInt("appearance_accent_hue", v.hue)
            .putInt("appearance_accent_vividness", v.vividness)
            .putInt("appearance_accent_shade", v.shade)
            .apply { if (v.exact != null) putInt("appearance_accent_rgb", v.exact) else remove("appearance_accent_rgb") }
            .apply()

    /** The card colour picked. Picking one under Stock leaves it, as Stock may use the phone's own. */
    var cardColour: Appearance.CardColour
        get() = Appearance.CardColour.of(sp.getString("appearance_card_colour", null))
        set(v) {
            leaveStock()
            sp.edit().putString("appearance_card_colour", v.key).apply()
        }

    /**
     * Sets the Backdrop, card opacity and Card finish [style] stands for; colours stay as
     * picked. Stock is kept as picked, so its numbers follow the phone.
     */
    fun applyStyle(style: Appearance.Style) {
        sp.edit()
            .putBoolean("appearance_stock", style == Appearance.Style.STOCK)
            .putInt("appearance_blur", style.blur)
            .putInt("appearance_dim_blurred", style.dimBlurred)
            .putInt("appearance_dim_plain", style.dimPlain)
            .putInt("appearance_card_opacity", style.opacity)
            .putString("appearance_finish", style.finish.key)
            .apply()
    }

    /** The Style picked, or the one the current settings match, or null for Custom. */
    val style: Appearance.Style?
        get() = if (stock) Appearance.Style.STOCK else Appearance.Style.of(blur, dimBlurred, dimPlain, cardOpacity, finish)

    const val ANIMATION_QUICK = 0
    const val ANIMATION_NORMAL = 1
    const val ANIMATION_RELAXED = 2

    const val THEME_SYSTEM = 0
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

    /** The edge handle's shape: one of the SHAPE_ constants. */
    var handleShape by Whole("handle_shape", SHAPE_BUTTON)

    /** The edge handle's usual colour: one of the COLOUR_ constants. */
    var handleColour by Whole("handle_colour", COLOUR_GREY)

    /** The edge handle's colour while anything is New: one of the NEW_ constants. */
    var handleNewColour by Whole("handle_new_colour", NEW_ACCENT)

    /** The edge handle's style: [LOOK_FROSTED] (Subtle) or [LOOK_SOLID] (Bold). */
    var handleLook by Whole("handle_look", LOOK_FROSTED)

    /** The count the edge handle shows, in either style: one of the COUNT_ constants (ADR 0045, ADR 0055). */
    var handleCount by Whole("handle_count_mode", COUNT_OFF)

    /** How big the handle's count is, in percent from 80 to 160 (ADR 0089); 100 is the size it always had. */
    var handleCountSize: Int
        get() = sp.getInt("handle_count_size", HandleCount.DEFAULT_PERCENT).coerceIn(HandleCount.MIN_PERCENT, HandleCount.MAX_PERCENT)
        set(v) = sp.edit().putInt("handle_count_size", v.coerceIn(HandleCount.MIN_PERCENT, HandleCount.MAX_PERCENT)).apply()

    /**
     * The edge handle's colour while anything is Pending and its New colour doesn't apply: one of
     * the NEW_ constants, [NEW_UNCHANGED] unless picked (ADR 0055).
     */
    var handlePendingColour by Whole("handle_pending_colour", NEW_UNCHANGED)

    /** The edge handle's own usual colour as RGB, used while [handleColour] is [COLOUR_CUSTOM]; kept while another is picked. */
    var handleColourRgb: Int
        get() = sp.getInt("handle_colour_rgb", 0x9A9AA2)
        set(v) = sp.edit().putInt("handle_colour_rgb", v and 0xFFFFFF).apply()

    /** The edge handle's own New colour as RGB, used while [handleNewColour] is [NEW_CUSTOM]. */
    var handleNewRgb: Int
        get() = sp.getInt("handle_new_rgb", 0x0A84FF)
        set(v) = sp.edit().putInt("handle_new_rgb", v and 0xFFFFFF).apply()

    /** The edge handle's own Pending colour as RGB, used while [handlePendingColour] is [NEW_CUSTOM]. */
    var handlePendingRgb: Int
        get() = sp.getInt("handle_pending_rgb", 0xFF9F0A)
        set(v) = sp.edit().putInt("handle_pending_rgb", v and 0xFFFFFF).apply()

    /** What each Handle gesture does (ADR 0022); unset, a new install's default (ADR 0024, ADR 0107). */
    fun handleAction(g: app.chronotif.core.HandleGesture): app.chronotif.core.HandleAction =
        app.chronotif.core.HandleAction.of(sp.getString("handle_gesture_${g.key}", null), g.default)

    /** The app a gesture set to An app opens, as [Launchables.key]; never sent anywhere. */
    fun handleActionApp(g: app.chronotif.core.HandleGesture): String? = sp.getString("handle_gesture_${g.key}_app", null)

    /** The Custom action a gesture set to one runs, by its id (ADR 0060); never sent anywhere. */
    fun handleActionId(g: app.chronotif.core.HandleGesture): String? = sp.getString("handle_gesture_${g.key}_action", null)

    fun setHandleAction(g: app.chronotif.core.HandleGesture, action: app.chronotif.core.HandleAction, appKey: String?, actionId: String? = null) {
        sp.edit().putString("handle_gesture_${g.key}", action.key).putString("handle_gesture_${g.key}_app", appKey)
            .putString("handle_gesture_${g.key}_action", actionId).apply()
    }

    /**
     * How opaque the edge handle is at rest, in percent from [HANDLE_OPACITY_MIN] to
     * [HANDLE_OPACITY_MAX]; touched, it shows at full strength.
     */
    var handleOpacity: Int
        get() = sp.getInt("handle_opacity", HANDLE_OPACITY_NEW).coerceIn(HANDLE_OPACITY_MIN, HANDLE_OPACITY_MAX)
        set(v) = sp.edit().putInt("handle_opacity", v.coerceIn(HANDLE_OPACITY_MIN, HANDLE_OPACITY_MAX)).apply()

    // Below 10% the handle can't be found again.
    const val HANDLE_OPACITY_MIN = 10
    const val HANDLE_OPACITY_MAX = 100
    const val HANDLE_OPACITY_NEW = 25
    const val HANDLE_OPACITY_STEP = 5

    var handleHideLandscape by Flag("handle_hide_landscape", true)

    /** When the lock-screen view shows. Whenever there are notifications, unless the install predates 0.2.7. */
    var lockMode by Whole("lock_mode", LOCK_ALWAYS)

    var lockHideContent by Flag("lock_hide_content", false)

    /** Double-tapping empty space on the lock-screen view puts the display to sleep (ADR 0014). */
    var lockDoubleTapSleep by Flag("lock_double_tap_sleep", true)

    /** The lock-screen view shows the time, part of the Clock face (ADR 0046). */
    var lockShowTime by Flag("lock_show_time", true)

    /** The lock-screen view shows the date, part of the Clock face (ADR 0046). */
    var lockShowDate by Flag("lock_show_date", true)

    /** How far down the lock-screen view's clock rests, 0 (top) to [LockClock.POSITION_MAX] (ADR 0036). */
    var lockClockPosition: Int
        get() = sp.getInt("lock_clock_position", LockClock.POSITION_DEFAULT).coerceIn(0, LockClock.POSITION_MAX)
        set(v) = sp.edit().putInt("lock_clock_position", v.coerceIn(0, LockClock.POSITION_MAX)).apply()

    /** The lock-screen view's clock size in sp (ADR 0036). */
    var lockClockSize: Int
        get() = sp.getInt("lock_clock_size", LockClock.SIZE_DEFAULT).coerceIn(LockClock.SIZE_MIN, LockClock.SIZE_MAX)
        set(v) = sp.edit().putInt("lock_clock_size", v.coerceIn(LockClock.SIZE_MIN, LockClock.SIZE_MAX)).apply()

    /**
     * The Lock-screen shortcuts, left and right. Flashlight and Photo camera (key `camera`) unless changed, older
     * installs included: the lock-screen view covered the stock lock screen's own shortcuts.
     */
    var lockShortcutLeft: app.chronotif.core.LockShortcut
        get() = app.chronotif.core.LockShortcut.of(sp.getString("lock_shortcut_left", null), app.chronotif.core.LockShortcut.DEFAULT_LEFT)
        set(v) = sp.edit().putString("lock_shortcut_left", v.key).apply()

    var lockShortcutRight: app.chronotif.core.LockShortcut
        get() = app.chronotif.core.LockShortcut.of(sp.getString("lock_shortcut_right", null), app.chronotif.core.LockShortcut.DEFAULT_RIGHT)
        set(v) = sp.edit().putString("lock_shortcut_right", v.key).apply()

    /** The app a slot set to An app opens, as [Launchables.key]; never sent anywhere. */
    var lockShortcutLeftApp by Text("lock_shortcut_left_app")

    var lockShortcutRightApp by Text("lock_shortcut_right_app")

    /** The Custom action a slot set to one runs, by its id (ADR 0060); never sent anywhere. */
    var lockShortcutLeftAction by Text("lock_shortcut_left_action")

    var lockShortcutRightAction by Text("lock_shortcut_right_action")

    /** The lock-screen view clock's typeface (ADR 0063). */
    var lockClockStyle: LockClock.Style
        get() = LockClock.Style.of(sp.getString("lock_clock_style", null))
        set(v) = sp.edit().putString("lock_clock_style", v.key).apply()

    /** The colour of the lock-screen view's clock and date (ADR 0063), as ARGB. */
    var lockClockColour by Whole("lock_clock_colour", LockClock.COLOUR_DEFAULT)

    /** Which side the lock-screen view's clock and date line up on (ADR 0063). */
    var lockClockAlign: LockClock.Align
        get() = LockClock.Align.of(sp.getString("lock_clock_align", null))
        set(v) = sp.edit().putString("lock_clock_align", v.key).apply()

    /**
     * The Lock setup in use draws its own picture behind the lock-screen view instead of letting
     * the phone's wallpaper show through (ADR 0064). The picture is [LockPicture.file] for [lockSetup].
     */
    var lockPicture by Flag("lock_picture", false)

    /** The id of the Lock setup in use (ADR 0063). 1, the settings from before setups, until another is picked. */
    val lockSetup: Int get() = sp.getInt(LockSetups.CURRENT, 1)

    /** Lock setups reads and swaps the look's keys as a set, so it gets the store itself. */
    internal val store: SharedPreferences get() = sp

    /** Whether the Chronotif QR scanner tile is in Quick Settings, as far as Android has told the tile. */
    var qrTileAdded by Flag("qr_tile_added", false, onPhone = true)

    /** Whether the Chronotif Superpowers tile is in Quick Settings, as far as Android has told the tile. */
    var superpowersTileAdded by Flag("superpowers_tile_added", false, onPhone = true)

    /** Where the person's touch put their under-display fingerprint sensor's top edge, as a
     *  fraction of the screen's height; 0 when it hasn't been fitted (see FingerprintSpot). Backed up
     *  with the phone's model, and 0 on any other model (ADR 0030). */
    var fingerprintTop: Float
        get() = if (sp.getString(FINGERPRINT_MODEL, null) == Build.MODEL) sp.getFloat(FINGERPRINT_TOP, 0f) else 0f
        set(v) = sp.edit().putFloat(FINGERPRINT_TOP, v).putString(FINGERPRINT_MODEL, Build.MODEL).apply()

    private const val FINGERPRINT_TOP = "fingerprint_top"
    private const val FINGERPRINT_MODEL = "fingerprint_model"

    // --- Panel header. These choose what shows, where and how big (ADR 0005); the locale decides
    // how the date reads, and Time format may choose 12 or 24 hours (ADR 0057).

    const val DATE_ALIGN_TOP = 0
    const val DATE_ALIGN_CENTER = 1
    const val DATE_ALIGN_BOTTOM = 2
    const val CLOCK_SIZE_MIN = 32
    // Room for a tablet's header; a phone's narrower header shrinks a clock that doesn't fit (ADR 0057).
    const val CLOCK_SIZE_MAX = 112

    var headerClock by Flag("header_clock", true)

    /** In sp, so it still grows with the system font size. */
    var headerClockSize: Int
        get() = sp.getInt("header_clock_size", 48).coerceIn(CLOCK_SIZE_MIN, CLOCK_SIZE_MAX)
        set(v) = sp.edit().putInt("header_clock_size", v.coerceIn(CLOCK_SIZE_MIN, CLOCK_SIZE_MAX)).apply()

    /** The date line, hidden to give the cards its room (ADR 0044). */
    var headerDate by Flag("header_date", true)

    /** The date beside the clock instead of under it. */
    var headerDateBeside by Flag("header_date_beside", false)

    /** How the date lines up with the clock beside it. */
    var headerDateAlign by Whole("header_date_align", DATE_ALIGN_BOTTOM)

    var headerWeekday by Flag("header_weekday", true)

    var headerYear by Flag("header_year", false)

    // Each falls back to the one Short names switch they replaced, so an install that had it on keeps its date (ADR 0057).
    var headerShortWeekday: Boolean
        get() = sp.getBoolean("header_short_weekday", sp.getBoolean("header_short_names", false))
        set(v) = sp.edit().putBoolean("header_short_weekday", v).apply()

    var headerShortMonth: Boolean
        get() = sp.getBoolean("header_short_month", sp.getBoolean("header_short_names", false))
        set(v) = sp.edit().putBoolean("header_short_month", v).apply()

    /** 12 or 24 hours for every clock and time of day Chronotif shows, or Android's setting (ADR 0057). */
    var timeFormat: app.chronotif.core.TimeFormat
        get() = app.chronotif.core.TimeFormat.of(sp.getInt("time_format", 0))
        set(v) = sp.edit().putInt("time_format", v.ordinal).apply()

    /** A gear at the header's end that opens Android's Settings. */
    var headerSettings by Flag("header_settings", true)

    /** Search: pulled down from the top of the panel or lock-screen view (ADR 0008). */
    var pullDownSearch by Flag("app_search", true)

    /**
     * Search shows its Suggestions, the apps that notified most recently, before anything is typed.
     * [lastNotified] is kept either way, since the shortcut picker suggests from it too (ADR 0040).
     */
    var searchSuggestions by Flag("search_suggestions", true)

    /** Search's web row: an index into [app.chronotif.core.WebQuery.Engine], Google by default. */
    var searchEngine by Whole("search_engine", 0)

    /** Search finds contacts. Off until turned on, which asks for the Contacts permission. */
    var searchContacts by Flag("search_contacts", false)

    /** Search's call buttons place calls, WhatsApp ones included. Off until turned on, which asks for the Phone permission. */
    var searchCalls by Flag("search_calls", false)

    /**
     * Search converts currencies with the ECB's daily rates, and Wider rates for what the ECB
     * doesn't publish (ADR 0052), each downloaded when a currency question needs it.
     * On, unless the install predates 0.2.7, when it was opt-in (ADR 0015).
     */
    var currencyRates by Flag("currency_rates", true)

    /** The last downloaded rates, in [app.chronotif.core.Money.encode]'s form. */
    var exchangeRates by Text("exchange_rates", onPhone = true)

    var exchangeRatesFetchedAt by Moment("exchange_rates_at", 0L, onPhone = true)

    /** The last downloaded Wider rates (ADR 0052), in [app.chronotif.core.Money.encode]'s form. */
    var widerRates by Text("wider_rates", onPhone = true)

    var widerRatesFetchedAt by Moment("wider_rates_at", 0L, onPhone = true)

    /** The last live coin prices (ADR 0052), in [app.chronotif.core.Money.encode]'s form. */
    var liveRates by Text("live_rates", onPhone = true)

    var liveRatesFetchedAt by Moment("live_rates_at", 0L, onPhone = true)

    /**
     * Search gives Definitions of English words from a downloaded dictionary (ADR 0026). Off until turned on, even on
     * new installs, since turning it on downloads 6 MB.
     */
    var definitions by Flag("definitions", false)

    /** *English definitions* was turned on on this phone, not by a restored backup, which waits for Wi-Fi to download (ADR 0030). */
    var definitionsAsked by Flag("definitions_asked", false, onPhone = true)

    /** The same for Japanese and Chinese words, each with its own download (ADR 0112). */
    var definitionsJapanese by Flag("definitions_japanese", false)
    var definitionsJapaneseAsked by Flag("definitions_japanese_asked", false, onPhone = true)
    var definitionsChinese by Flag("definitions_chinese", false)
    var definitionsChineseAsked by Flag("definitions_chinese_asked", false, onPhone = true)

    /** Search finds calendar events. Off until turned on, which asks for the Calendar permission. */
    var searchCalendar by Flag("search_calendar", false)

    /** Search finds Files. Off until turned on, which asks for All files access or the media permissions (ADR 0023). */
    var searchFiles by Flag("search_files", false)

    /** The Tutorial part and step the user left at, as "PART:step", or null. */
    var tutorialPlace by Text("tutorial_place", onPhone = true)

    /** Tutorial parts the user has finished, by [Tutorial.Part] name. */
    var tutorialDone: Set<String>
        get() = sp.getStringSet("tutorial_done", null).orEmpty().toSet()
        set(v) = sp.edit().putStringSet("tutorial_done", v).apply()

    /** Search checklist steps the user said Not now to, by [SearchSetup.Step] name. */
    var searchSetupSkipped: Set<String>
        get() = sp.getStringSet("search_setup_skipped", null).orEmpty().toSet()
        set(v) = sp.edit().putStringSet("search_setup_skipped", v).apply()

    /** Whether the Search tile is in Quick Settings, as far as Android has told the tile. */
    var searchTileAdded by Flag("search_tile_added", false, onPhone = true)

    /**
     * When each app last notified, for Search's suggestion row: app id (package|user) to
     * arrival time. Times only, never content, and only the most recent few apps are kept.
     */
    val lastNotified: Map<String, Long> get() = HashMap(notifiedNow())

    /**
     * [lastNotified] as it stands. Every arrival updates it here, and [flushNotified] writes it out
     * later, so a burst of notifications doesn't parse and rewrite the preferences file each time.
     * A process killed before the write loses only those last few seconds of recency.
     */
    private var notifiedMemo: MutableMap<String, Long>? = null
    private var notifiedDirty = false
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val notifiedWrite = Runnable { flushNotified() }

    private fun notifiedNow(): MutableMap<String, Long> = notifiedMemo
        ?: state.getString("last_notified", null).orEmpty().split(';').mapNotNull { pair ->
            val i = pair.lastIndexOf('=')
            if (i <= 0) null else pair.substring(i + 1).toLongOrNull()?.let { pair.substring(0, i) to it }
        }.toMap(HashMap()).also { notifiedMemo = it }

    /** Called on the main thread, as each notification arrives. */
    fun notified(appId: String, at: Long) {
        val all = notifiedNow()
        if ((all[appId] ?: 0L) >= at) return
        all[appId] = at
        if (all.size > LAST_NOTIFIED_KEPT) all.remove(all.minBy { it.value }.key)
        if (!notifiedDirty) {
            notifiedDirty = true
            main.postDelayed(notifiedWrite, NOTIFIED_WRITE_DELAY_MS)
        }
    }

    /** Writes [lastNotified] out now, if it changed: a while after an arrival, when the screen goes off, and when the listener stops. */
    fun flushNotified() {
        if (!notifiedDirty) return
        notifiedDirty = false
        main.removeCallbacks(notifiedWrite)
        val kept = notifiedNow().entries.sortedByDescending { it.value }
        state.edit().putString("last_notified", kept.joinToString(";") { "${it.key}=${it.value}" }).apply()
    }

    /** How long arrivals gather before [lastNotified] is written. */
    private const val NOTIFIED_WRITE_DELAY_MS = 10_000L

    /** Enough to fill the row when some of them can't be launched (uninstalled, no launcher entry). */
    private const val LAST_NOTIFIED_KEPT = 16

    /**
     * Auto-update (ADR 0025): on unless turned off, including installs from before it was, which
     * never stored a choice. Someone who turned it off keeps it off.
     */
    var autoUpdate by Flag("auto_update", true)

    /**
     * The notice that Auto-update is on has been answered. Someone who already chose, on or off,
     * has nothing to be told.
     */
    var autoUpdateNoticed: Boolean
        get() = sp.getBoolean("auto_update_noticed", sp.contains("auto_update"))
        set(v) = sp.edit().putBoolean("auto_update_noticed", v).apply()

    /** Nightly APKs opt into nightly updates on first install; existing choices persist. */
    var nightlyUpdates: Boolean
        get() = sp.getBoolean("nightly_updates", BuildConfig.NIGHTLY)
        set(v) {
            // The other channel's update is no longer what a check would install.
            if (v != nightlyUpdates) {
                updateAvailable = null
                // Back on this channel, its update is offered again.
                updateOffered = null
            }
            sp.edit().putBoolean("nightly_updates", v).apply()
        }

    // --- First run (ADR 0083) ---

    /** First run was finished or skipped; it isn't shown again unless replayed from Settings. */
    var firstRunDone by Flag("first_run_done", false)

    /**
     * See it's Set it up was tapped: back on Welcome, First run moves on to the first permission.
     * Saved, so it survives Android stopping Chronotif while the See it Panel is open; read once.
     */
    var firstRunSetUpAsked by Flag("first_run_set_up_asked", false)

    /** First run has begun, so it carries on even once Notification access is allowed. */
    var firstRunStarted by Flag("first_run_started", false)

    // --- Usage data (ADR 0016) ---

    /** Usage data is sent; on unless turned off. */
    var usageData by Flag("usage_data", true)

    /** The notice that Usage data is on was shown on First run's done page or answered in Settings (ADR 0083). */
    var usageNoticed by Flag("usage_noticed", false)

    /** The random install ID events carry; null while Usage data is off. */
    var usageId by Text("usage_id", onPhone = true)

    /** The day (epoch day) the waiting counts began. */
    var usageDay by Moment("usage_day", 0L, onPhone = true)

    /** The day's counts, in [app.chronotif.core.Usage.encodeCounts]'s form. */
    val usageCounts: String? get() = state.getString("usage_counts", null)

    /** The day's timed Panel opens, in [app.chronotif.core.Usage.encodeSpeeds]'s form. */
    val usageSpeeds: String? get() = state.getString("usage_speeds", null)

    /** Crashes waiting to be sent. */
    val usageCrashes: String? get() = state.getString("usage_crashes", null)

    /** The counts and speeds kept in memory; null leaves that one as it is. */
    fun keepUsage(counts: String?, speeds: String?) {
        state.edit().apply {
            if (counts != null) putString("usage_counts", counts)
            if (speeds != null) putString("usage_speeds", speeds)
        }.apply()
    }

    /** Written at once with the counts and speeds kept in memory: it's called as the process ends. */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun keepUsageCrashes(v: String, counts: String?, speeds: String?) {
        state.edit().apply {
            putString("usage_crashes", v)
            if (counts != null) putString("usage_counts", counts)
            if (speeds != null) putString("usage_speeds", speeds)
        }.commit()
    }

    /** A batch built and not yet taken by PostHog: its exact request body, sent again unchanged. */
    val usageBatch: String? get() = state.getString("usage_batch", null)

    /**
     * Keeps [batch] and takes what went into it, every waiting crash and setup step among it, out of
     * what's waiting, in one write that's on disk
     * before the batch is sent: a lost answer then resends this batch, never a second one.
     */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun keepUsageBatch(batch: String?, day: Long, counts: String, speeds: String) {
        state.edit().putString("usage_batch", batch).putLong("usage_day", day).putString("usage_counts", counts)
            .putString("usage_speeds", speeds).putString("usage_crashes", "").putBoolean("usage_on_pending", false)
            .putString("usage_steps", "")
            .commit()
    }

    /** PostHog has [batch], or never will; a different batch kept since stays. */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun dropUsageBatch(batch: String) {
        if (usageBatch == batch) state.edit().remove("usage_batch").commit()
    }

    /** The newest app exit already looked at, so each ANR is counted once. */
    var usageExitsSeen by Moment("usage_exits_seen", 0L, onPhone = true)

    /**
     * Since when Android's own Running work shows in New when it arrives (ADR 0090): the first start
     * with the rule ([init]), so what was already running when it came in stays behind the pill.
     */
    val runningInNewSince: Long get() = state.getLong(RUNNING_IN_NEW, 0L)

    private const val RUNNING_IN_NEW = "running_in_new_since"

    /** A new install of Usage data hasn't sent its first event yet. */
    var usageOnPending by Flag("usage_on_pending", false, onPhone = true)

    /**
     * When Chronotif was first opened after a fresh install, until the first Usage data install
     * takes it (ADR 0082). 0 before the first start has looked; -1 once taken, or when the first
     * start was an update from a version that didn't save it. Kept when Usage data is turned off.
     */
    var firstOpen by Moment("first_open", 0L, onPhone = true)

    /** [firstOpen] for the Usage data install starting now, or 0; later installs get 0. */
    fun takeFirstOpen(): Long {
        val at = firstOpen.takeIf { it > 0 } ?: 0L
        firstOpen = -1L
        return at
    }

    /**
     * When Chronotif was first opened, for this Usage data install, so setup steps can say how
     * long in they came (ADR 0082). 0 for an install that doesn't send setup steps: one turned
     * back on, or one that started before setup steps were sent.
     */
    var usageSetupSince by Moment("usage_setup_since", 0L, onPhone = true)

    /** The setup steps already queued for this install, so each goes once. */
    val usageStepsSent: Set<String> get() = state.getStringSet("usage_steps_sent", null)?.toSet() ?: emptySet()

    /** Setup steps waiting to be sent, in [app.chronotif.core.Usage.encodeSteps]'s form. */
    val usageSteps: String? get() = state.getString("usage_steps", null)

    /** Queues setup steps and marks [sent] as queued, in one write. */
    fun keepUsageSteps(steps: String, sent: Set<String>) {
        state.edit().putString("usage_steps", steps).putStringSet("usage_steps_sent", sent).apply()
    }

    /** Forgets the install ID and everything waiting to be sent. */
    fun clearUsage() {
        state.edit().remove("usage_id").remove("usage_day").remove("usage_counts").remove("usage_speeds")
            .remove("usage_crashes").remove("usage_exits_seen").remove("usage_on_pending").remove("usage_batch")
            .remove("usage_setup_since").remove("usage_steps_sent").remove("usage_steps").apply()
    }

    /** A version that failed to install; automatic checks skip it until a manual retry. */
    var updateFailedVersion by Text("update_failed_version", onPhone = true)

    /** The newest version Update available asked about. */
    var updateAvailable by Text("update_available", onPhone = true)

    /** The version Update available last notified about; a Nightly build is notified once (ADR 0027). */
    var updateOffered by Text("update_offered", onPhone = true)

    /** When the daily update job last started a check, in epoch ms; 0 if it never has. */
    var updateDailyAt by Moment("update_daily_at", 0L, onPhone = true)

    /** How the last update check, or the install it started, ended: an [Updater.Outcome] key, or null before the first. */
    val updateOutcome: String? get() = state.getString("update_outcome", null)

    /** The HTTP status or install status behind [updateOutcome], 0 when there's none. */
    val updateOutcomeCode: Int get() = state.getInt("update_outcome_code", 0)

    /** [updateOutcome] came from "Check for updates" in Settings, not the daily job. */
    val updateOutcomeManual: Boolean get() = state.getBoolean("update_outcome_manual", false)

    fun keepUpdateOutcome(outcome: String, code: Int, manual: Boolean) {
        state.edit().putString("update_outcome", outcome).putInt("update_outcome_code", code)
            .putBoolean("update_outcome_manual", manual).apply()
    }
}
