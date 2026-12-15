// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import java.time.Duration
import app.chronotif.Prefs
import app.chronotif.core.Appearance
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
    private val realFirstSent = PanelFrames.whenFirstSent

    /** Robolectric sends no frames: each open's first-frame callback waits here until [send]. */
    private val sent = mutableListOf<Runnable>()

    @Before fun setup() {
        Prefs.init(context)
        ShadowSettings.setCanDrawOverlays(true)
        // As in InstantBlurTest: Robolectric has no compositor to say it blurs.
        Backdrop.offered(context)
        crossWindowBlur(true)
        assertTrue(Backdrop.blurs(context))
        PanelFrames.whenFirstSent = { _, action -> sent += action }
    }

    private fun crossWindowBlur(on: Boolean) {
        val listeners = Class.forName("android.view.CrossWindowBlurListeners").getMethod("getInstance").invoke(null)
        ReflectionHelpers.setField(listeners, "mCrossWindowBlurEnabled", on)
    }

    @After fun tearDown() {
        looper.idleFor(Duration.ofSeconds(2))
        Panel.reset()
        PanelFrames.whenFirstSent = realFirstSent
        crossWindowBlur(false)
        ShadowSettings.setCanDrawOverlays(false)
        Prefs.instantBlur = false
        Prefs.blur = 50
    }

    /** The window sends its first frame now. */
    private fun send() {
        val pending = sent.toList()
        sent.clear()
        pending.forEach { it.run() }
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
        looper.idleFor(Duration.ofMillis(20))
        val view = panelView()
        assertTrue(view.waitingForBlur)
        assertEquals(0f, view.pullProgress)
        // The window blurs over a dim too faint to see, so Android's fade of the dim, with the blur
        // at its end, takes 2 ms. The panel's own dim does the dimming.
        assertEquals(Backdrop.radius(context), panelWindow().blurBehindRadius)
        assertEquals(Backdrop.BLUR_DIM, panelWindow().dimAmount)
        assertEquals(0f, view.dimShown)
        send()
        // A frame after the first is sent, the blur may not be there yet.
        looper.idleFor(Duration.ofMillis(17))
        assertTrue(view.waitingForBlur)
        looper.idleFor(Duration.ofMillis(100))
        assertFalse(view.waitingForBlur)
        looper.idleFor(Duration.ofSeconds(1))
        assertEquals(1f, view.pullProgress)
        // The panel's own dim came in as it slid.
        assertEquals(1f, view.dimShown)
        assertEquals(Backdrop.BLUR_DIM, panelWindow().dimAmount)
    }

    @Test fun theWaitTakesAtLeastItsShortestTimeEvenWithFastFrames() {
        Panel.open(context)
        looper.idleFor(Duration.ofMillis(20))
        val view = panelView()
        send()
        val sentAt = SystemClock.uptimeMillis()
        while (view.waitingForBlur) looper.idleFor(Duration.ofMillis(1))
        assertTrue(SystemClock.uptimeMillis() - sentAt >= 50)
    }

    @Test fun withoutTheFirstFrameItStillShowsInTheEnd() {
        Panel.open(context)
        looper.idleFor(Duration.ofMillis(400))
        assertTrue(panelView().waitingForBlur)
        looper.idleFor(Duration.ofMillis(200))
        assertFalse(panelView().waitingForBlur)
    }

    @Test fun whileItWaitsNothingTakesTouchesOrReachesTalkBack() {
        Panel.open(context)
        looper.idleFor(Duration.ofMillis(20))
        val root = panelRoot()
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, root.importantForAccessibility)
        val now = SystemClock.uptimeMillis()
        val tap = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 500f, 2000f, 0)
        root.dispatchTouchEvent(tap)
        tap.recycle()
        // A tap on the dim would have closed it.
        assertFalse(panelView().isClosing)
        send()
        looper.idleFor(Duration.ofMillis(200))
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, root.importantForAccessibility)
    }

    @Test fun closedWhileItWaitsItNeverSlidesIn() {
        Panel.open(context)
        looper.idleFor(Duration.ofMillis(20))
        val panel = panelView()
        panel.close()
        looper.idleFor(Duration.ofSeconds(1))
        // The first frame comes after the close: nothing reopens.
        send()
        looper.idleFor(Duration.ofSeconds(1))
        assertEquals(0f, panel.pullProgress)
    }

    @Test fun aQuickReopenWaitsForItsOwnFirstFrame() {
        Panel.open(context)
        looper.idleFor(Duration.ofMillis(20))
        val first = sent.toList()
        sent.clear()
        panelView().close()
        looper.idleFor(Duration.ofSeconds(1))
        Panel.open(context)
        looper.idleFor(Duration.ofMillis(20))
        // The first open's late callback mustn't reveal the second.
        first.forEach { it.run() }
        looper.idleFor(Duration.ofMillis(200))
        assertTrue(panelView().waitingForBlur)
        send()
        looper.idleFor(Duration.ofMillis(200))
        assertFalse(panelView().waitingForBlur)
    }

    @Test fun anInstantBlurPullFollowsTheFingerOutOfSightThenShowsWhereItIs() {
        Prefs.instantBlur = true
        val pull = Panel.pull(context)!!
        looper.idleFor(Duration.ofMillis(20))
        val view = panelView()
        pull.move(10_000f)
        assertTrue(view.waitingForBlur)
        assertEquals(1f, view.pullProgress)
        send()
        looper.idleFor(Duration.ofMillis(200))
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

    @Test fun aStyleWithNoDimStillBlursOverTheFaintWindowDim() {
        // Soft: the strongest blur with no dim. A blur over a window dim of nothing came in seconds
        // late on a Pixel 7 on Android 17 (ADR 0070).
        Prefs.applyStyle(Appearance.Style.SOFT)
        Panel.open(context)
        looper.idleFor(Duration.ofMillis(20))
        assertEquals(Backdrop.radius(context), panelWindow().blurBehindRadius)
        assertEquals(Backdrop.BLUR_DIM, panelWindow().dimAmount)
        send()
        looper.idleFor(Duration.ofSeconds(1))
        assertEquals(Backdrop.BLUR_DIM, panelWindow().dimAmount)
        // Closed and hidden, the window neither blurs nor dims.
        panelView().close()
        looper.idleFor(Duration.ofSeconds(2))
        assertEquals(0, panelWindow().blurBehindRadius)
        assertEquals(0f, panelWindow().dimAmount)
    }
}
