// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Context
import android.text.format.DateFormat
import android.widget.TextClock
import app.chronotif.Prefs
import app.chronotif.core.TimeFormat
import java.text.SimpleDateFormat
import java.util.Locale

/** Times of day as Time format chooses them: Android's 12/24-hour setting, or one of Chronotif's own (ADR 0057). */
internal object Clocks {

    fun is24(ctx: Context): Boolean = Prefs.timeFormat.is24(DateFormat.is24HourFormat(ctx))

    /** A time of day in a sentence or a row, with the locale's own pattern for 12 or 24 hours. */
    fun timeFormat(ctx: Context): java.text.DateFormat {
        if (Prefs.timeFormat == TimeFormat.SYSTEM) return DateFormat.getTimeFormat(ctx)
        val locale = Locale.getDefault()
        return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, if (is24(ctx)) "Hm" else "hm"), locale)
    }

    /**
     * The lock-screen view's date: the full weekday, day and month in the locale's own order and
     * spelling. The Panel header's Short switches don't reach it; they set up the header (ADR 0057).
     */
    fun lockDatePattern(locale: Locale = Locale.getDefault()): String =
        DateFormat.getBestDateTimePattern(locale, app.chronotif.core.HeaderDate.skeleton(
            weekday = true, year = false, shortWeekday = false, shortMonth = false))

    /**
     * Sets a clock face: hours and minutes, no AM/PM. Left to System, [TextClock] picks between
     * its two formats itself and follows a change to Android's setting while it shows.
     */
    fun face(clock: TextClock) {
        when (Prefs.timeFormat) {
            TimeFormat.SYSTEM -> { clock.format12Hour = "h:mm"; clock.format24Hour = "H:mm" }
            TimeFormat.H12 -> { clock.format12Hour = "h:mm"; clock.format24Hour = "h:mm" }
            TimeFormat.H24 -> { clock.format12Hour = "H:mm"; clock.format24Hour = "H:mm" }
        }
    }
}
