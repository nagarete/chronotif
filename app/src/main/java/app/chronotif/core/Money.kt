// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Currency for Search (ADR 0008, ADR 0052): "100 usd", "$100", "€20", "rp 50.000", "100 usd to sgd".
 * Rates are the European Central Bank's daily reference rates, and Wider rates for what the ECB
 * doesn't publish. Chronotif downloads either only when this is turned on; reading a query never
 * needs them.
 */
object Money {
    /** [amount] of [from] asked for, in [to]; [to] is null when the query names no target. */
    data class Query(val amount: Double, val from: String, val to: String?)

    /** Where a conversion's rates come from (ADR 0052). One conversion uses one source, but for a pair with a coin ([convertLive]). */
    enum class Source { ECB, WIDER }

    /**
     * Rates as units of each currency per euro: one day's, or live prices taken [at] a moment
     * (ADR 0052), whose [date] is that moment's UTC day.
     */
    data class Rates(val date: LocalDate, val perEuro: Map<String, Double>, val at: Instant? = null) {
        fun has(code: String) = code == "EUR" || code in perEuro
        fun convert(amount: Double, from: String, to: String): Double? {
            val f = if (from == "EUR") 1.0 else perEuro[from] ?: return null
            val t = if (to == "EUR") 1.0 else perEuro[to] ?: return null
            return amount / f * t
        }
    }

    /** The currencies the ECB publishes, and the euro. */
    val ECB_CODES = setOf(
        "EUR", "USD", "JPY", "BGN", "CZK", "DKK", "GBP", "HUF", "PLN", "RON", "SEK", "CHF", "ISK", "NOK",
        "TRY", "AUD", "BRL", "CAD", "CNY", "HKD", "IDR", "ILS", "INR", "KRW", "MXN", "MYR", "NZD", "PHP",
        "SGD", "THB", "ZAR",
    )

    /**
     * Current ISO 4217 currencies the ECB doesn't publish, converted with Wider rates (ADR 0052).
     * Codes that are also words or units Search reads (CUP and KGS, ALL, TOP, PEN, MAD, SOS, BOB, and
     * MNT, Indonesian for minutes) are left out, since currency is read before units; so are metals
     * and retired currencies.
     */
    private val WIDER_FIAT = setOf(
        "AED", "AFN", "AMD", "AOA", "ARS", "AWG", "AZN", "BAM", "BBD", "BDT", "BHD", "BIF", "BMD", "BND",
        "BSD", "BTN", "BWP", "BYN", "BZD", "CDF", "CLP", "COP", "CRC", "CVE", "DJF", "DOP", "DZD", "EGP",
        "ERN", "ETB", "FJD", "FKP", "GEL", "GHS", "GIP", "GMD", "GNF", "GTQ", "GYD", "HNL", "HTG", "IQD",
        "IRR", "JMD", "JOD", "KES", "KHR", "KMF", "KPW", "KWD", "KYD", "KZT", "LAK", "LBP", "LKR", "LRD",
        "LSL", "LYD", "MDL", "MGA", "MKD", "MMK", "MOP", "MRU", "MUR", "MVR", "MWK", "MZN", "NAD",
        "NGN", "NIO", "NPR", "OMR", "PAB", "PGK", "PKR", "PYG", "QAR", "RSD", "RUB", "RWF", "SAR", "SBD",
        "SCR", "SDG", "SHP", "SLE", "SRD", "SSP", "STN", "SVC", "SYP", "SZL", "TJS", "TMT", "TND", "TTD",
        "TWD", "TZS", "UAH", "UGX", "UYU", "UZS", "VES", "VND", "VUV", "WST", "XAF", "XCD", "XCG", "XOF",
        "XPF", "YER", "ZMW", "ZWG",
    )

    /** The ten largest cryptocurrencies by market value, a fixed list (ADR 0052). */
    val CRYPTO = setOf("BTC", "ETH", "USDT", "BNB", "XRP", "SOL", "USDC", "TRX", "DOGE", "ADA")

    /** The currencies only Wider rates have. */
    val WIDER_CODES: Set<String> = WIDER_FIAT + CRYPTO

    /** Every currency Search reads. */
    val CODES: Set<String> = ECB_CODES + WIDER_CODES

    /**
     * The ECB's rates when it publishes both currencies, else Wider rates for both; only
     * [convertLive] joins two sources. [ecb] is the saved ECB file, which may lack a currency the ECB has
     * stopped publishing.
     */
    fun source(from: String, to: String, ecb: Rates?): Source =
        if (from in ECB_CODES && to in ECB_CODES && (ecb == null || (ecb.has(from) && ecb.has(to)))) Source.ECB
        else Source.WIDER

