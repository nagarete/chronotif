// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import app.chronotif.R

/**
 * The card at the bottom of First run's See it Panel (ADR 0083): the cards are samples, and the
 * button goes back to setting up. It takes the Tutorial card's place, so the Panel leaves room for it.
 */
@SuppressLint("ViewConstructor")
class SeeItNote(context: Context, private val onDone: () -> Unit) : LinearLayout(context) {

    init {
        val c = M3(context)
        orientation = VERTICAL
        setPadding(dp(18), dp(18), dp(18), dp(14))
        background = Ui.rounded(c.high, dp(28).toFloat())
        elevation = dp(6).toFloat()
        // Taps here never close the Panel behind it.
        isClickable = true
        addView(Ui.text(context, 15f, c.text).apply { setText(R.string.first_run_see_it_note) })
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END
            addView(TextView(context).apply {
                setText(R.string.first_run_set_up)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create(Typeface.DEFAULT, 600, false)
                gravity = Gravity.CENTER
                minHeight = dp(44)
                setPadding(dp(20), 0, dp(20), 0)
                setTextColor(c.onPrimary)
                background = Ui.pressable(c.primary, dp(22).toFloat(), 0x33FFFFFF)
                setOnClickListener {
                    app.chronotif.Prefs.firstRunSetUpAsked = true
                    onDone()
                }
            }, LayoutParams(-2, -2))
        }, LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }
}
