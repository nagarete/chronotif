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
    /** Runs a job after a delay on the caller's thread; returns what cancels it. For [refreshSoon]. */
    private val schedule: (Long, () -> Unit) -> (() -> Unit) = { _, _ -> {} },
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

    /** Waiting for typing to pause before [refreshIfStale]: the Searches showing a live answer. */
    private val soon = LinkedHashSet<() -> Unit>()
    private var cancelSoon: (() -> Unit)? = null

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
     * under way ends. A time still to come, from a clock that ran ahead, counts as long ago.
     */
    fun refreshIfStale(done: () -> Unit) {
        if (fetching) {
            waiting += done
            return
        }
        val now = clock()
        val saved = rates
        if (saved != null && (!isStale(saved, Instant.ofEpochMilli(now)) || now - store.fetchedAt in 0 until recheckMs)) return
        if (now - failedAt in 0 until RETRY_MS) return
        fetching = true
        waiting += done
        background {
            val got = newest(Instant.ofEpochMilli(now))
            post {
                fetching = false
                if (got != null) {
                    val ended = clock()
                    // A mirror's copy older than the saved one doesn't replace it, unless that one is from a clock that ran ahead.
                    val keep = rates?.takeIf { it.date > got.date && it.at?.isAfter(Instant.ofEpochMilli(ended)) != true } ?: got
                    store.saved = Money.encode(keep)
                    store.fetchedAt = ended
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
     * [refreshIfStale] once nothing has asked for [pauseMs], so typing "0.01 btc" sends one request,
     * not one per key. Each caller is told when the download ends, until it [cancel]s.
     */
    fun refreshSoon(pauseMs: Long, done: () -> Unit) {
        soon += done
        cancelSoon?.invoke()
        cancelSoon = schedule(pauseMs) {
            cancelSoon = null
            val asking = soon.toList()
            soon.clear()
            asking.forEach(::refreshIfStale)
        }
    }

    /**
     * Forgets [done]: a Search that closed or stopped showing this source's answer. A pending
     * [refreshSoon] with nobody left is dropped; a download under way finishes and is saved.
     * Returns whether [done] was still waiting.
     */
    fun cancel(done: () -> Unit): Boolean {
        val was = soon.remove(done) or waiting.remove(done)
        if (soon.isEmpty()) {
            cancelSoon?.invoke()
            cancelSoon = null
        }
        return was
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