    /** Symbols and names people type. "pound" stays a unit of mass; "£" and "gbp" are the currency. */
    private val NAMES: Map<String, String> = buildMap {
        for (c in CODES) put(c.lowercase(), c)
        putAll(
            mapOf(
                "$" to "USD", "us$" to "USD", "dollar" to "USD", "dollars" to "USD",
                "€" to "EUR", "euro" to "EUR", "euros" to "EUR",
                "£" to "GBP", "¥" to "JPY", "yen" to "JPY",
                "rp" to "IDR", "rupiah" to "IDR",
                "s$" to "SGD", "a$" to "AUD", "c$" to "CAD", "hk$" to "HKD", "nz$" to "NZD", "r$" to "BRL",
                "rm" to "MYR", "ringgit" to "MYR", "₹" to "INR", "rupee" to "INR", "rupees" to "INR",
                "₩" to "KRW", "won" to "KRW", "฿" to "THB", "baht" to "THB", "₱" to "PHP",
                "yuan" to "CNY", "rmb" to "CNY", "元" to "CNY", "₺" to "TRY", "₪" to "ILS",
                "₽" to "RUB", "₸" to "KZT", "₴" to "UAH", "₫" to "VND", "₦" to "NGN",
                "bitcoin" to "BTC", "ether" to "ETH", "ethereum" to "ETH", "tether" to "USDT",
                "solana" to "SOL", "dogecoin" to "DOGE", "cardano" to "ADA", "tron" to "TRX",
            ),
        )
    }

    private val CONNECTORS = listOf(" to ", " in ", " into ", " as ", " = ", " -> ", " → ")

    fun code(name: String): String? = NAMES[name.trim().lowercase()]

    /** Reads a currency question, or null if [text] isn't one. */
    fun parse(text: String, numbers: Numbers): Query? {
        val q = " " + text.trim().lowercase().replace(Regex("\\s+"), " ") + " "
        var to: String? = null
        var left = q
        for (c in CONNECTORS) {
            val i = q.lastIndexOf(c)
            if (i < 0) continue
            val target = code(q.substring(i + c.length)) ?: continue
            to = target
            left = q.substring(0, i)
            break
        }
        val (amount, from) = amountAndCurrency(left.trim(), numbers) ?: run {
            // "usd to idr": one of it.
            val alone = code(left) ?: return null
            if (to == null) return null
            1.0 to alone
        }
        return Query(amount, from, to)
    }

    /** "100 usd", "100usd", "usd 100", "$100", "$ 100", "rp50.000". */
    private fun amountAndCurrency(s: String, numbers: Numbers): Pair<Double, String>? {
        val start = s.indexOfFirst { it.isDigit() }
        if (start < 0) return null
        val end = numbers.end(s, start)
        // A trailing separator while typing ("100,") isn't part of the number.
        var numberEnd = end
        while (numberEnd > start && !s[numberEnd - 1].isDigit()) numberEnd--
        val before = s.substring(0, start).trim()
        val after = s.substring(end).trim()
        val from = when {
            before.isNotEmpty() && after.isEmpty() -> code(before)
            after.isNotEmpty() && before.isEmpty() -> code(after)
            else -> null
        } ?: return null
        val written = s.substring(start, numberEnd)
        // Rupiah and yen have no cents, so "rp 50.000" is fifty thousand in any language.
        val amount = if (fractionDigits(from) == 0 && WHOLE_GROUPED.matches(written)) {
            written.filter(Char::isDigit).toDoubleOrNull()
        } else {
            numbers.parse(written)
        } ?: return null
        return amount to from
    }

    /** One separator throughout and no leading 0, so "1,234.567" and "0.500" keep their decimals. */
    private val WHOLE_GROUPED = Regex("[1-9]\\d{0,2}([.,\u00A0\u202F])\\d{3}(\\1\\d{3})*")

    /** Currencies whose cents nobody uses, though ISO 4217 lists some (rupiah) with two. */
    private val WHOLE = setOf("IDR", "JPY", "KRW", "ISK", "HUF")

    /** The usual decimals: 2 for dollars and euros, none for rupiah, yen and won. */
    fun fractionDigits(code: String): Int = if (code in WHOLE) 0 else
        runCatching { java.util.Currency.getInstance(code).defaultFractionDigits }.getOrNull()?.takeIf { it >= 0 } ?: 2

