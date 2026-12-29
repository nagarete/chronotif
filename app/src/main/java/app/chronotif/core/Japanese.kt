// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

/**
 * What a Japanese word typed into Search can stand for in the dictionary (ADR 0112): romaji read as
 * kana (taberu → たべる), and an inflected form led back to its base (食べました → 食べる).
 */
object Japanese {

    /** How a word inflects, as `build_glosses.py` writes it. [SURU_NOUN] is a noun that takes する. */
    enum class Kind(val code: String) {
        ICHIDAN("v1"), GODAN("v5"), KURU("vk"), SURU("vs"), SURU_NOUN("vsn"), ADJECTIVE("adj")
    }

    /** A dictionary form some text may be an inflection of, which holds only if the word there is of this [kind]. */
    data class Base(val form: String, val kind: Kind)

    // --- Inflections

    /** [ending] on a word of [kind] comes from [base]; the result inflects on as [then], or not at all. */
    private class Rule(val ending: String, val base: String, val kind: Kind, val then: Kind?)

    /** One godan row: the dictionary ending, its a, i, e and o stems, and its te and ta forms. */
    private class Row(val u: String, val a: String, val i: String, val e: String, val o: String, val te: String, val ta: String)

    private val ROWS = listOf(
        Row("う", "わ", "い", "え", "お", "って", "った"),
        Row("く", "か", "き", "け", "こ", "いて", "いた"),
        Row("ぐ", "が", "ぎ", "げ", "ご", "いで", "いだ"),
        Row("す", "さ", "し", "せ", "そ", "して", "した"),
        Row("つ", "た", "ち", "て", "と", "って", "った"),
        Row("ぬ", "な", "に", "ね", "の", "んで", "んだ"),
        Row("ぶ", "ば", "び", "べ", "ぼ", "んで", "んだ"),
        Row("む", "ま", "み", "め", "も", "んで", "んだ"),
        Row("る", "ら", "り", "れ", "ろ", "って", "った"),
    )

    /** What follows the stem ます does. */
    private val AFTER_MASU_STEM = listOf(
        "ます" to null, "ました" to null, "ません" to null, "ませんでした" to null, "ましょう" to null, "まして" to null,
        "なさい" to null, "ながら" to null, "そう" to null, "たい" to Kind.ADJECTIVE, "やすい" to Kind.ADJECTIVE,
        "にくい" to Kind.ADJECTIVE, "すぎる" to Kind.ICHIDAN,
    )

    /** What follows the stem ない does. */
    private val AFTER_NAI_STEM = listOf("ない" to Kind.ADJECTIVE, "ないで" to null, "ず" to null, "ずに" to null)

    /** What follows the te form, itself included. */
    private val AFTER_TE = listOf(
        "" to null, "いる" to Kind.ICHIDAN, "る" to Kind.ICHIDAN, "ある" to Kind.GODAN, "おく" to Kind.GODAN,
        "しまう" to Kind.GODAN, "みる" to Kind.ICHIDAN, "ください" to null,
    )

    /** What follows the ta form, itself included. */
    private val AFTER_TA = listOf("" to null, "ら" to null, "り" to null)

