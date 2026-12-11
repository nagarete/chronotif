// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import java.time.Instant

/**
 * One exchange-rate source's download state (ADR 0008, ADR 0052): its saved copy, when to fetch
 * again, and who waits for a fetch under way. Everything but [fetch] runs on the caller's thread
 * (Search's main thread); [fetch] runs inside [background] and its result comes back through [post].
 */
class RateFeed(
    /** Mirrors of one file, tried in order. */
    private val urls: List<String>,
    private val isStale: (Money.Rates, Instant) -> Boolean,
    /** How often to look again when newer rates are due but a stale copy came back. */
    private val recheckMs: Long,
    private val store: Store,
    /** Downloads and parses one URL: null or a throw when it failed. */
    private val fetch: (String) -> Money.Rates?,
    private val clock: () -> Long,
    private val background: (() -> Unit) -> Unit,
    private val post: (() -> Unit) -> Unit,
    private val log: (String, Throwable) -> Unit = { _, _ -> },
) {
    /** Where the saved copy lives, in [Money.encode]'s form. */
    interface Store {
        var saved: String?
        var fetchedAt: Long
    }

    var fetching = false
        private set
    private var failedAt = 0L
    /** Everyone to tell when the download under way ends; a second Search may ask while it runs. */
    private val waiting = LinkedHashSet<() -> Unit>()

    private var decodedFrom: String? = null
    private var decoded: Money.Rates? = null

    /** The saved rates, decoded once per saved copy, since Search asks on every key typed. */
    val rates: Money.Rates?
        get() {
            val s = store.saved
            if (s != decodedFrom) {
                decoded = Money.decode(s)
                decodedFrom = s
            }
            return decoded
        }

    /** The last download failed, none is under way, and there's nothing saved to fall back on. */
    val failed: Boolean get() = !fetching && failedAt != 0L && rates == null

    /**
     * Downloads fresh rates if newer ones should be out. A download that brings back rates still due
     * for an update is tried again only after [recheckMs]; one that fails, after [RETRY_MS]. [done]
     * runs through [post] when a download ends, whether it worked or not, and also when one already
     * under way ends.
     */
    fun refreshIfStale(done: () -> Unit) {
        if (fetching) {
            waiting += done
            return
        }
        val now = clock()
        val saved = rates
        if (saved != null && (!isStale(saved, Instant.ofEpochMilli(now)) || now - store.fetchedAt < recheckMs)) return
        if (now - failedAt < RETRY_MS) return
        fetching = true
        waiting += done
        background {
            val got = newest(Instant.ofEpochMilli(now))
            post {
                fetching = false
                if (got != null) {
                    // A mirror's copy older than the saved one doesn't replace it.
                    val keep = rates?.takeIf { it.date > got.date } ?: got
                    store.saved = Money.encode(keep)
                    store.fetchedAt = clock()
                    failedAt = 0L
                } else {
                    failedAt = clock()
                }
                val tell = waiting.toList()
                waiting.clear()
                tell.forEach { it() }
            }
        }
    }

    /**
     * The newest copy among the mirrors. The next mirror is asked when one fails, and also when one
     * answers with rates already due for an update: a CDN can keep serving yesterday's file.
     */
    private fun newest(now: Instant): Money.Rates? {
        var best: Money.Rates? = null
        for (url in urls) {
            val got = runCatching { fetch(url) }.onFailure { log("Couldn't download rates from $url", it) }.getOrNull() ?: continue
            if (best == null || got.date > best.date) best = got
            if (!isStale(best, now)) break
        }
        return best
    }

    companion object {
        /** After a failed download, wait this long before trying again, so typing doesn't retry per key. */
        const val RETRY_MS = 60_000L
    }
}
