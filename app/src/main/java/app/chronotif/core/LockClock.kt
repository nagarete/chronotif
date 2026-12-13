// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import kotlin.math.roundToInt

/**
 * Where the lock-screen view's clock rests and how big it is (ADR 0036), as plain numbers so the
 * real view and the preview in Settings place it by the same rule.
 */
object LockClock {
    /** Position 0 is the top, as the clock always was; 100 is the bottom of its room, above Tap to unlock. */
    const val POSITION_MAX = 100
    const val POSITION_DEFAULT = 0
    /** The slider moves in steps of 5%, fine enough to place it by eye. */
    const val POSITION_STEP = 5
    /** The least room left between a lowered clock and what rests under it, or the room's bottom. */
    const val CLEARANCE_DP = 24

    /** In sp, so it still grows with the system font size. 76 is the size it always had. */
    const val SIZE_MIN = 56
    const val SIZE_MAX = 120
    const val SIZE_DEFAULT = 76

    /**
     * How far below the top the clock (the date and the time together, [clockHeight] tall)
     * wants to rest in a room [roomHeight] tall, for [position] from 0 to [POSITION_MAX]. At the
     * most, its bottom stays [clearance] above the room's bottom.
     */
    fun wanted(position: Int, roomHeight: Int, clockHeight: Int, clearance: Int): Int {
        val p = position.coerceIn(0, POSITION_MAX) / POSITION_MAX.toFloat()
        val lowest = roomHeight - clearance - clockHeight
        return maxOf(0, (lowest * p).roundToInt())
    }

    /**
     * Where the clock rests: where it [wanted] to, or higher, so its bottom stays [clearance]
     * above [below], the top of whatever rests under it (the Pile, a player, a call). It never
     * goes above the top.
     */
    fun rest(wanted: Int, clockHeight: Int, below: Int, clearance: Int): Int =
        wanted.coerceAtMost(below - clearance - clockHeight).coerceAtLeast(0)

    /**
     * The clock's typeface (ADR 0063): a weight of the system font, or its serif or monospace
     * family, which every phone has, so nothing is bundled or downloaded. [key] is what's saved.
     */
    enum class Style(val key: String, val family: String?, val weight: Int) {
        /** The weight the clock always had. */
        STANDARD("standard", null, 500),
        THIN("thin", null, 200),
        HEAVY("heavy", null, 800),
        SERIF("serif", "serif", 400),
        MONO("mono", "monospace", 400);

        companion object {
            fun of(key: String?): Style = entries.firstOrNull { it.key == key } ?: STANDARD
        }
    }

    /** Which side the date and the clock line up on (ADR 0063); centred, as they always were, unless moved. */
    enum class Align(val key: String) {
        START("start"),
        CENTRE("centre"),
        END("end");

        companion object {
            fun of(key: String?): Align = entries.firstOrNull { it.key == key } ?: CENTRE
        }
    }

    /** The clock and date colour the view always had. */
    const val COLOUR_DEFAULT = 0xFFFFFFFF.toInt()

    /**
     * The colours offered for the clock and the date: white first, then pale tints that still read
     * over a dark wallpaper, and a near-black for a light one.
     */
    val COLOURS = listOf(
        COLOUR_DEFAULT,
        0xFFFFE6BF.toInt(),
        0xFFFFC7D9.toInt(),
        0xFFC6F2D8.toInt(),
        0xFFBFE0FF.toInt(),
        0xFFD9CCFF.toInt(),
        0xFF1C1B20.toInt(),
    )

    /** Whether text in [colour] wants a light shadow instead of a dark one to stand off the wallpaper. */
    fun dark(colour: Int): Boolean {
        val r = (colour shr 16) and 0xFF
        val g = (colour shr 8) and 0xFF
        val b = colour and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000 < 128
    }
}