    /** By last letter, so a form is held only against the endings it can have. */
    private val RULES: Map<Char, List<Rule>> by lazy {
        val out = ArrayList<Rule>()
        fun add(stem: String, endings: List<Pair<String, Kind?>>, base: String, kind: Kind) =
            endings.forEach { (ending, then) -> out += Rule(stem + ending, base, kind, then) }
        for (r in ROWS) {
            add(r.i, AFTER_MASU_STEM, r.u, Kind.GODAN)
            add(r.a, AFTER_NAI_STEM + listOf("れる" to Kind.ICHIDAN, "せる" to Kind.ICHIDAN), r.u, Kind.GODAN)
            add(r.e, listOf("る" to Kind.ICHIDAN, "ば" to null, "" to null), r.u, Kind.GODAN)
            add(r.o, listOf("う" to null), r.u, Kind.GODAN)
            add(r.te, AFTER_TE, r.u, Kind.GODAN)
            add(r.ta, AFTER_TA, r.u, Kind.GODAN)
        }
        // 行く is the one godan verb whose te form isn't its row's.
        for (stem in listOf("行", "い")) {
            add(stem + "って", AFTER_TE, stem + "く", Kind.GODAN)
            add(stem + "った", AFTER_TA, stem + "く", Kind.GODAN)
        }
        val ichidan = AFTER_MASU_STEM + AFTER_NAI_STEM + AFTER_TE.map { (e, t) -> "て$e" to t } + AFTER_TA.map { (e, t) -> "た$e" to t } +
            listOf("られる" to Kind.ICHIDAN, "れる" to Kind.ICHIDAN, "させる" to Kind.ICHIDAN, "れば" to null, "ろ" to null, "よう" to null)
        add("", ichidan, "る", Kind.ICHIDAN)
        // する and 来る, whose stems change.
        add("し", AFTER_MASU_STEM + listOf("ない" to Kind.ADJECTIVE, "ないで" to null, "ろ" to null, "よう" to null), "する", Kind.SURU)
        add("して", AFTER_TE, "する", Kind.SURU)
        add("した", AFTER_TA, "する", Kind.SURU)
        add("さ", listOf("れる" to Kind.ICHIDAN, "せる" to Kind.ICHIDAN), "する", Kind.SURU)
        add("", listOf("せず" to null, "せずに" to null, "すれば" to null, "せよ" to null, "できる" to Kind.ICHIDAN), "する", Kind.SURU)
        for ((stem, base) in listOf("来" to "来る", "き" to "くる")) {
            add(stem, AFTER_MASU_STEM, base, Kind.KURU)
            add(stem + "て", AFTER_TE, base, Kind.KURU)
            add(stem + "た", AFTER_TA, base, Kind.KURU)
        }
        for ((stem, base) in listOf("来" to "来る", "こ" to "くる")) {
            add(stem, AFTER_NAI_STEM + listOf("られる" to Kind.ICHIDAN, "させる" to Kind.ICHIDAN, "い" to null, "よう" to null), base, Kind.KURU)
        }
        out += Rule("来れば", "来る", Kind.KURU, null)
        out += Rule("くれば", "くる", Kind.KURU, null)
        add("", listOf(
            "く" to null, "くて" to null, "かった" to null, "かったら" to null, "ければ" to null, "さ" to null, "そう" to null,
            "くない" to Kind.ADJECTIVE, "くなる" to Kind.GODAN, "すぎる" to Kind.ICHIDAN,
        ), "い", Kind.ADJECTIVE)
        out.groupBy { it.ending.lastOrNull() ?: ' ' }
    }

    /** Endings pile up (食べ-させ-られ-なかった), but rarely past this many. */
    private const val DEPTH = 5

    /**
     * The dictionary forms [key] may be an inflection of, the fewest endings taken off first. Each is
     * only a guess until the dictionary has it with that [Kind].
     */
    fun bases(key: String): List<Base> {
        val out = LinkedHashSet<Base>()
        // The text as it is, which may inflect as anything, then what each round takes it back to.
        var round: List<Pair<String, Kind?>> = listOf(key to null)
        repeat(DEPTH) { depth ->
            val next = ArrayList<Pair<String, Kind?>>()
            for ((text, kind) in round) {
                // 勉強する is listed as 勉強, a noun that takes する.
                if ((kind == null || kind == Kind.SURU) && text.length > 2 && text.endsWith("する")) {
                    out += Base(text.dropLast(2), Kind.SURU_NOUN)
                }
                for (rule in RULES[text.lastOrNull() ?: continue].orEmpty()) {
                    if (depth > 0 && rule.then != kind) continue
                    if (!text.endsWith(rule.ending)) continue
                    val stem = text.dropLast(rule.ending.length)
                    // Only する, 来る and 行く have nothing before their ending.
                    if (stem.isEmpty() && rule.base.length < 2) continue
                    val base = Base(stem + rule.base, rule.kind)
                    if (base.form != key && out.add(base)) next += base.form to base.kind
                }
            }
            round = next
        }
        return out.toList()
    }

