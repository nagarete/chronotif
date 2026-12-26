// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Locale

/**
 * Numbers in Search's answers, read and written the way the phone's language does (ADR 0005, 0008):
 * in English 50,000 is fifty thousand and 1.5 is one and a half; in Indonesian those are 50.000 and 1,5.
 */
class Numbers(val locale: Locale) {
    private val symbols = DecimalFormatSymbols.getInstance(locale)
    val group: Char = symbols.groupingSeparator
    val decimal: Char = symbols.decimalSeparator

    /** The language groups thousands with a space ("10 000"), which people type as a plain one. */
    private val spaced = group.isWhitespace() || group == NBSP || group == NNBSP

    /**
     * What [c] stands for in this language: a no-break space groups, "." is the decimal point
     * wherever it doesn't group, and Arabic's own separators may be typed as "," and ".".
     */
    private fun read(c: Char): Char = when {
        c == NBSP || c == NNBSP || (c == ' ' && spaced) -> group
        c == '.' && group != '.' -> decimal
        c == ',' && decimal == ARABIC_DECIMAL -> group
        else -> c
    }

    /**
     * Reads one number written with this language's separators. Thousands are grouped by three
     * digits after a first group of one to three that doesn't start with 0, or the Indian way
     * ("1,50,000") where a comma groups. A lone separator that can't be grouping ("1.5" or "0.125"
     * in Indonesian) is taken as the decimal point, which is what the person meant. Returns null if
     * it isn't a number, or can't be told: "50.000" where a space groups and a comma is the point.
     */
    fun parse(text: String): Double? {
        if (spaced && decimal != '.' && DOT_GROUPED.matches(text)) return null
        val s = String(CharArray(text.length) { read(text[it]) })
        if (s.isEmpty() || s.any { !it.isDigit() && it != group && it != decimal }) return null
        if (!s.any(Char::isDigit)) return null
        val decimals = s.count { it == decimal }
        if (decimals > 1) return null
        val whole = s.substringBefore(decimal)
        val fraction = if (decimals == 1) s.substringAfter(decimal) else ""
        if (fraction.contains(group)) return null
        val groups = whole.split(group)
        val plain = when {
            groups.size == 1 -> whole
            groups[0].length in 1..3 && groups[0][0] != '0' && groups.drop(1).all { it.length == 3 } -> groups.joinToString("")
            group == ',' && INDIAN.matches(whole) -> groups.joinToString("")
            // One separator that can't be grouping, and no decimal point: it's the decimal point. A space never is.
            groups.size == 2 && decimals == 0 && !spaced -> return "${groups[0].ifEmpty { "0" }}.${groups[1]}".toDoubleOrNull()
            else -> return null
        }
        return "${plain.ifEmpty { "0" }}.${fraction.ifEmpty { "0" }}".toDoubleOrNull()
    }

    /** True for the characters a number can be written with here, but for a plain space ([end]). */
    fun isNumberChar(c: Char) = c.isDigit() || (c != ' ' && read(c).let { it == group || it == decimal })

    /**
     * Where the number starting at [from] in [s] ends. Where a space groups, a plain one between a
     * digit and exactly three digits is part of the number: "10 000 km".
     */
    fun end(s: String, from: Int): Int {
        var i = from
        while (i < s.length && (isNumberChar(s[i]) || (i > from && groupsAt(s, i)))) i++
        return i
    }

    private fun groupsAt(s: String, i: Int) = spaced && s[i] == ' ' && s[i - 1].isDigit() &&
        i + 3 < s.length && (1..3).all { s[i + it].isDigit() } && s.getOrNull(i + 4)?.isDigit() != true

    /**
     * Rounds to [significant] digits, drops trailing zeros, and groups the thousands. Values too
     * large or small to read in full use the scientific form.
     */
    fun format(value: Double, significant: Int, maxFraction: Int = 20): String {
        if (value.isNaN() || value.isInfinite()) return value.toString()
        if (value == 0.0) return "0"
        val rounded = BigDecimal(value).round(MathContext(significant, RoundingMode.HALF_EVEN)).stripTrailingZeros()
        val magnitude = Math.abs(value)
        if (magnitude >= 1e15 || magnitude < 1e-6) {
            return DecimalFormat("0.${"#".repeat(significant - 1)}E0", symbols).format(rounded)
        }
        val scale = rounded.scale().coerceIn(0, maxFraction)
        return (NumberFormat.getNumberInstance(locale) as DecimalFormat).apply {
            isGroupingUsed = true
            minimumFractionDigits = 0
            maximumFractionDigits = scale
            roundingMode = RoundingMode.HALF_EVEN
        }.format(rounded)
    }

    /**
     * Money, grouped ("1,250,000"): [fraction] decimals ("12.50"), or between [fewest] and
     * [fraction] for a coin, whose amounts need more (ADR 0052).
     */
    fun money(value: Double, fraction: Int, fewest: Int = fraction): String =
        (NumberFormat.getNumberInstance(locale) as DecimalFormat).apply {
            isGroupingUsed = true
            minimumFractionDigits = fewest
            maximumFractionDigits = fraction
            roundingMode = RoundingMode.HALF_EVEN
        }.format(value)

    fun plainMoney(value: Double, fraction: Int, fewest: Int = fraction): String =
        money(value, fraction, fewest).filter { it != group && it != NBSP && it != NNBSP }

    /** The same number for pasting: no grouping, this language's decimal point. */
    fun plain(value: Double, significant: Int, maxFraction: Int = 20): String =
        format(value, significant, maxFraction).filter { it != group && it != NBSP && it != NNBSP }

    companion object {
        /** French and others group with a (narrow) no-break space. */
        private const val NBSP = ' '
        private const val NNBSP = ' '
        private const val ARABIC_DECIMAL = '\u066B'
        private val DOT_GROUPED = Regex("[1-9][0-9]{0,2}\\.[0-9]{3}")
        private val INDIAN = Regex("[1-9][0-9]?(,[0-9]{2})+,[0-9]{3}")

        /** [s] with any script's digits as 0-9: an Arabic or Hindi keyboard may type its own. */
        fun latinDigits(s: String): String =
            if (s.none { it.isDigit() && it !in '0'..'9' }) s
            else String(CharArray(s.length) { i -> if (s[i].isDigit()) '0' + Character.digit(s[i], 10) else s[i] })
    }
}
