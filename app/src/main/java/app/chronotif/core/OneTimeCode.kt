// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

/**
 * Finds the one-time code in a notification's text (ADR 0096). A number counts only when a word such
 * as "code" or "OTP" is about it, so prices, dates, phone numbers and order numbers don't. Missing a
 * code costs a button; offering the wrong number costs trust, so doubt means none.
 */
object OneTimeCode {
    /** Codes sit near the top; the rest of a long mail isn't worth the time. */
    private const val MAX_TEXT = 1_000
    /** How far a code of six digits or more may be from its word, within a sentence. */
    private const val NEAR = 60

    private val I = RegexOption.IGNORE_CASE

    /** Words that say a number is a code. "PIN" only in capitals: "pin" is also a verb and a place on a map. */
    private val word = Regex(
        """(?i:\p{L}*codes?|\p{L}*kod[eu]?|c[oó]digo|codice|cod|passcode|otp|totp|2fa|one[- ]time (?:password|pin|passcode)|""" +
            """verification number|\p{L}*код|kata sandi sekali pakai|رمز|कोड|ओटीपी|รหัส|mã(?: xác (?:minh|thực|nhận))?)(?![\p{L}])""" +
            """|\bPIN\b|验证码|驗證碼|校验码|動態密碼|动态码|認証コード|確認コード|認証番号|コード|인증번호|인증 ?코드""")

    /** Codes that aren't one-time: a promo, zip, area, error, QR or tracking code, and code that's written. */
    private const val OTHER_KINDS = "promo\\w*|discount|coupon|voucher|gift|referral|invite|invitation|zip|post|postal|pos|area|country|dialing|" +
        "error|status|exit|source|dress|bar|qr|qris|tracking|booking|reservation|order|product|item|colou?r|sort|swift|branch|" +
        "payment|ifsc|iban|bic|micr|hsn|sku|upc|ean|isbn|ussd|" +
        "diskon|kupon|pesanan|resi|referral|negara|wilayah|bayar|pembayaran|unik|transaksi|transfer|promocional|descuento|promozionale|rabatt\\w*|review|freeze|base"
    /** Cash on delivery, unless a one-time word follows; "cod" is Romanian for "code". */
    private const val CASH_ON_DELIVERY = "COD"
    /** Coding apps whose own name ends in "Code". */
    private const val APPS = "claude|vs|visual studio"
    private val otherBefore = Regex("""(?:^|[^\p{L}])(?:$OTHER_KINDS|$APPS)[- ]*$""", I)
    private val otherAfter = Regex("""^[- ]*(?:(?:de|di) )?(?:$OTHER_KINDS)(?!\p{L})""", I)
    private val otherWhole = Regex("(?:bar|post|zip|source|qr|promo|gutschein|rabatt|x|vs|en|de|uni|geo|op|byte)(?:codes?|kode?)", I)

    /** "Never share your PIN": a warning, which banks also put under messages that hold no code. */
    private val warning = Regex("""\b(?:never|not|don['’]?t|jangan|nunca|niemals|jamais|mai)\b[^.!?\n]{0,40}$""", I)
    /** A warning against passing the code on, which may name the code itself: "Never share this code: 4821". */
    private val sharing = Regex("""\b(?:shar(?:e|ing)|giv(?:e|ing)|tell|forward|disclose|reveal|(?:mem)?berikan|(?:mem)?bagikan|(?:mem)?beritahukan|""" +
        """sebarkan|compart\w+|partag\w+|communiqu\w+|condivid\w+|weiter\w+)\b""", I)

    /** Words only a one-time code has. "Code" and "PIN" on their own are said of much else. */
    private val sure = Regex("""(?:otp|totp|2fa|passcode|one[- ]time \w+|verification number|kata sandi sekali pakai|ओटीपी|""" +
        """验证码|驗證碼|校验码|動態密碼|动态码|認証コード|確認コード|認証番号|인증번호|인증 ?코드)""", I)
    private val sureBefore = Regex("""\b(?:verification|security|sign[- ]?in|log[- ]?in|authentication|one[- ]time|otp)[- ]*$""", I)
    private val sureAfter = Regex("""^[- ]*(?:(?:de|di) )?(?:otp|verif\w+|vérif\w+)""", I)

    /** What a sentence about an offer says, which makes a bare "code" a promo code. */
    private val offer = Regex("""\bat (?:the )?checkout\b|%|\b(?:off|discounts?|sale|promo\w*|coupons?|vouchers?|cashback|diskon|potongan|gratis|kupon)\b""", I)
    private val free = Regex("""(?<!feel )(?<!toll[- ])\bfree\b""", I)
    private val signIn = Regex("""\b(?:verif\w*|sign(?:ing)?[- ]?in|log(?:ging)?[- ]?in|one[- ]time)\b""", I)
    /** Talk of written code, where a number near "code" is a build or a commit. */
    private val coding = Regex("""\b(?:commit\w*|builds?|branch|merged?|deploy\w*|released?|pipeline|repo|refactor\w*|bugs?|broke|compil\w+)\b""", I)

