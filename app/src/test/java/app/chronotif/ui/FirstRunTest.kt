// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.chronotif.ListenerService
import app.chronotif.Prefs
import app.chronotif.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** First run (ADR 0083): where a new install lands, its pages, and when Settings takes over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FirstRunTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
    }

    private fun allowListener() = android.provider.Settings.Secure.putString(context.contentResolver,
        "enabled_notification_listeners", ComponentName(context, ListenerService::class.java).flattenToString())

    private fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun press(root: View, label: String) {
        fun find(v: View): View? = when {
            v is TextView && v.text.toString() == label -> v
            v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null
        }
        assertNotNull("no \"$label\" in ${texts(root)}", find(root)?.performClick())
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun `a new install opens on First run instead of Settings`() {
        val settings = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        assertTrue(settings.isFinishing)
        assertEquals(FirstRunActivity::class.java.name, shadowOf(settings).nextStartedActivity.component?.className)
    }

    @Test fun `an install with Notification access that never started First run opens on Settings`() {
        allowListener()
        val settings = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        assertFalse(settings.isFinishing)
    }

    @Test fun `See it opens the Panel with samples`() {
        val first = Robolectric.buildActivity(FirstRunActivity::class.java).setup().get()
        val root = first.window.decorView
        assertTrue(texts(root).contains(context.getString(R.string.first_run_see_it)))
        press(root, context.getString(R.string.first_run_see_it))
        val panel = shadowOf(first).nextStartedActivity
        assertEquals(PanelActivity::class.java.name, panel.component?.className)
        assertTrue(panel.getBooleanExtra(PanelActivity.EXTRA_SEE_IT, false))
    }

    @Test fun `the last page's switches read as switches`() {
        val root = Robolectric.buildActivity(FirstRunActivity::class.java).setup().get().window.decorView
        for (l in listOf(R.string.first_run_set_up, R.string.not_now, R.string.not_now)) press(root, context.getString(l))
        fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
        val rows = all(root).filterIsInstance<M3Switch>().map { it.parent as View }
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.createAccessibilityNodeInfo().isCheckable })
    }

    @Test fun `See it's Set it up moves Welcome on to Notification access, once`() {
        val controller = Robolectric.buildActivity(FirstRunActivity::class.java).setup()
        val root = controller.get().window.decorView
        // As SeeItNote saves it, so it outlives the process.
        Prefs.firstRunSetUpAsked = true
        controller.pause().resume()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(texts(root).contains(context.getString(R.string.first_run_listener_title)))
        assertFalse(Prefs.firstRunSetUpAsked)
    }

    @Test fun `a Set it up read on another page is dropped`() {
        val controller = Robolectric.buildActivity(FirstRunActivity::class.java).setup()
        val root = controller.get().window.decorView
        press(root, context.getString(R.string.first_run_set_up))
        Prefs.firstRunSetUpAsked = true
        controller.pause().resume()
        assertFalse(Prefs.firstRunSetUpAsked)
        assertTrue(texts(root).contains(context.getString(R.string.first_run_listener_title)))
    }

    @Test fun `the pages go Welcome, Notification access, Display over other apps, done`() {
        val first = Robolectric.buildActivity(FirstRunActivity::class.java).setup().get()
        val root = first.window.decorView
        press(root, context.getString(R.string.first_run_set_up))
        assertTrue(texts(root).contains(context.getString(R.string.first_run_listener_title)))
        press(root, context.getString(R.string.first_run_not_now))
        assertTrue(texts(root).contains(context.getString(R.string.first_run_overlay_title)))
        press(root, context.getString(R.string.first_run_not_now))
        assertTrue(texts(root).contains(context.getString(R.string.first_run_almost)))
        // The done page tells of Auto-update and Usage data, and finishes First run.
        assertTrue(texts(root).contains(context.getString(R.string.usage_notice_title)))
        assertTrue(texts(root).contains(context.getString(R.string.auto_update_notice_title)))
        assertTrue(Prefs.firstRunDone && Prefs.usageNoticed && Prefs.autoUpdateNoticed)
        val settings = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        assertFalse(settings.isFinishing)
    }

    @Test fun `Skip setup ends First run and opens Settings`() {
        val first = Robolectric.buildActivity(FirstRunActivity::class.java).setup().get()
        press(first.window.decorView, context.getString(R.string.first_run_skip))
        assertTrue(first.isFinishing)
        assertTrue(Prefs.firstRunDone)
        assertEquals(SetupActivity::class.java.name, shadowOf(first).nextStartedActivity.component?.className)
    }

    @Test fun `First run carries on once started, even after Notification access is allowed`() {
        Robolectric.buildActivity(FirstRunActivity::class.java).setup()
        allowListener()
        val settings = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        assertTrue(settings.isFinishing)
    }
}
