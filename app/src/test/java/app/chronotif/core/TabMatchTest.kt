// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import app.chronotif.core.TabMatch.Kind.NEW
import app.chronotif.core.TabMatch.Kind.PRIVATE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabMatchTest {
    private fun kinds(q: String) = TabMatch.ask(q)?.kinds

    @Test fun newTabAndItsStart() {
        assertEquals(setOf(NEW), kinds("new tab"))
        assertEquals(setOf(NEW), kinds("New Tab"))
        assertEquals(setOf(NEW), kinds("new t"))
        assertEquals(setOf(NEW), kinds("tab"))
    }

    @Test fun privateTabByAnyOfItsNames() {
        assertEquals(setOf(PRIVATE), kinds("incognito"))
        assertEquals(setOf(PRIVATE), kinds("inc"))
        assertEquals(setOf(PRIVATE), kinds("new incognito tab"))
        assertEquals(setOf(PRIVATE), kinds("new i"))
        assertEquals(setOf(PRIVATE), kinds("private"))
        assertEquals(setOf(PRIVATE), kinds("priv"))
        assertEquals(setOf(PRIVATE), kinds("private tab"))
        assertEquals(setOf(PRIVATE), kinds("inprivate"))
    }

    @Test fun tooShortOrJustNewIsNothing() {
        assertNull(kinds("in"))
        assertNull(kinds("ta"))
        assertNull(kinds("new"))
        assertNull(kinds("new "))
        assertNull(kinds("   "))
        assertNull(kinds("netflix"))
        assertNull(kinds("tables"))
    }

    @Test fun aBrowserNameBeforeOrAfter() {
        val a = TabMatch.ask("chrome incognito")!!
        assertEquals(setOf(PRIVATE), a.kinds)
        assertTrue(a.names("Chrome"))
        assertFalse(a.names("Firefox"))

        val b = TabMatch.ask("new tab fire")!!
        assertEquals(setOf(NEW), b.kinds)
        assertTrue(b.names("Firefox"))
        assertFalse(b.names("Brave"))

        assertTrue(TabMatch.ask("samsung internet new tab")!!.names("Samsung Internet"))
    }

    @Test fun noNameMeansEveryBrowser() {
        val a = TabMatch.ask("incognito")!!
        assertTrue(a.names("Chrome"))
        assertTrue(a.names("Firefox"))
    }

    @Test fun otherWordsMustNameTheBrowser() {
        // "private" starts a phrase, but "photos" names no browser, so no row shows.
        val a = TabMatch.ask("private photos")!!
        assertFalse(a.names("Chrome"))
        assertNull("Too many other words", TabMatch.ask("my private diary notes"))
    }
}
