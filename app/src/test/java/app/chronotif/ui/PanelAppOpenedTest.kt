// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import app.chronotif.ListenerService
import app.chronotif.NotifStore
import app.chronotif.Prefs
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
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** An app opened from outside the Panel, as from a heads-up banner, closes it (ADR 0092). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PanelAppOpenedTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var listener: ListenerService

    @Before fun setUp() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        ShadowSettings.setCanDrawOverlays(true)
        listener = Robolectric.buildService(ListenerService::class.java).create().get()
        listener.onListenerConnected()
    }

    @After fun tearDown() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        Panel.reset()
        Prefs.enabled = false
        listener.onListenerDisconnected()
        NotifStore.disconnect()
        ShadowSettings.setCanDrawOverlays(false)
    }

    private fun openPanel() {
        Panel.open(context)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        root().dispatchWindowFocusChanged(true)
        assertOpen(true)
    }

    private fun root(): ViewGroup {
        val wm = context.getSystemService(WindowManager::class.java)
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views
            .last { (it.layoutParams as? WindowManager.LayoutParams)?.title == "Chronotif panel" } as ViewGroup
    }

    private fun assertOpen(open: Boolean) = assertEquals(if (open) View.VISIBLE else View.INVISIBLE, root().visibility)

    private val toActivity get() =
        PendingIntent.getActivity(context, 1, Intent(context, SetupActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    private val toBackground get() =
        PendingIntent.getBroadcast(context, 1, Intent("example.READ"), PendingIntent.FLAG_IMMUTABLE)

    private fun message(tap: PendingIntent?) = Notification.Builder(context, "messages")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Maya Chen")
        .setAutoCancel(true)
        .setContentIntent(tap)
        .build()

    private fun call(ongoing: Boolean = false): Notification {
        val leo = Person.Builder().setName("Leo Martin").build()
        return Notification.Builder(context, "calls")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .setContentIntent(toActivity)
            .setStyle(
                if (ongoing) Notification.CallStyle.forOngoingCall(leo, toBackground)
                else Notification.CallStyle.forIncomingCall(leo, toBackground, toActivity),
            )
            .build()
    }

    @Suppress("DEPRECATION")
    private fun sbn(n: Notification) =
        StatusBarNotification("example.app", "example.app", 1, null, 1000, 0, 0, n, Process.myUserHandle(), 1000)

    private fun map(sbn: StatusBarNotification, importance: Int): RankingMap {
        val ranking = Ranking()
        ReflectionHelpers.setField(ranking, "mKey", sbn.key)
        ReflectionHelpers.setField(ranking, "mImportance", importance)
        return ReflectionHelpers.callConstructor(RankingMap::class.java,
            ReflectionHelpers.ClassParameter.from(Array<Ranking>::class.java, arrayOf(ranking)))
    }

    private fun post(n: Notification, importance: Int = NotificationManager.IMPORTANCE_HIGH) =
        sbn(n).also { listener.onNotificationPosted(it, map(it, importance)) }

    private fun remove(sbn: StatusBarNotification, reason: Int) =
        listener.onNotificationRemoved(sbn, map(sbn, NotificationManager.IMPORTANCE_HIGH), reason)

    @Test fun `a tapped banner that opens an app closes it`() {
        openPanel()
        val posted = post(message(toActivity))
        assertOpen(true)
        remove(posted, NotificationListenerService.REASON_CLICK)
        assertOpen(false)
        assertEquals(null, NotifStore.get(posted.key))
    }

    @Test fun `a tapped banner that opens nothing leaves it open`() {
        openPanel()
        remove(post(message(toBackground)), NotificationListenerService.REASON_CLICK)
        remove(post(message(null)), NotificationListenerService.REASON_CLICK)
        assertOpen(true)
    }

    @Test fun `a notification taken away any other way leaves it open`() {
        openPanel()
        for (reason in listOf(
            NotificationListenerService.REASON_CANCEL,
            NotificationListenerService.REASON_APP_CANCEL,
            NotificationListenerService.REASON_LISTENER_CANCEL,
            NotificationListenerService.REASON_TIMEOUT,
        )) remove(post(message(toActivity)), reason)
        assertOpen(true)
    }

    @Test fun `a ringing call moved to a channel that doesn't pop up closes it`() {
        openPanel()
        post(call())
        post(call())
        assertOpen(true)
        post(call(), NotificationManager.IMPORTANCE_DEFAULT)
        assertOpen(false)
    }

    @Test fun `an answered call closes it`() {
        openPanel()
        post(call())
        post(call(ongoing = true))
        assertOpen(false)
    }

    @Test fun `a call that goes on, or stops ringing, leaves it open`() {
        post(call(ongoing = true), NotificationManager.IMPORTANCE_DEFAULT)
        openPanel()
        val ongoing = post(call(ongoing = true), NotificationManager.IMPORTANCE_DEFAULT)
        remove(ongoing, NotificationListenerService.REASON_APP_CANCEL)
        remove(post(call()), NotificationListenerService.REASON_APP_CANCEL)
        assertOpen(true)
    }

    @Test fun `a message that stops alerting leaves it open`() {
        openPanel()
        post(message(toActivity))
        post(message(toActivity), NotificationManager.IMPORTANCE_LOW)
        assertOpen(true)
    }
}
