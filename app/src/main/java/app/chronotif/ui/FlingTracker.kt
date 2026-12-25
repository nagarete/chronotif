// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.view.MotionEvent
import android.view.VelocityTracker

/**
 * How fast a finger was moving when it let go, in px per second. [onScreen] tracks it by its place
 * on the screen, for a view that moves with the finger.
 */
internal class FlingTracker(private val onScreen: Boolean = false) {
    private var tracker: VelocityTracker? = null
    var x = 0f
        private set
    var y = 0f
        private set

    fun start(ev: MotionEvent) {
        drop()
        tracker = VelocityTracker.obtain()
        add(ev)
    }

    fun add(ev: MotionEvent) {
        val t = tracker ?: return
        if (!onScreen) {
            t.addMovement(ev)
            return
        }
        val copy = MotionEvent.obtain(ev)
        copy.setLocation(ev.rawX, ev.rawY)
        t.addMovement(copy)
        copy.recycle()
    }

    /** The finger let go with [ev]: [x] and [y] are its speed, 0 if its start wasn't tracked. */
    fun end(ev: MotionEvent) {
        add(ev)
        tracker?.computeCurrentVelocity(1000)
        x = tracker?.xVelocity ?: 0f
        y = tracker?.yVelocity ?: 0f
        drop()
    }

    fun drop() {
        tracker?.recycle()
        tracker = null
    }
}
