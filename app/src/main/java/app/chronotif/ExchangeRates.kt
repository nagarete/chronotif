// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.telephony.TelephonyManager
import app.chronotif.core.Money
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
    /** After a failed download, wait this long before trying again, so typing doesn't retry per key. */
    private val RETRY_MS = TimeUnit.MINUTES.toMillis(1)
    /** Both files are a few kilobytes; a reply larger than this isn't one of them. */
    private const val MAX_BYTES = 512 * 1024

    private val main = Handler(Looper.getMainLooper())

    /** One source's download state. Main thread only; the download thread reads only [urls] and [parse]. */
    private class Feed(
        val name: String,
        /** Tried in order; the next only when one fails. */
        val urls: List<String>,
        val parse: (String) -> Money.Rates?,
        val isStale: (Money.Rates, Instant) -> Boolean,
        /** How often to look again when newer rates are due but the same came back. */
        val recheckMs: Long,
        val load: () -> String?,
        val save: (String, Long) -> Unit,
        val fetchedAt: () -> Long,
    ) {
        var fetching = false
        var failedAt = 0L
        /** Everyone to tell when the download under way ends; a second Search may ask while it runs. */
        val waiting = LinkedHashSet<() -> Unit>()
        private var decodedFrom: String? = null
        private var decoded: Money.Rates? = null
        /** Decoded once per saved copy, since Search asks on every key typed. */
        val rates: Money.Rates?
            get() {
                val s = load()
                if (s != decodedFrom) {
                    decoded = Money.decode(s)
                    decodedFrom = s
                }
                return decoded
            }
    }

    private val ecb = Feed(
        name = "ECB",
        urls = listOf("https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml"),
        parse = Money::parseEcb,
        isStale = Money::isStale,
        // The ECB should have newer rates but sent the same: a bank holiday.
        recheckMs = TimeUnit.HOURS.toMillis(1),
        load = { Prefs.exchangeRates },
        save = { r, at -> Prefs.exchangeRates = r; Prefs.exchangeRatesFetchedAt = at },
        fetchedAt = { Prefs.exchangeRatesFetchedAt },
    )

    private val wider = Feed(
        name = "Wider",
        // currency-api's README asks apps to fall back to its Cloudflare copy when jsDelivr fails.
        urls = listOf(
            "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/eur.min.json",
            "https://latest.currency-api.pages.dev/v1/currencies/eur.min.json",
        ),
        parse = Money::parseWider,
        isStale = Money::isWiderStale,
        // It publishes at no stated time, and jsDelivr may serve a copy up to 12 hours old.
        recheckMs = TimeUnit.HOURS.toMillis(6),
        load = { Prefs.widerRates },
        save = { r, at -> Prefs.widerRates = r; Prefs.widerRatesFetchedAt = at },
        fetchedAt = { Prefs.widerRatesFetchedAt },
    )

    private fun feed(source: Money.Source) = if (source == Money.Source.ECB) ecb else wider

    /** Which source converts [from] into [to]: the ECB's when it publishes both, else Wider rates. */
    fun source(from: String, to: String): Money.Source = Money.source(from, to, ecb.rates)

    fun rates(source: Money.Source): Money.Rates? = feed(source).rates
    /** The last download of [source] failed, none is under way, and there's nothing saved to fall back on. */
    fun failed(source: Money.Source): Boolean = feed(source).let { !it.fetching && it.failedAt != 0L && it.rates == null }

    /**
     * Downloads fresh rates from [source] if they're on and it should have newer ones. [done] runs
     * on the main thread when a download ends, whether it worked or not, and also when one already
     * under way ends. Main thread only.
     */
    fun refreshIfStale(source: Money.Source, done: () -> Unit) {
        if (!Prefs.currencyRates) return
        val f = feed(source)
        if (f.fetching) {
            f.waiting += done
            return
        }
        val now = System.currentTimeMillis()
        val saved = f.rates
        if (saved != null && (!f.isStale(saved, Instant.ofEpochMilli(now)) || now - f.fetchedAt() < f.recheckMs)) return
        if (now - f.failedAt < RETRY_MS) return
        f.fetching = true
        f.waiting += done
        thread(name = "exchange-rates-${f.name}") {
            val got = f.urls.firstNotNullOfOrNull { url ->
                runCatching { download(url, f.parse) }.onFailure { Log.w(TAG, "Couldn't download ${f.name} rates from $url", it) }.getOrNull()
            }
            main.post {
                f.fetching = false
                if (got != null) {
                    f.save(Money.encode(got), System.currentTimeMillis())
                    f.failedAt = 0L
                } else {
                    f.failedAt = System.currentTimeMillis()
                }
                val tell = f.waiting.toList()
                f.waiting.clear()
                tell.forEach { it() }
            }
        }
    }

    private fun download(url: String, parse: (String) -> Money.Rates?): Money.Rates? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "Chronotif/${AppVersion.name}")
        return try {
            if (c.responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Exchange rates: HTTP ${c.responseCode} from $url")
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
