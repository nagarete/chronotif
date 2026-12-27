// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * The drag that puts the lock-screen view's resting cards away and brings them back (ADR 0108). Down
 * from a resting card, they follow the finger off the bottom; up from anywhere, they follow it back.
 * Fed every touch from the window's dispatchTouchEvent, before [PullToSearch].
 */
internal class PutAway(private val pile: LockPile, private val context: android.content.Context) {
    private companion object {
        /** How far a slow drag must go to count; a shorter one springs back. As Search's pull. */
        const val FAR_DP = PullToSearch.OPEN_DP
        /** How fast a flick must be to count however short it is, in dp a second. */
        const val FLICK_DP = 300
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val fling = FlingTracker(onScreen = true)
    private var downX = 0f
    private var downY = 0f
    private var armed = false
    private var dragging = false
    /** Where the drag began, once past the slop, and how far away the cards were then. */
    private var startY = 0f
    private var startAway = 0f

    /** This touch would drag the cards down, so it isn't a pull for Search. */
    val takesDown: Boolean get() = armed && pile.away < 1f

    /**
     * Returns true while this gesture drags the cards, so the caller stops dispatching it. On the move
     * that starts it, [cancelChildren] is called so a card or scroll stops tracking it. A touch that
     * starts with [other] set, on something with a drag up of its own, is left alone.
     */
    fun onTouch(ev: MotionEvent, other: Boolean, cancelChildren: () -> Unit): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                dragging = false
                armed = !other && (pile.away > 0f || pile.canPutAway && (pile.cardAt(ev) != null || pile.hitsCount(ev)))
                if (armed) fling.start(ev) else fling.drop()
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (!dragging) armed = false
            MotionEvent.ACTION_MOVE -> {
                if (!armed) return false
                fling.add(ev)
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (!dragging) {
                    // Nothing to do further down once they're away, nor further up once they're back.
                    val nowhere = if (dy > 0) pile.away >= 1f else pile.away <= 0f
                    // Brought back at the plain slop, before the list takes the same swipe as a scroll.
                    val clear = if (pile.away > 0f) abs(dy) > slop && abs(dy) > abs(dx) else abs(dy) > slop * 2 && abs(dy) > abs(dx) * 2
                    if (clear && !nowhere) {
                        dragging = true
                        startY = ev.rawY
                        startAway = pile.away
                        cancelChildren()
                    } else if (abs(dx) > slop * 2 || abs(dy) > slop && nowhere) {
                        armed = false
                    }
                }
                if (dragging) {
                    pile.dragTo(startAway + (ev.rawY - startY) / pile.awayDistance)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = dragging
                dragging = false
                armed = false
                if (!was) {
                    fling.drop()
                    return false
                }
                fling.end(ev)
                val moved = ev.rawY - downY
                pile.settle(away = when {
                    ev.actionMasked == MotionEvent.ACTION_CANCEL -> startAway >= 0.5f
                    abs(fling.y) > context.dp(FLICK_DP) -> fling.y > 0
                    abs(moved) >= context.dp(FAR_DP) -> moved > 0
                    else -> startAway >= 0.5f
                })
                return true
            }
        }
        return false
    }
}
