// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.os.Process
import android.os.SystemClock
import app.chronotif.core.ButtonTitles
import app.chronotif.core.SwipeAction
import java.util.Locale

/**
 * Finds an app's own Mark as read, Archive or Delete button (ADR 0069, ADR 0072, ADR 0080): by
 * Android's tag, else, for an app listed in [known], by the title the app itself gives that button.
 *
 * The titles come from the app's own text resources, read once per app on a background thread:
 * first in the phone's languages, which is all most cards need, then in every other one the app has.
 * Until they're in, [find] goes by the tag alone, so it never waits. Used on the main thread.
 */
object AppButtons {
    enum class Button(val tag: Int) {
        MARK_READ(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ),
        ARCHIVE(Notification.Action.SEMANTIC_ACTION_ARCHIVE),
        DELETE(Notification.Action.SEMANTIC_ACTION_DELETE),
    }

    /** Apps that leave these buttons untagged. An app is added once its own button titles are known by resource name. */
    private val known = mapOf(
        // Gmail 2026.11.30. Google accounts title buttons with bt_action_*, other accounts with notification_action_*.
        "com.google.android.gm" to ButtonTitles.Names(
            markRead = listOf("bt_action_mark_as_read"),
            archive = listOf("bt_action_archive", "notification_action_archive"),
            delete = listOf("bt_action_delete", "notification_action_delete"),
            others = listOf("bt_action_remove_label", "notification_action_remove_label",
                "bt_action_reply", "bt_action_reply_all", "notification_action_reply", "notification_action_reply_all",
                "bt_action_copy_code", "bt_action_track", "bt_rsvp_action_yes", "bt_rsvp_action_no", "bt_rsvp_action_maybe"),
        ),
    )

    /** By [Entry.appId]: a work copy's app may only be readable through its own profile. */
    private val titles = HashMap<String, ButtonTitles>()
    /** Apps being read now. */
    private val reading = HashSet<String>()
    /** When reading an app failed, as a work profile's does while it is paused; it's left alone for [RETRY_MS]. */
    private val failed = HashMap<String, Long>()
    private const val RETRY_MS = 60_000L
    /** Counts drops, so titles read before one aren't kept after it. Read on the lane too, to stop early. */
    @Volatile private var epoch = 0
    /** Its own lane: reading every language takes longer than the reads opening the Panel waits for. */
    internal val lane = Lane("chronotif-buttons")

    /** One read of an app's button titles, in two steps, both on the lane. */
    internal interface Read {
        fun phoneLanguages(): ButtonTitles
        /** Null when it stopped early. */
        fun everyLanguage(): ButtonTitles?
    }

    /** How an app is read, given when to stop early. Tests put their own titles here. */
    internal var read: (Context, Entry, ButtonTitles.Names, stale: () -> Boolean) -> Read = ::Reading

    fun find(e: Entry, button: Button): Notification.Action? {
        val actions = e.n.actions ?: return null
        actions.firstOrNull { it.semanticAction == button.tag }?.let { return it }
        val own = titles[e.appId] ?: return null
        val wanted = when (button) {
            Button.MARK_READ -> own.markRead
            Button.ARCHIVE -> own.archive
            Button.DELETE -> own.delete
        }
        // A button tagged as something else is what its tag says, whatever its title.
        val untagged = actions.filter { it.semanticAction == Notification.Action.SEMANTIC_ACTION_NONE }
        if (!own.covers(untagged.map { it.title?.toString().orEmpty() })) return null
        return untagged.firstOrNull { it.title?.toString() in wanted }
    }

    /** [button], found earlier, as [e] has it now: the app may have posted the notification again since. */
    fun same(e: Entry, button: Notification.Action): Notification.Action? = same(e.n, button)

    fun same(n: Notification, button: Notification.Action): Notification.Action? = n.actions?.firstOrNull {
        it.semanticAction == button.semanticAction &&
            (it.semanticAction != Notification.Action.SEMANTIC_ACTION_NONE || it.title?.toString() == button.title?.toString())
    }

    /**
     * Whether [a] is [e]'s own Mark as read, Archive or Delete button: the app takes the card away
     * once it's pressed, and may first post it again as a short confirmation (ADR 0080).
     */
    fun takesAway(e: Entry, a: Notification.Action): Boolean =
        Button.entries.any { button ->
            find(e, button)?.let { it === a || it.semanticAction == a.semanticAction && it.title?.toString() == a.title?.toString() } == true
        }

    /**
     * Starts reading the button titles of [entries]' apps that need it: when a swipe is set to press
     * a button, or, with [shown], because their buttons are on screen and may be pressed.
     */
    fun warm(context: Context, entries: Collection<Entry>, shown: Boolean = false) {
        if (!shown && (!Prefs.swipeActions ||
                listOf(Prefs.swipeLeft, Prefs.swipeRight).none { it == SwipeAction.MARK_READ || it == SwipeAction.ARCHIVE })) return
        for (e in entries) known[e.pkg]?.let { load(context.applicationContext, e, it) }
    }

