// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.sign

/**
 * Horizontal swipe-to-dismiss that coexists with vertical scrolling and the view's own
 * click/long-press handling (it only takes over once a horizontal drag is recognised).
 * While [resist] says so (Swipe to clear is off), a sideways drag still takes over, so it
 * doesn't end as a tap, but the view only gives a little and springs back.
 *
 * [plan] says what letting go towards a side (-1 left, 1 right) will do. It is asked once for each
 * side, as a drag starts, so what the band says is what happens, whatever changes meanwhile (ADR
 * 0072). With Swipe actions on (ADR 0069) the view slides over the plan's band, drawn in the room
 * it leaves; a [Band.springs] side gives only a little, as when resisting.
 */
class SwipeDismiss(
    private val canDismiss: () -> Boolean,
    private val resist: () -> Boolean = { false },
    /**
     * The band's corner radius in px, from the card's Palette: the band's corners show beside the
     * card's as it slides, so they follow Corner radius at the card's own density (ADR 0088).
     */
    internal val bandRadius: Float = 0f,
    private val plan: (side: Int) -> Plan,
) : View.OnTouchListener {
    /** What a swipe towards one side will do: its word, icon and colour; [springs] for None. */
    data class Band(val label: String, val icon: Int, val colour: Int, val springs: Boolean = false)

    /** What letting go towards one side does: [run] once the view has gone, and the [band] that says so. */
    class Plan(val band: Band?, val run: () -> Unit)

    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var resisting = false
    private var drawn: BandDrawable? = null
    private var left: Plan? = null
    private var right: Plan? = null
    /** The band the view is sliding over now, None's included. */
    internal var current: Band? = null
        private set
    internal val showsBand get() = drawn != null
    private var tracker: VelocityTracker? = null
    var dismissing = false
        private set

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, e: MotionEvent): Boolean {
        if (dismissing || !canDismiss()) return false
        val cfg = ViewConfiguration.get(v.context)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                dragging = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                track(e)
            }
            MotionEvent.ACTION_MOVE -> {
                track(e)
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (!dragging && abs(dx) > cfg.scaledTouchSlop && abs(dx) > abs(dy) * 1.5f) {
                    dragging = true
                    resisting = resist()
                    left = if (resisting) null else plan(-1)
                    right = if (resisting) null else plan(1)
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.cancelLongPress()
                    v.isPressed = false
                    // A button touched just outside its edge (MinTouch) never sees the finger lift.
                    v.touchDelegate?.let { d ->
                        val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                        d.onTouchEvent(cancel)
                        cancel.recycle()
                    }
                }
                if (dragging) {
                    val b = towards(dx)?.band
                    current = b
                    // None draws nothing: the view only gives a little and springs back.
                    showBand(v, b?.takeUnless { it.springs })
                    when {
                        resisting || b?.springs == true -> v.translationX = dx * RESISTANCE
                        b != null -> v.translationX = dx
                        else -> {
                            v.translationX = dx
                            v.alpha = 1f - (abs(dx) / v.width).coerceAtMost(1f) * 0.7f
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                dragging = false
                val dx = e.rawX - downX
                val t = tracker
                t?.computeCurrentVelocity(1000)
                val vx = t?.xVelocity ?: 0f
                t?.recycle()
                tracker = null
                val fling = abs(vx) > cfg.scaledMinimumFlingVelocity * 6 && sign(vx) == sign(dx)
                val side = sign(dx).toInt()
                val going = towards(dx)
                val b = going?.band
                current = null
                left = null
                right = null
                if (!resisting && b?.springs != true && e.actionMasked == MotionEvent.ACTION_UP && (abs(dx) > v.width * 0.4f || fling)) {
                    dismissing = true
                    // Over a band the card stays solid, so the band's word reads beside it to the end.
                    v.animate().translationX(side * v.width.toFloat()).alpha(if (b != null) 1f else 0f).setDuration(Motion.ms(160))
                        .setUpdateListener { drawn?.invalidateSelf() }
                        .withEndAction {
                            v.animate().setUpdateListener(null)
                            hideBand(v)
                            swept = true
                            going?.run?.invoke()
                        }.start()
                } else {
                    v.animate().translationX(0f).alpha(1f).setDuration(Motion.ms(160))
                        .setUpdateListener { drawn?.invalidateSelf() }
                        .withEndAction {
                            v.animate().setUpdateListener(null)
                            hideBand(v)
                        }.start()
                }
                return true
            }
        }
        return dragging
    }

    private fun towards(dx: Float): Plan? = if (dx < 0) left else if (dx > 0) right else null

    private companion object {
        /** How far a card follows the finger when it can't be swiped away. */
        const val RESISTANCE = 0.12f
    }

    /** Whether the view has slid all the way off and its action has run: until [reset], it's off the side. */
    var swept = false
        private set

    /** The view is being reused for fresh content: forget any finished dismissal. */
    fun reset(v: View) {
        if (dismissing) {
            dismissing = false
            swept = false
            v.animate().cancel()
            v.translationX = 0f
            v.alpha = 1f
        }
        // The list may be drawn again with the finger down: the band stays under it.
        if (!dragging) hideBand(v)
    }

    /**
     * Shows [b] in the room the view leaves, drawn on its parent's overlay: the overlay draws over
     * the parent's children, so it only fills the strip between the view's place and where it is.
     */
    private fun showBand(v: View, b: Band?) {
        val parent = v.parent as? android.view.ViewGroup
        if (b == null || parent == null) {
            hideBand(v)
            return
        }
        val d = drawn ?: BandDrawable(v.context, v, bandRadius).also {
            drawn = it
            parent.overlay.add(it)
        }
        d.band = b
        d.setBounds(v.left, v.top, v.right, v.bottom)
        d.invalidateSelf()
    }

    private fun hideBand(v: View) {
        val d = drawn ?: return
        drawn = null
        (v.parent as? android.view.ViewGroup)?.overlay?.remove(d)
    }

    /** A rounded band the size of the card, clipped to the strip the card has slid off. */
    private class BandDrawable(context: Context, private val card: View, private val radius: Float) : Drawable() {
        var band: Band? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 14f, context.resources.displayMetrics)
            isFakeBoldText = true
        }
        private val pad = context.dp(20)
        private val iconSize = context.dp(20)
        private val res = context
        private val rect = RectF()
        /** The band's icon, loaded once per icon rather than on every frame of the drag. */
        private var icon: Pair<Int, Drawable?>? = null

        override fun draw(canvas: Canvas) {
            val b = band ?: return
            val dx = card.translationX
            if (dx == 0f) return
            val r = bounds
            canvas.save()
            if (dx > 0) canvas.clipRect(r.left.toFloat(), r.top.toFloat(), r.left + dx, r.bottom.toFloat())
            else canvas.clipRect(r.right + dx, r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
            paint.color = b.colour or 0xFF000000.toInt()
            rect.set(r)
            canvas.drawRoundRect(rect, radius, radius, paint)
            val on = app.chronotif.core.Appearance.onAccent(b.colour and 0xFFFFFF)
            text.color = on
            val cy = r.exactCenterY()
            val icon = (icon?.takeIf { it.first == b.icon } ?: (b.icon to res.getDrawable(b.icon)?.mutate()).also { icon = it }).second
            val labelWidth = text.measureText(b.label)
            // The word and icon sit by the edge the card left from, so they show first.
            val left = if (dx > 0) r.left + pad else r.right - pad - iconSize - pad / 2 - labelWidth.toInt()
            icon?.setTint(on)
            icon?.setBounds(left, (cy - iconSize / 2).toInt(), left + iconSize, (cy + iconSize / 2).toInt())
            icon?.draw(canvas)
            canvas.drawText(b.label, (left + iconSize + pad / 2).toFloat(), cy - (text.ascent() + text.descent()) / 2, text)
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun track(e: MotionEvent) {
        val copy = MotionEvent.obtain(e)
        copy.setLocation(e.rawX, e.rawY)
        tracker?.addMovement(copy)
        copy.recycle()
    }
}
