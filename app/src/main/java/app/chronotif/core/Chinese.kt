// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import java.text.Normalizer

/** Pinyin as Search reads it (ADR 0112). */
object Chinese {
    private val TONES = Regex("[\\u0300\\u0301\\u0304\\u030c]")
    private val OTHER = Regex("[^a-z]")

    /** [text] the way the dictionary files pinyin: no tones, no spaces, ü as v. The build script's `pinyin_key` must match. */
    fun pinyinKey(text: String): String = plain(text).replace(TONES, "").replace("u\u0308", "v").replace(OTHER, "")

    /** Whether [typed] marks its tones and [reading] has the same ones, spaces aside. */
    fun sameTones(typed: String, reading: String): Boolean =
        TONES.containsMatchIn(plain(typed)) && plain(typed).filterNot(Char::isWhitespace) == plain(reading).filterNot(Char::isWhitespace)

    /** Every accent on its own; NFD writes ǚ as u, diaeresis, caron. */
    private fun plain(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
}
