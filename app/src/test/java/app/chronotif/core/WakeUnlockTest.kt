// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeUnlockTest {
    @Test
    fun anUnlockWhileTheScreenIsStillOffBringsTheViewUpAtScreenOn() {
        val w = WakeUnlock()
        w.screenOff()
        assertFalse("Nothing to show until the screen is on", w.unlocked(10_000))
        assertTrue(w.screenOn(10_300, viewShown = false))
    }

    @Test
    fun anUnlockJustAfterScreenOnBringsTheViewUp() {
        val w = WakeUnlock()
        assertFalse(w.screenOn(10_000, viewShown = false))
        assertTrue(w.unlocked(10_400))
    }

    @Test
    fun notWhenTheViewAlreadyCameUpTheUsualWay() {
        val w = WakeUnlock()
        assertFalse(w.screenOn(10_000, viewShown = true))
        assertFalse(w.unlocked(10_100))
    }

    @Test
    fun notForAnUnlockLongAfterTheWake() {
        val w = WakeUnlock()
        assertFalse(w.screenOn(10_000, viewShown = false))
        assertFalse("A PIN typed seconds later", w.unlocked(10_000 + WakeUnlock.WINDOW_MS + 1))
    }

    @Test
    fun notForAnUnlockFromBeforeTheScreenWentOff() {
        val w = WakeUnlock()
        w.unlocked(5_000)
        w.screenOff()
        assertFalse(w.screenOn(5_500, viewShown = false))
    }

    @Test
    fun onlyOnceAWake() {
        val w = WakeUnlock()
        assertTrue(w.screenOn(10_000, viewShown = false) || w.unlocked(10_100))
        assertFalse(w.unlocked(10_200))
        w.screenOff()
        w.unlocked(20_000)
        assertTrue("The next wake starts afresh", w.screenOn(20_100, viewShown = false))
    }
}
