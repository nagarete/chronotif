// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

/**
 * What one app titles its Mark as read, Archive and Delete buttons, in the languages read so far (ADR 0072).
 *
 * [only] is null once every language the app has here is in. Until then it is every title the app
 * gives a button in the languages that are, and a card counts only when all its titles are among
 * them: one that isn't may be in another language, where the same word could be another button.
 */
class ButtonTitles(
    val markRead: Set<String>, val archive: Set<String>, val only: Set<String>? = null, val delete: Set<String> = emptySet(),
) {

    /** Whether a card whose buttons are titled [titles] can be gone by. */
    fun covers(titles: List<String>): Boolean = only == null || only.containsAll(titles)

    /** The names of the string resources an app titles its buttons with; [others] are buttons never to take for these. */
    class Names(val markRead: List<String>, val archive: List<String>, val others: List<String>, val delete: List<String> = emptyList())

    /** Gathers the titles [names] have, one language at a time. */
    class Reader(private val names: Names) {
        private val markRead = HashSet<String>()
        private val archive = HashSet<String>()
        private val delete = HashSet<String>()
        private val others = HashSet<String>()

        /** Adds a language: [text] looks a name up in it, and gives null for one the app lacks. */
        fun add(text: (String) -> String?) {
            names.markRead.mapNotNullTo(markRead, text)
            names.archive.mapNotNullTo(archive, text)
            names.delete.mapNotNullTo(delete, text)
            names.others.mapNotNullTo(others, text)
        }

        /**
         * The titles so far; [all] when no language is left. One language's Archive may be another's
         * Delete, so a title that could be either is neither.
         */
        fun titles(all: Boolean) = ButtonTitles(markRead - others - archive - delete, archive - others - markRead - delete,
            if (all) null else markRead + archive + delete + others, delete - others - markRead - archive)
    }
}