    // --- Romaji

    private val SYLLABLES: Map<String, String> by lazy {
        val out = HashMap<String, String>()
        fun row(consonant: String, kana: String) = kana.split(' ').forEachIndexed { i, k -> if (k != "-") out[consonant + "aiueo"[i]] = k }
        row("", "あ い う え お"); row("k", "か き く け こ"); row("s", "さ し す せ そ"); row("t", "た ち つ て と")
        row("n", "な に ぬ ね の"); row("h", "は ひ ふ へ ほ"); row("m", "ま み む め も"); row("y", "や - ゆ - よ")
        row("r", "ら り る れ ろ"); row("w", "わ うぃ - うぇ を"); row("g", "が ぎ ぐ げ ご"); row("z", "ざ じ ず ぜ ぞ")
        row("d", "だ ぢ づ で ど"); row("b", "ば び ぶ べ ぼ"); row("p", "ぱ ぴ ぷ ぺ ぽ"); row("f", "ふぁ ふぃ ふ ふぇ ふぉ")
        row("j", "じゃ じ じゅ じぇ じょ"); row("v", "ゔぁ ゔぃ ゔ ゔぇ ゔぉ")
        row("sh", "しゃ し しゅ しぇ しょ"); row("ch", "ちゃ ち ちゅ ちぇ ちょ"); row("ts", "つぁ つぃ つ つぇ つぉ")
        for ((c, k) in listOf("k" to "き", "g" to "ぎ", "s" to "し", "z" to "じ", "j" to "じ", "t" to "ち", "n" to "に", "h" to "ひ", "b" to "び", "p" to "ぴ", "m" to "み", "r" to "り")) {
            row(c + "y", "${k}ゃ - ${k}ゅ - ${k}ょ")
        }
        out
    }

    /**
     * [text] in romaji as the kana it may spell, or nothing when it isn't romaji. A long vowel marked
     * ō is spelled more than one way (とう, とお, and とー in a borrowed word), so it gives several.
     */
    fun kana(text: String): List<String> {
        val plain = text.lowercase().filterNot { it == ' ' || it == '-' }
        if (plain.none { it in LONG }) return listOfNotNull(syllables(plain))
        return listOf(
            plain.map { LONG[it]?.let { v -> "$v" + if (v == 'o') 'u' else if (v == 'e') 'i' else v } ?: "$it" },
            plain.map { LONG[it]?.let { v -> "$v$v" } ?: "$it" },
            plain.map { LONG[it]?.let { v -> "${v}ー" } ?: "$it" },
        ).mapNotNull { syllables(it.joinToString("")) }.distinct()
    }

    private val LONG = mapOf('ā' to 'a', 'ī' to 'i', 'ū' to 'u', 'ē' to 'e', 'ō' to 'o', 'â' to 'a', 'î' to 'i', 'û' to 'u', 'ê' to 'e', 'ô' to 'o')

    private fun syllables(s: String): String? {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val next = s.getOrNull(i + 1)
            when {
                c == 'ー' -> { out.append(c); i++ }
                // ん before a consonant or at the end, or marked off with an apostrophe (kon'ya).
                c == 'n' && next == '\'' -> { out.append('ん'); i += 2 }
                c == 'n' && (next == null || next !in "aiueoy") -> { out.append('ん'); i++ }
                // Hepburn writes ん as m before b, m and p (shimbun).
                c == 'm' && next != null && next in "bmp" -> { out.append('ん'); i++ }
                // A doubled consonant is a small っ, and Hepburn doubles ch as tch.
                c == next && c !in "aiueo" || c == 't' && next == 'c' -> { out.append('っ'); i++ }
                else -> {
                    val length = (3 downTo 1).firstOrNull { i + it <= s.length && s.substring(i, i + it) in SYLLABLES } ?: return null
                    out.append(SYLLABLES[s.substring(i, i + length)])
                    i += length
                }
            }
        }
        return out.toString().ifEmpty { null }
    }
}
