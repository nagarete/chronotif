// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

/** What one app titles its Mark as read and Archive buttons, in every language it has here (ADR 0072). */
class ButtonTitles(val markRead: Set<String>, val archive: Set<String>) {

    /** The names of the string resources an app titles its buttons with; [others] are buttons never to take for these. */
    class Names(val markRead: List<String>, val archive: List<String>, val others: List<String>)

    companion object {
        val NONE = ButtonTitles(emptySet(), emptySet())

        /** The titles [names] have in each of [languages], each a lookup by name that gives null for one the app lacks. */
        fun of(names: Names, languages: Sequence<(String) -> String?>): ButtonTitles {
            val markRead = HashSet<String>()
            val archive = HashSet<String>()
            val others = HashSet<String>()
            for (text in languages) {
                names.markRead.mapNotNullTo(markRead, text)
                names.archive.mapNotNullTo(archive, text)
                names.others.mapNotNullTo(others, text)
            }
            // One language's Archive may be another's Delete. A title that could be either is neither.
            return ButtonTitles(markRead - others - archive, archive - others - markRead)
        }
    }
}
