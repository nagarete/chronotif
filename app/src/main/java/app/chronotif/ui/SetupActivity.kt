// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import app.chronotif.AppVersion
import app.chronotif.EdgeHandle
import app.chronotif.Files
import app.chronotif.ListenerService
import app.chronotif.PanelTile
import app.chronotif.FingerprintSensor
import app.chronotif.HyperOsSidebar
import app.chronotif.Prefs
import app.chronotif.LockLook
import app.chronotif.LockPicture
import app.chronotif.LockSetups
import app.chronotif.OnSwitch
import app.chronotif.PreviewWallpaper
import app.chronotif.R
import app.chronotif.SearchSetup
import app.chronotif.Tutorial
import app.chronotif.StatusBarSwipe
import app.chronotif.Updater
import app.chronotif.UsageData
import app.chronotif.core.Appearance
import app.chronotif.core.CardSize
import app.chronotif.core.HandleCount
import app.chronotif.core.LockClock
import app.chronotif.core.SettingMatch
import app.chronotif.core.TimeFormat
import app.chronotif.core.SupportAsk
import app.chronotif.core.Usage
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Setup and settings, not needed in daily use. Each section is its own page, and the section list
 * names them in groups. On a narrow screen Settings open on the list, a section's page replaces it,
 * and Back returns to it; on a wide one the list stays beside the page and Settings reopen on the
 * last section (ADR 0076). A section with a lot in it splits into Tabs, picked from a row of chips
 * under the search bar, each showing only its own settings, the one last open first. While a
 * permission is missing, Settings open on General.
 *
 * The look is Material 3: settings sit in rows joined into rounded groups, in colours built from
 * the Accent colour ([M3]). General and Search's General Tab start with what's left to set up ([SearchSetup]), until it's done.
 */
/** An Intent extra naming the section Settings open on: a [SetupActivity] section, such as "LOCK". */
internal const val SETTINGS_SECTION = "section"

/** Opened by a Tutorial step: one Back returns to it, in place of the section list and the second Back that leaves. */
internal const val SETTINGS_FROM_TUTORIAL = "from_tutorial"

@Suppress("SetTextI18n")
class SetupActivity : Activity() {

    /**
     * A section list entry and its page. A section with a lot in it splits into [tabs], each a string
     * naming the Tab; the row under the search bar picks one, and only its settings show.
     */
    private enum class Section(val title: Int, val icon: Int, val tabs: List<Int> = emptyList()) {
        GENERAL(R.string.setup_general, R.drawable.ic_section_general),
        TUTORIAL(R.string.setup_tutorial, R.drawable.ic_section_tutorial),
        TIPS(R.string.setup_tips, R.drawable.ic_section_tips),
        HANDLE(R.string.handle_enabled, R.drawable.ic_section_handle,
            listOf(R.string.handle_look, R.string.handle_gestures, R.string.handle_colours, R.string.handle_placement)),
        PANEL(R.string.setup_panel, R.drawable.ic_section_panel,
            listOf(R.string.settings_tab_general, R.string.header_title, R.string.app_levels)),
        APPEARANCE(R.string.setup_appearance, R.drawable.ic_section_appearance,
            listOf(R.string.appearance_style, R.string.appearance_backdrop, R.string.appearance_cards)),
        SUPERPOWERS(R.string.superpowers_title, R.drawable.ic_section_swipe),
        LOCK(R.string.setup_lock, R.drawable.ic_lock,
            listOf(R.string.settings_tab_general, R.string.lock_setups, R.string.lock_clock, R.string.lock_shortcuts)),
        SEARCH(R.string.setup_search, R.drawable.ic_search,
            listOf(R.string.settings_tab_general, R.string.settings_tab_finds, R.string.settings_tab_can_do)),
        ACTIONS(R.string.setup_actions, R.drawable.ic_section_actions),
        UPDATES(R.string.setup_updates, R.drawable.ic_section_updates),
        ABOUT(R.string.setup_about, R.drawable.ic_section_about),
        FEEDBACK(R.string.setup_feedback, R.drawable.ic_section_feedback),
        SUPPORT(R.string.setup_support, R.drawable.ic_section_support),
    }

    /** The open section's page content. */
    private lateinit var body: LinearLayout
    private lateinit var page: ScrollView
    /** The open section's Tabs, under the search bar; gone for a section without them. */
    private lateinit var tabScroll: android.widget.HorizontalScrollView
    private lateinit var tabRow: LinearLayout
    /** Panel's App levels Tab, in place of [page]: a list that recycles its rows. Made when first opened. */
    private var appLevels: AppLevelsView? = null
    private lateinit var pageHolder: FrameLayout
    /** Where the setting helpers add their rows: a [SettingGroup], or [body] between groups. */
    private lateinit var target: LinearLayout
    /** The section list: in the page's place on a narrow screen, beside the page on a wide one. */
    private lateinit var sectionList: View
    private lateinit var rows: LinearLayout
    private var listWidth = 0
    /** Wide enough for the section list to stay beside the page. */
    private var wide = false
    /** On a narrow screen, the section list shows in place of a section's page. */
    private var home = false
    /** [current]'s page has been built; a narrow screen opening on the list builds none until one is picked. */
    private var built = false
    /** The bar's leading button: Back to the section list on a narrow screen's page, else the search icon. */
    private lateinit var lead: ImageView
    private lateinit var searchPill: View
    /** A narrow screen's page: Back, the page's name, search, and the page's own switch when it has one. */
    private lateinit var pageBar: View
    private lateinit var pageTitle: TextView
    private lateinit var pageSwitch: FrameLayout
    private var current = Section.GENERAL
    /** Superpowers' Accessibility row sent the user to Android's settings with them off. */
    private var superpowersAsked = false
    /** Notification access was opened from here; coming back still without it is a setup step (ADR 0082). */
    private var listenerAsked = false
    /** The open Tab of [current], or 0 for a section without Tabs. */
    private var tab = 0
    private var imeInset = 0
    private val refreshers = ArrayList<() -> Unit>()
    private val isXiaomi = Build.MANUFACTURER.equals("xiaomi", true) ||
        Build.BRAND.lowercase() in setOf("xiaomi", "redmi", "poco")

    private companion object {
        /** A listener the system is still binding looks disconnected for a moment after launch. */
        const val SETTLE_MS = 2000L
        /** How long after the first Back a second one leaves settings; a short toast's length. */
        const val LEAVE_WINDOW_MS = 2000L
        /** How long after its last step a slider moved without touch counts as let go. */
        const val SLIDER_SETTLE_MS = 700L
        const val REQUEST_SEARCH_PERMISSION = 10
        const val REQUEST_SPEECH = 1
        const val REQUEST_PREVIEW_WALLPAPER = 2
        const val REQUEST_LOCK_PICTURE = 3
        /** A Lock setup's small lock screen on the Setups Tab: three fit across most phones. */
        const val SETUP_TILE_DP = 100
        /** The Clock Tab's preview: narrow enough for its switches to sit beside it. */
        const val CLOCK_PREVIEW_DP = 118
        /** Results shown at most; more means the query is too short to be useful. */
        const val RESULTS = 30
        const val NEW_ISSUE = "https://github.com/nagarete/chronotif/issues/new/choose"
        // The Play build leaves this link and the Support sheet out (ADR 0021).
        const val KOFI = "https://ko-fi.com/nagarete"

        /** The page's scroll, kept through a recreate. */
        private const val SCROLL = "scroll"
        /** On the section list rather than a page, kept through a recreate. */
        private const val HOME = "home"
        private const val SUPERPOWERS_ASKED = "superpowers_asked"
        private const val LISTENER_ASKED = "listener_asked"
    }

    private var settled = false
    private val settle = Runnable {
        settled = true
        refreshAll()
    }

