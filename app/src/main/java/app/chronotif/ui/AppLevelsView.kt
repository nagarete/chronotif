// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import app.chronotif.CardSource
import app.chronotif.Lane
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.SeenChannels
import app.chronotif.core.AppMatch
import app.chronotif.core.Level

/**
 * Settings → Panel → App levels (ADR 0031), the Panel's Tab that lists apps: the Priority time
 * limit, then every app, the ones given a level first, searchable. An app's page sets its level and
 * its seen channels' own levels, in the same place, and Back returns to the list. The list is a
 * ListView, not a Settings page's ScrollView, so a phone with hundreds of apps recycles their rows,
 * and labels and icons load off the main thread. Settings puts the page's top (its title and any
 * notice) above the list with [setTop].
 */
class AppLevelsView(
    private val host: Activity,
    private val c: M3,
    /** Told when an app's page opens (true) or closes, so Back can return to the list. */
    private val onPage: (Boolean) -> Unit,
) : FrameLayout(host) {

    /** One app in one profile: a launcher entry, or an app that only ever posted notifications. */
    private class App(val appId: String, val label: String, val pkg: String, val user: android.os.UserHandle, val work: Boolean)

    private val source = CardSource.Real
    private val topSlot = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    private val search = c.appSearchField(host)
    private lateinit var list: ListView
    private var apps: List<App> = emptyList()
    private var shown: List<Any> = emptyList()
    private var loaded = false
    /** The app whose page is open, or null on the list. */
    private var open: App? = null

    /** On an app's page rather than the list. */
    val onApp get() = open != null


    /** [v] above the list's own header: the page's title and anything Settings shows on every Panel Tab. */
    fun setTop(v: View) {
        (v.parent as? ViewGroup)?.removeView(v)
        topSlot.removeAllViews()
        topSlot.addView(v, Ui.lp())
    }

    /** Shows the list, reading the apps the first time and their levels each time. */
    fun refresh() {
        if (!loaded) {
            loaded = true
            load()
        }
        filter()
    }

    /** Room at the bottom for the keyboard, as Settings' pages leave. */
    fun setBottomInset(px: Int) {
        list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, dp(32) + px)
    }

    // --- The list

    /** Back to the list from an app's page. */
    fun showList() {
        val wasOpen = open != null
        open = null
        removeAllViews()
        addView(list, LayoutParams(-1, -1))
        filter()
        if (wasOpen) onPage(false)
    }

    /** Launcher entries in every profile, and apps that posted without one, read off the main thread. */
    private fun load() {
        val ctx = host.applicationContext
        // Copied here: both change on the main thread whenever a notification posts.
        val known = SeenChannels.apps.toList() + Prefs.appLevels.keys
        lane.run({
            val la = ctx.getSystemService(android.content.pm.LauncherApps::class.java)
            val me = Process.myUserHandle()
            val byId = LinkedHashMap<String, App>()
            for (user in la.profiles) {
                val entries = runCatching { la.getActivityList(null, user) }.getOrDefault(emptyList())
                for (a in entries) {
                    val pkg = a.componentName.packageName
                    if (pkg == ctx.packageName) continue
                    val id = "$pkg|${user.hashCode()}"
                    byId.putIfAbsent(id, App(id, a.applicationInfo.loadLabel(ctx.packageManager).toString(), pkg, user, user != me))
                }
            }
            // Apps that notified but have no launcher entry (system parts, carrier apps) can be set here too.
            val gone = ArrayList<String>()
            for (id in known) {
                if (id in byId) continue
                val pkg = id.substringBefore('|')
                val uid = id.substringAfter('|').toIntOrNull() ?: continue
                val user = android.os.UserHandle.getUserHandleForUid(uid * PER_USER_RANGE)
                val info = runCatching { la.getApplicationInfo(pkg, 0, user) }.getOrNull()
                if (info == null) {
                    gone += id
                    continue
                }
                byId[id] = App(id, info.loadLabel(ctx.packageManager).toString(), pkg, user, user != me)
            }
            byId.values.sortedBy { AppMatch.fold(it.label) } to gone
        }) { (all, gone) ->
            gone.forEach(SeenChannels::forget)
            if (host.isDestroyed) return@run
            apps = all
            filter()
        }
    }

    private fun changed(a: App) = source.appLevel(a.appId) != Level.NORMAL ||
        SeenChannels.channels(a.appId).any { source.channelLevel(a.appId, it.id) != null }

    private fun filter() {
        val q = search.text?.toString().orEmpty()
        shown = if (q.isNotBlank()) AppMatch.search(apps, q) { it.label } else {
            val (set, rest) = apps.partition(::changed)
            (if (set.isEmpty()) emptyList() else listOf<Any>(getString(R.string.app_levels_changed)) + set) +
                (if (rest.isEmpty()) emptyList() else listOf<Any>(getString(R.string.app_levels_all)) + rest)
        }
        rows.notifyDataSetChanged()
    }

    private val rows = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (shown[position] is App) 0 else 1
        override fun isEnabled(position: Int) = shown[position] is App
        override fun areAllItemsEnabled() = false

        override fun getView(position: Int, convert: View?, parent: ViewGroup): View {
            val item = shown[position]
            if (item !is App) return (convert as? TextView ?: heading("")).apply { text = item as String }
            val row = convert as? AppRow ?: AppRow()
            row.bind(item)
            return row
        }
    }

    /** An app: its icon, its name, and its level when it isn't Normal. */
    private inner class AppRow : LinearLayout(host) {
        val icon = ImageView(context)
        val name = text("", 16f, weight = 500).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val level = text("", 13.5f, secondary = true)
        var bound: App? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = Ui.pressable(0, dp(16).toFloat(), c.ripple)
            addView(icon, LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) })
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(name)
                addView(level)
            }, LayoutParams(0, -2, 1f))
        }

        fun bind(a: App) {
            bound = a
            name.text = if (a.work) getString(R.string.app_levels_work, a.label) else a.label
            val l = source.appLevel(a.appId)
            val own = SeenChannels.channels(a.appId).count { source.channelLevel(a.appId, it.id) != null }
            level.text = buildList {
                if (l != Level.NORMAL) add(getString(levelLabel(l)))
                if (own > 0) add(resources.getQuantityString(R.plurals.app_level_channels_set, own, own))
            }.joinToString(" · ")
            level.visibility = if (level.text.isEmpty()) View.GONE else View.VISIBLE
            icon.setImageDrawable(null)
            iconOf(a) { d -> if (bound === a) icon.setImageDrawable(RoundedIcon(d)) }
        }
    }

    /** The time limit, a note on what levels do, and the search field, above the apps. */
    private fun header(): View = LinearLayout(host).apply {
        orientation = LinearLayout.VERTICAL
        val group = SettingGroup(context, c)
        group.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            // Settings' search finds it by this, as it does a page's titled rows.
            tag = R.string.priority_limit
            addView(text(getString(R.string.priority_limit), 16f, weight = 500))
            addView(text(getString(R.string.priority_limit_desc), 13.5f, secondary = true), gap(3))
            addView(limitChoices(), gap(12))
        }, Ui.lp())
        addView(group, gap(16))
        addView(text(getString(R.string.app_levels_note), 13f, secondary = true).apply { setPadding(dp(4), 0, dp(4), 0) }, gap(12))
        addView(c.appSearchBar(context, search, end = dp(16)), LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(20); bottomMargin = dp(4) })
    }

    /** 4 hours, 24 hours, 3 days, Never: one picked. */
    private fun limitChoices(): View {
        val labels = listOf(R.string.priority_limit_4h, R.string.priority_limit_24h, R.string.priority_limit_3d, R.string.priority_limit_never)
        val views = labels.map { l ->
            text(getString(l), 14f, weight = 500).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                minHeight = dp(40)
                setPadding(dp(6), dp(8), dp(6), dp(8))
            }
        }
        return c.segments(host, views, Prefs.PRIORITY_LIMITS.indexOf(Prefs.priorityLimitHours)) {
            Prefs.priorityLimitHours = Prefs.PRIORITY_LIMITS[it]
        }
    }

    // --- An app's page

    private fun showApp(a: App) {
        open = a
        hideKeyboard()
        val body = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(32))
        }
        fun render() {
            body.removeAllViews()
            val level = source.appLevel(a.appId)
            body.addView(heading(getString(R.string.app_level_this_app)))
            val group = SettingGroup(host, c)
            for (l in Level.entries) {
                group.addView(choiceRow(getString(levelLabel(l)), getString(levelDescription(l)), l == level) {
                    if (l != level) source.setAppLevel(a.appId, l)
                    render()
                }, Ui.lp())
            }
            body.addView(group, gap(4))
            val channels = SeenChannels.channels(a.appId)
            body.addView(heading(getString(R.string.app_level_channels)))
            if (channels.isNotEmpty()) {
                val excluded = level == Level.EXCLUDED
                val chGroup = SettingGroup(host, c)
                for (ch in channels) {
                    val own = source.channelLevel(a.appId, ch.id)
                    val trailing = own?.let { getString(levelLabel(it)) } ?: getString(R.string.level_same_as_app)
                    chGroup.addView(valueRow(ch.name, trailing, enabled = !excluded) {
                        pickChannelLevel(a, ch, own, level) { render() }
                    }, Ui.lp())
                }
                body.addView(chGroup, gap(4))
            }
            val note = if (level == Level.EXCLUDED && channels.isNotEmpty()) R.string.app_level_channels_excluded
            else R.string.app_level_channels_note
            body.addView(text(getString(note), 13f, secondary = true).apply { setPadding(dp(4), 0, dp(4), 0) }, gap(12))
        }
        render()
        removeAllViews()
        val title = if (a.work) getString(R.string.app_levels_work, a.label) else a.label
        addView(LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            addView(topBar(title), Ui.lp(h = dp(64)))
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(body)
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        }, LayoutParams(-1, -1))
        onPage(true)
    }

    private fun pickChannelLevel(a: App, ch: SeenChannels.Channel, own: Level?, app: Level, done: () -> Unit) {
        val options = listOf<Level?>(null) + Level.entries
        val labels = options.map { l ->
            if (l == null) getString(R.string.level_same_as_app_named, getString(levelLabel(app))) else getString(levelLabel(l))
        }
        android.app.AlertDialog.Builder(host)
            .setTitle(ch.name)
            .setSingleChoiceItems(labels.toTypedArray(), options.indexOf(own)) { d, i ->
                d.dismiss()
                if (options[i] != own) source.setChannelLevel(a.appId, ch.id, options[i])
                done()
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    // --- Pieces

    private fun topBar(title: String) = LinearLayout(host).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(16), 0)
        addView(c.iconButton(context, R.drawable.ic_arrow_back, R.string.close) { showList() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        addView(text(title, 22f).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
    }

    private fun heading(s: String) = text(s, 14f, weight = 600).apply {
        setTextColor(c.primary)
        setPadding(dp(12), dp(24), dp(12), dp(10))
    }

    /** A row picked from a set: its name, what it does, and a check when it's the one set. */
    private fun choiceRow(title: String, desc: String, on: Boolean, onClick: () -> Unit) = LinearLayout(host).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        minimumHeight = dp(56)
        isSelected = on
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(title, 16f, weight = 500).apply { if (on) setTextColor(c.primary) })
            addView(text(desc, 13.5f, secondary = true), gap(3))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_check)
            imageTintList = ColorStateList.valueOf(c.primary)
            visibility = if (on) View.VISIBLE else View.INVISIBLE
        }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(12) })
        setOnClickListener { onClick() }
    }

    /** A row with a value beside its name, greyed when [enabled] is false. */
    private fun valueRow(title: String, value: String, enabled: Boolean, onClick: () -> Unit) = LinearLayout(host).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        minimumHeight = dp(56)
        alpha = if (enabled) 1f else 0.5f
        addView(text(title, 16f, weight = 500), LinearLayout.LayoutParams(0, -2, 1f))
        addView(text(value, 14f, secondary = true), Ui.lp(-2).apply { marginStart = dp(16) })
        if (enabled) setOnClickListener { onClick() }
    }

    private fun hideKeyboard() {
        host.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
    }

    private fun text(s: CharSequence, sp: Float, weight: Int = 400, secondary: Boolean = false) =
        c.label(host, s, sp, weight, if (secondary) c.textSecondary else c.text)

    private fun gap(top: Int) = Ui.lp().apply { topMargin = dp(top) }

    /** [a]'s icon, badged for a work profile, loaded off the main thread and kept for the next bind. */
    private fun iconOf(a: App, done: (Drawable) -> Unit) {
        icons.get(a.appId)?.let { return done(it) }
        val ctx = host.applicationContext
        lane.run({
            val pm = ctx.packageManager
            runCatching {
                val la = ctx.getSystemService(android.content.pm.LauncherApps::class.java)
                val plain = la.getApplicationInfo(a.pkg, 0, a.user).loadIcon(pm)
                if (a.work) pm.getUserBadgedIcon(plain, a.user) else plain
            }.getOrNull()
        }) { d ->
            if (d == null) return@run
            icons.put(a.appId, d)
            done(d)
        }
    }

    // After every property above, which the list and its adapter use.
    init {
        search.onTyped { filter() }
        val head = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            addView(topSlot, Ui.lp())
            addView(header(), Ui.lp())
        }
        list = ListView(host).apply {
            divider = null
            selector = ColorDrawable(0)
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(16), 0, dp(16), dp(32))
            addHeaderView(head, null, false)
            adapter = rows
            setOnItemClickListener { _, _, i, _ -> (shown.getOrNull(i - headerViewsCount) as? App)?.let(::showApp) }
        }
        showList()
    }

    private fun getString(id: Int) = host.getString(id)
    private fun getString(id: Int, vararg args: Any) = host.getString(id, *args)

    companion object {
        /** UIDs per Android user; an appId keeps only the user's number. */
        private const val PER_USER_RANGE = 100000
        private val lane = Lane("chronotif-app-levels")
        private val icons = LruCache<String, Drawable>(96)

        /** [pkg] was installed or updated: its icons are read again. */
        fun packageChanged(pkg: String) {
            for (k in icons.snapshot().keys) if (k.substringBefore('|') == pkg) icons.remove(k)
        }

        /** The phone draws icons differently now, such as after a theme change. */
        fun dropIcons() = icons.evictAll()
    }
}
