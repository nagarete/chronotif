// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import app.chronotif.core.SearchMix.Hit
import app.chronotif.core.SearchMix.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchMixTest {
    private fun tier(name: String, query: String) = SearchMix.tier(AppMatch.Key(name), AppMatch.fold(query))

    @Test fun theWholeNameBeatsItsStartWhichBeatsALaterWordWhichBeatsTheMiddle() {
        assertEquals(0, tier("Budi", "budi"))
        assertEquals(1, tier("Budiman Shop", "budi"))
        assertEquals(2, tier("Lunch with Budi", "budi"))
        assertEquals(3, tier("Kambudia", "budi"))
        assertNull(tier("Maya", "budi"))
    }

    @Test fun caseAndAccentsDontMatter() {
        assertEquals(0, tier("Café", "CAFE"))
    }

    @Test fun aResultWithSeveralNamesTakesItsBest() {
        val keys = listOf("Network & internet", "wifi", "wi-fi").map(AppMatch::Key)
        assertEquals(0, SearchMix.best(keys, "wifi"))
        assertEquals(1, SearchMix.best(keys, "net"))
        assertNull(SearchMix.best(keys, "bluetooth"))
    }

    private fun names(hits: List<Hit<String>>) = SearchMix.mix(hits).map { it.item }

    @Test fun aBetterMatchComesFirstWhateverItsKind() {
        val hits = listOf(
            Hit(Kind.APP, 1, "Budiman Shop"),
            Hit(Kind.CONTACT, 0, "Budi"),
            Hit(Kind.FILE, 2, "Photos of budi.jpg"),
        )
        assertEquals(listOf("Budi", "Budiman Shop", "Photos of budi.jpg"), names(hits))
    }

    @Test fun withinATierKindsTakeTurnsInGroupedOrder() {
        val hits = listOf(
            Hit(Kind.FILE, 1, "song.mp3"),
            Hit(Kind.APP, 1, "Shopee"),
            Hit(Kind.APP, 1, "Signal"),
            Hit(Kind.APP, 1, "Spotify"),
            Hit(Kind.CONTACT, 1, "Sari"),
            Hit(Kind.CONTACT, 1, "Sinta"),
            Hit(Kind.SETTING, 1, "Sound"),
        )
        assertEquals(listOf("Shopee", "Sari", "Sound", "song.mp3", "Signal", "Sinta", "Spotify"), names(hits))
    }

    @Test fun eachKindKeepsItsOwnOrder() {
        // Files come newest first, not alphabetical; events soonest first.
        val hits = listOf(
            Hit(Kind.FILE, 1, "zebra.pdf"),
            Hit(Kind.FILE, 1, "apple.pdf"),
            Hit(Kind.EVENT, 1, "Zumba"),
            Hit(Kind.EVENT, 1, "Allergist"),
        )
        assertEquals(listOf("Zumba", "zebra.pdf", "Allergist", "apple.pdf"), names(hits))
    }

    @Test fun turnsAreCountedWithinATier() {
        // The contact's second-tier hit doesn't lose its turn to the apps' first-tier ones.
        val hits = listOf(
            Hit(Kind.APP, 1, "Maps"),
            Hit(Kind.APP, 1, "Mail"),
            Hit(Kind.APP, 2, "Google Maps"),
            Hit(Kind.CONTACT, 2, "Ibu Maya"),
        )
        assertEquals(listOf("Maps", "Mail", "Google Maps", "Ibu Maya"), names(hits))
    }

    @Test fun nothingIn() {
        assertEquals(emptyList<String>(), names(emptyList()))
    }
}
