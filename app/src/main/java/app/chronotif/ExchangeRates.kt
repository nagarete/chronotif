// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.telephony.TelephonyManager
import app.chronotif.core.Money
import app.chronotif.core.RateFeed
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Search's exchange rates (ADR 0008, ADR 0052): the European Central Bank's public daily reference
 * rates, and Wider rates (fawazahmed0's currency-api, public domain) for the currencies the ECB
 * doesn't publish. Nothing is downloaded until *Currency rates* is turned on, and then only when a
 * currency question meets saved rates of the source it needs that are older than that source's
 * latest. Each request carries nothing typed; it's the same file for everyone.
 */
object ExchangeRates {
    private const val TAG = "ExchangeRates"
    /** Both files are a few kilobytes; a reply larger than this isn't one of them. */
    private const val MAX_BYTES = 512 * 1024

    private val main = Handler(Looper.getMainLooper())

    private fun feed(name: String, urls: List<String>, parse: (String) -> Money.Rates?, isStale: (Money.Rates, Instant) -> Boolean, recheckMs: Long, store: RateFeed.Store) =
        RateFeed(
            urls = urls,
            isStale = isStale,
            recheckMs = recheckMs,
            store = store,
            fetch = { url -> download(url, parse) },
            clock = System::currentTimeMillis,
            background = { job -> thread(name = "exchange-rates-$name") { job() } },
            post = { job -> main.post(job) },
            log = { msg, e -> Log.w(TAG, "$name: $msg", e) },
            schedule = { ms, job ->
                val r = Runnable(job)
                main.postDelayed(r, ms)
                ({ main.removeCallbacks(r) })
            },
        )

    private val ecb = feed(
        "ECB",
        listOf("https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml"),
        Money::parseEcb,
        Money::isStale,
        // The ECB should have newer rates but sent the same: a bank holiday.
        TimeUnit.HOURS.toMillis(1),
        object : RateFeed.Store {
            override var saved by Prefs::exchangeRates
            override var fetchedAt by Prefs::exchangeRatesFetchedAt
        },
    )

    private val wider = feed(
        "Wider",
        // currency-api's README asks apps to fall back to its Cloudflare copy when jsDelivr fails;
        // RateFeed also asks it when jsDelivr's cached copy is a day behind.
        listOf(
            "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/eur.min.json",
            "https://latest.currency-api.pages.dev/v1/currencies/eur.min.json",
        ),
        Money::parseWider,
        Money::isWiderStale,
        // It publishes at no stated time, so when both mirrors still have yesterday's file, look again later.
        TimeUnit.HOURS.toMillis(6),
        object : RateFeed.Store {
            override var saved by Prefs::widerRates
            override var fetchedAt by Prefs::widerRatesFetchedAt
        },
    )

    /** Live coin prices (ADR 0052): one fixed request for all ten, fetched when a coin question is on screen. */
    private val live = feed(
        "Live",
        listOf(Money.LIVE_URL),
        { json -> Money.parseLive(json, Instant.now()) },
        Money::isLiveStale,
        Money.LIVE_REFRESH.toMillis(),
        object : RateFeed.Store {
            override var saved by Prefs::liveRates
            override var fetchedAt by Prefs::liveRatesFetchedAt
        },
    )

    private fun feed(source: Money.Source) = if (source == Money.Source.ECB) ecb else wider

    /** Which source converts [from] into [to]: the ECB's when it publishes both, else Wider rates. */
    fun source(from: String, to: String): Money.Source = Money.source(from, to, ecb.rates)

    fun rates(source: Money.Source): Money.Rates? = feed(source).rates
    /** The last download of [source] failed, none is under way, and there's nothing saved to fall back on. */
    fun failed(source: Money.Source): Boolean = feed(source).failed

    /** Live coin prices young enough to answer with, else null: the day's rate answers instead. */
    fun liveRates(): Money.Rates? = live.rates?.takeIf { Money.isLiveUsable(it, Instant.now()) }

    /** A live price download is under way. */
    val liveFetching: Boolean get() = live.fetching

    /** Debounce: the request goes once typing has paused, not on every key of "0.01 btc". */
    private const val LIVE_PAUSE_MS = 500L

    /**
     * Fetches live coin prices once typing has paused for [LIVE_PAUSE_MS], unless the saved ones
     * are under a minute old. [done] runs on the main thread when the download ends, unless
     * [cancelLive] or [cancel] forgot it first. Main thread only.
     */
    fun refreshLive(done: () -> Unit) {
        if (!Prefs.currencyRates) return
        live.refreshSoon(LIVE_PAUSE_MS, done)
    }

    /** [done]'s Search no longer shows a coin answer: no live fetch for it, and no hold on it. */
    fun cancelLive(done: () -> Unit) {
        live.cancel(done)
    }

    /**
     * Forgets [done] everywhere, for a Search leaving its window. Returns whether it was still
     * waiting for rates, so the Search can redraw if it comes back.
     */
    fun cancel(done: () -> Unit): Boolean = listOf(ecb, wider, live).map { it.cancel(done) }.any { it }

    /**
     * Downloads fresh rates from [source] if they're on and it should have newer ones; see
     * [RateFeed.refreshIfStale]. [done] runs on the main thread. Main thread only.
     */
    fun refreshIfStale(source: Money.Source, done: () -> Unit) {
        if (!Prefs.currencyRates) return
        feed(source).refreshIfStale(done)
    }

    /** Where live prices come from; tests point it somewhere that fails. */
    @Volatile var liveSource: String = Money.LIVE_URL

    @Volatile private var toldLiveRefused = false

    private fun download(url: String, parse: (String) -> Money.Rates?): Money.Rates? {
        val c = URL(if (url == Money.LIVE_URL) liveSource else url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "Chronotif/${AppVersion.name}")
        return try {
            if (c.responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Exchange rates: HTTP ${c.responseCode} from $url")
                // Binance answers 400 (-1121 invalid symbol) for the whole fixed request when any one
                // of its ten pairs is delisted, so every coin falls back to the day's rate (ADR 0052).
                if (url == Money.LIVE_URL && c.responseCode == 400 && !toldLiveRefused) {
                    toldLiveRefused = true
                    Log.w(TAG, "Binance refused the coin list; a pair may be delisted: " +
                        runCatching { c.errorStream?.bufferedReader()?.use { it.readText().take(200) } }.getOrNull())
                }
                null
            } else {
                val body = c.inputStream.use { input ->
                    val bytes = input.readNBytesCompat(MAX_BYTES + 1)
                    if (bytes.size > MAX_BYTES) return null
                    String(bytes, Charsets.UTF_8)
                }
                parse(body)
            }
        } finally {
            c.disconnect()
        }
    }

    /** InputStream.readNBytes needs API 33. */
    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < max) {
            val n = read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * The currency an amount converts to when none is named: the one of the country the phone is
     * in (by its mobile network, then SIM), else of its language's region, else US dollars.
     */
    fun localCurrency(context: Context): String {
        for (cc in phoneCountries(context)) {
            if (cc.length != 2) continue
            val code = runCatching { java.util.Currency.getInstance(Locale("", cc.uppercase())).currencyCode }.getOrNull()
            if (code != null && code in Money.CODES) return code
        }
        return "USD"
    }
}

/**
 * The country the phone is in, best guess first, as ISO codes: by its mobile network, then its SIM,
 * then its language's region. Needs no permission and no network.
 */
fun phoneCountries(context: Context): List<String> {
    val tm = context.getSystemService(TelephonyManager::class.java)
    return listOfNotNull(
        runCatching { tm?.networkCountryIso }.getOrNull(),
        runCatching { tm?.simCountryIso }.getOrNull(),
        context.resources.configuration.locales[0].country,
    ).filter { it.isNotEmpty() }
}