    /** Six digits after "PIN" are also an Indian postal code, so those need "your" and a link as well. */
    private val pin = Regex("""PIN(?:codes?)?""", I)
    private val pinBefore = Regex("""\bPIN[- ]*$""", I)
    private val yours = Regex("""\b(?:your|anda|tu|votre|ihre?)\b""", I)
    /** A shop's word with a number on it: SAVE20, FRIEND50. */
    private val slogan = Regex("""[A-Z]{3,}\d{1,4}""")

    private val digits = Regex("""(?<![A-Za-z0-9])(?:[A-Z]-)?(\d{3}[- ]\d{3}|\d{4}[- ]\d{4}|\d{4,8})(?![A-Za-z0-9])""")
    /** Letters and digits together, all capitals, such as Steam's. */
    private val mixed = Regex("""(?<![A-Za-z0-9-])(?=[A-Z]*\d)(?=\d*[A-Z])(?!X+\d+(?![A-Z0-9]))([A-Z0-9]{5,8})(?![A-Za-z0-9-])""")

    /** What comes right before a number that isn't a code: money, a card's last digits, an order, a phone. */
    private val notAfter = Regex(
        """(?:[$€£¥₹₩#+*=/:@_•][ .:#]*|[.,]|\d[-.,:/ ]|(?:\b(?:rp|idr|usd|eur|gbp|inr|rs|sgd|myr|rm|no|ref|acct|telp?)\.?|\b[x×]+|""" +
            """\b(?:order|invoice|reference|ticket|account|a/c|card|kartu|rekening|flight|ending(?: in| with)?|berakhir|""" +
            """nomor|number|call|hubungi|phone|pesanan|resi|room|to|build|version|commit|release))[ :#]*)\z""", I)
    private val clock = Regex("""[:：]\s*\z""")
    private val notBefore = Regex(
        """^(?:[%€£¥₹₩元円원]|[-./:,]\d|[*•@]|\s?(?:usd|eur|idr|gbp|inr|rb|ribu|juta|km|kg|gb|mb|am|pm|""" +
            """min|mins|minutes?|menit|hours?|jam|days?|hari|points?|poin|lines?|files?|items?|people|orang)(?!\p{L}))""", I)

    /** All there is between a word and its code: "code is 4821", "OTP: 4821", "Use code 4821". */
    private val linkAfter = Regex(
        """(?:^|.*[\s:：=])["'“‘\s]*(?:is|are|adalah|ialah|yaitu|ist|lautet|est|es|é|è|jest|это)?["'“‘\s:：=\-–—は為为是]*$""", I)
    private val connector = Regex("""(?:[:：=\-–—は為为是]|(?:^|\s)(?:is|are|adalah|ialah|yaitu|ist|lautet|est|es|é|è|jest|это))["'“‘\s:：]*$""", I)
    private val bare = Regex("""^["'“‘\s:：=\-–—は為为是]*$""")
    /** Between a code and the word after it: "4821 is your code", "Use 4821 as your code". */
    private val linkBefore = Regex("""^["'”’\s]*(?:is|as|to|for|adalah|sebagai|untuk|ist|est|es|é|è|como|comme|als|[-–—])(?!\p{L})""", I)

    private val url = Regex("""\b(?:https?://|www\.)\S+""", I)
    /** The end of a sentence; the stop in "card no. 4821" isn't one. */
    private val breaks = Regex("""(?<!\b(?:no|ref|rp|rs|acct|tel|telp))[.!?](?=\s|$)|[。！？\n]""", I)
    /** Chat bold and the like, "*482913*": the marks go, what's inside stays. */
    private val marked = Regex("""(?<![\w*])([*_`])(?=[^\s*_`])([^*_`\n]*[^\s*_`])\1(?![\w*])""")

    /** [warned]: under a warning, [sharing] when that's one against passing the code on. [sure]: said of one-time codes only. [pin]: "PIN" or "PIN code". */
    private class Word(val from: Int, val to: Int, val warned: Boolean, val sharing: Boolean, val sure: Boolean, val pin: Boolean)
    private class Found(val code: String, val score: Int)

    /** The code in [text] as it's typed, without spaces or dashes, or null when there's none for sure. */
    fun find(text: CharSequence): String? {
        // Links hold numbers of their own. Blanked, not cut, so distances stay as they read.
        val linkless = url.replace(text.take(MAX_TEXT).toString()) { " ".repeat(it.value.length) }
        val s = marked.replace(linkless) { " ${it.groupValues[2]} " }
        val sentences = sentences(s)
        val words = words(s, sentences)
        if (words.isEmpty()) return null
        val found = ArrayList<Found>()
        for (m in digits.findAll(s) + mixed.findAll(s)) {
            val g = m.groups[1]!!
            score(s, m.range, g.value, words, sentences)?.let { found += Found(g.value.filter(Char::isLetterOrDigit), it) }
        }
        return found.minByOrNull { it.score }?.code
    }

