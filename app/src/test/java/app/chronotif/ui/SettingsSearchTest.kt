// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import app.chronotif.Prefs
import app.chronotif.R
import org.junit.Assert.assertEquals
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
    }

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private fun texts(v: View) = all(v).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }

    private class Opened(val activity: SetupActivity, val root: View, val field: EditText)

    private fun open(): Opened {
        val activity = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        val root = activity.window.decorView
        val hint = activity.getString(R.string.settings_search_hint)
        all(root).first { it.contentDescription == hint && it.isClickable && it.isShown }.performClick()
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
        assertTrue(shown.contains("Ways to open › Edge handle › Placement"))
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

    @Test fun `picking a result opens its page and closes search`() {
        val o = open()
        o.field.setText("clock size")
        val label = o.activity.getString(R.string.header_clock_size, Prefs.headerClockSize)
        val row = all(o.root).first { it.getTag(R.id.search_entry) != null && texts(it).isNotEmpty() }
        row.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val shown = texts(o.root)
        assertTrue(shown.contains(o.activity.getString(R.string.header_page)))
        assertTrue(shown.contains(label))
        assertTrue(!o.field.isShown)
        assertEquals("HEADER", o.activity.currentPage)
    }

    @Test fun `clock position opens the lock screen page with its preview`() {
        Prefs.lockClockPosition = 40
        val o = open()
        o.field.setText("clock middle")
        all(o.root).first { it.getTag(R.id.search_entry) != null && texts(it).isNotEmpty() }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("LOCK_CLOCK", o.activity.currentPage)
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.lock_clock_position, 40)))
        assertTrue(all(o.root).any { it is LockClockPreview && it.isShown && it.height > 0 })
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

    /**
     * Opens every page search knows and holds its index to it: each titled row, in page order,
     * with the value the row shows. A row that opens a page is tagged with the page, not a title,
     * so it isn't held to the index: the page it opens is.
     */
    private fun indexMatchesThePages() {
        val activity = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        val root = activity.window.decorView
        val index = activity.searchIndex()
        val pages = index.map { it.first }.distinct()
        fun name(id: Int?) = id?.let { activity.resources.getResourceEntryName(it) }
        for (page in pages) {
            activity.openPage(page)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            val rows = all(root).filter { it.tag is Int }
            val entries = index.filter { it.first == page && it.second != null }
            assertEquals("$page: the rows search finds", rows.map { name(it.tag as Int) }, entries.map { name(it.second) })
            assertEquals("$page: the values search shows", rows.map { shownValue(activity, it) }, entries.map { it.third })
        }
    }

    /** Notification access and display over other apps allowed: General folds them into one row. */
    private fun setupDone() {
        android.provider.Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners",
            android.content.ComponentName(context, app.chronotif.ListenerService::class.java).flattenToString())
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
    }

    @Test fun `every page but the home list is in the index`() {
        setupDone()
        val pages = Robolectric.buildActivity(SetupActivity::class.java).setup().get().searchIndex().map { it.first }.toSet()
        assertEquals(SetupActivity.Page.entries.filter { it != SetupActivity.Page.HOME }.map { it.name }.toSet(), pages)
    }

    @Test fun `with setup done the index holds the Permissions page, not General's steps`() {
        setupDone()
        val index = Robolectric.buildActivity(SetupActivity::class.java).setup().get().searchIndex()
        assertTrue(index.any { it.first == "PERMISSIONS" && it.second == R.string.perm_listener })
        assertTrue(index.none { it.first == "GENERAL" && it.second == R.string.perm_listener })
        indexMatchesThePages()
    }

    @Test fun `the index holds every row the pages show, with its value`() {
        indexMatchesThePages()
    }

    @Test fun `the index holds the HyperOS Sidebar notice while the Panel page shows it`() {
        org.robolectric.shadows.ShadowBuild.setVersionIncremental("OS4.0.1.0.XPSIDXM")
        android.provider.Settings.Global.putInt(context.contentResolver, "global_dock_swipe_gesture_status", 1)
        val index = Robolectric.buildActivity(SetupActivity::class.java).setup().get().searchIndex()
        assertTrue(index.any { it.second == R.string.sidebar_back_title })
        indexMatchesThePages()
    }

    @Test fun `rows a page shows only sometimes are found only while it does`() {
        Prefs.usageNoticed = true
        Prefs.handleShape = Prefs.SHAPE_CIRCLE
        Prefs.lockMode = Prefs.LOCK_ALWAYS
        Prefs.headerDateBeside = true
        android.provider.Settings.System.putInt(context.contentResolver, android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 0)
        org.robolectric.shadows.ShadowBuild.setManufacturer("Xiaomi")
        indexMatchesThePages()
    }

    @Test fun `nothing found says so`() {
        val o = open()
        o.field.setText("zzzz")
        assertTrue(texts(o.root).contains(o.activity.getString(R.string.settings_search_none, "zzzz")))
    }
}
