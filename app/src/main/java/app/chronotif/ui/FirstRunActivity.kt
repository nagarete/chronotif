// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import app.chronotif.FirstRun
import app.chronotif.FirstRun.Page
import app.chronotif.ListenerService
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.UsageData
import app.chronotif.Updater
import app.chronotif.core.Usage

/**
 * First run (ADR 0083): one page at a time, from a welcome whose See it opens the Panel with
 * sample cards, through each permission, to a done page that tells of Auto-update and Usage data.
 * Every page has Not now, and Skip setup leaves for Settings, whose General page keeps the checklist.
 */
class FirstRunActivity : Activity() {

    companion object {
        /** Opened from Settings → General to see it again: leaving goes back to Settings underneath. */
        private const val EXTRA_REPLAY = "replay"
        private const val PAGE = "page"
        private const val ASKED = "asked"
        private const val SEEN = "seen"

        fun intent(context: Context, replay: Boolean = false): Intent =
            Intent(context, FirstRunActivity::class.java).putExtra(EXTRA_REPLAY, replay)
    }

    private lateinit var c: M3
    private lateinit var content: LinearLayout
    private lateinit var skip: TextView
    private lateinit var scroll: ScrollView
    private val pages by lazy { FirstRun.pages() }
    /** Read once: it asks the package manager, and how the app was installed can't change while this runs. */
    private val restricted by lazy { FirstRun.restricted(this) }
    private var page = Page.WELCOME
    private val replay by lazy { intent.getBooleanExtra(EXTRA_REPLAY, false) }

    /** The permission page whose Allow was tapped: back from Android's settings with it granted, move on. */
    private var asked: Page? = null

