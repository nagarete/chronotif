// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Context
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

/**
 * New installs get 0.2.7's and 0.3.3's defaults, a faint edge handle among them; an install from
 * before keeps the ones it had (ADR 0015, ADR 0024, ADR 0084, ADR 0107).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NewInstallDefaultsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val saved get() = context.getSharedPreferences("chronotif", Context.MODE_PRIVATE)

    @Before
    fun clear() {
        saved.edit().clear().commit()
    }

    private fun updatedFromAnOlderVersion() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).apply {
            firstInstallTime = 1_000L
            lastUpdateTime = 2_000L
        }
    }

    @Test
    fun aNewInstallTapsTheHandleForSearchAndHoldsItOnlyToMoveIt() {
        Prefs.init(context)
        assertEquals(app.chronotif.core.HandleAction.SEARCH, Prefs.handleAction(app.chronotif.core.HandleGesture.TAP))
        assertEquals(app.chronotif.core.HandleAction.NONE, Prefs.handleAction(app.chronotif.core.HandleGesture.HOLD))
        assertEquals(app.chronotif.core.HandleAction.PANEL, Prefs.handleAction(app.chronotif.core.HandleGesture.SWIPE_DOWN))
        assertEquals(app.chronotif.core.HandleAction.SEARCH, Prefs.handleAction(app.chronotif.core.HandleGesture.SWIPE_INWARD))
        assertEquals(app.chronotif.core.HandleAction.NONE, Prefs.handleAction(app.chronotif.core.HandleGesture.DOUBLE_TAP))
        assertEquals(app.chronotif.core.HandleAction.NONE, Prefs.handleAction(app.chronotif.core.HandleGesture.SWIPE_UP))
        // A second start, now with settings saved, doesn't take it for an old install.
        Prefs.init(context)
        assertEquals(app.chronotif.core.HandleAction.SEARCH, Prefs.handleAction(app.chronotif.core.HandleGesture.TAP))
        assertEquals(app.chronotif.core.HandleAction.NONE, Prefs.handleAction(app.chronotif.core.HandleGesture.HOLD))
        assertEquals("And keeps 0.2.7's defaults too", Prefs.LOCK_ALWAYS, Prefs.lockMode)
    }

    @Test
    fun anUpdatedInstallKeepsItsHandleGesturesExceptThoseItPicked() {
        updatedFromAnOlderVersion()
        saved.edit().putString("handle_gesture_hold", "sleep").commit()
        Prefs.init(context)
        assertEquals(app.chronotif.core.HandleAction.PANEL, Prefs.handleAction(app.chronotif.core.HandleGesture.TAP))
        assertEquals(app.chronotif.core.HandleAction.PANEL, Prefs.handleAction(app.chronotif.core.HandleGesture.SWIPE_INWARD))
        assertEquals("Its own pick stays", app.chronotif.core.HandleAction.SLEEP, Prefs.handleAction(app.chronotif.core.HandleGesture.HOLD))
    }

    @Test
    fun anUpdatedInstallThatNeverSetHoldKeepsSleep() {
        updatedFromAnOlderVersion()
        // Installed after 0.3.3, so its other defaults are settled already.
        saved.edit().putBoolean("defaults_0_3_3", true).commit()
        Prefs.init(context)
        assertEquals(app.chronotif.core.HandleAction.SLEEP, Prefs.handleAction(app.chronotif.core.HandleGesture.HOLD))
        assertEquals(app.chronotif.core.HandleAction.SEARCH, Prefs.handleAction(app.chronotif.core.HandleGesture.TAP))
    }

    @Test
    fun anInstallFromBefore033KeepsSearchOnHold() {
        updatedFromAnOlderVersion()
        Prefs.init(context)
        assertEquals(app.chronotif.core.HandleAction.SEARCH, Prefs.handleAction(app.chronotif.core.HandleGesture.HOLD))
    }

    @Test
    fun aNewInstallsHandleStartsFaint() {
        Prefs.init(context)
        assertEquals(25, Prefs.handleOpacity)
        Prefs.init(context)
        assertEquals("A second start doesn't take it for an old install", 25, Prefs.handleOpacity)
    }

    @Test
    fun anUpdatedInstallsHandleStaysAtFullStrengthUntilTheSliderMoves() {
        updatedFromAnOlderVersion()
        Prefs.init(context)
        assertEquals(100, Prefs.handleOpacity)
        Prefs.handleOpacity = 40
        Prefs.init(context)
        assertEquals(40, Prefs.handleOpacity)
    }

    @Test
    fun theCountKeepsItsUsualSizeUntilTheSliderMoves() {
        Prefs.init(context)
        assertEquals(100, Prefs.handleCountSize)
        Prefs.handleCountSize = 500
        assertEquals("Held to the slider's range", 160, Prefs.handleCountSize)
        Prefs.handleCountSize = 10
        assertEquals(80, Prefs.handleCountSize)
    }

    @Test
    fun subtleWithCountBecomesSubtleCountingNew() {
        // Saved before ADR 0045, when the count was a third style.
        saved.edit().putInt("handle_look", 2).commit()
        Prefs.init(context)
        assertEquals(Prefs.LOOK_FROSTED, Prefs.handleLook)
        assertEquals(Prefs.COUNT_NEW, Prefs.handleCount)
        // Bold with count is now possible, and stays as picked.
        Prefs.handleLook = Prefs.LOOK_SOLID
        Prefs.init(context)
        assertEquals(Prefs.LOOK_SOLID, Prefs.handleLook)
        assertEquals(Prefs.COUNT_NEW, Prefs.handleCount)
    }

    @Test
    fun theShowCountSwitchBecomesCountNewOrOff() {
        // Saved before ADR 0055, when Show count was a switch.
        saved.edit().putBoolean("handle_count", true).commit()
        Prefs.init(context)
        assertEquals(Prefs.COUNT_NEW, Prefs.handleCount)
        assertFalse("The switch's value is gone once carried over", saved.contains("handle_count"))
        Prefs.handleCount = Prefs.COUNT_ALL
        Prefs.init(context)
        assertEquals("A later start keeps what was picked", Prefs.COUNT_ALL, Prefs.handleCount)

        saved.edit().clear().putBoolean("handle_count", false).commit()
        Prefs.init(context)
        assertEquals(Prefs.COUNT_OFF, Prefs.handleCount)
    }

    @Test
    fun handleOpacityStaysWithinItsRange() {
        Prefs.init(context)
        Prefs.handleOpacity = 3
        assertEquals(Prefs.HANDLE_OPACITY_MIN, Prefs.handleOpacity)
        Prefs.handleOpacity = 140
        assertEquals(Prefs.HANDLE_OPACITY_MAX, Prefs.handleOpacity)
    }

    @Test
    fun anUpdatedInstallKeepsTheDefaultsItHad() {
        updatedFromAnOlderVersion()
        Prefs.init(context)
        assertEquals(Prefs.LOCK_WHEN_NEW, Prefs.lockMode)
        assertFalse("Currency rates were opt-in before", Prefs.currencyRates)
    }

    @Test
    fun anInstallWithSettingsSavedCountsAsOldEvenWithoutAnUpdate() {
        // A restored backup, say: settings exist before the first start.
        saved.edit().putLong("last_check", 5_000L).commit()
        Prefs.init(context)
        assertEquals(Prefs.LOCK_WHEN_NEW, Prefs.lockMode)
        assertFalse(Prefs.currencyRates)
    }

    @Test
    fun whatTheUserPickedIsKeptAndTheOldDefaultsAreWrittenOnlyOnce() {
        updatedFromAnOlderVersion()
        saved.edit().putInt("lock_mode", Prefs.LOCK_ALWAYS).putBoolean("currency_rates", true).commit()
        Prefs.init(context)
        assertEquals(Prefs.LOCK_ALWAYS, Prefs.lockMode)
        assertTrue(Prefs.currencyRates)

        Prefs.lockMode = Prefs.LOCK_OFF
        saved.edit().remove("currency_rates").commit()
        Prefs.init(context)
        assertEquals(Prefs.LOCK_OFF, Prefs.lockMode)
        assertTrue("Once settled, a missing value takes the new default", Prefs.currencyRates)
    }

    @Test
    fun aNewInstallIsBlueWithTheButtonHandle() {
        Prefs.init(context)
        assertEquals(app.chronotif.core.Appearance.Accent.BLUE, Prefs.accent)
        assertEquals(Prefs.SHAPE_BUTTON, Prefs.handleShape)
        Prefs.init(context)
        assertEquals("A second start doesn't take it for an old install", app.chronotif.core.Appearance.Accent.BLUE, Prefs.accent)
        assertEquals(Prefs.SHAPE_BUTTON, Prefs.handleShape)
    }

    @Test
    fun anUpdatedInstallKeepsItsAccentAndShapeExceptThoseItPicked() {
        updatedFromAnOlderVersion()
        saved.edit().putInt("handle_shape", Prefs.SHAPE_CIRCLE).commit()
        Prefs.init(context)
        assertEquals(app.chronotif.core.Appearance.Accent.WALLPAPER, Prefs.accent)
        assertEquals("Its own pick stays", Prefs.SHAPE_CIRCLE, Prefs.handleShape)

        saved.edit().clear().commit()
        updatedFromAnOlderVersion()
        Prefs.init(context)
        assertEquals(Prefs.SHAPE_HALF_SMALL, Prefs.handleShape)
    }
}
