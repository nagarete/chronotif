// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeaderDateTest {
    @Test
    fun theDefaultShowsTheFullWeekdayDayAndMonth() =
        assertEquals("EEEEdMMMM", HeaderDate.skeleton(weekday = true, year = false, shortWeekday = false, shortMonth = false))

    @Test
    fun theWeekdayAndTheMonthShortenSeparately() {
        assertEquals("EEEdMMMM", HeaderDate.skeleton(weekday = true, year = false, shortWeekday = true, shortMonth = false))
        assertEquals("EEEEdMMM", HeaderDate.skeleton(weekday = true, year = false, shortWeekday = false, shortMonth = true))
        assertEquals("EEEdMMM", HeaderDate.skeleton(weekday = true, year = false, shortWeekday = true, shortMonth = true))
    }

    @Test
    fun theYearIsAddedOnlyWhenChosen() {
        assertEquals("EEEEdMMMMy", HeaderDate.skeleton(weekday = true, year = true, shortWeekday = false, shortMonth = false))
        assertEquals("dMMMy", HeaderDate.skeleton(weekday = false, year = true, shortWeekday = true, shortMonth = true))
    }

    @Test
    fun theDayAndMonthAlwaysShow() =
        assertEquals("dMMMM", HeaderDate.skeleton(weekday = false, year = false, shortWeekday = true, shortMonth = false))
}

class TimeFormatTest {
    @Test
    fun systemFollowsAndroid() {
        assertTrue(TimeFormat.SYSTEM.is24(system24 = true))
        assertFalse(TimeFormat.SYSTEM.is24(system24 = false))
    }

    @Test
    fun twelveAndTwentyFourHourOverrideAndroid() {
        assertFalse(TimeFormat.H12.is24(system24 = true))
        assertTrue(TimeFormat.H24.is24(system24 = false))
    }

    @Test
    fun anUnknownStoredValueIsSystem() {
        assertEquals(TimeFormat.SYSTEM, TimeFormat.of(7))
        assertEquals(TimeFormat.H24, TimeFormat.of(2))
    }
}
