// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Looper
import android.view.WindowManager
import app.chronotif.ui.FirstRunActivity
import app.chronotif.ui.SetupActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl

/** Notification access first, "Display over other apps" second: the edge handle still appears, from Settings or First run. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HandleAfterOverlayTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        android.provider.Settings.Secure.putString(
            context.contentResolver, "enabled_notification_listeners",
            ComponentName(context, ListenerService::class.java).flattenToString(),
        )
    }

    @After fun tearDown() {
        Prefs.enabled = false
        ListenerService.instance?.onListenerDisconnected()
        NotifStore.disconnect()
        ShadowSettings.setCanDrawOverlays(false)
    }

    private fun handles(): Int {
        val wm = context.getSystemService(WindowManager::class.java)
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views
            .count { (it.layoutParams as? WindowManager.LayoutParams)?.title == "Chronotif handle" }
    }

    @GoodTest("no edge handle when Display over other apps is allowed second")
    @Test fun `granting display over other apps after the listener connected shows the handle`() {
        ShadowSettings.setCanDrawOverlays(false)
        Robolectric.buildService(ListenerService::class.java).create().get().onListenerConnected()
        assertEquals(0, handles())

        val settings = Robolectric.buildActivity(SetupActivity::class.java).setup()
        ShadowSettings.setCanDrawOverlays(true)
        settings.pause().resume()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, handles())
    }

    @Test fun `a handle turned off stays off when display over other apps is granted`() {
        Prefs.handleEnabled = false
        ShadowSettings.setCanDrawOverlays(false)
        Robolectric.buildService(ListenerService::class.java).create().get().onListenerConnected()

        val settings = Robolectric.buildActivity(SetupActivity::class.java).setup()
        ShadowSettings.setCanDrawOverlays(true)
        settings.pause().resume()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, handles())
    }

    @Test fun `granting display over other apps from first run shows the handle`() {
        ShadowSettings.setCanDrawOverlays(false)
        Robolectric.buildService(ListenerService::class.java).create().get().onListenerConnected()
        assertEquals(0, handles())

        val firstRun = Robolectric.buildActivity(FirstRunActivity::class.java).setup()
        ShadowSettings.setCanDrawOverlays(true)
        firstRun.pause().resume()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, handles())
    }
}
