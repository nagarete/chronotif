// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.chronotif.HyperOsSidebar
import app.chronotif.ListenerService
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.SearchSetup
import app.chronotif.StatusBarSwipe
import app.chronotif.Tutorial
import app.chronotif.Updater
import app.chronotif.core.SettingMatch
import app.chronotif.core.SupportAsk
import kotlin.math.abs

/**
 * Setup and settings, not needed in daily use (ADR 0043). Settings open on a home list of the
 * sections, each with a line on how it's set; a section opens as a page, and a part of it too
 * long to share that page opens as a page of its own from a row there. Back goes up one page at a
 * time. A wide screen keeps the home list beside the page. While a permission is missing,
 * Settings open on General instead.
 *
 * The look is Material 3: settings sit in rows joined into rounded groups, in colours built from
 * the Accent colour ([M3]). Each section's page is built in its own file (SettingsGeneral.kt and
 * the rest) from the rows in SettingsRows.kt.
 */
@Suppress("SetTextI18n")
class SetupActivity : Activity() {

    /**
     * Every page: the home list, the sections on it ([parent] HOME), and the pages a section's
     * rows open. Back goes to [parent].
     */
    internal enum class Page(val title: Int, val icon: Int, val parent: Page?) {
        HOME(R.string.settings_title, R.drawable.ic_section_general, null),
        GENERAL(R.string.setup_general, R.drawable.ic_section_general, HOME),
        PERMISSIONS(R.string.setup_permissions, R.drawable.ic_section_general, GENERAL),
        PANEL(R.string.setup_panel, R.drawable.ic_section_panel, HOME),
        HEADER(R.string.header_page, R.drawable.ic_section_panel, PANEL),
        APPEARANCE(R.string.setup_appearance, R.drawable.ic_section_appearance, HOME),
        OPEN(R.string.setup_open, R.drawable.ic_section_handle, HOME),
        HANDLE(R.string.handle_enabled, R.drawable.ic_section_handle, OPEN),
        SWIPE(R.string.status_swipe_title, R.drawable.ic_section_swipe, OPEN),
        LOCK(R.string.setup_lock, R.drawable.ic_lock, HOME),
        LOCK_CLOCK(R.string.lock_clock, R.drawable.ic_lock, LOCK),
        SHORTCUTS(R.string.lock_shortcuts, R.drawable.ic_lock, LOCK),
        SEARCH(R.string.setup_search, R.drawable.ic_search, HOME),
        SEARCH_FINDS(R.string.search_finds, R.drawable.ic_search, SEARCH),
        UPDATES(R.string.setup_updates, R.drawable.ic_section_updates, HOME),
        HELP(R.string.setup_help, R.drawable.ic_section_help, HOME),
        TUTORIAL(R.string.setup_tutorial, R.drawable.ic_section_tutorial, HELP),
        TIPS(R.string.setup_tips, R.drawable.ic_section_tips, HELP),
        SEARCH_CAN_DO(R.string.search_can_do, R.drawable.ic_search, HELP),
        FEEDBACK(R.string.setup_feedback, R.drawable.ic_section_feedback, HELP),
        ABOUT(R.string.setup_about, R.drawable.ic_section_about, HOME),
        SUPPORT(R.string.setup_support, R.drawable.ic_section_support, ABOUT),
        ;

        /** The section this page belongs to: itself for a section. */
        val section: Page get() = if (parent == null || parent == HOME) this else parent.section
    }

    /** The open page's content. */
    internal lateinit var body: LinearLayout
    internal lateinit var page: ScrollView
    /** Above the page and outside its scroll: what a page keeps in view, such as Appearance's preview. */
    internal lateinit var pinned: FrameLayout
    /** Where the setting helpers add their rows: a [SettingGroup], or [body] between groups. */
    internal lateinit var target: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var upButton: View
    private lateinit var searchButton: View
    /** The home list beside the page on a wide screen; on a narrow one it's the HOME page. */
    private var homePane: LinearLayout? = null
    internal var homeWidth = 0
    /** Wide enough for the home list to stay beside the page. */
    internal var wide = false
    internal var current = Page.HOME
    /** Where each page was scrolled to, so going back up returns there. */
    private val scrolls = HashMap<Page, Int>()
    internal val refreshers = ArrayList<() -> Unit>()
    internal val isXiaomi = Build.MANUFACTURER.equals("xiaomi", true) ||
        Build.BRAND.lowercase() in setOf("xiaomi", "redmi", "poco")

