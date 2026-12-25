// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class RateFeedTest {
    private val hour = TimeUnit.HOURS.toMillis(1)
    private var now = Instant.parse("2026-12-12T10:00:00Z").toEpochMilli()
    private val today = LocalDate.of(2026, 12, 12)

    private val store = object : RateFeed.Store {
        override var saved: String? = null
        override var fetchedAt = 0L
    }
    /** What each URL answers: rates, or null for a failure. */
    private val answers = mutableMapOf<String, Money.Rates?>()
    private val asked = mutableListOf<String>()
    /** Background jobs and posted results, run when the test says. */
    private val jobs = ArrayDeque<() -> Unit>()

    private val feed = RateFeed(
        urls = listOf("a", "b"),
        isStale = Money::isWiderStale,
        recheckMs = 6 * hour,
        store = store,
        fetch = { url -> asked += url; answers[url] ?: throw java.io.IOException("down") },
        clock = { now },
        background = { jobs.addLast(it) },
        post = { jobs.addLast(it) },
    )

    private fun rates(date: LocalDate) = Money.Rates(date, mapOf("RUB" to 90.0))
    private fun runAll() { while (jobs.isNotEmpty()) jobs.removeFirst()() }
    private fun refresh(): Int { var told = 0; feed.refreshIfStale { told++ }; runAll(); return told }

    @Test fun downloadsWhenNothingIsSavedAndStopsAtTheFirstFreshMirror() {
        answers["a"] = rates(today)
        assertEquals(1, refresh())
        assertEquals(listOf("a"), asked)
        assertEquals(today, feed.rates!!.date)
    }

    @Test fun aFailedMirrorFallsBackToTheNext() {
        answers["b"] = rates(today)
        refresh()
        assertEquals(listOf("a", "b"), asked)
        assertEquals(today, feed.rates!!.date)
    }

    @Test fun aMirrorStillServingAnOldFileAsksTheNextAndKeepsTheNewer() {
        answers["a"] = rates(today.minusDays(3))
        answers["b"] = rates(today.minusDays(1))
        refresh()
        assertEquals(listOf("a", "b"), asked)
        assertEquals(today.minusDays(1), feed.rates!!.date)
    }

    @Test fun freshRatesAreNotFetchedAgain() {
        answers["a"] = rates(today)
        refresh()
        asked.clear()
        now += 20 * hour
        refresh()
        assertTrue(asked.isEmpty())
    }

    @Test fun staleRatesThatCameBackStaleWaitSixHours() {
        answers["a"] = rates(today.minusDays(2))
        answers["b"] = rates(today.minusDays(2))
        refresh()
        asked.clear()
        now += 5 * hour
        refresh()
        assertTrue("Within 6 hours: $asked", asked.isEmpty())
        now += 2 * hour
        refresh()
        assertEquals(listOf("a", "b"), asked)
    }

    @Test fun aFailureRetriesAfterAMinuteNotPerKey() {
        refresh()
        assertTrue(feed.failed)
        asked.clear()
        now += 30_000
        refresh()
        assertTrue("Within a minute: $asked", asked.isEmpty())
        now += RateFeed.RETRY_MS
        answers["a"] = rates(today)
        refresh()
        assertEquals(listOf("a"), asked)
        assertFalse(feed.failed)
    }

    @Test fun aFailureKeepsTheSavedRates() {
        store.saved = Money.encode(rates(today.minusDays(4)))
        refresh()
        assertEquals(today.minusDays(4), feed.rates!!.date)
        assertFalse("Saved rates to answer from", feed.failed)
    }

    @Test fun twoCallersShareOneDownloadAndBothAreTold() {
        answers["a"] = rates(today)
        var first = 0
        var second = 0
        feed.refreshIfStale { first++ }
        assertTrue(feed.fetching)
        feed.refreshIfStale { second++ }
        runAll()
        assertEquals(listOf("a"), asked)
        assertEquals(1, first)
        assertEquals(1, second)
        assertFalse(feed.fetching)
    }

    @Test fun notFailedWhileARetryRuns() {
        refresh()
        now += RateFeed.RETRY_MS
        feed.refreshIfStale {}
        assertFalse("Loading, not failed", feed.failed)
        runAll()
        assertTrue(feed.failed)
        assertNull(feed.rates)
    }

    @Test fun livePricesUnderAMinuteOldAreNotFetchedAgain() {
        var at = Instant.ofEpochMilli(now)
        val live = RateFeed(
            urls = listOf("live"),
            isStale = Money::isLiveStale,
            recheckMs = Money.LIVE_REFRESH.toMillis(),
            store = store,
            fetch = { url -> asked += url; Money.Rates(today, mapOf("BTC" to 2e-5), at) },
            clock = { now },
            background = { jobs.addLast(it) },
            post = { jobs.addLast(it) },
        )
        live.refreshIfStale {}
        runAll()
        now += 30_000
        live.refreshIfStale {}
        runAll()
        assertEquals(listOf("live"), asked)
        now += 31_000
        at = Instant.ofEpochMilli(now)
        live.refreshIfStale {}
        runAll()
        assertEquals(listOf("live", "live"), asked)
        assertEquals(at, live.rates!!.at)
    }

    /** Scheduled jobs, by when they'd run; cancelling one removes it. */
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private fun advance(ms: Long) {
        now += ms
        timers.filter { it.first <= now }.forEach { timers.remove(it); it.second() }
        runAll()
    }

    private val soonFeed = RateFeed(
        urls = listOf("a"),
        isStale = Money::isLiveStale,
        recheckMs = Money.LIVE_REFRESH.toMillis(),
        store = store,
        fetch = { url -> asked += url; Money.Rates(today, mapOf("BTC" to 2e-5), Instant.ofEpochMilli(now)) },
        clock = { now },
        background = { jobs.addLast(it) },
        post = { jobs.addLast(it) },
        schedule = { ms, job ->
            val t = (now + ms) to job
            timers += t
            ({ timers.remove(t) })
        },
    )

    @Test fun refreshSoonWaitsForTypingToPause() {
        var told = 0
        val done = { told++; Unit }
        soonFeed.refreshSoon(500, done)
        advance(300)
        soonFeed.refreshSoon(500, done)
        advance(300)
        assertTrue("Still typing: $asked", asked.isEmpty())
        advance(300)
        assertEquals(listOf("a"), asked)
        assertEquals(1, told)
    }

    @Test fun cancelBeforeThePauseSendsNothing() {
        var told = 0
        val done = { told++; Unit }
        soonFeed.refreshSoon(500, done)
        assertTrue(soonFeed.cancel(done))
        advance(1_000)
        assertTrue(asked.isEmpty())
        assertTrue(timers.isEmpty())
        assertEquals(0, told)
    }

    @Test fun cancelDuringADownloadLetsGoOfTheCallerButSavesTheRates() {
        var told = 0
        val done = { told++; Unit }
        soonFeed.refreshSoon(500, done)
        now += 500
        timers.toList().forEach { timers.remove(it); it.second() }
        assertTrue(soonFeed.fetching)
        assertTrue(soonFeed.cancel(done))
        runAll()
        assertEquals(0, told)
        assertEquals(listOf("a"), asked)
        assertTrue(soonFeed.rates != null)
        assertFalse(soonFeed.cancel(done))
    }

    @Test fun twoSearchesWaitingBothHearOfOneDownload() {
        var panel = 0
        var lock = 0
        val p = { panel++; Unit }
        val l = { lock++; Unit }
        soonFeed.refreshSoon(500, p)
        soonFeed.refreshSoon(500, l)
        advance(500)
        assertEquals(listOf("a"), asked)
        assertEquals(1, panel)
        assertEquals(1, lock)
    }

    @Test fun oneSearchCancellingKeepsTheOthersFetch() {
        var lock = 0
        val p = { Unit }
        val l = { lock++; Unit }
        soonFeed.refreshSoon(500, p)
        soonFeed.refreshSoon(500, l)
        soonFeed.cancel(p)
        advance(500)
        assertEquals(listOf("a"), asked)
        assertEquals(1, lock)
    }

    @Test fun pricesFromAClockThatRanAheadAreFetchedAgain() {
        store.saved = Money.encode(Money.Rates(today.plusDays(1), mapOf("BTC" to 2e-5), Instant.ofEpochMilli(now + 30 * hour)))
        store.fetchedAt = now + 30 * hour
        soonFeed.refreshIfStale {}
        runAll()
        assertEquals(listOf("a"), asked)
        assertFalse(soonFeed.rates!!.at!!.isAfter(Instant.ofEpochMilli(now)))
    }
}
