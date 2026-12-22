package app.chronotif.core

import app.chronotif.EdgeHandle
import app.chronotif.Prefs
import app.chronotif.core.HandleCount.Room
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandleCountTest {
    private val shapes = listOf(
        Prefs.SHAPE_TAB, Prefs.SHAPE_HALF_SMALL, Prefs.SHAPE_HALF_LARGE, Prefs.SHAPE_CIRCLE, Prefs.SHAPE_BUTTON,
    )
    private val looks = listOf(Prefs.LOOK_FROSTED, Prefs.LOOK_SOLID)

    private fun sizeDp(shape: Int, look: Int, percent: Int) = HandleCount.sizeDp(EdgeHandle.countRoom(shape, look), percent)

    /** Width and height of "99" at [s] dp in the handle's semi-bold digits (about 0.57 em and 0.73 em). */
    private fun box(s: Float) = (2 * 0.57f * s) to (0.73f * s)

    /** How far in dp the corner of "99" at [s] is from the middle of a circle it sits in, over that circle's clear radius. */
    private fun clearInCircle(s: Float, radius: Float): Float {
        val (w, h) = box(s)
        return radius - hypot(w / 2, h / 2)
    }

    /**
     * The space in dp left around the widest number at [s], worked out from the Shape's size
     * (EdgeHandle.size) and the strokes and badge that EdgeHandle draws, so a change to a Shape's
     * size or a stroke shows up here. The number must stay clear of the edge by at least 1 dp.
     */
    private fun clearance(shape: Int, look: Int, s: Float): Float {
        val solid = look == Prefs.LOOK_SOLID
        val (w, _) = EdgeHandle.size(shape)
        val (bw, bh) = box(s)
        return when (shape) {
            // The Subtle Tab's badge is a 9 dp radius circle; the Bold Tab is solid across its width.
            Prefs.SHAPE_TAB -> if (solid) w - bw else clearInCircle(s, 9f)
            // A ring of 0.3 of the square, its stroke and a 1 dp contrast edge.
            Prefs.SHAPE_BUTTON -> clearInCircle(s, w * 0.3f - (if (solid) 3 else 2) / 2f - 1f)
            Prefs.SHAPE_CIRCLE -> clearInCircle(s, w / 2f - 1f - (if (solid) 4 else 3) - 1f)
            else -> {
                // A circle centred on the screen edge with the number 0.4 of the width in from it:
                // the corner nearest the ring, and the corner nearest the screen edge.
                val stroke = if (solid) 4 else 3
                val inner = w - 1f - stroke - 1f
                val ring = inner - hypot(0.4f * w + bw / 2, bh / 2)
                val screenEdge = 0.4f * w - bw / 2
                minOf(ring, screenEdge)
            }
        }
    }

    @Test
    fun theUsualSizeIsTodaysNumberToThePixel() {
        for (density in listOf(1f, 1.5f, 2f, 2.625f, 2.75f, 3f, 3.5f)) {
            val today = (11 * density).roundToInt().toFloat()
            for (shape in shapes) for (look in looks)
                assertEquals(today, HandleCount.px(sizeDp(shape, look, HandleCount.DEFAULT_PERCENT), density), 0f)
        }
    }

    @Test
    fun theNumberGrowsWithTheSettingWhereItFits() {
        assertEquals(8.8f, sizeDp(Prefs.SHAPE_CIRCLE, Prefs.LOOK_SOLID, 80), 0.001f)
        assertEquals(17.6f, sizeDp(Prefs.SHAPE_CIRCLE, Prefs.LOOK_SOLID, 160), 0.001f)
        assertEquals(17.6f, sizeDp(Prefs.SHAPE_BUTTON, Prefs.LOOK_FROSTED, 160), 0.001f)
        assertEquals(15.5f, sizeDp(Prefs.SHAPE_BUTTON, Prefs.LOOK_SOLID, 160), 0f)
    }

    @Test
    fun theNumberHeldToItsRoomNeverSpillsOutOfAnyShape() {
        for (shape in shapes) for (look in looks) for (percent in HandleCount.MIN_PERCENT..HandleCount.MAX_PERCENT step HandleCount.STEP_PERCENT) {
            val s = sizeDp(shape, look, percent)
            assertTrue("shape $shape look $look at $percent%: ${clearance(shape, look, s)} dp clear",
                clearance(shape, look, s) >= 1f)
        }
    }

    @Test
    fun aRoomThatIsCappedWouldSpillAtTheFullSize() {
        // Each cap is there for a reason: without it, 160% would leave under 1 dp.
        val full = HandleCount.MAX_PERCENT * HandleCount.BASE_DP / 100f
        for ((shape, look) in listOf(
            Prefs.SHAPE_TAB to Prefs.LOOK_FROSTED, Prefs.SHAPE_TAB to Prefs.LOOK_SOLID,
            Prefs.SHAPE_HALF_SMALL to Prefs.LOOK_FROSTED, Prefs.SHAPE_BUTTON to Prefs.LOOK_SOLID,
        )) {
            assertTrue("shape $shape look $look", clearance(shape, look, full) < 1.5f)
            assertTrue(EdgeHandle.countRoom(shape, look).capDp < full)
        }
    }

    @Test
    fun noCapIsBelowTheUsualSizeAndASettingOutsideTheRangeIsHeldToIt() {
        for (room in Room.entries) assertTrue(room.capDp >= HandleCount.BASE_DP)
        assertEquals(8.8f, sizeDp(Prefs.SHAPE_CIRCLE, Prefs.LOOK_SOLID, 10), 0.001f)
    }
}
