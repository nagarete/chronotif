// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.Person
import android.content.Context
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.chronotif.core.SwipeAction
import app.chronotif.ui.CardView
import app.chronotif.ui.NotifList
import app.chronotif.ui.PanelView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** A clear can be undone for 5 seconds, and is never lost or undone on its own (ADR 0099). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UndoClearTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var ranking: RankingMap
    private lateinit var activity: Activity
    private lateinit var container: LinearLayout
    private lateinit var list: NotifList
    /** What Android was asked to cancel, by notification id. */
    private val cancelled = ArrayList<Int>()
    /** Whose button was pressed, by notification id. */
    private val pressed = ArrayList<Int>()
    /** Until when each was snoozed, by notification id. */
    private val snoozed = HashMap<Int, Long>()

    private val source = object : CardSource by CardSource.Real {
        override fun dismissAll(entries: List<Entry>) {
            cancelled += entries.map { it.sbn.id }
        }
        override fun action(context: Context, e: Entry, a: Notification.Action): Boolean {
            pressed += e.sbn.id
            return false
        }
        override fun snooze(e: Entry, until: Long) {
            snoozed[e.sbn.id] = until
        }
        override fun dismissMedia(context: Context, e: Entry) = true
    }

    private val host = object : NotifList.Host {
        override val context: Context get() = activity
        override fun launched() {}
        override fun guarded(action: () -> Unit) = action()
    }

    @Before fun setUp() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        SeenChannels.init(context)
        ranking = ReflectionHelpers.callConstructor(RankingMap::class.java,
            ReflectionHelpers.ClassParameter.from(Array<Ranking>::class.java, emptyArray<Ranking>()))
        NotifStore.connect(emptyArray(), ranking)
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        open(onLock = false)
    }

    @After fun tearDown() {
        UndoClear.disconnected()
        NotifStore.disconnect()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun open(onLock: Boolean) {
        container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        list = NotifList(host, container, onLock, source)
    }

    @Suppress("DEPRECATION")
    private fun sbn(id: Int, n: Notification, time: Long, pkg: String = "example.app$id") =
        StatusBarNotification(pkg, pkg, id, null, 1000, 0, 0, n, Process.myUserHandle(), time)

    private fun post(id: Int, n: Notification, time: Long, pkg: String = "example.app$id"): Entry {
        val s = sbn(id, n, time, pkg)
        NotifStore.post(s, ranking)
        return NotifStore.get(s.key)!!
    }

    private fun plain(title: String, group: String? = null, summary: Boolean = false, ongoing: Boolean = false) =
        Notification.Builder(context, "x").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setGroup(group).setGroupSummary(summary).setOngoing(ongoing).build()

    private fun chat(vararg messages: Pair<String, Long>) = Notification.Builder(context, "x")
        .setSmallIcon(android.R.drawable.ic_dialog_info).setCategory(Notification.CATEGORY_MESSAGE)
        .setStyle(Notification.MessagingStyle(Person.Builder().setName("Me").build()).also { style ->
            messages.forEach { (t, at) -> style.addMessage(t, at, Person.Builder().setName("Maya Chen").build()) }
        }).build()

    private fun views(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()

    /** The texts shown, row by row, narrowed to [of]. */
    private fun shown(vararg of: String): List<String> {
        list.render()
        return (0 until container.childCount).flatMap { views(container.getChildAt(it)) }.filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE }.map { it.text.toString() }.filter { it in of }
    }

    private fun card(text: String): CardView {
        list.render()
        return views(container).filterIsInstance<CardView>().first { c -> views(c).any { (it as? TextView)?.text?.toString() == text } }
    }

    private fun swipe(text: String) = card(text).onSwiped!!.invoke()
    private fun undo() = list.undoRow!!.performClick()
    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun abc() {
        post(1, plain("A"), 3000)
        post(2, plain("B"), 2000)
        post(3, plain("C"), 1000)
    }

    @GoodTest("a clear reaching Android before the time to undo it is up, or never")
    @Test fun `a clear reaches Android after 5 seconds, and its counts go at once`() {
        abc()
        swipe("B")
        assertEquals(listOf("A", "Cleared", "Undo", "C"), shown("A", "B", "C", "Cleared", "Undo"))
        assertEquals(2, NotifStore.newCount())
        assertEquals(2, NotifStore.handleCounts(withPending = true).pending)
        pass(4900)
        assertTrue(cancelled.isEmpty())
        pass(200)
        assertEquals(listOf(2), cancelled)
        assertEquals("Hidden while Android takes it away", listOf("A", "C"), shown("A", "B", "C", "Cleared"))
        assertTrue(Prefs.clearing.isEmpty())
    }

    @Test fun `undo puts the card back in its place, and nothing is cancelled`() {
        abc()
        for (text in listOf("A", "B", "C")) {
            swipe(text)
            undo()
            assertEquals(listOf("A", "B", "C"), shown("A", "B", "C", "Cleared"))
        }
        assertEquals(3, NotifStore.newCount())
        pass(20_000)
        assertTrue(cancelled.isEmpty())
        assertTrue(Prefs.clearing.isEmpty())
    }

    @Test fun `the Undo row keeps its place as cards arrive`() {
        abc()
        swipe("A")
        post(4, plain("D"), 4000)
        assertEquals(listOf("D", "Cleared", "B", "C"), shown("A", "B", "C", "D", "Cleared"))
        swipe("C")
        assertEquals("Only the last clear", listOf("D", "B", "Cleared"), shown("A", "B", "C", "D", "Cleared"))
        swipe("B")
        swipe("D")
        assertEquals("With nothing left, no empty message beside it",
            listOf("Cleared"), shown("Cleared", context.getString(R.string.empty_title)))
    }

    @Test fun `the next clear finishes the one before it`() {
        abc()
        swipe("A")
        swipe("B")
        assertEquals(listOf(1), cancelled)
        undo()
        assertEquals(listOf("B", "C"), shown("A", "B", "C"))
        pass(20_000)
        assertEquals(listOf(1), cancelled)
    }

    @GoodTest("a cleared card coming back because the Panel closed before its time was up")
    @Test fun `closing the Panel finishes the clear`() {
        abc()
        val panel = PanelView(activity, host, blur = false, source = source) {}
        panel.shown()
        pass(100)
        views(panel).filterIsInstance<CardView>().first { c -> views(c).any { (it as? TextView)?.text?.toString() == "B" } }.onSwiped!!.invoke()
        assertTrue(cancelled.isEmpty())
        panel.dismissed()
        assertEquals(listOf(2), cancelled)
    }

    @GoodTest("a cleared card coming back after Chronotif's process ended during the wait")
    @Test fun `a clear cut short by the listener going is finished when it's back`() {
        abc()
        val b = sbn(2, plain("B"), 2000)
        list.render()
        swipe("B")
        // The process ends, or the listener is dropped: nothing can be cancelled now.
        UndoClear.disconnected()
        NotifStore.disconnect()
        pass(20_000)
        assertTrue(cancelled.isEmpty())
        val active = arrayOf(sbn(1, plain("A"), 3000), b)
        NotifStore.connect(active, ranking)
        UndoClear.resume(active) { left -> cancelled += left.map { it.sbn.id } }
        assertEquals(listOf(2), cancelled)
        assertEquals(listOf("A"), shown("A", "B", "Cleared"))
        assertTrue(Prefs.clearing.isEmpty())
    }

    @Test fun `one posted again while the listener was gone stays`() {
        abc()
        swipe("B")
        UndoClear.disconnected()
        NotifStore.disconnect()
        val active = arrayOf(sbn(2, plain("B again"), 9000))
        NotifStore.connect(active, ranking)
        UndoClear.resume(active) { left -> cancelled += left.map { it.sbn.id } }
        assertTrue(cancelled.isEmpty())
        assertEquals(listOf("B again"), shown("B again"))
    }

    @GoodTest("a message that arrives during the wait being cancelled with the chat it came to")
    @Test fun `a message that arrives during the wait shows alone and stays`() {
        post(1, chat("Lunch at 1?" to 1000L, "Or 2?" to 1100L), 1100)
        list.render()
        swipe("Or 2?")
        post(1, chat("Lunch at 1?" to 1000L, "Or 2?" to 1100L), 1200)
        assertEquals("A silent repost isn't news", listOf("Cleared"), shown("Or 2?", "Lunch at 1?", "Cleared"))
        post(1, chat("Lunch at 1?" to 1000L, "Or 2?" to 1100L, "I'm here" to 3000L), 3000)
        assertEquals("I'm here", shown("Or 2?", "Lunch at 1?", "I'm here").single())
        assertEquals(setOf("Lunch at 1?", "Or 2?").size, NotifStore.hiddenMessages(NotifStore.visible().single().key).size)
        undo()
        assertTrue(NotifStore.hiddenMessages(NotifStore.visible().single().key).isEmpty())
        pass(20_000)
        assertTrue(cancelled.isEmpty())
    }

    @Test fun `new words in a plain card end the offer`() {
        post(1, plain("Parcel arrives today"), 1000)
        swipe("Parcel arrives today")
        post(1, plain("Parcel delivered"), 2000)
        assertEquals(listOf("Parcel delivered"), shown("Parcel delivered", "Cleared"))
        pass(20_000)
        assertTrue(cancelled.isEmpty())
    }

    @Test fun `a single message comes back, and the last one clears the chat only after the wait`() {
        val e = post(1, chat("one" to 1000L, "two" to 1100L), 1100)
        list.focus(e.key, -1)
        swipe("one")
        assertEquals(1, NotifStore.hiddenMessages(e.key).size)
        undo()
        assertTrue(NotifStore.hiddenMessages(e.key).isEmpty())
        swipe("one")
        swipe("two")
        assertTrue(cancelled.isEmpty())
        undo()
        assertEquals("two", shown("one", "two").single())
        swipe("two")
        pass(5100)
        assertEquals(listOf(1), cancelled)
    }

    @Test fun `a section's Clear is one row, and undoing it brings back a split chat's checked messages`() {
        post(1, chat("seen" to 900L), 900)
        post(2, plain("B"), 800)
        post(3, plain("C"), 700)
        Prefs.markChecked(1000)
        val e = post(1, chat("seen" to 900L, "new" to 1200L), 1200)
        list.render()
        views(container).filterIsInstance<TextView>().last { it.text == "Clear" && it.visibility == View.VISIBLE }.performClick()
        assertEquals(listOf("new", "3 cleared"), shown("seen", "new", "B", "C", "3 cleared"))
        undo()
        assertEquals(listOf("new", "seen", "B", "C"), shown("seen", "new", "B", "C"))
        assertTrue(NotifStore.hiddenMessages(e.key).isEmpty())
        views(container).filterIsInstance<TextView>().last { it.text == "Clear" && it.visibility == View.VISIBLE }.performClick()
        pass(5100)
        assertEquals("The chat keeps its new message", setOf(2, 3), cancelled.toSet())
        assertEquals(1, NotifStore.hiddenMessages(e.key).size)
    }

    private fun readable(n: Notification, opens: Boolean = false): Notification {
        val intent = android.content.Intent("example.read")
        val flag = android.app.PendingIntent.FLAG_IMMUTABLE
        val pending = if (opens) android.app.PendingIntent.getActivity(context, 1, intent, flag)
            else android.app.PendingIntent.getBroadcast(context, 1, intent, flag)
        return Notification.Builder.recoverBuilder(context, n).addAction(Notification.Action.Builder(null, "Mark as read", pending)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build()).build()
    }

    /** Swipes [text]'s card right, set to [action]. */
    private fun swipeTo(action: SwipeAction, text: String) {
        Prefs.swipeActions = true
        Prefs.swipeRight = action
        card(text).swipePlan(1).run()
    }

    @GoodTest("a chat marked as read by a slip of the finger, with no way back")
    @Test fun `Mark as read is pressed after 5 seconds, and undoing it presses nothing`() {
        abc()
        post(2, readable(plain("B")), 2000)
        swipeTo(SwipeAction.MARK_READ, "B")
        assertEquals(listOf("A", "Marked as read", "Undo", "C"), shown("A", "B", "C", "Marked as read", "Undo"))
        assertEquals(2, NotifStore.newCount())
        undo()
        assertEquals(listOf("A", "B", "C"), shown("A", "B", "C", "Marked as read"))
        pass(20_000)
        assertTrue(pressed.isEmpty())

        swipeTo(SwipeAction.MARK_READ, "B")
        pass(4900)
        assertTrue(pressed.isEmpty())
        pass(200)
        assertEquals(listOf(2), pressed)
        assertEquals("Hidden while its app takes it away", listOf("A", "C"), shown("A", "B", "C", "Marked as read"))
        assertTrue(cancelled.isEmpty())
    }

    @GoodTest("a message that arrived after the swipe being marked as read unseen")
    @Test fun `a message that arrives during the wait brings the chat back, and nothing is pressed`() {
        for (at in listOf(3000L, 900L)) {
            post(1, readable(chat("Lunch at 1?" to 1000L)), 1000)
            swipeTo(SwipeAction.MARK_READ, "Lunch at 1?")
            post(1, readable(chat("Lunch at 1?" to 1000L, "I'm here" to at)), 3000)
            assertTrue("Sent at $at", NotifStore.hiddenMessages(NotifStore.visible().single().key).isEmpty())
            assertTrue(shown("Marked as read").isEmpty())
            pass(20_000)
            assertTrue(pressed.isEmpty())
            NotifStore.remove(sbn(1, plain(""), 0).key, null)
        }
    }

    @Test fun `closing the Panel or the next swipe presses it at once`() {
        post(1, readable(plain("A")), 3000)
        post(2, readable(plain("B")), 2000)
        swipeTo(SwipeAction.MARK_READ, "A")
        swipeTo(SwipeAction.MARK_READ, "B")
        assertEquals(listOf(1), pressed)
        // What closing the Panel runs.
        UndoClear.finish()
        assertEquals(listOf(1, 2), pressed)
    }

    @Test fun `a snooze waits too, and lasts from the swipe`() {
        abc()
        val swiped = System.currentTimeMillis()
        swipeTo(SwipeAction.SNOOZE, "B")
        assertEquals(listOf("A", "Snoozed", "C"), shown("A", "B", "C", "Snoozed"))
        assertTrue(snoozed.isEmpty())
        undo()
        pass(20_000)
        assertTrue(snoozed.isEmpty())
        swipeTo(SwipeAction.SNOOZE, "B")
        pass(5100)
        assertTrue(snoozed.getValue(2) - swiped in 3_590_000L..3_660_000L)
    }

    @Test fun `a button that opens its app is pressed at once, with no Undo`() {
        post(1, readable(plain("A"), opens = true), 3000)
        swipeTo(SwipeAction.MARK_READ, "A")
        assertEquals(listOf(1), pressed)
        assertNull(list.undoRow)
    }

    @Test fun `Chronotif stopping during the wait leaves the card as it was`() {
        post(1, readable(plain("A")), 3000)
        swipeTo(SwipeAction.MARK_READ, "A")
        assertTrue("A clear would be finished later", Prefs.clearing.isEmpty())
        UndoClear.disconnected()
        NotifStore.disconnect()
        val active = arrayOf(sbn(1, readable(plain("A")), 3000))
        NotifStore.connect(active, ranking)
        UndoClear.resume(active) { left -> cancelled += left.map { it.sbn.id } }
        assertEquals(listOf("A"), shown("A", "Marked as read"))
        assertTrue(cancelled.isEmpty() && pressed.isEmpty())
    }

    @Test fun `a swipe that clears some of a stack and marks the rest is undone as one`() {
        val pkg = "example.mail"
        post(1, readable(plain("A")), 3000, pkg)
        post(2, plain("B"), 2000, pkg)
        post(3, plain("C"), 1000, pkg)
        Prefs.markChecked(5000)
        swipeTo(SwipeAction.MARK_READ, "A")
        assertEquals(listOf("3 swiped away"), shown("A", "B", "C", "3 swiped away"))
        undo()
        assertEquals(setOf(1, 2, 3), NotifStore.visible().map { it.sbn.id }.toSet())
        assertTrue(cancelled.isEmpty() && pressed.isEmpty())
        swipeTo(SwipeAction.MARK_READ, "A")
        pass(5100)
        assertEquals(setOf(2, 3), cancelled.toSet())
        assertEquals(listOf(1), pressed)
    }

    @Test fun `a group's summary stays hidden during the wait and after an undo`() {
        val pkg = "example.chat"
        post(1, plain("A", group = "g"), 1000, pkg)
        post(2, plain("1 new message", group = "g", summary = true), 1000, pkg)
        swipe("A")
        assertEquals(listOf("Cleared"), shown("A", "1 new message", "Cleared"))
        undo()
        assertEquals(listOf("A"), shown("A", "1 new message", "Cleared"))
        assertEquals(2, listOf(1, 2).count { id -> NotifStore.get(sbn(id, plain(""), 0, pkg).key) != null })
    }

    @Test fun `on the lock screen the row rests with the cards, or alone when none is left`() {
        open(onLock = true)
        abc()
        list.render()
        swipe("B")
        assertEquals("With the card above", listOf(2, 1), list.pile.map { it.rows.size })
        undo()
        swipe("A")
        assertEquals("With the card below", listOf(2, 1), list.pile.map { it.rows.size })
        // The New header sits above the row.
        assertTrue(list.pile[0].rows[0] === list.undoRow)
        swipe("B")
        swipe("C")
        assertTrue(list.pile.single().keys.isEmpty())
        // Android reports the finished clears gone.
        for (id in cancelled) NotifStore.remove(sbn(id, plain(""), 0).key, null)
        pass(5100)
        list.render()
        assertTrue(list.pile.isEmpty())
        assertNull(list.undoRow)
    }

    @Test fun `closing a player offers no Undo, and leaves the one there`() {
        abc()
        swipe("B")
        val player = post(4, Notification.Builder(context, "x").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Harbour Lights").setStyle(Notification.MediaStyle()).build(), 4000)
        list.render()
        list.onDismiss(player)
        assertFalse(NotifStore.visible().any { it.key == player.key })
        assertEquals("Still the card's", listOf("A", "Cleared", "C"), shown("A", "B", "C", "Harbour Lights", "Cleared"))
        undo()
        assertFalse("Undo brings back the card only", NotifStore.visible().any { it.key == player.key })
        list.onDismiss(player)
        assertNull(list.undoRow)
    }

    @Test fun `the Undo button follows the Corner radius`() {
        for ((corner, radius) in listOf(0 to 0, 22 to 15)) {
            Prefs.cardCorner = corner
            open(onLock = false)
            post(1, plain("A"), 1000)
            swipe("A")
            val button = views(list.undoRow!!).filterIsInstance<TextView>().single { it.text == "Undo" }
            val shape = (button.background as android.graphics.drawable.RippleDrawable).getDrawable(0)
            assertEquals(radius * context.resources.displayMetrics.density,
                (shape as android.graphics.drawable.GradientDrawable).cornerRadius, 0f)
            undo()
        }
    }

    @Test fun `the Tutorial's clears are final at once`() {
        val samples = TutorialSource(emptyList(), 0) {}
        assertNull(samples.undo)
        assertFalse(samples.isHiding("any"))
    }
}
