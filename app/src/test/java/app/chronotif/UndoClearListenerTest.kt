// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.content.Context
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import app.chronotif.ui.LockActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** What a clear that can be undone (ADR 0099) makes Android cancel, through the real listener. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [AndroidCancels::class])
class UndoClearListenerTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var listener: ListenerService
    private val phone get() = Shadow.extract<AndroidCancels>(listener)

    @Before fun setUp() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        SeenChannels.init(context)
        start()
        listener.onListenerConnected()
    }

    @After fun tearDown() {
        Prefs.enabled = false
        listener.onListenerDisconnected()
        NotifStore.disconnect()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun start() {
        listener = Robolectric.buildService(ListenerService::class.java).create().get()
    }

    /** Chronotif's process ended and Android started it again, still holding [held]. */
    private fun restart(vararg held: StatusBarNotification) {
        listener.onListenerDisconnected()
        pass(20_000)
        start()
        held.forEach { phone.addActiveNotification(it) }
        listener.onListenerConnected()
    }

    /** Starts over with nothing posted. */
    private fun forget() = NotifStore.connect(emptyArray(), map(sbn(1, plain(""), 0)))

    private fun map(sbn: StatusBarNotification, group: String? = null): RankingMap = ReflectionHelpers.callConstructor(RankingMap::class.java,
        ReflectionHelpers.ClassParameter.from(Array<Ranking>::class.java, arrayOf(Ranking().also {
            ReflectionHelpers.setField(it, "mKey", sbn.key)
            ReflectionHelpers.setField(it, "mImportance", NotificationManager.IMPORTANCE_DEFAULT)
            ReflectionHelpers.setField(it, "mOverrideGroupKey", group)
        })))

    @Suppress("DEPRECATION")
    private fun sbn(id: Int, n: Notification, time: Long) =
        StatusBarNotification("example.chat", "example.chat", id, null, 1000, 0, 0, n, Process.myUserHandle(), time)

    /** Posts [n], in place of what [id] had. */
    private fun post(id: Int, n: Notification, time: Long, quiet: Boolean = false): Entry {
        if (quiet) n.flags = n.flags or Notification.FLAG_ONLY_ALERT_ONCE
        val s = sbn(id, n, time)
        phone.post(s)
        listener.onNotificationPosted(s, map(s))
        return NotifStore.get(s.key)!!
    }

    private fun plain(title: String, group: String? = null, summary: Boolean = false, quiet: Boolean = false, category: String? = null) =
        Notification.Builder(context, "x").setSmallIcon(android.R.drawable.ic_dialog_info).setCategory(category)
            .setContentTitle(title).setGroup(group).setGroupSummary(summary).setOnlyAlertOnce(quiet).build()

    private fun chat(vararg messages: Pair<String, Long>, own: String? = null, photo: String? = null,
        category: String? = Notification.CATEGORY_MESSAGE) =
        Notification.Builder(context, "x").setSmallIcon(android.R.drawable.ic_dialog_info).setCategory(category)
            .setStyle(Notification.MessagingStyle(Person.Builder().setName("Me").build()).also { style ->
                messages.forEach { (t, at) ->
                    val m = Notification.MessagingStyle.Message(t, at, Person.Builder().setName("Maya Chen").build())
                    // The app loaded the picture since.
                    if (t == photo) m.setData("image/png", android.net.Uri.parse("content://example.chat/photo.png"))
                    style.addMessage(m)
                }
                own?.let { style.addMessage(it, 9000, null as Person?) }
            }).build()

    private fun clear(vararg entries: Entry) =
        UndoClear.start(entries.toList(), emptyMap(), entries.size, 5000, cancel = CardSource.Real::dismissAll)

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun held() = listener.activeNotifications.map { it.id }.toSet()
    private fun shown() = NotifStore.visible().map { it.sbn.id }.toSet()

    @GoodTest("a reminder that rang again during the wait being cancelled before it was ever seen")
    @Test fun `the same words alerting again are news, and stay`() {
        clear(post(1, plain("Take your pills"), 1000))
        assertTrue(shown().isEmpty())
        post(1, plain("Take your pills"), 2000)
        assertEquals(setOf(1), shown())
        assertNull("Nothing left to undo", UndoClear.offer)
        pass(20_000)
        assertEquals(setOf(1), held())
        assertEquals(setOf(1), shown())
    }

    @Test fun `the same words posted again quietly stay cleared`() {
        clear(post(1, plain("Take your pills"), 1000))
        post(1, plain("Take your pills", quiet = true), 2000)
        assertTrue(shown().isEmpty())
        pass(5100)
        assertTrue(held().isEmpty())
    }

    @GoodTest("a missed call cancelled unseen because it took the place of the chat just cleared")
    @Test fun `a missed call in a cleared chat's place is news`() {
        for (quiet in listOf(false, true)) {
            clear(post(1, chat("Lunch at 1?" to 1000L), 1000))
            post(1, plain("Missed call", category = Notification.CATEGORY_MISSED_CALL, quiet = quiet), 2000)
            assertEquals(setOf(1), shown())
            pass(20_000)
            assertEquals(setOf(1), held())
        }
    }

    @Test fun `a cleared chat posted again without its read messages stays cleared`() {
        for (left in listOf(chat(), chat(own = "On my way"), chat(category = null), plain("", category = Notification.CATEGORY_MESSAGE))) {
            clear(post(1, chat("Lunch at 1?" to 1000L), 1000))
            post(1, left, 2000)
            assertTrue(shown().isEmpty())
            pass(5100)
            assertTrue(held().isEmpty())
            pass(1000)
            forget()
        }
    }

    @GoodTest("a message that reached the phone late being cancelled unseen with the chat, because a newer one was cleared")
    @Test fun `a late message, or a second photo of the same moment, is news`() {
        val had = arrayOf("Lunch at 1?" to 1000L, "Photo" to 1200L)
        for (more in listOf("Bring Leo" to 1100L, "Photo" to 1200L)) {
            clear(post(1, chat(*had), 1200))
            post(1, chat(*had, more), 2000)
            assertEquals("$more", setOf(1), shown())
            pass(20_000)
            assertEquals("$more", setOf(1), held())
            assertEquals("Only it shows", 1, Content.incomingIds(NotifStore.get(sbn(1, plain(""), 0).key)!!.n).count {
                it !in NotifStore.hiddenMessages(sbn(1, plain(""), 0).key) })
            forget()
        }
    }

    @Test fun `messages the chat showed before aren't news when it's posted again with them`() {
        val a = "Lunch at 1?" to 1000L
        val b = "Or 2?" to 1100L
        val c = "Bring Leo" to 1100L
        post(1, chat(a, b, c), 1100)
        clear(post(1, chat(b, c), 1200, quiet = true))
        for (again in listOf(chat(c), chat(b), chat(a, b, c), chat(), chat(b, c, photo = b.first))) post(1, again, 2000, quiet = true)
        assertTrue(shown().isEmpty())
        pass(5100)
        assertTrue(held().isEmpty())
    }

    @GoodTest("the same words sent again by a chat app without message times, cancelled before they were seen")
    @Test fun `the same words alerting again in a plain chat are news, and quietly not`() {
        fun ok(quiet: Boolean = false) = Notification.Builder.recoverBuilder(context, plain("Maya Chen", quiet = quiet, category = Notification.CATEGORY_MESSAGE))
            .setContentText("ok").build()
        clear(post(1, ok(), 1000))
        post(1, ok(quiet = true), 1500)
        assertTrue(shown().isEmpty())
        post(1, ok(), 2000)
        assertEquals(setOf(1), shown())
        pass(20_000)
        assertEquals(setOf(1), held())
    }

    @GoodTest("Undo tapped and the card staying away, because Mark as read had been pressed on it just before")
    @Test fun `Undo brings back a card whose button was pressed before the clear`() {
        val e = post(1, plain("Parcel"), 1000)
        NotifStore.pressed(e.key)
        clear(e)
        post(1, plain("Parcel", quiet = true), 2000)
        assertTrue(shown().isEmpty())
        UndoClear.undo()
        assertEquals(setOf(1), shown())
        post(1, plain("Parcel", quiet = true), 3000)
        assertEquals("Its next refresh doesn't hide it either", setOf(1), shown())
        pass(20_000)
        assertEquals(setOf(1), held())
        assertEquals(setOf(1), shown())
    }

    @Test fun `a summary Android made for cards it grouped later stays too`() {
        val summary = post(9, plain("2 chats", group = "Aggregate", summary = true), 1000)
        clear(summary)
        val card = post(1, plain("Leo Martin"), 2000)
        // Only the ranking says the card is in the summary's group.
        listener.onNotificationRankingUpdate(map(card.sbn, group = summary.sbn.groupKey))
        pass(20_000)
        assertTrue(phone.asked.isEmpty())
        assertEquals(setOf(1, 9), held())
    }

    @GoodTest("a new message cancelled unseen, because clearing its group's leftover summary takes the whole group")
    @Test fun `a cleared summary stays when a message arrives in its group`() {
        clear(post(9, plain("1 chat", group = "chats", summary = true), 1000))
        post(1, plain("Leo Martin", group = "chats"), 2000)
        assertEquals(setOf(1), shown())
        assertNull("Undo would bring nothing back", UndoClear.offer)
        pass(20_000)
        assertEquals(setOf(1, 9), held())
        assertEquals(setOf(1), shown())
        assertTrue(phone.asked.isEmpty())
    }

    @Test fun `so does one whose clear was cut short`() {
        val summary = post(9, plain("1 chat", group = "chats", summary = true), 1000)
        clear(summary)
        restart(summary.sbn, sbn(1, plain("Leo Martin", group = "chats"), 2000))
        assertEquals(setOf(1, 9), held())
        assertEquals(setOf(1), shown())
    }

    @Test fun `a summary on its own, and a card of a group, are cancelled`() {
        clear(post(9, plain("1 chat", group = "chats", summary = true), 1000))
        pass(5100)
        assertEquals(listOf(9), phone.asked)
        val card = post(1, plain("Maya Chen", group = "design"), 2000)
        post(2, plain("Leo Martin", group = "design"), 2000)
        post(3, plain("2 chats", group = "design", summary = true), 2000)
        clear(card)
        pass(5100)
        assertEquals(setOf(2, 3), held())
    }

    @GoodTest("an old clear cancelling, or its Undo bringing back, a chat the user marked as read since")
    @Test fun `a chat that got news is no longer the clear's, whatever is done with it next`() {
        clear(post(1, chat("Lunch at 1?" to 1000L), 1000))
        val again = post(1, chat("Lunch at 1?" to 1000L, "I'm here" to 3000L), 3000)
        assertEquals(setOf(1), shown())
        // Swiped to Mark as read: hidden while its app takes it away.
        NotifStore.hideUntilGone(again, NotifStore.CONFIRMATION_MS)
        assertNull(UndoClear.offer)
        UndoClear.undo()
        assertTrue("Undo leaves it alone", shown().isEmpty())
        pass(5100)
        assertEquals(setOf(1), held())
    }

    @Test fun `nor does its timer cancel it`() {
        clear(post(1, chat("Lunch at 1?" to 1000L), 1000), post(2, plain("Parcel"), 1000))
        NotifStore.hideUntilGone(post(1, chat("Lunch at 1?" to 1000L, "I'm here" to 3000L), 3000), NotifStore.CONFIRMATION_MS)
        pass(5100)
        assertEquals(listOf(2), phone.asked)
        assertTrue("Still hidden for Mark as read", shown().isEmpty())
    }

    @GoodTest("a clear dropped, its card coming back, because the main thread was busy when its time came")
    @Test fun `a clear isn't lost when the main thread stalls`() {
        clear(post(1, plain("Parcel"), 1000))
        // Time passes without the timers running, as while the main thread is stuck.
        android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 8000)
        assertTrue("Still hidden", shown().isEmpty())
        UndoClear.finish()
        assertTrue(held().isEmpty())
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Hidden until Android takes it away", shown().isEmpty())
    }

    @GoodTest("a cleared card back after a restart, because its app had refreshed it during the wait")
    @Test fun `a clear cut short is finished when the app had posted it again silently`() {
        clear(post(1, plain("Parcel"), 1000))
        val again = post(1, plain("Parcel", quiet = true), 2000)
        restart(again.sbn)
        assertTrue(held().isEmpty())
        assertTrue(shown().isEmpty())
        assertTrue(Prefs.clearing.isEmpty())
    }

    @Test fun `one that got news before Chronotif stopped stays`() {
        clear(post(1, plain("Parcel arrives today"), 1000))
        val news = post(1, plain("Parcel delivered"), 2000)
        assertTrue(Prefs.clearing.isEmpty())
        restart(news.sbn)
        assertEquals(setOf(1), held())
        assertEquals(setOf(1), shown())
    }

    @GoodTest("a clear lost with the listener, with its card back once it reconnects")
    @Test fun `a listener that goes keeps the clear for when it's back`() {
        val e = post(1, plain("Parcel"), 1000)
        clear(e)
        val before = phone
        restart(e.sbn, sbn(2, plain("Meeting"), 1000))
        assertTrue("Nothing is cancelled while it's gone", before.asked.isEmpty())
        assertEquals(setOf(2), held())
        assertEquals(setOf(2), shown())
        assertNull(UndoClear.offer)
    }

    @Test fun `turning Chronotif off finishes the clear while Android still listens`() {
        clear(post(1, plain("Parcel"), 1000))
        OnSwitch.set(context, false)
        assertEquals(listOf(1), phone.asked)
        assertTrue(Prefs.clearing.isEmpty())
    }

    @Test fun `the lock-screen view closing finishes the clear`() {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        val e = post(1, plain("Parcel"), 1000)
        val view = Robolectric.buildActivity(LockActivity::class.java).setup()
        clear(e)
        assertTrue(phone.asked.isEmpty())
        view.pause()
        assertEquals(listOf(1), phone.asked)
        view.stop().destroy()
    }
}
