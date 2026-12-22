package app.chronotif.core

import app.chronotif.Prefs

/**
 * The size of the number on the edge handle (ADR 0089). The handle keeps its size, so the number
 * grows inside it and stops where it would spill out of the shape.
 */
object HandleCount {
    /** The number's size in dp at 100%. */
    const val BASE_DP = 11f

    const val MIN_PERCENT = 80
    const val MAX_PERCENT = 160
    const val DEFAULT_PERCENT = 100
    const val STEP_PERCENT = 10

    /**
     * The largest size in dp that the widest number the handle draws, "99", still fits in. Measured on the
     * chronotif36 emulator, keeping about 2 dp clear on each side: the Subtle Tab's badge is an 18 dp
     * circle, the Bold Tab is 20 dp wide, the small half circle is 28 dp wide and ends at the screen
     * edge, and the other rings have room for 160%.
     */
    fun capDp(shape: Int, look: Int): Float = when {
        shape == Prefs.SHAPE_TAB && look == Prefs.LOOK_SOLID -> 14f
        shape == Prefs.SHAPE_TAB -> 12f
        shape == Prefs.SHAPE_HALF_SMALL -> 14.5f
        else -> MAX_PERCENT * BASE_DP / 100f
    }

    /** The number's size in dp for a [percent] setting, held to what fits in [shape] in [look]. */
    fun sizeDp(shape: Int, look: Int, percent: Int): Float =
        minOf(BASE_DP * percent.coerceIn(MIN_PERCENT, MAX_PERCENT) / 100f, capDp(shape, look))
}
