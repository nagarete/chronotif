// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.chronotif.CustomActions
import app.chronotif.Prefs
import app.chronotif.R
import org.junit.Assert.assertFalse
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
                .first { it.text == activity.getString(R.string.action_save) }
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
}