    private val c by lazy { M3(this) }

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
        // A new install, or one still without Notification access, lands on First run (ADR 0083),
        // unless another screen sent the user to a page here.
        if (savedInstanceState == null && intent.getStringExtra(SETTINGS_SECTION) == null && app.chronotif.FirstRun.due(this)) {
            startActivity(FirstRunActivity.intent(this))
            redirected = true
            finish()
            return
        }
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
        val main = FrameLayout(this).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                searchPill = searchBar()
                addView(searchPill, Ui.lp(h = dp(56)).apply {
                    setMargins(dp(12), dp(8), dp(12), dp(4))
                })
                pageBar = pageBar()
                addView(pageBar, Ui.lp(h = dp(64)))
                addView(tabBar(), Ui.lp())
                pageHolder = FrameLayout(context).apply { addView(page, FrameLayout.LayoutParams(-1, -1)) }
                addView(pageHolder, LinearLayout.LayoutParams(-1, 0, 1f))
            }, FrameLayout.LayoutParams(-1, -1))
            addView(searchLayer(), FrameLayout.LayoutParams(-1, -1))
        }
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(if (wide) 16 else 4), dp(12), dp(16))
        }
        sectionList = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(rows)
            setBackgroundColor(if (wide) c.drawer else c.surface)
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listWidth = if (wide) dp(300) else 0
        if (wide) row.addView(sectionList, LinearLayout.LayoutParams(listWidth, -1))
        // Over the page, under the search bar, so search works from the list too.
        else pageHolder.addView(sectionList, FrameLayout.LayoutParams(-1, -1))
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
            imeInset = ime
            appLevels?.setBottomInset(ime)
            insets
        }
        setContentView(root)
        // A page another screen sent the user to (the Tutorial, the Quick Settings tile), only on a fresh open.
        val asked = intent.getStringExtra(SETTINGS_SECTION)?.takeIf { savedInstanceState == null }
            ?.let { n -> Section.entries.firstOrNull { it.name == n } }
        current = when {
            asked != null -> asked
            missingPermission() -> Section.GENERAL
            else -> Section.entries.firstOrNull { it.name == Prefs.settingsSection } ?: Section.GENERAL
        }
        Prefs.settingsSection = current.name
        // A narrow screen opens on the list, unless a page was asked for or setup isn't done;
        // a rotation or a recreate for new colours stays where it was.
        home = !wide && (savedInstanceState?.getBoolean(HOME) ?: (asked == null && !missingPermission()))
        superpowersAsked = savedInstanceState?.getBoolean(SUPERPOWERS_ASKED) ?: false
        listenerAsked = savedInstanceState?.getBoolean(LISTENER_ASKED) ?: false
        // The Actions page and the gesture and corner rows that name an action need the library,
        // read off the main thread; a page built before it's read is built again once it is.
        if (!app.chronotif.CustomActions.loaded) app.chronotif.CustomActions.load(this) {
            if (!isDestroyed && built && it.isNotEmpty() && current in setOf(Section.ACTIONS, Section.HANDLE, Section.LOCK)) reshow()
        }
        if (!home) show(current)
        // Back where it was after a rotation, or a recreate for Settings' new colours.
        savedInstanceState?.getInt(SCROLL)?.let { y -> page.post { page.scrollTo(0, y) } }
        renderList()
        applyHome(animate = false)
        // A fresh open only: not a rotation or a recreate for new colours, not mid-setup or mid-Tutorial.
        if (savedInstanceState == null && !missingPermission() && Tutorial.run == null &&
            SupportAsk.due(System.currentTimeMillis(), Prefs.supportSince, Prefs.supportShown, Prefs.supportTapped)
        ) askSupport(root)
    }

    /** Sent on to First run from onCreate, so nothing here was built. */
    private var redirected = false

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (redirected) return
        outState.putInt(SCROLL, page.scrollY)
        outState.putBoolean(HOME, home)
        outState.putBoolean(SUPERPOWERS_ASKED, superpowersAsked)
        outState.putBoolean(LISTENER_ASKED, listenerAsked)
    }

    /** The Updates page follows the updater only while Settings is in front, so a download never holds its views. */
    private val onUpdater = { if (current == Section.UPDATES) refreshAll() }

    /**
     * The Search page follows the dictionary's download the same way. Only the page: building the
     * section list again on every percent would drop a tap on it.
     */
    private val onDictionary = { if (current == Section.SEARCH) refreshers.forEach { it() } }

    override fun onResume() {
        super.onResume()
        if (redirected) return
        // Back from Android's settings, a permission may have changed.
        refreshAll()
        // Back from granting a permission (e.g. display over other apps): let the strip re-check.
        StatusBarSwipe.instance?.refresh()
        // The listener draws the handle when it connects or a handle setting changes, so overlay access granted afterwards needs this refresh.
        applyHandle()
        superpowersTurnedOn()
        UsageData.setupChecked()
        if (listenerAsked) {
            listenerAsked = false
            UsageData.listenerPageClosed()
        }
        Updater.foreground = true
        Updater.watch(onUpdater)
        app.chronotif.Dictionary.watch(onDictionary)
        body.postDelayed(settle, SETTLE_MS)
    }

    override fun onPause() {
        super.onPause()
        if (redirected) return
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

    /**
     * Back closes search, then an app's page in App levels, then on a narrow screen a section's page
     * for the section list. Leaving settings then takes a second
     * Back: the first only says so, since one stray edge swipe shouldn't drop the user out.
     */
    private val collapseOnBack = if (Build.VERSION.SDK_INT >= 33) android.window.OnBackInvokedCallback { back() } else null
    private var backRegistered = false
    /** Within [LEAVE_WINDOW_MS] of the first Back, so the next one leaves. */
    private var leaveArmed = false
    private var leaveToast: android.widget.Toast? = null
    private val disarmLeave = Runnable {
        leaveArmed = false
        updateBack()
    }

    private val fromTutorial by lazy { intent.getBooleanExtra(SETTINGS_FROM_TUTORIAL, false) }

    private fun backCloses() = supportSheet != null || searching || appLevels?.onApp == true || (!wide && !home && !fromTutorial)

    /** Back stays in settings: it closes something, or it's the first of the two that leave. */
    private fun backStays() = backCloses() || (!leaveArmed && !fromTutorial)

    private fun back() {
        when {
            supportSheet != null -> closeSupportSheet()
            searching -> closeSearch()
            appLevels?.onApp == true -> appLevels?.showList()
            fromTutorial -> finish()
            !wide && !home -> goHome()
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

    private fun updateBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val want = backStays()
        if (want == backRegistered) return
        backRegistered = want
        if (want) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, collapseOnBack!!)
        } else {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(collapseOnBack!!)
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

    private fun refreshAll() {
        refreshers.forEach { it() }
        renderList()
    }

    // --- Setup state ---

    /** Notification access and display over other apps: without them Chronotif can't work. */
    private fun missingPermission() = !ListenerService.isEnabled(this) || !Settings.canDrawOverlays(this)

    /** Off, the listener is meant to be disconnected. */
    private fun disconnected() = Prefs.enabled && settled && ListenerService.isEnabled(this) && ListenerService.instance == null

    private fun listenerReady() = ListenerService.isEnabled(this) && !disconnected()

    /** The setup steps done, out of [setupSteps]: notification access (connected), and display over other apps. */
    private fun stepsDone() = listOf(listenerReady(), Settings.canDrawOverlays(this)).count { it }

    private val setupSteps = 2

    // --- Section list ---

    /** Opens [s]'s page; on a narrow screen it takes the section list's place. */
    private fun select(s: Section) {
        if (s != current || !built) {
            current = s
            Prefs.settingsSection = s.name
            show(s)
            renderList()
        }
        if (!wide && home) {
            home = false
            applyHome()
        }
    }

    /** Back on a narrow screen: the section list in place of the page. */
    private fun goHome() {
        if (wide || home) return
        home = true
        applyHome()
    }

    /**
     * Shows the section list or the page under the search bar on a narrow screen, the page coming
     * in from the side it's entered from (Material's shared axis). A wide screen shows both.
     */
    private fun applyHome(animate: Boolean = true) {
        updateBack()
        lead.setImageResource(if (wide || home) R.drawable.ic_search else R.drawable.ic_arrow_back)
        lead.imageTintList = ColorStateList.valueOf(if (wide || home) c.textSecondary else c.text)
        lead.contentDescription = if (wide || home) null else getString(R.string.settings_sections)
        lead.isClickable = !wide && !home
        lead.background = if (lead.isClickable) c.pressable(0, dp(24).toFloat()) else null
        searchPill.visibility = if (wide || home) View.VISIBLE else View.GONE
        pageBar.visibility = if (wide || home) View.GONE else View.VISIBLE
        if (wide) return
        tabScroll.visibility = if (home || current.tabs.isEmpty()) View.GONE else View.VISIBLE
        val pageView: View = appLevels?.takeIf { it.parent != null && page.visibility == View.GONE } ?: page
        val (coming, going) = if (home) sectionList to pageView else pageView to sectionList
        coming.animate().cancel()
        going.animate().cancel()
        going.visibility = View.INVISIBLE
        going.alpha = 1f
        going.translationX = 0f
        coming.visibility = View.VISIBLE
        if (!animate) return
        val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        // A page comes in from the end, the list back from the start.
        coming.translationX = dp(30).toFloat() * (if (home) -1 else 1) * (if (rtl) -1 else 1)
        coming.alpha = 0f
        coming.animate().translationX(0f).alpha(1f).setDuration(Motion.ms(220))
            .setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
    }

    /** The app's name, setup progress while it's unfinished, then the sections in groups. */
    private fun renderList() {
        rows.removeAllViews()
        rows.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(if (wide) 16 else 4), dp(12), dp(16), dp(10))
            // On a narrow screen the list is a page of its own, titled as the others are.
            addView(if (wide) text(getString(R.string.app_name), 22f, weight = 600) else text(getString(R.string.app_name), 30f, weight = 500))
            addView(text(getString(R.string.version, AppVersion.name), 13f, secondary = true), gap(2))
        }, Ui.lp())
        val done = stepsDone()
        if (done < setupSteps) rows.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = c.pressable(c.high, dp(20).toFloat())
            addView(text(getString(R.string.setup_progress), 13f, weight = 600))
            addView(View(context).apply {
                background = LayerDrawable(arrayOf(
                    Ui.rounded(c.highest, dp(3).toFloat()),
                    ClipDrawable(Ui.rounded(c.primary, dp(3).toFloat()), Gravity.START, ClipDrawable.HORIZONTAL).apply {
                        level = 10000 * done / setupSteps
                    },
                ))
            }, LinearLayout.LayoutParams(0, dp(6), 1f).apply { marginStart = dp(12); marginEnd = dp(12) })
            addView(text(getString(R.string.setup_progress_count, done, setupSteps), 13f))
            setOnClickListener { select(Section.GENERAL) }
        }, Ui.lp().apply { bottomMargin = dp(6) })
        val groups = listOf(
            null to listOf(Section.GENERAL, Section.TUTORIAL, Section.TIPS),
            R.string.settings_group_notifications to listOf(Section.HANDLE, Section.PANEL, Section.APPEARANCE, Section.SUPERPOWERS, Section.LOCK),
            R.string.settings_group_beyond to listOf(Section.SEARCH, Section.ACTIONS),
            R.string.settings_group_app to listOf(Section.UPDATES, Section.ABOUT, Section.FEEDBACK, Section.SUPPORT),
        )
        for ((title, sections) in groups) {
            if (title != null) {
                rows.addView(text(getString(title), 13f, weight = 600, secondary = true).apply {
                    setPadding(dp(if (wide) 16 else 8), dp(14), dp(16), dp(6))
                }, Ui.lp())
            }
            // On a narrow screen each group is a card of joined rows, as on the pages; beside a
            // page the rows stay plain so the open section's highlight reads.
            val holder = if (wide) rows else SettingGroup(this, c).also {
                rows.addView(it, Ui.lp().apply { if (title == null) topMargin = dp(4) })
            }
            for (s in sections) holder.addView(sectionRow(s), Ui.lp())
        }
    }

    private fun sectionRow(s: Section): View {
        // Beside the page, the open section is marked; a narrow screen's list has no page beside it.
        val on = wide && s == current
        val tint = if (on) c.onPrimaryContainer else c.textSecondary
        val missing = when (s) {
            Section.GENERAL -> setupSteps - stepsDone()
            Section.SEARCH -> SearchSetup.left(this)
            else -> 0
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(if (wide) 52 else 56)
            setPadding(dp(16), 0, dp(if (wide) 16 else 12), 0)
            // In a card, the card shapes the row's background.
            if (wide) background = c.pressable(if (on) c.primaryContainer else 0, dp(26).toFloat())
            addView(ImageView(context).apply {
                setImageResource(s.icon)
                imageTintList = ColorStateList.valueOf(tint)
                scaleType = ImageView.ScaleType.CENTER
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(text(getString(s.title), 15f, weight = if (on) 600 else 500).apply {
                maxLines = 1
                if (on) setTextColor(c.onPrimaryContainer)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
            if (missing > 0) addView(text(missing.toString(), 11f, weight = 700).apply {
                setTextColor(c.onErrorContainer)
                gravity = Gravity.CENTER
                minWidth = dp(20)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = Ui.rounded(c.errorContainer, dp(10).toFloat())
            })
            // A row in a card opens a page, as the arrow says.
            if (!wide) addView(chevron(), LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(8) })
            isSelected = on
            setOnClickListener { select(s) }
        }
    }

    private val shapes = listOf(
        R.string.shape_half to Prefs.SHAPE_HALF_SMALL,
        R.string.shape_half_large to Prefs.SHAPE_HALF_LARGE,
        R.string.shape_tab to Prefs.SHAPE_TAB,
        R.string.shape_circle to Prefs.SHAPE_CIRCLE,
        R.string.shape_line to Prefs.SHAPE_LINE,
        R.string.shape_button to Prefs.SHAPE_BUTTON,
    )

    private val engines = listOf(R.string.search_engine_google, R.string.search_engine_duckduckgo,
        R.string.search_engine_bing, R.string.search_engine_brave)

    // Each pick's options, as its page offers them and as Search reads its value back.
    private val themes = listOf(
        Prefs.THEME_SYSTEM to R.string.theme_system,
        Prefs.THEME_LIGHT to R.string.theme_light,
        Prefs.THEME_DARK to R.string.theme_dark,
    )
    private val looks = listOf(
        Prefs.LOOK_FROSTED to R.string.fill_frosted,
        Prefs.LOOK_SOLID to R.string.fill_solid,
    )
    private val swipeChoices = listOf(
        app.chronotif.core.SwipeAction.CLEAR to R.string.swipe_action_clear,
        app.chronotif.core.SwipeAction.SNOOZE to R.string.swipe_action_snooze,
        app.chronotif.core.SwipeAction.MARK_READ to R.string.swipe_action_mark_read,
        app.chronotif.core.SwipeAction.ARCHIVE to R.string.swipe_action_archive,
        app.chronotif.core.SwipeAction.NONE to R.string.swipe_action_none,
    )
    private val snoozeLengths = listOf(
        app.chronotif.core.SnoozeFor.MINUTES_15 to R.string.swipe_band_15_minutes,
        app.chronotif.core.SnoozeFor.HOUR_1 to R.string.swipe_band_1_hour,
        app.chronotif.core.SnoozeFor.HOURS_3 to R.string.swipe_band_3_hours,
        app.chronotif.core.SnoozeFor.TOMORROW_MORNING to R.string.snooze_tomorrow_morning,
        app.chronotif.core.SnoozeFor.CUSTOM to R.string.snooze_custom,
    )
    private val usualColours = listOf(
        Prefs.COLOUR_GREY to R.string.colour_grey,
        Prefs.COLOUR_WHITE to R.string.colour_white,
        Prefs.COLOUR_BLACK to R.string.colour_black,
    )
    private val newColours = listOf(
        Prefs.NEW_ACCENT to R.string.colour_accent,
        Prefs.NEW_BLUE to R.string.colour_blue,
        Prefs.NEW_GREEN to R.string.colour_green,
        Prefs.NEW_ORANGE to R.string.colour_orange,
        Prefs.NEW_RED to R.string.colour_red,
        Prefs.NEW_PURPLE to R.string.colour_purple,
        Prefs.NEW_UNCHANGED to R.string.colour_unchanged,
    )
    private val countModes = listOf(
        Prefs.COUNT_OFF to R.string.handle_count_off,
        Prefs.COUNT_NEW to R.string.handle_count_new,
        Prefs.COUNT_ALL to R.string.handle_count_all,
    )
    private val styles = listOf(
        Appearance.Style.CLASSIC to R.string.style_classic,
        Appearance.Style.STOCK to R.string.style_stock,
        Appearance.Style.GLASS to R.string.style_glass,
        Appearance.Style.FROSTED to R.string.style_frosted,
        Appearance.Style.SOLID to R.string.style_solid,
        Appearance.Style.CLEAR to R.string.style_clear,
        Appearance.Style.SOFT to R.string.style_soft,
        Appearance.Style.DEEP to R.string.style_deep,
        Appearance.Style.SMOKED to R.string.style_smoked,
        Appearance.Style.BRIGHT to R.string.style_bright,
    )
    private val finishes = listOf(
        Appearance.Finish.FLAT to R.string.finish_flat,
        Appearance.Finish.GLASS to R.string.finish_glass,
    )
    private val cardColours = listOf(
        Appearance.CardColour.NEUTRAL to R.string.card_colour_neutral,
        Appearance.CardColour.TINTED to R.string.card_colour_tinted,
        Appearance.CardColour.PURE to R.string.card_colour_pure,
    )
    private val accents = listOf(
        Appearance.Accent.WALLPAPER to R.string.accent_wallpaper,
        Appearance.Accent.BLUE to R.string.colour_blue,
        Appearance.Accent.GREEN to R.string.colour_green,
        Appearance.Accent.ORANGE to R.string.colour_orange,
        Appearance.Accent.RED to R.string.colour_red,
        Appearance.Accent.PURPLE to R.string.colour_purple,
        Appearance.Accent.CUSTOM to R.string.accent_custom,
    )
    private val priorityLimits = listOf(R.string.priority_limit_4h, R.string.priority_limit_24h, R.string.priority_limit_3d, R.string.priority_limit_never)
    private val lockModes = listOf(R.string.lock_off, R.string.lock_new, R.string.lock_any)
    private val dateAligns = listOf(R.string.header_align_top, R.string.header_align_center, R.string.header_align_bottom)
    // In TimeFormat's order.
    private val timeFormats = listOf(R.string.time_format_system, R.string.time_format_12, R.string.time_format_24)

    // --- Pages ---

    /** Builds section [s]'s page, showing [t] if it has Tabs: the one picked, else the one last open. */
    private fun show(s: Section, t: Int = savedTab(s)) {
        tab = t
        renderTabs(s)
        body.removeAllViews()
        refreshers.clear()
        pendingPermission.clear()
        target = body
        pageTitle.text = getString(s.title)
        pageSwitch.removeAllViews()
        if (wide) body.addView(text(getString(s.title), 30f, weight = 500).apply {
            setPadding(dp(4), dp(12), dp(4), 0)
        }, Ui.lp())
        build(s)
        refreshers.forEach { it() }
        reshapeGroups()
        if (s == Section.PANEL && tab == R.string.app_levels) showAppLevels() else showPage()
        page.scrollTo(0, 0)
        built = true
        // Built behind the section list (a recreate, or a change while it shows), the page stays hidden.
        if (!wide) applyHome(animate = false)
    }

    /** The App levels list in place of the page, with the page's title and notice above it. */
    private fun showAppLevels() {
        // Kept once made, so coming back to the Tab doesn't read every app again.
        val list = appLevels ?: AppLevelsView(this, c) { updateBack() }.also { appLevels = it }
        list.setBottomInset(imeInset)
        if (list.parent == null) pageHolder.addView(list, FrameLayout.LayoutParams(-1, -1))
        list.visibility = View.VISIBLE
        // Its own rows have the page's side margins already.
        body.setPadding(0, 0, 0, 0)
        list.setTop(body)
        list.showList()
        list.refresh()
        page.visibility = View.GONE
    }

    private fun showPage() {
        if (body.parent !== page) {
            (body.parent as? ViewGroup)?.removeView(body)
            body.setPadding(dp(16), 0, dp(16), dp(32))
            page.addView(body)
        }
        appLevels?.let {
            if (it.onApp) it.showList()
            pageHolder.removeView(it)
        }
        page.visibility = View.VISIBLE
    }

    private fun build(s: Section) {
        when (s) {
            Section.GENERAL -> general()
            Section.TUTORIAL -> tutorial()
            Section.TIPS -> tips()
            Section.PANEL -> panel()
            Section.APPEARANCE -> appearance()
            Section.HANDLE -> handle()
            Section.SUPERPOWERS -> superpowers()
            Section.LOCK -> lock()
            Section.SEARCH -> search()
            Section.ACTIONS -> actions()
            Section.UPDATES -> updates()
            Section.ABOUT -> about()
            Section.FEEDBACK -> FeedbackForm(this, c) { open(Intent(Intent.ACTION_VIEW, Uri.parse(NEW_ISSUE))) }.build(body)
            Section.SUPPORT -> support()
        }
    }

    /** The Tab of [s] last open, or its first; 0 for a section without Tabs. */
    private fun savedTab(s: Section): Int {
        val name = Prefs.settingsTab(s.name)
        return s.tabs.firstOrNull { resources.getResourceEntryName(it) == name } ?: s.tabs.firstOrNull() ?: 0
    }

    private fun selectTab(t: Int) {
        if (t == tab) return
        Prefs.setSettingsTab(current.name, resources.getResourceEntryName(t))
        show(current, t)
    }

    /**
     * The Tab row: fixed under the search bar so it stays in reach while a Tab scrolls. Changed by
     * a tap only, since a sideways swipe would fight the pages' sliders.
     */
    private fun tabBar(): View {
        tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(4), dp(16), dp(8))
        }
        tabScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(tabRow)
            visibility = View.GONE
        }
        return tabScroll
    }

    /** The chips for [s]'s Tabs, the open one filled in the accent colour. */
    private fun renderTabs(s: Section) {
        tabRow.removeAllViews()
        tabScroll.visibility = if (s.tabs.isEmpty()) View.GONE else View.VISIBLE
        var picked: View? = null
        s.tabs.forEachIndexed { i, t ->
            val on = t == tab
            val chip = text(getString(t), 14f, weight = if (on) 600 else 500).apply {
                gravity = Gravity.CENTER
                minHeight = dp(40)
                maxLines = 1
                setPadding(dp(16), 0, dp(16), 0)
                setTextColor(if (on) c.text else c.textSecondary)
                background = c.pressable(if (on) c.picked else 0, dp(20).toFloat())
                isSelected = on
                setTag(R.id.settings_tab, t)
                setOnClickListener { selectTab(t) }
            }
            tabRow.addView(chip, Ui.lp(-2).apply { if (i > 0) marginStart = dp(2) })
            if (on) picked = chip
        }
        // The open Tab in view, for a row wider than the screen.
        picked?.let { v -> tabScroll.post { tabScroll.requestChildRectangleOnScreen(tabRow, android.graphics.Rect(v.left, 0, v.right, v.height), false) } }
    }

    private fun reshapeGroups() {
        for (i in 0 until body.childCount) (body.getChildAt(i) as? SettingGroup)?.reshape()
    }

    /** Builds [current] again where it was scrolled to, after a change its previews show. */
    private fun reshow() {
        val y = page.scrollY
        show(current, tab)
        page.post { page.scrollTo(0, y) }
        renderList()
    }

    private fun general() {
        group {
            toggle(R.string.enabled, R.string.enabled_desc, { Prefs.enabled }) {
                // Connecting takes a moment; until then it isn't a problem to report.
                settled = false
                body.removeCallbacks(settle)
                OnSwitch.set(this, it)
                refreshAll()
                body.postDelayed(settle, SETTLE_MS)
            }
        }
        if (stepsDone() < setupSteps) progressCard()
        group(R.string.setup_permissions) {
            step(R.string.perm_listener, R.string.perm_listener_desc,
                done = { ListenerService.isEnabled(this) }, broken = { disconnected() },
                hint = {
                    when {
                        disconnected() -> getString(if (isXiaomi) R.string.perm_disconnected_xiaomi else R.string.perm_disconnected)
                        Build.VERSION.SDK_INT >= 33 && !ListenerService.isEnabled(this) -> getString(R.string.perm_restricted_hint)
                        else -> null
                    }
                }) { openListenerSettings() }
            step(R.string.perm_overlay, R.string.perm_overlay_desc, done = { Settings.canDrawOverlays(this) }) {
                open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        if (isXiaomi) group(R.string.setup_xiaomi) {
            permission(R.string.perm_autostart, R.string.perm_autostart_desc, granted = null) {
                open(
                    Intent().setComponent(
                        ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                    ),
                )
            }
            permission(R.string.perm_xiaomi, R.string.perm_xiaomi_desc, granted = null) {
                open(
                    Intent("miui.intent.action.APP_PERM_EDITOR")
                        .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                        .putExtra("extra_pkgname", packageName),
                )
            }
        }
        group {
            segmented(R.string.settings_theme, themes.map { getString(it.second) }, themeIndex()) {
                if (Prefs.settingsTheme == themes[it].first) return@segmented
                Prefs.settingsTheme = themes[it].first
                // Let the pick show before the screen redraws in the new colours.
                body.postDelayed({ recreate() }, 150)
            }
        }
        autoUpdateNotice()
        usageNotice()
        group {
            item(R.string.first_run, getString(R.string.first_run_desc)) { open(FirstRunActivity.intent(this, replay = true)) }
        }
    }

    /**
     * Says once that Auto-update is on (ADR 0025), with the switch a tap away, and asks for what
     * lets updates install without waiting on a prompt: "Install unknown apps", and notifications
     * for when Android still asks. Gone once answered.
     */
    private fun autoUpdateNotice() {
        if (!Prefs.autoUpdate || Prefs.autoUpdateNoticed) return
        group {
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                addView(button(getString(R.string.usage_notice_off), filled = false) {
                    Prefs.autoUpdate = false
                    Prefs.autoUpdateNoticed = true
                    Updater.sync(this@SetupActivity)
                    reshow()
                }, Ui.lp(-2))
                val canInstall = packageManager.canRequestPackageInstalls()
                val answer = if (canInstall) R.string.usage_notice_ok else R.string.auto_update_notice_allow
                addView(button(getString(answer), filled = true) {
                    Prefs.autoUpdateNoticed = true
                    if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 0)
                    if (!canInstall) open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                    reshow()
                }, Ui.lp(-2).apply { marginStart = dp(8) })
            }
            item(R.string.auto_update_notice_title, getString(R.string.auto_update_notice_body), content = content)
        }
    }

    /** Says once that Usage data is on (ADR 0016), with the switch a tap away. Gone once answered. */
    private fun usageNotice() {
        if (Prefs.usageNoticed) return
        group {
            // One row: the link to what's sent on the left, the answer on the right.
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(text(getString(R.string.usage_data_whats_sent), 14f, weight = 600).apply {
                    setTextColor(c.primary)
                    minHeight = dp(40)
                    gravity = Gravity.CENTER_VERTICAL
                    setOnClickListener { openWhatsSent() }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(button(getString(R.string.usage_notice_off), filled = false) {
                    UsageData.set(false)
                    Prefs.usageNoticed = true
                    reshow()
                }, Ui.lp(-2))
                addView(button(getString(R.string.usage_notice_ok), filled = true) {
                    Prefs.usageNoticed = true
                    reshow()
                }, Ui.lp(-2).apply { marginStart = dp(8) })
            }
            item(R.string.usage_notice_title, getString(R.string.usage_notice_body), content = content)
        }
    }

    private fun openWhatsSent() = open(Intent(Intent.ACTION_VIEW, Uri.parse(UsageData.DOC)))

    /** How much of setup is left, in words, with a ring; "All set" once nothing is. */
    private fun progressCard() {
        val ring = ProgressRing(this)
        val title = text("", 17f, weight = 600).apply { setTextColor(c.onPrimaryContainer) }
        val desc = text("", 13.5f).apply { setTextColor(c.onPrimaryContainer); alpha = 0.85f }
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = Ui.rounded(c.primaryContainer, dp(28).toFloat())
            addView(ring, LinearLayout.LayoutParams(dp(60), dp(60)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(desc, gap(4))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(16) })
        }, gap(16))
        refreshers += {
            val n = stepsDone()
            val left = setupSteps - n
            ring.set(n, setupSteps, c.onPrimaryContainer)
            title.text = if (left == 0) getString(R.string.setup_all_set)
            else resources.getQuantityString(R.plurals.setup_steps_left, left, left)
            desc.text = getString(when {
                !ListenerService.isEnabled(this) -> R.string.setup_next_listener
                disconnected() -> R.string.setup_next_reconnect
                !Settings.canDrawOverlays(this) -> R.string.setup_next_overlay
                else -> R.string.setup_done_desc
            })
        }
    }

    /** The Tutorial's parts, a line each: what's in it or how far it got, and a button to start, continue or redo it. */
    private fun tutorial() {
        footnote(getString(R.string.tutorial_intro), top = 6)
        group {
            Tutorial.Part.entries.forEach(::tutorialPart)
        }
    }

    private fun tutorialPart(part: Tutorial.Part) {
        val steps = Tutorial.steps(part).size
        val line = text("", 13.5f, secondary = true)
        val start = button("", filled = false) {
            open(TutorialActivity.intent(this, part, fromStart = Tutorial.placeOf(part) == null && Tutorial.finished(part)))
        }.apply { minimumWidth = dp(104) }
        item(part.title, trailing = start, line = line)
        refreshers += {
            val place = Tutorial.placeOf(part)
            val done = Tutorial.finished(part)
            line.text = when {
                place != null -> getString(R.string.tutorial_part_at, place + 1, steps)
                done -> getString(R.string.tutorial_part_done)
                else -> getString(part.desc)
            }
            line.setTextColor(if (done && place == null) c.good else c.textSecondary)
            start.setText(when {
                place != null -> R.string.tutorial_continue_part
                done -> R.string.tutorial_again
                else -> R.string.tutorial_start
            })
            paint(start, filled = part == Tutorial.upNext())
        }
    }

    /** The gestures nobody can see: a row each, always a tap away in the section list. */
    private fun tips() {
        group {
            listOf(
                R.string.tip_open_title to R.string.tip_open_body,
                R.string.tip_check_title to R.string.tip_check_body,
                R.string.tip_search_title to R.string.tip_search_body,
                R.string.tip_preview_title to R.string.tip_preview_body,
                R.string.tip_stacks_title to R.string.tip_stacks_body,
                R.string.tip_pictures_title to R.string.tip_pictures_body,
                R.string.tip_move_title to R.string.tip_move_body,
                R.string.tip_close_title to R.string.tip_close_body,
                R.string.tip_lock_title to R.string.tip_lock_body,
            ).forEach { (title, tip) -> item(title, getString(tip)) }
        }
    }

    private fun panel() {
        // On every Tab while it applies: Back failing over the home screen isn't one Tab's matter.
        sidebarNotice()
        if (tab == R.string.header_title) {
            header()
            return
        }
        // The list itself is [AppLevelsView], put in place of the page by [show]. Back from Android's
        // settings or the Panel, where a card's Preview sets levels, it shows them as they are now.
        if (tab == R.string.app_levels) {
            refreshers += { appLevels?.refresh() }
            return
        }
        group {
            toggle(R.string.swipe_to_clear, R.string.swipe_to_clear_desc, { Prefs.swipeToClear }) {
                Prefs.swipeToClear = it
                reshow()
            }
            swipeActions()
            toggle(R.string.keep_order, R.string.keep_order_desc, { Prefs.keepOrder }) {
                Prefs.keepOrder = it
            }
            toggle(R.string.stack_chats, R.string.stack_chats_desc, { Prefs.stackChats }) {
                Prefs.stackChats = it
            }
            slider(R.string.card_size, (CardSize.MAX - CardSize.MIN) / CardSize.STEP,
                (Prefs.cardSize - CardSize.MIN) / CardSize.STEP, note = getString(R.string.card_size_desc),
                label = { getString(R.string.card_size, CardSize.MIN + it * CardSize.STEP) }) {
                Prefs.cardSize = CardSize.MIN + it * CardSize.STEP
            }
            segmented(R.string.animation_speed,
                listOf(getString(R.string.animation_quick), getString(R.string.animation_normal), getString(R.string.animation_relaxed)),
                Prefs.animationSpeed, note = getString(R.string.animation_speed_desc)) {
                Prefs.animationSpeed = it
            }
        }
        group {
            item(null, getString(R.string.appearance_try_desc), trailing = button(getString(R.string.open_panel), filled = false) {
                Panel.open(this, from = Usage.PanelFrom.SETTINGS)
            })
            if (Build.VERSION.SDK_INT >= 33) item(null, getString(R.string.tile_hint), trailing = button(getString(R.string.add), filled = false) {
                getSystemService(StatusBarManager::class.java).requestAddTileService(
                    ComponentName(this, PanelTile::class.java), getString(R.string.tile_label),
                    Icon.createWithResource(this, R.drawable.ic_tile), mainExecutor,
                ) {}
            })
        }
    }

    /**
     * On HyperOS 4 with its Sidebar on, says why Back can't close the panel over the home screen,
     * with the Sidebar's switch a tap away. Gone once the Sidebar is off.
     */
    private fun sidebarNotice() {
        val blocks = HyperOsSidebar.blocksBack(this)
        // Back from turning the Sidebar off in Side toolbox, the page drops the notice.
        refreshers += { if (current == Section.PANEL && blocks != HyperOsSidebar.blocksBack(this)) body.post { reshow() } }
        if (!blocks) return
        group {
            item(R.string.sidebar_back_title, getString(R.string.sidebar_back_body), content = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                addView(button(getString(R.string.sidebar_back_open), filled = true) {
                    if (!tryOpen(HyperOsSidebar.settings)) open(Intent(Settings.ACTION_SETTINGS))
                }, Ui.lp(-2))
            })
        }
    }

    /**
     * How the Panel, Search and the lock-screen view look (ADR 0033): a Style, the Backdrop, card
     * opacity and colours, over a preview that follows every change as it's made.
     */
    private fun appearance() {
        val preview = AppearancePreview(this)
        body.addView(preview, gap(8).apply { height = (dp(236) * resources.configuration.fontScale.coerceAtLeast(1f)).roundToInt() })
        if (tab == R.string.appearance_style) group {
            tiles(R.string.appearance_style,
                styles.map { (style, name) -> getString(name) to { AppearancePreview.thumbnail(this, style) } },
                columns = 5, selected = styles.indexOfFirst { it.first == Prefs.style },
                note = getString(if (Prefs.style == null) R.string.appearance_style_custom else R.string.appearance_style_desc)) {
                Prefs.applyStyle(styles[it].first)
                reshow()
            }
            accentRow(preview)
        }
        val offered = Backdrop.offered(this)
        if (tab == R.string.appearance_backdrop) group(R.string.appearance_backdrop) {
            slider(R.string.appearance_blur, 100 / Appearance.BLUR_STEP, Prefs.blur / Appearance.BLUR_STEP,
                label = { blurLabel(it * Appearance.BLUR_STEP) }, onDone = ::reshow) {
                Prefs.blur = it * Appearance.BLUR_STEP
                preview.refresh()
            }
            if (!offered) item(null, getString(if (Build.VERSION.SDK_INT >= 31) R.string.appearance_blur_off else R.string.appearance_blur_old))
            val blurs = Backdrop.blurs(this)
            // Kept while there's no blur, for when the phone blurs again (ADR 0053).
            toggle(R.string.instant_blur, R.string.instant_blur_desc, { Prefs.instantBlur }) { Prefs.instantBlur = it }
                .also { if (!blurs) unavailable(it.parent.parent as View) }
            // One slider for the dim in use: the blurred one, or the one kept for no blur.
            slider(R.string.appearance_dim, Appearance.DIM_MAX / Appearance.DIM_STEP, dimNow() / Appearance.DIM_STEP,
                label = { getString(R.string.appearance_dim, it * Appearance.DIM_STEP) }, onDone = ::reshow,
                note = getString(if (blurs) R.string.appearance_dim_blurred else R.string.appearance_dim_plain)) {
                if (blurs) Prefs.dimBlurred = it * Appearance.DIM_STEP else Prefs.dimPlain = it * Appearance.DIM_STEP
                preview.refresh()
            }
        }
        if (tab == R.string.appearance_cards) group(R.string.appearance_cards) {
            val glass = Prefs.finish == Appearance.Finish.GLASS
            segmented(R.string.appearance_finish, finishes.map { getString(it.second) },
                finishes.indexOfFirst { it.first == Prefs.finish }, note = getString(R.string.appearance_finish_desc)) {
                Prefs.finish = finishes[it].first
                // Card opacity and colour turn on or off with it.
                reshow()
            }
            slider(R.string.appearance_opacity,
                (Appearance.OPACITY_MAX - Appearance.OPACITY_MIN) / Appearance.OPACITY_STEP,
                (Prefs.cardOpacity - Appearance.OPACITY_MIN) / Appearance.OPACITY_STEP,
                label = { getString(R.string.appearance_opacity, Appearance.OPACITY_MIN + it * Appearance.OPACITY_STEP) },
                onDone = ::reshow) {
                Prefs.cardOpacity = Appearance.OPACITY_MIN + it * Appearance.OPACITY_STEP
                preview.refresh()
            }.also { if (glass) unavailable(it) }
            slider(R.string.appearance_corner, Appearance.CORNER_MAX_DP / Appearance.CORNER_STEP_DP,
                Prefs.cardCorner / Appearance.CORNER_STEP_DP,
                label = { getString(R.string.appearance_corner, it * Appearance.CORNER_STEP_DP) }) {
                Prefs.cardCorner = it * Appearance.CORNER_STEP_DP
                preview.refresh()
            }
            // Glass takes the colour of what's behind it, and Stock elsewhere the phone's own (ADR 0035).
            val colourNote = when {
                glass -> R.string.appearance_card_colour_glass
                Prefs.systemCardColour -> R.string.appearance_card_colour_stock
                else -> R.string.appearance_card_colour_desc
            }
            segmented(R.string.appearance_card_colour, cardColours.map { getString(it.second) },
                cardColours.indexOfFirst { it.first == Prefs.cardColour }.takeUnless { Prefs.systemCardColour } ?: -1,
                note = getString(colourNote)) {
                val wasStock = Prefs.stock
                Prefs.cardColour = cardColours[it].first
                // Picked under Stock, it leaves Stock, so the Style tiles change too.
                if (wasStock) reshow() else preview.refresh()
            }.also { if (glass) unavailable(it) }
        }
        group {
            item(null, getString(R.string.appearance_try_desc), trailing = button(getString(R.string.open_panel), filled = false) {
                Panel.open(this, from = Usage.PanelFrom.SETTINGS)
            })
        }
    }

    /**
     * The Accent colour in one line: the wallpaper's, the fixed ones, then the colour picker,
     * shrunk to fit a narrow screen rather than wrapping.
     */
    private fun accentRow(preview: AppearancePreview) {
        val fixed = accents.filter { it.first != Appearance.Accent.CUSTOM }
        val count = fixed.size + 1
        val gapPx = dp(6)
        val sideWidth = if (wide) listWidth else 0
        val room = resources.displayMetrics.widthPixels - sideWidth - dp(32 + 36)
        val size = minOf(dp(40), (room - gapPx * (count - 1)) / count)
        val views = fixed.map { (a, name) ->
            Swatch(this, a.rgb ?: (Ui.wallpaperAccent(this) and 0xFFFFFF), c.high, c.primary).apply {
                contentDescription = getString(name)
            }
        }
        val picker = RainbowSwatch(this, c.primary).apply { contentDescription = getString(R.string.accent_custom) }
        fun mark() {
            views.forEachIndexed { i, v -> v.picked = fixed[i].first == Prefs.accent; v.isSelected = v.picked }
            picker.custom = if (Prefs.accent == Appearance.Accent.CUSTOM) Prefs.accentCustom.rgb else null
            picker.isSelected = picker.custom != null
        }
        fun use(a: Appearance.Accent) {
            Prefs.accent = a
            mark()
            preview.refresh()
            changed()
            // The edge handle's New tint follows the Accent colour unless it has its own.
            applyHandle()
            // Settings' own colours follow it too (ADR 0037). Let the pick show before the screen
            // redraws in them.
            body.postDelayed({ recreate() }, 150)
        }
        views.forEachIndexed { i, v -> v.setOnClickListener { use(fixed[i].first) } }
        picker.setOnClickListener {
            pickColour(Prefs.accentCustom, readable = true) { pick ->
                Prefs.accentCustom = pick.colour
                use(Appearance.Accent.CUSTOM)
            }
        }
        mark()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        (views + picker).forEachIndexed { i, v ->
            row.addView(v, LinearLayout.LayoutParams(size, size).apply { if (i > 0) marginStart = gapPx })
        }
        item(R.string.appearance_accent, null, content = row).also { it.setPadding(dp(18), dp(12), dp(12), dp(8)) }
    }

    /**
     * Swipe actions (ADR 0069): a switch under Swipe to clear, greyed while that is off, and once
     * on, what each side does and how long Snooze lasts.
     */
    private fun swipeActions() {
        val clearing = Prefs.swipeToClear
        val sw = toggle(R.string.swipe_actions, if (clearing) R.string.swipe_actions_desc else R.string.swipe_actions_off_desc,
            { Prefs.swipeActions }) {
            Prefs.swipeActions = it
            reshow()
        }
        if (!clearing) {
            unavailable(sw.parent.parent as View)
            return
        }
        if (!Prefs.swipeActions) return
        val names = swipeChoices.map { getString(it.second) to null }
        tiles(R.string.swipe_left, names, columns = 3, selected = swipeChoices.indexOfFirst { it.first == Prefs.swipeLeft }) {
            Prefs.swipeLeft = swipeChoices[it].first
        }
        tiles(R.string.swipe_right, names, columns = 3, selected = swipeChoices.indexOfFirst { it.first == Prefs.swipeRight },
            note = getString(R.string.swipe_action_fallback_desc)) {
            Prefs.swipeRight = swipeChoices[it].first
        }
        tiles(R.string.swipe_snooze_length, snoozeLengths.map { snoozeName(it) to null }, columns = 3,
            selected = snoozeLengths.indexOfFirst { it.first == Prefs.swipeSnooze }, note = getString(R.string.swipe_snooze_length_desc)) {
            val picked = snoozeLengths[it].first
            // Custom counts once its length is set; shown again after, so a cancel puts the old pick back.
            if (picked == app.chronotif.core.SnoozeFor.CUSTOM) SnoozeLength.pick(this, c.dark) { reshow() }
            else {
                val named = Prefs.swipeSnooze == app.chronotif.core.SnoozeFor.CUSTOM
                Prefs.swipeSnooze = picked
                if (named) reshow()
            }
        }
    }

    /** A Snooze length's name; Custom says how long it is while it's the one in use (ADR 0094). */
    private fun snoozeName(option: Pair<app.chronotif.core.SnoozeFor, Int>): String =
        if (option.first == app.chronotif.core.SnoozeFor.CUSTOM && Prefs.swipeSnooze == option.first)
            // Unbroken, so a narrow tile puts the whole length on its second line.
            getString(R.string.snooze_custom_set, SnoozeLength.text(this, Prefs.swipeSnoozeMinutes).replace(' ', '\u00A0'))
        else getString(option.second)

    /** A dialog, light or dark as Settings is. */
    private fun dialog() = android.app.AlertDialog.Builder(this,
        if (c.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)

    /** The colour picker in a dialog; [onUse] gets it when Use colour is tapped. */
    private fun pickColour(start: Appearance.Custom, readable: Boolean, onUse: (ColourPicker) -> Unit) {
        val builder = dialog()
        val pick = ColourPicker(builder.context, start, readable)
        builder
            .setTitle(R.string.accent_custom_title)
            // Scrolls, so the Hex code field is reachable above a keyboard or in landscape.
            .setView(android.widget.ScrollView(builder.context).apply { addView(pick) })
            .setPositiveButton(R.string.accent_custom_use) { _, _ -> onUse(pick) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** An edge handle colour from the picker, which takes any colour as typed (ADR 0067). */
    private fun pickHandleColour(rgb: Int, onUse: (Int) -> Unit) {
        val (h, s, l) = Appearance.hslOf(rgb)
        val start = Appearance.Custom(h.roundToInt() % 360, (s * 100).roundToInt(), (l * 100).roundToInt(), exact = rgb)
        pickColour(start, readable = false) { onUse(it.rgb) }
    }

    /**
     * Greys out a setting that another choice has set aside (the Card finish, the handle's
     * Shape), leaving its note readable so it can say why.
     */
    private fun unavailable(row: View) {
        fun off(v: View) {
            v.isEnabled = false
            v.isClickable = false
            if (v is ViewGroup) for (i in 0 until v.childCount) off(v.getChildAt(i))
        }
        off(row)
        val content = (row as ViewGroup).getChildAt(row.childCount - 1)
        content.alpha = 0.38f
    }

    private fun blurLabel(blur: Int) =
        if (blur == 0) getString(R.string.appearance_blur_none) else getString(R.string.appearance_blur, blur)

    /** The dim in use now: kept for a blurred Backdrop, or for one without. */
    private fun dimNow() = if (Backdrop.blurs(this)) Prefs.dimBlurred else Prefs.dimPlain

    private fun styleName() = getString(styles.firstOrNull { it.first == Prefs.style }?.second ?: R.string.style_custom)

    private fun handle() {
        mainSwitch(R.string.handle_use, R.string.handle_enabled_desc, { Prefs.handleEnabled }) {
            Prefs.handleEnabled = it
            applyHandle()
        }
        when (tab) {
            R.string.handle_gestures -> handleGestures()
            R.string.handle_look -> handleLook()
            R.string.handle_colours -> handleColours()
            R.string.handle_placement -> handlePlacement()
        }
    }

    /** What each Handle gesture does (ADR 0022). */
    private fun handleGestures() {
        group(R.string.handle_gestures) {
            app.chronotif.core.HandleGesture.entries.forEach { gestureRow(it) }
        }
    }

    private fun handleLook() {
        group(R.string.handle_look) {
            tiles(R.string.handle_shape, shapes.map { (name, shape) -> getString(name) to { EdgeHandle.preview(this, shape) } },
                columns = 3, selected = shapes.indexOfFirst { it.second == Prefs.handleShape }) {
                val wasLine = Prefs.handleShape == Prefs.SHAPE_LINE
                Prefs.handleShape = shapes[it].second
                applyHandle()
                // Style and Count grey out on the thin line, and come back off it.
                if (wasLine != (Prefs.handleShape == Prefs.SHAPE_LINE)) reshow()
            }
            segmented(R.string.handle_side, listOf(getString(R.string.side_left), getString(R.string.side_right)),
                if (Prefs.handleRight) 1 else 0) {
                Prefs.handleRight = it == 1
                applyHandle()
            }
            // The thin line is too thin for a count or the bold style, so it takes neither.
            val line = Prefs.handleShape == Prefs.SHAPE_LINE
            segmented(R.string.handle_fill, looks.map { getString(it.second) }, looks.indexOfFirst { it.first == Prefs.handleLook },
                note = if (line) getString(R.string.handle_line_plain) else null) {
                Prefs.handleLook = looks[it].first
                applyHandle()
                reshow()
            }.also { if (line) unavailable(it) }
            // New and pending counts are told apart by colour, which a New colour left unchanged takes away.
            val alike = Prefs.handleCount == Prefs.COUNT_ALL && Prefs.handleNewColour == Prefs.NEW_UNCHANGED
            val countNote = getString(R.string.handle_count_desc) +
                if (alike) "\n" + getString(R.string.handle_count_alike) else ""
            segmented(R.string.handle_count, countModes.map { getString(it.second) },
                countModes.indexOfFirst { it.first == Prefs.handleCount }, note = countNote) {
                Prefs.handleCount = countModes[it].first
                applyHandle()
                reshow()
            }.also { if (line) unavailable(it) }
            // The number grows inside the handle, so the slider has nothing to size while Count is Off.
            val sizes = (HandleCount.MAX_PERCENT - HandleCount.MIN_PERCENT) / HandleCount.STEP_PERCENT
            slider(R.string.handle_count_size, sizes, (Prefs.handleCountSize - HandleCount.MIN_PERCENT) / HandleCount.STEP_PERCENT,
                label = { getString(R.string.handle_count_size, HandleCount.MIN_PERCENT + it * HandleCount.STEP_PERCENT) },
                onDone = ::reshow) {
                Prefs.handleCountSize = HandleCount.MIN_PERCENT + it * HandleCount.STEP_PERCENT
                applyHandle()
            }.also { if (line || Prefs.handleCount == Prefs.COUNT_OFF) unavailable(it) }
            // The handle follows the slider live; the shape previews catch up when it's let go.
            slider(R.string.handle_opacity, (Prefs.HANDLE_OPACITY_MAX - Prefs.HANDLE_OPACITY_MIN) / Prefs.HANDLE_OPACITY_STEP,
                (Prefs.handleOpacity - Prefs.HANDLE_OPACITY_MIN) / Prefs.HANDLE_OPACITY_STEP,
                label = { opacityLabel(Prefs.HANDLE_OPACITY_MIN + it * Prefs.HANDLE_OPACITY_STEP) }, onDone = ::reshow) {
                Prefs.handleOpacity = Prefs.HANDLE_OPACITY_MIN + it * Prefs.HANDLE_OPACITY_STEP
                applyHandle()
            }
        }
    }

    private fun handleColours() {
        group(R.string.handle_colours) {
            // Each colour ends with Your own colour, which opens the picker and is only picked on Use colour.
            swatches(R.string.handle_colour, usualColours.map { EdgeHandle.idleColour(it.first) },
                usualColours.map { it.second }, usualColours.indexOfFirst { it.first == Prefs.handleColour },
                custom = Prefs.handleColourRgb.takeIf { Prefs.handleColour == Prefs.COLOUR_CUSTOM },
                onCustom = {
                    pickHandleColour(Prefs.handleColourRgb) {
                        Prefs.handleColourRgb = it
                        Prefs.handleColour = Prefs.COLOUR_CUSTOM
                        changed()
                        applyHandle()
                        reshow()
                    }
                }) {
                Prefs.handleColour = usualColours[it].first
                applyHandle()
                reshow()
            }
            swatches(R.string.handle_new_colour, newColours.map { EdgeHandle.newColour(this, it.first) },
                newColours.map { it.second }, newColours.indexOfFirst { it.first == Prefs.handleNewColour },
                custom = Prefs.handleNewRgb.takeIf { Prefs.handleNewColour == Prefs.NEW_CUSTOM },
                onCustom = {
                    pickHandleColour(Prefs.handleNewRgb) {
                        Prefs.handleNewRgb = it
                        Prefs.handleNewColour = Prefs.NEW_CUSTOM
                        changed()
                        applyHandle()
                        reshow()
                    }
                }) {
                Prefs.handleNewColour = newColours[it].first
                applyHandle()
                reshow()
            }
            swatches(R.string.handle_pending_colour, newColours.map { EdgeHandle.newColour(this, it.first) },
                newColours.map { it.second }, newColours.indexOfFirst { it.first == Prefs.handlePendingColour },
                custom = Prefs.handlePendingRgb.takeIf { Prefs.handlePendingColour == Prefs.NEW_CUSTOM },
                onCustom = {
                    pickHandleColour(Prefs.handlePendingRgb) {
                        Prefs.handlePendingRgb = it
                        Prefs.handlePendingColour = Prefs.NEW_CUSTOM
                        changed()
                        applyHandle()
                        reshow()
                    }
                }) {
                Prefs.handlePendingColour = newColours[it].first
                applyHandle()
                reshow()
            }
        }
    }

    private fun handlePlacement() {
        group(R.string.handle_placement) {
            slider(R.string.handle_position, 100, (Prefs.handleY * 100).toInt()) {
                Prefs.handleY = it / 100f
                applyHandle()
            }
            toggle(R.string.handle_landscape, null, { Prefs.handleHideLandscape }) {
                Prefs.handleHideLandscape = it
                applyHandle()
            }
        }
    }

    /**
     * Superpowers: the accessibility service (ADR 0001, ADR 0051) and what it unlocks, with a way
     * to the handle's gestures, since most of what it unlocks is picked there (ADR 0078).
     */
    private fun superpowers() {
        group {
            permission(R.string.superpowers_access, R.string.superpowers_access_desc,
                granted = { StatusBarSwipe.isEnabled(this) },
                broken = { settled && StatusBarSwipe.isEnabled(this) && StatusBarSwipe.instance == null }) {
                superpowersAsked = !StatusBarSwipe.isEnabled(this)
                val page = app.chronotif.SuperpowersTile.page(this)
                if (tryOpen(page)) app.chronotif.SuperpowersTile.showRowHint(this, page) else open(page)
            }
            // The feature is optional, so the restricted-settings hint waits until someone tries it.
            val restricted = item(null, getString(R.string.perm_restricted_hint))
            refreshers += {
                restricted.visibility =
                    if (Build.VERSION.SDK_INT >= 33 && superpowersAsked && !StatusBarSwipe.isEnabled(this)) View.VISIBLE else View.GONE
            }
            // Some banking apps refuse to run beside any accessibility service, so the tile is
            // offered to switch Superpowers off and back on without coming here (ADR 0079).
            if (Build.VERSION.SDK_INT >= 33 && !Prefs.superpowersTileAdded) {
                item(null, getString(R.string.superpowers_tile_hint), content = LinearLayout(this).apply {
                    addView(button("+ " + getString(R.string.superpowers_service_label), filled = false) {
                        getSystemService(StatusBarManager::class.java).requestAddTileService(
                            ComponentName(context, app.chronotif.SuperpowersTile::class.java),
                            getString(R.string.superpowers_service_label),
                            Icon.createWithResource(context, R.drawable.ic_superpowers),
                            mainExecutor,
                        ) { result ->
                            // Android answers before it binds the tile, so onTileAdded may not have run yet.
                            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                                result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                                Prefs.superpowersTileAdded = true
                            }
                            body.post { if (current == Section.SUPERPOWERS) reshow() }
                        }
                    })
                })
            }
        }
        group(R.string.superpowers_unlocks) {
            toggle(R.string.status_swipe_enabled, R.string.status_swipe_desc, { Prefs.statusSwipeEnabled }) {
                Prefs.statusSwipeEnabled = it
                StatusBarSwipe.instance?.refresh()
            }
            item(R.string.superpowers_handle, getString(R.string.superpowers_handle_desc), trailing = chevron()) { openHandleGestures() }
            item(R.string.superpowers_sleep, getString(R.string.superpowers_sleep_desc))
        }
    }

    /** The Edge handle page on its Gestures Tab, where the System actions are picked. */
    private fun openHandleGestures() {
        Prefs.setSettingsTab(Section.HANDLE.name, resources.getResourceEntryName(R.string.handle_gestures))
        if (current == Section.HANDLE) show(Section.HANDLE)
        // Also takes the page's place back from the section list.
        select(Section.HANDLE)
    }

    /**
     * Back from Android's Accessibility settings with Superpowers newly on: most of what they unlock
     * is a Handle action nobody has picked yet, so say so and offer the gestures.
     */
    private fun superpowersTurnedOn() {
        if (!superpowersAsked || !StatusBarSwipe.isEnabled(this)) return
        superpowersAsked = false
        dialog()
            .setTitle(R.string.superpowers_on_title)
            .setMessage(R.string.superpowers_on_body)
            .setPositiveButton(R.string.superpowers_pick_gestures) { _, _ -> openHandleGestures() }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    private fun chevron() = ImageView(this).apply {
        setImageResource(R.drawable.ic_chevron)
        imageTintList = ColorStateList.valueOf(c.textSecondary)
        scaleType = ImageView.ScaleType.CENTER
        // Asked of the phone's language: the view itself only knows once it's in the page.
        rotation = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) 90f else -90f
    }

    private fun lock() {
        when (tab) {
            R.string.lock_setups -> lockSetups()
            R.string.lock_clock -> lockClock()
            R.string.lock_shortcuts -> lockShortcuts()
            else -> lockGeneral()
        }
    }

    /** When the lock-screen view shows, what it hides, Double-tap to sleep and the fingerprint fit. */
    private fun lockGeneral() {
        group {
            tiles(R.string.lock_mode, lockModes.map { getString(it) to null },
                columns = 3, selected = Prefs.lockMode) { Prefs.lockMode = it }
            toggle(R.string.lock_privacy, R.string.lock_privacy_desc, { Prefs.lockHideContent }) {
                Prefs.lockHideContent = it
            }
            toggle(R.string.lock_double_tap, R.string.lock_double_tap_desc, { Prefs.lockDoubleTapSleep }) {
                Prefs.lockDoubleTapSleep = it
            }
            // On every phone: some with a sensor under the screen don't say so (a Xiaomi 17T).
            val fitted = Prefs.fingerprintTop > 0f
            val fit = button(getString(if (fitted) R.string.fingerprint_fit_again else R.string.fingerprint_fit_button), filled = false) {
                open(Intent(this, FingerprintFitActivity::class.java))
            }
            item(R.string.fingerprint_fit, fingerprintDesc(), trailing = fit)
            // Back from fitting or removing the fit: show which it is now.
            refreshers += { if (current == Section.LOCK && fitted != Prefs.fingerprintTop > 0f) body.post { reshow() } }
        }
    }

    /**
     * The Lock setups (ADR 0063): each as a small lock screen, the one in use marked, a tap
     * putting another in use; Add and Remove; and whether the one in use draws its own picture
     * (ADR 0064). The Clock and Shortcuts Tabs edit the one in use.
     */
    private fun lockSetups() {
        val setups = LockSetups.all()
        val cur = LockSetups.current
        val wallpaper = SharedWallpaper(this)
        group(R.string.lock_setups) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, dp(6), 0)
            }
            var picked: View? = null
            setups.forEachIndexed { i, s ->
                val look = LockLook.of(s)
                val inUse = s.id == cur
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(4), dp(4), dp(4), dp(8))
                    background = c.pressable(if (inUse) c.picked else 0, dp(24).toFloat())
                    addView(LockClockPreview(context, SETUP_TILE_DP, wallpaper::get) { look }, Ui.lp(-2))
                    addView(text(getString(if (inUse) R.string.lock_setup_in_use else R.string.lock_setup_name, i + 1), 13f,
                        weight = if (inUse) 600 else 500).apply {
                        setTextColor(if (inUse) c.onPrimaryContainer else c.text)
                    }, Ui.lp(-2).apply { topMargin = dp(6) })
                    contentDescription = (getChildAt(1) as TextView).text
                    isSelected = inUse
                    setOnClickListener {
                        if (inUse) return@setOnClickListener
                        LockSetups.use(s.id)
                        LockPicture.warm(context)
                        changed()
                        reshow()
                    }
                    // Holding any setup offers to remove it, the one in use or not.
                    if (setups.size > 1) setOnLongClickListener {
                        dialog()
                            .setTitle(getString(R.string.lock_setup_remove_title, i + 1))
                            .setPositiveButton(R.string.lock_setup_remove) { _, _ ->
                                LockSetups.remove(this@SetupActivity, s.id)
                                LockPicture.warm(this@SetupActivity)
                                changed()
                                reshow()
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                        true
                    }
                }
                row.addView(tile, Ui.lp(-2).apply { if (i > 0) marginStart = dp(8) })
                if (inUse) picked = tile
            }
            item(null, getString(R.string.lock_setups_desc), content = android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(row)
                picked?.let { v -> post { requestChildRectangleOnScreen(row, android.graphics.Rect(v.left, 0, v.right, v.height), true) } }
            })
            item(null, content = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                if (setups.size < LockSetups.MAX) addView(button(getString(R.string.lock_setup_add), filled = true) {
                    // A copy looks the same until it's changed, its picture included once copied.
                    LockSetups.add(this@SetupActivity) { if (current == Section.LOCK) reshow() } ?: return@button
                    changed()
                    reshow()
                }, Ui.lp(-2).apply { marginEnd = dp(8) })
                if (setups.size > 1) addView(button(getString(R.string.lock_setup_remove), filled = false) {
                    LockSetups.remove(this@SetupActivity, LockSetups.current)
                    LockPicture.warm(this@SetupActivity)
                    changed()
                    reshow()
                }, Ui.lp(-2))
            })
        }
        group {
            val own = Prefs.lockPicture
            segmented(R.string.lock_wallpaper, listOf(getString(R.string.lock_wallpaper_phone), getString(R.string.lock_wallpaper_own)),
                if (own) 1 else 0, note = getString(if (own) R.string.lock_wallpaper_own_desc else R.string.lock_wallpaper_phone_desc)) {
                when {
                    it == 0 -> {
                        Prefs.lockPicture = false
                        // Nothing to draw, so nothing kept in memory (ADR 0064).
                        LockPicture.drop()
                        reshow()
                    }
                    LockPicture.file(this, LockSetups.current).exists() -> {
                        Prefs.lockPicture = true
                        LockPicture.warm(this)
                        reshow()
                    }
                    // Nothing picked for this setup yet: choosing its own picture starts with picking one.
                    else -> pickLockPicture()
                }
            }
            if (own) item(null, content = LinearLayout(this).apply {
                addView(button(getString(R.string.lock_wallpaper_change), filled = false) { pickLockPicture() }, Ui.lp(-2))
            })
        }
    }

    private fun pickLockPicture() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(PreviewWallpaper.pickIntent(), REQUEST_LOCK_PICTURE)
        } catch (e: android.content.ActivityNotFoundException) {
            android.util.Log.w("SetupActivity", "No app picks images", e)
        }
    }

    /** With more than one Lock setup, which one the Tab's changes go to. */
    private fun editingSetup() {
        val setups = LockSetups.all()
        if (setups.size < 2) return
        val n = setups.indexOfFirst { it.id == LockSetups.current } + 1
        footnote(getString(R.string.lock_setups_editing, n), top = 8)
    }

    /**
     * Which parts of the Clock face show (ADR 0046), where the lock-screen view's clock rests and
     * how big it is (ADR 0036), and its style, colour and side (ADR 0063), over a preview that follows.
     */
    private fun lockClock() {
        editingSetup()
        val preview = LockClockPreview(this, CLOCK_PREVIEW_DP)
        lateinit var position: View
        lateinit var size: View
        // Position places whatever part shows; Size only sizes the time. Each keeps its value while greyed out.
        fun grey() {
            available(position, Prefs.lockShowTime || Prefs.lockShowDate)
            available(size, Prefs.lockShowTime)
        }
        group(R.string.lock_clock) {
            val aside = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            target.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), dp(16), 0, dp(16))
                addView(preview, Ui.lp(-2))
                addView(aside, LinearLayout.LayoutParams(0, -2, 1f))
            }, Ui.lp())
            val card = target
            target = aside
            toggle(R.string.lock_show_time, null, { Prefs.lockShowTime }) {
                Prefs.lockShowTime = it
                preview.refresh()
                grey()
            }
            toggle(R.string.lock_show_date, null, { Prefs.lockShowDate }) {
                Prefs.lockShowDate = it
                preview.refresh()
                grey()
            }
            // A setup with its own picture shows that; the phone's wallpaper is for the rest (ADR 0064).
            if (!Prefs.lockPicture) previewWallpaper()
            target = card
            position = slider(R.string.lock_clock_position, LockClock.POSITION_MAX / LockClock.POSITION_STEP, Prefs.lockClockPosition / LockClock.POSITION_STEP,
                label = { lockClockPositionLabel(it * LockClock.POSITION_STEP) }) {
                Prefs.lockClockPosition = it * LockClock.POSITION_STEP
                preview.refresh()
            }
            size = slider(R.string.lock_clock_size, LockClock.SIZE_MAX - LockClock.SIZE_MIN, Prefs.lockClockSize - LockClock.SIZE_MIN,
                label = { getString(R.string.lock_clock_size, LockClock.SIZE_MIN + it) }) {
                Prefs.lockClockSize = LockClock.SIZE_MIN + it
                preview.refresh()
            }
        }
        group(R.string.lock_clock_look) {
            val styles = LockClock.Style.entries
            tiles(R.string.lock_clock_style, styles.map { st -> getString(clockStyleName(st)) to { clockStyleSample(st) } },
                columns = 5, selected = styles.indexOf(Prefs.lockClockStyle)) {
                Prefs.lockClockStyle = styles[it]
                preview.refresh()
            }
            swatches(R.string.lock_clock_colour, LockClock.COLOURS, clockColourNames,
                LockClock.COLOURS.indexOf(Prefs.lockClockColour).coerceAtLeast(0)) {
                Prefs.lockClockColour = LockClock.COLOURS[it]
                preview.refresh()
            }
            val sides = LockClock.Align.entries
            segmented(R.string.lock_clock_align, listOf(getString(R.string.lock_clock_align_start), getString(R.string.lock_clock_align_centre),
                getString(R.string.lock_clock_align_end)), sides.indexOf(Prefs.lockClockAlign)) {
                Prefs.lockClockAlign = sides[it]
                preview.refresh()
            }
        }
        grey()
    }

    private val clockColourNames = listOf(R.string.lock_clock_colour_white, R.string.lock_clock_colour_cream, R.string.lock_clock_colour_rose,
        R.string.lock_clock_colour_mint, R.string.lock_clock_colour_sky, R.string.lock_clock_colour_lilac, R.string.lock_clock_colour_ink)

    private fun clockStyleName(st: LockClock.Style) = when (st) {
        LockClock.Style.STANDARD -> R.string.lock_clock_style_standard
        LockClock.Style.THIN -> R.string.lock_clock_style_thin
        LockClock.Style.HEAVY -> R.string.lock_clock_style_heavy
        LockClock.Style.SERIF -> R.string.lock_clock_style_serif
        LockClock.Style.MONO -> R.string.lock_clock_style_mono
    }

    /** A style's tile shows a time in it. */
    private fun clockStyleSample(st: LockClock.Style): View = text("9:41", 19f).apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        val family = st.family?.let { android.graphics.Typeface.create(it, android.graphics.Typeface.NORMAL) } ?: android.graphics.Typeface.DEFAULT
        typeface = android.graphics.Typeface.create(family, st.weight, false)
    }

    /**
     * What the lock-clock preview draws behind the clock (ADR 0054): a picture picked here, else the
     * lock wallpaper when Chronotif may read it, else the stand-in.
     */
    private fun previewWallpaper() {
        val picked = PreviewWallpaper.picked(this)
        val readable = PreviewWallpaper.readable(this)
        val canAllow = Files.allFilesBuild(this) && !readable
        val buttons = LinearLayout(this).apply {
            orientation = if (resources.configuration.fontScale > 1.2f) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            if (picked) {
                addView(button(getString(R.string.lock_preview_wallpaper_remove), filled = false) {
                    PreviewWallpaper.clear(this@SetupActivity) { reshow() }
                }, Ui.lp(-2))
            } else {
                // Straight to Android's page for Chronotif, one switch away, rather than a path through Settings.
                if (canAllow) addView(button(getString(R.string.lock_preview_wallpaper_allow), filled = true) {
                    open(Files.allFilesPage(this@SetupActivity))
                }, Ui.lp(-2).apply { marginEnd = dp(8) })
                addView(button(getString(R.string.lock_preview_wallpaper_pick), filled = false) { pickPreviewWallpaper() }, Ui.lp(-2))
            }
        }
        item(R.string.lock_preview_wallpaper, null, content = buttons)
        // Back from allowing All files access, or taking it away: the wallpaper shows, or goes.
        refreshers += { if (current == Section.LOCK && readable != PreviewWallpaper.readable(this)) body.post { reshow() } }
    }

    private fun pickPreviewWallpaper() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(PreviewWallpaper.pickIntent(), REQUEST_PREVIEW_WALLPAPER)
        } catch (e: android.content.ActivityNotFoundException) {
            android.util.Log.w("SetupActivity", "No app picks images", e)
        }
    }

    /** Greys out a slider row whose setting has nothing to change right now, or brings it back. */
    private fun available(row: View, on: Boolean) {
        fun set(v: View) {
            v.isEnabled = on
            if (v is ViewGroup) for (i in 0 until v.childCount) set(v.getChildAt(i))
        }
        set(row)
        row.alpha = if (on) 1f else 0.38f
    }

    private fun lockClockPositionLabel(position: Int) =
        if (position == 0) getString(R.string.lock_clock_position_top) else getString(R.string.lock_clock_position, position)

    /** What Fit to your fingerprint sensor says: whether it's fitted, or whether the phone says it has one. */
    private fun fingerprintDesc() = getString(when {
        Prefs.fingerprintTop > 0f -> R.string.fingerprint_fit_desc_fitted
        FingerprintSensor.present(this) -> R.string.fingerprint_fit_desc
        else -> R.string.fingerprint_fit_desc_unknown
    })

    private fun clockSizeLabel(size: Int) = getString(R.string.header_clock_size, size)

    private fun opacityLabel(percent: Int) = getString(R.string.handle_opacity, percent)

    private fun themeIndex() = themes.indexOfFirst { it.first == Prefs.settingsTheme }.coerceAtLeast(0)

    /** The two Lock-screen shortcuts, the QR scanner's need for Google Lens (ADR 0017), and its tile. */
    private fun lockShortcuts() {
        editingSetup()
        val lens = app.chronotif.GoogleLens.installed(this)
        val haptics = app.chronotif.Haptics.on(this)
        group(R.string.lock_shortcuts) {
            slot(R.string.lock_shortcut_left, left = true, lens)
            slot(R.string.lock_shortcut_right, left = false, lens)
            // Android drops every app's touch vibration while it's off, so holding a shortcut can't be felt.
            if (!haptics) item(R.string.lock_shortcut_haptics_off, getString(R.string.lock_shortcut_haptics_off_desc),
                trailing = button(getString(R.string.lock_shortcut_haptics_open), filled = false) {
                    open(Intent(Settings.ACTION_SOUND_SETTINGS))
                })
            if (!lens) {
                item(R.string.qr_scanner, getString(R.string.qr_needs_lens),
                    trailing = button(getString(R.string.qr_get_lens), filled = false) { app.chronotif.GoogleLens.get(this) })
            } else if (Build.VERSION.SDK_INT >= 33 && !Prefs.qrTileAdded) {
                item(null, getString(R.string.qr_tile_hint), content = LinearLayout(this).apply {
                    addView(button("+ " + getString(R.string.qr_tile_label), filled = false) {
                        getSystemService(StatusBarManager::class.java).requestAddTileService(
                            ComponentName(context, app.chronotif.QrTile::class.java),
                            getString(R.string.qr_tile_label),
                            Icon.createWithResource(context, R.drawable.ic_qr),
                            mainExecutor,
                        ) { result ->
                            // Android answers before it binds the tile, so onTileAdded may not have run yet.
                            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                                result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                                Prefs.qrTileAdded = true
                            }
                            body.post { if (current == Section.LOCK) reshow() }
                        }
                    })
                })
            }
        }
        // Back from the Play Store with Lens, or from Quick Settings with the tile: show it.
        val tile = Prefs.qrTileAdded
        refreshers += {
            if (current == Section.LOCK && (lens != app.chronotif.GoogleLens.installed(this) || tile != Prefs.qrTileAdded ||
                    haptics != app.chronotif.Haptics.on(this))) {
                body.post { reshow() }
            }
        }
    }

    /** A Handle gesture's row: what it does, with its icon, and a sheet to change it. */
    private fun gestureRow(g: app.chronotif.core.HandleGesture) {
        val action = Prefs.handleAction(g)
        val appKey = Prefs.handleActionApp(g)
        val lens = app.chronotif.GoogleLens.installed(this)
        // Tap waits to tell one tap from two only while Double-tap does something.
        val desc = if (g == app.chronotif.core.HandleGesture.DOUBLE_TAP && action != app.chronotif.core.HandleAction.NONE)
            getString(R.string.handle_double_tap_wait) else null
        val actionId = Prefs.handleActionId(g)
        item(gestureTitle(g), desc, trailing = actionValue(action, appKey, actionId), onClick = {
            ShortcutPicker(this, c, getString(gestureTitle(g)), app.chronotif.core.HandleAction.entries, action, appKey, lens,
                currentAction = actionId, onAction = { a ->
                    Prefs.setHandleAction(g, app.chronotif.core.HandleAction.ACTION, null, a.id)
                    app.chronotif.StatusBarSwipe.instance?.refresh()
                    reshow()
                }) { picked, chosen ->
                if (picked == app.chronotif.core.HandleAction.QR_SCANNER && !lens) {
                    showLensMissing(this, unlockFirst = { it() })
                    return@ShortcutPicker
                }
                Prefs.setHandleAction(g, picked, chosen?.let { app.chronotif.Launchables.key(this, it) })
                // An Edit action turns on the service's input method, and the last one turns it off (ADR 0077).
                app.chronotif.StatusBarSwipe.instance?.refresh()
                reshow()
            }.show()
        })
    }

    private fun gestureTitle(g: app.chronotif.core.HandleGesture) = when (g) {
        app.chronotif.core.HandleGesture.TAP -> R.string.handle_gesture_tap
        app.chronotif.core.HandleGesture.DOUBLE_TAP -> R.string.handle_gesture_double_tap
        app.chronotif.core.HandleGesture.HOLD -> R.string.handle_gesture_hold
        app.chronotif.core.HandleGesture.SWIPE_DOWN -> R.string.handle_gesture_swipe_down
        app.chronotif.core.HandleGesture.SWIPE_UP -> R.string.handle_gesture_swipe_up
        app.chronotif.core.HandleGesture.SWIPE_INWARD -> R.string.handle_gesture_swipe_inward
    }

    /** What a gesture or corner is set to, for its row: the action's name and icon, the app's, or the Custom action's. */
    private fun actionValue(action: app.chronotif.core.HandleAction, appKey: String?, actionId: String?): View {
        val chosen = if (action == app.chronotif.core.HandleAction.APP) app.chronotif.Launchables.find(this, appKey) else null
        val custom = if (action == app.chronotif.core.HandleAction.ACTION) app.chronotif.CustomActions.now.firstOrNull { it.id == actionId } else null
        val now = when (action) {
            app.chronotif.core.HandleAction.APP -> chosen?.label ?: getString(R.string.lock_shortcut_app_missing)
            app.chronotif.core.HandleAction.ACTION -> custom?.name ?: getString(R.string.action_missing)
            else -> getString(ShortcutPicker.label(action))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val icon = ImageView(context)
            val res = ShortcutPicker.icon(action)
            if (custom != null) {
                ActionLook.bind(context, icon, custom, c.textSecondary)
                icon.setPadding(dp(2), dp(2), dp(2), dp(2))
                addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) })
            } else if (res != null) {
                icon.setImageResource(res)
                icon.imageTintList = ColorStateList.valueOf(c.textSecondary)
                icon.setPadding(dp(2), dp(2), dp(2), dp(2))
            } else if (chosen != null) {
                app.chronotif.Launchables.icon(context, chosen) { icon.setImageDrawable(RoundedIcon(it)) }
            }
            if (custom == null && (res != null || chosen != null)) addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) })
            addView(text(now, 14f, secondary = true).apply { maxLines = 1 })
        }
    }

    /** One corner's row: what it's set to, with its icon, and a sheet to change it. */
    private fun slot(title: Int, left: Boolean, lens: Boolean) {
        val kind = if (left) Prefs.lockShortcutLeft else Prefs.lockShortcutRight
        val appKey = if (left) Prefs.lockShortcutLeftApp else Prefs.lockShortcutRightApp
        val actionId = if (left) Prefs.lockShortcutLeftAction else Prefs.lockShortcutRightAction
        val value = actionValue(ShortcutPicker.action(kind), appKey, actionId)
        item(title, trailing = value, onClick = {
            val other = if (left) Prefs.lockShortcutRight else Prefs.lockShortcutLeft
            ShortcutPicker(this, c, getString(title), app.chronotif.core.LockShortcut.choicesBeside(other).map(ShortcutPicker::action),
                ShortcutPicker.action(kind), appKey, lens, currentAction = actionId, onAction = { a ->
                    setSlot(left, app.chronotif.core.LockShortcut.ACTION, null, a.id)
                }) { action, chosen ->
                val picked = app.chronotif.core.LockShortcut.of(action.key, app.chronotif.core.LockShortcut.NONE)
                when {
                    picked == app.chronotif.core.LockShortcut.QR_SCANNER && !lens -> showLensMissing(this, unlockFirst = { it() })
                    chosen != null -> setSlot(left, picked, app.chronotif.Launchables.key(this, chosen))
                    else -> setSlot(left, picked, null)
                }
            }.show()
        })
    }

    private fun setSlot(left: Boolean, kind: app.chronotif.core.LockShortcut, appKey: String?, actionId: String? = null) {
        if (left) {
            Prefs.lockShortcutLeft = kind
            Prefs.lockShortcutLeftApp = appKey
            Prefs.lockShortcutLeftAction = actionId
        } else {
            Prefs.lockShortcutRight = kind
            Prefs.lockShortcutRightApp = appKey
            Prefs.lockShortcutRightAction = actionId
        }
        changed()
        reshow()
    }

    private fun search() {
        when (tab) {
            R.string.settings_tab_finds -> searchFinds()
            R.string.settings_tab_can_do -> searchCanDo()
            else -> searchGeneral()
        }
    }

    /** What's left to set up, how Search opens and where it sends the web, its widget and tile, and where its look is set. */
    private fun searchGeneral() {
        if (SearchSetup.left(this) > 0) searchChecklist()
        group {
            toggle(R.string.search_pull_down, R.string.search_pull_down_desc, { Prefs.pullDownSearch }) {
                Prefs.pullDownSearch = it
            }
            toggle(R.string.search_suggestions_switch, R.string.search_suggestions_switch_desc, { Prefs.searchSuggestions }) {
                Prefs.searchSuggestions = it
            }
            tiles(R.string.search_engine, engines.map { getString(it) to null }, columns = 2, selected = Prefs.searchEngine,
                note = getString(R.string.search_engine_desc)) { Prefs.searchEngine = it }
        }
        group {
            // Where a button can't add it, the row says how to by hand.
            if (SearchSetup.canPinWidget(this)) searchStep(SearchSetup.Step.WIDGET, getString(R.string.search_setup_widget_desc), R.string.add, filled = false) {
                SearchSetup.pinWidget(this)
            } else item(R.string.search_setup_widget, getString(R.string.search_setup_widget_manual))
            if (Build.VERSION.SDK_INT >= 33) searchStep(SearchSetup.Step.TILE, getString(R.string.search_setup_tile_desc), R.string.add, filled = false) {
                SearchSetup.addTile(this) { refreshAll() }
            } else item(R.string.search_setup_tile, getString(R.string.search_setup_tile_manual))
        }
        // Search's look is the Panel's, set under Appearance (ADR 0041); this says where.
        group {
            item(R.string.search_look, getString(R.string.search_look_desc), trailing = chevron()) { select(Section.APPEARANCE) }
        }
    }

    private fun searchFinds() {
        group {
            permissionToggle(R.string.search_find_contacts, R.string.search_find_contacts_desc,
                android.Manifest.permission.READ_CONTACTS, { Prefs.searchContacts }) { Prefs.searchContacts = it }
            permissionToggle(R.string.search_calls, R.string.search_calls_desc,
                android.Manifest.permission.CALL_PHONE, { Prefs.searchCalls }) { Prefs.searchCalls = it }
            toggle(R.string.search_currency_rates, R.string.search_currency_rates_desc, { Prefs.currencyRates }) {
                Prefs.currencyRates = it
            }
            definitionsToggle()
            permissionToggle(R.string.search_find_calendar, R.string.search_find_calendar_desc,
                android.Manifest.permission.READ_CALENDAR, { Prefs.searchCalendar }) { Prefs.searchCalendar = it }
            filesToggle()
        }
    }

    /** What Search can do, as reference: no settings, so it's a Tab of its own after them. */
    private fun searchCanDo() {
        group {
            listOf(
                R.string.search_can_apps to R.string.search_can_apps_desc,
                R.string.search_can_math to R.string.search_can_math_desc,
                R.string.search_can_units to R.string.search_can_units_desc,
                R.string.search_can_time to R.string.search_can_time_desc,
                R.string.search_can_currency to R.string.search_can_currency_desc,
                R.string.search_can_definitions to R.string.search_can_definitions_desc,
                R.string.search_can_contacts to R.string.search_can_contacts_desc,
                R.string.search_can_calendar to R.string.search_can_calendar_desc,
                R.string.search_can_files to R.string.search_can_files_desc,
                R.string.search_can_clock to R.string.search_can_clock_desc,
                R.string.search_can_number to R.string.search_can_number_desc,
                R.string.search_can_settings to R.string.search_can_settings_desc,
                R.string.search_can_web to R.string.search_can_web_desc,
                R.string.search_can_tabs to R.string.search_can_tabs_desc,
                R.string.search_can_handoff to R.string.search_can_handoff_desc,
            ).forEach { (title, desc) -> item(title, getString(desc)) }
        }
        footnote(getString(R.string.search_can_private))
    }

    /**
     * The Custom actions library (ADR 0060): each action with its icon and kind, a tap to edit it,
     * then Add action. Read off the main thread; the page fills in once it's read, and again after
     * the editor saves.
     */
    private fun actions() {
        val list = app.chronotif.CustomActions.now
        if (list.isNotEmpty()) group {
            for (a in list) actionRow(a)
        }
        group {
            item(R.string.action_add, getString(R.string.action_add_desc), trailing = ImageView(this).apply {
                setImageResource(R.drawable.ic_add)
                imageTintList = ColorStateList.valueOf(c.primary)
            }, onClick = { ActionEditorActivity.open(this, null) })
        }
        footnote(getString(R.string.actions_desc))
        // Back from the editor, which saved or deleted one: the list as it is now.
        refreshers += { if (current == Section.ACTIONS && app.chronotif.CustomActions.now !== list) body.post { reshow() } }
    }

    /** One action's row: its icon, name and kind, a star when it's a Search favourite. */
    private fun actionRow(a: app.chronotif.core.CustomAction) {
        val icon = ImageView(this)
        ActionLook.bind(this, icon, a, c.textSecondary)
        // A request to an http:// address says so on its row too, not only in the editor (ADR 0060).
        val plain = a.kind == app.chronotif.core.CustomAction.Kind.REQUEST && a.target.trim().startsWith("http://", ignoreCase = true)
        val kind = getString(ActionLook.label(a.kind)) + (if (a.keyword.isNotBlank()) " · " + a.keyword else "") +
            (if (plain) " · " + getString(R.string.action_unencrypted) else "")
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            minimumHeight = dp(64)
            addView(icon, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(16) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(a.name, 16f, weight = 500).apply { maxLines = 1 })
                addView(text(kind, 13.5f, secondary = true).apply { maxLines = 1 }, gap(2))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (a.favourite) addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_star)
                imageTintList = ColorStateList.valueOf(c.primary)
                contentDescription = getString(R.string.action_favourite)
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(12) })
            setOnClickListener { ActionEditorActivity.open(this@SetupActivity, a.id) }
        }
        target.addView(row, Ui.lp())
    }

    private fun updates() {
        group {
            segmented(R.string.update_channel_label, listOf(getString(R.string.update_stable), getString(R.string.update_nightly)),
                if (Prefs.nightlyUpdates) 1 else 0, note = getString(R.string.update_channel_desc)) {
                Prefs.nightlyUpdates = it == 1
                Prefs.updateFailedVersion = null
            }
        }
        group {
            toggle(R.string.update_auto, R.string.update_auto_desc, { Prefs.autoUpdate }) {
                Prefs.autoUpdate = it
                Prefs.autoUpdateNoticed = true
                Updater.sync(this)
                if (it && Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 0)
                refreshers.forEach { r -> r() }
            }
            val install = permission(R.string.perm_install, R.string.perm_install_desc,
                granted = { packageManager.canRequestPackageInstalls() }) {
                open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            }
            refreshers += { install.visibility = if (Prefs.autoUpdate) View.VISIBLE else View.GONE }
            // Without notifications, Update available goes unseen.
            permission(R.string.perm_update_notifications, R.string.perm_update_notifications_desc,
                granted = { Updater.canNotify(this) }) {
                // Android's page for Chronotif's notifications covers both being blocked and the Updates channel being off.
                open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
        }
        val updateStatus = text("", 13f, secondary = true).apply { visibility = View.GONE }
        val check = button(getString(R.string.update_check_now), filled = true) { Updater.run(this, manual = true) }
        // Also run by [onUpdater] while Settings is in front, so a daily check's progress shows too.
        refreshers += {
            val status = Updater.status
            updateStatus.text = status
            updateStatus.visibility = if (status == null) View.GONE else View.VISIBLE
            check.text = Updater.available?.let { getString(R.string.update_install_now, it) } ?: getString(R.string.update_check_now)
            check.isEnabled = !Updater.busy
            check.alpha = if (Updater.busy) 0.6f else 1f
        }
        body.addView(check, gap(16).apply { width = -2; marginStart = dp(4) })
        body.addView(updateStatus, gap(8).apply { marginStart = dp(4) })
    }

    private fun about() {
        group(R.string.setup_privacy) {
            item(null, getString(R.string.privacy_body))
            toggle(R.string.usage_data, R.string.usage_data_desc, { Prefs.usageData }) {
                UsageData.set(it)
                Prefs.usageNoticed = true
            }
            item(R.string.usage_data_whats_sent, getString(R.string.usage_data_whats_sent_desc)) { openWhatsSent() }
        }
        footnote(getString(R.string.version, AppVersion.name))
    }

    private fun support() {
        group {
            item(null, getString(R.string.support_body), content = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(button(getString(R.string.support_kofi), filled = true) {
                    Prefs.supportTapped = true
                    if (!tryOpen(Intent(Intent.ACTION_VIEW, Uri.parse(KOFI)))) {
                        android.widget.Toast.makeText(this@SetupActivity, R.string.link_open_failed, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }, Ui.lp(-2))
            })
        }
    }

    // --- Support sheet ---

    private var supportSheet: View? = null

    /**
     * Asks, over Settings only, whether Chronotif is worth supporting. Support leads to its
     * section; Not now, Back or a tap beside it just close it. Either way it counts as shown.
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
                    select(Section.SUPPORT)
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

    /** The panel header's clock and date, over a preview that follows each change. */
    private fun header() {
        val preview = PanelHeaderPreview(this)
        body.addView(preview, gap(8))
        group(R.string.header_title) {
            // Hidden with the clock or the date they set up; the line-up only matters beside the clock.
            val clockOptions = ArrayList<View>()
            val dateOptions = ArrayList<View>()
            val positionOptions = ArrayList<View>()
            val besideOptions = ArrayList<View>()
            fun refresh() {
                fun show(views: List<View>, on: Boolean) = views.forEach { it.visibility = if (on) View.VISIBLE else View.GONE }
                show(clockOptions, Prefs.headerClock)
                show(dateOptions, Prefs.headerDate)
                show(positionOptions, Prefs.headerClock && Prefs.headerDate)
                show(besideOptions, Prefs.headerClock && Prefs.headerDate && Prefs.headerDateBeside)
                preview.refresh()
            }
            // A switch's row is its parent's parent: see item().
            fun M3Switch.row() = parent.parent as View
            toggle(R.string.header_clock, null, { Prefs.headerClock }) {
                Prefs.headerClock = it
                refresh()
            }
            clockOptions += slider(R.string.header_clock_size, Prefs.CLOCK_SIZE_MAX - Prefs.CLOCK_SIZE_MIN,
                Prefs.headerClockSize - Prefs.CLOCK_SIZE_MIN, label = { clockSizeLabel(Prefs.CLOCK_SIZE_MIN + it) }) {
                Prefs.headerClockSize = Prefs.CLOCK_SIZE_MIN + it
                preview.refresh()
            }
            // Not one of the clock's options: it also sets the lock-screen clock and the times in Search (ADR 0057).
            segmented(R.string.time_format, timeFormats.map { getString(it) }, Prefs.timeFormat.ordinal,
                note = getString(R.string.time_format_note)) {
                Prefs.timeFormat = TimeFormat.of(it)
                preview.refresh()
            }
            toggle(R.string.header_date, null, { Prefs.headerDate }) {
                Prefs.headerDate = it
                refresh()
            }
            positionOptions += segmented(R.string.header_date_position,
                listOf(getString(R.string.header_date_under), getString(R.string.header_date_beside)),
                if (Prefs.headerDateBeside) 1 else 0) {
                Prefs.headerDateBeside = it == 1
                refresh()
            }
            besideOptions += segmented(R.string.header_date_align, dateAligns.map { getString(it) },
                Prefs.headerDateAlign) {
                Prefs.headerDateAlign = it
                preview.refresh()
            }
            val full = getString(R.string.header_name_full)
            val short = getString(R.string.header_name_short)
            dateOptions += segmented(R.string.header_weekday, listOf(getString(R.string.value_off), short, full),
                if (!Prefs.headerWeekday) 0 else if (Prefs.headerShortWeekday) 1 else 2) {
                Prefs.headerWeekday = it > 0
                if (it > 0) Prefs.headerShortWeekday = it == 1
                preview.refresh()
            }
            dateOptions += segmented(R.string.header_month, listOf(short, full), if (Prefs.headerShortMonth) 0 else 1) {
                Prefs.headerShortMonth = it == 0
                preview.refresh()
            }
            dateOptions += toggle(R.string.header_year, null, { Prefs.headerYear }) {
                Prefs.headerYear = it
                preview.refresh()
            }.row()
            toggle(R.string.header_settings, null, { Prefs.headerSettings }) {
                Prefs.headerSettings = it
                preview.refresh()
            }
            refresh()
        }
        footnote(getString(R.string.header_desc))
    }

    /**
     * A setting changed. The panel can open over settings (edge handle, Open panel) while this
     * screen stays resumed, so the kept panel goes now, not only in [onPause]: the next open
     * builds one that shows the change.
     */
    private fun changed() {
        Panel.drop()
    }

    private fun applyHandle() {
        ListenerService.instance?.refreshHandle()
    }

    private fun openListenerSettings() {
        // Granted but not connected (process killed and never rebound): ask to reconnect first.
        if (Prefs.enabled && ListenerService.instance == null) ListenerService.follow(this)
        listenerAsked = !ListenerService.isEnabled(this)
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(this, ListenerService::class.java).flattenToString(),
        )
        if (!tryOpen(detail)) open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    /** Opens a settings screen, falling back to this app's info page. */
    private fun open(intent: Intent) {
        if (!tryOpen(intent)) {
            tryOpen(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun tryOpen(intent: Intent) = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    // --- Search ---

    /**
     * One searchable setting: a row on a section's page, or the page itself (no [title] row), on
     * its [tab], or 0 for a row every Tab shows.
     */
    private class Entry(
        val section: Section,
        val tab: Int,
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
        if (requestCode == REQUEST_PREVIEW_WALLPAPER) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) PreviewWallpaper.save(this, uri) { ok ->
                if (ok) reshow()
                else android.widget.Toast.makeText(this, R.string.lock_preview_wallpaper_failed, android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (requestCode == REQUEST_LOCK_PICTURE) {
            val uri = data?.data
            val id = LockSetups.current
            if (resultCode == RESULT_OK && uri != null) LockPicture.save(this, id, uri) { ok ->
                if (ok && id == LockSetups.current) {
                    Prefs.lockPicture = true
                    LockPicture.warm(this)
                    changed()
                }
                if (ok) reshow()
                else android.widget.Toast.makeText(this, R.string.lock_preview_wallpaper_failed, android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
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

    /** The bar over the list and every page: Back to the list on a narrow screen's page, then a field that opens search. */
    private fun searchBar() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(4), 0)
        background = c.pressable(c.high, dp(28).toFloat())
        lead = ImageView(context).apply {
            setImageResource(R.drawable.ic_search)
            imageTintList = ColorStateList.valueOf(c.textSecondary)
            scaleType = ImageView.ScaleType.CENTER
            setOnClickListener { goHome() }
            isClickable = false
        }
        addView(lead, LinearLayout.LayoutParams(dp(48), dp(48)))
        addView(text(getString(R.string.settings_search_hint), 16f, secondary = true).apply {
            setPadding(dp(4), 0, 0, 0)
            maxLines = 1
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (canSpeak) addView(micButton(), LinearLayout.LayoutParams(dp(48), dp(48)))
        contentDescription = getString(R.string.settings_search_hint)
        setOnClickListener { openSearch() }
    }

    private fun pageBar() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(4), dp(16), 0)
        fun icon(res: Int, name: Int, act: () -> Unit) = ImageView(context).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(c.text)
            scaleType = ImageView.ScaleType.CENTER
            background = c.pressable(0, dp(24).toFloat())
            contentDescription = getString(name)
            setOnClickListener { act() }
        }
        addView(icon(R.drawable.ic_arrow_back, if (fromTutorial) R.string.tutorial_return else R.string.settings_sections) { if (fromTutorial) finish() else goHome() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        pageTitle = text("", 24f, weight = 500).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        addView(pageTitle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        addView(icon(R.drawable.ic_search, R.string.settings_search_hint) { openSearch() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        pageSwitch = FrameLayout(context)
        addView(pageSwitch, Ui.lp(-2))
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
                resultRows.firstOrNull()?.view?.takeIf { it.visibility == View.VISIBLE }
                    ?.let { (it.getTag(R.id.search_entry) as? Entry)?.let(::pick) }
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
        // What was typed or said now is matched against the settings as they are now.
        index = null
        searchLayer.visibility = View.VISIBLE
        query.setText(text ?: "")
        query.setSelection(query.text.length)
        showResults()
        // The index and the result rows are ready before the first letter: made once search has
        // drawn, not on the keystroke.
        searchLayer.postOnAnimation {
            searchLayer.post {
                if (!searching) return@post
                if (index == null) index = buildIndex()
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

    /**
     * Reads the settings from res/xml/settings_search.xml, each page also findable by its name,
     * without building any page: a row's words are its section, group, description and keywords.
     * Rows a page shows only sometimes ("when") are left out while it doesn't.
     */
    private fun buildIndex(): List<Entry> {
        val out = ArrayList<Entry>()
        val p = resources.getXml(R.xml.settings_search)
        fun res(name: String) = p.getAttributeResourceValue(null, name, 0).takeIf { it != 0 }
        fun shown() = when (p.getAttributeValue(null, "when")) {
            null -> true
            "xiaomi" -> isXiaomi
            "usage_notice" -> !Prefs.usageNoticed
            "auto_update_notice" -> Prefs.autoUpdate && !Prefs.autoUpdateNoticed
            "haptics_off" -> !app.chronotif.Haptics.on(this)
            "lens_missing" -> !app.chronotif.GoogleLens.installed(this)
            "sidebar_blocks_back" -> HyperOsSidebar.blocksBack(this)
            "swipe_actions" -> Prefs.swipeToClear && Prefs.swipeActions
            "clock" -> Prefs.headerClock
            "date" -> Prefs.headerDate
            "clock_and_date" -> Prefs.headerClock && Prefs.headerDate
            "date_beside_clock" -> Prefs.headerClock && Prefs.headerDate && Prefs.headerDateBeside
            "auto_update" -> Prefs.autoUpdate
            else -> error("Unknown when in settings_search.xml")
        }
        try {
            var section = Section.GENERAL
            var sectionStart = 0
            var sectionKeywords: String? = null
            var tab = 0
            var heading: Int? = null
            var groupShown = true
            while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> when (p.name) {
                        "section" -> {
                            section = Section.valueOf(p.getAttributeValue(null, "name"))
                            sectionStart = out.size
                            sectionKeywords = res("keywords")?.let(::getString)
                        }
                        "tab" -> {
                            tab = res("title")?.takeIf { it in section.tabs } ?: error("A tab its section lacks in settings_search.xml")
                            res("keywords")?.let { keywords ->
                                val name = getString(tab)
                                val other = listOfNotNull(getString(section.title), res("summary")?.let(::getString), getString(keywords))
                                out += Entry(section, tab, null, name, getString(section.title), SettingMatch.Doc(name, other.joinToString(" ")))
                            }
                        }
                        "group" -> {
                            heading = res("heading")
                            groupShown = shown()
                        }
                        "setting" -> if (groupShown && shown()) {
                            val title = res("title") ?: error("A setting without a title in settings_search.xml")
                            val label = when (title) {
                                R.string.header_clock_size -> clockSizeLabel(Prefs.headerClockSize)
                                R.string.lock_clock_position -> lockClockPositionLabel(Prefs.lockClockPosition)
                                R.string.lock_clock_size -> getString(R.string.lock_clock_size, Prefs.lockClockSize)
                                R.string.handle_opacity -> opacityLabel(Prefs.handleOpacity)
                                R.string.handle_count_size -> getString(R.string.handle_count_size, Prefs.handleCountSize)
                                R.string.appearance_blur -> blurLabel(Prefs.blur)
                                R.string.appearance_dim -> getString(R.string.appearance_dim, dimNow())
                                R.string.appearance_opacity -> getString(R.string.appearance_opacity, Prefs.cardOpacity)
                                R.string.appearance_corner -> getString(R.string.appearance_corner, Prefs.cardCorner)
                                R.string.card_size -> getString(R.string.card_size, Prefs.cardSize)
                                else -> getString(title)
                            }
                            val desc = when (title) {
                                R.string.fingerprint_fit -> fingerprintDesc()
                                R.string.search_definitions -> definitionsDesc()
                                else -> res("summary")?.let(::getString)
                            }
                            val sectionName = getString(section.title)
                            val headingName = heading?.let(::getString)
                            // Where to find it: the Tab when the section has them, else the group.
                            val place = if (tab != 0) getString(tab) else headingName
                            val path = if (place != null) "$sectionName › $place" else sectionName
                            val other = listOfNotNull(sectionName, place, headingName, desc, res("keywords")?.let(::getString))
                                .distinct().joinToString(" ")
                            out += Entry(section, tab, title, label, path, SettingMatch.Doc(label, other))
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> when (p.name) {
                        "tab" -> tab = 0
                        "group" -> {
                            heading = null
                            groupShown = true
                        }
                        // The page itself, unless a row already has its name.
                        "section" -> {
                            val name = getString(section.title)
                            if (out.subList(sectionStart, out.size).none { it.label == name }) {
                                out.add(sectionStart, Entry(section, 0, null, name, getString(R.string.settings_search_page),
                                    SettingMatch.Doc(name, sectionKeywords ?: "")))
                            }
                        }
                    }
                }
            }
        } finally {
            p.close()
        }
        return out
    }

    /**
     * What a setting is set to, for a shown result: a switch's On or Off, or the picked option's
     * name, read from the setting itself. Null for a row that shows no value.
     */
    private fun valueOf(e: Entry): String? {
        fun onOff(on: Boolean) = getString(if (on) R.string.value_on else R.string.value_off)
        fun <T> picked(options: List<Pair<T, Int>>, value: T) = options.firstOrNull { it.first == value }?.let { getString(it.second) }
        return when (e.title) {
            R.string.enabled -> onOff(Prefs.enabled)
            R.string.settings_theme -> getString(themes[themeIndex()].second)
            R.string.header_clock -> onOff(Prefs.headerClock)
            R.string.header_date -> onOff(Prefs.headerDate)
            R.string.instant_blur -> onOff(Prefs.instantBlur)
            R.string.header_date_position -> getString(if (Prefs.headerDateBeside) R.string.header_date_beside else R.string.header_date_under)
            R.string.header_date_align -> dateAligns.getOrNull(Prefs.headerDateAlign)?.let(::getString)
            R.string.header_weekday -> getString(when {
                !Prefs.headerWeekday -> R.string.value_off
                Prefs.headerShortWeekday -> R.string.header_name_short
                else -> R.string.header_name_full
            })
            R.string.header_year -> onOff(Prefs.headerYear)
            R.string.header_month -> getString(if (Prefs.headerShortMonth) R.string.header_name_short else R.string.header_name_full)
            R.string.time_format -> getString(timeFormats[Prefs.timeFormat.ordinal])
            R.string.header_settings -> onOff(Prefs.headerSettings)
            R.string.swipe_to_clear -> onOff(Prefs.swipeToClear)
            R.string.keep_order -> onOff(Prefs.keepOrder)
            R.string.swipe_actions -> onOff(Prefs.swipeActions)
            R.string.swipe_left -> picked(swipeChoices, Prefs.swipeLeft)
            R.string.swipe_right -> picked(swipeChoices, Prefs.swipeRight)
            R.string.swipe_snooze_length -> snoozeLengths.firstOrNull { it.first == Prefs.swipeSnooze }?.let(::snoozeName)
            R.string.stack_chats -> onOff(Prefs.stackChats)
            R.string.priority_limit -> priorityLimits.getOrNull(Prefs.PRIORITY_LIMITS.indexOf(Prefs.priorityLimitHours))?.let(::getString)
            R.string.appearance_style -> styleName()
            R.string.appearance_finish -> picked(finishes, Prefs.finish)
            R.string.appearance_card_colour -> picked(cardColours, Prefs.cardColour)
            R.string.appearance_accent -> picked(accents, Prefs.accent)
            R.string.animation_speed -> getString(when (Prefs.animationSpeed) {
                Prefs.ANIMATION_NORMAL -> R.string.animation_normal
                Prefs.ANIMATION_RELAXED -> R.string.animation_relaxed
                else -> R.string.animation_quick
            })
            R.string.handle_use -> onOff(Prefs.handleEnabled)
            R.string.handle_side -> getString(if (Prefs.handleRight) R.string.side_right else R.string.side_left)
            R.string.handle_shape -> shapes.firstOrNull { it.second == Prefs.handleShape }?.let { getString(it.first) }
            R.string.handle_fill -> picked(looks, Prefs.handleLook)
            R.string.handle_count -> picked(countModes, Prefs.handleCount)
            R.string.handle_pending_colour -> if (Prefs.handlePendingColour == Prefs.NEW_CUSTOM) Appearance.hex(Prefs.handlePendingRgb) else picked(newColours, Prefs.handlePendingColour)
            R.string.handle_colour -> if (Prefs.handleColour == Prefs.COLOUR_CUSTOM) Appearance.hex(Prefs.handleColourRgb) else picked(usualColours, Prefs.handleColour)
            R.string.handle_new_colour -> if (Prefs.handleNewColour == Prefs.NEW_CUSTOM) Appearance.hex(Prefs.handleNewRgb) else picked(newColours, Prefs.handleNewColour)
            R.string.handle_landscape -> onOff(Prefs.handleHideLandscape)
            R.string.status_swipe_enabled -> onOff(Prefs.statusSwipeEnabled)
            R.string.lock_mode -> lockModes.getOrNull(Prefs.lockMode)?.let(::getString)
            R.string.lock_privacy -> onOff(Prefs.lockHideContent)
            R.string.lock_double_tap -> onOff(Prefs.lockDoubleTapSleep)
            R.string.lock_wallpaper -> getString(if (Prefs.lockPicture) R.string.lock_wallpaper_own else R.string.lock_wallpaper_phone)
            R.string.lock_clock_style -> getString(clockStyleName(Prefs.lockClockStyle))
            R.string.lock_clock_colour -> clockColourNames.getOrNull(LockClock.COLOURS.indexOf(Prefs.lockClockColour))?.let(::getString)
            R.string.lock_clock_align -> getString(when (Prefs.lockClockAlign) {
                LockClock.Align.START -> R.string.lock_clock_align_start
                LockClock.Align.CENTRE -> R.string.lock_clock_align_centre
                LockClock.Align.END -> R.string.lock_clock_align_end
            })
            R.string.lock_show_time -> onOff(Prefs.lockShowTime)
            R.string.lock_show_date -> onOff(Prefs.lockShowDate)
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

    /** A search result as a test holds it to the pages: its section, Tab (0 on every Tab), title and value. */
    internal data class IndexRow(val section: String, val tab: Int, val title: Int?, val value: String?)

    internal fun searchIndex(): List<IndexRow> =
        buildIndex().map { IndexRow(it.section.name, it.tab, it.title, valueOf(it)) }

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

    private fun bind(i: Int, s: Section, label: String, path: String?, value: String?, typed: String, entry: Entry?, onClick: () -> Unit) {
        val r = resultRow(i)
        r.icon.setImageResource(s.icon)
        r.label.text = highlight(label, typed)
        r.path.text = path
        r.path.visibility = if (path == null) View.GONE else View.VISIBLE
        r.value.text = value
        r.value.visibility = if (value == null) View.GONE else View.VISIBLE
        r.view.setTag(R.id.search_entry, entry)
        r.view.setOnClickListener { onClick() }
        r.view.visibility = View.VISIBLE
    }

    private fun showResults() {
        val typed = query.text.toString()
        clearQuery.visibility = if (typed.isEmpty()) View.GONE else View.VISIBLE
        resultsScroll.scrollTo(0, 0)
        var shown = 0
        if (typed.isBlank()) {
            // Before typing: the pages, as in the section list.
            for (s in Section.entries) bind(shown++, s, getString(s.title), null, null, typed, null) { closeSearch(); select(s) }
        } else {
            val all = index ?: buildIndex().also { index = it }
            for (e in SettingMatch.search(all, typed, RESULTS) { it.doc }) {
                bind(shown++, e.section, e.label, e.path, valueOf(e), typed, e) { pick(e) }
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

    /** Opens a result's page and Tab, scrolled to its row, which flashes so the eye finds it. */
    private fun pick(e: Entry) {
        closeSearch()
        if (e.section != current || !built || (e.tab != 0 && e.tab != tab)) {
            current = e.section
            Prefs.settingsSection = e.section.name
            if (e.tab != 0) Prefs.setSettingsTab(e.section.name, resources.getResourceEntryName(e.tab))
            show(e.section)
            renderList()
        }
        if (!wide && home) {
            home = false
            applyHome(animate = false)
        }
        val title = e.title ?: return
        page.post {
            val row = body.findViewWithTag<View>(title) ?: run {
                // A page's own switch sits in the bar on a narrow screen, always in view.
                pageSwitch.findViewWithTag<View>(title)?.let(::flash)
                return@post
            }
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

    // --- Setting helpers ---

    private fun text(s: CharSequence, sp: Float, weight: Int = 400, secondary: Boolean = false) =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            if (weight != 400) typeface = Typeface.create(Typeface.DEFAULT, weight, false)
            setTextColor(if (secondary) c.textSecondary else c.text)
            setLineSpacing(0f, 1.1f)
        }

    private fun gap(top: Int) = Ui.lp().apply { topMargin = dp(top) }

    /**
     * Rows joined into one [SettingGroup], under an optional heading. The helpers called in [block]
     * add their rows to it.
     */
    private fun group(heading: Int? = null, block: () -> Unit): SettingGroup {
        // The open Tab's chip already names it.
        @Suppress("NAME_SHADOWING") val heading = heading?.takeIf { it != tab }
        if (heading != null) body.addView(text(getString(heading), 13f, weight = 600, secondary = true).apply {
            setPadding(dp(16), 0, dp(16), 0)
        }, gap(18))
        val g = SettingGroup(this, c)
        body.addView(g, gap(if (heading != null) 8 else 10))
        target = g
        block()
        target = body
        return g
    }

    /** Small print between groups. */
    private fun footnote(s: CharSequence, top: Int = 12) {
        body.addView(text(s, 13f, secondary = true).apply { setPadding(dp(4), 0, dp(4), 0) }, gap(top))
    }

    /**
     * A row: optional [title], optional [desc], then [content] below or [trailing] beside them.
     * Settings' search finds a titled row once it's listed in res/xml/settings_search.xml, where
     * SettingsSearchTest expects every one.
     */
    private fun item(
        title: Int?,
        desc: CharSequence? = null,
        trailing: View? = null,
        content: View? = null,
        /** A [desc] the caller keeps hold of, to change it as things stand. */
        line: TextView? = null,
        onClick: (() -> Unit)? = null,
    ): LinearLayout {
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (title != null) addView(text(getString(title), 16f, weight = 500))
            (line ?: desc?.let { text(it, 13.5f, secondary = true) })?.let { addView(it, if (title != null) gap(3) else Ui.lp()) }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(11), dp(18), dp(11))
            minimumHeight = dp(56)
            gravity = Gravity.CENTER_VERTICAL
            if (title != null) tag = title
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                if (trailing != null) addView(trailing, Ui.lp(-2).apply { marginStart = dp(16) })
            }, Ui.lp())
            if (content != null) addView(content, gap(if (title != null || desc != null) 12 else 0))
            if (onClick != null) setOnClickListener { onClick() }
        }
        target.addView(row, Ui.lp())
        return row
    }

    /** A pill-shaped button: filled for the thing to do next, tonal otherwise. */
    private fun button(label: CharSequence, filled: Boolean, onClick: () -> Unit) = text(label, 14f, weight = 600).apply {
        gravity = Gravity.CENTER
        minHeight = dp(40)
        setPadding(dp(20), 0, dp(20), 0)
        paint(this, filled)
        setOnClickListener { onClick() }
    }

    private fun paint(button: TextView, filled: Boolean) {
        button.setTextColor(if (filled) c.onPrimary else c.text)
        button.background = c.pressable(if (filled) c.primary else c.highest, dp(20).toFloat())
    }

    /**
     * A section's own on/off, as Android's Settings show one: a filled bar at the top of the page,
     * above every Tab, so it never hides behind one.
     */
    private fun mainSwitch(title: Int, desc: Int, value: () -> Boolean, onChange: (Boolean) -> Unit) {
        val sw = M3Switch(this, c)
        sw.setChecked(value(), animate = false)
        if (!wide) {
            pageSwitch.addView(FrameLayout(this).apply {
                minimumHeight = dp(48)
                setPadding(dp(8), dp(8), 0, dp(8))
                addView(sw)
                contentDescription = getString(title)
                tag = title
                accessibilityDelegate = M3Switch.RowAccessibility(sw)
                setOnClickListener {
                    sw.setChecked(!sw.isChecked, animate = true)
                    onChange(sw.isChecked)
                    changed()
                    renderList()
                }
            })
            refreshers += { if (sw.isChecked != value()) sw.setChecked(value(), animate = true) }
            return
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(getString(title), 18f, weight = 500).apply { setTextColor(c.onPrimaryContainer) })
            addView(text(getString(desc), 13.5f).apply { setTextColor(c.onPrimaryContainer) }, gap(3))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(72)
            setPadding(dp(22), dp(16), dp(18), dp(16))
            background = c.pressable(c.primaryContainer, dp(28).toFloat())
            tag = title
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            addView(sw, Ui.lp(-2).apply { marginStart = dp(16) })
            accessibilityDelegate = M3Switch.RowAccessibility(sw)
            setOnClickListener {
                sw.setChecked(!sw.isChecked, animate = true)
                onChange(sw.isChecked)
                changed()
                renderList()
            }
        }
        body.addView(row, gap(16))
        refreshers += { if (sw.isChecked != value()) sw.setChecked(value(), animate = true) }
    }

    private fun toggle(title: Int, desc: Int?, value: () -> Boolean, onChange: (Boolean) -> Unit): M3Switch {
        val sw = M3Switch(this, c)
        sw.setChecked(value(), animate = false)
        val row = item(title, desc?.let { getString(it) }, trailing = sw)
        row.accessibilityDelegate = M3Switch.RowAccessibility(sw)
        row.setOnClickListener {
            sw.setChecked(!sw.isChecked, animate = true)
            onChange(sw.isChecked)
            changed()
            renderList()
        }
        // Kept in step with the setting, which a checklist step above may change, or a permission taken away.
        refreshers += { if (sw.isChecked != value()) sw.setChecked(value(), animate = true) }
        return sw
    }

    // --- Search's checklist ([SearchSetup]).

    /**
     * What Search can do once allowed: a line and a button each, in one column, so the user can go
     * straight down it. It's there until each is on or put off; Finds has the same as switches.
     */
    private fun searchChecklist() {
        group(R.string.search_setup) {
            searchStep(SearchSetup.Step.CONTACTS, getString(R.string.search_setup_contacts_desc), R.string.allow,
                onAct = permissionRequest(android.Manifest.permission.READ_CONTACTS) { Prefs.searchContacts = it })
            searchStep(SearchSetup.Step.CALLS, getString(R.string.search_setup_calls_desc), R.string.allow,
                onAct = permissionRequest(android.Manifest.permission.CALL_PHONE) { Prefs.searchCalls = it })
            searchStep(SearchSetup.Step.CALENDAR, getString(R.string.search_setup_calendar_desc), R.string.allow,
                onAct = permissionRequest(android.Manifest.permission.READ_CALENDAR) { Prefs.searchCalendar = it })
            searchStep(SearchSetup.Step.FILES,
                getString(if (app.chronotif.Files.allFilesBuild(this)) R.string.search_setup_files_desc else R.string.search_setup_files_media_desc),
                R.string.allow, onAct = askFiles)
            searchStep(SearchSetup.Step.CURRENCY, getString(R.string.search_setup_currency_desc), R.string.turn_on) {
                Prefs.currencyRates = true
                refreshAll()
            }
            searchStep(SearchSetup.Step.DEFINITIONS, getString(R.string.search_setup_definitions_desc, size(app.chronotif.Dictionary.DOWNLOAD_BYTES)),
                R.string.turn_on) {
                app.chronotif.Dictionary.turnOn(this)
                refreshAll()
            }
            item(null, getString(R.string.search_setup_later), trailing = button(getString(R.string.not_now), filled = false) {
                SearchSetup.counted.filterNot { SearchSetup.done(this, it) }.forEach(SearchSetup::skip)
                reshow()
            })
        }
    }

    /** One line: what [step] gives, [act] on the right, and a check in its place once it's on or added. */
    private fun searchStep(step: SearchSetup.Step, desc: String, act: Int, filled: Boolean = true, onAct: () -> Unit) {
        val action = button(getString(act), filled, onAct).apply { minimumWidth = dp(88) }
        val mark = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.ic_check)
            imageTintList = ColorStateList.valueOf(c.good)
            contentDescription = getString(if (act == R.string.add) R.string.search_setup_added else R.string.search_setup_on)
        }
        item(SearchSetup.title(step), desc, trailing = FrameLayout(this).apply {
            addView(action, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(mark, FrameLayout.LayoutParams(dp(88), dp(40), Gravity.CENTER))
        })
        refreshers += {
            val done = SearchSetup.done(this, step)
            action.visibility = if (done) View.INVISIBLE else View.VISIBLE
            mark.visibility = if (done) View.VISIBLE else View.GONE
        }
    }

    /** What to do with a permission answer, by request code: a switch or a checklist step waits on each. */
    private val pendingPermission = HashMap<Int, (Boolean) -> Unit>()

    private fun granted(permission: String) =
        checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /**
     * Turns on what needs [permission]: at once if it's granted, otherwise after Android asks and
     * the user allows it. [set] gets the answer.
     */
    private fun permissionRequest(permission: String, set: (Boolean) -> Unit): () -> Unit {
        val code = REQUEST_SEARCH_PERMISSION + pendingPermission.size
        pendingPermission[code] = set
        return {
            if (!granted(permission)) {
                requestPermissions(arrayOf(permission), code)
            } else {
                set(true)
                refreshAll()
            }
        }
    }

    /**
     * A switch that needs [permission] (ADR 0008): turning it on asks for it, and it stays on only
     * if granted. Once Android stops asking, the switch points to the app's permission page.
     */
    private fun permissionToggle(title: Int, desc: Int, permission: String, value: () -> Boolean, set: (Boolean) -> Unit) {
        lateinit var s: M3Switch
        val ask = permissionRequest(permission) { granted ->
            set(granted)
            s.setChecked(granted, animate = true)
        }
        s = toggle(title, desc, { value() && granted(permission) }) { on ->
            if (!on || granted(permission)) set(on) else ask()
        }
    }

    /**
     * Turns on Files (ADR 0023). All files access isn't a permission Android asks about: it's a
     * page in Android's settings, so the switch is set first and shows on once the user is back
     * with it allowed. A build without it asks for the media permissions instead.
     */
    private val askFiles: () -> Unit by lazy {
        val media = app.chronotif.Files.mediaPermissions(this)
        val code = REQUEST_SEARCH_PERMISSION + pendingPermission.size
        pendingPermission[code] = { granted -> Prefs.searchFiles = granted || app.chronotif.Files.allowed(this) }
        val ask: () -> Unit = {
            when {
                app.chronotif.Files.allowed(this) -> {
                    Prefs.searchFiles = true
                    refreshAll()
                }
                app.chronotif.Files.allFilesBuild(this) -> {
                    Prefs.searchFiles = true
                    android.widget.Toast.makeText(this, R.string.search_files_page, android.widget.Toast.LENGTH_LONG).show()
                    open(app.chronotif.Files.allFilesPage(this))
                }
                media.isNotEmpty() -> requestPermissions(media, code)
            }
        }
        ask
    }

    private fun size(bytes: Long): String = android.text.format.Formatter.formatShortFileSize(this, bytes)

    private fun definitionsDesc() = getString(R.string.search_definitions_desc,
        size(app.chronotif.Dictionary.DOWNLOAD_BYTES), size(app.chronotif.Dictionary.INSTALLED_BYTES))

    /**
     * Definitions (ADR 0026). Turning it on starts the download at once; the line under the switch
     * follows it. Turning it off deletes the dictionary, so it asks first: Cancel leaves it on.
     */
    private fun definitionsToggle() {
        val download = size(app.chronotif.Dictionary.DOWNLOAD_BYTES)
        val installed = size(app.chronotif.Dictionary.INSTALLED_BYTES)
        val sw = M3Switch(this, c)
        sw.setChecked(Prefs.definitions, animate = false)
        val status = text("", 13f, secondary = true)
        val row = item(R.string.search_definitions, definitionsDesc(), trailing = sw, content = status)

        row.accessibilityDelegate = M3Switch.RowAccessibility(sw)
        row.setOnClickListener {
            if (!Prefs.definitions) {
                app.chronotif.Dictionary.turnOn(this)
                changed()
                refreshAll()
                renderList()
                return@setOnClickListener
            }
            dialog()
                .setTitle(R.string.search_definitions_delete_title)
                .setMessage(getString(R.string.search_definitions_delete_body, installed, download))
                .setPositiveButton(R.string.search_definitions_delete) { _, _ ->
                    app.chronotif.Dictionary.turnOff(this)
                    changed()
                    refreshAll()
                    renderList()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        refreshers += {
            if (sw.isChecked != Prefs.definitions) sw.setChecked(Prefs.definitions, animate = true)
            val line = when (app.chronotif.Dictionary.state()) {
                app.chronotif.Dictionary.State.OFF -> null
                app.chronotif.Dictionary.State.DOWNLOADING -> getString(R.string.search_definitions_downloading, app.chronotif.Dictionary.progress)
                app.chronotif.Dictionary.State.FAILED -> getString(R.string.search_definitions_waiting)
                app.chronotif.Dictionary.State.READY -> getString(R.string.search_definitions_ready, installed)
            }
            status.text = line
            status.visibility = if (line == null) View.GONE else View.VISIBLE
        }
    }

    private fun filesToggle() {
        val desc = if (app.chronotif.Files.allFilesBuild(this)) R.string.search_find_files_desc else R.string.search_find_files_media_desc
        toggle(R.string.search_find_files, desc, { app.chronotif.Files.on(this) }) { on ->
            if (!on) Prefs.searchFiles = false else askFiles()
        }
    }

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

    /**
     * A permission Chronotif asks for elsewhere, with a button that opens it. [granted] null means
     * Android can't tell us, so the button just opens the page.
     */
    private fun permission(
        title: Int,
        desc: Int,
        granted: (() -> Boolean)?,
        broken: () -> Boolean = { false },
        onClick: () -> Unit,
    ): View {
        val button = button("", filled = true, onClick)
        val row = item(title, getString(desc), trailing = button)
        val refresh = {
            if (granted == null) {
                button.setText(R.string.open)
                styleButton(button, filled = false)
            } else {
                // Stays tappable when granted: ROMs can drop a grant (or the binding) behind
                // our back, and the settings screen is the only way to repair it.
                val ok = granted() && !broken()
                button.setText(when {
                    !granted() -> R.string.grant
                    broken() -> R.string.reconnect
                    else -> R.string.granted
                })
                styleButton(button, filled = !ok)
            }
        }
        refresh()
        refreshers += refresh
        return row
    }

    private fun styleButton(b: TextView, filled: Boolean) {
        b.setTextColor(if (filled) c.onPrimary else c.text)
        b.background = c.pressable(if (filled) c.primary else c.highest, dp(20).toFloat())
    }

    /**
     * A setup step: a check once [done], else a button that does it. A [broken] step (done but not
     * working) gets the button back, and [hint] explains what's wrong.
     */
    private fun step(
        title: Int,
        desc: Int,
        done: () -> Boolean,
        broken: () -> Boolean = { false },
        hint: () -> String? = { null },
        onClick: () -> Unit,
    ) {
        val mark = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER }
        val titleView = text(getString(title), 16f, weight = 500)
        val descView = text("", 13.5f, secondary = true)
        val hintView = text("", 13f, secondary = true)
        val action = button(getString(R.string.allow), filled = true, onClick)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(14), dp(18), dp(14))
            tag = title
            addView(mark, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(1) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(titleView)
                addView(descView, gap(3))
                addView(hintView, gap(6))
                addView(action, gap(12).apply { width = -2 })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
            // Done stays tappable: ROMs drop grants, and their settings page is where to fix it.
            setOnClickListener { onClick() }
        }
        target.addView(row, Ui.lp())
        refreshers += {
            val ok = done() && !broken()
            mark.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (ok) setColor(c.goodContainer) else setStroke(dp(2), if (broken()) c.error else c.outline)
            }
            mark.setImageResource(if (ok) R.drawable.ic_check else 0)
            mark.imageTintList = ColorStateList.valueOf(c.good)
            descView.text = if (ok) getString(R.string.step_allowed) else getString(desc)
            descView.setTextColor(if (ok) c.good else c.textSecondary)
            val h = if (ok) null else hint()
            hintView.text = h
            hintView.visibility = if (h == null) View.GONE else View.VISIBLE
            action.visibility = if (ok) View.GONE else View.VISIBLE
            action.setText(if (broken()) R.string.reconnect else R.string.allow)
        }
    }

    /** A pick of one, picked by tapping it. Notifies [onPick] and updates the section list. */
    private fun choose(views: List<View>, selected: Int, style: (View, Boolean) -> Unit, onPick: (Int) -> Unit) {
        views.forEachIndexed { i, v ->
            style(v, i == selected)
            v.setOnClickListener {
                views.forEachIndexed { j, w -> style(w, j == i) }
                onPick(i)
                changed()
                renderList()
            }
        }
    }

    /** How wide a row's content can be: the page less its margins and the row's own padding. */
    private val rowRoom get() = resources.displayMetrics.widthPixels - (if (wide) listWidth else 0) - dp(32 + 36)

    /** Two to four options in one track: on the name's own line where they fit, else under it. */
    private fun segmented(title: Int, labels: List<String>, selected: Int, note: String? = null, onPick: (Int) -> Unit): View {
        val views = labels.map { l ->
            text(l, 14f, weight = 500).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                minHeight = dp(36)
                setPadding(dp(13), dp(4), dp(13), dp(4))
            }
        }
        choose(views, selected, { v, on ->
            v.background = c.pressable(if (on) c.picked else 0, dp(18).toFloat())
            (v as TextView).setTextColor(if (on) c.text else c.textSecondary)
            v.isSelected = on
        }, onPick)
        val name = text(getString(title), 16f, weight = 500).paint.measureText(getString(title))
        val each = views.maxOf { it.paint.measureText(it.text.toString()) } + dp(27)
        val sum = views.sumOf { (it.paint.measureText(it.text.toString()) + dp(27)).toDouble() }.toFloat()
        val even = name + dp(16) + each * views.size <= rowRoom
        val inline = even || name + dp(16) + sum <= rowRoom
        // Sharing the whole width, large text needs the room more than the sides do.
        if (!inline) views.forEach { it.setPadding(dp(4), dp(4), dp(4), dp(4)) }
        val track = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(2), dp(2), dp(2), dp(2))
            background = Ui.rounded(c.high, dp(20).toFloat())
            views.forEach { addView(it, if (inline) LinearLayout.LayoutParams(if (even) each.roundToInt() else -2, -1) else LinearLayout.LayoutParams(0, -1, 1f)) }
        }
        return if (inline) item(title, null, trailing = track).also { row ->
            if (note != null) row.addView(text(note, 13.5f, secondary = true), gap(2))
            row.setPadding(dp(18), dp(8), dp(14), dp(if (note != null) 12 else 8))
        } else item(title, note, content = track)
    }

    /** Options as tiles in [columns], each with an optional picture above its name, one picked. */
    private fun tiles(
        title: Int,
        options: List<Pair<String, (() -> View)?>>,
        columns: Int,
        selected: Int,
        note: String? = null,
        onPick: (Int) -> Unit,
    ): View {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val views = options.map { (name, picture) ->
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(if (picture != null) 6 else 10), dp(2), dp(if (picture != null) 8 else 10))
                minimumHeight = dp(44)
                picture?.let { addView(it(), LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(4) }) }
                addView(text(name, if (columns >= 5) 12f else 13f, weight = 500).apply {
                    gravity = Gravity.CENTER
                    maxLines = 3
                })
            }
        }
        choose(views, selected, { v, on ->
            v.background = c.pressable(if (on) c.picked else if (options.any { it.second != null }) 0 else c.high, dp(16).toFloat())
            ((v as LinearLayout).getChildAt(v.childCount - 1) as TextView).setTextColor(if (on) c.text else c.textSecondary)
            v.isSelected = on
        }, onPick)
        val across = tileColumns(views.map { it.getChildAt(it.childCount - 1) as TextView }, columns)
        views.chunked(across).forEachIndexed { r, chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0 until across) {
                val v = chunk.getOrNull(col) ?: View(this)
                row.addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { if (col > 0) marginStart = dp(6) })
            }
            grid.addView(row, gap(if (r == 0) 0 else 6))
        }
        return item(title, note, content = grid)
    }

    /**
     * As many of [columns] as leave each name room for its longest word: with large text a narrow
     * tile would break "Tomorrow" or a Custom length in the middle.
     */
    private fun tileColumns(names: List<TextView>, columns: Int): Int {
        val room = rowRoom
        // Not split at the unbroken spaces inside a Custom length.
        val widest = names.maxOf { t -> t.text.split(' ', '\n').maxOf { t.paint.measureText(it) } }
        return (columns downTo 2).firstOrNull { (room - dp(6) * (it - 1)) / it - dp(4) >= widest } ?: 1
    }

    /** Colour dots, wrapping to fit; a null colour is "none", drawn struck through. */
    /**
     * A row of colour swatches, one picked. With [onCustom], a last swatch opens the colour picker
     * instead of picking at once; [custom] is the colour made with it while that's the one in use.
     */
    private fun swatches(
        title: Int, colours: List<Int?>, names: List<Int>, selected: Int,
        custom: Int? = null, onCustom: (() -> Unit)? = null, onPick: (Int) -> Unit,
    ): View {
        val gapPx = dp(6)
        val sideWidth = if (wide) listWidth else 0
        val room = resources.displayMetrics.widthPixels - sideWidth - dp(32 + 36)
        // One line where it fits at 32dp or more, as the Accent row does; wrapped below that.
        val count = colours.size + (if (onCustom != null) 1 else 0)
        val size = minOf(dp(40), maxOf(dp(32), (room - gapPx * (count - 1)) / count))
        val perRow = ((room + gapPx) / (size + gapPx)).coerceAtLeast(3)
        val views = colours.mapIndexed { i, col -> Swatch(this, col, c.high, c.primary).apply { contentDescription = getString(names[i]) } }
        choose(views, selected.takeIf { custom == null } ?: -1, { v, on -> (v as Swatch).picked = on; v.isSelected = on }, onPick)
        val picker = onCustom?.let { open ->
            RainbowSwatch(this, c.primary).apply {
                contentDescription = getString(R.string.accent_custom)
                this.custom = custom
                isSelected = custom != null
                setOnClickListener { open() }
            }
        }
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        (views + listOfNotNull(picker)).chunked(perRow).forEachIndexed { r, chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { row.addView(it, LinearLayout.LayoutParams(size, size).apply { marginEnd = gapPx }) }
            grid.addView(row, gap(if (r == 0) 0 else 4))
        }
        val inline = count <= 5
        if (inline) grid.layoutParams = Ui.lp(-2)
        return item(title, null, trailing = grid.takeIf { inline }, content = grid.takeIf { !inline }).also {
            it.setPadding(dp(18), dp(if (inline) 8 else 12), dp(12), dp(8))
        }
    }

    /** A slider on one line: its name, the bar, then the value when [label] gives one as "Name: value". */
    private fun slider(
        title: Int, max: Int, progress: Int, label: ((Int) -> String)? = null, onDone: (() -> Unit)? = null,
        note: String? = null, onChange: (Int) -> Unit,
    ): View {
        val bar = SeekBar(this).apply {
            this.max = max
            this.progress = progress
            val r = dp(5).toFloat()
            progressDrawable = LayerDrawable(arrayOf(
                Ui.rounded(if (c.dark) c.highest else c.primaryContainer, r),
                ClipDrawable(Ui.rounded(c.primary, r), Gravity.START, ClipDrawable.HORIZONTAL),
            )).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
            }
            // A narrow bar with a gap either side, cut out of the track.
            thumb = InsetDrawable(GradientDrawable().apply {
                setColor(c.primary)
                cornerRadius = dp(2).toFloat()
                setSize(dp(4), dp(26))
            }, dp(6), 0, dp(6), 0)
            splitTrack = true
            minHeight = dp(10)
            maxHeight = dp(10)
            setPadding(dp(8), 0, dp(8), 0)
            background = null
        }
        // The label reads "Name: value"; the value goes to the end of the line.
        fun value(p: Int) = label?.invoke(p)?.substringAfter(": ", "").orEmpty()
        val name = label?.invoke(progress)?.substringBefore(":") ?: getString(title)
        val valueView = text(value(progress), 14f, secondary = true).apply { gravity = Gravity.END; maxLines = 1 }
        // Large text needs the whole width for the name and the value, so the bar goes under them.
        val stacked = resources.configuration.fontScale > 1.5f
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(if (note != null) 12 else 8))
            minimumHeight = dp(56)
            gravity = Gravity.CENTER_VERTICAL
            tag = title
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(text(name, 16f, weight = 500), if (stacked) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(dp(118), -2))
                if (!stacked) addView(bar, LinearLayout.LayoutParams(0, dp(40), 1f))
                if (label != null) addView(valueView.apply { minWidth = dp(58) }, Ui.lp(-2))
            }, Ui.lp())
            if (stacked) addView(bar, Ui.lp(h = dp(40)))
            if (note != null) addView(text(note, 13.5f, secondary = true), gap(2))
        }
        target.addView(row, Ui.lp())
        var touching = false
        // TalkBack and a keyboard move the bar with no touch to end, so a pause in the steps ends it.
        val settle = Runnable {
            if (!bar.isAttachedToWindow) return@Runnable
            val spoken = bar.isAccessibilityFocused
            val focused = bar.isFocused
            onDone?.invoke()
            if (spoken || focused) refocus(title, spoken)
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                valueView.text = value(p)
                onChange(p)
                changed()
                if (touching || onDone == null) return
                s.removeCallbacks(settle)
                s.postDelayed(settle, SLIDER_SETTLE_MS)
            }
            override fun onStartTrackingTouch(s: SeekBar) {
                touching = true
                s.removeCallbacks(settle)
            }
            override fun onStopTrackingTouch(s: SeekBar) {
                touching = false
                onDone?.invoke()
            }
        })
        return row
    }

    /** Puts focus back on [title]'s slider once the page was built again, so the next step goes to it. */
    private fun refocus(title: Int, spoken: Boolean) {
        page.post {
            fun bar(v: View): SeekBar? = v as? SeekBar ?: (v as? ViewGroup)?.let { g ->
                (0 until g.childCount).firstNotNullOfOrNull { bar(g.getChildAt(it)) }
            }
            val bar = body.findViewWithTag<View>(title)?.let(::bar) ?: return@post
            bar.requestFocus()
            if (spoken) bar.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        }
    }

    /** One colour dot; picked, it's ringed in the accent colour. */
    private class Swatch(context: Context, private val colour: Int?, private val empty: Int, private val accent: Int) : View(context) {
        var picked = false
            set(v) {
                field = v
                invalidate()
            }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            background = Ui.pressable(0, context.dp(20).toFloat(), 0x22808080)
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            val r = c - context.dp(6)
            paint.style = Paint.Style.FILL
            paint.color = colour?.let { it or 0xFF000000.toInt() } ?: empty
            canvas.drawCircle(c, c, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = context.dp(1).toFloat()
            paint.color = 0x55808080
            canvas.drawCircle(c, c, r, paint)
            if (colour == null) {
                // None: struck through.
                paint.strokeWidth = context.dp(2).toFloat()
                paint.color = 0xFF808088.toInt()
                val d = r * 0.7f
                canvas.drawLine(c - d, c + d, c + d, c - d, paint)
            }
            if (picked) {
                paint.strokeWidth = context.dp(2).toFloat()
                paint.color = accent
                canvas.drawCircle(c, c, c - context.dp(2), paint)
            }
        }
    }

    /** The colour picker's dot: a colour wheel, or the colour made with it, ringed, once picked. */
    private class RainbowSwatch(context: Context, private val accent: Int) : View(context) {
        var custom: Int? = null
            set(v) {
                field = v
                invalidate()
            }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val wheel = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            background = Ui.pressable(0, context.dp(20).toFloat(), 0x22808080)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            val colours = IntArray(13) { Appearance.hsl(it * 30f, 0.85f, 0.55f) or 0xFF000000.toInt() }
            wheel.shader = android.graphics.SweepGradient(w / 2f, h / 2f, colours, null)
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            val r = c - context.dp(6)
            canvas.drawCircle(c, c, r, wheel)
            val chosen = custom
            if (chosen != null) {
                paint.style = Paint.Style.FILL
                paint.color = chosen or 0xFF000000.toInt()
                canvas.drawCircle(c, c, r * 0.62f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = context.dp(2).toFloat()
                paint.color = accent
                canvas.drawCircle(c, c, c - context.dp(2), paint)
            }
        }
    }
}
