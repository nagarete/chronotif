// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import app.chronotif.GoodTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

class MoneyTest {
    private val en = Numbers(Locale.US)
    private val id = Numbers(Locale.forLanguageTag("id-ID"))

    private fun q(text: String, numbers: Numbers = en) = Money.parse(text, numbers)

    @Test fun readsCodesSymbolsAndNames() {
        assertEquals(Money.Query(100.0, "USD", null), q("100 usd"))
        assertEquals(Money.Query(100.0, "USD", null), q("100usd"))
        assertEquals(Money.Query(100.0, "USD", null), q("usd 100"))
        assertEquals(Money.Query(100.0, "USD", null), q("$100"))
        assertEquals(Money.Query(20.0, "EUR", null), q("€20"))
        assertEquals(Money.Query(5.0, "JPY", null), q("¥5"))
        assertEquals(Money.Query(12.5, "SGD", null), q("s$12.50"))
        assertEquals(Money.Query(3.0, "USD", null), q("3 dollars"))
    }

    @Test fun readsATarget() {
        assertEquals(Money.Query(100.0, "USD", "SGD"), q("100 usd to sgd"))
        assertEquals(Money.Query(100.0, "USD", "SGD"), q("100 USD in SGD"))
        assertEquals(Money.Query(1.0, "USD", "IDR"), q("usd to idr"))
    }

    @Test fun rupiahThousandsReadTheSameInAnyLanguage() {
        assertEquals(Money.Query(50000.0, "IDR", null), q("rp 50.000"))
        assertEquals(Money.Query(50000.0, "IDR", null), q("rp 50,000"))
        assertEquals(Money.Query(50000.0, "IDR", null), q("rp50.000", id))
        assertEquals(Money.Query(1500000.0, "IDR", "USD"), q("rp 1.500.000 to usd"))
    }

    @Test fun dollarDecimalsFollowTheLanguage() {
        assertEquals(Money.Query(1.5, "USD", null), q("$1.50"))
        assertEquals(Money.Query(1.5, "USD", null), q("$1,50", id))
    }

    @Test fun notCurrency() {
        assertNull(q("100"))
        assertNull(q("usd"))
        assertNull(q("5 pounds"))
        assertNull(q("5 km in mi"))
        assertNull(q("100 usd to banana"))
    }

    @Test fun targetIsLocalOrDollarsWhenAlreadyLocal() {
        assertEquals("IDR", Money.target(Money.Query(1.0, "USD", null), "IDR"))
        assertEquals("USD", Money.target(Money.Query(1.0, "IDR", null), "IDR"))
        assertEquals("EUR", Money.target(Money.Query(1.0, "USD", null), "USD"))
        assertEquals("SGD", Money.target(Money.Query(1.0, "USD", "SGD"), "IDR"))
    }

    private val ecb = """
        <gesmes:Envelope><Cube><Cube time='2026-11-18'>
        <Cube currency='USD' rate='1.0500'/>
        <Cube currency='JPY' rate='160.00'/>
        <Cube currency='IDR' rate='17325'/>
        <Cube currency='SGD' rate='1.4000'/>
        </Cube></Cube></gesmes:Envelope>
    """.trimIndent()

    @Test fun parsesTheEcbFileAndConvertsThroughTheEuro() {
        val r = Money.parseEcb(ecb)!!
        assertEquals(LocalDate.of(2026, 11, 18), r.date)
        assertEquals(1.05, r.perEuro["USD"]!!, 0.0)
        assertEquals(16500.0, r.convert(1.0, "USD", "IDR")!!, 0.01)
        assertEquals(1.0 / 1.05, r.convert(1.0, "USD", "EUR")!!, 1e-9)
        assertNull(r.convert(1.0, "USD", "XYZ"))
        assertEquals(r, Money.decode(Money.encode(r)))
    }

    @Test fun usualDecimals() {
        assertEquals(0, Money.fractionDigits("JPY"))
        assertEquals("16,500", en.money(16500.4, 0))
        assertEquals("12.50", en.money(12.5, 2))
        assertEquals("12,50", id.money(12.5, 2))
    }

