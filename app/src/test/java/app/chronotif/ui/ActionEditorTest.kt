// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import app.chronotif.CustomActions
import app.chronotif.Prefs
import app.chronotif.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch

/** Settings → Actions → an action's editor (ADR 0060). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ActionEditorTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    // Saving before the library is read would write the one action over all the others.
    @Test fun saveWaitsUntilTheLibraryIsRead() {
        Prefs.init(context)
        CustomActions.forget()
        val held = CountDownLatch(1)
        CustomActions.beforeRead = { held.await() }
        try {
            val activity = Robolectric.buildActivity(ActionEditorActivity::class.java).setup().get()
            val save = all(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text == activity.getString(R.string.save) }
            assertFalse("Save is off while the library is being read", save.isEnabled)
            held.countDown()
            repeat(200) {
                shadowOf(Looper.getMainLooper()).idle()
                if (save.isEnabled) return@repeat
                Thread.sleep(10)
            }
            assertTrue("Save comes on once it's read", save.isEnabled)
        } finally {
            held.countDown()
            CustomActions.beforeRead = null
            CustomActions.forget()
        }
    }

    private fun ready(c: org.robolectric.android.controller.ActivityController<ActionEditorActivity>): ActionEditorActivity {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            if (fields(c.get()).isNotEmpty()) return c.get()
            Thread.sleep(10)
        }
        throw AssertionError("The editor never filled in")
    }

    private fun editor(): org.robolectric.android.controller.ActivityController<ActionEditorActivity> {
        Prefs.init(context)
        CustomActions.forget()
        org.robolectric.shadows.ShadowDialog.reset()
        return Robolectric.buildActivity(ActionEditorActivity::class.java).setup().also(::ready)
    }

    private fun fields(a: ActionEditorActivity) = all(a.window.decorView).filterIsInstance<EditText>()
    private fun field(a: ActionEditorActivity, hint: Int) = fields(a).first { it.hint == a.getString(hint) }
    private fun leave(a: ActionEditorActivity) = all(a.window.decorView).first { it.contentDescription == a.getString(R.string.close) }.performClick()
    private fun press(a: ActionEditorActivity, label: Int) =
        all(a.window.decorView).first { it is TextView && it.text.toString() == a.getString(label) }.let {
            var v = it
            while (!v.hasOnClickListeners()) v = v.parent as View
            v.performClick()
        }

    @Test fun leavingAnActionWithoutANameAsksWhenSomethingWasTyped() {
        val a = editor().get()
        field(a, R.string.action_url_hint).setText("https://lights.example")
        leave(a)
        assertFalse(a.isFinishing)
        assertTrue(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing)
    }

    @Test fun leavingAnUntouchedNewActionAsksNothing() {
        val a = editor().get()
        press(a, R.string.action_kind_place)
        leave(a)
        assertTrue(a.isFinishing)
    }

    @Test fun tryNamesTheMissingName() {
        val a = editor().get()
        field(a, R.string.action_url_hint).setText("https://lights.example")
        press(a, R.string.action_try)
        assertEquals(a.getString(R.string.action_needs_name), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    // Android keeps the saved state outside Chronotif, so nothing typed may be readable in it.
    @Test fun theSavedStateHoldsNoTokenInTheClear() {
        val c = editor()
        field(c.get(), R.string.action_name_hint).setText("Home lights")
        press(c.get(), R.string.action_kind_request)
        field(c.get(), R.string.action_headers_hint).setText("Authorization: Bearer made-up")
        val state = Bundle()
        c.pause().stop().saveInstanceState(state)
        val parcel = android.os.Parcel.obtain().apply { writeBundle(state) }
        val bytes = parcel.marshall()
        parcel.recycle()
        for (set in listOf(Charsets.UTF_8, Charsets.UTF_16LE)) assertFalse("made-up" in String(bytes, set))
    }

    private fun name(a: ActionEditorActivity): EditText {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (fields(a).isEmpty()) Thread.sleep(10)
        }
        return fields(a).first { it.hint?.toString() == a.getString(R.string.action_name_hint) }
    }

    @Test fun `the draft survives dark mode, and Android closing the app`() {
        Prefs.init(context)
        CustomActions.forget()
        val controller = Robolectric.buildActivity(ActionEditorActivity::class.java).setup()
        val first = controller.get()
        name(first).setText("Home lights")
        controller.configurationChange(Configuration(first.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        })
        val second = controller.get()
        assertNotSame("recreated", first, second)
        assertEquals("Home lights", name(second).text.toString())

        val state = Bundle()
        controller.pause().stop().saveInstanceState(state)
        val third = Robolectric.buildActivity(ActionEditorActivity::class.java).setup(state).get()
        assertEquals("Home lights", name(third).text.toString())
    }
}
