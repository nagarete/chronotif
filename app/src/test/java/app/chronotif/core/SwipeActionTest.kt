// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import app.chronotif.core.SwipeAction.Can
import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeActionTest {
    private val mail = Can(clear = true, snooze = true, markRead = true, archive = true)
    private val plain = Can(clear = true, snooze = true, markRead = false, archive = false)
    private val paused = Can(clear = true, snooze = false, markRead = false, archive = false)
    private val ongoing = Can(clear = false, snooze = false, markRead = true, archive = false)

    @Test fun `an action the card allows is what the swipe does`() {
        for (a in SwipeAction.entries) assertEquals(a, SwipeAction.outcome(a, mail))
    }

    @Test fun `a card without the app's button is cleared`() {
        assertEquals(SwipeAction.CLEAR, SwipeAction.outcome(SwipeAction.MARK_READ, plain))
        assertEquals(SwipeAction.CLEAR, SwipeAction.outcome(SwipeAction.ARCHIVE, plain))
    }

    @Test fun `a card Android can't snooze is cleared`() {
        assertEquals(SwipeAction.CLEAR, SwipeAction.outcome(SwipeAction.SNOOZE, paused))
    }

    @Test fun `a card that can't be cleared does nothing in its place`() {
        assertEquals(SwipeAction.NONE, SwipeAction.outcome(SwipeAction.ARCHIVE, ongoing))
        assertEquals(SwipeAction.MARK_READ, SwipeAction.outcome(SwipeAction.MARK_READ, ongoing))
    }

    @Test fun `a stack shows the action when any card in it takes it`() {
        assertEquals(SwipeAction.MARK_READ, SwipeAction.outcome(SwipeAction.MARK_READ, listOf(plain, mail)))
        assertEquals(SwipeAction.CLEAR, SwipeAction.outcome(SwipeAction.MARK_READ, listOf(plain, plain)))
    }

    @Test fun `keys read back, and an unknown one is the default`() {
        for (a in SwipeAction.entries) assertEquals(a, SwipeAction.of(a.key))
        assertEquals(SwipeAction.CLEAR, SwipeAction.of("later"))
    }
}
