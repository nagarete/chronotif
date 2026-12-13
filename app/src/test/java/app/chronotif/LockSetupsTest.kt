// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Context
import app.chronotif.core.LockClock
import app.chronotif.core.LockShortcut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Lock setups (ADR 0063): the one in use lives in the ordinary settings, the rest are copies. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LockSetupsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val sp get() = context.getSharedPreferences("chronotif", Context.MODE_PRIVATE)

    @Before fun setup() {
        sp.edit().clear().commit()
        Prefs.init(context)
    }

    @Test fun anInstallFromBeforeSetupsIsSetupOneWithItsOwnSettings() {
        Prefs.lockClockSize = 100
        Prefs.lockShortcutLeft = LockShortcut.QR_SCANNER
        val all = LockSetups.all()
        assertEquals(1, all.size)
        assertEquals(1, all[0].id)
        val look = LockLook.of(all[0])
        assertEquals(100, look.size)
        assertEquals(LockShortcut.QR_SCANNER, look.left)
        assertFalse("Nothing is written until a second setup is added", sp.contains("lock_setups"))
    }

    @Test fun aNewSetupIsACopyOfTheOneInUseAndIsPutInUse() {
        Prefs.lockClockPosition = 40
        val added = LockSetups.add()!!
        assertEquals(2, added.id)
        assertEquals(2, LockSetups.current)
        assertEquals("Nothing on the lock screen changes", 40, Prefs.lockClockPosition)
        assertEquals(listOf(1, 2), LockSetups.all().map { it.id })
    }

    @Test fun usingAnotherSetupSwapsItsLookIntoTheSettings() {
        Prefs.lockClockSize = 90
        Prefs.lockClockStyle = LockClock.Style.SERIF
        LockSetups.add()
        Prefs.lockClockSize = 60
        Prefs.lockClockStyle = LockClock.Style.THIN
        Prefs.lockPicture = true

        LockSetups.use(1)
        assertEquals(90, Prefs.lockClockSize)
        assertEquals(LockClock.Style.SERIF, Prefs.lockClockStyle)
        assertFalse("Setup 1 never had a picture", Prefs.lockPicture)

        LockSetups.use(2)
        assertEquals("Setup 2 was kept as it was left", 60, Prefs.lockClockSize)
        assertEquals(LockClock.Style.THIN, Prefs.lockClockStyle)
        assertTrue(Prefs.lockPicture)
    }

    @Test fun aKeyTheSetupNeverSetGoesBackToItsDefault() {
        LockSetups.add()
        Prefs.lockClockColour = LockClock.COLOURS.last()
        LockSetups.use(1)
        assertEquals(LockClock.COLOUR_DEFAULT, Prefs.lockClockColour)
        assertFalse(sp.contains("lock_clock_colour"))
    }

    @Test fun aShortcutsOwnKeyTravelsWithItsSetup() {
        // A kind of shortcut added later keeps what it points at under a key of its own.
        sp.edit().putString("lock_shortcut_left_action", "transcribe").commit()
        LockSetups.add()
        sp.edit().remove("lock_shortcut_left_action").commit()
        LockSetups.use(1)
        assertEquals("transcribe", sp.getString("lock_shortcut_left_action", null))
        LockSetups.use(2)
        assertNull(sp.getString("lock_shortcut_left_action", null))
    }

    @Test fun settingsOutsideTheLookStayWhenSetupsSwitch() {
        Prefs.lockDoubleTapSleep = false
        LockSetups.add()
        Prefs.lockDoubleTapSleep = true
        LockSetups.use(1)
        assertTrue("Double-tap to sleep isn't part of a setup", Prefs.lockDoubleTapSleep)
    }

    @Test fun removingTheOneInUsePutsTheOneBeforeItInUse() {
        Prefs.lockClockSize = 70
        LockSetups.add()
        Prefs.lockClockSize = 110
        LockSetups.add()
        Prefs.lockClockSize = 80
        LockSetups.remove(3)
        assertEquals(2, LockSetups.current)
        assertEquals(110, Prefs.lockClockSize)
        assertEquals(listOf(1, 2), LockSetups.all().map { it.id })
        LockSetups.remove(1)
        assertEquals(listOf(2), LockSetups.all().map { it.id })
        LockSetups.remove(2)
        assertEquals("The last one stays", listOf(2), LockSetups.all().map { it.id })
    }

    @Test fun everyKindOfValueSurvivesBeingSaved() {
        val s = LockSetups.Setup(4, mapOf("lock_show_time" to false, "lock_clock_size" to 77, "lock_clock_style" to "mono",
            "lock_shortcut_x_long" to 5L, "lock_shortcut_x_float" to 0.5f))
        val back = LockSetups.decode(LockSetups.encode(listOf(s))).single()
        assertEquals(s.id, back.id)
        assertEquals(s.look, back.look)
    }

    @Test fun anUnreadableListIsTreatedAsNone() {
        assertTrue(LockSetups.decode("{not json").isEmpty())
    }
}
