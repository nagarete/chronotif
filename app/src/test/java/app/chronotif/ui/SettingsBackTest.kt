// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import app.chronotif.Prefs
import app.chronotif.R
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
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowToast
import java.time.Duration

/**
 * On a phone, Settings open on the section list and Back from a page returns to it (ADR 0076).
 * Leaving settings takes two Backs, so one stray edge swipe doesn't drop the user out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SettingsBackTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        // Settings as an install past First run sees them (ADR 0083).
        Prefs.firstRunDone = true
        ShadowToast.reset()
        // Setup done, so Settings open on the list rather than on General.
        android.provider.Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners",
            android.content.ComponentName(context, app.chronotif.ListenerService::class.java).flattenToString())
        ShadowSettings.setCanDrawOverlays(true)
    }

    private fun open() = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        .also { shadowOf(Looper.getMainLooper()).idle() }

    private fun SetupActivity.shown(text: Int) =
        all(window.decorView).any { it is android.widget.TextView && it.isShown && it.text == getString(text) }

    /** Taps the section list's row for [title]. */
    private fun SetupActivity.openSection(title: Int) {
        all(window.decorView).first {
            it is android.widget.TextView && it.isShown && it.text == getString(title) && (it.parent as View).isClickable
        }.let { (it.parent as View).performClick() }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** A page's own row: Tips' first tip. */
    private val tipsRow = R.string.tip_open_title

    private fun SetupActivity.back() {
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private val again get() = context.getString(R.string.settings_back_again)

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    @Test fun `Settings open on the section list, with no page built behind it`() {
        val activity = open()
        assertTrue(activity.shown(R.string.setup_tips))
        assertTrue(activity.shown(R.string.setup_support))
        assertFalse(all(activity.window.decorView).any { it is android.widget.TextView && it.text == activity.getString(tipsRow) })
    }

    @Test fun `a section's page takes the list's place, and Back returns to the list`() {
        val activity = open()
        activity.openSection(R.string.setup_tips)
        assertTrue(activity.shown(tipsRow))
        assertFalse(activity.shown(R.string.setup_support))
        activity.back()
        assertFalse(activity.isFinishing)
        assertNull(ShadowToast.getTextOfLatestToast())
        assertTrue(activity.shown(R.string.setup_support))
        assertFalse(activity.shown(tipsRow))
    }

    @Test @Config(qualifiers = "ar-ldrtl") fun `a section's arrow points left in a right-to-left language`() {
        val row = all(open().window.decorView).first { it is android.widget.TextView && it.text == context.getString(R.string.setup_tips) }.parent as ViewGroup
        assertEquals(90f, row.getChildAt(row.childCount - 1).rotation)
    }

    @Test fun `the dictionary's progress leaves the section list as it is`() {
        val activity = open()
        activity.openSection(R.string.setup_search)
        activity.back()
        fun row() = all(activity.window.decorView).first {
            it is android.widget.TextView && it.isShown && it.text == activity.getString(R.string.setup_tips)
        }
        val before = row()
        app.chronotif.Dictionary.turnOff(context)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(before === row())
    }

    @Test fun `Pick gestures leaves the section list even when Edge handle was open last`() {
        val controller = Robolectric.buildActivity(SetupActivity::class.java).setup()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        activity.openSection(R.string.superpowers_title)
        // Off to Android's Accessibility page, and back without turning it on.
        all(activity.window.decorView).filterIsInstance<android.widget.TextView>()
            .first { it.isShown && it.text == activity.getString(R.string.grant) }.performClick()
        activity.back()
        activity.openSection(R.string.handle_enabled)
        activity.back()
        assertTrue(activity.shown(R.string.setup_support))
        android.provider.Settings.Secure.putString(context.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            android.content.ComponentName(context, app.chronotif.StatusBarSwipe::class.java).flattenToString())
        controller.pause().resume()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as android.app.AlertDialog
        val light = android.util.TypedValue()
        dialog.context.theme.resolveAttribute(android.R.attr.isLightTheme, light, true)
        assertTrue("Light, as Settings is", light.data != 0)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(activity.shown(R.string.handle_gesture_tap))
        assertFalse(activity.shown(R.string.setup_support))
    }

    @Test fun `the bar's arrow returns from a page to the list`() {
        val activity = open()
        activity.openSection(R.string.setup_tips)
        all(activity.window.decorView).first { it.contentDescription == activity.getString(R.string.settings_sections) }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(activity.shown(R.string.setup_support))
    }

    @Test fun `a page another screen asks for opens directly, and Back goes to the list`() {
        val intent = android.content.Intent(context, SetupActivity::class.java).putExtra(SETTINGS_SECTION, "TIPS")
        val activity = Robolectric.buildActivity(SetupActivity::class.java, intent).setup().get()
        assertTrue(activity.shown(tipsRow))
        activity.back()
        assertTrue(activity.shown(R.string.setup_support))
        assertFalse(activity.isFinishing)
    }

    @Test fun `a recreate stays on the page it was on`() {
        val controller = Robolectric.buildActivity(SetupActivity::class.java).setup()
        controller.get().openSection(R.string.setup_tips)
        controller.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(controller.get().shown(tipsRow))
        assertFalse(controller.get().shown(R.string.setup_support))
    }

    @Test fun `while setup is unfinished, Settings open on General`() {
        android.provider.Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
        val activity = open()
        assertTrue(activity.shown(R.string.enabled))
        assertFalse(activity.shown(R.string.setup_support))
    }

    @Test fun `the first Back says so and stays, the second leaves`() {
        val activity = open()
        activity.back()
        assertFalse(activity.isFinishing)
        assertEquals(again, ShadowToast.getTextOfLatestToast())
        activity.back()
        assertTrue(activity.isFinishing)
    }

    @Test fun `a second Back after the toast has gone only says so again`() {
        val activity = open()
        activity.back()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2100))
        ShadowToast.reset()
        activity.back()
        assertFalse(activity.isFinishing)
        assertEquals(again, ShadowToast.getTextOfLatestToast())
    }

    @Test fun `Back closes search before it counts toward leaving`() {
        val activity = open()
        val hint = activity.getString(R.string.settings_search_hint)
        all(activity.window.decorView).first { it.contentDescription == hint && it.isClickable }.performClick()
        activity.back()
        assertFalse(activity.isFinishing)
        assertNull(ShadowToast.getTextOfLatestToast())
        activity.back()
        assertFalse(activity.isFinishing)
        activity.back()
        assertTrue(activity.isFinishing)
    }
}
