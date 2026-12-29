// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import java.text.Normalizer

/**
 * Definitions (ADR 0026, ADR 0112): which typed text asks for a word's meanings, the dictionary keys to try
 * for it, and the entries the card shows. The dictionary itself is [app.chronotif.Dictionary].
 */
object Definitions {

    /** What the typed text asks for: [word], and whether it said so (`define …`) or is a bare word. */
    data class Ask(val word: String, val explicit: Boolean)

    /** The languages with a dictionary, each its own switch and download. */
    enum class Language(val tag: String) { ENGLISH("en"), JAPANESE("ja"), CHINESE("zh") }

    /** The first four are WordNet's; the rest only Japanese has. */
    enum class Pos(val code: String) {
        NOUN("n"), VERB("v"), ADJECTIVE("a"), ADVERB("r"), EXPRESSION("e"), PARTICLE("p"), PRONOUN("o"), COUNTER("c"),
        INTERJECTION("i"), CONJUNCTION("j"), PREFIX("x"), SUFFIX("s"), NUMBER("m"), AUXILIARY("u");

        companion object {
            fun of(code: String): Pos? = entries.firstOrNull { it.code == code }
        }
    }

    data class Sense(val definition: String, val example: String?)

    /** One part of speech of a word, its senses in the dictionary's order (most common first). CC-CEDICT gives no [pos]. */
    data class Entry(val word: String, val pos: Pos?, val ipa: String?, val senses: List<Sense>)

    /**
     * A word's [entries], the part of speech with the most senses first. [typed] is the form asked
     * about; it differs from [word] when it led there as an inflection (geese, ran, ice creams).
     */
    data class Found(
        val typed: String,
        val word: String,
        val entries: List<Entry>,
        val language: Language = Language.ENGLISH,
        /** Kana or pinyin, when [word] doesn't already say how it's read. */
        val reading: String? = null,
        /** The same word's other spelling: traditional for simplified, or the kanji of a word usually in kana. */
        val other: String? = null,
        val inflected: Boolean = key(typed).trimEnd('.') != key(word).trimEnd('.'),
    )

    /** Senses the card shows before "Show more". */
    const val SHOWN = 3

    /** Words one card holds at most, "Show more" included: a syllable like shi spells hundreds. */
    const val WORDS = 12

    /**
     * How many senses of each word a card with [words] of them shows at first. はし is a bridge, an
     * edge and chopsticks, so several words share the room one has.
     */
    fun shownEach(words: Int): Int = (SHOWN + minOf(words, SHOWN) - 1) / minOf(words, SHOWN)

    /** Longest phrase looked up; WordNet's phrases rarely pass four words. */
    private const val MAX_WORDS = 4

    /** A bare word needs this many letters, so the first keystrokes of an app's name don't bring up "c" or "ma". */
    const val BARE_MIN_LETTERS = 3

    /** The dictionary's key for [text]; the build script's `key` must match. */
    fun key(text: String): String =
        text.replace('’', '\'').replace('‘', '\'').trim().split(WHITESPACE).joinToString(" ").lowercase()

    /** The Japanese and Chinese dictionaries' key for [text]; `build_glosses.py`'s `key` must match. Katakana is filed as hiragana. */
    fun glossKey(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).replace(WHITESPACE, "").lowercase()
            .map { if (it in 'ァ'..'ヶ') it - 0x60 else it }.joinToString("")

    private val WHITESPACE = Regex("\\s+")
    private val WORD = Regex("^[\\p{L}〇][\\p{L}〇・'’.\\- ]*$")

    private val EXPLICIT = listOf(
        Regex("^define\\s+(.+)$"),
        Regex("^definition\\s+of\\s+(.+)$"),
        Regex("^(?:what\\s+is\\s+|what's\\s+|whats\\s+)?the\\s+meaning\\s+of\\s+(.+)$"),
        Regex("^meaning\\s+of\\s+(.+)$"),
        Regex("^what\\s+does\\s+(.+?)\\s+mean$"),
        Regex("^(.+?)\\s+(?:meaning|definition)$"),
    )

