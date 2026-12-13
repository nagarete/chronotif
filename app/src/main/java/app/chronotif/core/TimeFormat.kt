// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

/**
 * Which clock Chronotif's times of day use: Android's 12/24-hour setting, or one of its own
 * (ADR 0057). It covers both clock faces and every time of day Chronotif writes, so they never
 * disagree with each other.
 */
enum class TimeFormat {
    SYSTEM, H12, H24;

    fun is24(system24: Boolean): Boolean = when (this) {
        SYSTEM -> system24
        H12 -> false
        H24 -> true
    }

    companion object {
        fun of(ordinal: Int): TimeFormat = entries.getOrElse(ordinal) { SYSTEM }
    }
}
