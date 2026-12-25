// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.EditText
import android.widget.TextView
import android.window.OnBackInvokedCallback
import app.chronotif.CustomActions
import app.chronotif.LockSession
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.allowSetup
import app.chronotif.idleUntil
import app.chronotif.views
import org.junit.After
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowWindowOnBackInvokedDispatcher
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration

/** Back as each Android sends it: a key up to Android 15, the window's callback on 16. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32, 34, 36], application = Application::class)
class BackTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val callbacks get() = Build.VERSION.SDK_INT >= 36

    /** Robolectric reads no default from the target SDK, so Android 16's is set here. */
    private fun useCallbacks(on: Boolean) {
        val flag = ClassParameter.from(Boolean::class.javaPrimitiveType, on)
        ReflectionHelpers.callInstanceMethod<Unit>(context.applicationInfo, "setEnableOnBackInvokedCallback", flag)
        if (on) ReflectionHelpers.callStaticMethod<Unit>(ShadowWindowOnBackInvokedDispatcher::class.java, "setEnablePredictiveBack", flag)
        else ShadowWindowOnBackInvokedDispatcher.reset()
    }

    @Before fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        LockSession.reset()
        CustomActions.forget()
        ShadowDialog.reset()
        if (callbacks) useCallbacks(true)
    }

    @After fun cleanup() {
        if (callbacks) useCallbacks(false)
        CustomActions.forget()
    }

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun back(a: Activity) {
        if (callbacks) {
            val dispatcher = ReflectionHelpers.callInstanceMethod<Any>(
                ReflectionHelpers.callInstanceMethod<Any>(a.window.decorView, "getViewRootImpl"), "getOnBackInvokedDispatcher")
            ReflectionHelpers.callInstanceMethod<OnBackInvokedCallback>(dispatcher, "getTopCallback").onBackInvoked()
        } else {
            a.window.decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            a.window.decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        idle(500)
    }

    private fun shows(a: Activity, text: Int) =
        views(a.window.decorView).any { it is TextView && it.text.toString() == a.getString(text) }

    @Test fun theActionEditorAsksBeforeDroppingWhatWasTyped() {
        val a = Robolectric.buildActivity(ActionEditorActivity::class.java).setup().get()
        fun name() = views(a.window.decorView).filterIsInstance<EditText>().firstOrNull { it.hint == a.getString(R.string.action_name_hint) }
        idleUntil { name() != null }
        name()!!.setText("Home lights")
        back(a)
        assertFalse("Still open", a.isFinishing)
        assertTrue("Asks first", ShadowDialog.getLatestDialog().isShowing)
    }

    @Test fun firstRunGoesBackAPage() {
        val a = Robolectric.buildActivity(FirstRunActivity::class.java).setup().get()
        views(a.window.decorView).first { it is TextView && it.text.toString() == a.getString(R.string.first_run_set_up) }.performClick()
        idle()
        assertTrue(shows(a, R.string.first_run_listener_title))
        back(a)
        assertFalse(a.isFinishing)
        assertTrue(shows(a, R.string.first_run_see_it))
    }

    @Test fun settingsStaysOnTheFirstBack() {
        Prefs.firstRunDone = true
        // Setup done, so Settings open on the section list, which only leaves from there.
        allowSetup(context)
        val a = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        back(a)
        assertFalse(a.isFinishing)
        // On 16 the second Back is Android's own, which only sends the app to the background.
        if (callbacks) return
        back(a)
        assertTrue("The second leaves", a.isFinishing)
    }

    @Test fun searchCloses() {
        val a = Robolectric.buildActivity(SearchActivity::class.java, SearchActivity.intent(context)).setup().get()
        idle()
        back(a)
        assertTrue(a.isFinishing)
    }

    @Test fun onTheLockScreenBackClosesSearchBeforeTheView() {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        val controller = Robolectric.buildActivity(LockActivity::class.java).setup()
        val a = controller.get()
        try {
            idle()
            SearchOverlay.show(a.window.decorView, a)!!
            idle(500)
            back(a)
            assertFalse("The view stays", a.isFinishing)
            assertEquals("Search closed", 0, views(a.window.decorView).count { it is Overlay })
            back(a)
            assertTrue("Then the view goes", a.isFinishing)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun aClosingSwitcherTakesNoTouchesAndBackLeavesTheViewUnderIt() {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        val controller = Robolectric.buildActivity(LockActivity::class.java).setup()
        val a = controller.get()
        try {
            idle()
            var customised = 0
            val actions = object : LockSetupSwitcher.Actions {
                override fun use(id: Int) {}
                override fun add() {}
                override fun customise(id: Int) { customised++ }
            }
            val switcher = LockSetupSwitcher.show(a.window.decorView, actions)!!
            idle(500)
            fun tapCustomise() {
                val v = views(switcher).first { it is TextView && it.text.toString() == a.getString(R.string.lock_setups_customise) }
                val at = IntArray(2).also(v::getLocationInWindow)
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    a.window.decorView.dispatchTouchEvent(
                        MotionEvent.obtain(0, 10, action, at[0] + v.width / 2f, at[1] + v.height / 2f, 0))
                }
                idle()
            }
            tapCustomise()
            assertEquals(1, customised)
            switcher.close()
            tapCustomise()
            assertEquals("Closing, it takes the touch and does nothing with it", 1, customised)
            idle(500)
            assertEquals("Gone", 0, views(a.window.decorView).count { it is Overlay })

            LockSetupSwitcher.show(a.window.decorView, actions)!!
            idle(500)
            back(a)
            assertFalse("The view stays", a.isFinishing)
            assertEquals("The switcher closed", 0, views(a.window.decorView).count { it is Overlay })
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
