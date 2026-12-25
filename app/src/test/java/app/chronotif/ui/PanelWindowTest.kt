// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import java.time.Duration
import app.chronotif.Prefs
import app.chronotif.core.Appearance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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

/** The Panel's overlay is a Window that blurs its own surface (ADR 0074). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PanelWindowTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val looper get() = shadowOf(Looper.getMainLooper())

    @Before fun setup() {
        Prefs.init(context)
        ShadowSettings.setCanDrawOverlays(true)
        WindowBlur.on(context)
    }

    @After fun tearDown() {
        looper.idleFor(Duration.ofSeconds(2))
        Panel.reset()
        WindowBlur.off()
        ShadowSettings.setCanDrawOverlays(false)
        Prefs.blur = 50
    }

    private fun root(): ViewGroup {
        val wm = context.getSystemService(WindowManager::class.java)
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views
            .last { (it.layoutParams as? WindowManager.LayoutParams)?.title == "Chronotif panel" } as ViewGroup
    }

    private fun params() = root().layoutParams as WindowManager.LayoutParams

    private fun panel(): PanelView = find(root())!!

    private fun find(v: View): PanelView? = when (v) {
        is PanelView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
        else -> null
    }

    @Test fun theBlurIsTheWindowsOwnNotTheLayerOtherWindowsDimWith() {
        Panel.open(context)
        assertEquals("Set before the window's first frame", Backdrop.radius(context), WindowBlur.radius(root()))
        assertEquals(0, params().flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        assertEquals(0, params().blurBehindRadius)
        looper.idleFor(Duration.ofSeconds(1))
        assertEquals(Backdrop.radius(context), WindowBlur.radius(root()))
    }

    @Test fun overABlurThePanelDimsItselfAndTheWindowOnlyCountsAsDimming() {
        for (style in listOf(Appearance.Style.CLASSIC, Appearance.Style.SOFT)) {
            Prefs.applyStyle(style)
            Panel.drop()
            Panel.open(context)
            assertEquals(0f, panel().dimShown)
            looper.idleFor(Duration.ofSeconds(1))
            assertEquals(1f, panel().pullProgress)
            assertEquals(1f, panel().dimShown)
            // The flag alone gives the system bars light icons.
            assertTrue(params().flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0)
            assertEquals(0f, params().dimAmount)
            Panel.reset()
        }
    }

    @Test fun withoutABlurTheWindowDimsAtOnce() {
        Prefs.blur = 0
        Panel.open(context)
        assertEquals(0, WindowBlur.radius(root()))
        assertEquals(Backdrop.dim(false), params().dimAmount)
    }

    @Test fun keptItHidesAndTheNextOpenBlursTheSameWindow() {
        Panel.open(context)
        val first = root()
        looper.idleFor(Duration.ofSeconds(1))
        panel().close()
        looper.idleFor(Duration.ofSeconds(1))
        assertEquals("No surface while hidden (ADR 0009)", View.INVISIBLE, first.visibility)
        val hidden = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        assertEquals(hidden, params().flags and hidden)
        assertTrue(WindowBlur.radius(first) < Backdrop.radius(context))
        Panel.open(context)
        assertSame(first, root())
        assertEquals(View.VISIBLE, first.visibility)
        assertEquals(0, params().flags and hidden)
        assertEquals(Backdrop.radius(context), WindowBlur.radius(first))
    }

    @Test fun aPanelOpenWhileItsLookChangesIsBuiltAgainForTheNextOpen() {
        Panel.open(context)
        val first = panel()
        // What a change of theme, font size or language does.
        Panel.drop()
        assertFalse("It stays up", first.isClosing)
        first.close()
        looper.idleFor(Duration.ofSeconds(1))
        Panel.open(context)
        assertNotSame(first, panel())
    }

    @Test fun losingFocusClosesIt() {
        Panel.open(context)
        looper.idleFor(Duration.ofSeconds(1))
        root().dispatchWindowFocusChanged(true)
        root().dispatchWindowFocusChanged(false)
        assertEquals(View.INVISIBLE, root().visibility)
    }

    @Test fun aBackKeyClosesSearchBeforeThePanel() {
        Panel.open(context)
        looper.idleFor(Duration.ofSeconds(1))
        root().dispatchWindowFocusChanged(true)
        val host = object : NotifList.Host {
            override val context = panel().context
            override fun launched() = Unit
            override fun guarded(action: () -> Unit) = action()
        }
        val search = SearchOverlay.show(panel(), host)!!
        looper.idleFor(Duration.ofMillis(300))
        fun back() = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)
            .forEach { root().dispatchKeyEvent(KeyEvent(it, KeyEvent.KEYCODE_BACK)) }
        back()
        looper.idleFor(Duration.ofMillis(300))
        assertFalse(search.isAttachedToWindow)
        assertFalse(panel().isClosing)
        back()
        assertTrue(panel().isClosing)
    }

    @Test fun aSearchLeftOpenDoesNotComeBackWithTheNextOpen() {
        Panel.open(context)
        looper.idleFor(Duration.ofSeconds(1))
        root().dispatchWindowFocusChanged(true)
        val view = panel()
        val search = SearchOverlay.show(view, object : NotifList.Host {
            override val context = view.context
            override fun launched() = Unit
            override fun guarded(action: () -> Unit) = action()
        })!!
        root().dispatchWindowFocusChanged(false)
        assertFalse(search.isAttachedToWindow)
        assertSame("The kept panel keeps its cards", view, panel())
    }

    @Test fun theSystemBarsAreNotPaintedOver() {
        Panel.open(context)
        assertTrue(params().flags and WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS != 0)
        assertEquals(0, params().fitInsetsTypes)
        assertEquals(context.getString(app.chronotif.R.string.tile_label), root().accessibilityPaneTitle)
    }
}
