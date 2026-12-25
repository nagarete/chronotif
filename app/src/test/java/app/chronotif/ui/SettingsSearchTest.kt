// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import app.chronotif.GoodTest
import android.app.Application
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import app.chronotif.Prefs
import app.chronotif.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SettingsSearchTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        // Settings as an install past First run sees them (ADR 0083).
        Prefs.firstRunDone = true
    }

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private val View.hint: CharSequence? get() = (this as? TextView)?.hint

    private fun texts(v: View) = all(v).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }

    private class Opened(val activity: SetupActivity, val root: View, val field: EditText)

    private fun open(): Opened {
        val activity = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        val root = activity.window.decorView
        val hint = activity.getString(R.string.settings_search_hint)
        all(root).first { it.contentDescription == hint && it.isClickable }.performClick()
        val field = all(root).filterIsInstance<EditText>().single()
        return Opened(activity, root, field)
    }

    @Test fun `results follow each letter typed`() {
        val o = open()
        o.field.setText("colo")
        val shown = texts(o.root)
        assertTrue(shown.contains(o.activity.getString(R.string.handle_colour)))
        assertTrue(shown.contains(o.activity.getString(R.string.handle_new_colour)))
        o.field.setText("colour when")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.handle_new_colour)))
        assertTrue(!texts(o.root).contains(o.activity.getString(R.string.handle_colour)))
    }

    @Test fun `a result shows where it lives and its value`() {
        val o = open()
        o.field.setText("hide in landscape")
        val shown = texts(o.root)
        assertTrue(shown.contains("Edge handle › Placement"))
        val value = if (Prefs.handleHideLandscape) R.string.value_on else R.string.value_off
        assertTrue(shown.contains(o.activity.getString(value)))
    }

    @Test fun `words people type find settings their names don't say`() {
        val o = open()
        o.field.setText("color")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.handle_colour)))
        o.field.setText("dismiss")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.swipe_to_clear)))
    }

    @Test fun `time format and how the date's names are written are found`() {
        Prefs.timeFormat = app.chronotif.core.TimeFormat.H24
        val o = open()
        o.field.setText("24 hour")
        val shown = texts(o.root)
        assertTrue(shown.contains(o.activity.getString(R.string.time_format)))
        assertTrue(shown.contains(o.activity.getString(R.string.time_format_24)))
        o.field.setText("short month")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.header_month)))
        // A keyword only, in neither the title nor the note.
        o.field.setText("military")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.time_format)))
        o.field.setText("short weekday")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.header_weekday)))
    }

    @Test fun `card size is found by words its name doesn't say`() {
        Prefs.cardSize = 120
        val o = open()
        o.field.setText("bigger notifications")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.card_size, 120)))
    }

    @Test fun `opened again, search knows what changed since`() {
        val o = open()
        o.field.setText("clock size")
        o.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK))
        Prefs.headerClockSize = 77
        val hint = o.activity.getString(R.string.settings_search_hint)
        all(o.root).first { it.contentDescription == hint && it.isClickable && it.isShown }.performClick()
        // At once, as words said by voice arrive.
        o.field.setText("clock size")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.header_clock_size, 77)))
    }

    @Test fun `picking a result opens its page and closes search`() {
        val o = open()
        o.field.setText("clock size")
        val row = all(o.root).first { it.getTag(R.id.search_entry) != null && texts(it).isNotEmpty() }
        row.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val shown = texts(o.root)
        assertTrue(shown.contains(o.activity.getString(R.string.setup_panel)))
        // The name, and the value at the end of its line.
        assertTrue(shown.contains("Clock size"))
        assertTrue(shown.contains(Prefs.headerClockSize.toString()))
        assertTrue(!o.field.isShown)
        assertEquals("PANEL", Prefs.settingsSection)
    }

    @Test fun `clock position opens the lock screen page with its preview`() {
        Prefs.lockClockPosition = 40
        val o = open()
        o.field.setText("clock middle")
        all(o.root).first { it.getTag(R.id.search_entry) != null && texts(it).isNotEmpty() }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("LOCK", Prefs.settingsSection)
        assertTrue(texts(o.root).contains("Clock position"))
        assertTrue(texts(o.root).contains("40%"))
        assertTrue(all(o.root).any { it is LockClockPreview && it.isShown && it.height > 0 })
    }

    @Test fun `the lock clock preview offers to pick a wallpaper, then to remove it`() {
        val o = open()
        o.field.setText("wallpaper behind")
        all(o.root).first { it.getTag(R.id.search_entry) != null && texts(it).isNotEmpty() }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("LOCK", Prefs.settingsSection)
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.lock_preview_wallpaper_pick)))

        // A picked picture is kept as a file; the page shows it and offers Remove instead.
        java.io.File(o.activity.noBackupFilesDir, "lock-preview-wallpaper.jpg").writeBytes(byteArrayOf(0))
        val again = open()
        again.field.setText("wallpaper behind")
        all(again.root).first { it.getTag(R.id.search_entry) != null && texts(it).isNotEmpty() }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(texts(again.root).contains(again.activity.getString(R.string.lock_preview_wallpaper_remove)))
    }

    /** What a page row is set to, read from its views: a switch's On or Off, or the picked option's name. */
    private fun shownValue(activity: SetupActivity, row: View): String? {
        val views = all(row)
        views.filterIsInstance<M3Switch>().firstOrNull()?.let {
            return activity.getString(if (it.isChecked) R.string.value_on else R.string.value_off)
        }
        val picked = views.firstOrNull { it !== row && it.isSelected } ?: return null
        return when (picked) {
            is TextView -> picked.text.toString()
            is android.widget.LinearLayout -> (picked.getChildAt(picked.childCount - 1) as? TextView)?.text?.toString()
            else -> picked.contentDescription?.toString()
        }
    }

    /** The chips of the open section's Tab row, in order. */
    private fun tabChips(root: View) = all(root).filter { it.getTag(R.id.settings_tab) != null && it.isShown }

    /**
     * Opens every page from the section list, and each of its Tabs, and holds search's index to it: each
     * titled row, in page order, with the value the row shows. Search's checklist steps for
     * contacts, calls, currency, definitions, calendar and files aren't in it, since their switches
     * on the Finds Tab are.
     */
    private fun indexMatchesThePages() {
        val activity = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        val root = activity.window.decorView
        val index = activity.searchIndex()
        val sections = index.map { it.section }.distinct()
        fun name(id: Int?) = id?.let { activity.resources.getResourceEntryName(it) }
        // The section list's rows: 52 dp beside a page, 56 dp in a phone's cards.
        val listHeights = listOf(52, 56).map { (it * activity.resources.displayMetrics.density).toInt() }
        fun listRows() = all(root).filter {
            it is android.widget.LinearLayout && it.minimumHeight in listHeights && it.hasOnClickListeners() &&
                it.getChildAt(0) is android.widget.ImageView
        }
        assertEquals("Every section has something to find", listRows().size, sections.size)
        sections.forEachIndexed { i, section ->
            listRows()[i].performClick()
            shadowOf(android.os.Looper.getMainLooper()).idle()
            val tabs = tabChips(root).map { it.getTag(R.id.settings_tab) as Int }.ifEmpty { listOf(0) }
            for (tab in tabs) {
                if (tab != 0) tabChips(root).first { it.getTag(R.id.settings_tab) == tab }.performClick()
                shadowOf(android.os.Looper.getMainLooper()).idle()
                val rows = all(root).filter { it.tag is Int && it.visibility == View.VISIBLE }.toMutableList()
                if (section == "SEARCH" && tab == R.string.settings_tab_general) {
                    for (step in listOf(R.string.search_find_contacts, R.string.search_calls, R.string.search_currency_rates, R.string.search_definitions, R.string.search_find_calendar, R.string.search_find_files)) {
                        rows.remove(rows.first { it.tag == step })
                    }
                }
                val where = "$section ${name(tab.takeIf { it != 0 })}"
                val entries = index.filter { it.section == section && (it.tab == 0 || it.tab == tab) && it.title != null }
                assertEquals("$where: the rows search finds", rows.map { name(it.tag as Int) }, entries.map { name(it.title) })
                assertEquals("$where: the values search shows", rows.map { shownValue(activity, it) }, entries.map { it.value })
            }
        }
    }

    @GoodTest("new settings missing from Settings search, or shown there without a value")
    @Test fun `the index holds every row the pages show, with its value`() {
        indexMatchesThePages()
    }

    @GoodTest("new settings missing from Settings search, or shown there without a value")
    @Test fun `the index holds the HyperOS Sidebar notice while the Panel page shows it`() {
        org.robolectric.shadows.ShadowBuild.setVersionIncremental("OS4.0.1.0.XPSIDXM")
        android.provider.Settings.Global.putInt(context.contentResolver, "global_dock_swipe_gesture_status", 1)
        val index = Robolectric.buildActivity(SetupActivity::class.java).setup().get().searchIndex()
        assertTrue(index.any { it.title == R.string.sidebar_back_title })
        indexMatchesThePages()
    }

    @GoodTest("new settings missing from Settings search, or shown there without a value")
    @Test fun `rows a page shows only sometimes are found only while it does`() {
        Prefs.usageNoticed = true
        Prefs.handleShape = Prefs.SHAPE_CIRCLE
        Prefs.lockMode = Prefs.LOCK_ALWAYS
        Prefs.headerDateBeside = true
        Prefs.autoUpdate = false
        android.provider.Settings.System.putInt(context.contentResolver, android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 0)
        org.robolectric.shadows.ShadowBuild.setManufacturer("Xiaomi")
        indexMatchesThePages()
    }

    @GoodTest("new settings missing from Settings search, or shown there without a value")
    @Test fun `the clock's and the date's rows aren't found while those are off`() {
        Prefs.headerClock = false
        Prefs.headerDate = false
        indexMatchesThePages()
    }

    /** Settings, moved to [section]'s page from the section list. */
    private fun openSection(section: Int): View {
        val activity = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        val name = activity.getString(section)
        all(activity.window.decorView).filterIsInstance<TextView>()
            .first { it.text.toString() == name && (it.parent as View).isClickable }
            .let { (it.parent as View).performClick() }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        return activity.window.decorView
    }

    @Test fun `a long section shows one Tab at a time and remembers it`() {
        val root = openSection(R.string.handle_enabled)
        val chips = tabChips(root)
        assertEquals(listOf(R.string.handle_look, R.string.handle_gestures, R.string.handle_colours, R.string.handle_placement),
            chips.map { it.getTag(R.id.settings_tab) })
        assertTrue(chips[0].isSelected)
        // Look opens first, its shapes under the handle's own switch, which every Tab shows.
        assertTrue(all(root).any { it.tag == R.string.handle_use && it.isShown })
        assertTrue(all(root).any { it.tag == R.string.handle_shape && it.isShown })
        assertTrue(all(root).none { it.tag == R.string.handle_position })
        chips[3].performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(all(root).any { it.tag == R.string.handle_position && it.isShown })
        assertTrue(all(root).any { it.tag == R.string.handle_use && it.isShown })
        assertTrue(all(root).none { it.tag == R.string.handle_shape })
        assertTrue(tabChips(root)[3].isSelected)
        // Opened again, Settings come back to the same Tab.
        val again = openSection(R.string.handle_enabled)
        assertTrue(all(again).any { it.tag == R.string.handle_position && it.isShown })
    }

    @Test fun `App levels is a Tab of the Panel, with its list in place of the page`() {
        val root = openSection(R.string.setup_panel)
        assertEquals(listOf(R.string.settings_tab_general, R.string.header_title, R.string.app_levels),
            tabChips(root).map { it.getTag(R.id.settings_tab) })
        tabChips(root)[2].performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val list = all(root).filterIsInstance<AppLevelsView>().single()
        assertTrue(list.isShown)
        // The page's name stays in the bar above, once, and the time limit is the list's first row.
        assertEquals(1, texts(root).count { it == context.getString(R.string.setup_panel) })
        assertTrue(all(list).any { it.tag == R.string.priority_limit && it.isShown })
        assertTrue(all(root).any { it.hint == context.getString(R.string.app_levels_search) })
        // Back on General, the page returns.
        tabChips(root)[0].performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(all(root).none { it is AppLevelsView })
        assertTrue(all(root).any { it.tag == R.string.swipe_to_clear && it.isShown })
    }

    @Test fun `searching for app levels finds its Tab`() {
        val o = open()
        o.field.setText("app levels")
        all(o.root).first { it.getTag(R.id.search_entry) != null && texts(it).isNotEmpty() }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(all(o.root).filterIsInstance<AppLevelsView>().single().isShown)
    }

    @Test fun `a section without much in it has no Tab row`() {
        val root = openSection(R.string.setup_updates)
        assertTrue(tabChips(root).isEmpty())
    }

    @Test fun `picking a result opens the Tab it's on`() {
        val o = open()
        o.field.setText("hide in landscape")
        all(o.root).first { it.getTag(R.id.search_entry) != null && texts(it).isNotEmpty() }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(all(o.root).any { it.tag == R.string.handle_landscape && it.isShown })
        assertTrue(tabChips(o.root).single { it.isSelected }.getTag(R.id.settings_tab) == R.string.handle_placement)
    }

    @Test fun `nothing found says so`() {
        val o = open()
        o.field.setText("zzzz")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.settings_search_none, "zzzz")))
    }

    @Test fun `Count is its own row beside Style, set aside on the thin line`() {
        val root = openSection(R.string.handle_enabled)
        val count = all(root).first { it.tag == R.string.handle_count && it.isShown }
        assertTrue(count.isEnabled)
        all(count).filterIsInstance<android.widget.TextView>()
            .first { it.text.toString() == context.getString(R.string.handle_count_all) }.performClick()
        assertEquals("Picked with Subtle, and Bold can have it too (ADR 0045, ADR 0055)", Prefs.COUNT_ALL, Prefs.handleCount)

        Prefs.handleShape = Prefs.SHAPE_LINE
        val line = openSection(R.string.handle_enabled)
        assertTrue(all(line).any { it.tag == R.string.handle_count && it.isShown && !it.isEnabled })
        assertTrue(all(line).any { it.tag == R.string.handle_fill && it.isShown && !it.isEnabled })
    }

    @Test fun `a slider moved by a keyboard counts as let go once it rests`() {
        val root = openSection(R.string.handle_enabled)
        fun bar() = all(all(root).first { it.tag == R.string.handle_opacity }).filterIsInstance<android.widget.SeekBar>().single()
        val before = bar()
        before.progress = 1
        before.requestFocus()
        before.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("Not between steps", bar() === before)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        // Letting go builds the page again, so its previews catch up, with the focus kept.
        assertTrue(bar() !== before)
        assertTrue(bar().isFocused)
    }

    @Test @Config(qualifiers = "w411dp-h891dp") fun `a set-aside option is greyed, not the note that says why`() {
        Prefs.handleShape = Prefs.SHAPE_LINE
        val row = all(openSection(R.string.handle_enabled)).first { it.tag == R.string.handle_fill } as ViewGroup
        val note = all(row).first { it is TextView && it.text == context.getString(R.string.handle_line_plain) }
        assertEquals(1f, note.alpha)
        assertTrue("the options", (0 until row.childCount).any { row.getChildAt(it).alpha < 1f })
    }

    @Test fun `badge finds Count, and pending finds the Pending colour`() {
        val o = open()
        o.field.setText("badge")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.handle_count)))
        o.field.setText("uncleared")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.handle_pending_colour)))
    }

    @Test fun `the section list leads with the edge handle and keeps Search and Actions apart`() {
        val activity = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        // The list is built whether or not it's in front, which a phone that isn't set up yet decides.
        val shown = all(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
        fun at(id: Int) = shown.indexOf(activity.getString(id))
        val notifications = listOf(R.string.settings_group_notifications, R.string.handle_enabled, R.string.setup_panel,
            R.string.setup_appearance, R.string.superpowers_title, R.string.setup_lock,
            R.string.settings_group_beyond, R.string.setup_search, R.string.setup_actions).map(::at)
        assertTrue("In order: $notifications", notifications.all { it >= 0 } && notifications == notifications.sorted())
    }

    @Test fun `Superpowers lead to the handle's gestures`() {
        val root = openSection(R.string.superpowers_title)
        all(root).first { it.tag == R.string.superpowers_handle && it.isShown }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("HANDLE", Prefs.settingsSection)
        assertTrue(tabChips(root).single { it.isSelected }.getTag(R.id.settings_tab) == R.string.handle_gestures)
        assertTrue(all(root).any { it.tag == R.string.handle_gesture_tap && it.isShown })
    }

    @Test fun `the Panel's clock size shows on a preview of its header`() {
        Prefs.headerClockSize = 64
        val root = openSection(R.string.setup_panel)
        tabChips(root).first { it.getTag(R.id.settings_tab) == R.string.header_title }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val preview = all(root).filterIsInstance<PanelHeaderPreview>().single()
        assertTrue(preview.isShown)
        assertTrue(all(preview).any { it is android.widget.TextClock })
    }

    /** Taps the option [label] in the row for [title]. */
    private fun tapOption(root: View, title: Int, label: Int) =
        all(all(root).first { it.tag == title && it.isShown }).filterIsInstance<TextView>()
            .first { it.text.toString() == context.getString(label) && it.hasOnClickListeners() }.performClick()

    @Test fun `Weekday is one row over the two settings it had, and Off keeps how it was written`() {
        Prefs.headerWeekday = true
        Prefs.headerShortWeekday = true
        val root = openSection(R.string.setup_panel)
        tabChips(root).first { it.getTag(R.id.settings_tab) == R.string.header_title }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        // Opening the page changes nothing an install had.
        assertTrue(Prefs.headerWeekday && Prefs.headerShortWeekday)
        tapOption(root, R.string.header_weekday, R.string.value_off)
        assertFalse(Prefs.headerWeekday)
        assertTrue("How it was written is kept", Prefs.headerShortWeekday)
        tapOption(root, R.string.header_weekday, R.string.header_name_full)
        assertTrue(Prefs.headerWeekday)
        assertFalse(Prefs.headerShortWeekday)
        tapOption(root, R.string.header_month, R.string.header_name_short)
        assertTrue(Prefs.headerShortMonth)
    }

    @Test fun `on a phone a page's bar has its name, search and the edge handle's own switch`() {
        val root = openSection(R.string.handle_enabled)
        val on = Prefs.handleEnabled
        all(root).first { it.tag == R.string.handle_use && it.isShown }.performClick()
        assertEquals(!on, Prefs.handleEnabled)
        all(root).first { it.contentDescription == context.getString(R.string.settings_search_hint) && it.isShown }.performClick()
        assertTrue(all(root).filterIsInstance<android.widget.EditText>().any { it.isShown })
        // Another page has no switch of its own.
        assertTrue(all(openSection(R.string.setup_panel)).none { it.tag == R.string.handle_use })
    }

    @Test @Config(qualifiers = "w900dp-h700dp") fun `on a wide screen the edge handle keeps its switch bar`() {
        Prefs.settingsSection = "HANDLE"
        val root = openSection(R.string.handle_enabled)
        assertTrue(texts(root).contains(context.getString(R.string.handle_use)))
        indexMatchesThePages()
    }
}