    @Test fun anAmountThatWouldRoundToNothingShowsTwoSignificantDigits() {
        fun shown(value: Double, code: String) = Money.decimals(code, value).let { (few, most) -> en.money(value, most, few) }
        assertEquals("0.000054", shown(1 / 19900.0 * 1.08, "USD"))
        assertEquals("0.0049", shown(0.0049, "USD"))
        assertEquals("0.01", shown(0.0051, "USD"))
        assertEquals("5.40", shown(5.4, "USD"))
        assertEquals("0.00", shown(0.0, "USD"))
        assertEquals("0.0081", shown(0.0081, "JPY"))
        assertEquals("1", shown(0.6, "JPY"))
    }

    @Test fun moneyWithoutCentsKeepsDecimalsThatCantBeGrouping() {
        assertEquals(Money.Query(1234.567, "JPY", null), Money.parse("1,234.567 jpy", en))
        assertEquals(Money.Query(0.5, "JPY", null), Money.parse("0.500 jpy", en))
        assertEquals(Money.Query(1234567.0, "JPY", null), Money.parse("1.234.567 jpy", en))
    }

    @Test fun newerRatesAreDueAfterTheEcbPublishesOnWorkingDays() {
        fun at(utc: String) = Money.latestPublished(Instant.parse(utc))
        val thu = LocalDate.of(2026, 11, 19)
        // Thursday 16:00 UTC is 17:00 in Frankfurt: Thursday's are out.
        assertEquals(thu, at("2026-11-19T16:00:00Z"))
        // Friday morning in Jakarta is still before 16:15 in Frankfurt.
        assertEquals(thu, at("2026-11-20T03:00:00Z"))
        assertEquals(thu.plusDays(1), at("2026-11-20T15:20:00Z"))
        // None on the weekend, and Monday's aren't out until the afternoon.
        assertEquals(thu.plusDays(1), at("2026-11-22T20:00:00Z"))
        assertEquals(thu.plusDays(1), at("2026-11-23T08:00:00Z"))
        // Summer time: 16:15 in Frankfurt is 14:15 UTC.
        assertEquals(LocalDate.of(2026, 7, 1), at("2026-07-01T14:30:00Z"))

        val rates = Money.Rates(thu, mapOf("USD" to 1.05))
        assertFalse(Money.isStale(rates, Instant.parse("2026-11-20T03:00:00Z")))
        assertTrue(Money.isStale(rates, Instant.parse("2026-11-20T15:20:00Z")))
    }

    @Test fun readsCurrenciesTheEcbDoesNotPublish() {
        assertEquals(Money.Query(1000.0, "RUB", "USD"), q("1000 rub in usd"))
        assertEquals(Money.Query(5000.0, "KZT", "IDR"), q("5000 kzt to idr"))
        assertEquals(Money.Query(500.0, "RUB", null), q("₽500"))
        assertEquals(Money.Query(200.0, "UAH", null), q("200 ₴"))
        assertEquals(Money.Query(0.5, "BTC", "USD"), q("0.5 btc to usd"))
        assertEquals(Money.Query(2.0, "ETH", null), q("2 ethereum"))
        assertEquals(Money.Query(100.0, "DOGE", "IDR"), q("100 dogecoin in rp"))
    }

    @Test fun codesThatAreWordsOrUnitsStayOut() {
        // Currency is read before units, so these would take over "2 cup" and "5 kgs".
        assertNull(q("5 kgs"))
        assertNull(q("100 all"))
        assertNull(q("3 pen"))
        // Metals and retired currencies aren't read either.
        assertNull(q("1 xau"))
        assertNull(q("100 dem"))
    }

    @Test fun oneConversionUsesOneSource() {
        val ecbFile = Money.Rates(LocalDate.of(2026, 12, 10), mapOf("USD" to 1.08, "IDR" to 19900.0, "BGN" to 1.96))
        assertEquals(Money.Source.ECB, Money.source("USD", "IDR", ecbFile))
        assertEquals(Money.Source.ECB, Money.source("EUR", "USD", null))
        assertEquals(Money.Source.WIDER, Money.source("RUB", "USD", ecbFile))
        assertEquals(Money.Source.WIDER, Money.source("USD", "BTC", ecbFile))
        // A currency the ECB lists but its saved file no longer has goes to Wider rates whole.
        assertEquals(Money.Source.WIDER, Money.source("USD", "SEK", ecbFile))
    }

