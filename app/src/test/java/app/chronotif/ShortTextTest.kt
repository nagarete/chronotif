// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Context
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Holds what the user reads to the lengths in CONTRIBUTING.md's "Keep explanations short". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ShortTextTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private companion object {
        /** What sits under a Settings row: a string with `_desc` in its name. */
        const val DESCRIPTION = 80
        const val OTHER = 120

        /**
         * Text that stays long because the user agrees to it or is stuck without it. CONTRIBUTING.md
         * lists the same ones; adding to it is the maintainer's call.
         */
        val LONG = setOf(
            "privacy_body",
            "usage_data_desc",
            "status_swipe_service_desc",
            "perm_autostart_desc",
            "perm_xiaomi_desc",
            "perm_disconnected_xiaomi",
            "perm_restricted_hint",
        )

        /** The last release published before the limits; its notes and older ones stay as they were. */
        const val LAST_LONG_RELEASE = "0.4.0"
    }

    private val strings: Map<String, String> by lazy {
        R.string::class.java.fields.associate { it.name to context.resources.getText(it.getInt(null)).toString() }
    }

    private fun limit(name: String) = if ("_desc" in name) DESCRIPTION else OTHER

    private fun assertShort(tooLong: List<String>) =
        assertTrue("Shorten these (CONTRIBUTING.md, \"Keep explanations short\"):\n" + tooLong.joinToString("\n"), tooLong.isEmpty())

    @Test fun `text in the app is short`() {
        assertShort(strings
            // Search words for Settings, never shown.
            .filterKeys { !it.startsWith("settings_keywords") && it !in LONG }
            .filter { (name, text) -> text.length > limit(name) }
            .map { (name, text) -> "$name: ${text.length} characters, at most ${limit(name)}" })
    }

    @Test fun `the exceptions still need to be long`() {
        assertEquals(emptyList<String>(), LONG.filter { (strings[it]?.length ?: 0) <= limit(it) })
    }

    @Test fun `release notes are short`() {
        val json = JSONObject(context.assets.open("releases.json").bufferedReader().use { it.readText() })
        val stable = json.getJSONArray("stable").let { a -> (0 until a.length()).map(a::getJSONObject) }
        val releases = listOfNotNull(json.optJSONObject("next")) + stable.takeWhile { it.getString("version") != LAST_LONG_RELEASE }
        assertShort(releases.flatMap { release ->
            val notes = release.optJSONArray("notes")
            (listOf(release.optString("headline")) + (0 until (notes?.length() ?: 0)).map { notes!!.getString(it) })
                .filter { it.length > OTHER }
                .map { "${release.getString("version")}: ${it.length} characters, at most $OTHER: $it" }
        })
    }
}
