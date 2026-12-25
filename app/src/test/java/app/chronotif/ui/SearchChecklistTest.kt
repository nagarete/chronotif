// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.Manifest
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.SearchSetup
import app.chronotif.SearchSetup.Step
import app.chronotif.SearchWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Settings → Search opens with what's left to set up, until it's on or put off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SearchChecklistTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        // Settings as an install past First run sees them (ADR 0083).
        Prefs.firstRunDone = true
    }

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private fun shown(v: View) = all(v).filterIsInstance<TextView>().filter { it.isShown }

    private fun texts(v: View) = shown(v).map { it.text.toString() }

    private fun SetupActivity.root() = window.decorView

    /** Settings, moved to the Search page from the section list, on its General Tab unless [tab] is given. */
    private fun openSearch(tab: Int? = null): SetupActivity {
        val activity = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        val name = activity.getString(R.string.setup_search)
        all(activity.root()).filterIsInstance<TextView>()
            .first { it.text.toString() == name && (it.parent as View).isClickable }
            .let { (it.parent as View).performClick() }
        if (tab != null) activity.openTab(tab)
        return activity
    }

    /** Taps a Tab's chip in the row under the search bar. */
    private fun SetupActivity.openTab(tab: Int) {
        all(root()).first { it.getTag(R.id.settings_tab) == tab }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun SetupActivity.tap(label: String) =
        shown(root()).first { it.text.toString() == label && it.isClickable }.performClick()

    private fun SetupActivity.grantLast(permission: String) {
        val asked = shadowOf(this).lastRequestedPermission
        assertTrue(asked.requestedPermissions.contains(permission))
        shadowOf(application).grantPermissions(permission)
        onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(PackageManager.PERMISSION_GRANTED))
    }

    @Test fun `a new install has five steps left, and the widget and tile never count`() {
        assertTrue("Currency rates are on for new installs", SearchSetup.done(context, Step.CURRENCY))
        assertFalse("Definitions are off until turned on (ADR 0026)", SearchSetup.done(context, Step.DEFINITIONS))
        assertEquals(5, SearchSetup.left(context))
        assertEquals(Step.CONTACTS, SearchSetup.next(context))

        SearchSetup.skip(Step.CONTACTS)
        assertEquals(4, SearchSetup.left(context))
        assertEquals(Step.CALLS, SearchSetup.next(context))

        Prefs.searchCalendar = true
        assertFalse("A switch on without its permission isn't done", SearchSetup.done(context, Step.CALENDAR))
        shadowOf(context as Application).grantPermissions(Manifest.permission.READ_CALENDAR)
        assertTrue(SearchSetup.done(context, Step.CALENDAR))

        shadowOf(AppWidgetManager.getInstance(context)).createWidget(SearchWidget::class.java, R.layout.search_widget)
        assertTrue(SearchSetup.done(context, Step.WIDGET))
        SearchSetup.skip(Step.FILES)
        Prefs.definitions = true
        assertTrue(SearchSetup.done(context, Step.DEFINITIONS))
        assertEquals("Only Call from Search is left", 1, SearchSetup.left(context))
        assertFalse(SearchSetup.handled(context, Step.TILE))

        SearchSetup.skip(Step.CALLS)
        assertEquals(0, SearchSetup.left(context))
        assertNull(SearchSetup.next(context))
    }

    @Test fun `Not now puts off what's left and takes the card away, and Finds keeps the switches`() {
        val a = openSearch()
        assertTrue(texts(a.root()).contains(a.getString(R.string.search_setup)))
        assertEquals("One Not now for all of it", 1, texts(a.root()).count { it == a.getString(R.string.not_now) })

        a.tap(a.getString(R.string.not_now))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0, SearchSetup.left(a))
        assertFalse(texts(a.root()).contains(a.getString(R.string.search_setup)))
        assertFalse("What was on isn't put off", SearchSetup.skipped(Step.CURRENCY))
        assertTrue(Prefs.currencyRates)
        assertFalse(texts(openSearch().root()).contains(a.getString(R.string.search_setup)))
        a.openTab(R.string.settings_tab_finds)
        assertTrue(texts(a.root()).contains(a.getString(R.string.search_find_contacts)))
    }

    @Test fun `Allow asks for the permission and turns the switch below on too`() {
        val a = openSearch()
        a.tap(a.getString(R.string.allow))
        a.grantLast(Manifest.permission.READ_CONTACTS)
        assertTrue(Prefs.searchContacts)
        assertEquals(4, SearchSetup.left(a))
        val row = all(a.root()).first { it.tag == R.string.search_find_contacts }
        assertTrue("A check takes the button's place", all(row).any { it.isShown && it.contentDescription == a.getString(R.string.search_setup_on) })
        assertFalse(texts(row).contains(a.getString(R.string.allow)))
        // The switch on the Finds Tab follows.
        a.openTab(R.string.settings_tab_finds)
        val switches = all(a.root()).filterIsInstance<M3Switch>()
        assertTrue("The Find contacts switch is on", switches.any { it.isChecked && rowTitle(it) == a.getString(R.string.search_find_contacts) })
    }

    @Test fun `a switch on the Finds Tab still asks for its permission`() {
        val a = openSearch(R.string.settings_tab_finds)
        val sw = all(a.root()).filterIsInstance<M3Switch>().first { rowTitle(it) == a.getString(R.string.search_calls) }
        generateSequence(sw.parent as View) { it.parent as? View }.first { it.isClickable }.performClick()
        a.grantLast(Manifest.permission.CALL_PHONE)
        assertTrue(Prefs.searchCalls)
        assertTrue(sw.isChecked)
        assertTrue(SearchSetup.done(a, Step.CALLS))
    }

    @Test fun `Find files opens Android's All files access page, and isn't done until it's allowed`() {
        val a = openSearch(R.string.settings_tab_finds)
        assertTrue("This build finds documents", app.chronotif.Files.allFilesBuild(a))
        val sw = all(a.root()).filterIsInstance<M3Switch>().first { rowTitle(it) == a.getString(R.string.search_find_files) }
        generateSequence(sw.parent as View) { it.parent as? View }.first { it.isClickable }.performClick()
        val opened = shadowOf(a).nextStartedActivity
        assertEquals(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, opened.action)
        assertTrue(Prefs.searchFiles)
        assertFalse("Not done until Android allows it", SearchSetup.done(a, Step.FILES))
    }

    @Test fun `with the old opt-in, Turn on switches currency rates on`() {
        Prefs.currencyRates = false
        val a = openSearch()
        a.tap(a.getString(R.string.turn_on))
        assertTrue(Prefs.currencyRates)
        a.openTab(R.string.settings_tab_finds)
        val sw = all(a.root()).filterIsInstance<M3Switch>().first { rowTitle(it) == a.getString(R.string.search_currency_rates) }
        assertTrue(sw.isChecked)
    }

    @Test fun `a home screen that can't place widgets gets directions instead of a button`() {
        shadowOf(AppWidgetManager.getInstance(context)).setRequestPinAppWidgetSupported(false)
        val a = openSearch()
        assertTrue(texts(a.root()).contains(a.getString(R.string.search_setup_widget_manual)))
        shadowOf(AppWidgetManager.getInstance(context)).setRequestPinAppWidgetSupported(true)
        val b = openSearch()
        assertFalse(texts(b.root()).contains(b.getString(R.string.search_setup_widget_manual)))
    }

    @Test fun `the widget's row shows a check once it's on the home screen`() {
        val manager = shadowOf(AppWidgetManager.getInstance(context))
        manager.setRequestPinAppWidgetSupported(true)
        manager.createWidget(SearchWidget::class.java, R.layout.search_widget)
        val a = openSearch()
        val row = all(a.root()).first { it.tag == R.string.search_setup_widget }
        assertTrue(all(row).any { it.isShown && it.contentDescription == a.getString(R.string.search_setup_added) })
        assertFalse(texts(row).contains(a.getString(R.string.add)))
    }

    @Test @Config(sdk = [30]) fun `before Android 13 the tile's row says how to add it by hand`() {
        val a = openSearch()
        assertTrue(texts(a.root()).contains(a.getString(R.string.search_setup_tile_manual)))
    }

    @Test fun `turning Definitions off asks first, and Cancel leaves it on`() {
        Prefs.definitions = true
        app.chronotif.DictionaryFixture.install(context)
        val a = openSearch(R.string.settings_tab_finds)
        val sw = all(a.root()).filterIsInstance<M3Switch>().first { rowTitle(it) == a.getString(R.string.search_definitions) }
        assertTrue(sw.isChecked)
        // The row holds the switch: a tap on it is a tap on the switch.
        generateSequence(sw.parent as View) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertTrue("Asks before deleting", dialog != null && dialog.isShowing)
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("Cancel leaves it on", Prefs.definitions)
        assertTrue(sw.isChecked)

        generateSequence(sw.parent as View) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(Prefs.definitions)
        assertFalse(sw.isChecked)
    }

    @Test fun `the Look row says Search follows Appearance and opens it`() {
        val a = openSearch()
        assertTrue(texts(a.root()).contains(a.getString(R.string.search_look_desc)))
        all(a.root()).first { it.tag == R.string.search_look }.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("APPEARANCE", Prefs.settingsSection)
        assertTrue(texts(a.root()).contains(a.getString(R.string.appearance_backdrop)))
    }

    /** The title of the settings row a switch sits in. */
    private fun rowTitle(sw: M3Switch): String? =
        all(sw.parent as View).filterIsInstance<TextView>().firstOrNull()?.text?.toString()
}