    /** See it was opened, so Welcome's main button becomes Set it up. */
    private var seen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(window)
        c = M3(this)
        window.decorView.setBackgroundColor(c.surface)
        val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (c.dark) 0 else light, light)
        Prefs.firstRunStarted = true
        savedInstanceState?.let { s ->
            page = s.getString(PAGE)?.let { runCatching { Page.valueOf(it) }.getOrNull() } ?: page
            asked = s.getString(ASKED)?.let { runCatching { Page.valueOf(it) }.getOrNull() }
            seen = s.getBoolean(SEEN)
        }

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        skip = TextView(this).apply {
            setText(R.string.first_run_skip)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            setTextColor(c.primary)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(16), 0, dp(16), 0)
            background = Ui.pressable(0, dp(24).toFloat(), c.ripple)
            setOnClickListener {
                FirstRun.reached(Usage.SetupStep.SKIPPED)
                leave()
            }
        }
        val root = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(skip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(8), 0) })
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
        show(page)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(PAGE, page.name)
        outState.putString(ASKED, asked?.name)
        outState.putBoolean(SEEN, seen)
    }

    override fun onResume() {
        super.onResume()
        // The listener draws the handle only when it connects, so Display over other apps allowed after Notification access needs this.
        ListenerService.instance?.refreshHandle()
        // Back from Android's settings, a permission may have changed (ADR 0082).
        UsageData.setupChecked()
        if (asked == Page.LISTENER) UsageData.listenerPageClosed()
        // Back from Android's settings with the permission asked for, or from See it's Set it up: move on.
        val setUp = Prefs.firstRunSetUpAsked
        Prefs.firstRunSetUpAsked = false
        if (setUp && page == Page.WELCOME) {
            next()
        } else if (asked == page && granted(page)) {
            asked = null
            next()
        } else {
            show(page)
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // Before Android 13, Back arrives as a key.
        if (Build.VERSION.SDK_INT < 33 && event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) back()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun back() {
        val i = pages.indexOf(page)
        if (i > 0) show(pages[i - 1]) else finish()
    }

    private fun next() {
        pages.getOrNull(pages.indexOf(page) + 1)?.let(::show)
    }

    private fun granted(p: Page) = when (p) {
        Page.LISTENER -> ListenerService.isEnabled(this)
        Page.OVERLAY -> Settings.canDrawOverlays(this)
        else -> false
    }

    /** Ends First run and goes to Settings, or back to it when First run was replayed from there. */
    private fun leave() {
        Prefs.firstRunDone = true
        if (!replay) startActivity(Intent(this, SetupActivity::class.java))
        finish()
    }

    private fun show(p: Page) {
        val changed = p != page || content.childCount == 0
        page = p
        content.removeAllViews()
        skip.visibility = if (p == Page.DONE) View.GONE else View.VISIBLE
        when (p) {
            Page.WELCOME -> welcome()
            Page.LISTENER -> listener()
            Page.OVERLAY -> overlay()
            Page.XIAOMI -> xiaomi()
            Page.DONE -> done()
        }
        if (changed) {
            scroll.scrollTo(0, 0)
            when (p) {
                Page.WELCOME -> FirstRun.reached(Usage.SetupStep.WELCOME)
                Page.LISTENER -> if (restricted && !granted(p)) FirstRun.reached(Usage.SetupStep.RESTRICTED_GUIDE_SHOWN)
                Page.XIAOMI -> FirstRun.reached(Usage.SetupStep.XIAOMI)
                Page.DONE -> FirstRun.reached(Usage.SetupStep.DONE)
                else -> {}
            }
        }
    }

    // --- Pages

    private fun welcome() {
        heading(getString(R.string.app_name), getString(R.string.first_run_welcome_body))
        val seeIt = {
            seen = true
            FirstRun.reached(Usage.SetupStep.SEE_IT)
            startActivity(Intent(this, PanelActivity::class.java).putExtra(PanelActivity.EXTRA_SEE_IT, true))
        }
        val setUp = { next() }
        if (seen) buttons(getString(R.string.first_run_see_it) to seeIt, getString(R.string.first_run_set_up) to setUp)
        else buttons(getString(R.string.first_run_set_up) to setUp, getString(R.string.first_run_see_it) to seeIt)
    }

    private fun listener() {
        heading(getString(R.string.first_run_listener_title), getString(R.string.first_run_listener_body))
        if (granted(Page.LISTENER)) {
            allowed()
            buttons(null, getString(R.string.first_run_next) to ::next)
            return
        }
        if (restricted) {
            body(getString(R.string.first_run_restricted_intro), top = 24)
            numbered(1, getString(R.string.first_run_restricted_1))
            numbered(2, getString(if (FirstRun.isXiaomi()) R.string.first_run_restricted_2_xiaomi else R.string.first_run_restricted_2))
            content.addView(button(getString(R.string.first_run_open_app_info), filled = false) {
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8); marginStart = dp(36) })
            numbered(3, getString(R.string.first_run_restricted_3))
        }
        buttons(getString(R.string.first_run_not_now) to ::next, getString(R.string.first_run_allow) to {
            asked = Page.LISTENER
            openListenerSettings()
        })
    }

    private fun overlay() {
        heading(getString(R.string.first_run_overlay_title), getString(R.string.first_run_overlay_body))
        if (granted(Page.OVERLAY)) {
            allowed()
            buttons(null, getString(R.string.first_run_next) to ::next)
            return
        }
        // Android 11+ opens the whole list of apps, whatever package the intent names.
        if (Build.VERSION.SDK_INT >= 30) body(getString(R.string.first_run_overlay_find), top = 16)
        buttons(getString(R.string.first_run_not_now) to ::next, getString(R.string.first_run_allow) to {
            asked = Page.OVERLAY
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
    }

    private fun xiaomi() {
        heading(getString(R.string.first_run_xiaomi_title), getString(R.string.first_run_xiaomi_body))
        row(getString(R.string.perm_autostart), getString(R.string.perm_autostart_desc)) {
            open(Intent().setComponent(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ))
        }
        row(getString(R.string.perm_xiaomi), getString(R.string.perm_xiaomi_desc)) {
            open(Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", packageName))
        }
        buttons(null, getString(R.string.first_run_next) to ::next)
    }

    private fun done() {
        // Reaching here is finishing: the next open goes to Settings, and both notices were told (ADR 0016, 0025).
        Prefs.firstRunDone = true
        Prefs.usageNoticed = true
        Prefs.autoUpdateNoticed = true
        val ready = ListenerService.isEnabled(this) && Settings.canDrawOverlays(this)
        heading(
            getString(if (ready) R.string.setup_all_set else R.string.first_run_almost),
            getString(if (ready) R.string.first_run_done_body else R.string.first_run_done_missing),
        )
        notice(getString(R.string.auto_update_notice_title), getString(R.string.first_run_auto_update_body), Prefs.autoUpdate) {
            Prefs.autoUpdate = it
            Updater.sync(this)
            show(Page.DONE)
        }
        if (Prefs.autoUpdate && !packageManager.canRequestPackageInstalls()) {
            content.addView(button(getString(R.string.auto_update_notice_allow), filled = false) {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 0)
                open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        }
        notice(getString(R.string.usage_notice_title), getString(R.string.usage_notice_body), Prefs.usageData) {
            UsageData.set(it)
            show(Page.DONE)
        }
        content.addView(button(getString(R.string.usage_data_whats_sent), filled = false) {
            open(Intent(Intent.ACTION_VIEW, Uri.parse(UsageData.DOC)))
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        buttons(null, getString(R.string.first_run_open_panel) to {
            if (!replay) startActivity(Intent(this, SetupActivity::class.java))
            Panel.open(this)
            finish()
        })
    }

    // --- Pieces

    private fun heading(title: String, body: String) {
        content.addView(Ui.text(this, 30f, c.text, bold = true).apply { text = title }, Ui.lp().apply { topMargin = dp(56) })
        body(body, top = 12)
    }

    private fun body(text: String, top: Int) {
        content.addView(Ui.text(this, 16f, c.textSecondary).apply { this.text = text }, Ui.lp().apply { topMargin = dp(top) })
    }

    private fun allowed() {
        content.addView(Ui.text(this, 16f, c.good, bold = true).apply { setText(R.string.first_run_allowed) },
            Ui.lp().apply { topMargin = dp(24) })
    }

    private fun numbered(n: Int, text: String) {
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Ui.text(context, 15f, c.onPrimaryContainer, bold = true).apply {
                this.text = n.toString()
                gravity = Gravity.CENTER
                background = Ui.rounded(c.primaryContainer, dp(14).toFloat())
            }, LinearLayout.LayoutParams(dp(28), dp(28)))
            addView(Ui.text(context, 15f, c.text).apply { this.text = text },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8); topMargin = dp(3) })
        }, Ui.lp().apply { topMargin = dp(12) })
    }

    /** A tappable row: a title over one line on why. */
    private fun row(title: String, desc: String, onClick: () -> Unit) {
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = Ui.pressable(c.item, dp(20).toFloat(), c.ripple)
            addView(Ui.text(context, 16f, c.text).apply { text = title })
            addView(Ui.text(context, 13.5f, c.textSecondary).apply { text = desc }, Ui.lp().apply { topMargin = dp(3) })
            setOnClickListener { onClick() }
        }, Ui.lp().apply { topMargin = dp(16) })
    }

    /** A notice with its switch: on unless turned off, told here (ADR 0016, 0025). */
    private fun notice(title: String, desc: String, on: Boolean, set: (Boolean) -> Unit) {
        val switch = M3Switch(this, c).apply { setChecked(on, animate = false) }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = Ui.pressable(c.item, dp(20).toFloat(), c.ripple)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(context, 16f, c.text).apply { text = title })
                addView(Ui.text(context, 13.5f, c.textSecondary).apply { text = desc }, Ui.lp().apply { topMargin = dp(3) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(switch, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(16) })
            accessibilityDelegate = M3Switch.RowAccessibility(switch)
            setOnClickListener { set(!switch.isChecked) }
        }, Ui.lp().apply { topMargin = dp(16) })
    }

    /** The page's buttons at the bottom: [second] on the left, the main one filled on the right. */
    private fun buttons(second: Pair<String, () -> Unit>?, main: Pair<String, () -> Unit>) {
        content.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            second?.let { (label, go) -> addView(button(label, filled = false, go), LinearLayout.LayoutParams(-2, -2)) }
            addView(button(main.first, filled = true, main.second), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        }, Ui.lp().apply { topMargin = dp(32) })
    }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(24), 0, dp(24), 0)
        setTextColor(if (filled) c.onPrimary else c.primary)
        background = Ui.pressable(if (filled) c.primary else 0, dp(24).toFloat(), if (filled) 0x33FFFFFF else c.ripple)
        setOnClickListener { onClick() }
    }

    private fun openListenerSettings() {
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(this, ListenerService::class.java).flattenToString(),
        )
        if (!tryOpen(detail)) open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    /** Opens a settings screen, falling back to this app's info page. */
    private fun open(intent: Intent) {
        if (!tryOpen(intent)) tryOpen(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun tryOpen(intent: Intent) = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