    private fun words(s: String, sentences: List<IntRange>): List<Word> {
        fun IntRange.has(what: Regex) = what.containsMatchIn(s.substring(first, last + 1))
        val offers = sentences.filter { it.has(offer) }
        val given = offers + sentences.filter { it.has(free) }
        val all = word.findAll(s).mapNotNull { m ->
            val before = s.substring((m.range.first - 24).coerceAtLeast(0), m.range.first)
            val after = s.substring(m.range.last + 1, (m.range.last + 25).coerceAtMost(s.length))
            val named = sure.matches(m.value)
            if (!named && (otherWhole.matches(m.value) || otherBefore.containsMatchIn(before) || otherAfter.containsMatchIn(after))) return@mapNotNull null
            if (m.value == CASH_ON_DELIVERY && !sureAfter.containsMatchIn(after)) return@mapNotNull null
            val lead = s.substring((m.range.first - 60).coerceAtLeast(0), m.range.first)
            val warned = warning.find(lead)
            Word(m.range.first, m.range.last + 1,
                warned = warned != null, sharing = warned != null && sharing.containsMatchIn(warned.value),
                sure = named || sureBefore.containsMatchIn(before) || sureAfter.containsMatchIn(after),
                pin = pin.matches(m.value) || pinBefore.containsMatchIn(before))
        }.toList()
        // An offer anywhere makes a bare "code" doubtful, unless the text also speaks of a one-time code.
        val doubtful = offers.isNotEmpty() && all.none { it.sure } && !signIn.containsMatchIn(s)
        return if (doubtful) emptyList() else all.filter { w -> w.sure || given.none { w.from in it } }
    }

    private fun sentences(s: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var from = 0
        for (b in breaks.findAll(s)) {
            if (s.substring(from, b.range.first).isNotBlank()) out += from until b.range.first
            from = b.range.last + 1
        }
        if (s.substring(from).isNotBlank()) out += from until s.length
        return out
    }

    /** How far the number at [at] is from being the code: lower is surer, null is not one. */
    private fun score(s: String, at: IntRange, value: String, words: List<Word>, sentences: List<IntRange>): Int? {
        val from = at.first
        val to = at.last + 1
        val before = s.substring((from - 24).coerceAtLeast(0), from)
        val after = s.substring(to, (to + 16).coerceAtMost(s.length))
        if (notBefore.containsMatchIn(after)) return null
        // "code: 4821" ends in the same colon as "12:4821" does; only a digit before it makes it a time.
        val bad = notAfter.find(before)
        if (bad != null && !(clock.containsMatchIn(before) && !bad.value.first().isLetterOrDigit())) return null
        val here = sentences.indexOfFirst { from in it }
        val sentence = sentences.getOrNull(here) ?: return null

        // A code on a line of its own belongs to the words just before or after it.
        val alone = s.substring(sentence.first, sentence.last + 1).trim { !it.isLetterOrDigit() } == s.substring(from, to)
        val plain = value.all { it.isDigit() || it == ' ' || it == '-' }
        val length = value.count(Char::isLetterOrDigit)
        val year = plain && length == 4 && (value.startsWith("19") || value.startsWith("20"))
        val date = plain && value.length == 8 && Regex("(?:19|20)\\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])").matches(value)

        val written = coding.containsMatchIn(s.substring(sentence.first, sentence.last + 1))
        var best: Int? = null
        fun take(score: Int) { best = minOf(best ?: score, score) }
        for (w in words) {
            if (w.from < to && from < w.to) continue
            val follows = from >= w.to
            val gap = if (follows) s.substring(w.to, from) else s.substring(to, w.from)
            if (!w.sure && slogan.matches(value)) continue
            // Joined by "is" or a colon, or "as" and the like after it, not just next to it.
            val said = if (follows) connector.containsMatchIn(gap) else linkBefore.containsMatchIn(gap)
            if (w.pin && !w.sure && plain && length == 6 &&
                !(said && yours.containsMatchIn(s.substring((w.from - 16).coerceAtLeast(0), w.from) + gap))) continue
            if (w.from !in sentence) {
                val apart = kotlin.math.abs(sentences.indexOfFirst { w.from in it } - here)
                if (alone && !year && apart <= (if (follows) 2 else 1)) take(NEAR + gap.length)
                continue
            }
            if (gap.length > NEAR) continue
            val tight = follows && (bare.matches(gap) || gap.length <= 14 && linkAfter.matches(gap) && said)
            if (w.warned && !(w.sharing && tight)) continue
            if (written && !w.sure && !said) continue
            when {
                tight -> take(gap.length - NEAR)
                year || date || !plain -> {}
                said -> take(gap.length)
                // Six digits or more rarely mean anything else beside such a word; four or five often do.
                length >= 6 -> take(NEAR + gap.length)
            }
        }
        return best
    }
}
