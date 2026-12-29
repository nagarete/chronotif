// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Context
import android.net.Uri
import app.chronotif.core.Appearance
import app.chronotif.core.CustomAction
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture
import app.chronotif.core.Level
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The Settings backup carries the settings to a file and back, and a bad file changes nothing (ADR 0109). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SettingsBackupTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val settings get() = Prefs.store

    @Before fun setUp() {
        for (f in listOf(Prefs.SETTINGS_FILE, Prefs.STATE_FILE, "custom_actions"))
            context.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
        CustomActions.forget()
        Prefs.init(context)
    }

    private fun read(text: String) = SettingsBackup.decode(text)
    private fun ready(text: String) = (read(text) as SettingsBackup.Read.Ready).contents

    private fun import(contents: SettingsBackup.Contents): Boolean {
        var result: Boolean? = null
        SettingsBackup.import(context, contents) { result = it }
        idleUntil { result != null }
        return result!!
    }

    /** The settings as they are, less the ones saying where Settings was open. */
    private fun saved() = settings.all.filterKeys { !it.startsWith("settings_section") && !it.startsWith("settings_tab") }

    /** Sets every setting that is a plain property to something, as moving every control would. */
    private fun setEverything() {
        for (m in Prefs::class.java.methods.filter { it.name.startsWith("set") && it.parameterCount == 1 }) {
            val type = m.parameterTypes[0]
            val v: Any? = when {
                type == Boolean::class.java -> true
                type == Int::class.java -> 1
                type == Long::class.java -> 5L
                type == Float::class.java -> 0.22f
                type == String::class.java -> "x"
                type == Set::class.java -> setOf("x", "y")
                type.isEnum -> type.enumConstants!!.last()
                else -> continue
            }
            m.invoke(Prefs, v)
        }
        Prefs.applyStyle(Appearance.Style.FROSTED)
        HandleGesture.entries.forEach { Prefs.setHandleAction(it, HandleAction.APP, "example.app", "id") }
        Prefs.setAppLevel("example.chat|0", Level.PRIORITY)
        Prefs.setChannelLevel("example.chat|0", "news", Level.QUIET)
        LockSetups.add(context)
    }

    @Test fun `every setting has a type, so none is dropped by an import`() {
        setEverything()
        assertTrue(settings.all.size > 90)
        assertEquals("Give these a type in SettingsBackup", emptyList<String>(), SettingsBackup.untyped(settings.all))
    }

    @Test fun `an import brings back every setting`() {
        setEverything()
        // A picture's file isn't in the backup, and its setup says so on another phone.
        Prefs.lockPicture = false
        Dictionary.entries.forEach { it.on = false }
        val before = saved()
        val file = SettingsBackup.encode(settings.all, emptyList())
        settings.edit().clear().commit()
        Prefs.init(context)
        Prefs.usageData = true
        assertTrue(import(ready(file)))
        // By key, so a failure names the setting.
        for (key in before.keys + saved().keys - "lock_setups") assertEquals(key, before[key], saved()[key])
        fun setups(s: Map<String, *>) = LockSetups.decode(s["lock_setups"] as String).associate { it.id to it.look - "lock_picture" }
        assertEquals(setups(before), setups(saved()))
        assertEquals(Level.PRIORITY, Prefs.appLevel("example.chat|0").level)
        assertEquals(HandleAction.APP, Prefs.handleAction(HandleGesture.TAP))
    }

    @Test fun `what the file never set goes back to its default`() {
        val file = SettingsBackup.encode(settings.all, emptyList())
        Prefs.cardSize = 120
        assertTrue(import(ready(file)))
        assertEquals(100, Prefs.cardSize)
    }

    @Test fun `nothing from notifications and no place in Settings is in the file`() {
        Prefs.markChecked(5_000L)
        Prefs.pin("k", Prefs.PIN_FOREVER)
        Prefs.usageId = "install"
        Prefs.setSettingsTab("PANEL", "x")
        val text = SettingsBackup.encode(settings.all, emptyList())
        for (word in listOf("last_check", "pins", "install", "settings_tab")) assertFalse(word, word in text)
    }

    @Test fun `a broken file is refused whole`() {
        fun file(settings: String, format: String = "1", app: String = "chronotif") =
            """{"app":"$app","format":$format,"settings":$settings}"""
        assertTrue(read(file("""{"card_size":120}""")) is SettingsBackup.Read.Ready)
        for (bad in listOf(
            "", "not json", "[]", file("[]"), file("{}", app = "other"), file("{}", format = "0"),
            file("""{"card_size":"big"}"""), file("""{"card_size":1.5}"""), file("""{"card_size":99999999999}"""),
            file("""{"enabled":1}"""), file("""{"app_levels":[1]}"""), file("""{"handle_y":"top"}"""),
            file("""{"swipe_left":null}"""),
        )) assertEquals(bad, SettingsBackup.Read.Unreadable, read(bad))
        assertEquals(SettingsBackup.Read.TooNew, read(file("{}", format = "2")))
    }

    @Test fun `a setting this version doesn't know is left out`() {
        val c = ready("""{"app":"chronotif","format":1,"settings":{"card_size":120,"from_next_year":{"a":1}}}""")
        assertEquals(mapOf<String, Any>("card_size" to 120), c.settings)
    }

    @Test fun `a Lock setup's value of the wrong type is left out`() {
        val setups = """[{"id":2,"look":{"lock_clock_size":{"s":"big"},"lock_show_time":{"b":false},"enabled":{"b":false}}}]"""
        val c = ready(JSONObject().put("app", "chronotif").put("format", 1)
            .put("settings", JSONObject().put("lock_setups", setups)).toString())
        assertEquals(mapOf<String, Any>("lock_show_time" to false), LockSetups.decode(c.settings["lock_setups"] as String).single().look)
    }

    @Test fun `Usage data turned off here stays off, and turned off in the file goes off`() {
        val on = SettingsBackup.encode(settings.all + ("usage_data" to true), emptyList())
        Prefs.usageData = false
        assertTrue(import(ready(on)))
        assertFalse(Prefs.usageData)
        Prefs.usageData = true
        assertTrue(import(ready(SettingsBackup.encode(mapOf("usage_data" to false), emptyList()))))
        assertFalse(Prefs.usageData)
    }

    @Test fun `a Lock setup keeps its picture only where this phone has one`() {
        Prefs.lockPicture = true
        val file = ready(SettingsBackup.encode(settings.all, emptyList()))
        assertTrue(import(file))
        assertFalse(Prefs.lockPicture)

        LockPicture.file(context, 1).writeText("picture")
        LockPicture.file(context, 7).writeText("left out")
        assertTrue(import(file))
        assertTrue(Prefs.lockPicture)
        idleUntil { !LockPicture.file(context, 7).exists() }
        assertEquals(setOf(1), LockPicture.kept(context))
    }

    private fun request(id: String, target: String = "https://home.example", token: String = "secret") = CustomAction(
        id = id, name = "Lights", kind = CustomAction.Kind.REQUEST, target = target, headers = listOf("Authorization" to token))

    @Test fun `header values stay out of the file, and their names are kept`() {
        val sealed = request("b").copy(headers = emptyList(), sealedHeaders = "sealed-text")
        val text = SettingsBackup.encode(emptyMap<String, Any>(), listOf(request("a"), sealed))
        assertFalse("secret" in text)
        assertFalse("sealed-text" in text)
        val c = ready(text)
        assertEquals(listOf("Authorization" to ""), c.actions.first().headers)
        assertTrue(c.hasHeaders)
    }

    @Test fun `an import adds actions and deletes none`() {
        val mine = request("mine")
        val merged = SettingsBackup.merge(listOf(mine, request("both")), listOf(request("both", token = "").copy(name = "Lamp"), request("new", token = "")))
        assertEquals(listOf("mine", "both", "new"), merged.map { it.id })
        assertEquals(mine, merged[0])
        assertEquals("Lamp", merged[1].name)
        assertEquals("The phone still has its value", listOf("Authorization" to "secret"), merged[1].headers)
    }

    @GoodTest("a file sending a saved token to another address")
    @Test fun `a saved header value never follows an action to another address`() {
        val file = listOf(request("a", target = "https://elsewhere.example", token = ""))
        assertEquals(listOf("Authorization" to ""), SettingsBackup.merge(listOf(request("a")), file).single().headers)
        val sealed = request("a").copy(headers = emptyList(), sealedHeaders = "s")
        assertEquals(null, SettingsBackup.merge(listOf(sealed), file).single().sealedHeaders)
    }

    @Test fun `it is written to a file and read back`() {
        val uri = Uri.fromFile(File(context.cacheDir, "backup.json"))
        Prefs.cardSize = 120
        var wrote: Boolean? = null
        SettingsBackup.export(context, uri) { wrote = it }
        idleUntil { wrote != null }
        assertEquals(true, wrote)
        var got: SettingsBackup.Read? = null
        SettingsBackup.read(context, uri) { got = it }
        idleUntil { got != null }
        assertEquals(120, (got as SettingsBackup.Read.Ready).contents.settings["card_size"])

        got = null
        SettingsBackup.read(context, Uri.fromFile(File(context.cacheDir, "gone.json"))) { got = it }
        idleUntil { got != null }
        assertEquals(SettingsBackup.Read.Unreadable, got)
    }
}
