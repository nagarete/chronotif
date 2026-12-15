// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.WindowManager
import java.time.Duration
import app.chronotif.Prefs
import app.chronotif.core.Appearance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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

/** Instant blur gives a status-bar pull its blur from the start (ADR 0053). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class InstantBlurTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        Prefs.init(context)
        ShadowSettings.setCanDrawOverlays(true)
        // Robolectric has no compositor to say it blurs. The first ask registers Android's own
        // listener, whose answer is then set as a phone that blurs would set it.
        Backdrop.offered(context)
        crossWindowBlur(true)
        assertTrue(Backdrop.blurs(context))
    }

    private fun crossWindowBlur(on: Boolean) {
        val listeners = Class.forName("android.view.CrossWindowBlurListeners").getMethod("getInstance").invoke(null)
        ReflectionHelpers.setField(listeners, "mCrossWindowBlurEnabled", on)
    }

    @After fun tearDown() {
        // Each test lets its pull go short: once it has slid back, the next pull can start.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        Panel.reset()
        // These outlive the test in Robolectric's sandbox, and other tests expect none of them.
        crossWindowBlur(false)
        ShadowSettings.setCanDrawOverlays(false)
        Prefs.instantBlur = false
    }

    private fun panelWindow(): WindowManager.LayoutParams {
        shadowOf(Looper.getMainLooper()).idle()
        val wm = context.getSystemService(WindowManager::class.java)
        val views = Shadow.extract<ShadowWindowManagerImpl>(wm).views
        return views.map { it.layoutParams }.filterIsInstance<WindowManager.LayoutParams>()
            .last { it.title == "Chronotif panel" }
    }

    @Test fun offAPullStartsWithNoBlur() {
        Prefs.instantBlur = false
        val pull = Panel.pull(context)
        assertTrue(pull != null)
        assertEquals(0, panelWindow().blurBehindRadius)
        pull!!.release(0f, 0f)
    }

    @Test fun onAPullStartsWithTheFullBlurAndOnlyTheFaintWindowDim() {
        Prefs.instantBlur = true
        val pull = Panel.pull(context)!!
        val params = panelWindow()
        assertEquals(Backdrop.radius(context), params.blurBehindRadius)
        // The panel's own dim follows the finger; the window keeps only the dim a blur always has
        // (ADR 0070).
        assertEquals(Backdrop.BLUR_DIM, params.dimAmount)
        pull.move(10f)
        assertEquals(Backdrop.radius(context), panelWindow().blurBehindRadius)
        pull.release(0f, 0f)
    }

    @Test fun eitherWayAnOpenedPullEndsFullyBlurred() {
        for (instant in listOf(false, true)) {
            Prefs.instantBlur = instant
            val pull = Panel.pull(context)!!
            // A flick opens it.
            assertTrue(pull.release(0f, 10_000f))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertEquals("instant=$instant", Backdrop.radius(context), panelWindow().blurBehindRadius)
            (pull as OverlayPanel).remove()
        }
    }

    @Test fun onAPullLetGoShortLosesItsBlurOnceItHasSlidAway() {
        Prefs.instantBlur = true
        val pull = Panel.pull(context)!!
        assertFalse(pull.release(0f, 0f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        val params = panelWindow()
        assertEquals(0, params.blurBehindRadius)
        assertEquals(0f, params.dimAmount)
    }

    @Test fun onWithBlurAtNothingAPullKeepsTheDimWithoutBlur() {
        Prefs.instantBlur = true
        Prefs.blur = 0
        val pull = Panel.pull(context)!!
        val start = panelWindow()
        assertEquals(0, start.blurBehindRadius)
        assertEquals(0f, start.dimAmount)
        assertTrue(pull.release(0f, 10_000f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        // Settled, the window takes the dim kept for no blur, as with the switch off.
        val open = panelWindow()
        assertEquals(0, open.blurBehindRadius)
        assertEquals(Backdrop.dim(false), open.dimAmount)
        (pull as OverlayPanel).remove()
    }

    @Test fun aKeptPanelReadsTheSwitchAtEachPull() {
        Prefs.instantBlur = false
        val first = Panel.pull(context)!!
        assertTrue(first.release(0f, 10_000f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        (first as OverlayPanel).remove()
        Prefs.instantBlur = true
        val second = Panel.pull(context)!!
        assertSame("The kept panel is shown again", first, second)
        assertEquals(Backdrop.radius(context), panelWindow().blurBehindRadius)
        second.release(0f, 0f)
    }

    @Test fun pickingAStyleLeavesItAlone() {
        Prefs.instantBlur = true
        Prefs.applyStyle(Appearance.Style.FROSTED)
        assertTrue(Prefs.instantBlur)
        Prefs.instantBlur = false
        assertFalse(Prefs.instantBlur)
    }
}