    /**
     * Decimals to show [value] of [code] with, as (fewest, most). Money has its usual decimals, or
     * enough for two significant digits when it would round to nothing: 1 rupiah is 0.000054 dollars. A
     * coin's amounts run from 0.0001 BTC to millions of DOGE, so it shows six significant digits
     * with at least two decimals and at most eight, a bitcoin's smallest unit (the satoshi): an
     * amount under 0.001 shows fewer digits, since a part of a satoshi isn't money anyone holds.
     */
    fun decimals(code: String, value: Double): Pair<Int, Int> {
        val a = kotlin.math.abs(value)
        if (code !in CRYPTO) {
            val usual = fractionDigits(code)
            if (a == 0.0 || a > 0.5 / 10.0.pow(usual)) return usual to usual
            return usual to 1 - floor(log10(a)).toInt()
        }
        val most = if (a == 0.0) 2 else (5 - floor(log10(a)).toInt()).coerceIn(2, 8)
        return 2 to most
    }

    /** With no target named: into the local currency, or US dollars when the amount is already local. */
    fun target(query: Query, local: String): String = query.to ?: when {
        query.from != local -> local
        local != "USD" -> "USD"
        else -> "EUR"
    }

    private val ECB_ZONE: ZoneId = ZoneId.of("Europe/Berlin")
    /** The ECB publishes "around 16:00 CET" on working days; a little later to be sure it's out. */
    private val PUBLISHED_AT: LocalTime = LocalTime.of(16, 15)

