// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.ViewGroup
import android.view.WindowManager
import java.time.Duration
import app.chronotif.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.util.ReflectionHelpers

/** The Panel's content waits until its window's blur is on screen (ADR 0059). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PanelWaitsForBlurTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val looper get() = shadowOf(Looper.getMainLooper())

    @Before fun setup() {
        Prefs.init(context)
        ShadowSettings.setCanDrawOverlays(true)
        // As in InstantBlurTest: Robolectric has no compositor to say it blurs.
        Backdrop.offered(context)
        crossWindowBlur(true)
        assertTrue(Backdrop.blurs(context))
    }

    private fun crossWindowBlur(on: Boolean) {
        val listeners = Class.forName("android.view.CrossWindowBlurListeners").getMethod("getInstance").invoke(null)
        ReflectionHelpers.setField(listeners, "mCrossWindowBlurEnabled", on)
    }

    @After fun tearDown() {
        looper.idleFor(Duration.ofSeconds(2))
        Panel.reset()
        crossWindowBlur(false)
        ShadowSettings.setCanDrawOverlays(false)
        Prefs.instantBlur = false
        Prefs.blur = 50
    }

    private fun panelRoot(): ViewGroup {
        val wm = context.getSystemService(WindowManager::class.java)
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views
            .last { (it.layoutParams as? WindowManager.LayoutParams)?.title == "Chronotif panel" } as ViewGroup
    }

    /** The Panel's own view, inside the window's root. */
    private fun panelView() = panelRoot().getChildAt(0) as PanelView

    private fun panelWindow() = panelRoot().layoutParams as WindowManager.LayoutParams

    @Test fun anOpenShowsNothingUntilTheBlurIsThenSlidesIn() {
        Panel.open(context)
        // A frame or two in, the window is up with its blur coming, and the panel hasn't moved.
        looper.idleFor(Duration.ofMillis(20))
        val view = panelView()
        assertTrue(view.waitingForBlur)
        assertEquals(0f, view.pullProgress)
        // The window blurs without a dim, which Android would fade in with the blur at its end.
        assertEquals(Backdrop.radius(context), panelWindow().blurBehindRadius)
        assertEquals(0f, panelWindow().dimAmount)
        assertEquals(0f, view.dimShown)
        looper.idleFor(Duration.ofSeconds(1))
        assertFalse(view.waitingForBlur)
        assertEquals(1f, view.pullProgress)
        // The panel's own dim came in as it slid.
        assertEquals(1f, view.dimShown)
        assertEquals(0f, panelWindow().dimAmount)
    }

    @Test fun anInstantBlurPullFollowsTheFingerOutOfSightThenShowsWhereItIs() {
        Prefs.instantBlur = true
        val pull = Panel.pull(context)!!
        looper.idleFor(Duration.ofMillis(20))
        val view = panelView()
        pull.move(10_000f)
        assertTrue(view.waitingForBlur)
        assertEquals(1f, view.pullProgress)
        looper.idleFor(Duration.ofSeconds(1))
        assertFalse(view.waitingForBlur)
        assertEquals(1f, view.pullProgress)
        pull.release(0f, 0f)
    }

    @Test fun aPullWithoutInstantBlurShowsAtOnce() {
        Prefs.instantBlur = false
        val pull = Panel.pull(context)!!
        looper.idleFor(Duration.ofMillis(20))
        assertFalse(panelView().waitingForBlur)
        pull.release(0f, 0f)
    }

    @Test fun withoutABlurAnOpenDoesNotWait() {
        Prefs.blur = 0
        Panel.open(context)
        looper.idleFor(Duration.ofMillis(20))
        assertFalse(panelView().waitingForBlur)
        // Without a blur the window still dims at once.
        assertEquals(Backdrop.dim(false), panelWindow().dimAmount)
    }
}
