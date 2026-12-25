// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import app.chronotif.core.CustomAction
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import app.chronotif.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CustomActionsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @org.junit.Before fun setup() = Prefs.init(context)

    private val request = CustomAction(
        id = "1", name = "Lights off", kind = CustomAction.Kind.REQUEST, keyword = "lights", favourite = true,
        target = "http://home.example/api", method = "POST", body = """{"t":"{text}"}""",
        headers = listOf("Authorization" to "Bearer secret-token"),
    )

    @Test fun `the library reads back as it was written, headers only in their sealed form`() {
        val app = CustomAction("2", "RustDesk", CustomAction.Kind.APP, app = "com.carriez.flutter_hbb/.Main#0",
            target = "rustdesk://123", extras = listOf("k" to "v"))
        val json = CustomActions.encode(listOf(request, app)) { "sealed:" + it.reversed() }!!
        assertFalse("The token never sits in the stored JSON as written", "secret-token" in json.toString())
        val back = CustomActions.decode(json) { it.removePrefix("sealed:").reversed() }
        assertEquals(listOf(request, app), back)
    }

    @Test fun `headers that can't be unsealed are kept sealed, and saving again keeps them`() {
        val json = CustomActions.encode(listOf(request)) { "sealed-blob" }!!
        val back = CustomActions.decode(json) { null }.single()
        assertTrue("Never shown garbled", back.headers.isEmpty())
        assertEquals("sealed-blob", back.sealedHeaders)
        // Saving any action again writes the blob back as it was, without calling hide.
        val again = CustomActions.encode(listOf(back)) { error("nothing to seal") }!!
        assertEquals("sealed-blob", again.getJSONObject(0).getString("headers"))
        // Typing the headers again replaces them.
        val retyped = back.copy(headers = listOf("Authorization" to "Bearer new"), sealedHeaders = null)
        assertEquals("new-seal", CustomActions.encode(listOf(retyped)) { "new-seal" }!!.getJSONObject(0).getString("headers"))
    }

    private fun prefs() = context.getSharedPreferences("custom_actions", Context.MODE_PRIVATE)

    private fun idleFor(done: () -> Boolean) {
        repeat(300) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
    }

    private fun saveAndWait(list: List<CustomAction>): Boolean? {
        var result: Boolean? = null
        CustomActions.save(context, list) { result = it }
        idleFor { result != null }
        return result
    }

    @Test fun `a shared table or contact card reaches the file entry, and plain text only the text one`() {
        fun entries(type: String) = context.packageManager.queryIntentActivities(
            android.content.Intent(android.content.Intent.ACTION_SEND).setType(type),
            android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS or android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.name.substringAfterLast('.') }
        for (type in listOf("text/csv", "text/x-vcard", "text/html", "image/png")) assertEquals(type, listOf("ShareFile"), entries(type))
        assertEquals(listOf("ShareText"), entries("text/plain"))
    }

    @Test fun `a keystore that refuses to seal fails the save and changes nothing`() {
        CustomActions.forget()
        prefs().edit().clear().commit()
        val plain = CustomAction("2", "IP", CustomAction.Kind.NETWORK)
        assertEquals(true, saveAndWait(listOf(plain)))
        val before = prefs().getString("actions", null)
        // Robolectric has no AndroidKeyStore, so sealing the header fails here, as a broken keystore would.
        assertEquals(false, saveAndWait(listOf(plain, request)))
        assertEquals(before, prefs().getString("actions", null))
        assertEquals(listOf(plain), CustomActions.now)
        CustomActions.forget()
    }

    @Test fun `a library that doesn't parse is backed up and never saved over`() {
        CustomActions.forget()
        prefs().edit().clear().putString("actions", "[{broken").commit()
        assertEquals(false, saveAndWait(listOf(CustomAction("3", "IP", CustomAction.Kind.NETWORK))))
        assertEquals("[{broken", prefs().getString("actions", null))
        assertEquals("[{broken", prefs().getString("actions_unreadable", null))
        prefs().edit().clear().commit()
        CustomActions.forget()
    }

    @Test fun `directions by motorcycle are saved and start Maps in its two-wheeler mode`() {
        val ride = CustomAction("5", "Ride home", CustomAction.Kind.PLACE, target = "Jalan Merdeka 1",
            travel = CustomAction.Travel.MOTORCYCLE)
        assertEquals(listOf(ride), CustomActions.decode(CustomActions.encode(listOf(ride)) { it }!!) { it })
        val maps = "com.google.android.apps.maps"
        org.robolectric.Shadows.shadowOf(context.packageManager)
            .installPackage(android.content.pm.PackageInfo().apply { packageName = maps })
        var ran: CustomActions.Ran? = null
        CustomActions.run(context, ride, "") { ran = it }
        assertEquals(CustomActions.Ran.Opened, ran)
        val started = org.robolectric.Shadows.shadowOf(context as Application).nextStartedActivity
        assertEquals(maps, started.`package`)
        assertEquals("google.navigation:q=Jalan%20Merdeka%201&mode=l", started.dataString)
    }

    @Test fun `an action that takes text isn't run without it from a gesture or corner`() {
        CustomActions.forget()
        prefs().edit().clear().commit()
        val bookmark = CustomAction("4", "Bookmark", CustomAction.Kind.LINK, target = "https://b.example/?u={url}")
        assertEquals(true, saveAndWait(listOf(bookmark)))
        CustomActions.startAlone(context, "4")
        idleFor { org.robolectric.shadows.ShadowToast.getTextOfLatestToast() != null }
        assertEquals(context.getString(R.string.action_needs_text), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals("Nothing opened", null, org.robolectric.Shadows.shadowOf(context as Application).nextStartedActivity)
        saveAndWait(emptyList())
        CustomActions.forget()
    }

    @GoodTest("a slow server holding a Custom action open past its deadline")
    @Test fun `a server that answers too slowly is cut off at the deadline`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/slow") { ex ->
            ex.sendResponseHeaders(200, 0)
            ex.responseBody.use { out ->
                repeat(30) { out.write('x'.code); out.flush(); Thread.sleep(100) }
            }
        }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
        val was = CustomActions.deadlineMs
        CustomActions.deadlineMs = 500
        try {
            val started = System.currentTimeMillis()
            val reply = CustomActions.fetch("http://127.0.0.1:${server.address.port}/slow", "GET", emptyList(), null, null)!!
            assertTrue(reply.timedOut)
            assertTrue("Cut off near the deadline", System.currentTimeMillis() - started < 2500)
        } finally {
            CustomActions.deadlineMs = was
            server.stop(0)
        }
    }

    @Test fun `the Share menu lists Chronotif only while an action takes what's shared`() {
        val pm = context.packageManager
        fun on(name: String) = pm.getComponentEnabledSetting(ComponentName(context, name)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        ShareTargets.update(context, listOf(CustomAction("n", "IP", CustomAction.Kind.NETWORK)))
        assertFalse(on("app.chronotif.ui.ShareText"))
        assertFalse(on("app.chronotif.ui.ShareFile"))
        ShareTargets.update(context, listOf(request))
        assertTrue(on("app.chronotif.ui.ShareText"))
        assertFalse(on("app.chronotif.ui.ShareFile"))
        ShareTargets.update(context, listOf(request.copy(body = "{file}", headers = emptyList(), target = "https://u.example")))
        assertTrue(on("app.chronotif.ui.ShareFile"))
        ShareTargets.update(context, emptyList())
        assertFalse(on("app.chronotif.ui.ShareText"))
        assertFalse(on("app.chronotif.ui.ShareFile"))
    }

    @Test fun `a request sends its method, headers and body, and reads the reply`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var seen = ""
        server.createContext("/api") { ex ->
            seen = ex.requestMethod + " " + ex.requestHeaders.getFirst("Authorization") + " " +
                ex.requestHeaders.getFirst("Content-Type") + " " + ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val reply = "{\n  \"state\": \"off\"\n}".toByteArray()
            ex.sendResponseHeaders(200, reply.size.toLong())
            ex.responseBody.use { it.write(reply) }
        }
        server.start()
        try {
            val reply = CustomActions.fetch("http://127.0.0.1:${server.address.port}/api", "post",
                listOf("Authorization" to "Bearer t"), """{"t":"x"}""".toByteArray(), null)!!
            assertEquals("""POST Bearer t application/json {"t":"x"}""", seen)
            assertEquals(200, reply.code)
            assertEquals("""200 OK · { "state": "off" }""", reply.summary())
        } finally {
            server.stop(0)
        }
    }

    @Test fun `a second run on other text is sent too, and a double tap sends one request both hear`() {
        val sent = java.util.concurrent.CopyOnWriteArrayList<String>()
        val answer = java.util.concurrent.CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            sent += ex.requestBody.readBytes().toString(Charsets.UTF_8)
            answer.await()
            ex.sendResponseHeaders(200, 2)
            ex.responseBody.use { it.write("ok".toByteArray()) }
        }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
        try {
            val save = CustomAction("6", "Save link", CustomAction.Kind.REQUEST,
                target = "http://127.0.0.1:${server.address.port}/", method = "POST", body = "{text}")
            val heard = ArrayList<String>()
            fun run(link: String) = CustomActions.run(context, save, link) { heard += "$link ${(it as CustomActions.Ran.Answer).ok}" }
            run("https://a.example")
            run("https://a.example")
            run("https://b.example")
            answer.countDown()
            idleFor { heard.size == 3 }
            assertEquals(listOf("https://a.example", "https://b.example"), sent.toList())
            assertEquals(listOf("https://a.example true", "https://a.example true", "https://b.example true"), heard)
        } finally {
            answer.countDown()
            server.stop(0)
        }
    }

    @Test fun `the online check names the connection only when it knows it`() {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val was = CustomActions.onlineUrl
        CustomActions.onlineUrl = "http://127.0.0.1:1/"
        try {
            fun said(transport: Int): String {
                val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
                org.robolectric.Shadows.shadowOf(caps).addTransportType(transport)
                org.robolectric.Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
                var ran: CustomActions.Ran? = null
                CustomActions.run(context, CustomAction("7", "Online?", CustomAction.Kind.NETWORK, check = CustomAction.Check.ONLINE), "") { ran = it }
                idleFor { ran != null }
                return (ran as CustomActions.Ran.Answer).text
            }
            assertEquals("Connected to mobile data, but no internet", said(android.net.NetworkCapabilities.TRANSPORT_CELLULAR))
            assertEquals("Connected to Ethernet, but no internet", said(android.net.NetworkCapabilities.TRANSPORT_ETHERNET))
            assertEquals("Connected to Bluetooth, but no internet", said(android.net.NetworkCapabilities.TRANSPORT_BLUETOOTH))
            assertEquals("Connected, but no internet", said(android.net.NetworkCapabilities.TRANSPORT_USB))
        } finally {
            CustomActions.onlineUrl = was
        }
    }

    @Test fun `a server that isn't there is no reply`() {
        assertEquals(null, CustomActions.fetch("http://127.0.0.1:1/x", "GET", emptyList(), null, null))
    }
}