    private fun load(app: Context, e: Entry, names: ButtonTitles.Names) {
        val id = e.appId
        if (id in reading || titles[id]?.only == null && id in titles) return
        failed[id]?.let { if (SystemClock.elapsedRealtime() - it < RETRY_MS) return }
        reading += id
        val started = epoch
        val reader = read(app, e, names) { started != epoch }
        // Two turns on the lane, so the phone's languages count while the rest are read.
        lane.run({ runCatching(reader::phoneLanguages).getOrNull() }) { if (started == epoch && it != null) titles[id] = it }
        lane.run({ runCatching(reader::everyLanguage).getOrNull() }) {
            if (started != epoch) return@run
            reading -= id
            if (it == null) failed[id] = SystemClock.elapsedRealtime() else {
                titles[id] = it
                failed -= id
            }
        }
    }

    /** [pkg] was installed or updated: its titles may have changed, or have arrived in another language. */
    fun packageChanged(pkg: String) {
        if (pkg in known) drop()
    }

    /** Forgets every title. The next [warm] reads them again. */
    fun drop() {
        titles.clear()
        reading.clear()
        failed.clear()
        epoch++
    }

    /** Reads [e]'s app from its own resources. */
    internal class Reading(
        private val context: Context, private val e: Entry, names: ButtonTitles.Names, private val stale: () -> Boolean,
    ) : Read {
        private val reader = ButtonTitles.Reader(names)
        /** Null when the app is only installed in another profile. */
        private val here by lazy { runCatching { context.createPackageContext(e.pkg, 0) }.getOrNull() }
        private val info by lazy {
            here?.applicationInfo ?: context.getSystemService(LauncherApps::class.java).getApplicationInfo(e.pkg, 0, e.sbn.user)
        }

        /** The languages Gmail picks from unless it's set to one of its own. */
        override fun phoneLanguages(): ButtonTitles {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val phone = Resources.getSystem().configuration.locales
            // All of them first: the app then picks among them as it does for itself.
            reader.add(texts(phone))
            if (phone.size() > 1) for (i in 0 until phone.size()) reader.add(texts(LocaleList(phone[i])))
            return reader.titles(all = false)
        }

        /** The app may be set to a language of its own, which Android doesn't tell other apps, so any it has counts. */
        override fun everyLanguage(): ButtonTitles? {
            val assets = (here?.resources ?: context.packageManager.getResourcesForApplication(info)).assets
            for (locale in appLocales(assets.locales.asList(), info.splitNames?.asList().orEmpty()) + Locale.ROOT) {
                if (stale()) return null
                reader.add(texts(LocaleList(locale)))
            }
            return reader.titles(all = true)
        }

        private fun texts(languages: LocaleList): (String) -> String? {
            val config = Configuration().apply { setLocales(languages) }
            val app = here
            val pm = context.packageManager
            return texts(when {
                app != null -> app.createConfigurationContext(config).resources
                Build.VERSION.SDK_INT >= 31 -> pm.getResourcesForApplication(info, config)
                // Android 11 reads another profile's app in the phone's language alone.
                else -> pm.getResourcesForApplication(info)
            }, e.pkg)
        }
    }

    /**
     * The languages worth reading of [locales], an app's AssetManager's. That list holds Android's
     * own too, so it is about a hundred long whatever the app has. Play splits an app's languages
     * into an APK each ([splits], such as "config.de") and leaves only the default texts in the
     * first, so an app installed that way has those languages and no others.
     */
    internal fun appLocales(locales: List<String>, splits: List<String>): List<Locale> {
        val all = locales.map(Locale::forLanguageTag).distinct()
        // Other splits are for a screen density or a processor, and have longer names or digits in them.
        val installed = splits.map { it.substringAfterLast("config.") }.filter { it.matches(Regex("[a-z]{2,3}")) }.map(Locale::forLanguageTag)
        if (installed.isEmpty()) return all
        // Compared as tags, since a split may have a language's old code: "iw" for "he".
        val tags = installed.mapTo(HashSet()) { it.toLanguageTag() }
        return (all.filter { Locale.forLanguageTag(it.language).toLanguageTag() in tags } + installed).distinct()
    }

    /** Looks up [pkg]'s string resources by name; null for one it doesn't have. */
    private fun texts(res: Resources, pkg: String): (String) -> String? = { name ->
        @SuppressLint("DiscouragedApi") // Another app's resource: its name is all there is to go by.
        val id = res.getIdentifier(name, "string", pkg)
        if (id == 0) null else res.getString(id)
    }
}
