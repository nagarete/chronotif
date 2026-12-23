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
        "error|status|exit|source|dress|bar|qr|tracking|booking|reservation|order|product|item|colou?r|sort|swift|branch|" +
        "diskon|kupon|pesanan|resi|referral|negara|wilayah|bayar|promocional|descuento|promozionale|rabatt\\w*|review|freeze|base"
    private val otherBefore = Regex("""(?:^|[^\p{L}])(?:$OTHER_KINDS)[- ]*$""", I)
    private val otherAfter = Regex("""^[- ]*(?:(?:de|di) )?(?:$OTHER_KINDS)(?!\p{L})""", I)
    private val otherWhole = Regex("(?:bar|post|zip|source|qr|promo|gutschein|rabatt)(?:codes?|kode?)", I)

    /** "Never share your PIN": a warning, which banks also put under messages that hold no code. */
    private val warning = Regex("""\b(?:never|not|don['’]?t|jangan|nunca|niemals|jamais|mai)\b[^.!?\n]{0,40}$""", I)

    private val digits = Regex("""(?<![A-Za-z0-9])(?:[A-Z]-)?(\d{3}[- ]\d{3}|\d{4}[- ]\d{4}|\d{4,8})(?![A-Za-z0-9])""")
    /** Letters and digits together, all capitals, such as Steam's. */
    private val mixed = Regex("""(?<![A-Za-z0-9-])(?=[A-Z]*\d)(?=\d*[A-Z])([A-Z0-9]{5,8})(?![A-Za-z0-9-])""")

    /** What comes right before a number that isn't a code: money, a card's last digits, an order, a phone. */
    private val notAfter = Regex(
        """(?:[$€£¥₹₩#+*=/:@_•.,]|\d[-.,:/ ]|\b(?:rp|idr|usd|eur|gbp|inr|rs|sgd|myr|rm)\.?|\b[x×]+|""" +
            """\b(?:order|invoice|ref|reference|ticket|account|acct|a/c|card|kartu|rekening|flight|ending(?: in| with)?|berakhir|""" +
            """no|nomor|number|call|hubungi|telp|phone|pesanan|resi|room|to))[ .:#]*\z""", I)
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
    private val breaks = Regex("""[.!?](?=\s|$)|[。！？\n]""")

    private class Word(val from: Int, val to: Int, val warned: Boolean)
    private class Found(val code: String, val score: Int)

    /** The code in [text] as it's typed, without spaces or dashes, or null when there's none for sure. */
    fun find(text: CharSequence): String? {
        // Links hold numbers of their own. Blanked, not cut, so distances stay as they read.
        val s = url.replace(text.take(MAX_TEXT).toString()) { " ".repeat(it.value.length) }
        val words = words(s)
        if (words.isEmpty()) return null
        val sentences = sentences(s)
        val found = ArrayList<Found>()
        for (m in digits.findAll(s) + mixed.findAll(s)) {
            val g = m.groups[1]!!
            score(s, m.range, g.value, words, sentences)?.let { found += Found(g.value.filter(Char::isLetterOrDigit), it) }
        }
        return found.minByOrNull { it.score }?.code
    }

    private fun words(s: String): List<Word> = word.findAll(s).filter { m ->
        !otherWhole.matches(m.value) &&
            !otherBefore.containsMatchIn(s.substring((m.range.first - 24).coerceAtLeast(0), m.range.first)) &&
            !otherAfter.containsMatchIn(s.substring(m.range.last + 1, (m.range.last + 25).coerceAtMost(s.length)))
    }.map { m ->
        Word(m.range.first, m.range.last + 1, warning.containsMatchIn(s.substring((m.range.first - 60).coerceAtLeast(0), m.range.first)))
    }.toList()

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

        var best: Int? = null
        fun take(score: Int) { best = minOf(best ?: score, score) }
        for (w in words) {
            if (w.from < to && from < w.to) continue
            val follows = from >= w.to
            val gap = if (follows) s.substring(w.to, from) else s.substring(to, w.from)
            if (w.from !in sentence) {
                val apart = kotlin.math.abs(sentences.indexOfFirst { w.from in it } - here)
                if (alone && !year && apart <= (if (follows) 2 else 1)) take(NEAR + gap.length)
                continue
            }
            if (w.warned || gap.length > NEAR) continue
            val tight = follows && (bare.matches(gap) || gap.length <= 14 && linkAfter.matches(gap) && connector.containsMatchIn(gap))
            val linked = tight || if (follows) connector.containsMatchIn(gap) else linkBefore.containsMatchIn(gap)
            when {
                tight -> take(gap.length - NEAR)
                year || date || !plain -> {}
                linked -> take(gap.length)
                // Six digits or more rarely mean anything else beside such a word; four or five often do.
                length >= 6 -> take(NEAR + gap.length)
            }
        }
        return best
    }
}
