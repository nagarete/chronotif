// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import app.chronotif.LockLook
import app.chronotif.R
import app.chronotif.core.LockClock

/** The Clock face, in the lock-screen view and its previews alike: the date over the time. */
@SuppressLint("ViewConstructor")
internal class ClockFace(context: Context) : LinearLayout(context) {
    val date = TextClock(context).apply {
        format12Hour = Clocks.lockDatePattern()
        format24Hour = format12Hour
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
    }
    val clock = TextClock(context).apply {
        Clocks.face(this)
        includeFontPadding = false
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(date, Ui.lp(-2))
        addView(clock, Ui.lp(-2))
    }

    /**
     * Draws it as [look] has it (ADR 0063): the time's size and typeface, the colour of both, the side
     * they line up on, and the parts that are on (ADR 0046). Whichever part is on top keeps the gap
     * under the status bar; with both off the face is gone, so it takes no room above the list and no taps.
     */
    fun draw(look: LockLook, showDate: Boolean = look.showDate, showTime: Boolean = look.showTime) {
        date.visibility = if (showDate) View.VISIBLE else View.GONE
        clock.visibility = if (showTime) View.VISIBLE else View.GONE
        visibility = if (showDate || showTime) View.VISIBLE else View.GONE
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, look.size.toFloat())
        val family = look.style.family?.let { Typeface.create(it, Typeface.NORMAL) } ?: Typeface.DEFAULT
        clock.typeface = Typeface.create(family, look.style.weight, false)
        date.setTextColor(look.colour)
        clock.setTextColor(look.colour)
        // A dark clock stands off a light wallpaper with a light glow instead of a shadow.
        val glow = if (LockClock.dark(look.colour)) 0x40FFFFFF else 0x40000000
        date.setShadowLayer(dp(6).toFloat(), 0f, 0f, glow)
        clock.setShadowLayer(dp(8).toFloat(), 0f, 0f, glow)
        gravity = when (look.align) {
            LockClock.Align.START -> Gravity.START
            LockClock.Align.CENTRE -> Gravity.CENTER_HORIZONTAL
            LockClock.Align.END -> Gravity.END
        }
        // Off centre, the face keeps the margin the list's cards have.
        val inset = if (look.align == LockClock.Align.CENTRE) 0 else dp(SIDE_DP)
        setPadding(inset, dp(TOP_DP), inset, 0)
    }

    private companion object {
        /** How far in from the screen's side a Clock face lined up on one side sits. */
        const val SIDE_DP = 28
        /** The gap between the status bar and the top of the Clock face. */
        const val TOP_DP = 28
    }
}

/** Tap to unlock, under its fingerprint icon, which is the first child. */
internal fun tapToUnlock(context: Context, colour: Int) = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER_HORIZONTAL
    addView(ImageView(context).apply {
        setImageResource(R.drawable.ic_fingerprint)
        imageTintList = ColorStateList.valueOf(colour)
    }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { bottomMargin = dp(4) })
    addView(Ui.text(context, 13f, colour).apply {
        setText(R.string.tap_to_unlock)
        Ui.shadow(this)
    }, Ui.lp(-2))
}
