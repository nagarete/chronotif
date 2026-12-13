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
        val json = CustomActions.encode(listOf(request, app)) { "sealed:" + it.reversed() }
        assertFalse("The token never sits in the stored JSON as written", "secret-token" in json.toString())
        val back = CustomActions.decode(json) { it.removePrefix("sealed:").reversed() }
        assertEquals(listOf(request, app), back)
    }

    @Test fun `headers that can't be unsealed are dropped, the action kept`() {
        val json = CustomActions.encode(listOf(request)) { "sealed" }
        val back = CustomActions.decode(json) { null }.single()
        assertTrue(back.headers.isEmpty())
        assertEquals(request.copy(headers = emptyList()), back)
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

    @Test fun `a server that isn't there is no reply`() {
        assertEquals(null, CustomActions.fetch("http://127.0.0.1:1/x", "GET", emptyList(), null, null))
    }
}
