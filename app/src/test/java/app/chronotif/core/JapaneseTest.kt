// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import app.chronotif.core.Japanese.Base
import app.chronotif.core.Japanese.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseTest {

    @Test fun inflectionsLeadToTheirDictionaryForm() {
        for ((typed, base) in listOf(
            "食べた" to Base("食べる", Kind.ICHIDAN),
            "食べています" to Base("食べる", Kind.ICHIDAN),
            "食べられませんでした" to Base("食べる", Kind.ICHIDAN),
            "食べさせられなかった" to Base("食べる", Kind.ICHIDAN),
            "飲んで" to Base("飲む", Kind.GODAN),
            "飲みたくない" to Base("飲む", Kind.GODAN),
            "書ける" to Base("書く", Kind.GODAN),
            "買わなかった" to Base("買う", Kind.GODAN),
            "行った" to Base("行く", Kind.GODAN),
            "待とう" to Base("待つ", Kind.GODAN),
            "来なかった" to Base("来る", Kind.KURU),
            "きました" to Base("くる", Kind.KURU),
            "しています" to Base("する", Kind.SURU),
            "勉強する" to Base("勉強", Kind.SURU_NOUN),
            "勉強しました" to Base("勉強", Kind.SURU_NOUN),
            "高くなかった" to Base("高い", Kind.ADJECTIVE),
            "高ければ" to Base("高い", Kind.ADJECTIVE),
        )) assertTrue("$typed: ${Japanese.bases(typed)}", base in Japanese.bases(typed))
    }

    @Test fun aWordWithNoEndingHasNoBase() {
        assertTrue(Japanese.bases("猫").isEmpty())
        assertTrue(Japanese.bases("").isEmpty())
    }

    @Test fun romajiIsReadAsKana() {
        for ((typed, kana) in listOf(
            "taberu" to "たべる", "nippon" to "にっぽん", "shimbun" to "しんぶん", "shinbun" to "しんぶん", "kon'ya" to "こんや",
            "konnichiha" to "こんにちは", "matcha" to "まっちゃ", "ryokou" to "りょこう", "Tsuki" to "つき", "ko-hi-" to "こひ",
        )) assertEquals(typed, listOf(kana), Japanese.kana(typed))
        assertTrue("とうきょう" in Japanese.kana("tōkyō"))
        assertTrue("こーひー" in Japanese.kana("kōhī"))
    }

    @Test fun whatIsntRomajiHasNoKana() {
        for (q in listOf("bank", "serendipity", "clock", "привет")) assertTrue(q, Japanese.kana(q).isEmpty())
    }

    @Test fun pinyinIsFiledWithoutTonesOrSpaces() {
        assertEquals("nihao", Chinese.pinyinKey("nǐ hǎo"))
        assertEquals("nv", Chinese.pinyinKey("nǚ"))
        assertEquals("lve", Chinese.pinyinKey("lüè"))
        assertTrue(Chinese.sameTones("nǐhǎo", "nǐ hǎo"))
        assertTrue("No tones typed", !Chinese.sameTones("nihao", "nǐ hǎo"))
    }
}
