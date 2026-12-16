// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.animation.ValueAnimator
import android.os.Looper
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AnimationUtils
import app.chronotif.Prefs
import java.time.Duration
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
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.shadows.ShadowWindowManagerImpl

/**
 * Without a blur, a settled pull hands its dim from the panel to the window as a cross-fade, so
 * the screen behind never blinks brighter or darker.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PullDimHandoverTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private var scaleBefore = 1f

    @Before fun setup() {
        Prefs.init(context)
        ShadowSettings.setCanDrawOverlays(true)
        // Android keeps the animation clock's last reading per thread, and Robolectric keeps that
        // between tests while it starts the clock again: an earlier test's later reading would set
        // the handover's start in the future, so its time never moves. A phone's clock only goes on.
        ReflectionHelpers.getStaticField<ThreadLocal<*>>(AnimationUtils::class.java, "sAnimationState").remove()
        scaleBefore = ValueAnimator.getDurationScale()
        durationScale(1f)
        // Frames 16 ms apart, as on a 60 Hz screen.
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        // Robolectric offers no cross-window blur, as at Blur 0 or under Battery saver.
        assertFalse(Backdrop.blurs(context))
    }

    @After fun tearDown() {
        Panel.reset()
        ShadowSettings.setCanDrawOverlays(false)
        durationScale(scaleBefore)
        ShadowChoreographer.reset()
    }

    /** Android's animator duration scale, which Developer options sets on a phone. */
    private fun durationScale(scale: Float) = ReflectionHelpers.callStaticMethod<Unit>(
        ValueAnimator::class.java, "setDurationScale", ClassParameter(Float::class.javaPrimitiveType, scale),
    )

    private fun root(): ViewGroup {
        val wm = context.getSystemService(WindowManager::class.java)
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views
            .last { (it.layoutParams as? WindowManager.LayoutParams)?.title == "Chronotif panel" } as ViewGroup
    }

    private fun panelIn(v: View): PanelView? = when (v) {
        is PanelView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { panelIn(v.getChildAt(it)) }
        else -> null
    }

    /** Opens a pull with a flick and returns each frame's window dim and panel dim. */
    private fun openPull(): List<Pair<Float, Float>> {
        val pull = Panel.pull(context)!!
        val root = root()
        val panel = panelIn(root)!!
        val params = root.layoutParams as WindowManager.LayoutParams
        // Robolectric runs every frame in one go, so each frame is looked at as it's drawn.
        val frames = mutableListOf<Pair<Float, Float>>()
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                frames += params.dimAmount to panel.dimShown
                if (frames.size < 150) choreographer.postFrameCallback(this)
            }
        })
        assertTrue(pull.release(0f, 10_000f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertTrue("The pull dims through the panel first", frames.any { it.first == 0f && it.second > 0f })
        return frames
    }

    /** Checks the handover in [frames] and returns the window dims it sent, in order. */
    private fun handover(frames: List<Pair<Float, Float>>, d: Float): List<Float> {
        val handover = frames.filter { it.first > 0f }
        for ((w, s) in handover) {
            assertEquals("window dim $w, panel's $s", d, 1 - (1 - w) * (1 - d * s), 0.01f)
        }
        // It ends with the whole dim on the window. (The panel later closes on its own, as a
        // window that never gets focus does.)
        val (w, s) = handover.last()
        assertEquals(d, w, 1e-5f)
        assertEquals(0f, s, 0f)
        return handover.map { it.first }.distinct()
    }

    /** The largest jump in what shows behind from one window dim to the next, as a ratio. */
    private fun largestJump(steps: List<Float>) =
        (listOf(0f) + steps).zipWithNext { a, b -> (1 - a) / (1 - b) }.max()

    @Test fun theScreenStaysAsDarkWhileTheDimMovesToTheWindow() {
        val d = Backdrop.dim(false)
        val steps = handover(openPull(), d)
        // 160 ms in steps 32 ms apart, with no step that sends what the window already has.
        assertEquals("$steps", 5, steps.size)
        // Even in brightness: each step is (1 − d)^(1/5), about 1.46 at 85%. Even in the dim
        // instead, the last step would be over 2.
        assertTrue("$steps", largestJump(steps) < 1.5f)
    }

    @Test fun withAnimationsOffItStillTakesAFewSteps() {
        durationScale(0f)
        val d = Backdrop.dim(false)
        val steps = handover(openPull(), d)
        assertEquals("$steps", 3, steps.size)
        assertTrue("$steps", largestJump(steps) < 1.9f)
    }
}
