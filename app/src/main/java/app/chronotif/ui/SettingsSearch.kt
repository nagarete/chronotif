// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.os.Build
import android.view.View
import android.widget.LinearLayout
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.SearchSetup

/**
 * Search: how it opens and searches the web, then what it finds on a page of its own. While
 * any of that is still to set up, a card above says how much and leads there (ADR 0043).
 */
internal fun SetupActivity.search() {
    val counted = SearchSetup.counted
    val card = progressCard({ counted.size - SearchSetup.left(this) }, counted.size, ::searchNext) {
        go(SetupActivity.Page.SEARCH_FINDS)
    }
    refreshers += { card.visibility = if (SearchSetup.left(this) > 0) View.VISIBLE else View.GONE }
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
        link(R.string.search_finds, SetupActivity.Page.SEARCH_FINDS) { getString(R.string.search_finds_summary) }
    }
    // Search's look is the Panel's, set under Appearance (ADR 0041); this says where.
    group {
        item(R.string.search_look, getString(R.string.search_look_desc), content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button(getString(R.string.search_look_open), filled = false) { go(SetupActivity.Page.APPEARANCE) })
        })
    }
}

/** The first step still left, for the card, or that each is on or put off. */
private fun SetupActivity.searchNext() =
    SearchSetup.next(this)?.let { getString(R.string.search_setup_next, getString(SearchSetup.title(it))) }
        ?: getString(R.string.search_setup_done)

/**
 * What Search finds, a switch each, then its widget and tile ([SearchSetup]). The card above
 * counts what's still off; Not now puts the rest off, so it stops counting them, and the
 * switches still turn any of it on later.
 */
internal fun SetupActivity.searchFinds() {
    val counted = SearchSetup.counted
    val notNow = button(getString(R.string.not_now), filled = false) {
        counted.filter { !SearchSetup.handled(this, it) }.forEach(SearchSetup::skip)
        refreshAll()
    }
    progressCard({ counted.size - SearchSetup.left(this) }, counted.size, ::searchNext, extra = notNow)
    refreshers += { notNow.visibility = if (SearchSetup.left(this) > 0) View.VISIBLE else View.GONE }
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
    group {
        placeRow(SearchSetup.Step.WIDGET, R.string.search_setup_widget_desc, ::addSearchWidget,
            hint = { getString(R.string.search_setup_widget_manual).takeUnless { SearchSetup.canPinWidget(this) } })
        placeRow(SearchSetup.Step.TILE, R.string.search_setup_tile_desc, { SearchSetup.addTile(this) { refreshAll() } },
            hint = { getString(R.string.search_setup_tile_manual).takeIf { Build.VERSION.SDK_INT < 33 } })
    }
}

private fun SetupActivity.addSearchWidget() = SearchSetup.pinWidget(this)

/**
 * The Search widget's or tile's row: Add until it's placed, then Added. When the phone can't
 * place it for us, [hint] says how to do it by hand. The tile is optional and never counts.
 */
private fun SetupActivity.placeRow(step: SearchSetup.Step, desc: Int, add: () -> Unit, hint: () -> String?) {
    val action = button(getString(R.string.add), filled = false, add)
    val status = text("", 13f, secondary = true)
    val about = if (step.counted) getString(desc) else getString(R.string.search_setup_optional, getString(desc))
    val row = item(SearchSetup.title(step), about, trailing = action, content = status)
    refreshers += {
        val done = SearchSetup.done(this, step)
        val h = if (done) null else hint()
        status.text = if (done) getString(R.string.search_setup_added) else h
        status.setTextColor(if (done) c.good else c.textSecondary)
        status.visibility = if (status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        // A button that can't work is left out; the hint says what to do instead.
        action.visibility = if (done || h != null) View.GONE else View.VISIBLE
    }
    row.tag = SearchSetup.title(step)
}

/** The rows of what Search can do, for reading: a page of Help. */
internal fun SetupActivity.searchCanDo() {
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
 * Turns on what needs [permission]: at once if it's granted, otherwise after Android asks and
 * the user allows it. [set] gets the answer.
 */
private fun SetupActivity.permissionRequest(permission: String, set: (Boolean) -> Unit): () -> Unit {
    val code = SetupActivity.REQUEST_SEARCH_PERMISSION + pendingPermission.size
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
private fun SetupActivity.permissionToggle(title: Int, desc: Int, permission: String, value: () -> Boolean, set: (Boolean) -> Unit) {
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
private fun SetupActivity.filesToggle() {
    val media = app.chronotif.Files.mediaPermissions(this)
    val code = SetupActivity.REQUEST_SEARCH_PERMISSION + pendingPermission.size
    pendingPermission[code] = { granted -> Prefs.searchFiles = granted || app.chronotif.Files.allowed(this) }
    val desc = if (app.chronotif.Files.allFilesBuild(this)) R.string.search_find_files_desc else R.string.search_find_files_media_desc
    toggle(R.string.search_find_files, desc, { app.chronotif.Files.on(this) }) { on ->
        when {
            !on -> Prefs.searchFiles = false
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
}

/**
 * Definitions (ADR 0026). Turning it on starts the download at once; the line under the switch
 * follows it. Turning it off deletes the dictionary, so it asks first: Cancel leaves it on.
 */
private fun SetupActivity.definitionsToggle() {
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
            return@setOnClickListener
        }
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.search_definitions_delete_title)
            .setMessage(getString(R.string.search_definitions_delete_body, installed, download))
            .setPositiveButton(R.string.search_definitions_delete) { _, _ ->
                app.chronotif.Dictionary.turnOff(this)
                changed()
                refreshAll()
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
