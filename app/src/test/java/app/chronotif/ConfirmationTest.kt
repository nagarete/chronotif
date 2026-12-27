// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.Notification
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** Gmail's "Marked as read" left up after Chronotif pressed the button goes, and a real mail never does (ADR 0100). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [AndroidCancels::class])
class ConfirmationTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val ranking = ReflectionHelpers.callConstructor(RankingMap::class.java,
        ReflectionHelpers.ClassParameter.from(Array<Ranking>::class.java, emptyArray<Ranking>()))
    private lateinit var listener: ListenerService

    @Before fun setUp() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        listener = Robolectric.buildService(ListenerService::class.java).create().get()
        listener.onListenerConnected()
    }

    @After fun tearDown() {
        Prefs.enabled = false
        listener.onListenerDisconnected()
        NotifStore.disconnect()
    }

    private fun notification(title: String, vararg buttons: String, ongoing: Boolean = false, group: String? = null, summary: Boolean = false) = Notification.Builder(context, "mail")
        .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setOngoing(ongoing)
        .setGroup(group).setGroupSummary(summary)
        .apply {
            buttons.forEach {
                addAction(Notification.Action.Builder(null, it, PendingIntent.getBroadcast(
                    context, it.hashCode(), Intent("example.$it"), PendingIntent.FLAG_IMMUTABLE)).build())
            }
        }.build()

    private fun mail(subject: String) = notification(subject, "Archive", "Mark as read", "Reply")

    @Suppress("DEPRECATION")
    private fun post(n: Notification, time: Long, id: Int = 1): StatusBarNotification {
        val sbn = StatusBarNotification("com.google.android.gm", "com.google.android.gm", id, null, 1000, 0, 0, n, Process.myUserHandle(), time)
        Shadow.extract<AndroidCancels>(listener).post(sbn)
        listener.onNotificationPosted(sbn, ranking)
        return sbn
    }

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
    private fun active() = listener.activeNotifications.map { it.key }
    private fun shown() = NotifStore.visible().map { it.n.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }

    @GoodTest("Gmail's \"Marked as read\" card staying in New for minutes when Gmail leaves it up")
    @Test fun `a confirmation left up is cancelled after ten seconds and never shows`() {
        val sbn = post(mail("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        post(notification("Marked as read", "Undo"), 2000)
        pass(9)
        assertEquals("Gmail may still take it away itself", listOf(sbn.key), active())
        pass(1)
        assertTrue(active().isEmpty())
        assertTrue(shown().isEmpty())
        // Android reports it gone.
        listener.onNotificationRemoved(sbn, ranking, NotificationListenerService.REASON_LISTENER_CANCEL)
        pass(5)
        assertTrue(shown().isEmpty())
    }

    @Test fun `one Gmail cancelled first and then posted goes too`() {
        val sbn = post(mail("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        listener.cancelNotification(sbn.key)
        listener.onNotificationRemoved(sbn, ranking, NotificationListenerService.REASON_APP_CANCEL)
        post(notification("Archived", "Undo"), 2000)
        pass(11)
        assertTrue(active().isEmpty())
    }

    @GoodTest("a real mail being cancelled, or hidden, because a button was pressed just before it came")
    @Test fun `another mail in its place shows at once and stays`() {
        val sbn = post(mail("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        post(notification("Marked as read", "Undo"), 2000)
        post(mail("Lunch on Friday"), 3000)
        assertEquals(listOf("Lunch on Friday"), shown())
        pass(20)
        assertEquals(listOf(sbn.key), active())
        assertEquals(listOf("Lunch on Friday"), shown())
    }

    @Test fun `the mail itself left up comes back and stays`() {
        val sbn = post(mail("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        post(mail("Trip photos"), 2000)
        assertTrue(shown().isEmpty())
        pass(20)
        assertEquals(listOf(sbn.key), active())
        assertEquals(listOf("Trip photos"), shown())
    }

    @GoodTest("a new mail cancelled unseen, because clearing the \"Marked as read\" left on its group's summary takes the group")
    @Test fun `a confirmation on a group's summary stays when a mail arrives in the group`() {
        val summary = post(notification("Trip photos", "Archive", "Mark as read", group = "inbox", summary = true), 1000)
        NotifStore.pressed(summary.key)
        post(notification("Marked as read", "Undo", group = "inbox", summary = true), 2000)
        val mail = post(notification("Lunch on Friday", "Archive", "Mark as read", group = "inbox"), 3000, id = 2)
        assertEquals(listOf("Lunch on Friday"), shown())
        pass(20)
        assertEquals(setOf(summary.key, mail.key), active().toSet())
        assertEquals("The confirmation stays behind the mail", listOf("Lunch on Friday"), shown())
    }

    private fun grouped(subject: String) = notification(subject, "Archive", "Mark as read", group = "inbox")
    private fun summary(words: String) = notification(words, group = "inbox", summary = true)

    /** Gmail takes [sbn] away itself, as it does once a mail is read. */
    private fun takenAway(sbn: StatusBarNotification) {
        listener.cancelNotification(sbn.key)
        listener.onNotificationRemoved(sbn, ranking, NotificationListenerService.REASON_APP_CANCEL)
    }

    @GoodTest("a second card popping up after Mark as read on an app's only card, there to be cleared again")
    @Test fun `the summary left after the app takes a read card away never shows, and goes after ten seconds`() {
        val left = post(summary("1 new mail"), 1000, id = 2)
        val sbn = post(grouped("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        pass(2)
        takenAway(sbn)
        assertTrue(shown().isEmpty())
        pass(7)
        assertTrue(shown().isEmpty())
        assertEquals("Gmail may still take it away itself", listOf(left.key), active())
        pass(1)
        assertTrue(active().isEmpty())
        assertTrue(shown().isEmpty())
    }

    @Test fun `a confirmation outside the group doesn't uncover the summary`() {
        post(summary("1 new mail"), 1000, id = 2)
        val sbn = post(grouped("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        post(notification("Marked as read", "Undo"), 2000)
        assertTrue(shown().isEmpty())
        pass(4)
        takenAway(sbn)
        assertTrue(shown().isEmpty())
    }

    @GoodTest("a mail that arrives right after Mark as read being cancelled along with its group")
    @Test fun `a mail that arrives in the group keeps the summary, and shows`() {
        val left = post(summary("1 new mail"), 1000, id = 2)
        val sbn = post(grouped("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        takenAway(sbn)
        val other = post(grouped("Lunch on Friday"), 3000, id = 3)
        pass(15)
        assertEquals(setOf(left.key, other.key), active().toSet())
        assertEquals(listOf("Lunch on Friday"), shown())
    }

    @Test fun `a summary with new words shows and stays`() {
        val left = post(summary("1 new mail"), 1000, id = 2)
        val sbn = post(grouped("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        takenAway(sbn)
        post(summary("Leo Martin: Lunch on Friday"), 3000, id = 2)
        assertEquals(listOf("Leo Martin: Lunch on Friday"), shown())
        pass(15)
        assertEquals(listOf(left.key), active())
    }

    @Test fun `with nothing else in the group it goes, summary or not`() {
        val summary = post(notification("Trip photos", "Archive", "Mark as read", group = "inbox", summary = true), 1000)
        NotifStore.pressed(summary.key)
        post(notification("Marked as read", "Undo", group = "inbox", summary = true), 2000)
        pass(10)
        assertTrue(active().isEmpty())
        listener.onNotificationRemoved(summary, ranking, NotificationListenerService.REASON_LISTENER_CANCEL)

        val mail = post(notification("Lunch on Friday", "Archive", "Mark as read", group = "inbox"), 3000)
        post(notification("1 new mail", group = "inbox", summary = true), 3000, id = 2)
        NotifStore.pressed(mail.key)
        post(notification("Archived", "Undo", group = "inbox"), 4000)
        pass(10)
        listener.onNotificationRemoved(mail, ranking, NotificationListenerService.REASON_LISTENER_CANCEL)
        assertTrue("Its emptied group's summary goes with it", active().isEmpty())
        assertTrue(shown().isEmpty())
    }

    @Test fun `a grouped confirmation leaves the group's other mails`() {
        val mail = post(notification("Trip photos", "Archive", "Mark as read", group = "inbox"), 1000)
        val other = post(notification("Lunch on Friday", "Archive", "Mark as read", group = "inbox"), 1000, id = 2)
        val summary = post(notification("2 new mails", group = "inbox", summary = true), 1000, id = 3)
        NotifStore.pressed(mail.key)
        post(notification("Marked as read", "Undo", group = "inbox"), 2000)
        pass(10)
        listener.onNotificationRemoved(mail, ranking, NotificationListenerService.REASON_LISTENER_CANCEL)
        assertEquals(setOf(other.key, summary.key), active().toSet())
        assertEquals(listOf("Lunch on Friday"), shown())
    }

    @Test fun `nor does one whose group only Android made`() {
        val summary = post(notification("Trip photos", "Archive", "Mark as read", group = "Aggregate", summary = true), 1000)
        NotifStore.pressed(summary.key)
        post(notification("Marked as read", "Undo", group = "Aggregate", summary = true), 2000)
        val mail = post(notification("Lunch on Friday", "Archive", "Mark as read"), 3000, id = 2)
        // Only the ranking says the mail is in the summary's group.
        listener.onNotificationRankingUpdate(ReflectionHelpers.callConstructor(RankingMap::class.java,
            ReflectionHelpers.ClassParameter.from(Array<Ranking>::class.java, arrayOf(Ranking().also {
                ReflectionHelpers.setField(it, "mKey", mail.key)
                ReflectionHelpers.setField(it, "mOverrideGroupKey", summary.groupKey)
            }))))
        pass(20)
        assertEquals(setOf(summary.key, mail.key), active().toSet())
    }

    private fun chat(text: String?) = Notification.Builder(context, "chat").setSmallIcon(android.R.drawable.ic_dialog_info)
        .setStyle(Notification.MessagingStyle(Person.Builder().setName("Me").build()).also { style ->
            text?.let { style.addMessage(it, 1000, Person.Builder().setName("Maya Chen").build()) }
        }).addAction(Notification.Action.Builder(null, "Mark as read", null).build()).build()

    @GoodTest("a missed call hidden and cancelled unseen because its chat had just been marked as read")
    @Test fun `a missed call in a chat's place shows at once and stays`() {
        for (call in listOf(notification("Missed call"), notification("Missed call", "Call back"))) {
            val sbn = post(chat("Lunch at 1?"), 1000)
            NotifStore.pressed(sbn.key)
            post(call, 2000)
            assertEquals(listOf("Missed call"), shown())
            pass(20)
            assertEquals(listOf(sbn.key), active())
            NotifStore.remove(sbn.key, null)
        }
    }

    @Test fun `a chat posted again without its messages after the press stays hidden`() {
        val sbn = post(chat("Lunch at 1?"), 1000)
        NotifStore.pressed(sbn.key)
        post(chat(null), 2000)
        assertTrue(shown().isEmpty())
    }

    @GoodTest("a notification cancelled unseen an hour after a press, because the phone slept in between")
    @Test fun `a repost after the phone slept is no confirmation`() {
        val sbn = post(mail("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        // Asleep, so the ten seconds' own timer hasn't run.
        ShadowSystemClock.simulateDeepSleep(Duration.ofHours(1))
        post(notification("Couldn't sync"), 3_600_000)
        assertEquals(listOf("Couldn't sync"), shown())
        pass(20)
        assertEquals(listOf(sbn.key), active())
        assertEquals(listOf("Couldn't sync"), shown())
    }

    @Test fun `a confirmation that came in time is still cancelled when the phone wakes`() {
        val sbn = post(mail("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        post(notification("Marked as read", "Undo"), 2000)
        ShadowSystemClock.simulateDeepSleep(Duration.ofHours(1))
        assertTrue(shown().isEmpty())
        pass(10)
        assertTrue(active().isEmpty())
        assertTrue(shown().isEmpty())
        listener.onNotificationRemoved(sbn, ranking, NotificationListenerService.REASON_LISTENER_CANCEL)
    }

    private fun clear(sbn: StatusBarNotification) =
        UndoClear.start(listOf(NotifStore.get(sbn.key)!!), emptyMap(), 1, 5000, cancel = CardSource.Real::dismissAll)

    @GoodTest("a card brought back with Undo being cancelled anyway, as the answer to a button pressed before the clear")
    @Test fun `Undo of a clear takes back the press before it`() {
        val sbn = post(mail("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        clear(sbn)
        // The same words, quietly, with its buttons gone: the app's answer, but for the Undo.
        val again = notification("Trip photos").also { it.flags = it.flags or Notification.FLAG_ONLY_ALERT_ONCE }
        post(again, 2000)
        assertTrue(shown().isEmpty())
        UndoClear.undo()
        assertEquals(listOf("Trip photos"), shown())
        pass(20)
        assertEquals(listOf(sbn.key), active())
        assertEquals(listOf("Trip photos"), shown())
    }

    @Test fun `a confirmation left up in a cleared card's place still goes`() {
        val sbn = post(mail("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        clear(sbn)
        post(notification("Marked as read", "Undo"), 2000)
        assertTrue(shown().isEmpty())
        pass(10)
        assertTrue(shown().isEmpty())
        assertTrue(active().isEmpty())
    }

    @Test fun `one Android won't take away shows`() {
        val sbn = post(mail("Trip photos"), 1000)
        NotifStore.pressed(sbn.key)
        post(notification("Marked as read", "Undo", ongoing = true), 2000)
        pass(11)
        assertEquals(listOf(sbn.key), active())
        assertEquals(listOf("Marked as read"), shown())
    }

    @Test fun `the same words without a press are left alone`() {
        post(mail("Trip photos"), 1000)
        val sbn = post(notification("Marked as read", "Undo"), 2000)
        pass(20)
        assertEquals(listOf(sbn.key), active())
        assertEquals(listOf("Marked as read"), shown())
    }
}
