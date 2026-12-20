// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ButtonTitlesTest {
    private val names = ButtonTitles.Names(markRead = listOf("read"), archive = listOf("archive", "archive_imap"), others = listOf("delete"))

    private fun titles(vararg languages: Map<String, String>, all: Boolean = true) =
        ButtonTitles.Reader(names).apply { for (texts in languages) add(texts::get) }.titles(all)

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

    @Test
    fun untilEveryLanguageIsInACardWithAnUnknownTitleIsLeftAlone() {
        val english = mapOf("read" to "Mark as read", "archive" to "Archive", "delete" to "Delete")
        val some = titles(english, all = false)
        assertEquals(setOf("Archive"), some.archive)
        assertTrue(some.covers(listOf("Delete", "Mark as read")))
        // "Archive" might be this other language's word for Delete.
        assertFalse(some.covers(listOf("Archive", "Als gelesen markieren")))
        assertTrue(titles(english).covers(listOf("Archive", "Als gelesen markieren")))
    }

    @Test
    fun whileOnlySomeLanguagesAreInATitleAnotherButtonAlsoHasIsLeftOut() {
        val some = titles(mapOf("archive" to "Remove", "delete" to "Remove", "read" to "Mark as read"), all = false)
        assertEquals(emptySet<String>(), some.archive)
        assertEquals(setOf("Mark as read"), some.markRead)
    }

    @Test
    fun deleteHasItsOwnTitlesAndNeverAnotherButtons() {
        val names = ButtonTitles.Names(markRead = listOf("read"), archive = listOf("archive"), others = listOf("reply"), delete = listOf("delete"))
        val t = ButtonTitles.Reader(names).apply {
            add(mapOf("read" to "Mark as read", "archive" to "Archive", "delete" to "Delete", "reply" to "Reply")::get)
            add(mapOf("read" to "Gelesen", "archive" to "Archivieren", "delete" to "Archivieren", "reply" to "Antworten")::get)
        }.titles(all = true)
        assertEquals(setOf("Delete"), t.delete)
        assertFalse("A title that is also Archive is neither", "Archivieren" in t.delete || "Archivieren" in t.archive)
    }
}