    /**
     * The date of the newest rates the ECB should have published by [now]: today's after 16:15 in
     * Frankfurt, else the working day before. Weekends have none. Holidays aren't known, so on one
     * this names a day with no rates, and the download just brings the same ones back.
     */
    fun latestPublished(now: Instant): LocalDate {
        val t = now.atZone(ECB_ZONE)
        var d = t.toLocalDate()
        if (t.toLocalTime() < PUBLISHED_AT) d = d.minusDays(1)
        while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) d = d.minusDays(1)
        return d
    }

    /** Newer rates than [r] should be out. */
    fun isStale(r: Rates, now: Instant): Boolean = r.date < latestPublished(now)

    /**
     * Wider rates come out once a day at no stated time and their mirror may keep a copy for half
     * a day, so a file is due again only once it's older than yesterday in UTC.
     */
    fun isWiderStale(r: Rates, now: Instant): Boolean = r.date < now.atZone(ZoneOffset.UTC).toLocalDate().minusDays(1)

    /** Parses the ECB's daily reference-rate XML (eurofxref-daily.xml). */
    fun parseEcb(xml: String): Rates? {
        val date = Regex("time=['\"](\\d{4}-\\d{2}-\\d{2})['\"]").find(xml)?.groupValues?.get(1) ?: return null
        val rates = Regex("currency=['\"]([A-Z]{3})['\"]\\s+rate=['\"]([0-9.]+)['\"]").findAll(xml)
            .mapNotNull { m -> m.groupValues[2].toDoubleOrNull()?.takeIf { it > 0 }?.let { m.groupValues[1] to it } }
            .toMap()
        if (rates.isEmpty()) return null
        return runCatching { Rates(LocalDate.parse(date), rates) }.getOrNull()
    }

    /**
     * Parses Wider rates' euro file (currencies/eur.min.json): {"date":"…","eur":{"usd":1.08,…}}.
     * Keeps every currency Search reads, the ECB's too, since a pair with one currency the ECB
     * doesn't publish converts entirely from this file; the rest are dropped so the saved copy stays small.
     */
    fun parseWider(json: String): Rates? {
        val date = Regex("\"date\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\"").find(json)?.groupValues?.get(1) ?: return null
        val rates = Regex("\"([a-z0-9]{2,6})\"\\s*:\\s*([0-9.eE+-]+)").findAll(json)
            .mapNotNull { m ->
                val code = m.groupValues[1].uppercase()
                if (code == "EUR" || code !in CODES) return@mapNotNull null
                m.groupValues[2].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }?.let { code to it }
            }
            .toMap()
        if (rates.isEmpty()) return null
        return runCatching { Rates(LocalDate.parse(date), rates) }.getOrNull()
    }

    /**
     * Binance's public market-data ticker for the ten coins, all priced in euros except the two
     * dollar stablecoins, which Binance lists as EURUSDT and EURUSDC. One fixed request for every
     * coin, so it never tells which one was asked about (ADR 0008, ADR 0052).
     */
    const val LIVE_URL = "https://data-api.binance.vision/api/v3/ticker/price?symbols=" +
        "%5B%22BTCEUR%22,%22ETHEUR%22,%22EURUSDT%22,%22BNBEUR%22,%22XRPEUR%22,%22SOLEUR%22," +
        "%22EURUSDC%22,%22TRXEUR%22,%22DOGEEUR%22,%22ADAEUR%22%5D"

    /** Parses [LIVE_URL]'s reply, [{"symbol":"BTCEUR","price":"42412.29"},…], as prices taken [at]. */
    fun parseLive(json: String, at: Instant): Rates? {
        val rates = Regex("\"symbol\"\\s*:\\s*\"([A-Z]+)\"\\s*,\\s*\"price\"\\s*:\\s*\"([0-9.]+)\"").findAll(json)
            .mapNotNull { m ->
                val symbol = m.groupValues[1]
                val price = m.groupValues[2].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
                when {
                    // EURUSDT: tethers per euro, already the stored form.
                    symbol.startsWith("EUR") -> symbol.removePrefix("EUR").takeIf { it in CRYPTO }?.let { it to price }
                    // BTCEUR: euros per bitcoin.
                    symbol.endsWith("EUR") -> symbol.removeSuffix("EUR").takeIf { it in CRYPTO }?.let { it to 1 / price }
                    else -> null
                }
            }
            .toMap()
        if (rates.isEmpty()) return null
        return Rates(at.atZone(ZoneOffset.UTC).toLocalDate(), rates, at)
    }

    /** Live prices are fetched again once older than this (ADR 0052). */
    val LIVE_REFRESH: java.time.Duration = java.time.Duration.ofMinutes(1)

    /** Due for a new fetch: over a minute old, or taken "after" [now], when the phone's clock was ahead and has been set back. */
    fun isLiveStale(r: Rates, now: Instant): Boolean = r.at == null || r.at.isAfter(now) || !r.at.plus(LIVE_REFRESH).isAfter(now)

    /** Can answer: taken at a known moment, and not "after" [now], from a clock that ran ahead. */
    fun isLiveUsable(r: Rates, now: Instant): Boolean = r.at != null && !r.at.isAfter(now)

    /**
     * A coin answers from whichever is newer (ADR 0052): [live] prices, or the day's Wider rates
     * [daily], dated by the UTC day they're for. Live prices taken during or after that day win.
     */
    fun liveIsNewer(live: Rates, daily: Rates?): Boolean =
        live.at != null && (daily == null || !live.at.isBefore(daily.date.atStartOfDay(ZoneOffset.UTC).toInstant()))

    /** The pair's one currency that is neither a coin nor the euro, priced with the day's rates. */
    fun fiatSide(from: String, to: String): String? = listOf(from, to).firstOrNull { it !in CRYPTO && it != "EUR" }

    /**
     * A pair with a coin, converted through the euro: a coin's side from [live] prices, the other
     * side from the day's [fiat] rates (ADR 0052). Null when either lacks its currency.
     */
    fun convertLive(amount: Double, from: String, to: String, live: Rates, fiat: Rates?): Double? {
        fun perEuro(c: String): Double? = when (c) {
            "EUR" -> 1.0
            in CRYPTO -> live.perEuro[c]
            else -> fiat?.perEuro?.get(c)
        }
        val f = perEuro(from) ?: return null
        val t = perEuro(to) ?: return null
        return amount / f * t
    }

    /** Stored form: "2026-11-19;USD=1.05,IDR=17000", or a moment for live prices: "2026-12-11T15:01:09Z;BTC=…". */
    fun encode(r: Rates): String = (r.at?.toString() ?: r.date.toString()) + ";" + r.perEuro.entries.joinToString(",") { "${it.key}=${it.value}" }

    fun decode(s: String?): Rates? {
        if (s.isNullOrEmpty()) return null
        val head = s.substringBefore(';')
        val at = if ('T' in head) runCatching { Instant.parse(head) }.getOrNull() ?: return null else null
        val date = at?.atZone(ZoneOffset.UTC)?.toLocalDate() ?: runCatching { LocalDate.parse(head) }.getOrNull() ?: return null
        val map = s.substringAfter(';', "").split(',').mapNotNull { p ->
            val k = p.substringBefore('=', "")
            p.substringAfter('=', "").toDoubleOrNull()?.takeIf { k.length in 3..4 }?.let { k to it }
        }.toMap()
        return if (map.isEmpty()) null else Rates(date, map, at)
    }
}
