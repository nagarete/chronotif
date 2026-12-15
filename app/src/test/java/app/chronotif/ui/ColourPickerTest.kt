// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.robolectric.RuntimeEnvironment
import app.chronotif.core.Appearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The colour picker's Hex code field (ADR 0067). */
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
    }
}
