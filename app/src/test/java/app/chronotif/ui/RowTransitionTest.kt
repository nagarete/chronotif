// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.animation.LayoutTransition
import android.animation.ValueAnimator
import android.app.Application
import android.os.Looper
import android.view.Choreographer
import android.view.View
import android.view.WindowManager
import android.view.animation.AnimationUtils
import android.widget.LinearLayout
import android.widget.ScrollView
import app.chronotif.GoodTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration
import kotlin.random.Random

/** [RowTransition] beside Android's own [LayoutTransition], frame by frame. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w400dp-h800dp-mdpi")
class RowTransitionTest {
    private var scaleBefore = 1f

    @Before fun setUp() {
        // Android keeps its animation clock's last reading, and Robolectric starts the clock again for each test.
        ReflectionHelpers.getStaticField<ThreadLocal<*>>(AnimationUtils::class.java, "sAnimationState").remove()
        // Robolectric runs animations at a scale of 0.
        scaleBefore = ValueAnimator.getDurationScale()
        animationScale(1f)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @After fun tearDown() {
        animationScale(scaleBefore)
        ShadowChoreographer.reset()
    }

    private fun animationScale(scale: Float) = ReflectionHelpers.callStaticMethod<Unit>(
        ValueAnimator::class.java, "setDurationScale", ClassParameter(Float::class.javaPrimitiveType, scale),
    )

    private class Row(val id: Int, val left: Int, val top: Int, val right: Int, val bottom: Int, val alpha: Float)

    /** A list of [ROWS] rows, 100 px each, on an 800 px screen, with the panel's nesting. */
    private inner class Fixture(transition: LayoutTransition) {
        private val context = RuntimeEnvironment.getApplication()
        private val windows = context.getSystemService(WindowManager::class.java)
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        // Without its scroll bar, as in the Panel: Robolectric would draw frames forever to fade it.
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        private var nextId = 0

        init {
            val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            column.addView(View(context), LinearLayout.LayoutParams(-1, 60))
            column.addView(rows, LinearLayout.LayoutParams(-1, -2))
            scroll.addView(column)
            repeat(ROWS) { add(it) }
            windows.addView(scroll, WindowManager.LayoutParams(400, 800, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, 0, 0))
            shadowOf(Looper.getMainLooper()).idle()
            // Robolectric leaves the app hidden, and LayoutTransition does nothing in a hidden window.
            ReflectionHelpers.callInstanceMethod<Unit>(scroll.parent, "handleAppVisibility",
                ClassParameter(Boolean::class.javaPrimitiveType, true))
            shadowOf(Looper.getMainLooper()).idle()
            rows.layoutTransition = transition.apply {
                enableTransitionType(LayoutTransition.CHANGING)
                setDuration(200)
            }
        }

        fun add(at: Int) = rows.addView(View(rows.context).apply { tag = nextId++ }, at, LinearLayout.LayoutParams(-1, 100))
        fun remove(at: Int) = rows.removeViewAt(at)
        fun size(at: Int, height: Int) {
            rows.getChildAt(at).layoutParams = LinearLayout.LayoutParams(-1, height)
        }
        fun move(from: Int, to: Int) {
            val v = rows.getChildAt(from)
            rows.removeView(v)
            rows.endViewTransition(v)
            rows.addView(v, to)
        }

        fun shown(): List<Row> = (0 until rows.childCount).map(rows::getChildAt).map {
            Row(it.tag as Int, it.left, it.top + rows.top - scroll.scrollY, it.right, it.bottom + rows.top - scroll.scrollY, it.alpha)
        }

        /** Every row where a list that never animated would have it. */
        fun assertSettled(what: String) {
            var top = 0
            for (v in (0 until rows.childCount).map(rows::getChildAt)) {
                assertEquals("$what: top of ${v.tag}", top, v.top)
                top += v.layoutParams.height
                assertEquals("$what: bottom of ${v.tag}", top, v.bottom)
                assertEquals("$what: alpha of ${v.tag}", 1f, v.alpha, 0f)
            }
            assertEquals("$what: the list's height", top, rows.height)
        }

        fun close() = windows.removeViewImmediate(scroll)
    }

    /** Runs [each] on [count] frames, 16 ms apart. Robolectric runs them all in one go. */
    private fun frames(count: Int, each: (Int) -> Unit) {
        var done = 0
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                each(done++)
                if (done < count) choreographer.postFrameCallback(this)
            }
        })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20L * count))
        assertEquals("frames run", count, done)
    }

    private fun Row.onScreen() = bottom > 0 && top < 800
    private fun Row.text() = "$id $left,$top,$right,$bottom $alpha"

    /** Runs [steps], each at a frame, on both lists and compares what shows on every frame. */
    private fun assertSameMotion(what: String, vararg steps: Pair<Int, Fixture.() -> Unit>) {
        val ours = Fixture(RowTransition())
        val androids = Fixture(LayoutTransition())
        try {
            val seen = HashSet<List<String>>()
            frames(steps.last().first + 60) { n ->
                val expected = androids.shown().filter { it.onScreen() }.map { it.text() }
                assertEquals("$what, frame $n", expected, ours.shown().filter { it.onScreen() }.map { it.text() })
                seen += expected
                steps.filter { it.first == n }.forEach { (_, change) ->
                    ours.change()
                    androids.change()
                }
            }
            assertTrue("$what animates: ${seen.size}", seen.size > 4)
            ours.assertSettled(what)
        } finally {
            ours.close()
            androids.close()
        }
    }

    @Test
    fun rowsOnScreenMoveAsAndroidsOwnTransitionMovesThem() {
        assertSameMotion("a card arrives", 0 to { add(0) })
        assertSameMotion("a card expands", 0 to { size(2, 350) })
        assertSameMotion("a card collapses, bringing rows in from below", 0 to { size(2, 900) }, 40 to { size(2, 100) })
        assertSameMotion("a card is cleared", 0 to { remove(3) })
        assertSameMotion("a card arrives above while scrolled down", 0 to { scroll.scrollTo(0, 3000) }, 2 to { add(0) })
        assertSameMotion("a row moves in from far below", 0 to { move(70, 1) })
        assertSameMotion("a row moves away to far below", 0 to { move(1, 70) })
        assertSameMotion("a stack opens", 0 to { remove(2); repeat(20) { add(2 + it) } })
        assertSameMotion("a stack closes", 0 to { repeat(20) { remove(2) }; add(2) })
        assertSameMotion("most rows clear while scrolled to the end", 0 to { scroll.scrollTo(0, 100_000) },
            2 to { repeat(ROWS - 12) { remove(4) } })
        assertSameMotion("another change halfway", 0 to { size(1, 400) }, 5 to { add(0) }, 9 to { remove(3) }, 12 to { size(0, 250) })
        assertSameMotion("a scroll halfway", 0 to { size(1, 400) }, 4 to { scroll.scrollBy(0, 300) })
    }

    @GoodTest("A far-off change left Android thinking the list was still, so a card opened just after it snapped open.")
    @Test
    fun aChangeRightAfterOneFarFromTheScreenMovesAsWithAndroidsOwnTransition() {
        assertSameMotion("a card expands after far rows trade places", 0 to { move(60, 70) }, 4 to { size(2, 350) })
        assertSameMotion("a card expands after far rows resize", 0 to { size(60, 200); size(61, 50); size(62, 50) },
            4 to { size(2, 350) })
    }

    @Test
    fun rowsFarFromTheScreenGoStraightToTheirPlace() {
        val list = Fixture(RowTransition())
        frames(5) { n ->
            if (n == 0) list.size(2, 350)
            if (n == 4) {
                assertNotEquals("A row on screen is still on its way", 650, list.rows.getChildAt(4).top)
                assertEquals("A row far below is there already", 60 * 100 + 250, list.rows.getChildAt(60).top)
            }
        }
        list.close()
    }

    @Test
    fun noRowIsLeftOutOfPlaceHoweverChangesInterruptEachOther() {
        for (seed in 1..5) {
            val random = Random(seed)
            val list = Fixture(RowTransition())
            frames(200) { n ->
                if (n >= 140 || random.nextInt(5) != 0) return@frames
                val at = random.nextInt(list.rows.childCount)
                when (random.nextInt(6)) {
                    0, 1 -> list.add(at)
                    2 -> list.remove(at)
                    3 -> list.size(at, 60 + random.nextInt(500))
                    4 -> list.move(at, random.nextInt(list.rows.childCount - 1))
                    else -> list.scroll.scrollTo(0, random.nextInt(9000))
                }
            }
            list.assertSettled("seed $seed")
            list.close()
        }
    }

    private companion object {
        const val ROWS = 80
    }
}
