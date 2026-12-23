// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.AlertDialog
import android.app.Application
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.NumberPicker
import android.widget.TextView
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.core.SnoozeFor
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowSettings

/** The Custom Snooze length in Settings (ADR 0094): its tile and its two wheels. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SnoozeLengthTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        Prefs.firstRunDone = true
        Prefs.swipeActions = true
        android.provider.Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners",
            android.content.ComponentName(context, app.chronotif.ListenerService::class.java).flattenToString())
        ShadowSettings.setCanDrawOverlays(true)
    }

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private fun open(): SetupActivity =
        Robolectric.buildActivity(SetupActivity::class.java, Intent(context, SetupActivity::class.java).putExtra(SETTINGS_SECTION, "PANEL"))
            .setup().get().also { idle() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The names on Snooze length's tiles, in order. */
    private fun SetupActivity.tiles(): List<TextView> {
        val row = all(window.decorView).first { it.tag == R.string.swipe_snooze_length } as ViewGroup
        return all(row.getChildAt(1)).filterIsInstance<TextView>()
    }

    private fun SetupActivity.names() = tiles().map { it.text.toString().replace('\u00A0', ' ') }

    private fun SetupActivity.pickCustom(): AlertDialog {
        (tiles().last().parent as View).performClick()
        idle()
        return ShadowAlertDialog.getLatestAlertDialog()
    }

    private fun wheels(d: AlertDialog) = all(d.window!!.decorView).filterIsInstance<NumberPicker>()

    @Test fun `OK saves the picked minutes and the tile shows them`() {
        val activity = open()
        assertEquals("Custom", activity.names().last())
        val dialog = activity.pickCustom()
        wheels(dialog).let { (h, m) -> h.value = 2; m.value = 6 }
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(SnoozeFor.CUSTOM, Prefs.swipeSnooze)
        assertEquals(150, Prefs.swipeSnoozeMinutes)
        assertEquals("Custom: 2 h 30 min", activity.names().last())
        assertTrue((activity.tiles().last().parent as View).isSelected)
    }

    @Test fun `Cancel keeps the old length, whichever it was`() {
        for (old in listOf(SnoozeFor.HOURS_3, SnoozeFor.CUSTOM)) {
            Prefs.swipeSnooze = old
            Prefs.swipeSnoozeMinutes = 45
            val activity = open()
            val before = activity.names()
            val dialog = activity.pickCustom()
            wheels(dialog).let { (h, m) -> h.value = 7; m.value = 1 }
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
            idle()
            assertEquals(old, Prefs.swipeSnooze)
            assertEquals(45, Prefs.swipeSnoozeMinutes)
            assertEquals(before, activity.names())
            assertEquals(listOf(old != SnoozeFor.CUSTOM, old == SnoozeFor.CUSTOM),
                listOf(2, 4).map { (activity.tiles()[it].parent as View).isSelected })
        }
    }

    @Test fun `the wheels open on the saved length`() {
        Prefs.swipeSnooze = SnoozeFor.CUSTOM
        Prefs.swipeSnoozeMinutes = 23 * 60 + 55
        val dialog = open().pickCustom()
        assertEquals(listOf("23 h", "55 min"), wheels(dialog).map { it.displayedValues[it.value] })
    }

    @Test fun `with large text no name is cut off or broken inside a word`() {
        Prefs.swipeSnooze = SnoozeFor.CUSTOM
        Prefs.swipeSnoozeMinutes = 23 * 60 + 55
        for (scale in listOf(1f, 1.3f, 2f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (t in open().tiles()) {
                val layout = t.layout
                val lines = (0 until layout.lineCount).map { t.text.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
                assertEquals("Nothing is left out at $scale", t.text.toString(), lines.joinToString(""))
                assertEquals("No ellipsis at $scale", 0, (0 until layout.lineCount).sumOf(layout::getEllipsisCount))
                assertTrue("Within its lines at $scale", layout.lineCount <= t.maxLines)
                assertTrue("$lines at $scale", lines.dropLast(1).all { it.last() == ' ' || it.last() == '\n' })
            }
        }
    }
}
