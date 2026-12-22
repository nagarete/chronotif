package app.chronotif.core

import kotlin.math.roundToInt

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

    /** What the number sits in, which decides how big it can grow. */
    enum class Room(
        /** The largest size in dp that the widest number the handle draws, "99", still fits in. */
        val capDp: Float,
    ) {
        /**
         * Measured on the chronotif36 emulator with a two-digit number, keeping about 1.5 dp clear
         * inside the 18 dp badge of the Subtle Tab, the 20 dp Bold Tab, the 28 dp small half circle (it
         * ends at the screen edge) and the Bold Button's 25 dp ring.
         */
        TAB_BADGE(11.5f),
        TAB_SOLID(14f),
        SMALL_HALF(14.5f),
        BUTTON_BOLD(15.5f),

        /** The circle, the large half circle and the Subtle Button have room for 160%. */
        ROOMY(MAX_PERCENT * BASE_DP / 100f),
    }

    /** The number's size in dp for a [percent] setting, held to what fits in [room]. */
    fun sizeDp(room: Room, percent: Int): Float =
        minOf(BASE_DP * percent.coerceIn(MIN_PERCENT, MAX_PERCENT) / 100f, room.capDp)

    /** [dp] in pixels, rounded as the rest of the app rounds dp, so 100% is the size it always was. */
    fun px(dp: Float, density: Float): Float = (dp * density).roundToInt().toFloat()
}
