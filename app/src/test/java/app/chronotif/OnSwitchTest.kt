// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.chronotif.ui.PanelActivity
import app.chronotif.ui.SetupActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNotificationListenerService
import java.time.Duration

/** *Chronotif is on*, turned off, stops the notification listener and keeps its access (ADR 0075). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OnSwitchTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val me get() = ComponentName(context, ListenerService::class.java)
    private var service: ServiceController<ListenerService>? = null

    @Before fun setUp() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        // Settings as an install past First run sees them (ADR 0083).
        Prefs.firstRunDone = true
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", me.flattenToString())
    }

    @After fun tearDown() {
        // Off first, so destroying it doesn't ask for a rebind.
        Prefs.enabled = false
        service?.destroy()
        NotifStore.disconnect()
    }

    private fun connect(): ListenerService =
        Robolectric.buildService(ListenerService::class.java).create().also { service = it }.get().apply { onListenerConnected() }

    private fun rebinds() = ShadowNotificationListenerService.getRebindRequestCount()

    private fun hearsTheScreen() =
        shadowOf(context).registeredReceivers.any { it.intentFilter.hasAction(Intent.ACTION_SCREEN_ON) }

    @Test fun `turning it off stops tracking notifications and the screen`() {
        connect()
        assertNotNull(ListenerService.instance)
        assertTrue(NotifStore.connected)
        assertTrue(hearsTheScreen())

        OnSwitch.set(context, false)
        assertNull(ListenerService.instance)
        assertFalse(NotifStore.connected)
        assertFalse(hearsTheScreen())
    }

    @Test fun `a listener Android connects while it's off lets go again`() {
        Prefs.enabled = false
        connect()
        assertNull(ListenerService.instance)
        assertFalse(NotifStore.connected)
        assertFalse(hearsTheScreen())
    }

    @Test fun `it asks to reconnect when turned on, and not when the disconnect finishes`() {
        val listener = connect()
        OnSwitch.set(context, false)
        val before = rebinds()
        listener.onListenerDisconnected()
        assertEquals(before, rebinds())

        OnSwitch.set(context, true)
        assertEquals(before + 1, rebinds())
    }

    @Test fun `without notification access, turning it on asks for nothing`() {
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
        val before = rebinds()
        OnSwitch.set(context, true)
        assertEquals(before, rebinds())
    }

    private fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun `a Panel opened while it's off says so instead of asking for access`() {
        Prefs.enabled = false
        val panel = Robolectric.buildActivity(PanelActivity::class.java).setup().get()
        val shown = texts(panel.window.decorView)
        assertTrue(context.getString(R.string.off_title) in shown)
        assertFalse(context.getString(R.string.no_access_title) in shown)
    }

    @Test fun `a Panel opened before Android has connected asks for access only if that takes too long`() {
        val panel = Robolectric.buildActivity(PanelActivity::class.java).setup().get()
        val title = context.getString(R.string.no_access_title)
        assertFalse(title in texts(panel.window.decorView))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertTrue(title in texts(panel.window.decorView))

        connect()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertFalse(title in texts(panel.window.decorView))
    }

    @Test fun `a Panel opened without notification access says so at once`() {
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
        val panel = Robolectric.buildActivity(PanelActivity::class.java).setup().get()
        assertTrue(context.getString(R.string.no_access_title) in texts(panel.window.decorView))
    }

    @Test fun `Settings doesn't report the listener as disconnected while it's off`() {
        Prefs.enabled = false
        val settings = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertFalse(context.getString(R.string.perm_disconnected) in texts(settings.window.decorView))
    }
}
