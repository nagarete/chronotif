// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ButtonTitlesTest {
    private val names = ButtonTitles.Names(markRead = listOf("read"), archive = listOf("archive", "archive_imap"), others = listOf("delete"))

    private fun titles(vararg languages: Map<String, String>) =
        ButtonTitles.of(names, languages.asSequence().map { texts -> { name: String -> texts[name] } })

    @Test
    fun titlesCoverEveryLanguageAndEveryName() {
        val t = titles(
            mapOf("read" to "Mark as read", "archive" to "Archive", "archive_imap" to "Archive", "delete" to "Delete"),
            mapOf("read" to "Als gelesen markieren", "archive" to "Archivieren", "archive_imap" to "Ins Archiv", "delete" to "Löschen"),
        )
        assertEquals(setOf("Mark as read", "Als gelesen markieren"), t.markRead)
        assertEquals(setOf("Archive", "Archivieren", "Ins Archiv"), t.archive)
    }

    @Test
    fun aTitleAnotherButtonAlsoHasIsLeftOut() {
        val t = titles(mapOf("archive" to "Remove", "delete" to "Delete"), mapOf("archive" to "Archiv", "delete" to "Remove"))
        assertEquals(setOf("Archiv"), t.archive)
    }

    @Test
    fun aNameTheAppNoLongerHasFindsNothing() {
        assertEquals(emptySet<String>(), titles(mapOf("archive" to "Archive")).markRead)
    }
}
