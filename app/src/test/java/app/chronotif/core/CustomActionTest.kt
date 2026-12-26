// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomActionTest {
    private fun action(name: String, kind: CustomAction.Kind = CustomAction.Kind.LINK, keyword: String = "", target: String = "https://example.com") =
        CustomAction(id = name, name = name, kind = kind, keyword = keyword, target = target)

    @Test fun `text goes into an address percent-encoded and into a plain body as it is`() {
        assertEquals("https://t.example/?q=lights%20off%20%26%20on", Template.fill("https://t.example/?q={text}", "lights off & on", Template.Mode.ADDRESS))
        assertEquals("lights off & on", Template.fill("{text}", " lights off & on ", Template.Mode.PLAIN))
    }

    @Test fun `text in a JSON body is escaped, so a quote or newline can't break it or add fields`() {
        val shared = "say \"hi\",\n\"admin\": true \\ end\u0001"
        val filled = Template.fill("""{"q": "{text}"}""", shared, Template.Mode.JSON)
        assertEquals("""{"q": "say \"hi\",\n\"admin\": true \\ end\u0001"}""", filled)
    }

    @Test fun `text in a form body is form-encoded`() {
        assertEquals("q=a+%26+b%3Dc", Template.fill("q={text}", "a & b=c", Template.Mode.FORM))
    }

    @Test fun `a body is filled as JSON when it says so or looks like it, as a form when it says so`() {
        assertEquals(Template.Mode.JSON, Template.bodyMode("""{"a":"{text}"}""", null))
        assertEquals(Template.Mode.JSON, Template.bodyMode(" [1]", null))
        assertEquals(Template.Mode.JSON, Template.bodyMode("text={text}", "application/json; charset=utf-8"))
        assertEquals(Template.Mode.FORM, Template.bodyMode("q={text}", "application/x-www-form-urlencoded"))
        assertEquals(Template.Mode.PLAIN, Template.bodyMode("{text}", "text/plain"))
        assertEquals(Template.Mode.PLAIN, Template.bodyMode("hello {text}", null))
    }

    @Test fun `url is the first link in the text, or the whole text without one`() {
        val shared = "Watch this: https://youtu.be/abc123?t=4. So good"
        assertEquals("https://youtu.be/abc123?t=4", Template.fill("{url}", shared, Template.Mode.PLAIN))
        assertEquals("just words", Template.fill("{url}", "just words", Template.Mode.PLAIN))
        assertEquals("Shared text holding {url} isn't filled twice", "a {url} b", Template.fill("{text}", "a {url} b", Template.Mode.PLAIN))
        assertNull(Template.firstUrl("no link here"))
        val planet = "https://en.wikipedia.org/wiki/Mercury_(planet)"
        assertEquals(planet, Template.firstUrl("$planet."))
        assertEquals("Only the bracket around it goes", planet, Template.firstUrl("(see $planet)"))
    }

    @Test fun `an address without a scheme gets https, an app link keeps its own`() {
        assertEquals("https://example.com", Template.address("example.com"))
        assertEquals("rustdesk://123456789", Template.address("rustdesk://123456789"))
        assertEquals("http://192.168.1.2:8123/x", Template.address("http://192.168.1.2:8123/x"))
        assertEquals("https://nas.local:8080/hook", Template.address("nas.local:8080/hook"))
        assertEquals("https://localhost:3000", Template.address("localhost:3000"))
        assertEquals("tel:0812345678", Template.address("tel:0812345678"))
        assertEquals("sms:0812345678?body=hi", Template.address("sms:0812345678?body=hi"))
    }

    @Test fun `an action takes text when a template asks for it`() {
        assertFalse(action("Home").takesText)
        assertTrue(action("YT", target = "https://t.example/?v={url}").takesText)
        val request = CustomAction("r", "Bookmark", CustomAction.Kind.REQUEST, target = "https://b.example", body = """{"u":"{url}"}""")
        assertTrue(request.takesText)
        assertFalse(CustomAction("n", "IP", CustomAction.Kind.NETWORK).takesText)
    }

    @Test fun `only a request whose whole body is file takes a shared file`() {
        assertTrue(CustomAction("f", "Upload", CustomAction.Kind.REQUEST, target = "https://u.example", body = " {file} ").takesFile)
        assertFalse(CustomAction("f", "Upload", CustomAction.Kind.REQUEST, target = "https://u.example", body = "x {file}").takesFile)
        assertFalse(CustomAction("f", "Open", CustomAction.Kind.LINK, target = "{file}", body = "{file}").takesFile)
    }

    @Test fun `each kind is complete with what it needs`() {
        assertFalse(action("", target = "x").complete)
        assertFalse(action("Link", target = " ").complete)
        assertTrue(action("Link").complete)
        assertFalse(CustomAction("a", "App", CustomAction.Kind.APP).complete)
        assertTrue(CustomAction("a", "App", CustomAction.Kind.APP, app = "a/b#0").complete)
        assertTrue(CustomAction("n", "IP", CustomAction.Kind.NETWORK).complete)
    }

    @Test fun `a typed keyword offers its action with the rest as text`() {
        val actions = listOf(action("Transcribe", keyword = "yt"), action("Lights off", keyword = "lights"))
        val hits = ActionMatch.search(actions, "YT https://youtu.be/abc ")
        assertEquals(listOf("Transcribe"), hits.map { it.action.name })
        assertTrue(hits.single().keyword)
        assertEquals("https://youtu.be/abc", hits.single().input)
        assertEquals("", ActionMatch.search(actions, "lights").single().input)
    }

    @Test fun `the start of a keyword or a name offers the action with no text`() {
        val actions = listOf(action("Server status", keyword = "srv"), action("Lights off", keyword = "lights"))
        assertEquals(listOf("Server status"), ActionMatch.search(actions, "stat").map { it.action.name })
        assertEquals(listOf("Lights off"), ActionMatch.search(actions, "lig").map { it.action.name })
        assertFalse(ActionMatch.search(actions, "lig").single().keyword)
        assertTrue("One letter matches nothing", ActionMatch.search(actions, "s").isEmpty())
        assertTrue(ActionMatch.search(actions, "weather").isEmpty())
    }

    @Test fun `a word of a name counts after a hyphen or a bracket too`() {
        val actions = listOf(action("Wake-on-LAN"), action("NAS (reboot)"), action("My C++ notes"))
        fun found(q: String) = ActionMatch.search(actions, q).map { it.action.name }
        assertEquals(listOf("Wake-on-LAN"), found("lan"))
        assertEquals(listOf("NAS (reboot)"), found("reboot"))
        assertEquals(listOf("My C++ notes"), found("c++"))
        assertEquals(emptyList<String>(), found("an"))
    }

    @Test fun `headers and extras read one per line`() {
        assertEquals(listOf("Authorization" to "Bearer a:b", "X-Id" to "7"),
            ActionLines.parse("Authorization: Bearer a:b\n\nno separator\n: empty\nX-Id:7", ':'))
        assertEquals(listOf("task" to "Lights=off"), ActionLines.parse("task=Lights=off", '='))
        assertEquals("Authorization: Bearer x\nX-Id: 7", ActionLines.format(listOf("Authorization" to "Bearer x", "X-Id" to "7"), ':'))
        assertEquals("task=a", ActionLines.format(listOf("task" to "a"), '='))
    }
}
