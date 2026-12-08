// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

/**
 * When Search shows Tab rows (ADR 0038): a query asking for a new tab or a new private tab,
 * optionally with a browser's name before or after it ("chrome incognito", "new tab fire").
 */
object TabMatch {
    enum class Kind { NEW, PRIVATE }

    /**
     * What a query asks for: the kinds of tab, and the words left over, which must name the
     * browser. [names] is empty when no browser was named, and every browser that can open the
     * tab gets a row.
     */
    class Ask(val kinds: Set<Kind>, val names: List<String>) {
        /** True when every leftover word starts a word of [browser]'s name. */
        fun names(browser: String): Boolean {
            if (names.isEmpty()) return true
            val words = AppMatch.fold(browser).split(WORD_BREAK).filter { it.isNotEmpty() }
            return names.all { n -> words.any { it.startsWith(n) } }
        }
    }

    private val PHRASES: List<Pair<String, Kind>> = listOf(
        "new tab" to Kind.NEW,
        "tab" to Kind.NEW,
        "new incognito tab" to Kind.PRIVATE,
        "incognito tab" to Kind.PRIVATE,
        "new private tab" to Kind.PRIVATE,
        "private tab" to Kind.PRIVATE,
        "new inprivate tab" to Kind.PRIVATE,
        "inprivate tab" to Kind.PRIVATE,
    )

    /** Shorter than this, a query is too likely the start of something else ("in", "ta"). */
    private const val MIN = 3

    /** A browser's name can be at most this many words of the query ("samsung internet"). */
    private const val MAX_NAME_WORDS = 2

    /** What [query] asks for, or null when it isn't asking for a tab. */
    fun ask(query: String): Ask? {
        val words = AppMatch.fold(query).split(WORD_BREAK).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        // The tab words are one run of the query: the longest run that starts a phrase wins,
        // and what's before or after it is the browser's name.
        for (len in words.size downTo 1) {
            for (start in 0..words.size - len) {
                val names = words.subList(0, start) + words.subList(start + len, words.size)
                if (names.size > MAX_NAME_WORDS) continue
                val kinds = kinds(words.subList(start, start + len).joinToString(" "))
                if (kinds.isNotEmpty()) return Ask(kinds, names)
            }
        }
        return null
    }

    private fun kinds(run: String): Set<Kind> {
        if (run.length < MIN) return emptySet()
        // "new" alone starts too many other searches (new york, new balance).
        if ("new ".startsWith(run)) return emptySet()
        return PHRASES.filter { (phrase, _) -> phrase.startsWith(run) }.mapTo(LinkedHashSet()) { it.second }
    }

    private val WORD_BREAK = Regex("[^\\p{L}\\p{N}]+")
}
