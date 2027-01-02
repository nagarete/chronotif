// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture
import app.chronotif.ui.SleepActivity
import org.junit.After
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.time.Duration

/** Hold's action on the edge handle, and moving it, by how long and where the finger stays (ADR 0106, ADR 0111). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class EdgeHandleHoldTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var handle: EdgeHandle
    private lateinit var view: View
    private val buzz = ViewConfiguration.getLongPressTimeout() + 10L

    private fun windows() =
        Shadow.extract<ShadowWindowManagerImpl>(context.getSystemService(WindowManager::class.java)).views

    @Before fun setUp() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        Prefs.handleRight = true
        Prefs.setHandleAction(HandleGesture.HOLD, HandleAction.SLEEP, null)
        val before = windows().toSet()
        handle = EdgeHandle(Robolectric.buildService(ListenerService::class.java).get())
        handle.show()
        view = windows().single { it !in before }
    }

    @After fun tearDown() = handle.hide()

    private fun touch(action: Int, x: Float = 1000f, y: Float = 500f) =
        view.dispatchTouchEvent(MotionEvent.obtain(0, 0, action, x, y, 0))

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun slept() = shadowOf(context).nextStartedActivity?.component?.className == SleepActivity::class.java.name

    @Test fun aHoldRunsItsActionOnceWhileTheFingerIsStillDown() {
        touch(MotionEvent.ACTION_DOWN)
        pass(buzz)
        pass(200)
        assertFalse("Still time to drag it", slept())
        pass(100)
        assertTrue("Runs before letting go", slept())
        touch(MotionEvent.ACTION_MOVE, 100f, 900f)
        touch(MotionEvent.ACTION_UP, 100f, 900f)
        pass(1000)
        assertNull("Letting go runs nothing more", shadowOf(context).nextStartedActivity)
        assertTrue("A late drag doesn't move it", Prefs.handleRight)
    }

    @Test fun aLongerTouchAndHoldDelayGivesThatLongToStartADrag() {
        assertEquals("Android's default", 300L, EdgeHandle.dragTime(400))
        assertEquals("Some phones' default", 300L, EdgeHandle.dragTime(500))
        assertEquals("Android's Medium", 1000L, EdgeHandle.dragTime(1000))
    }

    @Test fun lettingGoAfterTheBuzzRunsItAtOnce() {
        touch(MotionEvent.ACTION_DOWN)
        pass(buzz)
        touch(MotionEvent.ACTION_UP)
        assertTrue(slept())
        pass(1000)
        assertNull("Only once", shadowOf(context).nextStartedActivity)
    }

    @Test fun aSlowDragMovesTheHandleAndRunsNothing() {
        touch(MotionEvent.ACTION_DOWN)
        pass(buzz)
        touch(MotionEvent.ACTION_MOVE, 800f, 600f)
        pass(3000)
        touch(MotionEvent.ACTION_MOVE, 5f, 900f)
        touch(MotionEvent.ACTION_UP, 5f, 900f)
        assertNull(shadowOf(context).nextStartedActivity)
        assertEquals("Snapped to the left", false, Prefs.handleRight)
    }

    @Test fun withHoldSetToNoneItCanBeDraggedHoweverLongItsHeld() {
        Prefs.setHandleAction(HandleGesture.HOLD, HandleAction.NONE, null)
        touch(MotionEvent.ACTION_DOWN)
        pass(3000)
        touch(MotionEvent.ACTION_MOVE, 5f, 900f)
        touch(MotionEvent.ACTION_UP, 5f, 900f)
        assertFalse(Prefs.handleRight)
    }

    @Test fun aHandleTakenAwayWhileHeldRunsNothing() {
        touch(MotionEvent.ACTION_DOWN)
        pass(buzz)
        handle.hide()
        pass(1000)
        assertNull(shadowOf(context).nextStartedActivity)
    }
}
