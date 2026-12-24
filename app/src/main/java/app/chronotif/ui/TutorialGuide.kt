// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import app.chronotif.R
import app.chronotif.Tutorial

/**
 * The Tutorial's card: the step's name and place in the part, with a check once it was tried, what
 * to try, any extra the step offers (adding a tile or the widget), then Back and Continue. The
 * accent is on the one thing to do next (ADR 0098): the step's own button, then Continue once the
 * step was tried. It sits at the bottom of the tutorial screen, the Panel and the lock-screen
 * stand-in, and follows [Tutorial] as the step changes. It's an ordinary view, not an [Overlay],
 * so the Panel's Previews, Search and Back work as they do without it.
 */
class TutorialGuide(
    context: android.content.Context,
    /** In the Panel the card closes it in place of a step's extras, and on finishing. */
    private val inPanel: Boolean,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    private val c = M3(context)
    /** Lifted off the page as Settings' groups are in light, and off the Panel's own cards in dark. */
    private val card = if (c.dark) c.high else c.item
    private val title = Ui.text(context, 18f, c.text, bold = true)
    /** "3 of 9", green with a check once the step was tried: no line of its own, so the card keeps its height. */
    private val counter = Ui.text(context, 13f, c.textSecondary, bold = true).apply {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val body = Ui.text(context, 15f, c.text)
    private val extras = LinearLayout(context)
    private val back = button {
        val r = Tutorial.run
        if (r?.finished == true) onClose() else Tutorial.back(context)
    }.also { paint(it, 0, c.text) }
    private val next = button {
        val r = Tutorial.run ?: return@button
        val following = Tutorial.nextPart(r.part)
        when {
            !r.finished -> Tutorial.next(context)
            following != null -> Tutorial.start(context, following, fromStart = Tutorial.placeOf(following) == null)
            else -> onClose()
        }
    }
    private val refresh: () -> Unit = { bind() }

    init {
        orientation = VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(14))
        background = Ui.rounded(card, dp(28).toFloat())
        elevation = dp(6).toFloat()
        isClickable = true // Taps here never close the Panel behind it.
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(title, LayoutParams(0, -2, 1f))
            addView(counter, LayoutParams(-2, -2).apply { marginStart = dp(12) })
        }, LayoutParams(-1, -2))
        addView(body, gap(4))
        addView(extras, gap(12))
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            addView(back, LayoutParams(-2, -2))
            addView(next, LayoutParams(-2, -2).apply { marginStart = dp(8) })
        }, gap(12))
        bind()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Tutorial.addListener(refresh)
        bind()
    }

    override fun onDetachedFromWindow() {
        Tutorial.removeListener(refresh)
        super.onDetachedFromWindow()
    }

    private fun bind() {
        val r = Tutorial.run ?: return
        val steps = r.steps
        extras.removeAllViews()
        extras.visibility = GONE
        if (r.finished) {
            val following = Tutorial.nextPart(r.part)
            title.setText(R.string.tutorial_finished_title)
            counter.visibility = GONE
            body.text = context.getString(R.string.tutorial_finished_body, context.getString(r.part.title))
            back.visibility = if (following != null) VISIBLE else GONE
            back.setText(R.string.tutorial_done)
            next.text = following?.let { context.getString(R.string.tutorial_next_part, context.getString(it.title)) }
                ?: context.getString(R.string.tutorial_done)
            fill(next, true)
            return
        }
        val step = steps[r.step]
        val place = context.getString(R.string.tutorial_counter, r.step + 1, steps.size)
        title.setText(step.title)
        counter.visibility = VISIBLE
        counter.text = if (r.tried) context.getString(R.string.tutorial_tried, place) else place
        counter.contentDescription = if (r.tried) context.getString(R.string.tutorial_tried_spoken, place) else null
        counter.setTextColor(if (r.tried) c.good else c.textSecondary)
        body.text = step.body(context)
        // Asking Android or the home screen for something needs an activity in front: not the Panel,
        // which offers the way to the tutorial screen's buttons instead.
        if (!inPanel) showExtras(step, r.tried)
        else if (step.extras.any { !it.aside && it.available(context) }) {
            extras.addView(button(onClose).apply {
                setText(R.string.tutorial_close_for_button)
                fill(this, !r.tried)
            }, LayoutParams(-1, -2))
            extras.visibility = VISIBLE
        }
        back.visibility = if (r.step > 0) VISIBLE else INVISIBLE
        back.setText(R.string.tutorial_back)
        next.setText(if (r.step == steps.lastIndex) R.string.tutorial_finish else R.string.tutorial_continue)
        fill(next, r.tried)
    }

    /** The step's buttons, side by side where their names fit, else one under the other. */
    private fun showExtras(step: Tutorial.Step, tried: Boolean) {
        val offered = step.extras.filter { it.available(context) }
        // With a choice of two or more, none is the one to press.
        val main = offered.filter { !it.aside && it.picked == null }.singleOrNull().takeIf { !tried }
        val buttons = offered.map { extra ->
            button { extra.act(context) }.apply {
                setText(extra.label)
                val picked = extra.picked?.invoke(context) == true
                if (picked) paint(this, M3.blend(card, c.primary, 0.3f), c.text) else fill(this, extra === main)
                isSelected = picked
            }
        }
        val each = (buttons.maxOfOrNull { it.paint.measureText(it.text.toString()) } ?: 0f) + dp(41)
        val room = resources.displayMetrics.widthPixels - dp(24 + 36)
        val byHand = step.extras.filter { it.manual != null && it !in offered }
        // On a wide screen a button shared out over the whole card would be a long bar.
        val wide = room > dp(560)
        val inline = byHand.isEmpty() && each * buttons.size + dp(8) * (buttons.size - 1) <= room
        extras.orientation = if (inline) HORIZONTAL else VERTICAL
        buttons.forEachIndexed { i, b ->
            extras.addView(b, (if (inline) (if (wide) LayoutParams(-2, -2) else LayoutParams(0, -2, 1f)) else LayoutParams(-1, -2)).apply {
                if (i > 0) if (inline) marginStart = dp(8) else topMargin = dp(8)
            })
        }
        byHand.forEach { extra ->
            extras.addView(Ui.text(context, 13f, c.textSecondary).apply { setText(extra.manual!!) },
                gap(if (extras.childCount > 0) 8 else 0))
        }
        extras.visibility = if (extras.childCount > 0) VISIBLE else GONE
    }

    private fun button(onClick: () -> Unit) = TextView(context).apply {
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(20), 0, dp(20), 0)
        setOnClickListener { onClick() }
    }

    /** Filled for the thing to do next, tonal otherwise. */
    private fun fill(b: TextView, on: Boolean) =
        if (on) paint(b, c.primary, c.onPrimary) else paint(b, c.highest, c.text)

    private fun paint(b: TextView, color: Int, text: Int) {
        b.setTextColor(text)
        b.background = c.pressable(color, dp(22).toFloat())
    }

    private fun gap(top: Int) = LayoutParams(-1, -2).apply { topMargin = dp(top) }
}
