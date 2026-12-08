// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

/**
 * Search's Mixed layout (ADR 0039): apps, contacts, Settings pages, calendar events and Files in
 * one list, ranked by how well each one's name matches what was typed. Like [AppMatch], it ranks
 * by the name, not by time: results aren't notifications.
 *
 * The rule, best first:
 * 1. by [tier]: the whole name is the query, then the name starts with it, then a later word
 *    does, then it's inside a word, then a match on something other than the name ([OTHER]);
 * 2. within a tier, the kinds take turns in Grouped's order (an app, a contact, a page, an
 *    event, a file, then the next app…), so one kind with many matches doesn't fill the list;
 * 3. within a kind, the order its own section has in Grouped (apps and contacts alphabetical,
 *    pages in their list's order, events soonest, Files newest).
 */
object SearchMix {
    /** In Grouped's order of sections, which breaks ties between kinds. */
    enum class Kind { APP, CONTACT, SETTING, EVENT, FILE }

    /** Rows shown before "Show more", and how many more each tap shows. */
    const val SHOWN = 8
    const val MORE = 30

    /** A match on something other than the name: a contact's number, a song's artist or album, a file name holding every typed word apart. */
    const val OTHER = 4

    class Hit<out T>(val kind: Kind, val tier: Int, val item: T)

    /**
     * 0: [key] is the query. 1: it starts with it. 2: a later word does. 3: the query is inside
     * a word. null: no match. [foldedQuery] is already [AppMatch.fold]ed.
     */
    fun tier(key: AppMatch.Key, foldedQuery: String): Int? {
        if (foldedQuery.isEmpty()) return null
        if (key.folded == foldedQuery) return 0
        return AppMatch.tier(key, foldedQuery)?.plus(1)
    }

    /** The best [tier] among a result's names (a page's name and its other words, a file's name and its title). */
    fun best(keys: List<AppMatch.Key>, foldedQuery: String): Int? = keys.mapNotNull { tier(it, foldedQuery) }.minOrNull()

    /**
     * The one list. [hits] holds each kind's hits in that kind's own order; kinds may come in any
     * order and interleaved. Cheap enough to run on every query: a stable sort of a few dozen.
     */
    fun <T> mix(hits: List<Hit<T>>): List<Hit<T>> {
        // A hit's place in its kind's own order, counted within its tier: the round it's dealt in.
        val turn = HashMap<Pair<Kind, Int>, Int>()
        return hits.map { h ->
            val k = h.kind to h.tier
            val n = turn.getOrDefault(k, 0)
            turn[k] = n + 1
            Triple(h, n, h.kind.ordinal)
        }.sortedWith(compareBy({ it.first.tier }, { it.second }, { it.third })).map { it.first }
    }
}