    companion object {
        /** The page to open on, by its [Page] name, rather than the home list. */
        private const val EXTRA_PAGE = "app.chronotif.settings_page"

        /** Settings, opened on [page] (a [Page] name), from outside an activity. */
        fun intent(context: Context, page: String? = null): Intent =
            Intent(context, SetupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .apply { if (page != null) putExtra(EXTRA_PAGE, page) }

        /** A listener the system is still binding looks disconnected for a moment after launch. */
        private const val SETTLE_MS = 2000L
        /** How long after the first Back a second one leaves settings; a short toast's length. */
        private const val LEAVE_WINDOW_MS = 2000L
        internal const val REQUEST_SEARCH_PERMISSION = 10
        private const val REQUEST_SPEECH = 1
        /** Results shown at most; more means the query is too short to be useful. */
        private const val RESULTS = 30
        /** Every field Usage data sends, for people using the app. */
        internal const val USAGE_DATA_DOC = "https://github.com/nagarete/chronotif/blob/main/docs/usage-data.md"
        internal const val NEW_ISSUE = "https://github.com/nagarete/chronotif/issues/new/choose"
        // The Play build leaves this link and the Support sheet out (ADR 0021).
        internal const val KOFI = "https://ko-fi.com/nagarete"

        /** The open page and its scroll, kept through a recreate. */
        private const val PAGE = "page"
        private const val SCROLL = "scroll"
    }

    internal var settled = false
    private val settle = Runnable {
        settled = true
        refreshAll()
    }

    internal val c by lazy { M3(this) }

    /** Light or dark as picked in General, or as the system is: the whole screen, system parts too. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val night = when (Prefs.settingsTheme) {
            Prefs.THEME_LIGHT -> android.content.res.Configuration.UI_MODE_NIGHT_NO
            Prefs.THEME_DARK -> android.content.res.Configuration.UI_MODE_NIGHT_YES
            else -> return
        }
        applyOverrideConfiguration(android.content.res.Configuration().apply {
            uiMode = (base.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(window)
        window.decorView.setBackgroundColor(c.surface)
        val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (c.dark) 0 else light, light)
        wide = resources.configuration.screenWidthDp >= 600
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(32))
        }
        target = body
        page = ScrollView(this).apply {
            addView(body)
            isVerticalScrollBarEnabled = false
        }
        pinned = FrameLayout(this).apply { visibility = View.GONE }
        val main = FrameLayout(this).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(topBar(), Ui.lp(h = dp(64)))
                addView(pinned, Ui.lp().apply { setMargins(dp(16), 0, dp(16), dp(4)) })
                addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
            }, FrameLayout.LayoutParams(-1, -1))
            addView(searchLayer(), FrameLayout.LayoutParams(-1, -1))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (wide) {
            homeWidth = dp(320)
            val list = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(12), dp(16))
            }
            homePane = list
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply { setColor(c.sheet) }
                addView(text(getString(R.string.settings_title), 22f, weight = 500).apply {
                    setPadding(dp(28), dp(16), dp(16), dp(12))
                })
                addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) },
                    LinearLayout.LayoutParams(-1, 0, 1f))
            }, LinearLayout.LayoutParams(homeWidth, -1))
        }
        row.addView(main, LinearLayout.LayoutParams(0, -1, 1f))
        val root = FrameLayout(this)
        root.addView(row, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            row.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            // Results, and a page's text fields (Send feedback), end above the keyboard.
            val ime = maxOf(0, insets.getInsets(WindowInsets.Type.ime()).bottom - bars.bottom)
            searchLayer.setPadding(0, 0, 0, ime)
            page.setPadding(page.paddingLeft, page.paddingTop, page.paddingRight, ime)
            insets
        }
        setContentView(root)
        val asked = savedInstanceState?.getString(PAGE) ?: intent.getStringExtra(EXTRA_PAGE)
        current = when {
            // Back where it was after a rotation, or a recreate for Settings' new colours.
            savedInstanceState != null -> Page.entries.firstOrNull { it.name == asked } ?: Page.HOME
            missingPermission() -> Page.GENERAL
            else -> Page.entries.firstOrNull { it.name == asked } ?: Page.HOME
        }
        // A wide screen shows the home list beside the page, so the page is a section's.
        if (wide && current == Page.HOME) current = Page.GENERAL
        show(current)
        savedInstanceState?.getInt(SCROLL)?.let { y -> page.post { page.scrollTo(0, y) } }
        renderHome()
        updateBack()
        // A fresh open only: not a rotation or a recreate for new colours, not mid-setup or mid-Tutorial.
        if (savedInstanceState == null && !missingPermission() && Tutorial.run == null &&
            SupportAsk.due(System.currentTimeMillis(), Prefs.supportSince, Prefs.supportShown, Prefs.supportTapped)
        ) askSupport(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(PAGE, current.name)
        outState.putInt(SCROLL, page.scrollY)
    }

    /** The Updates page follows the updater only while Settings is in front, so a download never holds its views. */
    private val onUpdater = { if (current == Page.UPDATES) refreshAll() }

    /** Search's pages follow the dictionary's download the same way. */
    private val onDictionary = { if (current.section == Page.SEARCH) refreshAll() }

    override fun onResume() {
        super.onResume()
        // Back from Android's settings, a permission may have changed.
        refreshAll()
        // Back from granting a permission (e.g. display over other apps): let the strip re-check.
        StatusBarSwipe.instance?.refresh()
        Updater.foreground = true
        Updater.watch(onUpdater)
        app.chronotif.Dictionary.watch(onDictionary)
        body.postDelayed(settle, SETTLE_MS)
    }

    override fun onPause() {
        super.onPause()
        body.removeCallbacks(settle)
        settled = false
        // Coming back to settings starts over: one Back doesn't leave.
        disarm()
        Updater.foreground = false
        Updater.unwatch(onUpdater)
        app.chronotif.Dictionary.unwatch(onDictionary)

        // Settings changed here may change how the panel looks; the next open builds it afresh.
        Panel.drop()
    }

    // --- Back ---

    /**
     * Back closes the Support sheet or search, then goes up a page. Leaving settings from the top
     * takes a second Back: the first only says so, since one stray edge swipe shouldn't drop the
     * user out.
     */
    private val onBack = if (Build.VERSION.SDK_INT >= 33) android.window.OnBackInvokedCallback { back() } else null
    private var backRegistered = false
    /** Within [LEAVE_WINDOW_MS] of the first Back, so the next one leaves. */
    private var leaveArmed = false
    private var leaveToast: android.widget.Toast? = null
    private val disarmLeave = Runnable {
        leaveArmed = false
        updateBack()
    }

    /** A page above this one to go back to: none on the home list, nor on a section beside it. */
    private fun canGoUp() = current.parent != null && !(wide && current.parent == Page.HOME)

    private fun backCloses() = supportSheet != null || searching || canGoUp()

    /** Back stays in settings: it closes something, goes up, or it's the first of the two that leave. */
    private fun backStays() = backCloses() || !leaveArmed

    private fun back() {
        when {
            supportSheet != null -> closeSupportSheet()
            searching -> closeSearch()
            canGoUp() -> up()
            else -> armLeave()
        }
    }

    private fun armLeave() {
        leaveArmed = true
        leaveToast?.cancel()
        leaveToast = android.widget.Toast.makeText(this, R.string.settings_back_again, android.widget.Toast.LENGTH_SHORT)
            .also { it.show() }
        body.removeCallbacks(disarmLeave)
        body.postDelayed(disarmLeave, LEAVE_WINDOW_MS)
        // The second Back goes to Android, so it gets the predictive back-to-home animation.
        updateBack()
    }

    private fun disarm() {
        body.removeCallbacks(disarmLeave)
        leaveToast?.cancel()
        leaveToast = null
        leaveArmed = false
        updateBack()
    }

    internal fun updateBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val want = backStays()
        if (want == backRegistered) return
        backRegistered = want
        if (want) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, onBack!!)
        } else {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(onBack!!)
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // Before Android 13, and where the system still sends Back as a key, it arrives here.
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK && backStays()) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) back()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    internal fun refreshAll() {
        refreshers.forEach { it() }
        renderHome()
    }

    // --- Setup state ---

    /** Notification access and display over other apps: without them Chronotif can't work. */
    internal fun missingPermission() = !ListenerService.isEnabled(this) || !Settings.canDrawOverlays(this)

    internal fun disconnected() = settled && ListenerService.isEnabled(this) && ListenerService.instance == null

    private fun listenerReady() = ListenerService.isEnabled(this) && !disconnected()

    /** The setup steps done, out of [SETUP_STEPS]: notification access (connected), and display over other apps. */
    internal fun stepsDone() = listOf(listenerReady(), Settings.canDrawOverlays(this)).count { it }

    // --- Pages ---

    /** Opens [p], from a row on the page above it, the home list or a search result. */
    internal fun go(p: Page) {
        if (p == current) return
        val down = generateSequence(p) { it.parent }.contains(current)
        scrolls[current] = page.scrollY
        current = p
        show(p)
        if (!down) scrolls[p]?.let { y -> page.post { page.scrollTo(0, y) } }
        // Into a page from the right, back out of one from the left (Material's shared axis).
        val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val from = dp(32).toFloat() * (if (down) 1 else -1) * (if (rtl) -1 else 1)
        body.translationX = from
        body.alpha = 0f
        body.animate().translationX(0f).alpha(1f).setDuration(Motion.ms(220))
            .setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
        renderHome()
        updateBack()
    }

    private fun up() {
        current.parent?.let(::go)
    }

    /** Opens [name], a [Page] name: for tests, which reach pages the way the rows do. */
    internal fun openPage(name: String) = go(Page.valueOf(name))

    internal val currentPage: String get() = current.name

    private fun show(p: Page) {
        body.removeAllViews()
        pinned.removeAllViews()
        pinned.visibility = View.GONE
        refreshers.clear()
        pendingPermission.clear()
        target = body
        titleView.text = getString(p.title)
        val home = p == Page.HOME
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (home) 30f else 22f)
        upButton.visibility = if (canGoUp()) View.VISIBLE else View.GONE
        searchButton.visibility = if (home) View.GONE else View.VISIBLE
        build(p)
        refreshers.forEach { it() }
        reshapeGroups()
        page.scrollTo(0, 0)
    }

    private fun build(p: Page) {
        when (p) {
            Page.HOME -> {
                body.addView(searchBar(), Ui.lp(h = dp(56)).apply { setMargins(0, dp(4), 0, dp(8)) })
                homeList(body)
            }
            Page.GENERAL -> general()
            Page.PERMISSIONS -> permissions()
            Page.PANEL -> panel()
            Page.HEADER -> header()
            Page.APPEARANCE -> appearance()
            Page.OPEN -> waysToOpen()
            Page.HANDLE -> handle()
            Page.SWIPE -> swipe()
            Page.LOCK -> lock()
            Page.LOCK_CLOCK -> lockClock()
            Page.SHORTCUTS -> lockShortcuts()
            Page.SEARCH -> search()
            Page.SEARCH_FINDS -> searchFinds()
            Page.UPDATES -> updates()
            Page.HELP -> help()
            Page.TUTORIAL -> tutorial()
            Page.TIPS -> tips()
            Page.SEARCH_CAN_DO -> searchCanDo()
            Page.FEEDBACK -> FeedbackForm(this, c) { open(Intent(Intent.ACTION_VIEW, Uri.parse(NEW_ISSUE))) }.build(body)
            Page.ABOUT -> about()
            Page.SUPPORT -> support()
        }
    }

    private fun reshapeGroups() {
        for (i in 0 until body.childCount) (body.getChildAt(i) as? SettingGroup)?.reshape()
    }

    /** Builds [current] again where it was scrolled to, after a change its previews show. */
    internal fun reshow() {
        val y = page.scrollY
        show(current)
        page.post { page.scrollTo(0, y) }
        renderHome()
    }

    /** The bar over every page: Back to the page above, the page's name, and search. */
    private fun topBar() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(8), 0)
        upButton = ImageView(context).apply {
            setImageResource(R.drawable.ic_arrow_back)
            imageTintList = ColorStateList.valueOf(c.text)
            scaleType = ImageView.ScaleType.CENTER
            background = c.pressable(0, dp(24).toFloat())
            contentDescription = getString(R.string.settings_up)
            setOnClickListener { up() }
        }
        addView(upButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        titleView = text("", 22f).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(12), 0, dp(4), 0)
        }
        addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
        searchButton = ImageView(context).apply {
            setImageResource(R.drawable.ic_search)
            imageTintList = ColorStateList.valueOf(c.text)
            scaleType = ImageView.ScaleType.CENTER
            background = c.pressable(0, dp(24).toFloat())
            contentDescription = getString(R.string.settings_search_hint)
            setOnClickListener { openSearch() }
        }
        addView(searchButton, LinearLayout.LayoutParams(dp(48), dp(48)))
    }

    // --- Home list ---

    /** The sections, as the home list shows them: the settings, then help and about. */
    private val sections = listOf(
        listOf(Page.GENERAL, Page.PANEL, Page.APPEARANCE, Page.OPEN, Page.LOCK, Page.SEARCH, Page.UPDATES),
        listOf(Page.HELP, Page.ABOUT),
    )

    /** The home list beside the page on a wide screen, kept in step with the settings. */
    private fun renderHome() {
        val pane = homePane ?: return
        pane.removeAllViews()
        pane.addView(searchBar(), Ui.lp(h = dp(56)).apply { setMargins(dp(4), 0, dp(4), dp(8)) })
        homeList(pane)
    }

    /** The sections in their groups, each a row with its icon, its name and how it's set. */
    private fun homeList(into: LinearLayout) {
        for (group in sections) {
            val g = SettingGroup(this, c)
            into.addView(g, gap(8))
            for (s in group) g.addView(homeRow(s), Ui.lp())
            g.reshape()
        }
    }

    private fun homeRow(s: Page): View {
        val on = wide && s == current.section
        val missing = when (s) {
            Page.GENERAL -> SETUP_STEPS - stepsDone()
            Page.SEARCH -> SearchSetup.left(this)
            else -> 0
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(72)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            tag = s
            addView(ImageView(context).apply {
                setImageResource(s.icon)
                imageTintList = ColorStateList.valueOf(c.onPrimaryContainer)
                scaleType = ImageView.ScaleType.CENTER
                background = Ui.rounded(if (on) c.primary else c.primaryContainer, dp(20).toFloat())
                if (on) imageTintList = ColorStateList.valueOf(c.onPrimary)
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(getString(s.title), 16f, weight = if (on) 600 else 500).apply { maxLines = 1 })
                addView(text(homeSummary(s), 13.5f, secondary = true).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, gap(2))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(16) })
            if (missing > 0) addView(text(missing.toString(), 11f, weight = 700).apply {
                setTextColor(c.onErrorContainer)
                gravity = Gravity.CENTER
                minWidth = dp(20)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = Ui.rounded(c.errorContainer, dp(10).toFloat())
            }, Ui.lp(-2).apply { marginStart = dp(8) })
            isSelected = on
            setOnClickListener { go(s) }
        }
    }

    /** A section's line on the home list: how it's set, where that fits in a line, else what's in it. */
    private fun homeSummary(s: Page): String = when (s) {
        Page.GENERAL -> when {
            stepsDone() < SETUP_STEPS -> resources.getQuantityString(R.plurals.setup_steps_left,
                SETUP_STEPS - stepsDone(), SETUP_STEPS - stepsDone())
            !Prefs.enabled -> getString(R.string.home_general_off)
            else -> getString(R.string.home_general_on, getString(themes[themeIndex()].second))
        }
        Page.PANEL -> getString(R.string.home_panel)
        Page.APPEARANCE -> getString(R.string.home_appearance, styleName(), picked(accents, Prefs.accent) ?: "")
        Page.OPEN -> getString(R.string.home_open)
        Page.LOCK -> lockModes.getOrNull(Prefs.lockMode)?.let(::getString) ?: ""
        Page.SEARCH -> SearchSetup.left(this).let { left ->
            if (left > 0) resources.getQuantityString(R.plurals.setup_steps_left, left, left)
            else getString(R.string.home_search, getString(engines.getOrElse(Prefs.searchEngine) { engines[0] }))
        }
        Page.UPDATES -> getString(R.string.home_updates,
            getString(if (Prefs.nightlyUpdates) R.string.update_nightly else R.string.update_stable),
            getString(if (Prefs.autoUpdate) R.string.home_updates_auto else R.string.home_updates_ask))
        Page.HELP -> getString(R.string.home_help)
        Page.ABOUT -> getString(R.string.home_about)
        else -> ""
    }

    // --- Shared ---

    /**
     * A setting changed. The panel can open over settings (edge handle, Open panel) while this
     * screen stays resumed, so the kept panel goes now, not only in [onPause]: the next open
     * builds one that shows the change.
     */
    internal fun changed() {
        Panel.drop()
        renderHome()
    }

    internal fun applyHandle() {
        ListenerService.instance?.refreshHandle()
    }

    internal fun openListenerSettings() {
        // Granted but not connected (process killed and never rebound): ask for a rebind first.
        if (ListenerService.isEnabled(this) && ListenerService.instance == null) {
            try {
                NotificationListenerService.requestRebind(ComponentName(this, ListenerService::class.java))
            } catch (_: RuntimeException) {
            }
        }
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(this, ListenerService::class.java).flattenToString(),
        )
        if (!tryOpen(detail)) open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    /** Opens a settings screen, falling back to this app's info page. */
    internal fun open(intent: Intent) {
        if (!tryOpen(intent)) {
            tryOpen(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    internal fun tryOpen(intent: Intent) = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    // --- Permissions asked for from a page ---

    /** What to do with a permission answer, by request code: a switch waits on each. */
    internal val pendingPermission = HashMap<Int, (Boolean) -> Unit>()

    internal fun granted(permission: String) =
        checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val answer = pendingPermission[requestCode] ?: return
        // Files asks for photos, videos and music at once; any one of them is enough.
        val granted = grantResults.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
        answer(granted)
        refreshAll()
        if (!granted && permissions.firstOrNull()?.let(::shouldShowRequestPermissionRationale) == false) {
            android.widget.Toast.makeText(this, R.string.search_permission_denied, android.widget.Toast.LENGTH_LONG).show()
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    // --- Search ---

    /** One searchable setting: a row on a page, or the page itself (no [title] row). */
    private class Entry(
        val page: Page,
        val title: Int?,
        val label: String,
        val path: String,
        val doc: SettingMatch.Doc,
    )

    /** Every setting, read from res/xml/settings_search.xml when search opens; see [buildIndex]. */
    private var index: List<Entry>? = null

    private var searching = false
    private lateinit var searchLayer: LinearLayout
    private lateinit var query: android.widget.EditText
    private lateinit var results: LinearLayout
    private lateinit var resultsScroll: ScrollView
    private lateinit var clearQuery: View

    private val speech by lazy {
        Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, getString(R.string.settings_search_hint))
    }

    /** Voice input is Android's: its speech service listens and hands back the words. */
    private val canSpeak by lazy { packageManager.resolveActivity(speech, 0) != null }

    private fun listen() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(speech, REQUEST_SPEECH)
        } catch (e: RuntimeException) {
            // ActivityNotFoundException, or a SecurityException from a speech app that isn't exported.
            android.util.Log.w("SetupActivity", "Couldn't start voice input", e)
            android.widget.Toast.makeText(this, R.string.voice_unavailable, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SPEECH || resultCode != RESULT_OK) return
        val said = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
        openSearch(said)
    }

    private fun micButton() = ImageView(this).apply {
        setImageResource(R.drawable.ic_mic)
        imageTintList = ColorStateList.valueOf(c.textSecondary)
        scaleType = ImageView.ScaleType.CENTER
        background = c.pressable(0, dp(24).toFloat())
        contentDescription = getString(R.string.settings_search_voice)
        setOnClickListener { listen() }
    }

    /** The field at the top of the home list that opens search. */
    private fun searchBar() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(4), 0)
        background = c.pressable(c.high, dp(28).toFloat())
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_search)
            imageTintList = ColorStateList.valueOf(c.textSecondary)
            scaleType = ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        addView(text(getString(R.string.settings_search_hint), 16f, secondary = true).apply {
            setPadding(dp(4), 0, 0, 0)
            maxLines = 1
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (canSpeak) addView(micButton(), LinearLayout.LayoutParams(dp(48), dp(48)))
        contentDescription = getString(R.string.settings_search_hint)
        setOnClickListener { openSearch() }
    }

    /** Search over the page: a field, and results that change as you type. */
    private fun searchLayer(): View {
        query = android.widget.EditText(this).apply {
            background = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(c.text)
            setHintTextColor(c.textSecondary)
            hint = getString(R.string.settings_search_hint)
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(dp(4), 0, dp(4), 0)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    if (searching) showResults()
                }
            })
            setOnEditorActionListener { _, _, _ ->
                resultRows.firstOrNull()?.view?.takeIf { it.visibility == View.VISIBLE }?.performClick()
                true
            }
        }
        clearQuery = ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(c.textSecondary)
            scaleType = ImageView.ScaleType.CENTER
            background = c.pressable(0, dp(24).toFloat())
            contentDescription = getString(R.string.clear)
            setOnClickListener { query.setText("") }
        }
        results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(24))
        }
        resultsScroll = ScrollView(this).apply {
            addView(results)
            isVerticalScrollBarEnabled = false
            // Scrolling the results puts the keyboard away, so more of them show.
            setOnScrollChangeListener { _, _, y, _, oldY -> if (abs(y - oldY) > 0 && y > dp(8)) hideKeyboard() }
        }
        searchLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c.high)
            visibility = View.GONE
            isClickable = true
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_arrow_back)
                    imageTintList = ColorStateList.valueOf(c.text)
                    scaleType = ImageView.ScaleType.CENTER
                    background = c.pressable(0, dp(24).toFloat())
                    contentDescription = getString(R.string.close)
                    setOnClickListener { closeSearch() }
                }, LinearLayout.LayoutParams(dp(48), dp(48)))
                addView(query, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(clearQuery, LinearLayout.LayoutParams(dp(48), dp(48)))
                if (canSpeak) addView(micButton(), LinearLayout.LayoutParams(dp(48), dp(48)))
            }, Ui.lp())
            addView(View(context).apply { setBackgroundColor(c.highest) }, Ui.lp(h = dp(1)))
            addView(resultsScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        return searchLayer
    }

    private fun openSearch(text: String? = null) {
        searching = true
        updateBack()
        searchLayer.visibility = View.VISIBLE
        query.setText(text ?: "")
        query.setSelection(query.text.length)
        showResults()
        // The index and the result rows are ready before the first letter: made once search has
        // drawn, not on the keystroke.
        searchLayer.postOnAnimation {
            searchLayer.post {
                if (!searching) return@post
                index = buildIndex()
                for (i in resultRows.size until RESULTS) resultRow(i).view.visibility = View.GONE
            }
        }
        if (text == null) {
            query.requestFocus()
            query.post {
                getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                    .showSoftInput(query, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun closeSearch() {
        if (!searching) return
        searching = false
        updateBack()
        hideKeyboard()
        query.clearFocus()
        searchLayer.visibility = View.GONE
    }

    private fun hideKeyboard() {
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            .hideSoftInputFromWindow(query.windowToken, 0)
    }

    /** Where [p] is, for a result: its section, then each page down to it ("Ways to open › Edge handle"). */
    private fun pathOf(p: Page): String =
        generateSequence(p) { it.parent }.takeWhile { it != Page.HOME }.toList().asReversed()
            .joinToString(" › ") { getString(it.title) }

    /**
     * Reads the settings from res/xml/settings_search.xml, each page also findable by its name,
     * without building any page: a row's words are its page, group, description and keywords.
     * Rows a page shows only sometimes ("when") are left out while it doesn't.
     */
    private fun buildIndex(): List<Entry> {
        val out = ArrayList<Entry>()
        val p = resources.getXml(R.xml.settings_search)
        fun res(name: String) = p.getAttributeResourceValue(null, name, 0).takeIf { it != 0 }
        // Every condition listed, separated by spaces, holds.
        fun shown() = p.getAttributeValue(null, "when")?.split(' ')?.all { condition ->
            when (condition) {
                "xiaomi" -> isXiaomi
                "setup_missing" -> missingPermission()
                "setup_done" -> !missingPermission()
                "usage_notice" -> !Prefs.usageNoticed
                "auto_update_notice" -> Prefs.autoUpdate && !Prefs.autoUpdateNoticed
                "haptics_off" -> !app.chronotif.Haptics.on(this)
                "lens_missing" -> !app.chronotif.GoogleLens.installed(this)
                "sidebar_blocks_back" -> HyperOsSidebar.blocksBack(this)
                "search_setup_left" -> SearchSetup.left(this) > 0
                else -> error("Unknown when in settings_search.xml: $condition")
            }
        } ?: true
        try {
            var page = Page.GENERAL
            var pageShown = true
            var pageStart = 0
            var pageKeywords: String? = null
            var heading: Int? = null
            var groupShown = true
            while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> when (p.name) {
                        "page" -> {
                            page = Page.valueOf(p.getAttributeValue(null, "name"))
                            pageShown = shown()
                            pageStart = out.size
                            pageKeywords = res("keywords")?.let(::getString)
                        }
                        "group" -> {
                            heading = res("heading")
                            groupShown = shown()
                        }
                        "setting" -> if (pageShown && groupShown && shown()) {
                            val title = res("title") ?: error("A setting without a title in settings_search.xml")
                            val label = labelOf(title)
                            val desc = when (title) {
                                R.string.fingerprint_fit -> fingerprintDesc()
                                R.string.search_definitions -> definitionsDesc()
                                else -> res("summary")?.let(::getString)
                            }
                            val pageName = pathOf(page)
                            val headingName = heading?.let(::getString)
                            val path = if (headingName != null) "$pageName › $headingName" else pageName
                            val other = listOfNotNull(pageName, headingName, desc, res("keywords")?.let(::getString)).joinToString(" ")
                            out += Entry(page, title, label, path, SettingMatch.Doc(label, other))
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> when (p.name) {
                        "group" -> {
                            heading = null
                            groupShown = true
                        }
                        // The page itself, unless a row already has its name (Edge handle's switch).
                        "page" -> {
                            val name = getString(page.title)
                            if (pageShown && out.subList(pageStart, out.size).none { it.label == name }) {
                                val where = page.parent?.takeIf { it != Page.HOME }?.let(::pathOf)
                                    ?: getString(R.string.settings_search_page)
                                out.add(pageStart, Entry(page, null, name, where, SettingMatch.Doc(name, pageKeywords ?: "")))
                            }
                            pageShown = true
                        }
                    }
                }
            }
        } finally {
            p.close()
        }
        return out
    }

    /** A row's name as its page shows it: a slider's carries its value. */
    private fun labelOf(title: Int): String = when (title) {
        R.string.header_clock_size -> clockSizeLabel(Prefs.headerClockSize)
        R.string.lock_clock_position -> lockClockPositionLabel(Prefs.lockClockPosition)
        R.string.lock_clock_size -> getString(R.string.lock_clock_size, Prefs.lockClockSize)
        R.string.handle_opacity -> opacityLabel(Prefs.handleOpacity)
        R.string.appearance_blur -> blurLabel(Prefs.blur)
        R.string.appearance_dim -> getString(R.string.appearance_dim, dimNow())
        R.string.appearance_opacity -> getString(R.string.appearance_opacity, Prefs.cardOpacity)
        else -> getString(title)
    }

    /**
     * What a setting is set to, for a shown result: a switch's On or Off, or the picked option's
     * name, read from the setting itself. Null for a row that shows no value.
     */
    private fun valueOf(e: Entry): String? {
        fun onOff(on: Boolean) = getString(if (on) R.string.value_on else R.string.value_off)
        return when (e.title) {
            R.string.enabled -> onOff(Prefs.enabled)
            R.string.settings_theme -> getString(themes[themeIndex()].second)
            R.string.header_clock -> onOff(Prefs.headerClock)
            R.string.header_date_position -> getString(if (Prefs.headerDateBeside) R.string.header_date_beside else R.string.header_date_under)
            R.string.header_date_align -> dateAligns.getOrNull(Prefs.headerDateAlign)?.let(::getString)
            R.string.header_weekday -> onOff(Prefs.headerWeekday)
            R.string.header_year -> onOff(Prefs.headerYear)
            R.string.header_short_names -> onOff(Prefs.headerShortNames)
            R.string.header_settings -> onOff(Prefs.headerSettings)
            R.string.swipe_to_clear -> onOff(Prefs.swipeToClear)
            R.string.appearance_style -> styleName()
            R.string.appearance_finish -> picked(finishes, Prefs.finish)
            R.string.appearance_card_colour -> picked(cardColours, Prefs.cardColour)
            R.string.appearance_accent -> picked(accents, Prefs.accent)
            R.string.animation_speed -> getString(when (Prefs.animationSpeed) {
                Prefs.ANIMATION_NORMAL -> R.string.animation_normal
                Prefs.ANIMATION_RELAXED -> R.string.animation_relaxed
                else -> R.string.animation_quick
            })
            R.string.handle_enabled -> onOff(Prefs.handleEnabled)
            R.string.handle_side -> getString(if (Prefs.handleRight) R.string.side_right else R.string.side_left)
            R.string.handle_shape -> shapes.firstOrNull { it.second == Prefs.handleShape }?.let { getString(it.first) }
            R.string.handle_fill -> picked(looks, Prefs.handleLook)
            R.string.handle_colour -> picked(usualColours, Prefs.handleColour)
            R.string.handle_new_colour -> picked(newColours, Prefs.handleNewColour)
            R.string.handle_landscape -> onOff(Prefs.handleHideLandscape)
            R.string.status_swipe_enabled -> onOff(Prefs.statusSwipeEnabled)
            R.string.lock_mode -> lockModes.getOrNull(Prefs.lockMode)?.let(::getString)
            R.string.lock_privacy -> onOff(Prefs.lockHideContent)
            R.string.lock_double_tap -> onOff(Prefs.lockDoubleTapSleep)
            R.string.search_pull_down -> onOff(Prefs.pullDownSearch)
            R.string.search_suggestions_switch -> onOff(Prefs.searchSuggestions)
            R.string.search_engine -> engines.getOrNull(Prefs.searchEngine)?.let(::getString)
            R.string.search_find_contacts -> onOff(Prefs.searchContacts && granted(android.Manifest.permission.READ_CONTACTS))
            R.string.search_calls -> onOff(Prefs.searchCalls && granted(android.Manifest.permission.CALL_PHONE))
            R.string.search_currency_rates -> onOff(Prefs.currencyRates)
            R.string.search_definitions -> onOff(Prefs.definitions)
            R.string.search_find_calendar -> onOff(Prefs.searchCalendar && granted(android.Manifest.permission.READ_CALENDAR))
            R.string.search_find_files -> onOff(app.chronotif.Files.on(this))
            R.string.update_channel_label -> getString(if (Prefs.nightlyUpdates) R.string.update_nightly else R.string.update_stable)
            R.string.update_auto -> onOff(Prefs.autoUpdate)
            R.string.usage_data -> onOff(Prefs.usageData)
            else -> null
        }
    }

    /** Every search result's page, title and value, for a test to hold the index to the pages. */
    internal fun searchIndex(): List<Triple<String, Int?, String?>> =
        buildIndex().map { Triple(it.page.name, it.title, valueOf(it)) }

    /** Result rows, made once and reused, so typing only rebinds them. */
    private class ResultRow(val view: LinearLayout, val icon: ImageView, val label: TextView, val path: TextView, val value: TextView)
    private val resultRows = ArrayList<ResultRow>()
    private var noResults: TextView? = null

    private fun resultRow(i: Int): ResultRow {
        resultRows.getOrNull(i)?.let { return it }
        val icon = ImageView(this).apply {
            imageTintList = ColorStateList.valueOf(c.textSecondary)
            scaleType = ImageView.ScaleType.CENTER
        }
        val label = text("", 16f).apply { maxLines = 2 }
        val path = text("", 13f, secondary = true).apply { maxLines = 1 }
        val value = text("", 13f, secondary = true).apply {
            maxLines = 1
            maxWidth = dp(120)
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = c.pressable(0, 0f)
            addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label)
                addView(path, gap(2))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(20) })
            addView(value, Ui.lp(-2).apply { marginStart = dp(12) })
        }
        results.addView(view, i, Ui.lp())
        return ResultRow(view, icon, label, path, value).also { resultRows += it }
    }

    private fun bind(i: Int, p: Page, label: String, path: String?, value: String?, typed: String, onClick: () -> Unit) {
        val r = resultRow(i)
        r.icon.setImageResource(p.section.icon)
        r.label.text = highlight(label, typed)
        r.path.text = path
        r.path.visibility = if (path == null) View.GONE else View.VISIBLE
        r.value.text = value
        r.value.visibility = if (value == null) View.GONE else View.VISIBLE
        r.view.setTag(R.id.search_entry, p)
        r.view.setOnClickListener { onClick() }
        r.view.visibility = View.VISIBLE
    }

    private fun showResults() {
        val typed = query.text.toString()
        clearQuery.visibility = if (typed.isEmpty()) View.GONE else View.VISIBLE
        resultsScroll.scrollTo(0, 0)
        var shown = 0
        if (typed.isBlank()) {
            // Before typing: the sections, as on the home list.
            for (s in sections.flatten()) bind(shown++, s, getString(s.title), null, null, typed) { closeSearch(); go(s) }
        } else {
            val all = index ?: buildIndex().also { index = it }
            for (e in SettingMatch.search(all, typed, RESULTS) { it.doc }) {
                bind(shown++, e.page, e.label, e.path, valueOf(e), typed) { pick(e) }
            }
        }
        for (i in shown until resultRows.size) resultRows[i].view.visibility = View.GONE
        val none = noResults ?: text("", 15f, secondary = true).apply {
            setPadding(dp(24), dp(20), dp(24), dp(20))
            results.addView(this, Ui.lp())
            noResults = this
        }
        none.text = if (shown == 0) getString(R.string.settings_search_none, typed.trim()) else ""
        none.visibility = if (shown == 0) View.VISIBLE else View.GONE
    }

    /** The typed text, where the name has it, in bold and the accent colour. */
    private fun highlight(label: String, typed: String): CharSequence {
        val q = typed.trim()
        val at = if (q.isEmpty()) -1 else label.indexOf(q, ignoreCase = true)
        if (at < 0) return label
        return android.text.SpannableString(label).apply {
            setSpan(android.text.style.StyleSpan(Typeface.BOLD), at, at + q.length, 0)
            setSpan(android.text.style.ForegroundColorSpan(c.primary), at, at + q.length, 0)
        }
    }

    /** Opens a result's page, scrolled to its row, which flashes so the eye finds it. */
    private fun pick(e: Entry) {
        closeSearch()
        go(e.page)
        val title = e.title ?: return
        page.post {
            val row = body.findViewWithTag<View>(title) ?: return@post
            var y = 0
            var v: View = row
            while (v !== body) {
                y += v.top
                v = v.parent as? View ?: break
            }
            page.smoothScrollTo(0, maxOf(0, y - dp(24)))
            flash(row)
        }
    }

    private fun flash(row: View) {
        val radii = when (val bg = row.background) {
            is GradientDrawable -> bg.cornerRadii
            is android.graphics.drawable.RippleDrawable -> (bg.getDrawable(0) as? GradientDrawable)?.cornerRadii
            else -> null
        }
        val glow = GradientDrawable().apply {
            setColor(c.primary)
            if (radii != null) cornerRadii = radii
            alpha = 0
        }
        row.foreground = glow
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.ms(1400)
            startDelay = 250
            addUpdateListener {
                val t = it.animatedFraction
                // Up quickly, then a slow fade.
                glow.alpha = (60 * if (t < 0.2f) t / 0.2f else (1 - t) / 0.8f).toInt()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { row.foreground = null }
            })
            start()
        }
    }

    // --- Support sheet ---

    private var supportSheet: View? = null

    /**
     * Asks, over Settings only, whether Chronotif is worth supporting. Support leads to its
     * page; Not now, Back or a tap beside it just close it. Either way it counts as shown.
     */
    private fun askSupport(root: FrameLayout) {
        Prefs.supportShown = System.currentTimeMillis()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(16))
            background = Ui.rounded(c.high, dp(28).toFloat())
            // Taps on the card stay on it rather than closing the sheet.
            isClickable = true
            addView(text(getString(R.string.support_ask_title), 22f, weight = 500))
            addView(text(getString(R.string.support_body), 14f, secondary = true), gap(12))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                addView(button(getString(R.string.support_ask_later), filled = false) { closeSupportSheet() }, Ui.lp(-2))
                addView(button(getString(R.string.support_ask_go), filled = true) {
                    Prefs.supportTapped = true
                    closeSupportSheet()
                    go(Page.SUPPORT)
                }, Ui.lp(-2).apply { marginStart = dp(8) })
            }, gap(20))
        }
        val sheet = FrameLayout(this).apply {
            setBackgroundColor(0x52000000)
            isClickable = true
            setOnClickListener { closeSupportSheet() }
            addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                val side = if (wide) maxOf(dp(16), (resources.displayMetrics.widthPixels - dp(560)) / 2) else dp(12)
                setMargins(side, 0, side, dp(12))
            })
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        root.addView(sheet, FrameLayout.LayoutParams(-1, -1))
        sheet.requestApplyInsets()
        supportSheet = sheet
        updateBack()
        sheet.alpha = 0f
        card.translationY = dp(48).toFloat()
        sheet.animate().alpha(1f).setDuration(Motion.ms(180)).start()
        card.animate().translationY(0f).setDuration(Motion.ms(260))
            .setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
    }

    private fun closeSupportSheet() {
        val sheet = supportSheet ?: return
        supportSheet = null
        updateBack()
        sheet.animate().alpha(0f).setDuration(Motion.ms(150)).withEndAction {
            (sheet.parent as? ViewGroup)?.removeView(sheet)
        }.start()
    }
}

/** Notification access and display over other apps: the steps General counts. */
internal const val SETUP_STEPS = 2
