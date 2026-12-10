// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a cancelled status-bar touch counts as a swipe the system took for its shade (ADR 0042). */
class StatusBarSwipeTest {
    @Test fun downwardStartBeforeTheSlopIsTaken() =
        assertTrue(swipeTaken(tapOrPending = true, pulling = false, dx = 2f, dy = 6f))

    @Test fun cancelDuringAPullIsTaken() =
        assertTrue(swipeTaken(tapOrPending = false, pulling = true, dx = 40f, dy = 300f))

    @Test fun touchThatNeverMovedIsNotTaken() =
        assertFalse(swipeTaken(tapOrPending = true, pulling = false, dx = 0f, dy = 0f))

    @Test fun sidewaysStartIsNotTaken() =
        assertFalse(swipeTaken(tapOrPending = true, pulling = false, dx = 9f, dy = 3f))

    @Test fun upwardStartIsNotTaken() =
        assertFalse(swipeTaken(tapOrPending = true, pulling = false, dx = 0f, dy = -5f))

    @Test fun sidewaysSwipeAlreadyDecidedIsNotTaken() =
        assertFalse(swipeTaken(tapOrPending = false, pulling = false, dx = 30f, dy = 4f))
}
