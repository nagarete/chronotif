// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.animation.LayoutTransition
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView

/**
 * [LayoutTransition] for a long list inside a [ScrollView]: rows on or near the screen move as
 * they would with the plain one, and rows further away, but for the first that moves, go straight
 * to their new place. The plain one moves every row on every frame, which with a hundred cards
 * costs more than the change itself.
 */
internal class RowTransition : LayoutTransition() {
    init {
        for (type in intArrayOf(CHANGE_APPEARING, CHANGE_DISAPPEARING, CHANGING)) {
            setAnimator(type, RowMove().also { it.interpolator = getInterpolator(type) })
        }
    }

    /**
     * Moves one row from where it was to where the layout put it. [LayoutTransition] clones it for
     * each row, reads the row before and after the layout, and drops it when its values are equal.
     */
    private inner class RowMove : ValueAnimator() {
        private var row: View? = null
        private var left = 0
        private var top = 0
        private var right = 0
        private var bottom = 0
        private var toLeft = 0
        private var toTop = 0
        private var toRight = 0
        private var toBottom = 0

        init {
            setIntValues(0, 0)
        }

        override fun clone(): RowMove = (super.clone() as RowMove).also { copy -> copy.addUpdateListener { copy.move() } }

        override fun setTarget(target: Any?) {
            row = target as View?
        }

        override fun setupStartValues() {
            val v = row ?: return
            left = v.left
            top = v.top
            right = v.right
            bottom = v.bottom
        }

        override fun setupEndValues() {
            val v = row ?: return
            toLeft = v.left
            toTop = v.top
            toRight = v.right
            toBottom = v.bottom
            val moves = left != toLeft || top != toTop || right != toRight || bottom != toBottom
            // The first row to move always does, near or not: while one does, Android holds back the
            // next layout, and a change close behind this one moves as it would with the plain one.
            setIntValues(0, if (moves && (!isChangingLayout || passesNearScreen(v))) 1 else 0)
        }

        /** LayoutTransition seeks only an ObjectAnimator to its start, which also skips the start delay. */
        override fun start() {
            currentPlayTime = 0
            super.start()
        }

        private fun move() {
            val f = animatedFraction
            fun at(from: Int, to: Int) = from + (f * (to - from)).toInt()
            row?.setLeftTopRightBottom(at(left, toLeft), at(top, toTop), at(right, toRight), at(bottom, toBottom))
        }

        /** Whether the row is within half a screen of what shows at any point on its way. */
        private fun passesNearScreen(v: View): Boolean {
            var offset = 0
            var parent = v.parent as? ViewGroup ?: return true
            while (parent !is ScrollView) {
                offset += parent.top
                parent = parent.parent as? ViewGroup ?: return true
            }
            // A list that got shorter is scrolled back to its new end only after its rows are laid out.
            val room = parent.height - parent.paddingTop - parent.paddingBottom
            val end = maxOf(0, parent.getChildAt(0).measuredHeight - room)
            val near = parent.height / 2
            return offset + maxOf(bottom, toBottom) >= minOf(parent.scrollY, end) - near &&
                offset + minOf(top, toTop) <= parent.scrollY + parent.height + near
        }
    }
}
