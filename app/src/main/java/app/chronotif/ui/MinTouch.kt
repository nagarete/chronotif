// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.graphics.Rect
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import kotlin.math.max

/**
 * Gives the small buttons [targets] inside [host] a touch area of at least 48 dp at the screen's
 * own density, centred on each, however small they're drawn: Card size can draw them under it
 * (ADR 0065). A touch on a button reaches it as usual; one just outside it, landing on [host],
 * is passed on to it.
 */
internal class MinTouch(private val host: ViewGroup, private val targets: () -> List<View>) : TouchDelegate(Rect(), host) {
    private val min = CardScale.unscaledPx(host.context, 48)
    private val r = Rect()
    private var target: View? = null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) target = hit(event.x.toInt(), event.y.toInt())
        val v = target ?: return false
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) target = null
        val copy = MotionEvent.obtain(event)
        // Held at the button's centre, so the button takes it as a touch on itself.
        copy.setLocation(v.width / 2f, v.height / 2f)
        val handled = v.dispatchTouchEvent(copy)
        copy.recycle()
        return handled
    }

    private fun hit(x: Int, y: Int): View? = targets().firstOrNull { v ->
        if (!v.isShown || !v.isEnabled || !v.hasOnClickListeners() || v.width == 0) return@firstOrNull false
        r.set(0, 0, v.width, v.height)
        host.offsetDescendantRectToMyCoords(v, r)
        r.inset(-max(0, (min - r.width()) / 2), -max(0, (min - r.height()) / 2))
        r.contains(x, y)
    }
}
