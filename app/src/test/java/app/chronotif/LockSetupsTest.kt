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
        val added = LockSetups.add(context)!!
        assertEquals(2, added.id)
        assertEquals(2, LockSetups.current)
        assertEquals("Nothing on the lock screen changes", 40, Prefs.lockClockPosition)
        assertEquals(listOf(1, 2), LockSetups.all().map { it.id })
    }

    @Test fun usingAnotherSetupSwapsItsLookIntoTheSettings() {
        Prefs.lockClockSize = 90
        Prefs.lockClockStyle = LockClock.Style.SERIF
        LockSetups.add(context)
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
        LockSetups.add(context)
        Prefs.lockClockColour = LockClock.COLOURS.last()
        LockSetups.use(1)
        assertEquals(LockClock.COLOUR_DEFAULT, Prefs.lockClockColour)
        assertFalse(sp.contains("lock_clock_colour"))
    }

    @Test fun aShortcutsOwnKeyTravelsWithItsSetup() {
        // A kind of shortcut added later keeps what it points at under a key of its own.
        sp.edit().putString("lock_shortcut_left_action", "transcribe").commit()
        LockSetups.add(context)
        sp.edit().remove("lock_shortcut_left_action").commit()
        LockSetups.use(1)
        assertEquals("transcribe", sp.getString("lock_shortcut_left_action", null))
        LockSetups.use(2)
        assertNull(sp.getString("lock_shortcut_left_action", null))
    }

    @Test fun eachSetupKeepsItsOwnShortcutsVideoCameraIncluded() {
        Prefs.lockShortcutRight = LockShortcut.CAMERA_VIDEO
        LockSetups.add(context)
        Prefs.lockShortcutRight = LockShortcut.APP
        Prefs.lockShortcutRightApp = "com.example.music|0"
        LockSetups.use(1)
        assertEquals(LockShortcut.CAMERA_VIDEO, Prefs.lockShortcutRight)
        assertNull("Setup 1 never picked an app", Prefs.lockShortcutRightApp)
        assertEquals(LockShortcut.CAMERA_VIDEO, LockLook.inUse().right)
        LockSetups.use(2)
        assertEquals(LockShortcut.APP, Prefs.lockShortcutRight)
        assertEquals("com.example.music|0", Prefs.lockShortcutRightApp)
        assertEquals(LockShortcut.CAMERA_VIDEO, LockLook.of(LockSetups.all().first { it.id == 1 }).right)
    }

    @Test fun eachSetupKeepsItsOwnCustomActionCorner() {
        Prefs.lockShortcutLeft = LockShortcut.ACTION
        Prefs.lockShortcutLeftAction = "transcribe-video"
        LockSetups.add(context)
        Prefs.lockShortcutLeft = LockShortcut.FLASHLIGHT
        Prefs.lockShortcutLeftAction = null
        LockSetups.use(1)
        assertEquals(LockShortcut.ACTION, Prefs.lockShortcutLeft)
        assertEquals("transcribe-video", Prefs.lockShortcutLeftAction)
        assertEquals("transcribe-video", LockLook.inUse().leftAction)
        LockSetups.use(2)
        assertEquals(LockShortcut.FLASHLIGHT, Prefs.lockShortcutLeft)
        assertNull("Setup 2 dropped the action", Prefs.lockShortcutLeftAction)
        val saved = LockLook.of(LockSetups.all().first { it.id == 1 })
        assertEquals(LockShortcut.ACTION, saved.left)
        assertEquals("transcribe-video", saved.leftAction)
    }

    @Test fun settingsOutsideTheLookStayWhenSetupsSwitch() {
        Prefs.lockDoubleTapSleep = false
        LockSetups.add(context)
        Prefs.lockDoubleTapSleep = true
        LockSetups.use(1)
        assertTrue("Double-tap to sleep isn't part of a setup", Prefs.lockDoubleTapSleep)
    }

    @Test fun removingTheOneInUsePutsTheOneBeforeItInUse() {
        Prefs.lockClockSize = 70
        LockSetups.add(context)
        Prefs.lockClockSize = 110
        LockSetups.add(context)
        Prefs.lockClockSize = 80
        LockSetups.remove(context, 3)
        assertEquals(2, LockSetups.current)
        assertEquals(110, Prefs.lockClockSize)
        assertEquals(listOf(1, 2), LockSetups.all().map { it.id })
        LockSetups.remove(context, 1)
        assertEquals(listOf(2), LockSetups.all().map { it.id })
        LockSetups.remove(context, 2)
        assertEquals("The last one stays", listOf(2), LockSetups.all().map { it.id })
    }

    @Test fun longAndFloatKeysSurviveASwitchAndBack() {
        // A later kind of shortcut may keep a number of its own; it comes back with the same type.
        sp.edit().putLong("lock_shortcut_left_since", 1_700_000_000_000L).putFloat("lock_shortcut_left_scale", 0.75f).commit()
        LockSetups.add(context)
        sp.edit().remove("lock_shortcut_left_since").remove("lock_shortcut_left_scale").commit()
        LockSetups.use(1)
        assertEquals(1_700_000_000_000L, sp.getLong("lock_shortcut_left_since", 0L))
        assertEquals(0.75f, sp.getFloat("lock_shortcut_left_scale", 0f), 0f)
        LockSetups.use(2)
        assertFalse(sp.contains("lock_shortcut_left_since"))
        LockSetups.use(1)
        assertEquals(1_700_000_000_000L, sp.getLong("lock_shortcut_left_since", 0L))
    }

    @Test fun removingASetupDeletesItsPicture() {
        LockSetups.add(context)
        val f = LockPicture.file(context, 2)
        f.writeBytes(byteArrayOf(1, 2, 3))
        LockSetups.remove(context, 2)
        idleLane { !f.exists() }
        assertFalse("Its picture went with it", f.exists())
    }

    @Test fun aCopiedSetupShowsItsPictureOnlyOnceTheCopyIsWritten() {
        Prefs.lockPicture = true
        LockPicture.file(context, 1).writeBytes(byteArrayOf(1, 2, 3))
        LockSetups.add(context)
        assertFalse("No picture to point at yet", Prefs.lockPicture)
        idleLane { Prefs.lockPicture }
        assertTrue(LockPicture.file(context, 2).exists())
        assertTrue("Turned on once copied", Prefs.lockPicture)
    }

    /** Runs the main looper until [done], while the picture lane works. */
    private fun idleLane(done: () -> Boolean) {
        repeat(200) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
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
