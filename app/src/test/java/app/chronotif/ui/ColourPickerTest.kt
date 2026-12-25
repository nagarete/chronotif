// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.robolectric.RuntimeEnvironment
import app.chronotif.R
import app.chronotif.core.Appearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The colour picker's Hex code field (ADR 0067) and colour wheel (ADR 0071). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ColourPickerTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } } ?: emptyList())
    private fun field(p: ColourPicker) = views(p).filterIsInstance<EditText>().single()
    private fun shownTexts(p: ColourPicker) = views(p).filterIsInstance<TextView>()
        .filter { it !is EditText && it.visibility == View.VISIBLE }.map { it.text.toString() }

    @Test fun `the field starts at the colour in use`() {
        val p = ColourPicker(context, Appearance.Custom(0, 0, 0, exact = 0x3A7BD5), readable = false)
        assertEquals("#3A7BD5", field(p).text.toString())
    }

    @Test fun `a handle colour takes any code exactly as typed`() {
        val p = ColourPicker(context, Appearance.Custom.DEFAULT, readable = false)
        field(p).setText("#FFFF00")
        assertEquals(0xFFFF00, p.rgb)
        field(p).setText("000000")
        assertEquals(0x000000, p.rgb)
    }

    private fun wheel(p: ColourPicker) = views(p).single { it.contentDescription == "Colour wheel" }
    private fun laidOut(p: ColourPicker) = wheel(p).also {
        p.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        p.layout(0, 0, 400, p.measuredHeight)
    }
    private fun touch(v: View, x: Float, y: Float): Boolean {
        val e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
        return v.dispatchTouchEvent(e).also { e.recycle() }
    }

    @Test fun `a touch on the wheel picks hue by direction and vividness by distance`() {
        val p = ColourPicker(context, Appearance.Custom(120, 50, 50, exact = 0x40BF40), readable = false)
        val w = laidOut(p)
        touch(w, w.width / 2f, 1f)
        assertEquals(0xFF0000, p.rgb)
        assertEquals("#FF0000", field(p).text.toString())
        touch(w, w.width / 2f, w.height - 1f)
        assertEquals(0x00FFFF, p.rgb)
        // The middle is grey and keeps the hue, so going back out by the action is cyan again.
        touch(w, w.width / 2f, w.height / 2f)
        assertEquals(0x808080, p.rgb)
        repeat(10) { w.performAccessibilityAction(R.id.colour_more_vivid, null) }
        assertEquals(0x00FFFF, p.rgb)
    }

    @Test fun `a touch in the corner beside the wheel changes nothing`() {
        val p = ColourPicker(context, Appearance.Custom(120, 50, 50, exact = 0x40BF40), readable = false)
        val w = laidOut(p)
        assertFalse(touch(w, w.width / 2f - w.height / 2f + 1, 1f))
        assertEquals(0x40BF40, p.rgb)
    }

    @Test fun `a typed code moves the wheel`() {
        val p = ColourPicker(context, Appearance.Custom.DEFAULT, readable = false)
        field(p).setText("#00FF00")
        assertEquals("Hue 120°, Vividness 100%", wheel(p).stateDescription.toString())
    }

    @Test fun `an accent from the wheel stays in the readable range`() {
        val p = ColourPicker(context, Appearance.Custom(0, 100, 100))
        val w = laidOut(p)
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val r = w.height / 2f - 2
            touch(w, w.width / 2f + r * Math.sin(a).toFloat(), w.height / 2f - r * Math.cos(a).toFloat())
            assertTrue(Appearance.hex(p.rgb), Appearance.luminance(p.rgb) in 0.08..0.46)
        }
    }

    @Test fun `half a code changes nothing`() {
        val p = ColourPicker(context, Appearance.Custom(0, 0, 0, exact = 0x3A7BD5), readable = false)
        field(p).setText("#FF")
        assertEquals(0x3A7BD5, p.rgb)
    }

    @Test fun `an accent code that reads on cards is kept with no note`() {
        val p = ColourPicker(context, Appearance.Custom.DEFAULT)
        field(p).setText("#3A7BD5")
        assertEquals(0x3A7BD5, p.rgb)
        assertFalse(shownTexts(p).any { it.startsWith("Shown as") })
    }

    @Test fun `an accent code too light moves to a readable shade and says so`() {
        val p = ColourPicker(context, Appearance.Custom.DEFAULT)
        field(p).setText("#FFFF00")
        val used = Appearance.hex(p.rgb)
        assertTrue(used != "#FFFF00")
        assertTrue(shownTexts(p).toString(), shownTexts(p).any { it.startsWith("Shown as $used") })
        // Done typing, the field shows the colour in use.
        field(p).onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
        assertEquals(used, field(p).text.toString())
    }

    @Test fun `characters other than hex digits are not taken`() {
        val p = ColourPicker(context, Appearance.Custom.DEFAULT, readable = false)
        field(p).setText("#12zz34")
        assertEquals("#1234", field(p).text.toString())
        // Pasted with a space in front, a whole code still fits.
        field(p).setText(" #3A7BD5")
        assertEquals(0x3A7BD5, p.rgb)
    }
}
