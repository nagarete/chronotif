// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.NumberPicker
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.core.Snooze
import app.chronotif.core.SnoozeFor
import java.time.ZoneId

/** How long a swipe set to Snooze snoozes for: its words, when it ends, and the picker for a Custom length (ADR 0094). */
object SnoozeLength {
    /** When a card swiped to Snooze at [now] comes back. */
    fun until(now: Long): Long = Snooze.until(Prefs.swipeSnooze, now, ZoneId.systemDefault(), Prefs.swipeSnoozeMinutes)

    /** The Snooze length as the band behind a swiped card says it, after "Snooze". */
    fun onBand(context: Context): String = when (Prefs.swipeSnooze) {
        SnoozeFor.MINUTES_15 -> context.getString(R.string.swipe_band_15_minutes)
        SnoozeFor.HOUR_1 -> context.getString(R.string.swipe_band_1_hour)
        SnoozeFor.HOURS_3 -> context.getString(R.string.swipe_band_3_hours)
        SnoozeFor.TOMORROW_MORNING -> context.getString(R.string.swipe_band_tomorrow)
        SnoozeFor.CUSTOM -> text(context, Prefs.swipeSnoozeMinutes)
    }

    /** "45 min", "2 h" or "2 h 30 min". */
    fun text(context: Context, minutes: Int): String = when {
        minutes < 60 -> context.getString(R.string.search_minutes, minutes)
        minutes % 60 == 0 -> context.getString(R.string.search_hours, minutes / 60)
        else -> context.getString(R.string.search_hours_minutes, minutes / 60, minutes % 60)
    }

    /** Asks for a Custom length and makes it the Snooze length; [done] runs once it's set or cancelled. */
    fun pick(context: Context, dark: Boolean, done: () -> Unit) {
        val builder = AlertDialog.Builder(context,
            if (dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
        val themed = builder.context
        val now = Prefs.swipeSnoozeMinutes
        // Each value carries its unit, so TalkBack reads "2 h" rather than a bare number.
        fun wheel(names: List<String>, at: Int) = NumberPicker(themed).apply {
            minValue = 0
            maxValue = names.lastIndex
            displayedValues = names.toTypedArray()
            value = at
            // Scrolling only: a tap on a value would otherwise bring up the keyboard.
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        val hours = wheel((0..Snooze.CUSTOM_MAX / 60).map { context.getString(R.string.search_hours, it) }, now / 60)
        val minutes = wheel((0 until 60 step Snooze.CUSTOM_STEP).map { context.getString(R.string.search_minutes, it) },
            now % 60 / Snooze.CUSTOM_STEP)
        fun picked() = Snooze.custom(hours.value * 60 + minutes.value * Snooze.CUSTOM_STEP)
        // The title says what will be set: 0 h 0 min is 5 min, and nothing goes past 24 h.
        fun title() = context.getString(R.string.snooze_custom_title, text(context, picked()))
        val dialog = builder
            .setTitle(title())
            .setView(LinearLayout(themed).apply {
                gravity = Gravity.CENTER
                addView(hours)
                addView(minutes)
            })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                Prefs.swipeSnoozeMinutes = picked()
                Prefs.swipeSnooze = SnoozeFor.CUSTOM
                done()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> done() }
            .setOnCancelListener { done() }
            .show()
        listOf(hours, minutes).forEach { it.setOnValueChangedListener { _, _, _ -> dialog.setTitle(title()) } }
    }
}
