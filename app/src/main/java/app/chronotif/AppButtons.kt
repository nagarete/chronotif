// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.content.res.Resources
import app.chronotif.core.ButtonTitles
import java.util.Locale

/**
 * Finds an app's own Mark as read or Archive button for a Swipe action (ADR 0069, ADR 0072): by
 * Android's tag, else, for an app listed in [known], by the title the app itself gives that button.
 *
 * The titles come from the app's own text resources, read once per app on a background thread.
 * Until they're in, [find] goes by the tag alone, so it's cheap enough to call on every step of a
 * drag. Used on the main thread.
 */
object AppButtons {
    enum class Button(val tag: Int) {
        MARK_READ(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ),
        ARCHIVE(Notification.Action.SEMANTIC_ACTION_ARCHIVE),
    }

    /** Apps that leave these buttons untagged. An app is added once its own button titles are known by resource name. */
    private val known = mapOf(
        // Gmail 2026.11.30. Google accounts title buttons with bt_action_*, other accounts with notification_action_*.
        "com.google.android.gm" to ButtonTitles.Names(
            markRead = listOf("bt_action_mark_as_read"),
            archive = listOf("bt_action_archive", "notification_action_archive"),
            others = listOf("bt_action_delete", "notification_action_delete", "bt_action_remove_label", "notification_action_remove_label",
                "bt_action_reply", "bt_action_reply_all", "notification_action_reply", "notification_action_reply_all"),
        ),
    )

    /** By [Entry.appId]: a work copy's app may only be readable through its own profile. Null while loading. */
    private val titles = HashMap<String, ButtonTitles?>()
    /** Counts drops, so titles read before one aren't kept after it. */
    private var epoch = 0
    /** Its own lane: reading every language takes longer than the reads opening the Panel waits for. */
    private val lane = Lane("chronotif-buttons")

    fun find(e: Entry, button: Button): Notification.Action? {
        val actions = e.n.actions ?: return null
        actions.firstOrNull { it.semanticAction == button.tag }?.let { return it }
        val own = titles[e.appId] ?: return null
        val wanted = if (button == Button.MARK_READ) own.markRead else own.archive
        // A button tagged as something else is what its tag says, whatever its title.
        return actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_NONE && it.title?.toString() in wanted }
    }

    /** [button], found earlier, as [e] has it now: the app may have posted the notification again since. */
    fun same(e: Entry, button: Notification.Action): Notification.Action? = e.n.actions?.firstOrNull {
        it.semanticAction == button.semanticAction &&
            (it.semanticAction != Notification.Action.SEMANTIC_ACTION_NONE || it.title?.toString() == button.title?.toString())
    }

    /** Starts reading the button titles of [e]'s app, when it's one whose buttons need them. */
    fun warm(context: Context, e: Entry) {
        val names = known[e.pkg] ?: return
        if (e.appId in titles) return
        titles[e.appId] = null
        val app = context.applicationContext
        val started = epoch
        lane.run({ runCatching { read(app, e, names) }.getOrNull() ?: ButtonTitles.NONE }) {
            if (started == epoch) titles[e.appId] = it
        }
    }

    /** [pkg] was updated: its titles may have changed, or have arrived in another language. */
    fun packageChanged(pkg: String) {
        if (pkg in known) drop()
    }

    /** Forgets every title. The next render reads them again. */
    fun drop() {
        titles.clear()
        epoch++
    }

    private fun read(context: Context, e: Entry, names: ButtonTitles.Names): ButtonTitles {
        val here = runCatching { context.createPackageContext(e.pkg, 0) }.getOrNull()
        if (here != null) {
            // The app may be set to a language of its own, which Android doesn't tell other apps, so
            // any language it has counts. Play installs only the languages the phone uses.
            val locales = here.assets.locales.map(Locale::forLanguageTag) + Locale.ROOT
            return ButtonTitles.of(names, (locales.distinct().asSequence().map { locale ->
                here.createConfigurationContext(Configuration().apply { setLocale(locale) }).resources
            } + here.resources).map { texts(it, e.pkg) })
        }
        // Installed only in another profile: no context to change the language of, so the phone's it is.
        val info = context.getSystemService(LauncherApps::class.java).getApplicationInfo(e.pkg, 0, e.sbn.user)
        return ButtonTitles.of(names, sequenceOf(texts(context.packageManager.getResourcesForApplication(info), e.pkg)))
    }

    /** Looks up [pkg]'s string resources by name; null for one it doesn't have. */
    private fun texts(res: Resources, pkg: String): (String) -> String? = { name ->
        @SuppressLint("DiscouragedApi") // Another app's resource: its name is all there is to go by.
        val id = res.getIdentifier(name, "string", pkg)
        if (id == 0) null else res.getString(id)
    }

    /** For tests: what reading [appId]'s titles would have found. */
    internal fun set(appId: String, value: ButtonTitles) {
        titles[appId] = value
    }
}
