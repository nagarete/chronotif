// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import app.chronotif.GoodTest
import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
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

/** Instant blur gives a status-bar pull its blur from the start (ADR 0053). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class InstantBlurTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        Prefs.init(context)
        ShadowSettings.setCanDrawOverlays(true)
        WindowBlur.on(context)
    }

    @After fun tearDown() {
        // Each test lets its pull go short: once it has slid back, the next pull can start.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        Panel.reset()
        // These outlive the test in Robolectric's sandbox, and other tests expect none of them.
        WindowBlur.off()
        ShadowSettings.setCanDrawOverlays(false)
        Prefs.instantBlur = false
    }

    private fun panelRoot(): View {
        shadowOf(Looper.getMainLooper()).idle()
        val wm = context.getSystemService(WindowManager::class.java)
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views
            .last { (it.layoutParams as? WindowManager.LayoutParams)?.title == "Chronotif panel" }
    }

    private fun panelWindow() = panelRoot().layoutParams as WindowManager.LayoutParams

    /** The blur the window draws behind itself (ADR 0074). */
    private fun blurShown() = WindowBlur.radius(panelRoot())

    @Test fun offAPullStartsWithNoBlur() {
        Prefs.instantBlur = false
        val pull = Panel.pull(context)
        assertTrue(pull != null)
        assertEquals(0, blurShown())
        pull!!.release(0f, 0f)
    }

    @Test fun onAPullStartsWithTheFullBlurAndNoWindowDim() {
        Prefs.instantBlur = true
        val pull = Panel.pull(context)!!
        val params = panelWindow()
        assertEquals(Backdrop.radius(context), blurShown())
        // The panel's own dim follows the finger.
        assertEquals(0f, params.dimAmount)
        pull.move(10f)
        assertEquals(Backdrop.radius(context), blurShown())
        pull.release(0f, 0f)
    }

    @Test fun eitherWayAnOpenedPullEndsFullyBlurred() {
        for (instant in listOf(false, true)) {
            Prefs.instantBlur = instant
            val pull = Panel.pull(context)!!
            // A flick opens it.
            assertTrue(pull.release(0f, 10_000f))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertEquals("instant=$instant", Backdrop.radius(context), blurShown())
            (pull as OverlayPanel).remove()
        }
    }

    @Test fun onAPullLetGoShortLosesItsBlurOnceItHasSlidAway() {
        Prefs.instantBlur = true
        val pull = Panel.pull(context)!!
        assertFalse(pull.release(0f, 0f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        val params = panelWindow()
        // Hidden, with no surface to show the pixel of blur it's left with (ADR 0074).
        assertEquals(View.INVISIBLE, panelRoot().visibility)
        assertTrue(blurShown() <= 1)
        assertEquals(0f, params.dimAmount)
    }

    @GoodTest("the dim behind the Panel vanishing when blur is at nothing")
    @Test fun onWithBlurAtNothingAPullKeepsTheDimWithoutBlur() {
        Prefs.instantBlur = true
        Prefs.blur = 0
        val pull = Panel.pull(context)!!
        val start = panelWindow()
        assertEquals(0, blurShown())
        assertEquals(0f, start.dimAmount)
        assertTrue(pull.release(0f, 10_000f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        // Settled, the window takes the dim kept for no blur, as with the switch off.
        val open = panelWindow()
        assertEquals(0, blurShown())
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
        assertEquals(Backdrop.radius(context), blurShown())
        second.release(0f, 0f)
    }

    @Test fun pickingAStyleLeavesItAlone() {
        Prefs.instantBlur = true
        Prefs.applyStyle(Appearance.Style.FROSTED)
        assertTrue(Prefs.instantBlur)
    }
}
