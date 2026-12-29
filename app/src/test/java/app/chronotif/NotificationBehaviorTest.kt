// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import app.chronotif.core.Kind
import app.chronotif.core.Level
import app.chronotif.core.LockClock
import app.chronotif.ui.LockActivity
import app.chronotif.ui.MediaPlayerView
import app.chronotif.ui.dp
import app.chronotif.ui.NotifList
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowKeyguardManager
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NotificationBehaviorTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val ranking = noRanking()
    private val sender = Person.Builder().setName("Sender").setKey("sender").build()
    private val me = Person.Builder().setName("Me").setKey("me").build()

    @Before
    fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        context.getSharedPreferences("seen_channels", Context.MODE_PRIVATE).edit().clear().commit()
        SeenChannels.init(context)
        // What's new keeps the notes and install time it read for the process; each test installs afresh.
        app.chronotif.ui.WhatsNewSheet.forget()
        LockSession.reset()
        NotifStore.connect(emptyArray(), ranking)
        DemoMode.set(context, false)
    }

    @After
    fun cleanup() {
        NotifStore.disconnect()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun notification(vararg texts: String): Notification =
        notification(texts.mapIndexed { i, text -> text to 100L + i })

    private fun notification(messages: List<Pair<String, Long>>): Notification =
        Notification.Builder(context, "messages")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setOnlyAlertOnce(true)
            .setStyle(Notification.MessagingStyle(me).also { style ->
                messages.forEach { (text, time) -> style.addMessage(text, time, sender) }
            })
            .build()

    /** A lock-screen list, drawn before [block] unless [draw] is off for a test that sets something up first. */
    private fun <T> withLockList(draw: Boolean = true, block: (NotifList, LinearLayout) -> T): T {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val container = LinearLayout(controller.get())
            val list = NotifList(plainHost(controller.get()), container, onLock = true)
            if (draw) list.render()
            return block(list, container)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /** The Panel's list, over the real notifications unless given another [source]; [draw] as for [withLockList]. */
    private fun <T> withPanelList(draw: Boolean = true, source: CardSource = CardSource.Real, block: (NotifList, LinearLayout) -> T): T =
        withLockList(draw = false) { _, container ->
            val list = NotifList(plainHost(container.context), container, onLock = false, source = source)
            if (draw) list.render()
            block(list, container)
        }

    @Suppress("DEPRECATION")
    private fun post(n: Notification, time: Long = 1000, id: Int = 1, pkg: String = "example.chat"): Entry {
        val sbn = StatusBarNotification(pkg, pkg, id, null, 1000, 0, 0,
            n, Process.myUserHandle(), time)
        NotifStore.post(sbn, ranking)
        return NotifStore.get(sbn.key)!!
    }

    @Test
    fun appSearchSuggestsAppsThatNotifiedButNotRunningWork() {
        val chat = post(notification(listOf("hi" to 1000L)), time = 1000, id = 1, pkg = "example.chat")
        val mail = post(notification(listOf("hello again" to 3000L)), time = 3000, id = 2, pkg = "example.mail")
        val steps = Notification.Builder(context, "steps")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("1,204 steps")
            .setOngoing(true)
            .build()
        val running = post(steps, time = 5000, id = 3, pkg = "example.steps")
        assertEquals(Kind.RUNNING, running.kind)
        val last = Prefs.lastNotified
        assertEquals(setOf(chat.appId, mail.appId), last.keys)
        assertTrue("The app that notified later is newer", last.getValue(mail.appId) > last.getValue(chat.appId))
    }

    @Test
    fun theHandleCountsPendingAsWhatWaitsToBeCleared() {
        // ADR 0055: New and Earlier cards, Quiet apps' too, one per conversation; not Pinned cards,
        // Running work, Media players or calls.
        post(notification("hi", "are you there?"), time = 1000, id = 1, pkg = "example.chat")
        plain("Parcel arrives today", 1100, 2, "example.courier")
        val pinned = plain("Boarding pass", 1200, 3, "example.airline")
        Prefs.pin(pinned.key, Prefs.PIN_FOREVER)
        post(Notification.Builder(context, "steps").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("1,204 steps").setOngoing(true).build(), time = 1300, id = 4, pkg = "example.steps")
        post(Notification.Builder(context, "calls").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Maya Chen").setCategory(Notification.CATEGORY_CALL).setOngoing(true).build(),
            time = 1400, id = 5, pkg = "example.dialer")
        Prefs.markChecked(2000)

        val checked = NotifStore.handleCounts(withPending = true)
        assertEquals("Nothing New after a check", 0, checked.new)
        assertEquals("The chat and the parcel wait to be cleared", 2, checked.pending)
        assertEquals("Without the Pending count asked for, it isn't counted", 0,
            NotifStore.handleCounts(withPending = false).pending)

        plain("Running late", 3000, 6, "example.mail")
        Prefs.setAppLevel(appId("example.shop"), app.chronotif.core.Level.QUIET)
        plain("Sale ends tonight", 3100, 7, "example.shop")
        val now = NotifStore.handleCounts(withPending = true)
        assertEquals("A Quiet app's card is never New", 1, now.new)
        assertEquals("but it is Pending, as is the New card", 4, now.pending)
    }

    @Test
    fun chronotifsOwnUpdateNoticeShowsInNewButIsNoSearchSuggestion() {
        val update = plain("Chronotif 0.3.3 is available", 1000, 1, BuildConfig.APPLICATION_ID)
        assertTrue("The update notice is listed", NotifStore.visible().contains(update))
        assertEquals("and counts as New", 1, NotifStore.newCount())
        assertFalse("Search doesn't suggest Chronotif", Prefs.lastNotified.containsKey(update.appId))
    }

    @Test
    fun whenAppsNotifiedIsWrittenOnceABurstSettlesAndKeptAcrossARestart() {
        val saved = context.getSharedPreferences(Prefs.STATE_FILE, Context.MODE_PRIVATE)
        val chat = plain("hi", 1000, 1, "example.chat")
        val mail = plain("hello", 2000, 2, "example.mail")
        assertEquals("Search sees each arrival at once", setOf(chat.appId, mail.appId), Prefs.lastNotified.keys)
        assertNull("but the file isn't rewritten per arrival", saved.getString("last_notified", null))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertNotNull("It's written once the burst settles", saved.getString("last_notified", null))

        val shop = plain("parcel", 3000, 3, "example.shop")
        Prefs.flushNotified()
        Prefs.init(context)
        assertEquals("A restart reads back what was flushed", setOf(chat.appId, mail.appId, shop.appId), Prefs.lastNotified.keys)
    }

    @Test
    fun demoModeShowsOnlyTheMadeUpDemoAppsAndStaysOnAfterARestart() {
        val real = post(notification("real chat"), time = 1000, id = 1, pkg = "example.chat")
        post(notification("demo chat"), time = 2000, id = 2, pkg = DemoMode.PREFIX + "chat")
        DemoMode.set(context, true)
        DemoMode.init(context)
        assertNull("Real notifications aren't even kept", NotifStore.get(real.key))
        @Suppress("DEPRECATION")
        val arriving = StatusBarNotification("example.mail", "example.mail", 3, null, 1000, 0, 0,
            notification("another real one"), Process.myUserHandle(), 3000)
        NotifStore.post(arriving, ranking)
        assertNull("One arriving in demo mode isn't kept either", NotifStore.get(arriving.key))
        withLockList { _, container ->
            val shown = shownTexts(container)
            assertTrue(shown.contains("demo chat"))
            assertFalse("A real notification must never reach a recording", shown.contains("real chat"))
        }
        assertEquals(1, NotifStore.newCount())
        DemoMode.set(context, false)
    }

    @Test
    fun silentIncomingMessageReturnsToNewWhileTheCheckedOneStaysEarlier() {
        post(notification("first"))
        Prefs.markChecked(1000)
        post(notification("first", "second"), 2000)
        assertEquals("The new message must not remain trapped in Earlier", 1, NotifStore.newCount())

        withLockList { _, container ->
            val shown = shownTexts(container)
            assertTrue(shown.contains("second"))
            assertTrue("The checked message moved to Earlier",
                shown.indexOf("second") < shown.indexOf("EARLIER") && shown.indexOf("EARLIER") < shown.indexOf("first"))
        }
    }

    /** [pkg]'s [Entry.appId] in this profile. */
    private fun appId(pkg: String) = "$pkg|${Process.myUserHandle().hashCode()}"

    private fun plain(title: String, time: Long, id: Int, pkg: String) = post(
        Notification.Builder(context, "updates").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText("$title text").build(), time, id, pkg)

    private fun <T> withLockView(block: (LockActivity) -> T): T {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        val controller = Robolectric.buildActivity(LockActivity::class.java).setup()
        try {
            shadowOf(Looper.getMainLooper()).idle()
            return block(controller.get())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /** Text the lock-screen view shows: visible, not faded out, and with every parent the same. */
    private fun seen(view: View): List<String> = when {
        view.visibility != View.VISIBLE || view.alpha == 0f -> emptyList()
        view is TextView -> listOf(view.text.toString())
        view is ViewGroup -> (0 until view.childCount).flatMap { seen(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun LockActivity.scroll() = views(window.decorView).filterIsInstance<android.widget.ScrollView>().single()

    @Test
    fun theLockScreenViewRestsWithNewAsAPileThatUnfoldsAsItScrolls() {
        plain("Old news", 500, 1, "example.news")
        Prefs.markChecked(1000)
        plain("Parcel", 2000, 2, "example.shop")
        plain("Meeting", 3000, 3, "example.calendar")
        plain("Lunch?", 4000, 4, "example.chat")
        withLockView { activity ->
            var shown = seen(activity.window.decorView)
            assertTrue("The newest New card shows whole", shown.contains("Lunch?"))
            assertFalse("The rest of New is folded under it", shown.contains("Meeting") || shown.contains("Parcel"))
            assertTrue("with a count of what's folded", shown.contains("2 more"))
            assertFalse("Earlier stays folded too", shown.contains("Old news"))

            val scroll = activity.scroll()
            scroll.scrollTo(0, 10_000)
            shadowOf(Looper.getMainLooper()).idle()
            shown = seen(activity.window.decorView)
            assertEquals("Unfolded in the same order, then Earlier",
                listOf("Lunch?", "Meeting", "Parcel", "Old news"),
                shown.filter { it in setOf("Lunch?", "Meeting", "Parcel", "Old news") })
            assertFalse(shown.contains("2 more"))
        }
    }

    /** The [titles] the lock-screen view shows, top to bottom. */
    private fun LockActivity.shownOf(titles: List<String>) = seen(window.decorView).filter { it in titles }

    /** Thirteen New cards, newest first, over one already checked. */
    private fun thirteenNew(): List<String> {
        plain("Old news", 500, 100, "example.news")
        Prefs.markChecked(1000)
        return (1..13).map { "New $it" }.onEachIndexed { i, title -> plain(title, 5000L - i, 1 + i, "example.app$i") }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun newFillsTheRoomUnderTheClockAndTheRestFoldsIntoThePile() {
        val new = thirteenNew()
        val (clockAlone, _) = withLockView { it.clockSpan() }
        withLockView { activity ->
            val whole = activity.shownOf(new)
            assertTrue("Several rest whole: $whole", whole.size in 3..11)
            assertEquals("the newest ones, in order", new.take(whole.size), whole)
            val shown = seen(activity.window.decorView)
            assertTrue("The others are counted", shown.contains("${13 - whole.size} more"))
            assertFalse("Earlier never shows at rest", shown.any { it == "Old news" || it == "EARLIER" || it == "1 earlier" })
            val (top, bottom) = activity.clockSpan()
            assertEquals("The clock stays where it is set", clockAlone, top)
            assertEquals(1f, activity.clockAlpha())
            val first = activity.onScreenTop("New 1")
            assertTrue("clear of the cards", first >= bottom + activity.dp(LockClock.CLEARANCE_DP))
            val step = activity.onScreenTop("New 2") - first
            assertTrue("with no room for another card", first - bottom < step + activity.dp(LockClock.CLEARANCE_DP + 24))

            activity.scroll().scrollTo(0, 100_000)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Unfolded, all of it shows in the same order", new + "Old news", activity.shownOf(new + "Old news"))
            activity.back()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertEquals("Back rests it the same way", whole, activity.shownOf(new + "Old news"))
        }
        Prefs.lockClockPosition = 40
        withLockView { activity ->
            val whole = activity.shownOf(new)
            assertTrue("A lowered clock keeps its place and leaves room for fewer: $whole", whole.size in 1..6)
            assertEquals(1f, activity.clockAlpha())
            assertTrue(activity.clockSpan().first > clockAlone + activity.dp(100))
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun oneNewCardRestsAtTheBottomWithNoCount() {
        plain("Old news", 500, 100, "example.news")
        Prefs.markChecked(1000)
        plain("Lunch?", 4000, 1, "example.chat")
        val alone = withLockView { activity ->
            val shown = seen(activity.window.decorView)
            assertFalse(shown.toString(), shown.any { it.endsWith(" more") || it.endsWith(" earlier") || it == "Old news" || it.startsWith("NEW") })
            activity.onScreenTop("Lunch?")
        }
        plain("Meeting", 3000, 2, "example.calendar")
        withLockView { activity ->
            assertEquals(listOf("Lunch?", "Meeting"), activity.shownOf(listOf("Lunch?", "Meeting")))
            assertEquals("The last resting card takes the bottom spot", alone, activity.onScreenTop("Meeting"))
            assertFalse(seen(activity.window.decorView).any { it.endsWith(" more") })
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun priorityRestsAboveNewWithNewsHeaderBetweenThem() {
        // These cards are dated near 1970, so the Priority time limit is off.
        Prefs.priorityLimitHours = 0
        CardSource.Real.setAppLevel(appId("example.bank"), app.chronotif.core.Level.PRIORITY)
        Prefs.markChecked(1000)
        plain("Your code is 4821", 2000, 1, "example.bank")
        plain("Lunch?", 3000, 2, "example.chat")
        withLockView { activity ->
            assertEquals("Priority's own header stays folded", listOf("Your code is 4821", "NEW  1", "Lunch?"),
                seen(activity.window.decorView).filter { it.startsWith("PRIORITY") || it.startsWith("NEW") || it in setOf("Your code is 4821", "Lunch?") })
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aRestingCardUnderTheFirstOpensInPlaceAndTheOnesUnderItFoldForIt() {
        val new = thirteenNew()
        chat("on my way", "see you at 5", "or 6", from = 4998, id = 50)
        withLockView { activity ->
            val before = activity.shownOf(new)
            activity.tapOn("or 6")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            val shown = seen(activity.window.decorView)
            assertTrue("The stack opens", shown.containsAll(listOf("on my way", "see you at 5", "or 6")))
            assertTrue("and later cards fold", activity.shownOf(new).size < before.size)
            assertEquals("The clock stays", 1f, activity.clockAlpha())
            activity.back()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertFalse("Back closes it", seen(activity.window.decorView).contains("on my way"))
            assertEquals(before, activity.shownOf(new))
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun clearingACardInTheOpenListKeepsTheCardsAboveItInPlace() {
        thirteenNew()
        withLockView { activity ->
            activity.scroll().scrollTo(0, activity.dp(400))
            shadowOf(Looper.getMainLooper()).idle()
            val at = activity.onScreenTop("New 3")
            NotifStore.remove(NotifStore.visible().first { it.pkg == "example.app4" }.key, ranking)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertFalse(seen(activity.window.decorView).contains("New 5"))
            assertEquals(at, activity.onScreenTop("New 3"))
        }
    }

    @Test
    fun aLongListStaysFoldedUnderThePileUntilItUnfoldsAndFoldsAgain() {
        val older = (1..40).map { "Earlier $it" }
        older.forEachIndexed { i, title -> plain(title, 500L - i, 100 + i, "example.app$i") }
        Prefs.markChecked(1000)
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            var shown = seen(activity.window.decorView)
            assertTrue(shown.contains("Lunch?"))
            assertTrue("Nothing in Earlier shows at rest, on screen or off", older.none { it in shown })

            val scroll = activity.scroll()
            scroll.scrollTo(0, 100_000)
            shadowOf(Looper.getMainLooper()).idle()
            shown = seen(activity.window.decorView)
            assertEquals("Unfolded, every card shows, newest first", listOf("Lunch?") + older, shown.filter { it == "Lunch?" || it in older })

            scroll.scrollTo(0, 0)
            shadowOf(Looper.getMainLooper()).idle()
            shown = seen(activity.window.decorView)
            assertTrue(shown.contains("Lunch?"))
            assertTrue("Back at rest, it all folds again", older.none { it in shown })
        }
    }

    @Test
    fun aPriorityAppsCardSitsAboveNewUntilOpenedAndAQuietAppsIsNeverNew() {
        // These cards are dated near 1970, so the Priority time limit is off.
        Prefs.priorityLimitHours = 0
        CardSource.Real.setAppLevel(appId("example.bank"), app.chronotif.core.Level.PRIORITY)
        CardSource.Real.setAppLevel(appId("example.promo"), app.chronotif.core.Level.QUIET)
        plain("Old news", 500, 1, "example.news")
        Prefs.markChecked(1000)
        plain("Your code is 4821", 2000, 2, "example.bank")
        plain("Lunch?", 3000, 3, "example.chat")
        plain("50% off", 4000, 4, "example.promo")
        assertEquals("The bank's card and the chat are announced, the promo isn't", 2, NotifStore.newCount())

        fun order() = withLockList { _, container ->
            shownTexts(container).filter {
                it.startsWith("PRIORITY") || it.startsWith("NEW") || it == "EARLIER" ||
                    it in setOf("Your code is 4821", "Lunch?", "50% off", "Old news")
            }
        }
        assertEquals("Priority above New, though older; the Quiet card in Earlier at its own time",
            listOf("PRIORITY  1", "Your code is 4821", "NEW  1", "Lunch?", "EARLIER", "50% off", "Old news"), order())

        // A check moves New to Earlier, but the Priority card stays up, without being announced again.
        Prefs.markChecked(5000)
        assertEquals(listOf("PRIORITY  1", "Your code is 4821", "EARLIER", "50% off", "Lunch?", "Old news"), order())
        assertEquals(0, NotifStore.newCount())

        // Opening it deals with it.
        Prefs.markOpened(NotifStore.visible().first { it.pkg == "example.bank" }.key, at = 6000)
        assertEquals(listOf("EARLIER", "50% off", "Lunch?", "Your code is 4821", "Old news"), order())
    }

    @Test
    fun anAppNoLongerPriorityTakesItsCardsToEarlierAndNothingCheckedComesBackUp() {
        // These cards are dated near 1970, so the Priority time limit is off.
        Prefs.priorityLimitHours = 0
        plain("Old bank news", 500, 1, "example.bank")
        Prefs.markChecked(1000)
        plain("Your code is 4821", 2000, 2, "example.bank")
        CardSource.Real.setAppLevel(appId("example.bank"), app.chronotif.core.Level.PRIORITY)
        fun priority() = withLockList { _, container ->
            val shown = shownTexts(container)
            shown.takeWhile { it != "EARLIER" }.filter { it == "Old bank news" || it == "Your code is 4821" }
        }
        assertEquals("The New card went along; the checked one stayed in Earlier", listOf("Your code is 4821"), priority())
        CardSource.Real.setAppLevel(appId("example.bank"), app.chronotif.core.Level.NORMAL)
        assertEquals(emptyList<String>(), priority())
        assertEquals("Leaving Priority counts as a check", 0, NotifStore.newCount())
    }

    @Test
    fun anExcludedAppLeavesChronotifAndComesBackNewOnlyForWhatArrivedSinceTheCheck() {
        plain("Old sale", 500, 1, "example.shop")
        Prefs.markChecked(1000)
        val now = System.currentTimeMillis()
        CardSource.Real.setAppLevel(appId("example.shop"), app.chronotif.core.Level.EXCLUDED)
        val sale = plain("Sale today", now + 1000, 2, "example.shop")
        assertFalse("Chronotif leaves it out", NotifStore.visible().contains(sale))
        assertEquals(0, NotifStore.newCount())
        assertNotNull("Android's notification is untouched", NotifStore.get(sale.key))
        withLockList { _, container ->
            assertFalse(shownTexts(container).contains("Sale today"))
        }
        CardSource.Real.setAppLevel(appId("example.shop"), app.chronotif.core.Level.NORMAL)
        assertEquals("What arrived while Excluded comes back New; the checked card stays Earlier", 1, NotifStore.newCount())
    }

    @Test
    fun aChannelWithItsOwnLevelLeavesTheAppsOtherChannelsAlone() {
        fun on(channel: String, title: String, time: Long, id: Int) = post(
            Notification.Builder(context, channel).setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).build(), time, id, "example.shop")
        val promo = on("promos", "50% off", 2000, 1)
        val order = on("orders", "Your parcel", 3000, 2)
        assertEquals(listOf("orders", "promos"), SeenChannels.channels(appId("example.shop")).map { it.id }.sorted())
        CardSource.Real.setChannelLevel(appId("example.shop"), "promos", app.chronotif.core.Level.EXCLUDED)
        assertEquals(listOf(order.key), NotifStore.visible().map { it.key })
        // Excluding the whole app leaves the channel out too; bringing it back keeps the channel's own level.
        CardSource.Real.setAppLevel(appId("example.shop"), app.chronotif.core.Level.EXCLUDED)
        assertTrue(NotifStore.visible().isEmpty())
        CardSource.Real.setAppLevel(appId("example.shop"), app.chronotif.core.Level.NORMAL)
        assertFalse(NotifStore.visible().contains(promo))
        CardSource.Real.setChannelLevel(appId("example.shop"), "promos", null)
        assertTrue("Following its app again, it's back", NotifStore.visible().any { it.key == promo.key })
    }

    @Test
    fun excludingAnAppIsACheckOfAChannelWithItsOwnLevelToo() {
        val now = System.currentTimeMillis()
        val code = post(Notification.Builder(context, "codes").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Your code is 4821").build(), now - 1000, 1, "example.bank")
        CardSource.Real.setChannelLevel(appId("example.bank"), "codes", app.chronotif.core.Level.PRIORITY)
        assertTrue(CardSource.Real.place(code, now).priority && code.alertTime > CardSource.Real.place(code, now).since)
        CardSource.Real.setAppLevel(appId("example.bank"), app.chronotif.core.Level.EXCLUDED)
        CardSource.Real.setAppLevel(appId("example.bank"), app.chronotif.core.Level.NORMAL)
        val back = CardSource.Real.place(code, System.currentTimeMillis())
        assertTrue("The channel keeps its own level", back.priority)
        assertTrue("but what it showed before the exclusion counts as checked", code.alertTime <= back.since)
    }

    @Test
    fun aPinnedCardSitsInPriorityThroughChecksAndOpensUntilUnpinned() {
        plain("Boarding pass", 500, 1, "example.air")
        Prefs.markChecked(1000)
        plain("Lunch?", 3000, 2, "example.chat")
        val pass = NotifStore.visible().first { it.pkg == "example.air" }
        CardSource.Real.pin(pass, Prefs.PIN_FOREVER)
        fun order() = withLockList { _, container ->
            shownTexts(container).filter {
                it.startsWith("PRIORITY") || it.startsWith("NEW") || it == "EARLIER" || it in setOf("Boarding pass", "Lunch?")
            }
        }
        assertEquals("Pinned, a checked card sits in Priority",
            listOf("PRIORITY  1", "Boarding pass", "NEW  1", "Lunch?"), order())
        Prefs.markChecked(5000)
        Prefs.markOpened(pass.key, at = 6000)
        assertEquals("Neither a check nor opening it unpins it", listOf("PRIORITY  1", "Boarding pass", "EARLIER", "Lunch?"), order())
        CardSource.Real.unpin(pass)
        assertEquals(listOf("EARLIER", "Lunch?", "Boarding pass"), order())
        // A pin that has ended is as good as none.
        CardSource.Real.pin(pass, System.currentTimeMillis() - 1)
        assertEquals(listOf("EARLIER", "Lunch?", "Boarding pass"), order())
    }

    @Test
    fun aPinGoesWithItsNotificationButNotWithASnooze() {
        val pass = plain("Boarding pass", 500, 1, "example.air")
        CardSource.Real.pin(pass, Prefs.PIN_FOREVER)
        Prefs.snoozed(pass.key, System.currentTimeMillis() + 60_000)
        NotifStore.remove(pass.key, ranking)
        assertEquals("Snoozed, it keeps its pin", Prefs.PIN_FOREVER, Prefs.pinnedUntil(pass.key))
        plain("Boarding pass", 500, 1, "example.air")
        NotifStore.remove(pass.key, ranking)
        assertEquals("Gone for good, the pin goes too", 0L, Prefs.pinnedUntil(pass.key))
    }

    @Test
    fun onTheLockScreenAPriorityCardTopsThePileAboveNewerNewOnes() {
        // These cards are dated near 1970, so the Priority time limit is off.
        Prefs.priorityLimitHours = 0
        CardSource.Real.setAppLevel(appId("example.bank"), app.chronotif.core.Level.PRIORITY)
        Prefs.markChecked(1000)
        plain("Your code is 4821", 2000, 1, "example.bank")
        plain("Lunch?", 3000, 2, "example.chat")
        withLockView { activity ->
            val shown = seen(activity.window.decorView)
            assertTrue("The Priority card rests whole", shown.contains("Your code is 4821"))
            assertFalse("New folds under it", shown.contains("Lunch?"))
            assertTrue(shown.contains("1 more"))
        }
    }

    @Test
    fun aCardShowsWhatItsNotificationSaysNowAfterARepostOrWhenTheLockScreenHidesIt() {
        Prefs.markChecked(1000)
        plain("Parcel", 2000, 1, "example.shop")
        withLockList { list, container ->
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(shownTexts(container).contains("Parcel"))
            plain("Parcel delivered", 3000, 1, "example.shop")
            list.render()
            shadowOf(Looper.getMainLooper()).idle()
            var shown = shownTexts(container)
            assertTrue("A repost shows its new text", shown.contains("Parcel delivered") && !shown.contains("Parcel"))
            Prefs.lockHideContent = true
            list.render()
            shadowOf(Looper.getMainLooper()).idle()
            shown = shownTexts(container)
            assertFalse("Hidden on the lock screen, its text goes", shown.contains("Parcel delivered"))
        }
    }

    @Test
    fun aPriorityAppStackOnTopOfThePileOpensInPlace() {
        // These cards are dated near 1970, so the Priority time limit is off.
        Prefs.priorityLimitHours = 0
        CardSource.Real.setAppLevel(appId("example.bank"), app.chronotif.core.Level.PRIORITY)
        Prefs.markChecked(1000)
        plain("Payment sent", 2000, 1, "example.bank")
        plain("Your code is 4821", 3000, 2, "example.bank")
        plain("Lunch?", 4000, 3, "example.chat")
        withLockList { list, container ->
            assertEquals("The bank's stack, then Lunch?", 2, list.pile.size)
            assertFalse(shownTexts(container).contains("Payment sent"))
            assertTrue(list.openPileCard(list.pile.first()))
            assertTrue(list.pile.first().opened)
            assertTrue("Both of the stack's cards show", shownTexts(container).containsAll(listOf("Your code is 4821", "Payment sent")))
            list.closePileCards(list.pile.take(1))
            assertFalse(list.pile.first().opened)
        }
    }

    @Test
    fun withNothingNewTheLockScreenViewRestsAsTheClockAndAnEarlierLine() {
        plain("Old news", 500, 1, "example.news")
        plain("Older news", 400, 2, "example.mail")
        Prefs.markChecked(1000)
        withLockView { activity ->
            val shown = seen(activity.window.decorView)
            assertTrue(shown.contains("2 earlier"))
            assertFalse(shown.contains("Old news"))
        }
    }

    /** A finger from [fromY] to [toY] on the window, slow enough not to be a flick, let go unless [lift] is off. */
    private fun LockActivity.drag(fromY: Float, toY: Float, lift: Boolean = true) {
        var t = android.os.SystemClock.uptimeMillis()
        val down = t
        fun touch(action: Int, y: Float) = dispatchTouchEvent(MotionEvent.obtain(down, t, action, 200f, y, 0))
        touch(MotionEvent.ACTION_DOWN, fromY)
        for (i in 1..10) {
            t += 100
            touch(MotionEvent.ACTION_MOVE, fromY + (toY - fromY) * i / 10)
        }
        if (!lift) return
        t += 300
        touch(MotionEvent.ACTION_MOVE, toY)
        touch(MotionEvent.ACTION_UP, toY)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    private fun LockActivity.searchOpen() = views(window.decorView).any { it is app.chronotif.ui.SearchOverlay }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun draggingARestingCardDownPutsTheCardsAwayAndSwipingUpBringsThemBack() {
        plain("Lunch?", 4000, 1, "example.chat")
        plain("Meeting", 3000, 2, "example.calendar")
        val both = listOf("Lunch?", "Meeting")
        withLockView { activity ->
            val clock = activity.clockSpan()
            val on = activity.onScreenTop("Lunch?") + 5f
            activity.drag(on, on + activity.dp(30))
            assertEquals("A short drag springs back", both, activity.shownOf(both))

            activity.drag(on, on + activity.dp(150))
            var shown = seen(activity.window.decorView)
            assertTrue("Only their number is left: $shown", shown.contains("2 notifications") && shown.none { it in both })
            assertFalse("Not Search", activity.searchOpen())
            assertEquals("The clock stays where it was", clock, activity.clockSpan())
            assertEquals("Not a check: they are still New", 2, NotifStore.newCount())
            assertFalse(activity.isFinishing)

            activity.drag(700f, 700f - activity.dp(150))
            shown = seen(activity.window.decorView)
            assertEquals(both, activity.shownOf(both))
            assertFalse(shown.contains("2 notifications"))
            assertEquals("Back in place, not scrolled", 0, activity.scroll().scrollY)
            assertEquals(on - 5f, activity.onScreenTop("Lunch?").toFloat())

            activity.drag(700f, 700f - activity.dp(200), lift = false)
            assertTrue("The next swipe up unfolds the list as before", activity.scroll().scrollY > 0)
        }
        withLockView { activity -> assertEquals("Each wake starts with the cards there", both, activity.shownOf(both)) }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aPullFromEmptySpaceStillOpensSearchWithTheCardsThereOrAway() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            val empty = activity.clockSpan().second + activity.dp(60).toFloat()
            activity.drag(empty, empty + activity.dp(150))
            assertTrue(activity.searchOpen())
        }
        withLockView { activity ->
            val on = activity.onScreenTop("Lunch?") + 5f
            activity.drag(on, on + activity.dp(150))
            assertTrue(seen(activity.window.decorView).contains("1 notification"))
            activity.drag(on, on + activity.dp(150))
            assertTrue("Where the card was is empty space now", activity.searchOpen())
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aNewNotificationOrATapOnTheLineBringsBackCardsPutAway() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            fun putAway() {
                val on = activity.onScreenTop("Lunch?") + 5f
                activity.drag(on, on + activity.dp(150))
                assertTrue(activity.shownOf(listOf("Lunch?")).isEmpty())
            }
            putAway()
            // The same notification again, nothing new in it.
            plain("Lunch?", 4000, 1, "example.chat")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertTrue("Still away", activity.shownOf(listOf("Lunch?")).isEmpty())
            plain("Meeting", 5000, 2, "example.calendar")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertEquals(listOf("Meeting", "Lunch?"), activity.shownOf(listOf("Meeting", "Lunch?")))

            putAway()
            views(activity.window.decorView).filterIsInstance<TextView>().single { it.text.toString() == "2 notifications" }.performClick()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertEquals(listOf("Meeting", "Lunch?"), activity.shownOf(listOf("Meeting", "Lunch?")))

            putAway()
            NotifStore.connect(emptyArray(), ranking)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertFalse("Nothing left to stand for", seen(activity.window.decorView).any { it.endsWith("notifications") })
        }
    }

    @Test
    fun backFoldsTheOpenListIntoThePileThenLeavesTheLockScreenView() {
        plain("Lunch?", 4000, 1, "example.chat")
        plain("Meeting", 3000, 2, "example.calendar")
        withLockView { activity ->
            val scroll = activity.scroll()
            scroll.scrollTo(0, 10_000)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(seen(activity.window.decorView).contains("Meeting"))
            activity.back()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertFalse(activity.isFinishing)
            assertEquals(0, scroll.scrollY)
            assertFalse(seen(activity.window.decorView).contains("Meeting"))
            activity.back()
            assertTrue(activity.isFinishing)
        }
    }

    /** A conversation of [texts], sent in order from [from], with a Mark as read button. */
    private fun chat(vararg texts: String, from: Long, id: Int = 5): Entry {
        val pending = android.app.PendingIntent.getBroadcast(context, id, Intent("test.read"),
            android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(context, "messages")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setStyle(Notification.MessagingStyle(me).also { style ->
                texts.forEachIndexed { i, text -> style.addMessage(text, from + i, sender) }
            })
            .addAction(Notification.Action.Builder(null, "Mark as read", pending).build())
            .build()
        return post(n, from + texts.size - 1, id, "example.chat")
    }

    /** A chat of what [sender] and the user (null) said, in order, a second apart from [from]. */
    private fun talk(vararg said: Pair<Person?, String>, from: Long = 1000, id: Int = 1, pkg: String = "example.chat"): Entry {
        val style = Notification.MessagingStyle(me)
        said.forEachIndexed { i, (who, text) -> style.addMessage(text, from + i * 1000, who) }
        return post(Notification.Builder(context, "messages").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setCategory(Notification.CATEGORY_MESSAGE).setStyle(style).build(), from + (said.size - 1) * 1000, id, pkg)
    }

    @Test
    fun anOwnReplyShowsUnderItsMessageWithoutMovingOrRenewingTheChat() {
        talk(sender to "Lunch at 1?")
        plain("Out for delivery", 1500, 2, "example.courier")
        Prefs.markChecked(1500)
        talk(sender to "Lunch at 1?", null to "On my way", from = 1000)
        assertEquals("A reply isn't New", 0, NotifStore.newCount())
        withPanelList { _, container ->
            val shown = shownTexts(container)
            assertTrue("Under its message: $shown", shown.indexOf("Lunch at 1?") + 1 == shown.indexOf("You: On my way"))
            assertTrue("The chat keeps its place by its message: $shown", shown.indexOf("Out for delivery") < shown.indexOf("Lunch at 1?"))
            assertFalse(shown.contains("NEW  1"))
        }
    }

    @Test
    fun aCardShowsItsLatestOwnReplyAndAllOfThemOpened() {
        val e = talk(sender to "Lunch at 1?", null to "On my way", null to "5 min")
        withPanelList { list, container ->
            assertTrue("You: 5 min" in shownTexts(container))
            assertFalse("You: On my way" in shownTexts(container))
            list.focus(e.key, -1)
            list.render()
            assertTrue("${shownTexts(container)}", "You: On my way\nYou: 5 min" in shownTexts(container))
        }
    }

    @Test
    fun anOpenStackShowsEachOwnReplyInItsPlaceAndClearsItWithItsMessage() {
        val e = talk(sender to "Lunch at 1?", null to "Yes", sender to "Rosa's?", null to "Good", sender to "I'm here")
        withPanelList { list, container ->
            assertTrue("A message not answered yet shows alone", shownTexts(container).none { it.startsWith("You: ") })
            list.openPileCard(list.pile.single())
            val shown = shownTexts(container)
            assertEquals("$shown", listOf("I'm here", "Rosa's?", "You: Good", "Lunch at 1?", "You: Yes"),
                shown.filter { it in setOf("I'm here", "Rosa's?", "Lunch at 1?") || it.startsWith("You: ") })
            NotifStore.hideMessage(e.key, idOf(e, "Rosa's?"))
            list.render()
            assertFalse("You: Good" in shownTexts(container))
            assertTrue("You: Yes" in shownTexts(container))
        }
    }

    @Test
    fun anOwnPhotoIsNamedAndAGroupsRepliesReadTheSame() {
        val photo = Notification.MessagingStyle.Message("", 2000, null as Person?).setData("image/png", android.net.Uri.parse("content://x/1.png"))
        val e = post(Notification.Builder(context, "messages").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setStyle(Notification.MessagingStyle(me).setGroupConversation(true).setConversationTitle("Hiking crew")
                .addMessage("Who's in?", 1000, sender).addMessage(photo).addMessage("Me!", 3000, me)).build())
        val message = Content.of(context, e, false).messages.first()
        assertEquals(listOf("You: Photo", "You: Me!"), message.replies.map { it.toString() })
    }

    @Test
    fun aChatOfOnlyOwnRepliesIsNeverNew() {
        val e = talk(null to "On my way")
        assertEquals(0, NotifStore.newCount())
        withPanelList { list, container ->
            assertTrue("${shownTexts(container)}", shownTexts(container).containsAll(listOf("EARLIER", "You: On my way")))
            Prefs.pin(e.key, Prefs.PIN_FOREVER)
            list.render()
            assertFalse("Pinned, it stays in Priority", "EARLIER" in shownTexts(container))
        }
    }

    @Test
    fun ownRepliesShowAndHideWithTheMessagesOnTheLockScreen() {
        talk(sender to "Lunch at 1?", null to "On my way")
        val said = listOf("Lunch at 1?", "You: On my way")
        withLockList(draw = false) { list, container ->
            Prefs.lockHideContent = false
            list.render()
            assertTrue("${shownTexts(container)}", shownTexts(container).containsAll(said))
            Prefs.lockHideContent = true
            list.render()
            val hidden = shownTexts(container)
            assertTrue("The card is there: $hidden", context.getString(R.string.hidden_content) in hidden)
            assertTrue("$hidden", hidden.none { t -> said.any { it in t } || "On my way" in t })
        }
    }

    @Test
    fun aReplyStaysUnderItsMessageWhenTheSendersClockIsAhead() {
        val style = Notification.MessagingStyle(me).addMessage("Lunch at 1?", 9_000, sender).addMessage("On my way", 5_000, null as Person?)
        val e = post(Notification.Builder(context, "messages").setSmallIcon(android.R.drawable.ic_dialog_info).setStyle(style).build())
        val message = Content.of(context, e, false).messages.single { it.incoming }
        assertEquals(listOf("You: On my way"), message.replies.map { it.toString() })
        assertEquals("The card keeps its message's time", 9_000, message.time)
    }

    @Test
    fun aReplyStaysUnderAMessageTheAppListsAsHistoricAndActive() {
        fun said(text: String, at: Long, who: Person?) = Notification.MessagingStyle.Message(text, at, who)
        val lunch = said("Lunch at 1?", 2000, sender)
        val yes = said("Yes", 3000, null)
        fun repliesTo(message: String, vararg historic: Notification.MessagingStyle.Message): List<String> {
            val style = Notification.MessagingStyle(me).addMessage(lunch)
            historic.forEach { style.addHistoricMessage(it) }
            val e = post(Notification.Builder(context, "messages").setSmallIcon(android.R.drawable.ic_dialog_info).setStyle(style).build())
            return Content.of(context, e, false).messages.single { it.line.toString() == message }.replies.map { it.toString() }
        }
        val morning = said("Morning!", 1000, sender)
        assertEquals(listOf("You: Yes"), repliesTo("Lunch at 1?", morning, lunch, yes))
        assertEquals(emptyList<String>(), repliesTo("Morning!", morning, lunch, yes))
        assertEquals("With nothing before the message", listOf("You: Yes"), repliesTo("Lunch at 1?", lunch, yes))
    }

    @Test
    fun keysSayWhoseAMessageIsWhateverTheNames() {
        val user = Person.Builder().setName("Leo Martin").setKey("self").build()
        val namesake = Person.Builder().setName("Leo Martin").setKey("other").build()
        val renamed = Person.Builder().setName("Leo M.").setKey("self").build()
        val e = post(Notification.Builder(context, "messages").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setStyle(Notification.MessagingStyle(user).addMessage("Lunch at 1?", 1000, sender)
                .addMessage("Me too", 2000, namesake).addMessage("On my way", 3000, renamed)).build())
        val messages = Content.of(context, e, false).messages
        assertEquals(listOf("Lunch at 1?", "Me too"), messages.filter { it.incoming }.map { it.line.toString() })
        assertEquals(listOf("You: On my way"), messages.single { it.line.toString() == "Me too" }.replies.map { it.toString() })
    }

    @Test
    fun onlyACodeSomeoneSentGetsAButtonNeverOneInTheUsersReply() {
        val codes = { root: View -> copyButtons(root).map { (it as TextView).text.toString() } }
        fun shown(vararg said: Pair<Person?, String>): Pair<List<String>, List<String>> {
            val e = talk(*said)
            return withPanelList(draw = false) { list, container ->
                (container.context as Activity).setContentView(container)
                list.render()
                list.focus(e.key, -1)
                list.render()
                settleCodes()
                val onCard = codes(container)
                cardsIn(container).single().performLongClick()
                settleCodes()
                onCard to codes(container.rootView).drop(onCard.size)
            }
        }
        val one = listOf("Copy 482913")
        assertEquals("The code they sent, on the card and in the Preview", one to one,
            shown(sender to "Your code is 482913", null to "Thanks, my code is 111222"))
        val none = emptyList<String>() to emptyList<String>()
        assertEquals(none, shown(sender to "What was it?", null to "Your code is 482913"))
        assertEquals("A chat of only replies", none, shown(null to "Your code is 482913"))
    }

    @Test
    fun aReplyListedBeforeAnyMessageIsLeftOut() {
        val e = talk(null to "Morning!", sender to "Lunch at 1?", null to "Yes")
        withPanelList { _, container ->
            assertTrue("You: Yes" in shownTexts(container))
            assertTrue(shownTexts(container).none { "Morning!" in it })
        }
        assertEquals(listOf("You: Yes"), Content.of(context, e, false).messages.flatMap { it.replies }.map { it.toString() })
    }

    @Test
    fun aReplyWithNeitherTextNorPhotoIsLeftOut() {
        for (from in listOf(null, me)) {
            val e = talk(sender to "Lunch at 1?", from to "", from to "Yes")
            val c = Content.of(context, e, false)
            assertEquals(listOf("You: Yes"), c.messages.first().replies.map { it.toString() })
            assertEquals(listOf("Lunch at 1?", "You: Yes"), c.lines.map { it.toString() })
        }
        val alone = Content.of(context, talk(me to "", id = 2), false)
        assertTrue("${alone.lines}", alone.lines.isEmpty() && alone.text == null)
    }

    @Test
    fun aReplyIsTheUsersByNameWhenOnlyItsSenderHasAKey() {
        val user = Person.Builder().setName("Leo Martin").build()
        val keyed = Person.Builder().setName("Leo Martin").setKey("self").build()
        fun chat(vararg said: Pair<Person, String>) = post(Notification.Builder(context, "messages").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setStyle(Notification.MessagingStyle(user).also { s -> said.forEachIndexed { i, (who, text) -> s.addMessage(text, 1000L + i * 1000, who) } })
            .build(), 1000)
        chat(sender to "Lunch at 1?")
        Prefs.markChecked(1500)
        val e = chat(sender to "Lunch at 1?", keyed to "On my way")
        assertEquals("The reply isn't a New card", 0, NotifStore.newCount())
        assertEquals(listOf("You: On my way"), Content.of(context, e, false).messages.single { it.incoming }.replies.map { it.toString() })
    }

    @Test
    fun aClosedStackShowsTheReplyToItsNewestMessage() {
        talk(sender to "Lunch at 1?", null to "Yes", sender to "Rosa's?", null to "Good")
        withPanelList { _, container ->
            val shown = shownTexts(container)
            assertTrue("$shown", shown.containsAll(listOf("2", "Rosa's?", "You: Good")))
            assertFalse("$shown", "You: Yes" in shown)
        }
    }

    @Test
    fun repliesStayWithTheirMessagesAcrossNewAndEarlier() {
        talk(sender to "Lunch at 1?", null to "Yes")
        Prefs.markChecked(2500)
        talk(sender to "Lunch at 1?", null to "Yes", sender to "Rosa's?", null to "Good")
        withPanelList { _, container ->
            val shown = shownTexts(container).filter { it.startsWith("NEW") || it == "EARLIER" || it.startsWith("You: ") || it.endsWith("?") }
            assertEquals(listOf("NEW  1", "Rosa's?", "You: Good", "EARLIER", "Lunch at 1?", "You: Yes"), shown)
        }
    }

    @Test
    fun thePreviewShowsEveryReplyUnderItsMessage() {
        talk(sender to "Lunch at 1?", null to "On my way", null to "5 min")
        withPanelList(draw = false) { list, container ->
            (container.context as Activity).setContentView(container)
            list.render()
            cardsIn(container).single().performLongClick()
            val shown = shownTexts(container.rootView)
            assertTrue("The card behind shows only the latest: $shown", "You: 5 min" in shown)
            assertTrue("$shown", "You: On my way\nYou: 5 min" in shown)
        }
    }

    private fun LockActivity.tapOn(text: String) {
        val v = views(window.decorView).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == text }
        val at = IntArray(2).also { v.getLocationInWindow(it) }
        tapAt(at[0] + v.width / 2f, at[1] + v.height / 2f)
    }

    private fun LockActivity.bigClock() = views(window.decorView).filterIsInstance<TextClock>().maxBy { it.textSize }

    private fun LockActivity.clockAlpha(): Float = bigClock().let { c ->
        generateSequence(c as View) { it.parent as? View }.fold(1f) { a, v -> a * v.alpha }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun tappingThePilesConversationStackOpensJustThatStackInPlace() {
        plain("Old news", 500, 1, "example.news")
        Prefs.markChecked(1000)
        plain("Meeting", 1500, 2, "example.calendar")
        chat("on my way", "see you at 5", from = 2000)
        withLockView { activity ->
            assertFalse("Folded, the stack shows only its latest", seen(activity.window.decorView).contains("on my way"))
            activity.tapOn("see you at 5")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            val shown = seen(activity.window.decorView)
            assertTrue("The stack opens into its messages", shown.contains("on my way") && shown.contains("see you at 5"))
            assertTrue("with the newest one's buttons", shown.contains("Mark as read"))
            assertTrue("The rest of New stays under it", shown.contains("Meeting"))
            assertFalse("and Earlier stays folded", shown.contains("Old news") || shown.contains("EARLIER"))
            assertEquals("The clock stays", 1f, activity.clockAlpha())
            assertFalse("Opening the card asks for no unlock", unlockAsked)

            activity.back()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertFalse("Back closes the card first", seen(activity.window.decorView).contains("on my way"))
            assertFalse(activity.isFinishing)
            activity.back()
            assertTrue(activity.isFinishing)
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun tappingThePilesCountUnfoldsTheWholeList() {
        val new = thirteenNew()
        chat("on my way", "see you at 5", from = 6000, id = 50)
        withLockView { activity ->
            activity.tapOn("${14 - 1 - activity.shownOf(new).size} more")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            val shown = seen(activity.window.decorView)
            assertTrue("New unfolds, then Earlier", shown.containsAll(new + "Old news"))
            assertFalse("The stack itself stays as it was", shown.contains("on my way"))
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aPileStackTooTallForTheRoomPushesTheClockUp() {
        Prefs.markChecked(1000)
        plain("Meeting", 1500, 2, "example.calendar")
        chat(*Array(10) { "message $it" }, from = 2000)
        withLockView { activity ->
            activity.tapOn("message 9")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            val shown = seen(activity.window.decorView)
            assertTrue("The stack is open", shown.contains("message 0"))
            assertFalse("The rest stays folded", shown.contains("Meeting"))
            assertTrue("The clock gives way", activity.clockAlpha() < 1f)
            assertTrue("The stack rests scrolled", activity.scroll().scrollY > 0)
        }
    }

    /** Where the big clock's top and bottom are on screen, after any move. */
    private fun LockActivity.clockSpan(): Pair<Int, Int> {
        val c = bigClock()
        val at = IntArray(2).also { c.getLocationOnScreen(it) }
        return at[1] to at[1] + c.height
    }

    private fun LockActivity.onScreenTop(text: String): Int {
        val v = views(window.decorView).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == text }
        return IntArray(2).also { v.getLocationOnScreen(it) }[1]
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun clockPositionAndSizeMoveAndGrowTheClockWhichRisesToClearThePile() {
        Prefs.markChecked(1000)
        plain("Meeting", 1500, 2, "example.calendar")
        chat(*Array(10) { "message $it" }, from = 2000)
        val (topAtTop, _) = withLockView { it.clockSpan() }
        Prefs.lockClockPosition = 100
        Prefs.lockClockSize = LockClock.SIZE_MAX
        withLockView { activity ->
            assertEquals("Clock size sets the clock's size in sp", activity.resources.displayMetrics.scaledDensity * LockClock.SIZE_MAX,
                activity.bigClock().textSize, 0.5f)
            val (top, bottom) = activity.clockSpan()
            assertTrue("Clock position rests it lower", top > topAtTop + activity.dp(200))
            assertTrue("and clear of the Pile", bottom < activity.onScreenTop("message 9"))
            assertEquals(1f, activity.clockAlpha())

            activity.tapOn("message 9")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            assertTrue("An opened stack too tall for the room still pushes it up", activity.clockAlpha() < 1f)
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun withNothingNewALoweredClockRestsJustAboveTheEarlierLine() {
        plain("Old news", 500, 1, "example.news")
        Prefs.markChecked(1000)
        Prefs.lockClockPosition = 100
        withLockView { activity ->
            val (_, bottom) = activity.clockSpan()
            val line = activity.onScreenTop("1 earlier")
            assertTrue("It goes all the way down", bottom > line - activity.dp(80))
            assertTrue("and stays clear of the line", bottom <= line - activity.dp(LockClock.CLEARANCE_DP) + 1)
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aLoweredClockGoesToTheTopWhileArtworkShows() {
        Prefs.markChecked(1000)
        plain("Lunch?", 4000, 2, "example.chat")
        val (topAtTop, _) = withLockView { it.clockSpan() }
        Prefs.lockClockPosition = 100
        song("Garden", playing = false)
        withLockView { activity ->
            assertNotNull(activity.bigArtwork())
            assertEquals("The artwork keeps its room", topAtTop, activity.clockSpan().first)
        }
    }

    private fun LockActivity.shownClocks() = views(window.decorView).filterIsInstance<TextClock>().filter { it.isShown }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun withTimeAndDateHiddenNoClockShowsAndThePileStaysAtTheBottom() {
        Prefs.markChecked(1000)
        plain("Lunch?", 4000, 2, "example.chat")
        val (pileAt, clockSpot) = withLockView { it.onScreenTop("Lunch?") to it.clockSpot() }
        Prefs.lockShowTime = false
        Prefs.lockShowDate = false
        withLockView { activity ->
            assertTrue("Neither the time nor the date shows", activity.shownClocks().isEmpty())
            assertEquals("The Pile rests where it did", pileAt, activity.onScreenTop("Lunch?"))
            activity.doubleTapAt(clockSpot.first, clockSpot.second)
            assertTrue("Where the clock was is empty space", activity.isDark())
            assertFalse(unlockAsked)
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun withOnlyTheDateHiddenTheTimeTakesItsPlaceAndWithOnlyTheTimeHiddenTheDateShows() {
        Prefs.markChecked(1000)
        plain("Lunch?", 4000, 2, "example.chat")
        val dateTop = withLockView { activity ->
            val date = activity.shownClocks().minBy { it.textSize }
            IntArray(2).also { date.getLocationOnScreen(it) }[1]
        }
        Prefs.lockShowDate = false
        withLockView { activity ->
            assertEquals("Only the time shows", 1, activity.shownClocks().size)
            assertEquals("at the top, where the date was", dateTop, activity.clockSpan().first)
        }
        Prefs.lockShowDate = true
        Prefs.lockShowTime = false
        withLockView { activity ->
            val shown = activity.shownClocks()
            assertEquals("Only the date shows", 1, shown.size)
            assertEquals(activity.resources.displayMetrics.scaledDensity * 18, shown.single().textSize, 0.5f)
        }
    }

    @GoodTest("a crash opening the Lock setups switcher")
    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun holdingTheClockOpensTheSetupsSwitcherAndTappingASetupPutsItInUse() {
        Prefs.markChecked(1000)
        plain("Lunch?", 4000, 2, "example.chat")
        // Setup 1 keeps the usual clock; setup 2, in use, has a big one.
        app.chronotif.LockSetups.add(context)
        Prefs.lockClockSize = 110
        withLockView { activity ->
            val sp = activity.resources.displayMetrics.scaledDensity
            assertEquals("Setup 2's clock", 110 * sp, activity.bigClock().textSize, 0.5f)
            val (x, y) = activity.clockSpot()
            val looper = shadowOf(Looper.getMainLooper())
            val down = SystemClock.uptimeMillis()
            activity.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
            looper.idleFor(Duration.ofMillis(android.view.ViewConfiguration.getLongPressTimeout() + 100L))
            activity.dispatchTouchEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0))
            looper.idle()
            val switcher = views(activity.window.decorView).filterIsInstance<app.chronotif.ui.LockSetupSwitcher>().singleOrNull()
            assertTrue("Holding the clock opens the switcher", switcher != null)
            assertFalse("and doesn't ask to unlock for the alarms", unlockAsked)
            fun page(name: String) = views(switcher!!).first { it.contentDescription?.toString() == name }
            assertTrue("The one in use is marked", views(switcher!!).any { it.contentDescription?.toString() == "Setup 2 · In use" })
            // A side page comes to the middle first, then a tap puts it in use.
            page("Setup 1").performClick()
            looper.idleFor(Duration.ofMillis(500))
            page("Setup 1").performClick()
            looper.idleFor(Duration.ofMillis(500))
            assertEquals(1, Prefs.lockSetup)
            assertEquals("Setup 1's clock shows at once", 76 * sp, activity.bigClock().textSize, 0.5f)
            assertTrue("The switcher closed", views(activity.window.decorView).none { it is app.chronotif.ui.LockSetupSwitcher })
            assertFalse(unlockAsked)
        }
    }

    private fun song(title: String, playing: Boolean, id: Int = 9): Entry {
        val art = android.graphics.Bitmap.createBitmap(300, 300, android.graphics.Bitmap.Config.ARGB_8888)
            .apply { eraseColor(0xFF2E7D32.toInt()) }
        val n = Notification.Builder(context, "media").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title).setContentText("Artist").setLargeIcon(art)
            .setStyle(Notification.MediaStyle()).setOngoing(playing).build()
        return post(n, 2500, id, "example.music")
    }

    /** The large artwork the lock-screen view draws over the list, if it shows. */
    private fun LockActivity.bigArtwork(): android.widget.ImageView? {
        val player = views(window.decorView).filterIsInstance<MediaPlayerView>().first()
        val art = player.artwork ?: return null
        return views(window.decorView).filterIsInstance<android.widget.ImageView>()
            .firstOrNull { it !== player.thumb && it.drawable === art && it.isShownInTree() }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aMediaPlayersArtworkRestsLargeAboveThePileAndShrinksIntoThePlayerAsItScrolls() {
        plain("Old news", 500, 1, "example.news")
        Prefs.markChecked(1000)
        plain("Lunch?", 4000, 2, "example.chat")
        song("Garden", playing = false)
        withLockView { activity ->
            val big = activity.bigArtwork()
            assertNotNull("The artwork rests large", big)
            assertTrue("bigger than the thumbnail", big!!.width > activity.dp(64) * 2)
            val shown = seen(activity.window.decorView)
            assertTrue("The player shows under it", shown.contains("Garden"))
            assertTrue("and New's Pile under the player", shown.contains("Lunch?"))
            assertFalse("Earlier stays folded", shown.contains("Old news"))
            // Behind everything, among the view's full-screen layers; a setup without its own picture draws nothing there.
            val root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
            val backdrop = (0 until root.childCount).map(root::getChildAt).filterIsInstance<android.widget.ImageView>()
                .single { it.drawable != null }
            assertEquals("A blurred copy stands in for the wallpaper", View.VISIBLE, backdrop.visibility)

            activity.scroll().scrollTo(0, 10_000)
            shadowOf(Looper.getMainLooper()).idle()
            assertNull("Scrolled open, the artwork is back in the player", activity.bigArtwork())
            assertEquals("The backdrop stays", View.VISIBLE, backdrop.visibility)
            assertTrue(seen(activity.window.decorView).contains("Old news"))

            activity.back()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertNotNull("Back brings it back", activity.bigArtwork())
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aPrivateLockScreenShowsNoLargeArtwork() {
        Prefs.lockHideContent = true
        plain("Lunch?", 4000, 2, "example.chat")
        song("Garden", playing = true)
        withLockView { activity ->
            assertNull(activity.bigArtwork())
            assertFalse(seen(activity.window.decorView).contains("Garden"))
        }
    }

    private fun LockActivity.closeButton(): View? =
        views(window.decorView).singleOrNull { it.contentDescription?.toString() == "Close player" && it.isShownInTree() }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aPausedPlayerHasItsCloseButtonUnderTheLockScreensLargeArtwork() {
        plain("Lunch?", 4000, 2, "example.chat")
        song("Garden", playing = false)
        withLockView { activity ->
            assertNotNull("The artwork rests large", activity.bigArtwork())
            assertNotNull(activity.closeButton())
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aPausedPlayerKeepsItsCloseButtonWhenTheLockScreenHidesContent() {
        Prefs.lockHideContent = true
        plain("Lunch?", 4000, 2, "example.chat")
        song("Garden", playing = false)
        withLockView { activity ->
            assertFalse(seen(activity.window.decorView).contains("Garden"))
            assertNotNull(activity.closeButton())
        }
    }

    @Test
    fun playingMediaBringsUpTheLockScreenViewButPausedMediaDoesNot() {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        Prefs.lockMode = Prefs.LOCK_WHEN_NEW
        song("Garden", playing = false)
        assertFalse(LockPolicy.shouldShow(context))
        song("Garden", playing = true)
        assertTrue(LockPolicy.shouldShow(context))
    }

    @Test
    fun newMessagesStackInNewAndOpenIntoOneCardEach() {
        post(notification(listOf("seen" to 900L)), 900)
        Prefs.markChecked(1000)
        post(notification(listOf("seen" to 900L, "Jiah" to 1100L, "Gawd damn" to 1200L)), 1200)
        withPanelList { _, container ->
            var shown = shownTexts(container)
            assertTrue("Collapsed to the latest, with a count", shown.containsAll(listOf("Gawd damn", "2")))
            assertFalse(shown.contains("Jiah"))

            views(container).filterIsInstance<app.chronotif.ui.StackView>().single { it.isShown || it.visibility == View.VISIBLE }
                .card.performClick()
            shown = shownTexts(container)
            assertTrue(shown.containsAll(listOf("Jiah", "Gawd damn", "Show less")))
            assertTrue("Newest first", shown.indexOf("Gawd damn") < shown.indexOf("Jiah"))
            assertTrue("The checked message sits in its own Earlier stack", shown.contains("seen"))
            assertTrue(shown.indexOf("Jiah") < shown.indexOf("seen"))
        }
    }

    @GoodTest("an open App stack closing when its newest card is cleared")
    @Test
    fun anOpenAppStackStaysOpenWhenItsNewestCardIsCleared() {
        val minute = 60_000L
        val base = 100 * minute
        post(mail("Leo Martin", "Lunch on Friday"), time = base - 3 * minute, id = 1, pkg = "example.mail")
        post(mail("Maya Chen", "Trip photos"), time = base - 2 * minute, id = 2, pkg = "example.mail")
        val newest = post(mail("Leo Martin", "Re: Lunch"), time = base - minute, id = 3, pkg = "example.mail")
        Prefs.markChecked(base + 1)
        withPanelList { list, container ->
            views(container).filterIsInstance<app.chronotif.ui.StackView>().single { it.isShownInTree() }.card.performClick()
            NotifStore.remove(newest.key, ranking)
            list.render()
            val shown = shownTexts(container)
            assertTrue(shown.toString(), shown.contains("Trip photos") && shown.contains("Lunch on Friday"))
            assertTrue(shown.contains("Show less"))
        }
    }

    @Test
    fun anOpenAppStackStaysOpenWhenItsOldestCardIsCleared() {
        val minute = 60_000L
        val base = 100 * minute
        val oldest = post(mail("Leo Martin", "Lunch on Friday"), time = base - 3 * minute, id = 1, pkg = "example.mail")
        post(mail("Maya Chen", "Trip photos"), time = base - 2 * minute, id = 2, pkg = "example.mail")
        post(mail("Leo Martin", "Re: Lunch"), time = base - minute, id = 3, pkg = "example.mail")
        Prefs.markChecked(base + 1)
        withPanelList { list, container ->
            views(container).filterIsInstance<app.chronotif.ui.StackView>().single { it.isShownInTree() }.card.performClick()
            NotifStore.remove(oldest.key, ranking)
            list.render()
            val shown = shownTexts(container)
            assertTrue(shown.toString(), shown.contains("Trip photos") && shown.contains("Re: Lunch") && shown.contains("Show less"))
        }
    }

    // The Held order (ADR 0068).

    private fun plain(title: String, text: String) = Notification.Builder(context, "updates")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(title).setContentText(text)
        .build()

    /** A chat with "first" at 900 and "second" at 1000, and another app's card at 950, all checked. */
    private fun chatAboveAnotherAppsCard(): Entry {
        val chat = post(notification(listOf("first" to 900L, "second" to 1000L)), 1000, id = 1)
        post(plain("Parcel update", "Out for delivery"), time = 950, id = 2, pkg = "example.shop")
        Prefs.markChecked(1100)
        return chat
    }

    private fun order(container: View, vararg texts: String): List<Int> = shownTexts(container).let { shown -> texts.map { shown.indexOf(it) } }

    @Test
    fun aClearedMessageLeavesItsChatWhereItWasWhileThePanelIsOpen() {
        val chat = chatAboveAnotherAppsCard()
        withPanelList { list, container ->
            assertTrue(order(container, "second", "Out for delivery").let { it[0] in 0 until it[1] })
            NotifStore.hideMessage(chat.key, idOf(chat, "second"))
            list.render()
            val (first, parcel) = order(container, "first", "Out for delivery")
            assertTrue(shownTexts(container).toString(), first in 0 until parcel)
        }
    }

    @Test
    fun theNextOpenSortsByTimeAgain() {
        val chat = chatAboveAnotherAppsCard()
        withPanelList { list, container ->
            NotifStore.hideMessage(chat.key, idOf(chat, "second"))
            list.render()
            list.resetUi()
            list.render()
            val (first, parcel) = order(container, "first", "Out for delivery")
            assertTrue(shownTexts(container).toString(), parcel in 0 until first)
        }
    }

    @Test
    fun withKeepTheOrderOffAClearSortsTheListAgain() {
        Prefs.keepOrder = false
        val chat = chatAboveAnotherAppsCard()
        withPanelList { list, container ->
            NotifStore.hideMessage(chat.key, idOf(chat, "second"))
            list.render()
            val (first, parcel) = order(container, "first", "Out for delivery")
            assertTrue(shownTexts(container).toString(), parcel in 0 until first)
        }
    }

    @Test
    fun aHeldAppStackOnlyLosesCards() {
        val minute = 60_000L
        val base = 100 * minute
        val newest = post(mail("Leo Martin", "Re: Lunch"), time = base - minute, id = 1, pkg = "example.mail")
        post(mail("Maya Chen", "Trip photos"), time = base - 20 * minute, id = 2, pkg = "example.mail")
        // 44 minutes before the newest: a stack of its own, but within 30 minutes of the second.
        post(mail("Leo Martin", "Lunch on Friday"), time = base - 45 * minute, id = 3, pkg = "example.mail")
        Prefs.markChecked(base + 1)
        withPanelList { list, container ->
            assertFalse(shownTexts(container).contains("Trip photos"))
            NotifStore.remove(newest.key, ranking)
            list.render()
            val shown = shownTexts(container)
            assertTrue("The second stands alone rather than taking in the third: $shown",
                shown.contains("Trip photos") && shown.contains("Lunch on Friday"))
        }
    }

    @Test
    fun newActivityStillGoesToTheTopWhileHeld() {
        post(notification(listOf("hello" to 1200L)), 1200, id = 1)
        post(plain("Parcel update", "Out for delivery"), time = 1300, id = 2, pkg = "example.shop")
        withPanelList { list, container ->
            assertTrue(order(container, "Out for delivery", "hello").let { it[0] in 0 until it[1] })
            post(notification(listOf("hello" to 1200L, "are you there?" to 1400L)), 1400, id = 1)
            list.render()
            val (chat, parcel) = order(container, "are you there?", "Out for delivery")
            assertTrue(shownTexts(container).toString(), chat in 0 until parcel)
        }
    }

    // Copy code (ADR 0096).

    /** Codes are found on their own lane, then shown from the main thread. */
    private fun settleCodes() {
        val read = java.util.concurrent.CountDownLatch(1)
        app.chronotif.ui.CopyCode.lane.run { read.countDown() }
        assertTrue(read.await(5, java.util.concurrent.TimeUnit.SECONDS))
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }

    private fun copyButtons(root: View) = views(root).filter { it.isShownInTree() && (it as? android.widget.TextView)?.text?.startsWith("Copy ") == true }

    @Test
    fun aNewCardCopiesItsCodeAndStays() {
        post(plain("Your sign-in code", "482 913"), time = 1000, pkg = "example.mail")
        post(plain("Parcelly", "Your parcel 48291357 is out for delivery"), time = 1100, id = 2, pkg = "example.parcel")
        withPanelList { _, container ->
            settleCodes()
            val button = copyButtons(container).single()
            assertEquals("Copy 482913", (button as android.widget.TextView).text.toString())
            button.performClick()
            val clip = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!
            assertEquals("482913", clip.getItemAt(0).text.toString())
            assertTrue(clip.description.extras.getBoolean("android.content.extra.IS_SENSITIVE"))
            assertEquals("The card stays", 2, NotifStore.visible().size)
        }
    }

    @Test
    fun anEarlierCardOffersItsCodeOnceOpened() {
        val e = post(plain("Northbank", "Your code is 482913"), time = 1000, pkg = "example.mail")
        Prefs.markChecked(2000)
        withPanelList { list, container ->
            settleCodes()
            assertTrue(copyButtons(container).isEmpty())
            list.onToggleExpand(e, e.key)
            settleCodes()
            assertEquals(1, copyButtons(container).size)
        }
    }

    @Test
    @Config(sdk = [30])
    fun belowAndroid13TheCopyIsMarkedSensitiveToo() {
        app.chronotif.ui.CopyCode.copy(context, "482913")
        val clip = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!
        assertTrue(clip.description.extras.getBoolean("android.content.extra.IS_SENSITIVE"))
    }

    @Test
    fun aHiddenCardHasNoCodeEvenWhenItsPublicVersionReadsLikeOne() {
        val e = post(plain("Northbank", "Your code is 482913").apply { publicVersion = plain("Northbank", "Your code is 551204") },
            pkg = "example.bank")
        fun codes(redact: Boolean): List<String?> {
            val got = mutableListOf<String?>()
            app.chronotif.ui.CopyCode.find(e, Content.of(context, e, redact)) { got += it }
            settleCodes()
            return got.filterNotNull()
        }
        assertEquals(emptyList<String>(), codes(redact = true))
        assertEquals(listOf("482913"), codes(redact = false))
    }

    @Test
    fun thePreviewCopiesTheCodeFromItsFirstButtonAndCloses() {
        post(plain("Northbank", "Your code is 482913"), pkg = "example.bank")
        withPanelList { _, container ->
            settleCodes()
            views(container).filterIsInstance<app.chronotif.ui.CardView>().single().performLongClick()
            settleCodes()
            fun preview() = views(container.rootView).filterIsInstance<app.chronotif.ui.CardPreview>().singleOrNull()
            val button = copyButtons(preview()!!).single() as android.widget.TextView
            assertEquals("Copy 482913", button.text.toString())
            assertEquals("Above the app's buttons, Snooze and Clear", 0, (button.parent as ViewGroup).indexOfChild(button))
            button.performClick()
            org.robolectric.shadows.ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
            val clip = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!
            assertEquals("482913", clip.getItemAt(0).text.toString())
            assertNull(preview())
            assertEquals("The card stays", 1, NotifStore.visible().size)
        }
    }

    @Test
    fun anUpdatedChatOffersItsNewCodeThenNoneOnceTheLatestMessageHasNone() {
        fun codes(container: View) = copyButtons(container).map { (it as android.widget.TextView).text.toString() }
        post(notification(listOf("Your code is 111222" to 1000L)), 1000)
        withPanelList { list, container ->
            settleCodes()
            assertEquals(listOf("Copy 111222"), codes(container))
            post(notification(listOf("Your code is 111222" to 1000L, "Your code is 482913" to 1100L)), 1100)
            list.render()
            settleCodes()
            assertEquals(listOf("Copy 482913"), codes(container))
            post(notification(listOf("Your code is 482913" to 1100L, "Did it work?" to 1200L)), 1200)
            list.render()
            settleCodes()
            assertEquals(emptyList<String>(), codes(container))
        }
    }

    @Test
    fun aCardReusedBeforeItsCodeIsFoundDoesNotShowIt() {
        val bank = post(plain("Northbank", "Your code is 640913"), id = 1, pkg = "example.bank")
        val parcel = post(plain("Parcelly", "Your parcel 48291357 is out for delivery"), id = 2, pkg = "example.parcel")
        withPanelList(draw = false) { list, container ->
            val v = app.chronotif.ui.CardView(container.context, list)
            container.addView(v)
            fun show(e: Entry) = v.bind(e, Content.of(context, e, false), app.chronotif.ui.CardView.Style.FULL,
                expanded = false, replyIndex = -1, today = app.chronotif.ui.Ui.Today())
            show(bank)
            show(parcel)
            settleCodes()
            assertTrue(copyButtons(v).isEmpty())
            show(bank)
            assertEquals("Known by now, so it shows at once", 1, copyButtons(v).size)
        }
    }

    @Test
    fun onTheLockScreenARestingCardCopiesItsCodeAtOneTapWithoutOpeningOrUnlocking() {
        post(plain("Northbank", "Your code is 771204"), time = 4000, pkg = "example.bank")
        withLockView { activity ->
            settleCodes()
            org.robolectric.shadows.ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS)
            val button = copyButtons(activity.window.decorView).single()
            val at = IntArray(2).also(button::getLocationInWindow)
            val top = button.top
            activity.tapAt(at[0] + button.width / 2f, at[1] + button.height / 2f)
            val clip = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip
            assertEquals("771204", clip?.getItemAt(0)?.text?.toString())
            assertEquals("Copied", (button as android.widget.TextView).text.toString())
            org.robolectric.shadows.ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals("The card didn't open", top, copyButtons(activity.window.decorView).single().top)
            assertFalse(unlockAsked)
        }
    }

    // Swipe actions (ADR 0069).

    /**
     * What swipes asked of Android: cleared keys, buttons pressed (key to semantic action), snoozes
     * (key to until). Reading any of it ends the time to undo it.
     */
    private class Swipes {
        val cleared = ArrayList<String>()
            get() = done(field)
        val pressed = ArrayList<Pair<String, Int>>()
            get() = done(field)
        val snoozed = ArrayList<Pair<String, Long>>()
            get() = done(field)
        val titles = ArrayList<String>()
            get() = done(field)
        private fun <T> done(list: T): T = list.also { UndoClear.finish() }
        /** The titles of the buttons pressed, then "cleared" for each card cleared: buttons without a semantic action are told apart by title. */
        val did get() = titles + cleared.map { "cleared" }
    }

    private fun <T> withSwipingPanelList(draw: Boolean = true, block: (NotifList, LinearLayout, Swipes) -> T): T {
        val got = Swipes()
        val source = object : CardSource by CardSource.Real {
            override fun dismissAll(entries: List<Entry>) { got.cleared.addAll(entries.map { it.key }) }
            override fun action(context: Context, e: Entry, a: Notification.Action): Boolean {
                got.pressed += e.key to a.semanticAction
                got.titles += a.title.toString()
                return false
            }
            override fun snooze(e: Entry, until: Long) { got.snoozed += e.key to until }
        }
        return withPanelList(draw, source) { list, container -> block(list, container, got) }
    }

    private fun mailWithButtons(subject: String, markRead: Boolean = true, archive: Boolean = true): Notification {
        fun button(title: String, semantic: Int) = Notification.Action.Builder(null, title,
            android.app.PendingIntent.getBroadcast(context, title.hashCode(), android.content.Intent("example.$title"), android.app.PendingIntent.FLAG_IMMUTABLE))
            .setSemanticAction(semantic).build()
        return Notification.Builder(context, "mail")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Maya Chen").setContentText(subject)
            .apply {
                if (markRead) addAction(button("Mark as read", Notification.Action.SEMANTIC_ACTION_MARK_AS_READ))
                if (archive) addAction(button("Archive", Notification.Action.SEMANTIC_ACTION_ARCHIVE))
            }
            .build()
    }

    private fun cardShowing(container: View, text: String) =
        views(container).filterIsInstance<app.chronotif.ui.CardView>().first { card -> texts(card).contains(text) }

    @Test
    fun withSwipeActionsOffASwipeEitherWayClears() {
        val e = post(mailWithButtons("Trip photos"), pkg = "example.mail")
        withSwipingPanelList { _, container, got ->
            val card = cardShowing(container, "Trip photos")
            assertNull(card.swipePlan(1).band)
            card.swipePlan(1).run()
            card.swipePlan(-1).run()
            assertEquals(listOf(e.key, e.key), got.cleared)
            assertTrue(got.pressed.isEmpty())
        }
    }

    @Test
    fun aSwipeSetToMarkAsReadPressesTheAppsButton() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        Prefs.swipeLeft = app.chronotif.core.SwipeAction.ARCHIVE
        val e = post(mailWithButtons("Trip photos"), pkg = "example.mail")
        withSwipingPanelList { _, container, got ->
            val card = cardShowing(container, "Trip photos")
            assertEquals("Mark as read", card.swipePlan(1).band?.label)
            assertEquals("Archive", card.swipePlan(-1).band?.label)
            card.swipePlan(1).run()
            card.swipePlan(-1).run()
            assertEquals(listOf(e.key to Notification.Action.SEMANTIC_ACTION_MARK_AS_READ,
                e.key to Notification.Action.SEMANTIC_ACTION_ARCHIVE), got.pressed)
            assertTrue(got.cleared.isEmpty())
        }
    }

    /** A one-message chat shaped like WhatsApp's: MessagingStyle, a tagged Mark as read button, its own notification per chat. */
    private fun whatsAppChat(from: String, text: String, time: Long, id: Int, then: Pair<String, Long>? = null): Entry {
        val person = Person.Builder().setName(from).setKey(from).build()
        val style = Notification.MessagingStyle(me).addMessage(text, time, person)
        then?.let { (more, at) -> style.addMessage(more, at, person) }
        val read = android.app.PendingIntent.getBroadcast(context, id, Intent("example.read.$id"), android.app.PendingIntent.FLAG_IMMUTABLE)
        return post(Notification.Builder(context, "messages")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setGroup("chats")
            .setStyle(style)
            .addAction(Notification.Action.Builder(null, "Mark as read", read)
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build())
            .build(), time = then?.second ?: time, id = id, pkg = "example.whatsapp")
    }

    /** In the list now, taking room: a card's view that is still a child of [container]. */
    private fun cardsIn(container: LinearLayout) =
        (0 until container.childCount).map { container.getChildAt(it) }.filterIsInstance<app.chronotif.ui.CardView>()

    /** A finger swiping [card] most of its width to the right and letting go: it slides off, then its action runs. */
    private fun swipeRight(card: app.chronotif.ui.CardView) {
        measure(card, 1000)
        fun touch(action: Int, x: Float) = card.swipe.onTouch(card, MotionEvent.obtain(0, 0, action, x, 50f, 0))
        touch(MotionEvent.ACTION_DOWN, 100f)
        touch(MotionEvent.ACTION_MOVE, 700f)
        touch(MotionEvent.ACTION_UP, 700f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
    }

    @GoodTest("an empty gap left where a swiped chat was")
    @Test
    fun aChatSwipedToMarkAsReadLeavesNoGapWhileTheAppIsSlowToTakeItAway() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        val lunch = whatsAppChat("Maya Chen", "Lunch at 1?", time = 1000, id = 1)
        whatsAppChat("Leo Martin", "Running late", time = 2000, id = 2)
        whatsAppChat("Ana Ruiz", "See you there", time = 3000, id = 3)
        Prefs.markChecked(5000)
        withSwipingPanelList { list, container, got ->
            views(container).filterIsInstance<app.chronotif.ui.StackView>().single().card.performClick()
            assertEquals("The open stack shows each chat", 3, cardsIn(container).size)
            swipeRight(cardShowing(container, "Lunch at 1?"))
            assertEquals(listOf(lunch.key to Notification.Action.SEMANTIC_ACTION_MARK_AS_READ), got.pressed)
            // WhatsApp takes a few seconds to cancel the chat; until then its card takes no room.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2500))
            list.render()
            assertFalse("No room held for the swiped chat", cardsIn(container).any { "Lunch at 1?" in texts(it) })
            assertEquals(2, cardsIn(container).size)
            NotifStore.remove(lunch.key, ranking)
            list.render()
            assertEquals(2, cardsIn(container).size)
        }
    }

    @GoodTest("a swiped chat its app left up never coming back")
    @Test
    fun aChatTheAppLeavesUpAfterMarkAsReadComesBackInPlace() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        whatsAppChat("Maya Chen", "Lunch at 1?", time = 1000, id = 1)
        whatsAppChat("Leo Martin", "Running late", time = 2000, id = 2)
        Prefs.markChecked(5000)
        withSwipingPanelList { list, container, _ ->
            views(container).filterIsInstance<app.chronotif.ui.StackView>().single().card.performClick()
            swipeRight(cardShowing(container, "Lunch at 1?"))
            assertFalse(cardsIn(container).any { "Lunch at 1?" in texts(it) })
            UndoClear.finish()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(NotifStore.CONFIRMATION_MS + 100))
            // What the store's update draws.
            list.render()
            val back = cardsIn(container).singleOrNull { "Lunch at 1?" in texts(it) }
            assertNotNull("Shown again: ${shownTexts(container)}", back)
            assertEquals("Not left off the side", 0f, back!!.translationX)
            val shown = shownTexts(container)
            assertTrue("Back where it was, in the open stack under Leo: $shown",
                shown.indexOf("Show less") in 0 until shown.indexOf("Running late") &&
                    shown.indexOf("Running late") < shown.indexOf("Lunch at 1?"))
        }
    }

    @Test
    fun aNewMessageInAChatSwipedToMarkAsReadShowsAtOnce() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        val lunch = whatsAppChat("Maya Chen", "Lunch at 1?", time = 1000, id = 1)
        whatsAppChat("Leo Martin", "Running late", time = 2000, id = 2)
        withSwipingPanelList { list, container, _ ->
            swipeRight(cardShowing(container, "Lunch at 1?"))
            assertFalse("Lunch at 1?" in shownTexts(container))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            // Maya writes again before WhatsApp has taken the read chat away.
            whatsAppChat("Maya Chen", "Lunch at 1?", time = 1000, id = 1, then = "Or 2?" to 4000L)
            list.render()
            assertTrue(shownTexts(container).toString(), "Or 2?" in shownTexts(container))
            assertTrue(NotifStore.visible().any { it.key == lunch.key })
            assertEquals(2, NotifStore.newCount())
        }
    }

    @Test
    fun aCardSwipedAwayStaysGoneWhenItsAppPostsItAgainWithNothingNew() {
        fun upload(percent: Int, text: String = "Uploading report.pdf") = post(Notification.Builder(context, "files")
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Files").setContentText(text)
            .setProgress(100, percent, false).setOnlyAlertOnce(true).build(), time = 1000, id = 1, pkg = "example.files")
        upload(10)
        post(notification(listOf("Running late" to 2000L)), time = 2000, id = 2)
        withSwipingPanelList { list, container, _ ->
            swipeRight(cardShowing(container, "Uploading report.pdf"))
            // The app reports its progress before Android has taken the card away.
            upload(50)
            list.render()
            assertFalse(shownTexts(container).toString(), "Uploading report.pdf" in shownTexts(container))
            upload(100, "report.pdf uploaded")
            list.render()
            assertTrue("Other words are news", "report.pdf uploaded" in shownTexts(container))
        }
    }

    @Test
    fun aChatPostedAgainWithoutItsReadMessageStaysGone() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        whatsAppChat("Maya Chen", "Lunch at 1?", time = 1000, id = 1, then = "Or 2?" to 3000L)
        whatsAppChat("Leo Martin", "Running late", time = 2000, id = 2)
        withSwipingPanelList { list, container, _ ->
            swipeRight(cardShowing(container, "Or 2?"))
            // WhatsApp drops the message just read and posts the chat again with what's left.
            whatsAppChat("Maya Chen", "Lunch at 1?", time = 1000, id = 1)
            list.render()
            assertFalse(shownTexts(container).toString(), "Lunch at 1?" in shownTexts(container))
            assertEquals(1, NotifStore.newCount())
        }
    }

    @Test
    fun aChatSwipedAwayLeavesTheCountsAtOnce() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        val maya = whatsAppChat("Maya Chen", "Lunch at 1?", time = 1000, id = 1)
        whatsAppChat("Leo Martin", "Running late", time = 2000, id = 2)
        withSwipingPanelList { _, container, _ ->
            assertEquals(2, NotifStore.newCount())
            swipeRight(cardShowing(container, "Lunch at 1?"))
            assertEquals("The Panel shows one New card", listOf("Running late"),
                listOf("Lunch at 1?", "Running late").filter { it in shownTexts(container) })
            assertEquals("The edge handle, the tile and the lock-screen view count one", 1, NotifStore.newCount())
            assertEquals(1, NotifStore.handleCounts(withPending = true).pending)
            assertNotNull("Android still has it", NotifStore.get(maya.key))
        }
    }

    @Test
    fun aKeptPanelShowsAChatTheAppLeftUpOnceItsTimeIsUpAndARebuiltOneStillHidesItUntilThen() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        whatsAppChat("Maya Chen", "Lunch at 1?", time = 1000, id = 1)
        whatsAppChat("Leo Martin", "Running late", time = 2000, id = 2)
        withSwipingPanelList { list, container, _ ->
            swipeRight(cardShowing(container, "Lunch at 1?"))
            UndoClear.finish()
            // Closed, then a new Panel built while the app is still at it.
            withLockList { _, other ->
                assertFalse("Lunch at 1?" in shownTexts(other))
            }
            // The kept Panel opens again after the wait, with no timer of its own to have run.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(NotifStore.CONFIRMATION_MS + 100))
            list.resetUi()
            list.render()
            assertTrue("Lunch at 1?" in shownTexts(container))
        }
    }

    @Test
    fun aCardWithoutTheAppsButtonIsClearedAndItsBandSaysSo() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        val e = post(mailWithButtons("Trip photos", markRead = false), pkg = "example.mail")
        withSwipingPanelList { _, container, got ->
            val card = cardShowing(container, "Trip photos")
            assertEquals("Clear", card.swipePlan(1).band?.label)
            card.swipePlan(1).run()
            assertEquals(listOf(e.key), got.cleared)
            assertTrue(got.pressed.isEmpty())
        }
    }

    /** A mail with [titles] as untagged buttons, as Gmail builds them (ADR 0072). */
    private fun untaggedMail(subject: String, vararg titles: String) = Notification.Builder(context, "mail")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Maya Chen").setContentText(subject)
        .apply {
            for (title in titles) addAction(Notification.Action.Builder(null, title, android.app.PendingIntent.getBroadcast(
                context, title.hashCode(), android.content.Intent("example.$title"), android.app.PendingIntent.FLAG_IMMUTABLE)).build())
        }
        .build()

    /** What the swipe's band says, and what the swipe then did. */
    private fun swipeUntagged(subject: String, side: Int): Pair<String?, List<String>> = withSwipingPanelList { _, container, got ->
        val plan = cardShowing(container, subject).swipePlan(side)
        plan.run()
        UndoClear.finish()
        // The card stays hidden while the app is at it; the next swipe finds it back.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(NotifStore.CONFIRMATION_MS + 100))
        plan.band?.label to got.did
    }

    private val gmail = "com.google.android.gm"
    private val gmailTitles = app.chronotif.core.ButtonTitles(
        setOf("Mark as read", "Als gelesen markieren"), setOf("Archive", "Archivieren"))

    @Test
    fun aSwipeFindsGmailsUntaggedButtonsByTheirOwnTitles() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        Prefs.swipeLeft = app.chronotif.core.SwipeAction.ARCHIVE
        withButtonTitles({ gmailTitles }) {
            val e = post(untaggedMail("Trip photos", "Archivieren", "Als gelesen markieren", "Antworten"), id = 1, pkg = gmail)
            AppButtons.warm(context, listOf(e))
            settleButtons()
            assertEquals("Mark as read" to listOf("Als gelesen markieren"), swipeUntagged("Trip photos", 1))
            assertEquals("Archive" to listOf("Archivieren"), swipeUntagged("Trip photos", -1))
            // Gmail set to Delete offers no Archive: the card is cleared, and Delete is never pressed.
            post(untaggedMail("Lunch on Friday", "Löschen", "Als gelesen markieren"), id = 1, pkg = gmail)
            assertEquals("Clear" to listOf("cleared"), swipeUntagged("Lunch on Friday", -1))
        }
    }

    @Test
    fun aButtonTaggedDeleteIsNotPressedForItsTitle() {
        Prefs.swipeActions = true
        Prefs.swipeLeft = app.chronotif.core.SwipeAction.ARCHIVE
        withButtonTitles({ gmailTitles }) {
            val n = untaggedMail("Trip photos", "Mark as read")
            n.actions = arrayOf(Notification.Action.Builder(null, "Archive", null)
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_DELETE).build()) + n.actions
            AppButtons.warm(context, listOf(post(n, pkg = gmail)))
            settleButtons()
            assertEquals("Clear" to listOf("cleared"), swipeUntagged("Trip photos", -1))
        }
    }

    @Test
    fun aCollapsedGmailStackArchivesEachMailThatOffersItAndClearsTheRest() {
        Prefs.swipeActions = true
        Prefs.swipeLeft = app.chronotif.core.SwipeAction.ARCHIVE
        val minute = 60_000L
        val base = 100 * minute
        withButtonTitles({ gmailTitles }) {
            val offers = post(mailAsGmail(), time = base - minute, id = 1, pkg = gmail)
            val deletes = post(untaggedMail("Lunch on Friday", "Delete", "Mark as read", "Reply"), time = base - 2 * minute, id = 2, pkg = gmail)
            AppButtons.warm(context, listOf(offers))
            settleButtons()
            Prefs.markChecked(base + 1)
            withSwipingPanelList { _, container, got ->
                val stack = views(container).filterIsInstance<app.chronotif.ui.StackView>().single { it.isShownInTree() }
                val plan = stack.card.swipePlan(-1)
                assertEquals("Archive", plan.band?.label)
                plan.run()
                assertEquals(listOf(offers.key), got.pressed.map { it.first })
                assertEquals(listOf(deletes.key), got.cleared)
            }
        }
    }

    @Test
    fun aCardWhoseButtonWentDuringTheDragComesStraightBack() {
        Prefs.swipeActions = true
        Prefs.swipeLeft = app.chronotif.core.SwipeAction.ARCHIVE
        withButtonTitles({ gmailTitles }) {
            AppButtons.warm(context, listOf(post(mailAsGmail(), pkg = gmail)))
            settleButtons()
            withSwipingPanelList { _, container, got ->
                val plan = cardShowing(container, "Trip photos").swipePlan(-1)
                assertEquals("Archive", plan.band?.label)
                post(untaggedMail("Trip photos", "Delete", "Mark as read", "Reply"), pkg = gmail)
                plan.run()
                assertTrue("The card is there without waiting", shownTexts(container).contains("Trip photos"))
                assertTrue(got.pressed.isEmpty() && got.cleared.isEmpty())
            }
        }
    }

    @Test
    fun titlesThatLoadDuringADragCountFromTheNextOne() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        for (late in listOf(true, false)) {
            var titles: app.chronotif.core.ButtonTitles? = gmailTitles
            withButtonTitles({ titles }) {
                val e = post(mailAsGmail(), pkg = gmail)
                // Drawing starts the read. What it finds only lands once the main thread is let run.
                withSwipingPanelList { _, container, got ->
                    if (!late) settleButtons()
                    val card = cardShowing(container, "Trip photos")
                    measure(card, 1000)
                    fun touch(action: Int, x: Float) =
                        card.swipe.onTouch(card, MotionEvent.obtain(0, 0, action, x, 50f, 0))
                    touch(MotionEvent.ACTION_DOWN, 100f)
                    touch(MotionEvent.ACTION_MOVE, 400f)
                    val band = if (late) "Clear" else "Mark as read"
                    assertEquals(band, card.swipe.current?.label)
                    // The titles come in, or go as the app updates, with the finger still down.
                    if (late) settleButtons() else {
                        titles = null
                        AppButtons.packageChanged(e.pkg)
                    }
                    touch(MotionEvent.ACTION_MOVE, 800f)
                    assertEquals("The band holds for the whole drag", band, card.swipe.current?.label)
                    touch(MotionEvent.ACTION_UP, 800f)
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
                    assertEquals("What the band said is what happens", listOf(if (late) "cleared" else "Mark as read"), got.did)
                    assertEquals("The next drag goes by what is known now", if (late) "Mark as read" else "Clear", card.swipePlan(1).band?.label)
                    // The next round's mail is a fresh one, not this one posted again.
                    NotifStore.remove(e.key, ranking)
                }
            }
        }
    }

    @Test
    fun drawingTheListDuringADragKeepsTheBand() {
        Prefs.swipeActions = true
        post(mailWithButtons("Trip photos"), pkg = "example.mail")
        withSwipingPanelList { _, container, _ ->
            val card = cardShowing(container, "Trip photos")
            measure(card, 1000)
            fun touch(action: Int, x: Float) = card.swipe.onTouch(card, MotionEvent.obtain(0, 0, action, x, 50f, 0))
            touch(MotionEvent.ACTION_DOWN, 100f)
            touch(MotionEvent.ACTION_MOVE, 400f)
            assertTrue(card.swipe.showsBand)
            card.swipe.reset(card)
            assertTrue(card.swipe.showsBand)
            touch(MotionEvent.ACTION_CANCEL, 400f)
            card.swipe.reset(card)
            assertFalse(card.swipe.showsBand)
        }
    }

    /** What is drawn over [container]'s cards: a swipe's band, or one left behind. */
    private fun bandsOver(container: LinearLayout): Int {
        val group = ReflectionHelpers.callInstanceMethod<View>(container.overlay, "getOverlayView")
        return ReflectionHelpers.getField<List<*>?>(group, "mDrawables")?.size ?: 0
    }

    @GoodTest("a grey \"Clear\" card that stayed in the Panel, answering nothing, until Chronotif was force-stopped")
    @Test
    fun aCardGoneDuringItsSwipeTakesTheBandWithIt() {
        Prefs.swipeActions = true
        for (released in listOf(false, true)) {
            val e = post(mailWithButtons("Trip photos"), pkg = "example.mail")
            withSwipingPanelList { list, container, _ ->
                // In a window, so a card taken out of the list is told it left.
                (container.context as Activity).setContentView(container)
                val card = cardShowing(container, "Trip photos")
                measure(card, 1000)
                fun touch(action: Int, x: Float) = card.swipe.onTouch(card, MotionEvent.obtain(0, 0, action, x, 50f, 0))
                touch(MotionEvent.ACTION_DOWN, 100f)
                touch(MotionEvent.ACTION_MOVE, 400f)
                assertEquals(1, bandsOver(container))
                if (released) touch(MotionEvent.ACTION_UP, 800f)
                // Its app took it away, as Gmail does with "Marked as read".
                NotifStore.remove(e.key, ranking)
                list.render()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
                assertEquals("released: $released", 0, bandsOver(container))
            }
        }
    }

    private fun mailAsGmail() = untaggedMail("Trip photos", "Archive", "Mark as read", "Reply")

    /** What Gmail posts in place of a mail once its Mark as read, Archive or Delete is pressed (ADR 0080). */
    private fun confirmation(title: String) = Notification.Builder(context, "mail")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(title)
        .addAction(Notification.Action.Builder(null, "Undo", android.app.PendingIntent.getBroadcast(
            context, 0, android.content.Intent("example.undo"), android.app.PendingIntent.FLAG_IMMUTABLE)).build())
        .build()

    @Test
    fun theAppsRepostAfterASwipePressedItsButtonStaysHiddenUntilItGoes() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        Prefs.lockMode = Prefs.LOCK_WHEN_NEW
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        val mail = post(mailWithButtons("Trip photos"), time = 1000, pkg = "example.mail")
        withLockList { list, container ->
            cardShowing(container, "Trip photos").swipePlan(1).run()
            UndoClear.finish()
            post(confirmation("Marked as read"), time = 2000, pkg = "example.mail")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            list.render()
            assertFalse("Marked as read" in shownTexts(container))
            assertTrue(NotifStore.visible().isEmpty())
            val counts = NotifStore.handleCounts(withPending = true)
            assertEquals("Nothing for the edge handle to count", 0 to 0, counts.new to counts.pending)
            assertFalse("Nothing wakes the lock-screen view", LockPolicy.shouldShow(context))
            assertFalse("Not an app Search suggests for it", Prefs.lastNotified.getValue(mail.appId) >= 2000)
        }
    }

    @GoodTest("a stuck flag in NotifStore that stopped the list being told of changes")
    @Test
    fun aRepostOfTheMailItselfShowsAgainAfterTenSeconds() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        val mail = post(mailWithButtons("Trip photos"), time = 1000, pkg = "example.mail")
        var told = 0
        val listener = { told++; Unit }
        NotifStore.addListener(listener)
        try {
            withLockList { _, container ->
                cardShowing(container, "Trip photos").swipePlan(1).run()
                UndoClear.finish()
                post(mailWithButtons("Trip photos"), time = 2000, pkg = "example.mail")
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9))
                assertTrue(NotifStore.visible().isEmpty())
                val before = told
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
                assertTrue("The list is told to draw it", told > before)
                assertEquals(listOf(mail.key), NotifStore.visible().map { it.key })
            }
        } finally {
            NotifStore.removeListener(listener)
        }
    }

    @Test
    fun aConfirmationPostedAfterTheAppCancelledTheCardIsHiddenToo() {
        val mail = post(mailWithButtons("Trip photos"), time = 1000, pkg = "example.mail")
        NotifStore.pressed(mail.key)
        NotifStore.remove(mail.key, null)
        post(confirmation("Archived"), time = 2000, pkg = "example.mail")
        assertTrue(NotifStore.visible().isEmpty())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
        assertEquals(1, NotifStore.visible().size)
    }

    @Test
    fun aSecondPressStartsTheTenSecondsAgain() {
        val mail = post(mailWithButtons("Trip photos"), time = 1000, pkg = "example.mail")
        NotifStore.pressed(mail.key)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        NotifStore.pressed(mail.key)
        post(confirmation("Marked as read"), time = 2000, pkg = "example.mail")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertTrue("The first press's time is up, the second's isn't", NotifStore.visible().isEmpty())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertEquals(1, NotifStore.visible().size)
    }

    @Test
    fun aNewMessageAfterMarkAsReadIsNoConfirmation() {
        // A chat app that leaves the notification up after Mark as read, then a reply arrives.
        fun chat(vararg messages: Pair<String, Long>) = Notification.Builder(context, "messages")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setStyle(Notification.MessagingStyle(me).also { style -> messages.forEach { (t, at) -> style.addMessage(t, at, sender) } })
            .addAction(Notification.Action.Builder(null, "Mark as read", android.app.PendingIntent.getBroadcast(
                context, 1, android.content.Intent("example.read"), android.app.PendingIntent.FLAG_IMMUTABLE))
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build())
            .build()
        val e = post(chat("Lunch at 1?" to 1000L), time = 1000, pkg = "example.chat")
        withLockList { list, _ ->
            list.onAction(e, e.key, 0)
            post(chat("Lunch at 1?" to 1000L), time = 1500, pkg = "example.chat")
            assertTrue("The same message again is the app's repost", NotifStore.visible().isEmpty())
            post(chat("Lunch at 1?" to 1000L, "Or 2?" to 3000L), time = 3000, pkg = "example.chat")
            assertEquals(listOf(e.key), NotifStore.visible().map { it.key })
            assertEquals(1, NotifStore.newCount())
        }
    }

    @Test
    fun aChatLeftWithOnlyOlderMessagesAfterItsMarkAsReadButtonStaysHidden() {
        fun chat(vararg messages: Pair<String, Long>) = Notification.Builder(context, "messages")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setStyle(Notification.MessagingStyle(me).also { style -> messages.forEach { (t, at) -> style.addMessage(t, at, sender) } })
            .build()
        val e = post(chat("Lunch at 1?" to 1000L, "Or 2?" to 3000L), time = 3000, pkg = "example.chat")
        NotifStore.pressed(e.key)
        post(chat("Lunch at 1?" to 1000L), time = 3500, pkg = "example.chat")
        assertTrue(NotifStore.visible().isEmpty())
        post(chat("Lunch at 1?" to 1000L, "Never mind" to 4000L), time = 4000, pkg = "example.chat")
        assertEquals("A new message shows", 1, NotifStore.visible().size)
    }

    @Test
    fun settingTheClockBackKeepsNewWorking() {
        val now = System.currentTimeMillis()
        // Stamped and checked by a clock that ran a day ahead.
        @Suppress("DEPRECATION")
        val ahead = StatusBarNotification("example.mail", "example.mail", 1, null, 1000, 0, 0,
            notification("seen"), Process.myUserHandle(), now + 86_400_000)
        context.getSharedPreferences(Prefs.STATE_FILE, Context.MODE_PRIVATE).edit().putLong("last_check", now + 86_400_000).commit()
        NotifStore.connect(arrayOf(ahead), ranking)
        assertEquals("What was checked stays checked", 0, NotifStore.newCount())
        plain("later", System.currentTimeMillis() + 1000, 2, "example.chat")
        assertEquals(1, NotifStore.newCount())
    }

    @Test
    fun cardsStampedAheadOfTheClockKeepTheirSideOfTheLastCheck() {
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        @Suppress("DEPRECATION")
        fun ahead(id: Int, time: Long) = StatusBarNotification("example.mail", "example.mail", id, null, 1000, 0, 0,
            plain("mail $id", ""), Process.myUserHandle(), time)
        val state = context.getSharedPreferences(Prefs.STATE_FILE, Context.MODE_PRIVATE)
        state.edit().putLong("last_check", now + hour).commit()
        NotifStore.connect(arrayOf(ahead(1, now + hour / 2), ahead(2, now + 2 * hour)), ranking)
        assertEquals("Only the one that came after the check is New", 1, NotifStore.newCount())

        // Checked before the clock was put right, with a card stamped later than now.
        state.edit().putLong("last_check", now - hour).commit()
        post(plain("late", ""), time = now + hour, pkg = "example.chat")
        assertTrue(NotifStore.aheadOfClock())
        NotifStore.connect(arrayOf(ahead(3, now + hour)), ranking)
        assertFalse(NotifStore.aheadOfClock())
        assertEquals(1, NotifStore.newCount())
        Thread.sleep(2)
        Prefs.markChecked(System.currentTimeMillis())
        assertEquals("A check still checks it", 0, NotifStore.newCount())
    }

    @Test
    fun anAppMadePriorityByAClockThatRanAheadStillShowsWhatArrives() {
        val now = System.currentTimeMillis()
        val e = plain("before", now - 1000, 1, "example.chat")
        Prefs.setAppLevel(e.appId, Level.QUIET, now)
        Prefs.setAppLevel(e.appId, Level.PRIORITY, now + 86_400_000)
        assertTrue(NotifStore.aheadOfClock())
        NotifStore.connect(emptyArray(), ranking)
        assertEquals(Level.PRIORITY, Prefs.appLevel(e.appId).level)
        plain("after", System.currentTimeMillis() + 1000, 2, "example.chat")
        assertEquals(1, NotifStore.newCount())
    }

    @Test
    fun aConnectionThatCantReadTheNotificationsKeepsPinsAndOpenTimes() {
        val e = plain("kept", 1000, 1, "example.chat")
        Prefs.pin(e.key, Prefs.PIN_FOREVER)
        Prefs.markOpened(e.key, 77)
        NotifStore.connect(null, ranking)
        assertEquals(Prefs.PIN_FOREVER, Prefs.pinnedUntil(e.key))
        assertEquals(77L, Prefs.openedAt(e.key))
        NotifStore.connect(emptyArray(), ranking)
        assertEquals("Gone once Android says so", 0L, Prefs.pinnedUntil(e.key))
    }

    @Test
    fun aRepostWithoutAPressShowsAsBefore() {
        post(mailWithButtons("Trip photos"), time = 1000, pkg = "example.mail")
        post(confirmation("Marked as read"), time = 2000, pkg = "example.mail")
        assertEquals(1, NotifStore.visible().size)
        assertEquals(1, NotifStore.newCount())
    }

    @Test
    fun gmailsOwnDeleteButtonOnTheCardHidesItsConfirmationToo() {
        withButtonTitles({ app.chronotif.core.ButtonTitles(gmailTitles.markRead, gmailTitles.archive, null, setOf("Delete")) }) {
            val mail = post(untaggedMail("Lunch on Friday", "Delete", "Mark as read", "Reply"), time = 1000, pkg = gmail)
            withLockList { list, container ->
                // Opening the card shows its buttons, and reads Gmail's titles for them.
                list.onToggleExpand(mail, mail.key)
                settleButtons()
                list.onAction(mail, mail.key, 0)
                post(confirmation("Deleted"), time = 2000, pkg = gmail)
                assertTrue(NotifStore.visible().isEmpty())
                // Reply isn't a button that takes the card away.
                val other = post(untaggedMail("Trip photos", "Delete", "Mark as read", "Reply"), time = 3000, id = 2, pkg = gmail)
                list.onAction(other, other.key, 2)
                post(untaggedMail("Trip photos, again", "Delete", "Mark as read", "Reply"), time = 4000, id = 2, pkg = gmail)
                assertEquals(listOf(other.key), NotifStore.visible().map { it.key })
            }
        }
    }

    @Test
    fun anUnlistedAppsUntaggedButtonIsNotGuessedAt() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        post(untaggedMail("Trip photos", "Mark as read"), pkg = "example.mail")
        assertEquals("Clear" to listOf("cleared"), swipeUntagged("Trip photos", 1))
    }

    @Test
    fun aSwipeSetToSnoozeSnoozesForTheSnoozeLength() {
        Prefs.swipeActions = true
        Prefs.swipeLeft = app.chronotif.core.SwipeAction.SNOOZE
        Prefs.swipeSnooze = app.chronotif.core.SnoozeFor.HOURS_3
        val e = post(mailWithButtons("Trip photos"), pkg = "example.mail")
        withSwipingPanelList { _, container, got ->
            val card = cardShowing(container, "Trip photos")
            assertEquals("Snooze 3 h", card.swipePlan(-1).band?.label)
            val before = System.currentTimeMillis()
            card.swipePlan(-1).run()
            val (key, until) = got.snoozed.single()
            assertEquals(e.key, key)
            assertTrue(until - before in 3 * 3_600_000L - 5_000..3 * 3_600_000L + 5_000)
        }
    }

    @Test
    fun aSwipeSnoozesForACustomLengthAndTheBandNamesIt() {
        Prefs.swipeActions = true
        Prefs.swipeLeft = app.chronotif.core.SwipeAction.SNOOZE
        Prefs.swipeSnooze = app.chronotif.core.SnoozeFor.CUSTOM
        post(mailWithButtons("Trip photos"), pkg = "example.mail")
        withSwipingPanelList { _, container, got ->
            val card = cardShowing(container, "Trip photos")
            for ((minutes, label) in listOf(5 to "Snooze 5 min", 120 to "Snooze 2 h", 1440 to "Snooze 24 h", 150 to "Snooze 2 h 30 min")) {
                Prefs.swipeSnoozeMinutes = minutes
                assertEquals(label, card.swipePlan(-1).band?.label)
            }
            val before = System.currentTimeMillis()
            card.swipePlan(-1).run()
            assertTrue(got.snoozed.single().second - before in 150 * 60_000L..150 * 60_000L + 5_000)
        }
    }

    @Test
    fun aSwipeSetToNoneSpringsBack() {
        Prefs.swipeActions = true
        Prefs.swipeLeft = app.chronotif.core.SwipeAction.NONE
        post(mailWithButtons("Trip photos"), pkg = "example.mail")
        withSwipingPanelList { _, container, got ->
            val card = cardShowing(container, "Trip photos")
            assertTrue(card.swipePlan(-1).band!!.springs)
            card.swipePlan(-1).run()
            assertTrue(got.cleared.isEmpty() && got.pressed.isEmpty())
        }
    }

    @Test
    fun aCollapsedAppStackMarksEachCardReadAndClearsThoseWithoutTheButton() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        val minute = 60_000L
        val base = 100 * minute
        val read = post(mailWithButtons("Trip photos"), time = base - minute, id = 1, pkg = "example.mail")
        val plainOne = post(mailWithButtons("Lunch on Friday", markRead = false), time = base - 2 * minute, id = 2, pkg = "example.mail")
        Prefs.markChecked(base + 1)
        withSwipingPanelList { _, container, got ->
            val stack = views(container).filterIsInstance<app.chronotif.ui.StackView>().single { it.isShownInTree() }
            assertEquals("Mark as read", stack.card.swipePlan(1).band?.label)
            stack.card.swipePlan(1).run()
            assertEquals(listOf(read.key to Notification.Action.SEMANTIC_ACTION_MARK_AS_READ), got.pressed)
            assertEquals(listOf(plainOne.key), got.cleared)
        }
    }

    @Test
    fun tappingAnOpenStacksNameClosesIt() {
        post(notification(listOf("Jiah" to 1100L, "Gawd damn" to 1200L)), 1200)
        withPanelList { _, container ->
            views(container).filterIsInstance<app.chronotif.ui.StackView>().single().card.performClick()
            val showLess = views(container).filterIsInstance<TextView>().single { it.text == "Show less" }
            val header = showLess.parent as ViewGroup
            assertFalse("Touches on the name fall through to the header", header.getChildAt(0).isClickable)
            header.performClick()
            val shown = shownTexts(container)
            assertFalse(shown.contains("Show less"))
            assertFalse("Collapsed again", shown.contains("Jiah"))
            assertTrue(shown.contains("Gawd damn"))
        }
    }

    @Test
    fun withSwipeToClearOffASwipeLeavesTheCardInPlace() {
        val n = Notification.Builder(context, "updates")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentText("Your order shipped")
            .build()
        post(n, pkg = "example.shop")
        fun swipe(card: app.chronotif.ui.CardView): Boolean {
            measure(card, 1000)
            fun ev(action: Int, x: Float) = android.view.MotionEvent.obtain(0, 0, action, x, 50f, 0)
            card.swipe.onTouch(card, ev(android.view.MotionEvent.ACTION_DOWN, 100f))
            card.swipe.onTouch(card, ev(android.view.MotionEvent.ACTION_MOVE, 400f))
            card.swipe.onTouch(card, ev(android.view.MotionEvent.ACTION_MOVE, 800f))
            assertTrue("A sideways drag is taken, so it never ends as a tap",
                card.swipe.onTouch(card, ev(android.view.MotionEvent.ACTION_UP, 800f)))
            return card.swipe.dismissing
        }
        withPanelList(draw = false) { list, container ->
            Prefs.swipeToClear = false
            list.render()
            val card = views(container).filterIsInstance<app.chronotif.ui.CardView>().single()
            assertFalse(swipe(card))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            assertEquals("It springs back", 0f, card.translationX)
            Prefs.swipeToClear = true
            assertTrue("Turning it back on needs no rebuild", swipe(card))
        }
    }

    @Test
    fun aChatDeliveredLateAfterACheckIsNewButOneFoundOnConnectIsNot() {
        // The listener connected in setUp, before now.
        val now = System.currentTimeMillis()
        Prefs.markChecked(now + 5000)
        // Sent at now + 4 s, it reaches the phone at now + 6 s, after the check at now + 5 s.
        val late = post(notification(listOf("are you coming" to now + 4000)), time = now + 6000)
        assertEquals(now + 6000, late.alertTime)
        assertEquals(1, NotifStore.newCount())
        NotifStore.remove(late.key, ranking)

        // A chat already on the phone when the listener connects dates from its message.
        val sent = now - 60_000
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification("example.chat", "example.chat", 1, null, 1000, 0, 0,
            notification(listOf("see you" to sent)), Process.myUserHandle(), now + 6000)
        NotifStore.connect(arrayOf(sbn), ranking)
        assertEquals(sent, NotifStore.get(sbn.key)!!.alertTime)
        assertEquals(0, NotifStore.newCount())
        // So does one its app posts again after a reboot, once the listener has connected.
        NotifStore.remove(sbn.key, ranking)
        NotifStore.connect(emptyArray(), ranking)
        assertEquals(sent, post(notification(listOf("see you" to sent)), time = now + 7000).alertTime)
        assertEquals(0, NotifStore.newCount())
    }

    @Test
    fun aCheckedNotificationRefreshedQuietlyStaysCheckedAfterARestart() {
        fun sync(text: String) = Notification.Builder(context, "updates").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Backup").setContentText(text).setOnlyAlertOnce(true).build()
        post(sync("1 of 2 folders"), 1000)
        Prefs.markChecked(1000)
        val refreshed = post(sync("2 of 2 folders"), 2000)
        assertEquals(0, NotifStore.newCount())

        NotifStore.disconnect()
        NotifStore.connect(arrayOf(refreshed.sbn), ranking)
        assertEquals(1000L, NotifStore.get(refreshed.key)!!.alertTime)
        assertEquals(0, NotifStore.newCount())

        // Posted again while Chronotif was away: that may be news.
        NotifStore.disconnect()
        @Suppress("DEPRECATION")
        val later = refreshed.sbn.run { StatusBarNotification(packageName, packageName, id, tag, uid, 0, 0, sync("Failed"), user, 3000) }
        NotifStore.connect(arrayOf(later), ranking)
        assertEquals(1, NotifStore.newCount())
    }

    @Test
    fun aSnoozedNotificationComesBackAsNew() {
        val e = post(notification(listOf("see you at 8" to 900L)), 1000)
        Prefs.markChecked(5000)
        assertEquals(0, NotifStore.newCount())
        Prefs.snoozed(e.key, until = 6000)
        NotifStore.remove(e.key, ranking)
        // Android posts it again unchanged, with its old post time.
        val back = post(notification(listOf("see you at 8" to 900L)), 1000)
        assertTrue(back.alertTime > 5000)
        assertEquals(1, NotifStore.newCount())
        // Only once: posted again with nothing new, it keeps the time it came back.
        NotifStore.remove(e.key, ranking)
        assertEquals(back.alertTime, post(notification(listOf("see you at 8" to 900L)), 1000).alertTime)
    }

    @Test
    fun thePreviewOffersSnoozeAndClearAndClearHidesThatMessage() {
        val e = post(notification(listOf("one" to 1100L, "two" to 1200L)), 1200)
        withPanelList(draw = false) { list, container ->
            (container.context as Activity).setContentView(container)
            list.render()
            views(container).filterIsInstance<app.chronotif.ui.StackView>().single().card.performClick()
            val card = views(container).filterIsInstance<app.chronotif.ui.CardView>()
                .first { "one" in texts(it) && "two" !in texts(it) }
            card.performLongClick()
            val root = container.rootView as ViewGroup
            fun button(label: String) = views(root).filterIsInstance<TextView>().single { it.text == label && it.isShownInTree() }
            button("Snooze").performClick()
            assertTrue(shownTexts(root).containsAll(listOf("15 minutes", "1 hour", "3 hours", "Tomorrow morning", "Pick a time…")))
            button("Pick a time…").performClick()
            assertTrue("A time picker, and a button saying when",
                views(root).any { it is android.widget.TimePicker && it.isShownInTree() } &&
                    shownTexts(root).any { it.startsWith("Snooze until") })
            assertFalse("The choices replace the buttons", shownTexts(root).contains("Clear"))
            app.chronotif.ui.Overlay.dismissTop(root)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            card.performLongClick()
            button("Clear").performClick()
            val one = Content.of(context, e, false).messages.first { it.line.endsWith("one") }.id
            assertEquals(setOf(one), NotifStore.hiddenMessages(e.key))
            assertNotNull("The rest of the conversation stays", NotifStore.get(e.key))
        }
    }

    /** The shown card for the message [text], and no other message. */
    private fun messageCard(container: LinearLayout, text: String) =
        cardsIn(container).single { card -> texts(card).any { it == text } }

    @GoodTest("a new message cleared together with an open stack's older ones")
    @Test
    fun swipingAnOpenStacksOlderMessagesKeepsOneThatArrivedMeanwhile() {
        val e = post(notification(listOf("one" to 1100L, "two" to 1200L)), 1200)
        withClearingPanelList(draw = false) { list, container, dismissed ->
            (container.context as Activity).setContentView(container)
            list.render()
            views(container).filterIsInstance<app.chronotif.ui.StackView>().single().card.performClick()
            // The rows for "one" and "two" stay up while the app posts the chat again.
            post(notification(listOf("one" to 1100L, "two" to 1200L, "three" to 1300L)), 1300)
            list.render()
            swipeRight(messageCard(container, "one"))
            list.render()
            swipeRight(messageCard(container, "two"))
            list.render()
            assertTrue("The chat still has an unread message", dismissed.isEmpty())
            assertTrue(shownTexts(container).toString(), "three" in shownTexts(container))
            swipeRight(messageCard(container, "three"))
            UndoClear.finish()
            assertEquals("With its last message gone the chat is cleared", listOf(e.key), dismissed)
        }
    }

    @GoodTest("a new message cleared together with the checked one swiped away")
    @Test
    fun swipingACheckedMessageKeepsTheNewOneThatArrivedMeanwhile() {
        post(notification(listOf("one" to 1100L)), 1100)
        Prefs.markChecked(1150)
        withClearingPanelList(draw = false) { list, container, dismissed ->
            (container.context as Activity).setContentView(container)
            list.render()
            // "one" stays in Earlier as the same row; "two" comes in above it, in New.
            post(notification(listOf("one" to 1100L, "two" to 1200L)), 1200)
            list.render()
            swipeRight(messageCard(container, "one"))
            list.render()
            assertTrue("The chat still has a New message", dismissed.isEmpty())
            assertTrue(shownTexts(container).toString(), "two" in shownTexts(container))
            assertFalse(shownTexts(container).toString(), "one" in shownTexts(container))
        }
    }

    @GoodTest("a swipe offering what the chat could do when it was drawn, not now")
    @Test
    fun aMessageCardsSwipeActionsGoByTheChatAsItIsNow() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.MARK_READ
        post(notification(listOf("one" to 1100L)), 1100)
        withSwipingPanelList { list, container, _ ->
            assertEquals("The chat has no such button yet", "Clear", messageCard(container, "one").swipePlan(1).band?.label)
            val read = android.app.PendingIntent.getBroadcast(context, 1, Intent("example.read"), android.app.PendingIntent.FLAG_IMMUTABLE)
            post(notification(listOf("one" to 1100L)).also {
                it.actions = arrayOf(Notification.Action.Builder(null, "Mark as read", read)
                    .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build())
            }, 1100)
            list.render()
            assertEquals("Mark as read", messageCard(container, "one").swipePlan(1).band?.label)
        }
    }

    @Test
    fun swipingAMessageCardHidesOnlyThatMessage() {
        val e = post(notification(listOf("one" to 1100L, "two" to 1200L)), 1200)
        val c = Content.of(context, e, false)
        NotifStore.hideMessage(e.key, c.messages.first().id)
        shadowOf(Looper.getMainLooper()).idle()
        withLockList { _, container ->
            val shown = shownTexts(container)
            assertTrue(shown.contains("two"))
            assertFalse(shown.contains("one"))
            assertFalse("A single remaining message is a plain card", shown.contains("2"))
        }
        assertNotNull("The notification itself stays", NotifStore.get(e.key))
    }

    @Test
    fun aTitledOneToOneChatDoesNotPrefixItsMessagesWithTheSender() {
        // X titles one-to-one chats but marks them as not a group.
        val n = notification("damn")
        n.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, "natan")
        n.extras.putBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        assertEquals(listOf("damn"), Content.of(context, post(n), false).lines.map { it.toString() })
    }

    @GoodTest("someone else's image-only message read as the user's own")
    @Test
    fun aDmNamedOnlyByItsShortcutTakesTheShortcutLabelAndShowsItsSenderLine() {
        // As TikTok sends it: every name field reads "sent you a message", the text is empty,
        // and only the conversation shortcut knows who it's from.
        val them = Person.Builder().setName("sent you a message").setKey("them").build()
        val n = Notification.Builder(context, "messages")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("sent you a message")
            .setStyle(Notification.MessagingStyle(Person.Builder().setName("sent you a message").build())
                .addMessage("", 100, them))
            .build()
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification("example.chat", "example.chat", 7, null, 1000, 0, 0,
            n, Process.myUserHandle(), 1000)
        val shortcut = android.content.pm.ShortcutInfo.Builder(context, "dm")
            .setShortLabel("[maya chen] caramel").build()
        val ranking = object : Ranking() {
            override fun getConversationShortcutInfo() = shortcut
        }
        val c = Content.of(context, Entry(sbn, ranking, 1000), false)
        assertEquals("[maya chen] caramel", c.title.toString())
        assertEquals(listOf("sent you a message"), c.lines.map { it.toString() })
        assertTrue("From them, though the names match", c.messages.single().incoming)
        assertEquals("and New", 1, post(n, time = 2000, id = 8).let { NotifStore.newCount() })
    }

    @Test
    fun aMessageFromSomeoneWithTheUsersNameAndNoKeysStillArrivesInNew() {
        val name = Person.Builder().setName("sent you a message").build()
        post(Notification.Builder(context, "messages").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setStyle(Notification.MessagingStyle(name).addMessage("hi", 100, name)).build())
        assertEquals(1, NotifStore.newCount())
    }

    @Test
    fun aKeptPanelRetitlesAMessageCardWhenOnlyItsShortcutChanges() {
        fun named(label: String): Ranking {
            val shortcut = android.content.pm.ShortcutInfo.Builder(context, "chat").setShortLabel(label).build()
            return object : Ranking() {
                override fun getConversationShortcutInfo() = shortcut
            }
        }
        val e = post(notification("hi"))
        e.ranking = named("Old name")
        withPanelList { list, container ->
            assertTrue(shownTexts(container).contains("Old name"))
            // A ranking update changes the entry in place; the notification itself is the same.
            e.ranking = named("New name")
            list.render()
            val shown = shownTexts(container)
            assertTrue(shown.contains("New name"))
            assertFalse(shown.contains("Old name"))
        }
    }

    @Test
    fun expansionRetainsAllSuppliedMessages() {
        val messages = (1..9).map { "message $it" }
        val entry = post(notification(*messages.toTypedArray()))
        assertEquals(messages, Content.of(context, entry, false).lines.map { it.toString() })
    }

    @Test
    fun historicMessagesAreDisplayedWithoutBecomingNewArrivals() {
        val style = Notification.MessagingStyle(me)
            .addHistoricMessage(Notification.MessagingStyle.Message("old", 10, sender))
            .addMessage("latest", 100, sender)
        val n = Notification.Builder(context, "messages").setStyle(style).setOnlyAlertOnce(true).build()
        val entry = post(n)
        Prefs.markChecked(1000)
        style.addHistoricMessage(Notification.MessagingStyle.Message("older", 5, sender))
        val refreshed = post(Notification.Builder(context, "messages").setStyle(style).setOnlyAlertOnce(true).build(), 2000)
        assertEquals(listOf("older", "old", "latest"), Content.of(context, refreshed, false).lines.map { it.toString() })
        assertEquals(0, NotifStore.newCount())
        assertEquals(entry.alertTime, refreshed.alertTime)
    }

    @Test
    fun plainMessageUpdatesReturnToNewButTimestampRefreshesDoNot() {
        fun plain(text: String, time: Long) = Notification.Builder(context, "messages")
            .setCategory(Notification.CATEGORY_MESSAGE).setOnlyAlertOnce(true)
            .setContentTitle("Sender").setContentText(text).setWhen(time).build()
        post(plain("first", 1000))
        Prefs.markChecked(1000)
        post(plain("first", 2000), 2000)
        assertEquals(0, NotifStore.newCount())
        post(plain("second", 3000), 3000)
        assertEquals(1, NotifStore.newCount())
    }

    @Test
    @Suppress("DEPRECATION")
    fun sameTextPostedAgainOnARingingChannelIsNewButASilentRefreshIsNot() {
        fun done() = Notification.Builder(context, "agent")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Thread").setContentText("Done").build()
        fun postWith(importance: Int, id: Int, time: Long) {
            val sbn = StatusBarNotification("example.agent", "example.agent", id, null, 1000, 0, 0,
                done(), Process.myUserHandle(), time)
            val r = Ranking()
            ReflectionHelpers.setField(r, "mKey", sbn.key)
            ReflectionHelpers.setField(r, "mImportance", importance)
            val map = ReflectionHelpers.callConstructor(RankingMap::class.java,
                ReflectionHelpers.ClassParameter.from(Array<Ranking>::class.java, arrayOf(r)))
            NotifStore.post(sbn, map)
        }
        postWith(NotificationManager.IMPORTANCE_DEFAULT, id = 1, time = 1000)
        postWith(NotificationManager.IMPORTANCE_LOW, id = 2, time = 1000)
        Prefs.markChecked(1000)
        assertEquals(0, NotifStore.newCount())
        // The app sends "Done" again and the phone rings: it's New (ADR 0086).
        postWith(NotificationManager.IMPORTANCE_DEFAULT, id = 1, time = 2000)
        // A silent channel's refresh with the same words stays in Earlier.
        postWith(NotificationManager.IMPORTANCE_LOW, id = 2, time = 2000)
        assertEquals(1, NotifStore.newCount())
    }

    @Test
    fun quietProgressUpdateRemainsInEarlierAndRedactionHidesHistory() {
        val n = Notification.Builder(context, "work").setContentText("Downloading")
            .setOnlyAlertOnce(true).setProgress(100, 10, false).build()
        post(n)
        Prefs.markChecked(1000)
        post(Notification.Builder(context, "work").setContentText("Almost done")
            .setOnlyAlertOnce(true).setProgress(100, 90, false).build(), 2000)
        assertEquals(0, NotifStore.newCount())
        val private = post(notification("private one", "private two"), 3000)
        val content = Content.of(context, private, true)
        assertTrue(content.lines.isEmpty())
        assertFalse(content.expandable)
        assertFalse(content.text.toString().contains("private"))
    }

    @Test
    fun lockViewUsesTheKeyguardTimeoutAndStaysUntilScreenOff() {
        withLockView { activity ->
            assertEquals("The display must sleep on the short keyguard timeout, not the normal one", 10_000L, activity.screenTimeout())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
            assertFalse("Idle must not expose another stock lock-screen interval", activity.isFinishing)
            context.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(activity.isFinishing)
        }
    }

    // --- Double-tap to sleep (ADR 0014)

    private fun LockActivity.tapAt(x: Float, y: Float) {
        val looper = shadowOf(Looper.getMainLooper())
        val down = SystemClock.uptimeMillis()
        dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        looper.idleFor(Duration.ofMillis(40))
        dispatchTouchEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0))
        looper.idle()
    }

    private fun LockActivity.doubleTapAt(x: Float, y: Float) {
        tapAt(x, y)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        tapAt(x, y)
    }

    /** Above the date, beside nothing: empty space on the lock-screen view. */
    private fun LockActivity.emptySpot() = dp(4).toFloat()

    private fun LockActivity.clockSpot(): Pair<Float, Float> {
        val clock = views(window.decorView).filterIsInstance<TextClock>().maxBy { it.textSize }
        val at = IntArray(2).also { clock.getLocationInWindow(it) }
        return at[0] + clock.width / 2f to at[1] + clock.height / 2f
    }

    private val unlockAsked: Boolean
        get() = ReflectionHelpers.getStaticField<KeyguardManager.KeyguardDismissCallback?>(
            ShadowKeyguardManager::class.java, "callback") != null

    private fun LockActivity.isDark() =
        window.attributes.screenBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF

    private fun LockActivity.screenTimeout() =
        WindowManager.LayoutParams::class.java.getField("userActivityTimeout").getLong(window.attributes)

    @Test
    fun doubleTappingEmptySpaceTurnsTheScreenBlackAndLetsAndroidSleep() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            val spot = activity.emptySpot()
            activity.doubleTapAt(spot, spot)
            assertTrue("The screen goes black at once", activity.isDark())
            assertEquals("and asks for the shortest timeout, which Android raises to its minimum", 1L, activity.screenTimeout())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertFalse("A double tap never asks to unlock", unlockAsked)
            activity.back()
            assertFalse("Back doesn't reveal the stock lock screen while dark", activity.isFinishing)
            assertEquals("It isn't a check", 1, NotifStore.newCount())
            context.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(activity.isFinishing)
        }
    }

    @Test
    fun onTheBlackScreenOnlyADoubleTapBringsTheViewBack() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            val spot = activity.emptySpot()
            activity.doubleTapAt(spot, spot)
            activity.tapAt(spot, spot)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertTrue("A single tap does nothing", activity.isDark())
            activity.doubleTapAt(spot, spot)
            assertFalse(activity.isDark())
            assertEquals("Back on the keyguard's own timeout", 10_000L, activity.screenTimeout())
            assertFalse(unlockAsked)
        }
    }

    @Test
    fun oneTapOnEmptySpaceWaitsForASecondBeforeAskingToUnlock() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            val spot = activity.emptySpot()
            activity.tapAt(spot, spot)
            assertFalse(unlockAsked)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
            assertTrue(unlockAsked)
            assertFalse(activity.isDark())
        }
    }

    @Test
    fun theClockIsntEmptySpace() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            val (x, y) = activity.clockSpot()
            activity.tapAt(x, y)
            assertTrue("A tap on the clock asks to unlock without waiting", unlockAsked)
            activity.tapAt(x, y)
            assertFalse(activity.isDark())
        }
    }

    private fun unlockSucceeds() {
        ReflectionHelpers.getStaticField<KeyguardManager.KeyguardDismissCallback>(
            ShadowKeyguardManager::class.java, "callback").onDismissSucceeded()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun onTheLockScreenTheClockOpensAlarmsAndTheDateTheCalendarAfterTheUnlock() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            val clock = views(activity.window.decorView).filterIsInstance<TextClock>().maxBy { it.textSize }
            assertTrue(clock.performClick())
            assertNull("Nothing opens before the unlock", shadowOf(activity).nextStartedActivity)
            unlockSucceeds()
            assertEquals(android.provider.AlarmClock.ACTION_SHOW_ALARMS, shadowOf(activity).nextStartedActivity.action)
            assertTrue(activity.isFinishing)
            assertEquals("The unlock checks what was up for a moment", 0, NotifStore.newCount())
        }
        ShadowKeyguardManager.reset()
        plain("Meeting", 5000, 2, "example.calendar")
        withLockView { activity ->
            val date = views(activity.window.decorView).filterIsInstance<TextClock>().minBy { it.textSize }
            assertTrue(date.performClick())
            unlockSucceeds()
            val opened = shadowOf(activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, opened.action)
            assertTrue(opened.data.toString(), opened.data.toString().startsWith("content://com.android.calendar/time/"))
        }
    }

    @Test
    fun aCardThatArrivesBehindTheUnlockPromptStaysNew() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            activity.guarded {}
            plain("Running late", 9000, 2, "example.mail")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
            unlockSucceeds()
            assertEquals("Only the card seen before the prompt is checked", 1, NotifStore.newCount())
        }
    }

    @Test
    fun aCardThatArrivedBehindACancelledUnlockPromptCountsOnceShown() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            activity.guarded {}
            plain("Running late", 9000, 2, "example.mail")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            ReflectionHelpers.getStaticField<KeyguardManager.KeyguardDismissCallback>(
                ShadowKeyguardManager::class.java, "callback").onDismissCancelled()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            ShadowKeyguardManager.reset()
            shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
            activity.guarded {}
            unlockSucceeds()
            assertEquals(0, NotifStore.newCount())
        }
    }

    @Test
    fun withDoubleTapToSleepOffATapOnEmptySpaceAsksToUnlockAtOnce() {
        Prefs.lockDoubleTapSleep = false
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            val spot = activity.emptySpot()
            activity.tapAt(spot, spot)
            assertTrue(unlockAsked)
            activity.tapAt(spot, spot)
            assertFalse(activity.isDark())
        }
    }

    @Test
    fun runningWorkStaysCollapsedBelowEverythingUntilTapped() {
        post(Notification.Builder(context, "service").setContentTitle("Sync is running")
            .setOngoing(true).build(), id = 1)
        withPanelList { _, container ->
            val shown = texts(container)
            assertTrue(shown.contains("1 running"))
            assertFalse("Running alone isn't announced as empty", shown.contains("No notifications"))
            assertFalse(shown.contains("Sync is running"))
            views(container).first { it is TextView && it.text.toString() == "1 running" }.performClick()
            assertTrue(texts(container).contains("Sync is running"))
            assertEquals(0, NotifStore.newCount())
        }
    }

    @Test
    fun androidsOwnRunningShowsInNewAtItsTimeUntilChecked() {
        // ADR 0090. Running already there when the rule came in stays behind the pill.
        context.getSharedPreferences(Prefs.STATE_FILE, Context.MODE_PRIVATE).edit().putLong("running_in_new_since", 500).commit()
        Prefs.markChecked(1000)
        @Suppress("DEPRECATION")
        fun system(title: String, time: Long, id: Int, tag: String? = null) {
            val n = Notification.Builder(context, "usb").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setOngoing(true).build()
            NotifStore.post(StatusBarNotification("android", "android", id, tag, 1000, 0, 0, n, Process.myUserHandle(), time), ranking)
        }
        system("Old service", 400, 1)
        system("Chronotif is displaying over other apps", 1200, 2,
            tag = "com.android.server.wm.AlertWindowNotification - ${BuildConfig.APPLICATION_ID}")
        plain("Lunch at 1?", 1500, 3, "example.chat")
        system("USB debugging is on", 2000, 4)
        post(Notification.Builder(context, "service").setContentTitle("Sync is running").setOngoing(true).build(),
            time = 2100, id = 5, pkg = "example.sync")
        assertEquals("It never counts as New", 1, NotifStore.newCount())
        withLockList { _, container ->
            assertFalse("The lock-screen view keeps it behind the pill", shownTexts(container).contains("USB debugging is on"))
        }

        withPanelList { list, container ->
            val shown = shownTexts(container)
            assertTrue("USB sits in New above the older chat", shown.indexOf("USB debugging is on") in 0 until shown.indexOf("Lunch at 1?"))
            assertTrue("Everything else Running stays behind the pill", shown.contains("3 running"))
            assertFalse(shown.contains("Old service") || shown.contains("Sync is running") ||
                shown.contains("Chronotif is displaying over other apps"))

            Prefs.markChecked(3000)
            list.render()
            val checked = shownTexts(container)
            assertFalse("Checked, it goes back behind the pill", checked.contains("USB debugging is on"))
            assertTrue(checked.contains("4 running"))
        }
    }

    @Test
    fun inactiveMediaCanUseRealSystemOrAppDismissalButActiveMediaCannot() {
        fun playback(state: Int) = PlaybackState.Builder()
            .setState(state, 0L, 1f).build()
        val paused = playback(PlaybackState.STATE_PAUSED)
        val stopped = playback(PlaybackState.STATE_STOPPED)
        val playing = playback(PlaybackState.STATE_PLAYING)
        val buffering = playback(PlaybackState.STATE_BUFFERING)

        val clearable = post(Notification.Builder(context, "media")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Paused track")
            .setStyle(Notification.MediaStyle())
            .build(), 2000, id = 12)
        assertEquals(Kind.MEDIA, clearable.kind)
        assertTrue(clearable.clearable)
        assertTrue(MediaDismiss.canSwipe(clearable, paused))
        assertTrue(MediaDismiss.canSwipe(clearable, stopped))
        assertFalse(MediaDismiss.canSwipe(clearable, playing))
        assertFalse(MediaDismiss.canSwipe(clearable, buffering))

        val noClear = Notification.Builder(context, "media")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Protected track")
            .setStyle(Notification.MediaStyle())
            .build().apply { flags = flags or Notification.FLAG_NO_CLEAR }
        val protectedEntry = post(noClear, 2000, id = 14)
        assertFalse(protectedEntry.clearable)
        assertFalse(MediaDismiss.canSwipe(protectedEntry, paused))

        // Media3 apps including Apple Music may expose a deleteIntent despite
        // setting NO_CLEAR: the app itself can process an explicit user dismissal.
        val pendingDelete = android.app.PendingIntent.getBroadcast(
            context, 404, Intent("app.chronotif.test.EXPLICIT_MEDIA_DISMISS"),
            android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val protectedWithDelete = post(Notification.Builder(context, "media")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Protected but app-dismissable")
            .setStyle(Notification.MediaStyle())
            .setDeleteIntent(pendingDelete)
            .build().apply { flags = flags or Notification.FLAG_NO_CLEAR }, 2000, id = 15)
        assertFalse(protectedWithDelete.clearable)
        assertTrue(MediaDismiss.canSwipe(protectedWithDelete, paused))
        assertTrue(MediaDismiss.canSwipe(protectedWithDelete, stopped))
        assertFalse(MediaDismiss.canSwipe(protectedWithDelete, playing))
        assertFalse(MediaDismiss.canSwipe(protectedWithDelete, buffering))
        assertFalse(MediaDismiss.canSwipe(protectedWithDelete, null))
    }

    /** A paused player its app protects from Clear all, with a Play button, its own delete action and no session. */
    private fun pausedPlayer(): Entry {
        val pending = android.app.PendingIntent.getBroadcast(context, 409, Intent("example.media"), android.app.PendingIntent.FLAG_IMMUTABLE)
        return post(Notification.Builder(context, "media")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Paused player")
            .setStyle(Notification.MediaStyle())
            .setDeleteIntent(pending)
            .addAction(Notification.Action.Builder(null, "Play", pending).build())
            .build().apply { flags = flags or Notification.FLAG_NO_CLEAR }, 2000)
    }

    @Test
    fun mediaSwipeLeavesVerticalScrollingUnintercepted() {
        pausedPlayer()

        withPanelList { _, container ->
            val card = views(container).filterIsInstance<MediaPlayerView>().single()
            measure(card, 400)
            fun event(action: Int, x: Float, y: Float) =
                android.view.MotionEvent.obtain(0, 25, action, x, y, 0)
            val down = event(android.view.MotionEvent.ACTION_DOWN, 40f, 32f)
            val move = event(android.view.MotionEvent.ACTION_MOVE, 44f, 172f)
            try {
                assertFalse(card.onInterceptTouchEvent(down))
                assertFalse("Vertical scrolling must not become media dismissal",
                    card.onInterceptTouchEvent(move))
            } finally {
                down.recycle()
                move.recycle()
            }
        }
    }

    @Test
    fun mediaButtonTapAndSwipeFromButtonUseFullDispatchedGestures() {
        pausedPlayer()

        withPanelList(draw = false) { list, container ->
            (container.context as Activity).setContentView(container)
            list.render()
            val card = views(container).filterIsInstance<MediaPlayerView>().single()
            measure(card, 400)
            val button = views(card).filterIsInstance<android.widget.ImageView>()
                .first { it.contentDescription == "Play" }
            fun center(child: View): Pair<Float, Float> {
                var x = child.width / 2f
                var y = child.height / 2f
                var v = child
                while (v !== card) {
                    x += v.left
                    y += v.top
                    v = v.parent as View
                }
                return x to y
            }
            fun dispatch(action: Int, x: Float, y: Float, time: Long) {
                val e = android.view.MotionEvent.obtain(0, time, action, x, y, 0)
                try { card.dispatchTouchEvent(e) } finally { e.recycle() }
            }
            val (x, y) = center(button)
            val count = shadowOf(context as Application).broadcastIntents.size
            dispatch(android.view.MotionEvent.ACTION_DOWN, x, y, 50)
            dispatch(android.view.MotionEvent.ACTION_UP, x, y, 75)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("A tap on the media action must still send it",
                count + 1, shadowOf(context as Application).broadcastIntents.size)
            assertFalse(card.swipe.dismissing)

            dispatch(android.view.MotionEvent.ACTION_DOWN, x, y, 100)
            dispatch(android.view.MotionEvent.ACTION_MOVE, x + 100, y, 125)
            dispatch(android.view.MotionEvent.ACTION_MOVE, x + 270, y, 145)
            dispatch(android.view.MotionEvent.ACTION_UP, x + 270, y, 165)
            assertTrue("Horizontal swipe beginning on a media action must dismiss",
                card.swipe.dismissing)
            assertEquals("Swipe must not click the control again",
                count + 1, shadowOf(context as Application).broadcastIntents.size)
        }
    }

    @Test
    fun seekBarDragViaDispatchTouchEventDoesNotDismissTheMediaPlayer() {
        pausedPlayer()

        withPanelList { _, container ->
            val card = views(container).filterIsInstance<MediaPlayerView>().single()
            // No session in this test, so expose a seekable UI to exercise the
            // actual nested touch routing without relying on Robolectric media.
            val row: LinearLayout = ReflectionHelpers.getField(card, "seekRow")
            val seek: android.widget.SeekBar = ReflectionHelpers.getField(card, "seek")
            row.visibility = View.VISIBLE
            seek.visibility = View.VISIBLE
            seek.isEnabled = true
            seek.max = 1000
            measure(card, 400)

            var x = seek.left.toFloat()
            var y = seek.height / 2f
            var parent = seek.parent as View
            while (parent !== card) {
                x += parent.left
                y += parent.top
                parent = parent.parent as View
            }
            fun dispatch(action: Int, px: Float, time: Long) {
                val e = android.view.MotionEvent.obtain(0, time, action, px, y, 0)
                try { card.dispatchTouchEvent(e) } finally { e.recycle() }
            }
            val start = x + seek.width * 0.2f
            val finish = x + seek.width * 0.8f
            val before = seek.progress
            dispatch(android.view.MotionEvent.ACTION_DOWN, start, 200)
            dispatch(android.view.MotionEvent.ACTION_MOVE, finish, 225)
            dispatch(android.view.MotionEvent.ACTION_UP, finish, 250)
            assertTrue("SeekBar must receive the drag", seek.progress > before)
            assertFalse("Seeking must not trigger media dismissal", card.swipe.dismissing)
        }
    }

    @Test
    fun successfulSendWithoutNotificationRemovalRestoresCardAfterTimeout() {
        val entry = pausedPlayer()

        var dispatched = 0
        val gateway = object : MediaDismiss.Gateway {
            override fun current(key: String) = NotifStore.get(key)
            override fun playbackState(
                context: Context, token: android.media.session.MediaSession.Token,
            ): Int? = null
            override fun listenerConnected() = true
            override fun cancel(entry: Entry) = fail("Protected media must not use listener cancel")
            override fun send(intent: android.app.PendingIntent) {
                intent.send() // Real successful PendingIntent, no Android removal callback.
                dispatched++
            }
        }
        val source = object : CardSource by CardSource.Real {
            override fun dismissMedia(context: Context, e: Entry) = MediaDismiss.dismiss(context, e, gateway)
        }
        withPanelList(draw = false, source) { list, container ->
            (container.context as Activity).setContentView(container)
            list.render()
            val card = views(container).filterIsInstance<MediaPlayerView>().single()
            ReflectionHelpers.setField(card.swipe, "dismissing", true)
            ReflectionHelpers.setField(card.swipe, "swept", true)
            card.translationX = 300f
            card.alpha = 0f
            list.onDismiss(entry)
            assertEquals(1, dispatched)
            assertNotNull(NotifStore.get(entry.key))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(950))
            // What the store's update draws.
            list.render()
            val back = views(container).filterIsInstance<MediaPlayerView>().single()
            assertEquals(0f, back.translationX, 0.01f)
            assertEquals(1f, back.alpha, 0.01f)
            assertFalse(back.swipe.dismissing)
        }
    }

    @Test
    fun mediaPlayerShowsFirstAndKeepsTitlesOffAPrivateLockScreen() {
        post(notification("hello"), id = 1)
        post(Notification.Builder(context, "media").setContentTitle("Secret song").setContentText("Artist")
            .setStyle(Notification.MediaStyle()).build(), 2000, id = 2)
        withPanelList { _, panel ->
            assertTrue(panel.getChildAt(0) is MediaPlayerView)
            assertTrue(texts(panel).containsAll(listOf("Secret song", "Artist")))
        }
        Prefs.lockHideContent = true
        withLockList { _, lock ->
            // On the lock screen the room under the clock comes first, so the player rests on the Pile.
            assertFalse(lock.getChildAt(0) is MediaPlayerView)
            assertTrue(lock.getChildAt(1) is MediaPlayerView)
            assertFalse(texts(lock).any { it.contains("Secret song") || it == "Artist" })
        }
    }

    private fun replyable(messages: List<Pair<String, Long>>, needsUnlock: Boolean = false): Notification {
        val input = android.app.RemoteInput.Builder("reply").setLabel("Reply").build()
        val pi = android.app.PendingIntent.getBroadcast(context, 0, Intent("reply"), android.app.PendingIntent.FLAG_MUTABLE)
        return Notification.Builder(context, "messages")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setStyle(Notification.MessagingStyle(me).also { style ->
                messages.forEach { (text, time) -> style.addMessage(text, time, sender) }
            })
            .addAction(Notification.Action.Builder(null, "Reply", pi).addRemoteInput(input)
                .setAuthenticationRequired(needsUnlock).build())
            .build()
    }

    private fun replyBoxShown(container: View) =
        views(container).any { it is android.widget.EditText && it.isShownInTree() }

    private fun View.isShownInTree(): Boolean {
        var v: View? = this
        while (v != null) {
            if (v.visibility != View.VISIBLE) return false
            v = v.parent as? View
        }
        return true
    }

    /** A lock-screen list that records what had to wait for an unlock. */
    private fun <T> withRecordingLockList(block: (NotifList, LinearLayout, MutableList<String>) -> T): T =
        withLockList(draw = false) { _, container ->
            val unlocks = ArrayList<String>()
            val list = NotifList(object : NotifList.Host by plainHost(container.context) {
                override fun guarded(action: () -> Unit) { unlocks += "unlock" }
            }, container, onLock = true)
            list.render()
            block(list, container, unlocks)
        }

    @Test
    fun aReplyTypesRightOnTheLockScreen() {
        val e = post(replyable(listOf("one" to 1100L)), 1100)
        withRecordingLockList { list, container, unlocks ->
            val id = "${e.key}#${Content.of(context, e, false).messages.single().id}"
            list.onAction(e, id, 0)
            assertTrue("The reply box opens on the lock screen", replyBoxShown(container))
            assertTrue("Replying doesn't ask to unlock: $unlocks", unlocks.isEmpty())
        }
    }

    @Test
    fun aReplyTheAppWantsUnlockedWaitsForAnUnlock() {
        val e = post(replyable(listOf("one" to 1100L), needsUnlock = true), 1100)
        withRecordingLockList { list, container, unlocks ->
            val id = "${e.key}#${Content.of(context, e, false).messages.single().id}"
            list.onAction(e, id, 0)
            assertFalse(replyBoxShown(container))
            assertEquals(listOf("unlock"), unlocks)
        }
    }

    @Test
    fun runningShowsOnTheLockScreenBehindItsPill() {
        post(notification(listOf("hi" to 1100L)), 1100, id = 1)
        post(Notification.Builder(context, "service").setContentTitle("Sync is running")
            .setOngoing(true).build(), id = 2, pkg = "example.sync")
        withLockList { _, container ->
            assertTrue(texts(container).contains("1 running"))
            views(container).first { it is TextView && it.text.toString() == "1 running" }.performClick()
            assertTrue(texts(container).contains("Sync is running"))
        }
    }

    @Test
    fun aDraftReplySurvivesAnotherMessageArriving() {
        val e = post(replyable(listOf("one" to 1100L)), 1100)
        withPanelList { list, container ->
            val id = "${e.key}#${Content.of(context, e, false).messages.single().id}"
            list.onAction(e, id, 0)
            assertTrue(replyBoxShown(container))
            post(replyable(listOf("one" to 1100L, "two" to 1200L)), 1200)
            list.render()
            assertTrue("The card being replied to stays open with its editor", replyBoxShown(container))
            assertTrue(shownTexts(container).containsAll(listOf("one", "two")))
        }
    }

    @Test
    fun aReplyThatCouldntBeSentStaysInItsBoxAndSaysSo() {
        val n = replyable(listOf("one" to 1100L))
        post(n, 1100)
        val send = context.getString(R.string.send)
        val notSent = context.getString(R.string.reply_not_sent)
        fun sendOnMyWay(root: View) {
            val field = views(root).filterIsInstance<android.widget.EditText>().single { it.isShownInTree() }
            field.setText("On my way")
            views(root).single { it.contentDescription == send && it.isShownInTree() }.performClick()
            assertEquals("On my way", field.text.toString())
            assertTrue("The box stays", field.isShownInTree())
            assertTrue("It says so", notSent in shownTexts(root))
        }
        withPanelList(draw = false) { list, container ->
            (container.context as Activity).setContentView(container)
            list.focus(NotifStore.visible().single().key, 0)
            list.render()
            assertFalse(notSent in shownTexts(container))
            // As when the app withdraws the button while the reply is being typed.
            n.actions[0].actionIntent.cancel()
            sendOnMyWay(container)
        }
        withPanelList(draw = false) { list, container ->
            (container.context as Activity).setContentView(container)
            list.render()
            cardsIn(container).single().performLongClick()
            val preview = views(container.rootView).filterIsInstance<app.chronotif.ui.CardPreview>().single()
            views(preview).first { it is TextView && it.text.toString() == "Reply" && it.isShownInTree() }.performClick()
            sendOnMyWay(preview)
        }
    }

    @Test
    fun aReplyHandoffFindsTheNewestMessageStillShown() {
        val e = post(replyable(listOf("older" to 1100L, "newer" to 1200L)), 1200)
        NotifStore.hideMessage(e.key, Content.of(context, e, false).messages.last().id)
        withPanelList(draw = false) { list, container ->
            list.focus(e.key, 0)
            list.render()
            assertTrue(shownTexts(container).contains("older"))
            assertTrue("The reply editor opens on the newest message left", replyBoxShown(container))
        }
    }

    @Test
    fun aQuietlyRepostedChatSortsByItsMessagesNotItsRepost() {
        // WhatsApp reposts yesterday's chat; a mail arrived in between. The list follows the times its cards show.
        post(notification(listOf("old chat" to 1000L)), time = 5000, id = 1)
        post(plain("Mail", "newer mail"), time = 3000, id = 2, pkg = "example.mail")
        Prefs.markChecked(10_000)
        withPanelList { _, container ->
            val shown = shownTexts(container)
            assertTrue(shown.toString(), shown.indexOf("newer mail") in 0 until shown.indexOf("old chat"))
        }
    }

    @Test
    fun earlierKeepsOneAppsNotificationsInTimeOrderAroundAnotherApps() {
        // Two mails from one app with another app's chat between them: the old mail stays below the chat.
        post(plain("Mail", "old mail"), time = 1000, id = 1, pkg = "example.mail")
        post(notification(listOf("chat" to 3000L)), time = 3000, id = 2)
        post(plain("Mail", "new mail"), time = 4000, id = 3, pkg = "example.mail")
        Prefs.markChecked(10_000)
        withPanelList { _, container ->
            val shown = shownTexts(container)
            val order = listOf("new mail", "chat", "old mail").map { shown.indexOf(it) }
            assertTrue(shown.toString(), order.all { it >= 0 } && order == order.sorted())
            assertTrue(views(container).none { it is app.chronotif.ui.StackView && it.visibility == View.VISIBLE })
        }
    }

    @Test
    fun earlierStacksAnAppsNeighbouringCardsOnlyWhenTheyArrivedCloseTogether() {
        fun task(text: String) = plain("Task", text)
        val hour = 3_600_000L
        val base = 10 * hour
        post(task("old task"), time = base - 4 * hour, id = 1, pkg = "example.tasks")
        post(task("older task"), time = base - 4 * hour - 60_000, id = 2, pkg = "example.tasks")
        post(task("recent task"), time = base - 120_000, id = 3, pkg = "example.tasks")
        post(task("newest task"), time = base, id = 4, pkg = "example.tasks")
        // Single-message chats from one app stack like any other card.
        post(notification(listOf("sticker" to base - hour)), time = base - hour, id = 5)
        post(notification(listOf("hi" to base - hour - 1000)), time = base - hour - 1000, id = 6)
        Prefs.markChecked(base + 1)
        withPanelList { _, container ->
            val stacks = views(container).filterIsInstance<app.chronotif.ui.StackView>().filter { it.isShownInTree() }
            assertEquals(3, stacks.size)
            val shown = shownTexts(container)
            // Collapsed: each stack shows only its newest card, in time order.
            val order = listOf("newest task", "sticker", "old task").map { shown.indexOf(it) }
            assertTrue(shown.toString(), order.all { it >= 0 } && order == order.sorted())
            assertTrue(shown.toString(), listOf("recent task", "hi", "older task").none { it in shown })

            // Opening the recent stack shows its cards in place, still above the chats.
            stacks[0].card.performClick()
            val opened = shownTexts(container)
            val inPlace = listOf("newest task", "recent task", "sticker", "old task").map { opened.indexOf(it) }
            assertTrue(opened.toString(), inPlace.all { it >= 0 } && inPlace == inPlace.sorted())
            assertTrue(opened.toString(), "older task" !in opened)
        }
    }

    /** One mail as Gmail posts it: a child of the account's group, under an InboxStyle summary. */
    private fun mail(from: String, subject: String, summary: Boolean = false) = Notification.Builder(context, "mail")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(from).setContentText(subject)
        .setGroup("maya.chen@example.com").setGroupSummary(summary)
        .apply { if (summary) setStyle(Notification.InboxStyle().addLine("$from $subject")) }
        .build()

    /** One SMS as Google Messages posts it: its own MessagingStyle conversation with a single message. */
    private fun sms(from: String, text: String, time: Long) = Notification.Builder(context, "sms")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setCategory(Notification.CATEGORY_MESSAGE)
        .setStyle(Notification.MessagingStyle(me).setConversationTitle(from)
            .addMessage(text, time, Person.Builder().setName(from).setKey(from).build()))
        .build()

    @Test
    fun aCollapsedAppStackCountsItsCards() {
        val minute = 60_000L
        val base = 100 * minute
        post(mail("Leo Martin", "Lunch on Friday"), time = base - 4 * minute, id = 1, pkg = "example.mail")
        post(mail("Maya Chen", "Trip photos"), time = base - 3 * minute, id = 2, pkg = "example.mail")
        post(mail("Leo Martin", "Re: Lunch"), time = base - 2 * minute, id = 3, pkg = "example.mail")
        post(mail("Leo Martin", "Re: Lunch", summary = true), time = base - 2 * minute, id = 4, pkg = "example.mail")
        // One-message chats from different senders: each is one card in the stack, not a Conversation stack.
        post(sms("Maya Chen", "On my way", base - minute), time = base - minute, id = 5, pkg = "example.sms")
        post(sms("Leo Martin", "Your code is 4821", base), time = base, id = 6, pkg = "example.sms")
        Prefs.markChecked(base + 1)
        withPanelList { _, container ->
            val stacks = views(container).filterIsInstance<app.chronotif.ui.StackView>().filter { it.isShownInTree() }
            assertEquals(2, stacks.size)
            assertTrue("The SMS stack counts its two chats", shownTexts(stacks[0]).contains("2"))
            assertTrue("The mail stack counts its mails, not the summary", shownTexts(stacks[1]).contains("3"))

            // Opened, its cards carry no count.
            stacks[1].card.performClick()
            assertTrue(shownTexts(container).none { it == "3" })
        }
    }

    @Test
    fun withStackChatsOffAnAppsChatsFromDifferentPeopleStandAlone() {
        val minute = 60_000L
        val base = 100 * minute
        // One group chat posted as two notifications, as some apps do, then chats from two people.
        post(sms("Hiking crew", "Trail opens at 8", base), time = base, id = 1, pkg = "example.sms")
        post(sms("Hiking crew", "Bring water", base - minute), time = base - minute, id = 2, pkg = "example.sms")
        post(sms("Leo Martin", "See you at 7", base - 2 * minute), time = base - 2 * minute, id = 3, pkg = "example.sms")
        post(sms("Maya Chen", "On my way", base - 3 * minute), time = base - 3 * minute, id = 4, pkg = "example.sms")
        post(mail("Leo Martin", "Lunch on Friday"), time = base - 10 * minute, id = 5, pkg = "example.mail")
        post(mail("Maya Chen", "Trip photos"), time = base - 11 * minute, id = 6, pkg = "example.mail")
        Prefs.markChecked(base + 1)
        fun counts() = withPanelList { _, container ->
            views(container).filterIsInstance<app.chronotif.ui.StackView>().filter { it.isShownInTree() }
                .map { stack -> shownTexts(stack).first { it.all(Char::isDigit) }.toInt() }
        }
        assertEquals("On: the four chats fold into one stack, the mails into another", listOf(4, 2), counts())

        Prefs.stackChats = false
        assertEquals("Off: only the same chat's notifications fold; the mails are no chats and still do", listOf(2, 2), counts())
        val shown = withPanelList { _, container -> shownTexts(container) }
        assertTrue(shown.toString(), shown.containsAll(listOf("See you at 7", "On my way")))
    }

    @Test
    fun aPriorityAppStackOnThePileCountsItsCards() {
        // These cards are dated near 1970, so the Priority time limit is off.
        Prefs.priorityLimitHours = 0
        CardSource.Real.setAppLevel(appId("example.mail"), app.chronotif.core.Level.PRIORITY)
        post(mail("Maya Chen", "Trip photos"), time = 2000, id = 1, pkg = "example.mail")
        post(mail("Leo Martin", "Lunch on Friday"), time = 3000, id = 2, pkg = "example.mail")
        withLockView { activity ->
            val shown = seen(activity.window.decorView)
            assertTrue(shown.toString(), shown.contains("Lunch on Friday") && shown.contains("2"))
        }
    }

    /** A Panel list over the real notifications that records what Clear would cancel in Android. */
    private fun <T> withClearingPanelList(draw: Boolean = true, block: (NotifList, LinearLayout, MutableList<String>) -> T): T =
        withSwipingPanelList(draw) { list, container, got -> block(list, container, got.cleared) }

    private fun idOf(e: Entry, text: String) = Content.of(context, e, false).messages.single { it.line.toString() == text }.id

    @Test
    fun swipingAConversationsOnlyNewMessageLeavesNothingNewThoughCheckedOnesRemain() {
        post(notification(listOf("seen" to 900L)), 900)
        Prefs.markChecked(1000)
        val e = post(notification(listOf("seen" to 900L, "new" to 1200L)), 1200)
        assertEquals(1, NotifStore.newCount())
        NotifStore.hideMessage(e.key, idOf(e, "new"))
        assertEquals("The edge handle and tile go unlit", 0, NotifStore.newCount())
        assertFalse("Nothing New wakes the lock screen", NotifStore.showsNew(e, Prefs.lastCheck))
        assertTrue(NotifStore.showsAnything(e))
        withLockList { list, container ->
            val shown = shownTexts(container)
            assertTrue(shown.contains("seen"))
            assertFalse(shown.contains("new"))
            assertEquals("The Pile is empty", 0, list.pile.size)
            assertEquals(1, list.earlierPieces)
        }
    }

    @Test
    fun clearingEarlierHidesASplitConversationsCheckedMessagesAndKeepsItsNewOnes() {
        post(notification(listOf("seen" to 900L)), 900)
        Prefs.markChecked(1000)
        val chat = post(notification(listOf("seen" to 900L, "new" to 1200L)), 1200)
        withClearingPanelList { list, container, dismissed ->
            fun clearChip() = views(container).filterIsInstance<TextView>().singleOrNull { it.text == "Clear" && it.isShownInTree() }
            val clear = clearChip()
            assertNotNull("Earlier offers Clear when it holds only a split conversation's messages", clear)
            clear!!.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(setOf(idOf(chat, "seen")), NotifStore.hiddenMessages(chat.key))
            assertTrue("The notification isn't cancelled: its New message still shows", dismissed.isEmpty())
            list.render()
            val shown = shownTexts(container)
            assertTrue(shown.contains("new"))
            assertFalse(shown.contains("seen"))
            assertNull("Earlier is gone", clearChip())
        }
        // With a checked notification beside it, Clear cancels that one and still only hides the chat's checked message.
        val mail = plain("Checked mail", 800, 2, "example.mail")
        NotifStore.remove(chat.key, ranking)
        val again = post(notification(listOf("seen" to 900L, "new" to 1200L)), 1200)
        withClearingPanelList { _, container, dismissed ->
            views(container).filterIsInstance<TextView>().single { it.text == "Clear" && it.isShownInTree() }.performClick()
            UndoClear.finish()
            assertEquals(listOf(mail.key), dismissed)
            assertEquals(setOf(idOf(again, "seen")), NotifStore.hiddenMessages(again.key))
        }
    }

    @Test
    fun clearingAnEarlierStackLeavesTheConversationsNewMessages() {
        post(notification(listOf("one" to 800L, "two" to 900L)), 900)
        Prefs.markChecked(1000)
        val chat = post(notification(listOf("one" to 800L, "two" to 900L, "three" to 1200L)), 1200)
        withClearingPanelList { list, container, dismissed ->
            fun stacks() = views(container).filterIsInstance<app.chronotif.ui.StackView>().filter { it.isShownInTree() }
            // Earlier holds a collapsed Conversation stack of the two checked messages.
            val earlierStack = stacks().single()
            assertTrue(earlierStack.card.swipeAllowed())
            earlierStack.card.onSwiped()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(setOf(idOf(chat, "one"), idOf(chat, "two")), NotifStore.hiddenMessages(chat.key))
            assertTrue(dismissed.isEmpty())
            list.render()
            assertTrue(shownTexts(container).contains("three"))
            assertEquals(1, list.pile.size)
        }
        // Once its New message is swiped away too, what Earlier shows is all of it, and clearing cancels it.
        NotifStore.remove(chat.key, ranking)
        val next = post(notification(listOf("one" to 800L, "two" to 900L, "three" to 1200L)), 1200)
        NotifStore.hideMessage(next.key, idOf(next, "three"))
        withClearingPanelList { _, container, dismissed ->
            views(container).filterIsInstance<app.chronotif.ui.StackView>().single { it.isShownInTree() }.card.onSwiped()
            UndoClear.finish()
            assertEquals(listOf(next.key), dismissed)
        }
    }

    @Test
    fun clearingAnEarlierAppStackHidesASplitConversationsMessageAndCancelsTheRest() {
        // One app's single-message chats, checked close together, fold into an App stack (ADR 0004).
        post(notification(listOf("earlier half" to 900L)), 900, id = 1)
        val other = post(notification(listOf("other chat" to 950L)), 950, id = 2)
        Prefs.markChecked(1000)
        val chat = post(notification(listOf("earlier half" to 900L, "new half" to 1200L)), 1200, id = 1)
        withClearingPanelList { list, container, dismissed ->
            val stack = views(container).filterIsInstance<app.chronotif.ui.StackView>().single { it.isShownInTree() }
            stack.card.onSwiped()
            shadowOf(Looper.getMainLooper()).idle()
            UndoClear.finish()
            assertEquals(listOf(other.key), dismissed)
            assertEquals(setOf(idOf(chat, "earlier half")), NotifStore.hiddenMessages(chat.key))
            list.render()
            assertTrue("The New half stays", shownTexts(container).contains("new half"))
        }
    }

    @Test
    fun twoPhotosSentTogetherStayTwoMessages() {
        fun photo(n: Int) = Notification.MessagingStyle.Message("", 100, sender)
            .setData("image/jpeg", android.net.Uri.parse("content://example.chat/photo/$n"))
        val style = Notification.MessagingStyle(me).addMessage(photo(1)).addMessage(photo(2))
        // Apps repeat active messages in the historic list; that overlap still shows once.
        style.addHistoricMessage(photo(1))
        val e = post(Notification.Builder(context, "messages").setStyle(style).setOnlyAlertOnce(true).build())
        val msgs = Content.of(context, e, false).messages
        assertEquals(2, msgs.size)
        assertEquals(listOf("content://example.chat/photo/1", "content://example.chat/photo/2"),
            msgs.map { it.attachment?.uri.toString() })
        assertEquals("Each has its own id", 2, msgs.map { it.id }.toSet().size)
        assertEquals(msgs.map { it.id }, Content.incomingIds(e.n))
        // The same text sent twice at once is two messages too, each with its own id.
        val twice = Notification.MessagingStyle(me).addMessage("ok", 100, sender).addMessage("ok", 100, sender)
        val t = post(Notification.Builder(context, "messages").setStyle(twice).build(), id = 2)
        assertEquals(2, Content.incomingIds(t.n).toSet().size)
    }

    private fun mailFor(account: String, from: String, subject: String) = Notification.Builder(context, "mail")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(from).setContentText(subject).setSubText(account)
        .build()

    @Test
    fun aCollapsedGmailCardShowsItsAccount() {
        // ADR 0081: Gmail puts the account in the sub text; other apps put counts or progress there.
        post(mailFor("maya.chen@example.com", "Leo Martin", "Lunch on Friday"), time = 1000, id = 1, pkg = "com.google.android.gm")
        post(mailFor("maya@work.example", "Ana Ruiz", "Budget review"), time = 2000, id = 2, pkg = "com.google.android.gm")
        post(mailFor("3 new messages", "Team chat", "See you soon"), time = 3000, id = 3, pkg = "example.chat")
        withPanelList { list, container ->
            val shown = shownTexts(container)
            assertTrue(shown.toString(), shown.any { it.endsWith(" · maya.chen@example.com") })
            assertTrue(shown.toString(), shown.any { it.endsWith(" · maya@work.example") })
            assertFalse("Another app's sub text stays for the expanded card", shown.any { "3 new messages" in it })
            // Checked, the mail sits in an Earlier App stack: its top card shows the newest mail's account.
            Prefs.markChecked(5000)
            list.render()
            val stack = views(container).filterIsInstance<app.chronotif.ui.StackView>().single { it.isShownInTree() }
            assertTrue(texts(stack).toString(), texts(stack).any { it.endsWith(" · maya@work.example") })
            val after = shownTexts(container)
            assertTrue(after.toString(), after.any { it.endsWith(" · maya@work.example") })
            assertFalse("The older mail is folded under it", after.any { "maya.chen@example.com" in it })
        }
    }

    @Test
    fun aGmailSummaryTextIsNoAccount() {
        // Gmail's count of new mail sits in the summary text, which the expanded card still shows.
        val n = Notification.Builder(context, "mail").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Leo Martin").setContentText("Lunch on Friday")
            .setStyle(Notification.BigTextStyle().bigText("Lunch on Friday at 1?").setSummaryText("3 new messages"))
            .build()
        val e = post(n, time = 1000, id = 1, pkg = "com.google.android.gm")
        withPanelList { list, container ->
            assertFalse(shownTexts(container).toString(), shownTexts(container).any { "3 new messages" in it })
            list.onToggleExpand(e, e.key)
            assertTrue(shownTexts(container).toString(), shownTexts(container).any { it.endsWith(" · 3 new messages") })
        }
    }

    @Test
    fun aHiddenGmailCardOnTheLockScreenHidesItsAccount() {
        Prefs.lockHideContent = true
        val public = Notification.Builder(context, "mail").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Gmail").setContentText("1 new message").setSubText("maya.chen@example.com").build()
        val n = mailFor("maya.chen@example.com", "Leo Martin", "Lunch on Friday").apply { publicVersion = public }
        post(n, time = 1000, id = 1, pkg = "com.google.android.gm")
        withLockList { _, container ->
            val shown = shownTexts(container)
            assertTrue("The card is there, its content hidden", shown.any { "1 new message" in it })
            assertFalse(shown.toString(), shown.any { "maya.chen@example.com" in it })
        }
    }

    @Test
    fun anAppsNameLoadsInTheBackgroundSoTheListNeverWaitsForIt() {
        val n = Notification.Builder(context, "updates")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentText("Your parcel is on its way")
            .build()
        post(n, pkg = "example.parcels")
        withPanelList { list, container ->
            assertTrue(texts(container).toString(), texts(container).any { "parcel is on its way" in it })
            assertFalse("The name isn't read while drawing", texts(container).any { "example.parcels" in it })
            Apps.loopers.forEach { shadowOf(it).idle() }
            shadowOf(Looper.getMainLooper()).idle()
            list.render()
            // An app the package manager doesn't know is named by its package.
            assertTrue(texts(container).toString(), texts(container).any { "example.parcels" in it })
        }
    }

    private fun <T> withPanelView(block: (app.chronotif.ui.PanelView) -> T): T {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            val panel = app.chronotif.ui.PanelView(activity, plainHost(activity), blur = true, windowDims = true) {}
            activity.setContentView(panel)
            shadowOf(Looper.getMainLooper()).idle()
            return block(panel)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aStatusBarPullThatSlidesBackIsNoCheck() {
        post(notification("hi"), time = 1000)
        val before = Prefs.lastCheck
        withPanelView { panel ->
            panel.shown(pulling = true)
            panel.pull(0.3f)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            panel.dismissed()
        }
        assertEquals("Peeking leaves New alone", before, Prefs.lastCheck)
    }

    @Test
    fun aPullThatOpensCountsFromWhenItsCardsFirstShowed() {
        post(notification("hi"), time = 1000)
        val before = Prefs.lastCheck
        withPanelView { panel ->
            panel.shown(pulling = true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            assertTrue("The cards come in during the pull", texts(panel).any { "hi" in it })
            panel.settle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            panel.dismissed()
            assertEquals("A glance shorter than a moment", before, Prefs.lastCheck)
            // Pulled for a second before letting go: that second counts.
            panel.shown(pulling = true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            panel.settle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
            panel.dismissed()
        }
        assertNotEquals("On screen for a moment, and opened", before, Prefs.lastCheck)
    }

    /**
     * The installed app looks updated rather than newly installed, from a version that had seen
     * none of the bundled notes, so What's new has something to show even while the version being
     * built has no notes of its own yet (just after a release).
     */
    private fun pretendUpdated() {
        val info = shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName)
        info.firstInstallTime = 1
        info.lastUpdateTime = 2
        Prefs.whatsNewSeen = emptySet()
        app.chronotif.ui.WhatsNewSheet.forget()
    }

    private fun gotIt(root: View): View? {
        val label = context.getString(R.string.whats_new_done)
        return views(root).firstOrNull { it is TextView && it.text.toString() == label && it.isShown }
    }

    @Test
    fun whatsNewOverTheCardsIsNoCheck() {
        post(notification("hi"), time = 1000)
        pretendUpdated()
        val before = Prefs.lastCheck
        withPanelView { panel ->
            panel.shown()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            // The notes are read on a background thread.
            idleUntil { gotIt(panel.rootView) != null }
            assertNotNull("The first open after an update shows What's new", gotIt(panel.rootView))
            panel.dismissed()
        }
        assertEquals("Closed while What's new covered the cards", before, Prefs.lastCheck)
        var again: List<app.chronotif.core.WhatsNew.Release>? = emptyList()
        app.chronotif.ui.WhatsNewSheet.pending(context) { again = it }
        idleUntil { again == null }
        assertNull("It shows once", again)
    }

    @Test
    fun theCheckCountsFromWhenWhatsNewCloses() {
        post(notification("hi"), time = 1000)
        pretendUpdated()
        val before = Prefs.lastCheck
        withPanelView { panel ->
            panel.shown()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            idleUntil { gotIt(panel.rootView) != null }
            gotIt(panel.rootView)!!.performClick()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            panel.dismissed()
            assertEquals("Half a second of cards after the sheet", before, Prefs.lastCheck)
            panel.reset()
            panel.shown()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertNull("Not again on the next open", gotIt(panel.rootView))
            panel.dismissed()
        }
        assertNotEquals("Cards on screen for a moment", before, Prefs.lastCheck)
    }

    // --- Card size ---

    private fun dpF(v: Float) = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics)
    private fun spF(v: Float) = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, v, context.resources.displayMetrics)

    /** A card with a title, a long body and an action, so it can be expanded to its action chips. */
    private fun postCardWithAction() = post(Notification.Builder(context, "updates")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Maya Chen")
        .setContentText("Are we still on for lunch at 1? I booked the table by the window.")
        .addAction(Notification.Action.Builder(null, "Reply later", android.app.PendingIntent.getBroadcast(
            context, 0, android.content.Intent("x"), android.app.PendingIntent.FLAG_IMMUTABLE)).build())
        .build(), time = System.currentTimeMillis(), id = 1, pkg = "example.chat")

    private fun cardIn(root: View) = views(root).filterIsInstance<app.chronotif.ui.CardView>().first()
    private fun titleOf(card: View) = views(card).filterIsInstance<TextView>().first { it.text.toString() == "Maya Chen" }
    private fun iconOf(card: View) = views(card).first { it is app.chronotif.ui.AvatarView }

    /** Runs [block] on the first card of a newly built Panel activity, laid out at a phone's width. */
    private fun <T> withPanelCard(block: (app.chronotif.ui.CardView) -> T): T {
        val controller = Robolectric.buildActivity(app.chronotif.ui.PanelActivity::class.java).setup()
        try {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            return block(cardIn(controller.get().window.decorView))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun cardSizeScalesACardsTextIconAndPaddingTogether() {
        postCardWithAction()
        for ((size, f) in listOf(100 to 1f, 150 to 1.5f, 80 to 0.8f)) {
            Prefs.cardSize = size
            withPanelCard { card ->
                assertEquals("title at $size%", spF(15f) * f, titleOf(card).textSize, 1f)
                assertEquals("icon box at $size%", dpF(36f) * f, iconOf(card).layoutParams.width.toFloat(), 1f)
                assertEquals("padding at $size%", dpF(14f) * f, card.paddingLeft.toFloat(), 1f)
            }
        }
    }

    @Test
    fun anExpandedCardsActionChipsScaleAndKeepA48dpTouchArea() {
        postCardWithAction()
        Prefs.cardSize = 80
        withPanelCard { card ->
            val chevron = views(card).filterIsInstance<android.widget.ImageView>()
                .first { it.contentDescription == context.getString(R.string.expand) }
            assertTrue(chevron.performClick())
            shadowOf(Looper.getMainLooper()).idle()
            measure(card, 1080)
            val chip = views(card).filterIsInstance<TextView>().first { it.text.toString() == "Reply later" }
            assertTrue("Expanded, the action shows", chip.isShownInTree())
            assertEquals(dpF(34f) * 0.8f, chip.layoutParams.height.toFloat(), 1f)
            // A touch just under the chip, outside what's drawn but within 48 dp of the screen's
            // own density around its centre, still reaches it.
            var tapped = false
            chip.setOnClickListener { tapped = true }
            val r = android.graphics.Rect(0, 0, chip.width, chip.height)
            card.offsetDescendantRectToMyCoords(chip, r)
            val y = r.bottom + (dpF(48f) - chip.height) / 2f - 2f
            assertTrue("$y is under the chip", y > r.bottom)
            fun ev(action: Int) = android.view.MotionEvent.obtain(0, 0, action, r.exactCenterX(), y, 0)
            card.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_DOWN))
            card.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_UP))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(tapped)
        }
    }

    @Test
    fun theLockScreenViewKeepsItsCardSize() {
        postCardWithAction()
        Prefs.cardSize = 150
        withLockView { a ->
            val card = cardIn(a.window.decorView)
            assertEquals(spF(15f), titleOf(card).textSize, 0.01f)
            assertEquals(dpF(36f).toInt().toFloat(), iconOf(card).layoutParams.width.toFloat(), 1f)
        }
    }

    @Test
    fun aKeptOverlayPanelIsRebuiltAtTheNewCardSize() {
        postCardWithAction()
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        try {
            app.chronotif.ui.Panel.open(context)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
            assertEquals(spF(15f), titleOf(cardIn(panelRoot(context))).textSize, 0.5f)
            app.chronotif.ui.Panel.toggle(context)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            // What moving the slider does: the kept panel goes, so the next open is built anew.
            Prefs.cardSize = 150
            app.chronotif.ui.Panel.drop()
            app.chronotif.ui.Panel.open(context)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
            assertEquals(spF(15f) * 1.5f, titleOf(cardIn(panelRoot(context))).textSize, 1f)
        } finally {
            app.chronotif.ui.Panel.reset()
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
        }
    }

    // --- Corner radius (ADR 0088) ---

    private fun radiusOf(card: View) =
        ((card.background as android.graphics.drawable.RippleDrawable).getDrawable(0) as android.graphics.drawable.GradientDrawable).cornerRadius

    @Test
    fun cornerRadiusStartsAtTodaysCardsAndStaysInRange() {
        Prefs.cardCorner = 40
        assertEquals(32, Prefs.cardCorner)
        Prefs.cardCorner = -2
        assertEquals(0, Prefs.cardCorner)
    }

    @Test
    fun cornerRadiusRoundsThePanelsCardsAndScalesWithCardSize() {
        postCardWithAction()
        withPanelCard { assertEquals(Math.round(dpF(22f)).toFloat(), radiusOf(it), 0f) }
        Prefs.cardCorner = 0
        withPanelCard { assertEquals(0f, radiusOf(it), 0f) }
        Prefs.cardCorner = 32
        withPanelCard { assertEquals(dpF(32f), radiusOf(it), 1f) }
        // In dp, so Card size grows the corner with the card.
        Prefs.cardSize = 150
        withPanelCard { assertEquals(dpF(32f) * 1.5f, radiusOf(it), 1f) }
    }

    @Test
    fun cornerRadiusRoundsTheLockScreenViewsCards() {
        postCardWithAction()
        Prefs.cardCorner = 32
        withLockView { a -> assertEquals(dpF(32f), radiusOf(cardIn(a.window.decorView)), 1f) }
    }

    @Test
    fun aVectorDrawnInACardScalesWithCardSize() {
        val plain = app.chronotif.ui.CardScale.context(context, 100).getDrawable(R.drawable.ic_chevron)!!
        val big = app.chronotif.ui.CardScale.context(context, 150).getDrawable(R.drawable.ic_chevron)!!
        assertEquals(plain.intrinsicWidth * 1.5f, big.intrinsicWidth.toFloat(), 1f)
    }

    // --- Panel header ---

    /** Runs [block] with the header's clock-and-date block, the start of its row; the gear is at the end. */
    private fun <T> withPanelHeader(block: (app.chronotif.ui.PanelActivity, LinearLayout) -> T): T {
        val controller = Robolectric.buildActivity(app.chronotif.ui.PanelActivity::class.java).create()
        try {
            val root = controller.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
            val scroll = (0 until root.childCount).map { root.getChildAt(it) }
                .filterIsInstance<android.widget.ScrollView>().single()
            val header = (scroll.getChildAt(0) as ViewGroup).getChildAt(0) as LinearLayout
            val row = header.getChildAt(0) as LinearLayout
            return block(controller.get(), row.getChildAt(0) as LinearLayout)
        } finally {
            controller.destroy()
        }
    }

    private fun measure(v: View, width: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, width, v.measuredHeight)
    }

    @Test
    fun thePanelHeaderShowsAClockWithTheDateUnderItInsteadOfTheTitle() = withPanelHeader { _, header ->
        val row = header.getChildAt(0) as app.chronotif.ui.ClockDateRow
        val clock = row.getChildAt(0) as android.widget.TextClock
        assertEquals("h:mm", clock.format12Hour)
        assertEquals("H:mm", clock.format24Hour)
        measure(header, 1080)
        assertFalse(row.beside)
        val date = row.getChildAt(1)
        assertTrue("The date sits under the clock", date.top >= clock.bottom)
    }

    @Test
    fun timeFormatOverridesAndroidsTwelveOrTwentyFourHoursForTheHeaderClock() {
        Prefs.timeFormat = app.chronotif.core.TimeFormat.H12
        withPanelHeader { _, header ->
            val clock = (header.getChildAt(0) as ViewGroup).getChildAt(0) as android.widget.TextClock
            assertEquals("h:mm", clock.format24Hour)
            assertEquals("h:mm", clock.format12Hour)
        }
        Prefs.timeFormat = app.chronotif.core.TimeFormat.H24
        withPanelHeader { _, header ->
            val clock = (header.getChildAt(0) as ViewGroup).getChildAt(0) as android.widget.TextClock
            assertEquals("H:mm", clock.format12Hour)
        }
    }

    private fun headerDate(): String = withPanelHeader { _, header ->
        ((header.getChildAt(0) as ViewGroup).getChildAt(1) as android.widget.TextClock).format24Hour.toString()
    }

    @Test
    fun aNewInstallsHeaderDateHasFullNames() {
        val date = headerDate()
        assertTrue(date, date.contains("EEEE"))
        assertTrue(date, date.contains("MMMM") || date.contains("LLLL"))
    }

    @Test
    fun theHeaderDateShortensTheWeekdayAndTheMonthOnTheirOwn() {
        Prefs.headerShortWeekday = true
        headerDate().let { assertTrue(it, it.contains("EEE") && !it.contains("EEEE") && (it.contains("MMMM") || it.contains("LLLL"))) }
        Prefs.headerShortWeekday = false
        Prefs.headerShortMonth = true
        headerDate().let { assertTrue(it, it.contains("EEEE") && !it.contains("MMMM") && !it.contains("LLLL") && (it.contains("MMM") || it.contains("LLL"))) }
    }

    @Test
    fun anInstallWithShortNamesOnKeepsBothShort() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().putBoolean("header_short_names", true).commit()
        assertTrue(Prefs.headerShortWeekday)
        assertTrue(Prefs.headerShortMonth)
        Prefs.headerShortMonth = false
        assertTrue(Prefs.headerShortWeekday)
        assertFalse(Prefs.headerShortMonth)
    }

    // Real text measuring: the legacy shadows measure a string as one pixel per character.
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun aClockTooBigForTheHeaderShrinksToFitInsteadOfBeingCut() {
        Prefs.headerClockSize = Prefs.CLOCK_SIZE_MAX
        Prefs.timeFormat = app.chronotif.core.TimeFormat.H24
        withPanelHeader { _, header ->
            val row = header.getChildAt(0) as app.chronotif.ui.ClockDateRow
            val clock = row.getChildAt(0) as android.widget.TextClock
            val full = spF(112f)
            fun fits(text: String, room: Int) = clock.paint.measureText(text) <= room - clock.totalPaddingLeft - clock.totalPaddingRight
            measure(row, 1080)
            assertEquals(full, clock.textSize, 0.01f)
            val narrow = (clock.paint.measureText("22:58") / 2).toInt()
            measure(row, narrow)
            assertTrue("${clock.textSize} < $full", clock.textSize < full)
            assertTrue("${clock.measuredWidth} <= $narrow", clock.measuredWidth <= narrow)
            // The widest time fits whole, so none is cut, and the size doesn't change as the minutes turn.
            assertTrue("22:58 at ${clock.textSize} fits in $narrow", fits("22:58", narrow))
            assertTrue("What shows fits", fits(clock.text.toString(), clock.measuredWidth))
            val shrunk = clock.textSize
            clock.text = "1:00"
            measure(row, narrow)
            assertEquals(shrunk, clock.textSize, 0.01f)
            measure(row, 1080)
            assertEquals("It grows back with room", full, clock.textSize, 0.01f)
        }
    }

    @Test
    fun theLockScreenDateFollowsTheLocaleNotAFixedOrder() {
        assertEquals("EEEE, MMMM d", app.chronotif.ui.Clocks.lockDatePattern(java.util.Locale.US))
        assertEquals("EEEE d MMMM", app.chronotif.ui.Clocks.lockDatePattern(java.util.Locale.UK))
    }

    @Test
    fun withTheClockOffThePanelHeaderShowsOnlyTheDate() {
        Prefs.headerClock = false
        Prefs.headerWeekday = false
        withPanelHeader { _, header ->
            assertEquals(1, header.childCount)
            val date = header.getChildAt(0) as android.widget.TextClock
            assertFalse("No weekday", date.format24Hour.contains("E"))
        }
    }

    @Test
    fun withTheDateOffThePanelHeaderShowsOnlyTheClock() {
        Prefs.headerDate = false
        withPanelHeader { _, header ->
            assertEquals(1, header.childCount)
            val clock = header.getChildAt(0) as android.widget.TextClock
            assertTrue(clock.performClick())
        }
    }

    @Test
    fun withTheClockTheDateAndTheGearOffThePanelHeaderIsGone() {
        Prefs.headerClock = false
        Prefs.headerDate = false
        Prefs.headerSettings = false
        val controller = Robolectric.buildActivity(app.chronotif.ui.PanelActivity::class.java).create()
        try {
            val root = controller.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
            val scroll = (0 until root.childCount).map { root.getChildAt(it) }
                .filterIsInstance<android.widget.ScrollView>().single()
            val header = (scroll.getChildAt(0) as ViewGroup).getChildAt(0)
            assertEquals(View.GONE, header.visibility)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun aDateBesideTheClockMovesUnderItWhenItDoesNotFit() {
        Prefs.headerDateBeside = true
        Prefs.headerDateAlign = Prefs.DATE_ALIGN_BOTTOM
        withPanelHeader { _, header ->
            val row = header.getChildAt(0) as app.chronotif.ui.ClockDateRow
            val clock = row.getChildAt(0)
            val date = row.getChildAt(1)
            measure(header, 4000)
            assertTrue(row.beside)
            assertTrue("Beside the clock", date.left >= clock.right)
            assertEquals("Bottom lines up with the clock's baseline",
                clock.top + clock.baseline, date.top + date.baseline)
            measure(header, clock.measuredWidth + 8)
            assertFalse(row.beside)
            assertTrue("Under the clock, not cut off", date.top >= clock.bottom)
        }
    }

    @Test
    fun theHeaderDateFollowsTheLocalesOrder() {
        Prefs.headerYear = true
        assertEquals("EEEE, MMMM d, y", app.chronotif.ui.PanelHeader.datePattern(java.util.Locale.US))
        assertEquals("EEEE, d. MMMM y", app.chronotif.ui.PanelHeader.datePattern(java.util.Locale.GERMANY))
    }

    @Test
    fun tappingTheClockOpensAlarmsAndTheDateOpensTheCalendarThenThePanelCloses() {
        withPanelHeader { activity, header ->
            val row = header.getChildAt(0) as ViewGroup
            assertTrue(row.getChildAt(0).performClick())
            assertEquals(android.provider.AlarmClock.ACTION_SHOW_ALARMS,
                shadowOf(activity).nextStartedActivity.action)
            assertTrue(activity.isFinishing)
        }
        withPanelHeader { activity, header ->
            val row = header.getChildAt(0) as ViewGroup
            row.getChildAt(1).performClick()
            val opened = shadowOf(activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, opened.action)
            assertTrue(opened.data.toString(), opened.data.toString().startsWith("content://com.android.calendar/time/"))
            assertTrue(activity.isFinishing)
        }
    }

    @Test
    fun aClockAppThatRefusesItsAlarmsScreenIsOpenedPlainInstead() {
        val pm = shadowOf(context.packageManager)
        val alarms = android.content.ComponentName("com.example.clock", "com.example.clock.Alarms")
        val main = android.content.ComponentName("com.example.clock", "com.example.clock.Main")
        pm.addActivityIfNotPresent(alarms)
        pm.addIntentFilterForActivity(alarms, android.content.IntentFilter(android.provider.AlarmClock.ACTION_SHOW_ALARMS)
            .apply { addCategory(Intent.CATEGORY_DEFAULT) })
        pm.addActivityIfNotPresent(main)
        pm.addIntentFilterForActivity(main, android.content.IntentFilter(Intent.ACTION_MAIN)
            .apply { addCategory(Intent.CATEGORY_LAUNCHER) })

        val tried = ArrayList<Intent>()
        val refusing = object : android.content.ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                tried += intent
                if (intent.action == android.provider.AlarmClock.ACTION_SHOW_ALARMS) throw SecurityException("Not for other apps")
            }
        }
        var closes = false
        val header = LinearLayout(context)
        app.chronotif.ui.PanelHeader.fill(header, object : NotifList.Host by plainHost(refusing) {
            override fun launched() { closes = true }
        })
        views(header).first { it is TextClock }.performClick()
        assertEquals("The alarms, then the app itself",
            listOf(android.provider.AlarmClock.ACTION_SHOW_ALARMS, Intent.ACTION_MAIN), tried.map { it.action })
        assertEquals("com.example.clock", tried[1].`package` ?: tried[1].component?.packageName)
        assertTrue("One of them opened, so the Panel closes", closes)
    }

    @Test
    fun tappingTheClockWithNoClockAppDoesNothing() {
        withPanelHeader { activity, header ->
            shadowOf(activity.application).checkActivities(true)
            val row = header.getChildAt(0) as ViewGroup
            row.getChildAt(0).performClick()
            assertFalse("The panel stays open", activity.isFinishing)
        }
    }

    @Test
    fun theHeaderClockAndDateReadAsButtonsToTalkBack() = withPanelHeader { _, header ->
        val row = header.getChildAt(0) as ViewGroup
        listOf(0 to R.string.header_open_alarms, 1 to R.string.header_open_calendar).forEach { (i, label) ->
            val info = android.view.accessibility.AccessibilityNodeInfo.obtain()
            row.getChildAt(i).onInitializeAccessibilityNodeInfo(info)
            assertEquals(android.widget.Button::class.java.name, info.className)
            assertTrue(info.actionList.any { it.id == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK &&
                it.label == context.getString(label) })
        }
    }

    private fun gear(start: LinearLayout): View? = (start.parent as ViewGroup).let { row ->
        (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<android.widget.ImageView>().singleOrNull()
    }

    @Test
    fun tappingTheGearOpensAndroidSettingsThenThePanelCloses() = withPanelHeader { activity, start ->
        val gear = gear(start)!!
        assertTrue(gear.performClick())
        assertEquals(android.provider.Settings.ACTION_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        assertTrue(activity.isFinishing)
        val info = android.view.accessibility.AccessibilityNodeInfo.obtain()
        gear.onInitializeAccessibilityNodeInfo(info)
        assertEquals(android.widget.Button::class.java.name, info.className)
        assertEquals(context.getString(R.string.header_open_settings), gear.contentDescription)
    }

    @Test
    fun theGearSitsAtTheHeadersEndAndCanBeTurnedOff() {
        withPanelHeader { _, start ->
            val row = start.parent as ViewGroup
            measure(row, 1080)
            assertEquals("At the end", 1080, gear(start)!!.right)
            assertTrue("After the clock and date", gear(start)!!.left >= start.right)
        }
        Prefs.headerSettings = false
        withPanelHeader { _, start -> assertNull(gear(start)) }
    }

    @Test
    fun onAPhoneWithAnInScreenFingerprintSensorTapToUnlocksIconSitsOnIt() {
        plain("Lunch?", System.currentTimeMillis(), 1, "example.chat")
        fun icon(activity: LockActivity): Pair<Int, Int> {
            val hint = views(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.tap_to_unlock) }.parent as ViewGroup
            val at = IntArray(2).also { hint.getChildAt(0).getLocationOnScreen(it) }
            // Tap to unlock sits in a row with the Lock-screen shortcuts, which rises as one.
            return at[1] + hint.getChildAt(0).height / 2 to (hint.parent as ViewGroup).paddingBottom
        }
        val usual = withLockView { icon(it).second }

        // HyperOS: a sensor under the screen, fitted to a touch.
        android.provider.Settings.System.putString(context.contentResolver, "fod_animation_type", "14")
        Prefs.fingerprintTop = 0.6f
        withLockView { activity ->
            val (centre, padding) = icon(activity)
            val density = activity.resources.displayMetrics.density
            val screen = app.chronotif.FingerprintSensor.screenHeight(activity)
            val sensor = (0.6f * screen).toInt() + ((app.chronotif.core.FingerprintSpot.HALF_DP - 4) * density).toInt()
            assertTrue("Tap to unlock was raised", padding > usual)
            assertTrue("its icon sits on the sensor ($centre vs $sensor)", kotlin.math.abs(centre - sensor) <= 2)
            assertTrue("The Pile's card is above the sensor", seen(activity.window.decorView).contains("Lunch?"))
        }
    }

    // --- Lock-screen shortcuts

    private fun LockActivity.shortcut(label: Int): android.widget.ImageView? =
        views(window.decorView).filterIsInstance<android.widget.ImageView>()
            .firstOrNull { it.contentDescription == getString(label) && it.visibility == View.VISIBLE }

    @Test
    fun theLockScreenHasTheFlashlightAndTheCameraInItsCornersAndATapOnlySaysToHold() {
        withLockView { activity ->
            val flashlight = activity.shortcut(R.string.lock_shortcut_flashlight)!!
            val camera = activity.shortcut(R.string.lock_shortcut_camera)!!
            val at = { v: View -> IntArray(2).also { v.getLocationOnScreen(it) }[0] }
            assertTrue("Flashlight on the left, camera on the right", at(flashlight) < at(camera))

            camera.performClick()
            assertEquals(context.getString(R.string.lock_shortcut_hold), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
            assertNull("A tap opens nothing", shadowOf(activity).nextStartedActivity)
            assertNull("and asks for no unlock", ReflectionHelpers.getStaticField<Any?>(ShadowKeyguardManager::class.java, "callback"))

            camera.performLongClick()
            assertEquals("Holding it opens the camera over the lock screen",
                android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE, shadowOf(activity).nextStartedActivity.action)
        }
    }

    @Test
    fun theVideoCameraShortcutAsksToUnlockThenOpensTheCameraInVideoMode() {
        val video = android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = "example.camera"
                name = "example.camera.Video"
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "example.camera" }
            }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(
            android.content.Intent(android.provider.MediaStore.INTENT_ACTION_VIDEO_CAMERA), video)
        Prefs.lockShortcutRight = app.chronotif.core.LockShortcut.CAMERA_VIDEO
        withLockView { activity ->
            activity.shortcut(R.string.lock_shortcut_camera_video)!!.performLongClick()
            assertNull("Android has no secure video mode, so nothing opens before the unlock", shadowOf(activity).nextStartedActivity)
            unlockSucceeds()
            val started = shadowOf(activity).nextStartedActivity
            assertEquals(android.provider.MediaStore.INTENT_ACTION_VIDEO_CAMERA, started.action)
            assertEquals("example.camera.Video", started.component?.className)
        }
    }

    @Test
    fun aCameraWithoutVideoModeOpensInPhotoModeAndSaysSo() {
        Prefs.lockShortcutRight = app.chronotif.core.LockShortcut.CAMERA_VIDEO
        withLockView { activity ->
            activity.shortcut(R.string.lock_shortcut_camera_video)!!.performLongClick()
            unlockSucceeds()
            assertEquals(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, shadowOf(activity).nextStartedActivity.action)
            assertEquals(context.getString(R.string.camera_no_video), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        }
    }

    @Test
    fun aShortcutSetToNoneLeavesItsCornerEmpty() {
        Prefs.lockShortcutLeft = app.chronotif.core.LockShortcut.NONE
        Prefs.lockShortcutRight = app.chronotif.core.LockShortcut.DO_NOT_DISTURB
        withLockView { activity ->
            assertNull(activity.shortcut(R.string.lock_shortcut_flashlight))
            assertNull(activity.shortcut(R.string.lock_shortcut_camera))
            assertNotNull(activity.shortcut(R.string.lock_shortcut_dnd))
        }
    }

    @Test
    fun withoutGoogleLensTheQrScannerSaysItIsNotAvailable() {
        Prefs.lockShortcutRight = app.chronotif.core.LockShortcut.QR_SCANNER
        withLockView { activity ->
            activity.shortcut(R.string.qr_scanner)!!.performLongClick()
            val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
            assertEquals(context.getString(R.string.qr_needs_lens), shadowOf(dialog).message.toString())
            assertNull("Nothing opens", shadowOf(activity).nextStartedActivity)
        }
    }

    @GoodTest("the Do Not Disturb button not lighting up when tapped")
    @Test
    @Config(sdk = [35], application = Application::class, shadows = [QuietModeTest.ScheduleKeepsItOn::class])
    fun holdingDoNotDisturbWhileAnotherOwnersModeIsOnSendsTheUserToSettings() {
        Prefs.lockShortcutRight = app.chronotif.core.LockShortcut.DO_NOT_DISTURB
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
        try {
            withLockView { activity ->
                val button = activity.shortcut(R.string.lock_shortcut_dnd)!!
                button.performLongClick()
                assertTrue("Chronotif's own turns on and lights the button", button.isActivated)
                button.performLongClick()
                assertFalse(button.isActivated)

                QuietModeTest.ScheduleKeepsItOn.on = true
                button.performLongClick()
                assertTrue("A schedule's mode still lights it", button.isActivated)
                assertEquals(context.getString(R.string.lock_shortcut_dnd_not_ours),
                    org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
                assertNull("Settings wait for the unlock", shadowOf(activity).nextStartedActivity)
                shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(android.provider.Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS,
                    shadowOf(activity).nextStartedActivity?.action)
            }
        } finally {
            QuietModeTest.ScheduleKeepsItOn.on = false
        }
    }

    // --- Seen on the lock screen ---

    @Test
    fun aCardThatArrivesWhileTheLockScreenViewIsUpIsCheckedByAnyUnlock() {
        plain("Parcel", 2000, 1, "example.shop")
        val km = shadowOf(context.getSystemService(KeyguardManager::class.java))
        km.setKeyguardLocked(true)
        val controller = Robolectric.buildActivity(LockActivity::class.java).setup()
        try {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            plain("Lunch?", 5000, 2, "example.chat")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            plain("Just now", 7000, 3, "example.mail")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            // A fingerprint on the stock lock screen: Chronotif only sees itself paused, unlocked.
            km.setKeyguardLocked(false)
            controller.pause()
            assertEquals("On screen for a moment before the unlock", 5000, Prefs.lastCheck)
        } finally {
            controller.stop().destroy()
        }
    }

    // --- Image viewer ---

    private fun picture() = Viewable(null, android.graphics.drawable.BitmapDrawable(context.resources,
        android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)))

    private fun withViewer(share: (start: (finished: (Boolean) -> Unit) -> Unit) -> Unit, block: (Activity, app.chronotif.ui.ImageViewer) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            val viewer = app.chronotif.ui.ImageViewer.show(activity.window.decorView, listOf(picture()), 0,
                object : app.chronotif.ui.ImageViewer.Actions {
                    override fun share(start: (finished: (launched: Boolean) -> Unit) -> Unit) = share(start)
                    override fun openInApp() {}
                })!!
            shadowOf(Looper.getMainLooper()).idle()
            block(activity, viewer)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun button(root: View, label: Int) =
        views(root).filterIsInstance<TextView>().first { it.text.toString() == context.getString(label) }

    @Test
    fun shareFromTheImageViewerOpensTheShareSheetOnceTheCopyIsReady() {
        val results = mutableListOf<Boolean>()
        withViewer({ start -> start { results += it } }) { activity, viewer ->
            button(viewer, R.string.share).performClick()
            idleUntil { results.isNotEmpty() }
            assertEquals(listOf(true), results)
            assertEquals(Intent.ACTION_CHOOSER, shadowOf(activity).nextStartedActivity?.action)
        }
    }

    @Test
    fun closingTheImageViewerCancelsAShareStillCopying() {
        val results = mutableListOf<Boolean>()
        withViewer({ start -> start { results += it } }) { activity, viewer ->
            button(viewer, R.string.share).performClick()
            viewer.close()
            assertEquals("Told at once that no share sheet comes", listOf(false), results)
            Thread.sleep(300)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertEquals(listOf(false), results)
            assertNull("Nothing pops up over what came next", shadowOf(activity).nextStartedActivity)
        }
    }

    @Test
    fun hiddenImageViewerButtonsTakeNoTaps() {
        withViewer({}) { _, viewer ->
            val save = button(viewer, R.string.save)
            ReflectionHelpers.callInstanceMethod<Unit>(viewer, "toggleChrome")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            assertFalse("Hidden, not just transparent", save.isShown)
            ReflectionHelpers.callInstanceMethod<Unit>(viewer, "toggleChrome")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            assertTrue(save.isShown)
        }
    }

    @Test
    fun unlockingToShareKeepsTheLockScreenViewUpUntilTheShareSheet() {
        withLockView { activity ->
            var finished: ((Boolean) -> Unit)? = null
            activity.guardedUntil { finished = it }
            assertNull("Waits for the unlock", finished)
            shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
            shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(finished)
            // Android sends this after every unlock.
            context.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse("Still up for the share sheet to start from", activity.isFinishing)
            finished!!(true)
            assertTrue(activity.isFinishing)
        }
    }

    // --- Calls on the lock screen ---

    private fun ongoingCall(): Entry = post(
        Notification.Builder(context, "calls").setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle("Maya").setContentText("Ongoing voice call")
            .setCategory(Notification.CATEGORY_CALL).setOngoing(true)
            .setContentIntent(android.app.PendingIntent.getActivity(context, 0,
                Intent("example.CALL_SCREEN").setPackage(context.packageName), android.app.PendingIntent.FLAG_IMMUTABLE))
            .build(),
        time = System.currentTimeMillis() - 120_000, id = 7, pkg = "example.voip")

    @GoodTest("the lock-screen view staying away for a whole call")
    @Test
    fun aCallInProgressDoesNotKeepTheLockScreenViewAwayButARingingOneDoes() {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        Prefs.lockMode = Prefs.LOCK_WHEN_NEW
        plain("Lunch?", 4000, 2, "example.chat")
        assertEquals(Kind.CALL, ongoingCall().kind)
        val audio = context.getSystemService(android.media.AudioManager::class.java)
        // A VoIP call holds this mode for as long as it lasts; on 2026-11-30 a WhatsApp call kept the view away for hours.
        audio.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
        assertTrue(LockPolicy.shouldShow(context))
        audio.mode = android.media.AudioManager.MODE_IN_CALL
        assertTrue(LockPolicy.shouldShow(context))
        audio.mode = android.media.AudioManager.MODE_RINGTONE
        assertFalse("Never over a call ringing in", LockPolicy.shouldShow(context))
        audio.mode = android.media.AudioManager.MODE_NORMAL
    }

    @GoodTest("a call's card asking for an unlock instead of going back to the call")
    @Test
    fun tappingTheCallCardOnTheLockScreenGoesBackToTheCallWithoutUnlocking() {
        ongoingCall()
        withLockView { activity ->
            val title = views(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == "Maya" }
            generateSequence(title as View) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Still locked", context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
            assertEquals("example.CALL_SCREEN", shadowOf(context as Application).nextStartedActivity?.action)
            assertTrue("Out of the call screen's way", activity.isFinishing)
        }
    }

    // --- Search over the lock screen ---

    @Test
    fun searchOverTheLockScreenTakesTheDimKeptForNoBlur() {
        // The lock-screen view keeps the wallpaper sharp, so a blur's light dim would leave it busy (ADR 0041).
        Prefs.blur = 100
        Prefs.dimBlurred = 10
        Prefs.dimPlain = 60
        withLockView { activity ->
            val search = app.chronotif.ui.SearchOverlay.show(activity.window.decorView, activity)!!
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals((0.6f * 255).toInt(), (search.background as android.graphics.drawable.ColorDrawable).color ushr 24)
        }
    }

    @Test
    fun currencyRatesWaitForAnUnlockOnTheLockScreen() {
        Prefs.currencyRates = false
        withLockView { activity ->
            val search = app.chronotif.ui.SearchOverlay.show(activity.window.decorView, activity, "100 usd to eur")!!
            // Results are matched on a background thread.
            var offer: TextView? = null
            idleUntil {
                offer = views(search).filterIsInstance<TextView>()
                    .firstOrNull { it.text.toString() == context.getString(R.string.search_currency_off_title) }
                offer != null
            }
            (offer!!.parent as View).performClick()
            assertFalse("Not turned on while locked", Prefs.currencyRates)
            shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(Prefs.currencyRates)
            assertEquals("Search reopens unlocked with the same question",
                "app.chronotif.ui.SearchActivity", shadowOf(activity).nextStartedActivity?.component?.className)
        }
    }

    // The view closes on unlock and takes Search with it, so the reply is a message.
    @Test
    fun aCustomActionsReplyFromTheLockScreensSearchShowsAfterTheUnlock() {
        var saved = false
        CustomActions.save(context, listOf(app.chronotif.core.CustomAction("1", "Movie scene",
            app.chronotif.core.CustomAction.Kind.BROADCAST, target = "example.SCENE"))) { saved = it }
        idleUntil { saved }
        withLockView { activity ->
            val search = app.chronotif.ui.SearchOverlay.show(activity.window.decorView, activity, "movie")!!
            fun row() = views(search).lastOrNull { v ->
                v.hasOnClickListeners() && views(v).any { it is TextView && it.text.toString() == "Movie scene" }
            }
            idleUntil { row()?.let { it !== search } == true && views(row()!!).size < 8 }
            row()!!.performClick()
            shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("The view closed", activity.isFinishing)
            assertEquals(context.getString(R.string.action_answer, "Movie scene", context.getString(R.string.action_broadcast_sent)),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        }
        CustomActions.save(context, emptyList())
    }

    @Test
    fun definitionsShowOnTheLockScreenEvenWhenItHidesContent() {
        Prefs.definitions = true
        Prefs.lockHideContent = true
        DictionaryFixture.install(context)
        withLockView { activity ->
            val search = app.chronotif.ui.SearchOverlay.show(activity.window.decorView, activity, "define serendipity")!!
            val meaning = "the luck that comes from finding valuable things not sought for"
            idleUntil { meaning in texts(search) }
            assertTrue("The Definition shows on the lock screen", meaning in texts(search))
        }
    }

    @Test
    fun turningOnDefinitionsWaitsForAnUnlockOnTheLockScreen() {
        Prefs.definitions = false
        // A file URL isn't HTTP, so the download fails at once instead of reaching the network.
        Dictionary.ENGLISH.source = "file:///nowhere"
        withLockView { activity ->
            val search = app.chronotif.ui.SearchOverlay.show(activity.window.decorView, activity, "define bank")!!
            fun offer() = views(search).firstOrNull { it is TextView && it.text.toString() == context.getString(R.string.search_definitions_off_title) }
            idleUntil { offer() != null }
            (offer()!!.parent as View).performClick()
            assertFalse("Not turned on while locked", Prefs.definitions)
            shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(Prefs.definitions)
            assertEquals("Search reopens unlocked with the same question",
                "app.chronotif.ui.SearchActivity", shadowOf(activity).nextStartedActivity?.component?.className)
        }
    }

    // --- Back as a key ---

    private fun Activity.pressBack() {
        for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
            window.decorView.dispatchKeyEvent(android.view.KeyEvent(action, android.view.KeyEvent.KEYCODE_BACK))
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    private fun Activity.overlays() = views(window.decorView).filterIsInstance<app.chronotif.ui.Overlay>()

    private fun LockActivity.holdACard() {
        views(window.decorView).filterIsInstance<app.chronotif.ui.CardView>().first { it.isShownInTree() }.performLongClick()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertEquals("The Preview is open", 1, overlays().size)
    }

    @Test
    @Config(sdk = [30, 34], application = Application::class)
    fun backAsAKeyClosesWhatsNewBeforeThePanelActivity() {
        post(notification("hi"), time = 1000)
        pretendUpdated()
        val controller = Robolectric.buildActivity(app.chronotif.ui.PanelActivity::class.java).setup()
        try {
            val activity = controller.get()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            idleUntil { gotIt(activity.window.decorView) != null }
            assertNotNull(gotIt(activity.window.decorView))
            activity.pressBack()
            assertNull("The sheet closed", gotIt(activity.window.decorView))
            assertFalse("The Panel stayed", activity.isFinishing)
            activity.pressBack()
            assertTrue(activity.isFinishing)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [30, 32, 34], application = Application::class)
    fun backAsAKeyClosesThePreviewBeforeTheLockScreenView() {
        plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            activity.holdACard()
            activity.pressBack()
            assertTrue("The Preview closed", activity.overlays().isEmpty())
            assertFalse("The view stayed", activity.isFinishing)
            activity.pressBack()
            assertTrue(activity.isFinishing)
        }
    }

    /** Android 16's way in: one layer per Back, never two. */
    @Test
    fun backAsACallbackClosesWhatsNewThenThePanelActivity() = withPredictiveBack {
        post(notification("hi"), time = 1000)
        pretendUpdated()
        val controller = Robolectric.buildActivity(app.chronotif.ui.PanelActivity::class.java).setup()
        try {
            val activity = controller.get()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            idleUntil { gotIt(activity.window.decorView) != null }
            assertNotNull(gotIt(activity.window.decorView))
            fun back() {
                val dispatcher = ReflectionHelpers.callInstanceMethod<Any>(
                    ReflectionHelpers.callInstanceMethod<Any>(activity.window.decorView, "getViewRootImpl"),
                    "getOnBackInvokedDispatcher")
                ReflectionHelpers.callInstanceMethod<android.window.OnBackInvokedCallback>(dispatcher, "getTopCallback").onBackInvoked()
            }
            back()
            back()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            assertNull("The sheet closed", gotIt(activity.window.decorView))
            assertFalse("A second Back while it fades doesn't take the Panel too", activity.isFinishing)
            back()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            assertTrue(activity.isFinishing)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    // --- Hidden content's Preview ---

    @Test
    fun aHiddenCardsPreviewStaysWhenAnotherAppPostsAndDoesNotNameItsChannel() {
        Prefs.lockHideContent = true
        val e = plain("Lunch?", 4000, 1, "example.chat")
        withLockView { activity ->
            assertFalse(seen(activity.window.decorView).contains("Lunch?"))
            activity.holdACard()
            plain("Download 41%", 5000, 9, "example.browser")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            val preview = activity.overlays().single() as View
            button(preview, R.string.app_level).performClick()
            val shown = texts(preview)
            assertTrue("$shown", shown.any { it.startsWith("This channel") })
            assertFalse("$shown", shown.any { SeenChannels.name(e) in it })
        }
    }

    // --- Chevrons and icon buttons ---

    private fun chevron(card: View) = views(card).filterIsInstance<android.widget.ImageView>()
        .single { it.contentDescription == context.getString(R.string.expand) }

    @Test
    fun theChevronOnACollapsedStackOpensIt() {
        chat("one", "two", from = 1000)
        withPanelList { _, container ->
            assertFalse("one" in shownTexts(container))
            chevron(views(container).filterIsInstance<app.chronotif.ui.StackView>().single()).performClick()
            assertTrue("one" in shownTexts(container))
        }
    }

    @Test
    fun talkBackNamesAnIconOnlyButtonAndWhatTheChevronDoes() {
        val pending = android.app.PendingIntent.getBroadcast(context, 0, Intent("example.go"), android.app.PendingIntent.FLAG_IMMUTABLE)
        post(Notification.Builder(context, "updates").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Parcel")
            .addAction(Notification.Action.Builder(null, " ", pending).build()).build(), pkg = "example.shop")
        withPanelList { _, container ->
            chevron(container).performClick()
            val said = views(container).filterIsInstance<android.widget.ImageView>().mapNotNull { it.contentDescription }
            assertTrue("$said", context.getString(R.string.open_in_app) in said)
            assertTrue("$said", context.getString(R.string.show_less) in said)
            assertFalse("$said", context.getString(R.string.expand) in said)
        }
    }

    // --- Swipes cut short ---

    /** Swipes the only stack in [container] away with real frames, running [midway] while it slides. */
    private fun swipeStackAway(container: LinearLayout, midway: () -> Unit) {
        val card = views(container).filterIsInstance<app.chronotif.ui.StackView>().single().card
        measure(card, 1000)
        // Real frames, or the slide would be over at once.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        try {
            fun touch(action: Int, x: Float) = card.swipe.onTouch(card, MotionEvent.obtain(0, 0, action, x, 50f, 0))
            touch(MotionEvent.ACTION_DOWN, 100f)
            touch(MotionEvent.ACTION_MOVE, 700f)
            touch(MotionEvent.ACTION_UP, 700f)
            repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
            assertTrue("Still sliding", card.swipe.dismissing && !card.swipe.swept)
            midway()
            repeat(30) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        }
    }

    @Test
    fun aSwipedStackClearsThoughTheListIsDrawnWhileItSlides() {
        val e = chat("one", "two", from = 1000)
        withClearingPanelList { list, container, dismissed ->
            swipeStackAway(container) {
                plain("Download 41%", 5000, 9, "example.browser")
                list.render()
            }
            UndoClear.finish()
            assertEquals(listOf(e.key), dismissed)
        }
    }

    @Test
    fun aCardPostedAgainWhileItsStackSlidesAwayIsNotCleared() {
        val old = (1..3).map { plain("Parcel $it", 1000L * it, it, "example.shop") }
        Prefs.markChecked(10_000)
        withClearingPanelList { list, container, dismissed ->
            swipeStackAway(container) {
                plain("Parcel 1 is at your door", 11_000, 1, "example.shop")
                list.render()
            }
            UndoClear.finish()
            assertEquals(setOf(old[1].key, old[2].key), dismissed.toSet())
            assertEquals(1, NotifStore.newCount())
        }
    }

    @Test
    fun aDragThatStopsBeingAllowedSpringsBackAndIsNoTap() {
        val v = View(context).apply { layout(0, 0, 1000, 100) }
        var allowed = true
        var ran = false
        val swipe = app.chronotif.ui.SwipeDismiss({ allowed }) { app.chronotif.ui.SwipeDismiss.Plan(band = null) { ran = true } }
        fun touch(action: Int, x: Float) = swipe.onTouch(v, MotionEvent.obtain(0, 0, action, x, 50f, 0))
        touch(MotionEvent.ACTION_DOWN, 100f)
        touch(MotionEvent.ACTION_MOVE, 700f)
        assertEquals(600f, v.translationX)
        allowed = false
        assertTrue(touch(MotionEvent.ACTION_MOVE, 710f))
        assertTrue("The end of the drag isn't a tap", touch(MotionEvent.ACTION_UP, 710f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertEquals(0f, v.translationX)
        assertEquals(1f, v.alpha)
        assertFalse(ran)
    }

    @Test
    fun aCardDraggedByTheFlingThatClosesThePanelGoesBackInPlace() {
        plain("Parcel", 1000, 1, "example.shop")
        withPanelView { panel ->
            panel.shown()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            val card = views(panel).filterIsInstance<app.chronotif.ui.CardView>().single()
            val at = IntArray(2).also { card.getLocationInWindow(it) }
            val x = at[0] + 60f
            val y = at[1] + card.height / 2f
            val start = SystemClock.uptimeMillis()
            fun touch(action: Int, dx: Float, dy: Float, after: Long) =
                panel.dispatchTouchEvent(MotionEvent.obtain(start, start + after, action, x + dx, y + dy, 0))
            touch(MotionEvent.ACTION_DOWN, 0f, 0f, 0)
            touch(MotionEvent.ACTION_MOVE, 80f, 0f, 20)
            assertTrue("The card follows the finger", card.translationX > 0f)
            for (i in 1..5) touch(MotionEvent.ACTION_MOVE, 80f, -60f * i, 20L + 8 * i)
            touch(MotionEvent.ACTION_UP, 80f, -300f, 61)
            assertTrue(panel.isClosing)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertEquals(0f, card.translationX)
            assertEquals(1f, card.alpha)
            panel.dismissed()
        }
    }

    // --- The Pile ---

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun aFoldedCardThatTurnsIntoACallShows() {
        val last = thirteenNew().last()
        withLockView { activity ->
            assertFalse(last in seen(activity.window.decorView))
            post(Notification.Builder(context, "calls").setSmallIcon(android.R.drawable.ic_menu_call).setContentTitle(last)
                .setCategory(Notification.CATEGORY_CALL).setOngoing(true).build(), 6000, 13, "example.app12")
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(last in seen(activity.window.decorView))
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "ar-ldrtl-w411dp-h891dp")
    fun inARightToLeftLanguageTheSliversAndArtworkStayCentred() {
        thirteenNew()
        fun centred(v: View, activity: LockActivity) {
            val at = IntArray(2).also { v.getLocationInWindow(it) }
            val width = v.width * v.scaleX
            assertEquals(activity.window.decorView.width / 2f, at[0] + width / 2f, 2f)
        }
        withLockView { activity ->
            assertEquals(View.LAYOUT_DIRECTION_RTL, activity.window.decorView.layoutDirection)
            centred(ReflectionHelpers.getField(ReflectionHelpers.getField(activity, "pile"), "sliver1"), activity)
        }
        NotifStore.connect(emptyArray(), ranking)
        song("Garden", playing = false)
        withLockView { activity -> centred(activity.bigArtwork()!!, activity) }
    }

    @Test
    fun closingAPriorityAppStackOnTheLockScreenClosesTheReplyInIt() {
        Prefs.priorityLimitHours = 0
        CardSource.Real.setAppLevel(appId("example.chat"), app.chronotif.core.Level.PRIORITY)
        post(replyable(listOf("first chat" to 1100L)), 1100, id = 1)
        val e = post(replyable(listOf("second chat" to 1200L)), 1200, id = 2)
        withLockList { list, container ->
            assertTrue(list.openPileCard(list.pile.single()))
            list.onAction(e, "${e.key}#${Content.of(context, e, false).messages.single().id}", 0)
            assertTrue(replyBoxShown(container))
            list.closePileCards(list.pile)
            assertFalse(list.pile.single().opened)
            assertFalse(replyBoxShown(container))
            assertFalse("The stack folded", "first chat" in shownTexts(container))
        }
    }

    @Test
    fun theSetupsSwitcherSwitchesBackAfterACancelledCustomise() {
        val first = LockSetups.current
        val second = LockSetups.add(context)!!.id
        LockSetups.use(first)
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val switcher = app.chronotif.ui.LockSetupSwitcher.show(controller.get().window.decorView,
                object : app.chronotif.ui.LockSetupSwitcher.Actions {
                    override fun use(id: Int) = LockSetups.use(id)
                    override fun add() {}
                    // The unlock that opens Settings is cancelled: the setup stays in use, and so does the switcher.
                    override fun customise(id: Int) = LockSetups.use(id)
                })!!
            fun page(name: String) = views(switcher).first { it !is TextView && it.contentDescription?.toString()?.startsWith(name) == true }
            fun tap(v: View) {
                v.performClick()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            }
            tap(page("Setup 2"))
            tap(button(switcher, R.string.lock_setups_customise))
            assertEquals(second, LockSetups.current)
            assertEquals("Setup 2 · In use", page("Setup 2").contentDescription)
            assertEquals("Setup 1", page("Setup 1").contentDescription)
            tap(page("Setup 1"))
            tap(page("Setup 1"))
            assertEquals(first, LockSetups.current)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    // --- What's new ---

    /** Back as Android 16 sends it to an app targeting it: to callbacks, not as a key. */
    private fun <T> withPredictiveBack(block: () -> T): T {
        val shadow = org.robolectric.shadows.ShadowWindowOnBackInvokedDispatcher::class.java
        ReflectionHelpers.callStaticMethod<Unit>(shadow, "setEnablePredictiveBack",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
        ReflectionHelpers.callInstanceMethod<Unit>(context.applicationInfo, "setEnableOnBackInvokedCallback",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
        try {
            return block()
        } finally {
            ReflectionHelpers.callInstanceMethod<Unit>(context.applicationInfo, "setEnableOnBackInvokedCallback",
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
            org.robolectric.shadows.ShadowWindowOnBackInvokedDispatcher.reset()
        }
    }

    @Test
    fun backClosesWhatsNewBeforeThePanel() = withPredictiveBack {
        post(notification("hi"), time = 1000)
        pretendUpdated()
        var panelClosed = false
        withPanelView { panel ->
            val activity = panel.context as Activity
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { panelClosed = true }
            panel.shown()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            idleUntil { gotIt(panel.rootView) != null }
            assertNotNull(gotIt(panel.rootView))
            val dispatcher = ReflectionHelpers.callInstanceMethod<Any>(
                ReflectionHelpers.callInstanceMethod<Any>(activity.window.decorView, "getViewRootImpl"),
                "getOnBackInvokedDispatcher")
            val top = ReflectionHelpers.callInstanceMethod<android.window.OnBackInvokedCallback>(dispatcher, "getTopCallback")
            top.onBackInvoked()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            assertNull("The sheet closed", gotIt(panel.rootView))
            assertFalse("The Panel stayed", panelClosed)
            panel.dismissed()
        }
    }

    /** The corner radii in px of every rounded shape drawn behind [v]'s views, leaving out what's inside a [skip]. */
    private fun corners(v: View, skip: (View) -> Boolean = { false }): List<Pair<String, Float>> {
        if (skip(v)) return emptyList()
        val own = v.background.let { if (it is android.graphics.drawable.RippleDrawable) it.getDrawable(0) else it }
        val name = (v as? TextView)?.text?.toString()?.ifEmpty { null } ?: v.contentDescription?.toString() ?: v.javaClass.simpleName
        val mine = (own as? android.graphics.drawable.GradientDrawable)?.let { listOf(name to it.cornerRadius) }.orEmpty()
        val group = v as? ViewGroup ?: return mine
        return mine + (0 until group.childCount).flatMap { corners(group.getChildAt(it), skip) }
    }

    /** Pills are square on square cards, whichever of them are there, and [today]'s shape in dp at the default. */
    private fun assertFollowCorner(cornerDp: Int, today: Map<String, Int>, found: List<Pair<String, Float>>) {
        assertEquals("Missing from $found", emptySet<String>(), today.keys - found.map { it.first }.toSet())
        for ((name, r) in found) {
            if (cornerDp == 0) assertEquals("$name on square cards", 0f, r, 0f)
            else today[name]?.let { assertEquals("$name by default", context.dp(it).toFloat(), r, 0f) }
        }
    }

    @Test
    fun everyPillInThePanelFollowsTheCornerRadius() {
        plain("Lunch", 1000, 1, "example.mail")
        plain("Trip", 1100, 2, "example.mail")
        post(Notification.Builder(context, "sync").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Step counter").setOngoing(true).build(), 900, 3, "example.steps")
        Prefs.markChecked(2000)
        for (c in listOf(0, 22)) {
            Prefs.cardCorner = c
            withPanelList { list, container ->
                list.render()
                views(container).filterIsInstance<app.chronotif.ui.StackView>().single().card.performClick()
                assertFollowCorner(c, mapOf("Clear" to 15, "Show less" to 15, "1 running" to 15),
                    corners(container) { it is app.chronotif.ui.CardView })
            }
        }
        // Without Notification access the Panel only offers setup.
        NotifStore.disconnect()
        for (c in listOf(0, 22)) {
            Prefs.cardCorner = c
            withPanelList { list, container ->
                list.render()
                assertFollowCorner(c, mapOf("Open setup" to 15), corners(container))
            }
        }
    }

    @Test
    fun thePreviewsButtonsAndReplyBoxFollowTheCornerRadius() {
        val pending = android.app.PendingIntent.getBroadcast(context, 9, Intent("example.reply"), android.app.PendingIntent.FLAG_MUTABLE)
        val input = android.app.RemoteInput.Builder("reply").setLabel("Reply").build()
        post(Notification.Builder(context, "mail").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Northbank").setContentText("Your code is 482913")
            .addAction(Notification.Action.Builder(null, "Reply", pending).addRemoteInput(input).build()).build(), 1000)
        for (c in listOf(0, 22)) {
            Prefs.cardCorner = c
            withPanelList { list, container ->
                (container.context as Activity).setContentView(container)
                list.render()
                settleCodes()
                val card = cardsIn(container).single()
                fun check(open: List<String>, vararg shown: String) {
                    card.performLongClick()
                    settleCodes()
                    val preview = views(container.rootView).filterIsInstance<app.chronotif.ui.CardPreview>().single()
                    for (label in open) views(preview).filterIsInstance<TextView>().first { it.text.startsWith(label) }.performClick()
                    val send = views(preview).single { it.contentDescription == "Send" }
                    val buttons = shown.associateWith { 26 }
                    // The Preview's card, then its buttons, then its reply box.
                    val column = send.parent.parent as ViewGroup
                    val found = corners(column.getChildAt(1)) { it is android.widget.TimePicker } + corners(column.getChildAt(2))
                    assertFollowCorner(c, buttons + mapOf("Send" to 22), found)
                    app.chronotif.ui.Overlay.dismissTop(container.rootView as ViewGroup)
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
                }
                check(emptyList(), "Copy 482913", "Reply", "Snooze", "Clear", "Pin", "App level")
                check(listOf("Snooze"), "15 minutes", "Tomorrow morning")
                check(listOf("Snooze", "Pick a time"))
                check(listOf("Pin"), "Until I unpin")
                check(listOf("App level", "This app"), "✓  Normal")
            }
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
    fun theLockScreensPillAndTheSetupSwitchersCustomiseFollowTheCornerRadius() {
        plain("Old news", 500, 1, "example.news")
        Prefs.markChecked(1000)
        for (c in listOf(0, 22)) {
            Prefs.cardCorner = c
            withLockView { activity ->
                val pill = corners(activity.window.decorView).filter { it.first == "1 earlier" }
                assertFollowCorner(c, mapOf("1 earlier" to 15), pill)
                val switcher = app.chronotif.ui.LockSetupSwitcher.show(activity.window.decorView, object : app.chronotif.ui.LockSetupSwitcher.Actions {
                    override fun use(id: Int) {}
                    override fun add() {}
                    override fun customise(id: Int) {}
                })!!
                assertFollowCorner(c, mapOf("Customise" to 22), corners(switcher).filter { it.first == "Customise" })
            }
        }
    }
}
