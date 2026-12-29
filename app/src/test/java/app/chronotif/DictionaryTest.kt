// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Context
import app.chronotif.core.Definitions.Pos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DictionaryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        Prefs.init(context)
        Prefs.definitions = true
        Prefs.definitionsJapanese = false
        Prefs.definitionsChinese = false
        DictionaryFixture.install(context)
    }

    @Test fun aWordHasItsSensesInOrderWithExamplesAndPronunciation() {
        val found = Dictionary.ENGLISH.lookup(context, "Bank").single()
        assertEquals("bank", found.word)
        assertFalse(found.inflected)
        assertEquals(listOf(Pos.NOUN, Pos.VERB), found.entries.map { it.pos })
        val noun = found.entries.first()
        assertEquals("bæŋk", noun.ipa)
        assertEquals("sloping land beside a body of water", noun.senses.first().definition)
        assertEquals("they pulled the canoe up on the bank", noun.senses.first().example)
        assertEquals(4, noun.senses.size)
    }

    @Test fun anIrregularFormLeadsToItsWord() {
        val found = Dictionary.ENGLISH.lookup(context, "geese").single()
        assertEquals("goose", found.word)
        assertEquals("geese", found.typed)
    }

    @Test fun aRegularFormLeadsToItsWord() {
        assertEquals("cat", Dictionary.ENGLISH.lookup(context, "cats").single().word)
        assertEquals("run", Dictionary.ENGLISH.lookup(context, "running").single().word)
        assertEquals("ice cream", Dictionary.ENGLISH.lookup(context, "ice creams").single().word)
    }

    @Test fun anAbbreviationIsFoundWithoutItsLastDot() {
        val found = Dictionary.ENGLISH.lookup(context, "p.m").single()
        assertEquals("p.m.", found.word)
        assertFalse("The same word, not a form of it", found.inflected)
    }

    @Test fun anUnknownWordHasNothing() {
        assertTrue(Dictionary.ENGLISH.lookup(context, "chronotif").isEmpty())
    }

    @Test fun nothingIsLookedUpWhileOff() {
        Prefs.definitions = false
        assertTrue(Dictionary.ENGLISH.lookup(context, "bank").isEmpty())
        assertEquals(Dictionary.State.OFF, Dictionary.ENGLISH.state())
    }

    @Test fun turningOffDeletesTheDictionary() {
        Dictionary.ENGLISH.lookup(context, "bank")
        Dictionary.ENGLISH.turnOff(context)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        // The deletion runs on the background lane.
        val dir = File(context.noBackupFilesDir, "definitions")
        repeat(100) { if (dir.exists()) Thread.sleep(10) }
        assertFalse(dir.exists())
        assertFalse(Prefs.definitions)
    }

    @Test fun aFirstDownloadThatFailsSaysSoBeforeAnyLookup() {
        java.io.File(context.noBackupFilesDir, "definitions").deleteRecursively()
        // As in a fresh process: nothing has looked at the disk.
        ReflectionHelpers.setField(Dictionary.ENGLISH, "scanned", false)
        ReflectionHelpers.setField(Dictionary.ENGLISH, "have", false)
        val was = Dictionary.ENGLISH.source
        Dictionary.ENGLISH.source = "http://127.0.0.1:1/none.gz"
        try {
            var ok: Boolean? = null
            Dictionary.ENGLISH.turnOn(context)
            Dictionary.ENGLISH.download(context) { ok = it }
            repeat(300) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); if (ok == null) Thread.sleep(10) }
            assertEquals(false, ok)
            assertEquals(Dictionary.State.FAILED, Dictionary.ENGLISH.state())
        } finally {
            Dictionary.ENGLISH.source = was
        }
    }

    // --- Japanese and Chinese (ADR 0112)

    private fun japanese(word: String) = Dictionary.JAPANESE.lookup(context, word)
    private fun chinese(word: String) = Dictionary.CHINESE.lookup(context, word)

    private fun withBoth() {
        Prefs.definitionsJapanese = true
        Prefs.definitionsChinese = true
        DictionaryFixture.installJapanese(context)
        DictionaryFixture.installChinese(context)
    }

    @Test fun aJapaneseWordIsFoundByItsKanjiKanaOrRomaji() {
        withBoth()
        for (typed in listOf("食べる", "たべる", "taberu")) {
            val found = japanese(typed).single()
            assertEquals(typed, "食べる", found.word)
            assertEquals("たべる", found.reading)
            assertFalse(typed, found.inflected)
            assertEquals(listOf(Pos.VERB), found.entries.map { it.pos })
            assertEquals("to eat", found.entries.first().senses.first().definition)
        }
        assertEquals("Hiragana finds a katakana word", "コーヒー", japanese("こーひー").single().word)
        assertEquals("珈琲", japanese("コーヒー").single().other)
    }

    @Test fun wordsThatSoundAlikeAllShowTheLikeliestFirst() {
        withBoth()
        assertEquals(listOf("橋", "端", "箸"), japanese("はし").map { it.word })
    }

    @Test fun anInflectedJapaneseWordLeadsToItsBase() {
        withBoth()
        val found = japanese("食べました").single()
        assertEquals("食べる", found.word)
        assertTrue(found.inflected)
        assertEquals("勉強", japanese("勉強しました").single().word)
        assertEquals("した is a tongue and did", listOf("舌", "する"), japanese("した").map { it.word })
        assertTrue("A noun doesn't inflect", japanese("猫ます").isEmpty())
    }

    @Test fun aChineseWordIsFoundByEitherSpellingOrPinyin() {
        withBoth()
        assertEquals("nǐ hǎo", chinese("你好").single().reading)
        assertEquals("你好", chinese("ni hao").single().word)
        assertEquals("大学" to "大學", chinese("大学").single().let { it.word to it.other })
        assertEquals("The spelling typed heads the card", "大學" to "大学", chinese("大學").single().let { it.word to it.other })
        assertEquals("No part of speech in CC-CEDICT", listOf<Pos?>(null), chinese("猫").single().entries.map { it.pos })
    }

    @Test fun aTypedToneComesFirst() {
        withBoth()
        assertEquals(listOf("马", "妈"), chinese("ma").map { it.word })
        assertEquals(listOf("妈", "马"), chinese("mā").map { it.word })
    }

    @Test fun eachLanguageIsTurnedOffOnItsOwn() {
        withBoth()
        Dictionary.JAPANESE.turnOff(context)
        assertTrue(japanese("猫").isEmpty())
        assertEquals("猫", chinese("猫").single().word)
        assertEquals("bank", Dictionary.ENGLISH.lookup(context, "bank").single().word)
    }
}
