// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import app.chronotif.GoodTest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.accessibility.AccessibilityEvent
import app.chronotif.ListenerService
import app.chronotif.NotifStore
import app.chronotif.Prefs
import app.chronotif.StatusBarSwipe
import app.chronotif.panelRoot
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
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** An app opened from outside the Panel, as from a heads-up banner, closes it (ADR 0092, ADR 0110). */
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
        audio(AudioManager.MODE_NORMAL)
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

    private fun root() = panelRoot(context)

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
    private fun sbn(n: Notification, id: Int = 1, pkg: String = "example.app") =
        StatusBarNotification(pkg, pkg, id, null, 1000, 0, 0, n, Process.myUserHandle(), 1000)

    private fun map(sbn: StatusBarNotification, importance: Int): RankingMap {
        val ranking = Ranking()
        ReflectionHelpers.setField(ranking, "mKey", sbn.key)
        ReflectionHelpers.setField(ranking, "mImportance", importance)
        return ReflectionHelpers.callConstructor(RankingMap::class.java,
            ReflectionHelpers.ClassParameter.from(Array<Ranking>::class.java, arrayOf(ranking)))
    }

    private fun post(
        n: Notification, importance: Int = NotificationManager.IMPORTANCE_HIGH, id: Int = 1, pkg: String = "example.app",
    ) = sbn(n, id, pkg).also { listener.onNotificationPosted(it, map(it, importance)) }

    /** A foreground service's ongoing notification, not marked as a call: what Telegram shows for an answered one. */
    private fun service() = Notification.Builder(context, "other")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentText("Leo Martin")
        .setOngoing(true)
        .setContentIntent(toActivity)
        .build().apply { flags = flags or Notification.FLAG_FOREGROUND_SERVICE }

    private fun audio(mode: Int) {
        context.getSystemService(AudioManager::class.java).mode = mode
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun ringingEnds(ring: StatusBarNotification) = remove(ring, NotificationListenerService.REASON_APP_CANCEL)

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

    @GoodTest("the Panel closing on a call that had only stopped ringing")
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

    @Test fun `an answered call under a second key closes it, in either order`() {
        openPanel()
        ringingEnds(post(call(), id = 202))
        assertOpen(true)
        val answered = post(call(ongoing = true), id = 201)
        assertOpen(false)
        remove(answered, NotificationListenerService.REASON_APP_CANCEL)

        openPanel()
        val ring = post(call(), id = 202)
        post(call(ongoing = true), id = 201)
        assertOpen(true)
        ringingEnds(ring)
        assertOpen(false)
    }

    @Test fun `an answered call shown only as a service's closes it once the phone is in a call`() {
        openPanel()
        ringingEnds(post(call(), id = 202))
        post(service(), NotificationManager.IMPORTANCE_DEFAULT, id = 201)
        assertOpen(true)
        audio(AudioManager.MODE_IN_COMMUNICATION)
        pass(300)
        assertOpen(false)
    }

    @Test fun `a declined or missed call leaves it open`() {
        openPanel()
        ringingEnds(post(call(), id = 202))
        post(message(toActivity), id = 203)
        pass(2000)
        assertOpen(true)
        // An app that declines in a foreground service of its own.
        ringingEnds(post(call(), id = 202))
        post(service(), NotificationManager.IMPORTANCE_DEFAULT, id = 201)
        pass(2000)
        assertOpen(true)
    }

    @Test fun `declining a second call leaves it open while the first goes on`() {
        audio(AudioManager.MODE_IN_COMMUNICATION)
        post(call(ongoing = true), id = 201)
        pass(5000)
        openPanel()
        ringingEnds(post(call(), id = 202))
        post(service(), NotificationManager.IMPORTANCE_DEFAULT, id = 204)
        pass(2000)
        assertOpen(true)
        // Marked as an ongoing call, it is the second one answered.
        ringingEnds(post(call(), id = 202))
        post(call(ongoing = true), id = 205)
        assertOpen(false)
    }

    /** Opens the Panel and answers a call as Telegram does, before the phone's audio has followed. */
    private fun answerBeforeAudio(): StatusBarNotification {
        openPanel()
        ringingEnds(post(call(), id = 202))
        return post(service(), NotificationManager.IMPORTANCE_DEFAULT, id = 201)
    }

    @Test fun `audio that follows within the second closes it`() {
        answerBeforeAudio()
        pass(600)
        audio(AudioManager.MODE_IN_COMMUNICATION)
        assertOpen(true)
        pass(500)
        assertOpen(false)
    }

    @Test fun `audio that follows later leaves it open`() {
        answerBeforeAudio()
        pass(1100)
        audio(AudioManager.MODE_IN_COMMUNICATION)
        pass(10_000)
        assertOpen(true)
    }

    @Test fun `a service's notification that goes again leaves it open`() {
        remove(answerBeforeAudio(), NotificationListenerService.REASON_APP_CANCEL)
        audio(AudioManager.MODE_IN_COMMUNICATION)
        pass(2000)
        assertOpen(true)
    }

    @Test fun `a service's notification put up again still closes it`() {
        remove(answerBeforeAudio(), NotificationListenerService.REASON_APP_CANCEL)
        post(service(), NotificationManager.IMPORTANCE_DEFAULT, id = 201)
        audio(AudioManager.MODE_IN_COMMUNICATION)
        pass(300)
        assertOpen(false)
    }

    @Test fun `a call that rings again before the audio follows leaves it open`() {
        answerBeforeAudio()
        post(call(), id = 202)
        audio(AudioManager.MODE_IN_COMMUNICATION)
        pass(2000)
        assertOpen(true)
    }

    @Test fun `a listener that disconnects before the audio follows leaves it open`() {
        answerBeforeAudio()
        listener.onListenerDisconnected()
        audio(AudioManager.MODE_IN_COMMUNICATION)
        pass(2000)
        assertOpen(true)
    }

    @Test fun `a service's notification that comes before the ringing one goes closes it`() {
        openPanel()
        val ring = post(call(), id = 202)
        post(service(), NotificationManager.IMPORTANCE_DEFAULT, id = 201)
        audio(AudioManager.MODE_IN_COMMUNICATION)
        pass(500)
        assertOpen(true)
        ringingEnds(ring)
        assertOpen(false)
    }

    @Test fun `another app's call, or one that comes later, leaves it open`() {
        openPanel()
        ringingEnds(post(call(), id = 202))
        post(call(ongoing = true), id = 201, pkg = "example.other")
        assertOpen(true)
        pass(1500)
        post(call(ongoing = true), id = 201)
        assertOpen(true)
    }

    @Test fun `a ringing call taken down and put up again leaves it open`() {
        openPanel()
        ringingEnds(post(call(), id = 202))
        post(call(), id = 202)
        post(service(), NotificationManager.IMPORTANCE_DEFAULT, id = 201)
        audio(AudioManager.MODE_IN_COMMUNICATION)
        pass(2000)
        assertOpen(true)
    }

    private fun windowOpens(app: String, name: String) {
        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        event.packageName = app
        event.className = name
        Robolectric.buildService(StatusBarSwipe::class.java).get().onAccessibilityEvent(event)
    }

    @Test fun `with Superpowers on any app's screen that opens closes it`() {
        shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName("example.app", "example.app.Chat"))
        openPanel()
        windowOpens("example.app", "example.app.Chat")
        assertOpen(false)
    }

    @GoodTest("the Panel closing when the keyboard shows for a reply")
    @Test fun `with Superpowers on the keyboard, a dialog and Chronotif's own screens leave it open`() {
        openPanel()
        windowOpens("example.keyboard", "android.inputmethodservice.SoftInputWindow")
        windowOpens("example.app", "android.app.AlertDialog")
        windowOpens(context.packageName, SetupActivity::class.java.name)
        assertOpen(true)
    }

    /** Android 11 can't say whether a tap opens an activity, nor whether a call rings. */
    @Test @Config(sdk = [30]) fun `on Android 11 any tapped banner closes it, and so does an answered call`() {
        openPanel()
        remove(post(message(toBackground)), NotificationListenerService.REASON_CLICK)
        assertOpen(false)

        openPanel()
        remove(post(message(null)), NotificationListenerService.REASON_CLICK)
        assertOpen(true)
        val ring = Notification.Builder(context, "calls")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setFullScreenIntent(toActivity, true)
            .build()
        ringingEnds(post(ring, id = 202))
        audio(AudioManager.MODE_IN_COMMUNICATION)
        post(service(), NotificationManager.IMPORTANCE_DEFAULT, id = 201)
        assertOpen(false)
    }
}
