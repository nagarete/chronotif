// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import kotlin.math.abs

/**
 * Tells when face or fingerprint opened the phone as the screen woke, so the lock-screen view can
 * come up after the unlock when it had no chance to come up before it (ADR 0047). HyperOS's face
 * unlock usually finishes while the screen is still off: the unlock broadcast can arrive before or
 * just after the screen-on one, and the keyguard is gone before Chronotif decides. Android doesn't
 * say how the phone was opened, so "as it woke" is the unlock and the screen-on falling within
 * [WINDOW_MS] of each other, in either order. No PIN or pattern is typed that fast, and an unlock
 * long after the wake falls outside it. Times are elapsed-realtime milliseconds.
 */
class WakeUnlock {
    private var screenOnAt = NONE
    private var unlockedAt = NONE
    private var shown = false

    /** The screen went off: the next wake starts afresh. */
    fun screenOff() {
        screenOnAt = NONE
        unlockedAt = NONE
        shown = false
    }

    /**
     * The screen came on; [viewShown] says the usual path brought the lock-screen view up.
     * True when the phone was already opened as it woke and the view should come up now.
     */
    fun screenOn(now: Long, viewShown: Boolean): Boolean {
        screenOnAt = now
        if (viewShown) shown = true
        return due()
    }

    /** The phone was unlocked (USER_PRESENT). True when the view should come up now. */
    fun unlocked(now: Long): Boolean {
        unlockedAt = now
        return due()
    }

    /** At most once a wake, and never when the view already came up the usual way. */
    private fun due(): Boolean {
        if (shown || screenOnAt == NONE || unlockedAt == NONE) return false
        if (abs(unlockedAt - screenOnAt) > WINDOW_MS) return false
        shown = true
        return true
    }

    companion object {
        /**
         * On a HyperOS phone the keyguard was gone about 120 ms before Chronotif's screen-on
         * handler ran; two seconds leaves room for a slow phone and none for typing a PIN.
         */
        const val WINDOW_MS = 2_000L
        private const val NONE = Long.MIN_VALUE
    }
}