    /** What [query] asks to define, or null when it isn't a word or a request for one. */
    fun ask(query: String): Ask? {
        val q = key(query).trimEnd('?', '.', '!', ' ', '？', '。', '！').replace('’', '\'')
        if (q.isEmpty()) return null
        for (r in EXPLICIT) {
            val m = r.matchEntire(q) ?: continue
            val word = m.groupValues[1].trim().trim('"', '\'', '“', '”').trim()
            return if (isWord(word)) Ask(word, explicit = true) else null
        }
        if (!isWord(q)) return null
        val enough = when (scriptOf(q)) {
            // One character is a whole word (猫).
            Script.HAN -> 1
            // は and に are in every sentence, and the first key of every word.
            Script.KANA -> 2
            Script.OTHER -> BARE_MIN_LETTERS
        }
        if (q.count { it.isLetter() || it == '〇' } < enough) return null
        return Ask(q, explicit = false)
    }

    /** What a word is written in, which says whose it can be. */
    private enum class Script { KANA, HAN, OTHER }

    /** Any kana makes it Japanese (食べる); Han characters alone are both languages' (大学). */
    private fun scriptOf(word: String): Script = when {
        word.any { it in 'ぁ'..'ゖ' || it in 'ァ'..'ヺ' || it in 'ｦ'..'ﾟ' } -> Script.KANA
        word.any { it == '〇' || Character.isIdeographic(it.code) } || word.codePoints().anyMatch(Character::isIdeographic) -> Script.HAN
        else -> Script.OTHER
    }

    /**
     * The languages [ask]'s word may be in, in the order their cards show. Han characters go by the
     * phone's own languages ([phone], its language tags in order), then Japanese first. Latin letters
     * are English, and romaji or pinyin only when a meaning was asked for: a bare "men" isn't 们.
     */
    fun languages(ask: Ask, phone: List<String>): List<Language> = when (scriptOf(ask.word)) {
        Script.KANA -> listOf(Language.JAPANESE)
        Script.HAN -> listOf(Language.JAPANESE, Language.CHINESE)
            .sortedBy { l -> phone.indexOfFirst { it.substringBefore('-') == l.tag }.let { if (it < 0) Int.MAX_VALUE else it } }
        Script.OTHER -> if (ask.explicit) Language.entries else listOf(Language.ENGLISH)
    }

    /** Whether [word] is spelled in Latin letters, so Japanese and Chinese read it as romaji and pinyin. */
    fun spelledOut(word: String): Boolean = scriptOf(word) == Script.OTHER

    private fun isWord(s: String) = s.isNotEmpty() && WORD.matches(s) && s.split(' ').size <= MAX_WORDS

    /**
     * WordNet's detachment rules (its "morphy"), for regular inflections the dictionary doesn't
     * list: cats → cat, boxes → box, walked → walk, making → make, bigger → big. Most likely first;
     * each is only a guess until the dictionary has it. For a phrase they apply to its last word.
     */
    fun bases(key: String): List<String> {
        val out = LinkedHashSet<String>()
        for ((suffix, ending) in DETACH) {
            if (key.length > suffix.length + 1 && key.endsWith(suffix)) {
                val base = key.dropLast(suffix.length) + ending
                if (base != key && base.last() != ' ') out += base
            }
        }
        // Doubled consonants: running → run, bigger → big, stopped → stop.
        for (suffix in listOf("ing", "ed", "er", "est")) {
            val stem = key.removeSuffix(suffix)
            if (stem != key && stem.length >= 3 && stem.last() == stem[stem.length - 2] && stem.last() !in "aeiou") {
                out += stem.dropLast(1)
            }
        }
        return out.toList()
    }

    private val DETACH = listOf(
        // Nouns.
        "ses" to "s", "xes" to "x", "zes" to "z", "ches" to "ch", "shes" to "sh", "men" to "man", "ies" to "y", "s" to "",
        // Verbs.
        "es" to "e", "es" to "", "ed" to "e", "ed" to "", "ing" to "e", "ing" to "",
        // Adjectives.
        "est" to "", "est" to "e", "er" to "", "er" to "e",
    )

    /** The parts of speech in the card's order: most senses first, ties in the usual noun, verb, adjective, adverb order. */
    fun order(entries: List<Entry>): List<Entry> =
        entries.sortedWith(compareByDescending<Entry> { it.senses.size }.thenBy { it.pos?.ordinal })

    /** How many senses [entries] have between them, to tell whether "Show more" is needed. */
    fun total(entries: List<Entry>) = entries.sumOf { it.senses.size }
}
