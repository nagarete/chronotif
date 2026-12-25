// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import app.chronotif.core.Level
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
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** Clearing the last card of an app's group takes its group summary along, as the system shade does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class EmptiedGroupTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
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

    private fun map(vararg sbns: StatusBarNotification, group: String? = null): RankingMap =
        ReflectionHelpers.callConstructor(RankingMap::class.java,
            ReflectionHelpers.ClassParameter.from(Array<Ranking>::class.java, sbns.map { sbn ->
                Ranking().also {
                    ReflectionHelpers.setField(it, "mKey", sbn.key)
                    ReflectionHelpers.setField(it, "mImportance", NotificationManager.IMPORTANCE_HIGH)
                    ReflectionHelpers.setField(it, "mOverrideGroupKey", group)
                }
            }.toTypedArray()))

    @Suppress("DEPRECATION")
    private fun post(id: Int, group: String? = "town-square", summary: Boolean = false, ongoing: Boolean = false,
        channel: String = "messages"): StatusBarNotification {
        val n = Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Maya Chen").setContentText("Lunch at 1?")
            .setGroup(group).setGroupSummary(summary).setOngoing(ongoing)
            .build()
        val sbn = StatusBarNotification("example.chat", "example.chat", id, null, 1000, 0, 0, n, Process.myUserHandle(), 1000)
        shadowOf(listener).addActiveNotification(sbn)
        listener.onNotificationPosted(sbn, map(sbn))
        return sbn
    }

    /** What Android still holds. */
    private fun active() = listener.activeNotifications.map { it.id }.toSet()
    private fun shown() = NotifStore.visible().map { it.sbn.id }.toSet()

    private fun gone(sbn: StatusBarNotification, reason: Int = NotificationListenerService.REASON_LISTENER_CANCEL) =
        listener.onNotificationRemoved(sbn, map(sbn), reason)

    /** Clears as a swipe does; Android then reports each removal. Robolectric ignores a clear of several at once. */
    private fun clear(vararg sbns: StatusBarNotification) {
        CardSource.Real.dismissAll(sbns.map { NotifStore.get(it.key)!! })
        sbns.forEach { listener.cancelNotification(it.key) }
        sbns.forEach { gone(it) }
    }

    @GoodTest("a card with the same words coming back after a clear, to be cleared twice")
    @Test fun `clearing a group's only card clears its summary, which never shows meanwhile`() {
        val card = post(1)
        post(2, summary = true)
        clear(card)
        assertEquals(emptySet<Int>(), shown())
        assertEquals(emptySet<Int>(), active())
    }

    @Test fun `the summary stays until the last card goes, however fast they're cleared`() {
        val first = post(1)
        val second = post(2)
        post(3, summary = true)
        clear(first)
        assertEquals(setOf(2, 3), active())
        clear(second)
        assertEquals(emptySet<Int>(), active())

        val both = arrayOf(post(1), post(2)).also { post(3, summary = true) }
        clear(*both)
        assertEquals(emptySet<Int>(), active())
    }

    @Test fun `a card that can't be cleared, or another group's, keeps its summary`() {
        val card = post(1)
        post(2, ongoing = true)
        post(3, summary = true)
        post(4, group = "design")
        post(5, group = "design", summary = true)
        clear(card)
        assertEquals(setOf(2, 3, 4, 5), active())
    }

    @GoodTest("clearing one chat cancelling every other chat of its app, which Android had grouped itself")
    @Test fun `cards Android grouped after they were posted keep their summary`() {
        val maya = post(1, group = null)
        val leo = post(2, group = null)
        val summary = post(3, group = "Aggregate", summary = true)
        // Only the ranking says that the two cards now belong to the summary's group.
        listener.onNotificationRankingUpdate(map(maya, leo, summary, group = summary.groupKey))
        assertEquals(setOf(1, 2), shown())
        listener.cancelNotification(maya.key)
        listener.onNotificationRemoved(maya, map(leo, summary, group = summary.groupKey), NotificationListenerService.REASON_LISTENER_CANCEL)
        assertEquals(setOf(2, 3), active())
        listener.cancelNotification(leo.key)
        listener.onNotificationRemoved(leo, map(summary, group = summary.groupKey), NotificationListenerService.REASON_LISTENER_CANCEL)
        assertEquals("With both gone the summary goes too", emptySet<Int>(), active())
    }

    @Test fun `a card the app takes away itself leaves the summary to the app`() {
        val card = post(1)
        post(2, summary = true)
        listener.cancelNotification(card.key)
        gone(card, NotificationListenerService.REASON_APP_CANCEL)
        assertEquals(setOf(2), active())
        assertEquals(setOf(2), shown())
    }

    @Test fun `a summary Android wouldn't take away shows again`() {
        val card = post(1)
        post(2, summary = true)
        clear(card)
        assertEquals(emptySet<Int>(), shown())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(setOf(2), shown())
    }

    @GoodTest("clearing a card cancelling a notification of an app or channel the user excluded")
    @Test fun `an Excluded summary stays, whoever cleared the card`() {
        val card = post(1)
        post(2, summary = true, channel = "digest")
        Prefs.setChannelLevel(NotifStore.get(card.key)!!.appId, "digest", Level.EXCLUDED)
        clear(card)
        assertEquals(setOf(2), active())

        Prefs.setAppLevel(NotifStore.visible(includeExcluded = true).single().appId, Level.EXCLUDED)
        val other = post(3)
        // A watch's listener cleared it: Android gives the same reason.
        listener.cancelNotification(other.key)
        gone(other)
        assertEquals(setOf(2), active())
    }

    @Test fun `an Excluded card left in the group keeps its summary`() {
        val card = post(1)
        post(2, channel = "digest")
        post(3, summary = true)
        Prefs.setChannelLevel(NotifStore.get(card.key)!!.appId, "digest", Level.EXCLUDED)
        clear(card)
        assertEquals(setOf(2, 3), active())
    }

    @Test fun `a summary that can't be cleared stays`() {
        val card = post(1)
        post(2, summary = true, ongoing = true)
        clear(card)
        assertEquals(setOf(2), active())
    }
}
