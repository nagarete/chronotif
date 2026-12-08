// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Intent
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.chronotif.HyperOsSidebar
import app.chronotif.Prefs
import app.chronotif.R

/** Panel: its header's clock and date and App levels, each a page of its own, then how cards behave. */
internal fun SetupActivity.panel() {
    sidebarNotice()
    group {
        link(R.string.header_page, SetupActivity.Page.HEADER, ::headerSummary)
        // Priority, Normal, Quiet or Excluded, by app or channel, on a screen of its own (ADR 0031).
        item(R.string.app_levels, getString(R.string.app_levels_desc), trailing = chevron()) {
            startActivity(Intent(this, AppLevelsActivity::class.java))
        }
    }
    group {
        toggle(R.string.swipe_to_clear, R.string.swipe_to_clear_desc, { Prefs.swipeToClear }) {
            Prefs.swipeToClear = it
        }
        segmented(R.string.animation_speed,
            listOf(getString(R.string.animation_quick), getString(R.string.animation_normal), getString(R.string.animation_relaxed)),
            Prefs.animationSpeed, note = getString(R.string.animation_speed_desc)) {
            Prefs.animationSpeed = it
        }
    }
}

/** What the header shows, for its row: the clock and where the date sits, or the date alone. */
private fun SetupActivity.headerSummary() = getString(when {
    !Prefs.headerClock -> R.string.header_summary_date
    Prefs.headerDateBeside -> R.string.header_summary_beside
    else -> R.string.header_summary_under
})

/**
 * On HyperOS 4 with its Sidebar on, says why Back can't close the panel over the home screen,
 * with the Sidebar's switch a tap away. Gone once the Sidebar is off.
 */
private fun SetupActivity.sidebarNotice() {
    val blocks = HyperOsSidebar.blocksBack(this)
    // Back from turning the Sidebar off in Side toolbox, the page drops the notice.
    refreshers += { if (current == SetupActivity.Page.PANEL && blocks != HyperOsSidebar.blocksBack(this)) body.post { reshow() } }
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

/** The panel header's clock and date (ADR 0005), over a preview that follows each change. The panel shows them the next time it opens. */
internal fun SetupActivity.header() {
    val preview = HeaderPreview(this)
    body.addView(preview, gap(8))
    footnote(getString(R.string.header_desc))
    // Hidden with the clock, or unless the date sits beside it.
    val clockOptions = ArrayList<View>()
    val besideOptions = ArrayList<View>()
    fun refresh() {
        clockOptions.forEach { it.visibility = if (Prefs.headerClock) View.VISIBLE else View.GONE }
        besideOptions.forEach {
            it.visibility = if (Prefs.headerClock && Prefs.headerDateBeside) View.VISIBLE else View.GONE
        }
        preview.refresh()
    }
    group {
        toggle(R.string.header_clock, null, { Prefs.headerClock }) {
            Prefs.headerClock = it
            refresh()
        }
        clockOptions += slider(R.string.header_clock_size, Prefs.CLOCK_SIZE_MAX - Prefs.CLOCK_SIZE_MIN,
            Prefs.headerClockSize - Prefs.CLOCK_SIZE_MIN, label = { clockSizeLabel(Prefs.CLOCK_SIZE_MIN + it) }) {
            Prefs.headerClockSize = Prefs.CLOCK_SIZE_MIN + it
            preview.refresh()
        }
        clockOptions += segmented(R.string.header_date_position,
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
    }
    group {
        toggle(R.string.header_weekday, null, { Prefs.headerWeekday }) {
            Prefs.headerWeekday = it
            preview.refresh()
        }
        toggle(R.string.header_year, null, { Prefs.headerYear }) {
            Prefs.headerYear = it
            preview.refresh()
        }
        toggle(R.string.header_short_names, null, { Prefs.headerShortNames }) {
            Prefs.headerShortNames = it
            preview.refresh()
        }
        toggle(R.string.header_settings, null, { Prefs.headerSettings }) {
            Prefs.headerSettings = it
            preview.refresh()
        }
    }
    refresh()
}