    private val wider = """
        {"date":"2026-12-10","eur":{"1inch":22.25,"ats":13.76,"btc":2.2530638e-05,"doge":22.42,"eur":1,
        "idr":19932.46,"kzt":506.39882596,"rub":89.428395,"usd":1.0843516,"xau":0.000286}}
    """.trimIndent()

    @GoodTest("the feed's own EUR rate replacing the base currency")
    @Test fun parsesWiderRatesAndKeepsOnlyWhatSearchReads() {
        val r = Money.parseWider(wider)!!
        assertEquals(LocalDate.of(2026, 12, 10), r.date)
        assertEquals(setOf("BTC", "DOGE", "IDR", "KZT", "RUB", "USD"), r.perEuro.keys)
        assertEquals(1000 / 89.428395 * 1.0843516, r.convert(1000.0, "RUB", "USD")!!, 1e-9)
        assertEquals(5000 / 506.39882596 * 19932.46, r.convert(5000.0, "KZT", "IDR")!!, 1e-6)
        assertEquals(r, Money.decode(Money.encode(r)))
        assertNull(Money.parseWider("{\"eur\":{\"usd\":1.08}}"))
        assertNull(Money.parseWider("<html>Not found</html>"))
    }

    @Test fun widerRatesAreDueOnceOlderThanYesterday() {
        val r = Money.Rates(LocalDate.of(2026, 12, 10), mapOf("RUB" to 89.4))
        assertFalse(Money.isWiderStale(r, Instant.parse("2026-12-11T23:00:00Z")))
        assertTrue(Money.isWiderStale(r, Instant.parse("2026-12-12T00:30:00Z")))
    }

    @Test fun coinsShowSixSignificantDigits() {
        assertEquals(2 to 2, Money.decimals("USD", 0.01))
        assertEquals(0 to 0, Money.decimals("IDR", 12.0))
        assertEquals("0.0108435", en.money(0.01084352, Money.decimals("BTC", 0.01084352).second, 2))
        assertEquals("0.50", en.money(0.5, Money.decimals("BTC", 0.5).second, 2))
        assertEquals("4,459.85", en.money(4459.8512, Money.decimals("DOGE", 4459.8512).second, 2))
        // Under 0.001 the satoshi caps it at eight decimals, so 1 USD in BTC shows three significant digits.
        assertEquals(2 to 8, Money.decimals("BTC", 0.0000104035))
        assertEquals("0.0000104", en.money(0.0000104035, 8, 2))
    }

    @Test fun everyCoinSearchReadsHasALivePrice() {
        val asked = Regex("%22([A-Z]+)%22").findAll(Money.LIVE_URL).map { it.groupValues[1].removePrefix("EUR").removeSuffix("EUR") }.toList()
        assertEquals(asked.sorted(), Money.CRYPTO.sorted())
    }

    private val binance = """[{"symbol":"BTCEUR","price":"42412.29000000"},{"symbol":"ETHEUR","price":"1311.95000000"},""" +
        """{"symbol":"EURUSDT","price":"1.07950000"},{"symbol":"DOGEEUR","price":"0.04266000"},{"symbol":"XYZEUR","price":"3.0"}]"""

    @Test fun parsesLivePricesAsCoinsPerEuro() {
        val at = Instant.parse("2026-12-11T15:01:09Z")
        val r = Money.parseLive(binance, at)!!
        assertEquals(at, r.at)
        assertEquals(LocalDate.of(2026, 12, 11), r.date)
        assertEquals(setOf("BTC", "ETH", "USDT", "DOGE"), r.perEuro.keys)
        assertEquals(1 / 42412.29, r.perEuro["BTC"]!!, 1e-15)
        assertEquals(1.0795, r.perEuro["USDT"]!!, 0.0)
        assertEquals(r, Money.decode(Money.encode(r)))
        assertNull(Money.parseLive("{\"code\":0,\"msg\":\"Service unavailable from a restricted location\"}", at))
    }

