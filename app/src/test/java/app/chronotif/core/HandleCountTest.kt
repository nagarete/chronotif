package app.chronotif.core

import app.chronotif.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandleCountTest {
    private val shapes = listOf(
        Prefs.SHAPE_TAB, Prefs.SHAPE_HALF_SMALL, Prefs.SHAPE_HALF_LARGE, Prefs.SHAPE_CIRCLE, Prefs.SHAPE_BUTTON,
    )
    private val looks = listOf(Prefs.LOOK_FROSTED, Prefs.LOOK_SOLID)

    @Test
    fun theUsualSizeIsTodaysNumber() {
        for (shape in shapes) for (look in looks)
            assertEquals(11f, HandleCount.sizeDp(shape, look, HandleCount.DEFAULT_PERCENT), 0f)
    }

    @Test
    fun theNumberGrowsWithTheSettingWhereItFits() {
        assertEquals(8.8f, HandleCount.sizeDp(Prefs.SHAPE_CIRCLE, Prefs.LOOK_SOLID, 80), 0.001f)
        assertEquals(17.6f, HandleCount.sizeDp(Prefs.SHAPE_CIRCLE, Prefs.LOOK_SOLID, 160), 0.001f)
        assertEquals(17.6f, HandleCount.sizeDp(Prefs.SHAPE_BUTTON, Prefs.LOOK_FROSTED, 160), 0.001f)
    }

    @Test
    fun theTabHoldsTheNumberToItsBadgeAndItsWidth() {
        assertEquals(12f, HandleCount.sizeDp(Prefs.SHAPE_TAB, Prefs.LOOK_FROSTED, 160), 0f)
        assertEquals(14f, HandleCount.sizeDp(Prefs.SHAPE_TAB, Prefs.LOOK_SOLID, 160), 0f)
        assertEquals(11f, HandleCount.sizeDp(Prefs.SHAPE_TAB, Prefs.LOOK_FROSTED, 100), 0f)
    }

    @Test
    fun theSmallHalfCircleHoldsTheNumberInsideItsWidth() {
        assertEquals(14.5f, HandleCount.sizeDp(Prefs.SHAPE_HALF_SMALL, Prefs.LOOK_FROSTED, 160), 0f)
        assertEquals(17.6f, HandleCount.sizeDp(Prefs.SHAPE_HALF_LARGE, Prefs.LOOK_FROSTED, 160), 0.001f)
    }

    @Test
    fun noCapIsBelowTheUsualSizeAndASettingOutsideTheRangeIsHeldToIt() {
        for (shape in shapes) for (look in looks) assertTrue(HandleCount.capDp(shape, look) >= HandleCount.BASE_DP)
        assertEquals(8.8f, HandleCount.sizeDp(Prefs.SHAPE_CIRCLE, Prefs.LOOK_SOLID, 10), 0.001f)
    }
}