    @Test fun aCoinPairJoinsLivePricesWithTheDaysFiatRate() {
        val live = Money.parseLive(binance, Instant.parse("2026-12-11T15:01:09Z"))!!
        val ecbFile = Money.Rates(LocalDate.of(2026, 12, 10), mapOf("USD" to 1.08, "IDR" to 19900.0))
        assertEquals("IDR", Money.fiatSide("ETH", "IDR"))
        assertNull(Money.fiatSide("BTC", "EUR"))
        assertNull(Money.fiatSide("BTC", "ETH"))
        assertEquals(1311.95 * 19900.0, Money.convertLive(1.0, "ETH", "IDR", live, ecbFile)!!, 1e-3)
        assertEquals(424.1229, Money.convertLive(0.01, "BTC", "EUR", live, null)!!, 1e-9)
        assertEquals(42412.29 / 1311.95, Money.convertLive(1.0, "BTC", "ETH", live, null)!!, 1e-9)
        // No fiat rate for the other side, or a coin Binance didn't send: the day's rates answer.
        assertNull(Money.convertLive(1.0, "ETH", "KZT", live, ecbFile))
        assertNull(Money.convertLive(1.0, "SOL", "EUR", live, null))
    }

    @Test fun livePricesAreFetchedAgainAfterAMinute() {
        val at = Instant.parse("2026-12-11T15:00:00Z")
        val r = Money.Rates(LocalDate.of(2026, 12, 11), mapOf("BTC" to 2e-5), at)
        assertFalse(Money.isLiveStale(r, at.plusSeconds(59)))
        assertTrue(Money.isLiveStale(r, at.plusSeconds(60)))
        assertTrue(Money.isLiveStale(r.copy(at = null), at))
    }

    @Test fun livePricesFromTheFutureAreNeitherFreshNorUsable() {
        val now = Instant.parse("2026-12-11T15:00:00Z")
        val ahead = Money.Rates(LocalDate.of(2026, 12, 11), mapOf("BTC" to 2e-5), now.plusSeconds(3600))
        assertTrue(Money.isLiveStale(ahead, now))
        assertFalse(Money.isLiveUsable(ahead, now))
        val recent = ahead.copy(at = now.minusSeconds(600))
        assertTrue(Money.isLiveUsable(recent, now))
        // No age limit: a day-old price still answers when it's the newest there is.
        assertTrue(Money.isLiveUsable(ahead.copy(at = now.minusSeconds(86_400)), now))
    }

    @Test fun aCoinAnswersFromTheNewerOfLivePricesAndTheDaysRate() {
        val live = Money.Rates(LocalDate.of(2026, 12, 11), mapOf("BTC" to 2e-5), Instant.parse("2026-12-11T08:00:00Z"))
        fun daily(day: Int) = Money.Rates(LocalDate.of(2026, 12, day), mapOf("BTC" to 2.1e-5))
        assertTrue(Money.liveIsNewer(live, daily(10)))
        assertTrue("Taken during the day the file is for", Money.liveIsNewer(live, daily(11)))
        assertFalse(Money.liveIsNewer(live, daily(12)))
        assertTrue(Money.liveIsNewer(live, null))
    }

    @Test fun savedRatesDecodeInBothForms() {
        // Daily rates saved before live prices existed keep their date-only form.
        val daily = Money.decode("2026-11-18;USD=1.05,IDR=17325")!!
        assertEquals(LocalDate.of(2026, 11, 18), daily.date)
        assertNull(daily.at)
        val live = Money.decode("2026-12-11T23:30:00Z;BTC=2.0E-5,USDT=1.08")!!
        assertEquals(Instant.parse("2026-12-11T23:30:00Z"), live.at)
        assertEquals(LocalDate.of(2026, 12, 11), live.date)
        assertEquals(2e-5, live.perEuro["BTC"]!!, 0.0)
        assertNull(Money.decode("2026-12-11Tnonsense;BTC=2.0E-5"))
    }
}
