// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.Notification
import android.content.Context
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.chronotif.CardSource.Noticed
import app.chronotif.core.AppLevel
import app.chronotif.core.Attention
import app.chronotif.core.Level
import app.chronotif.ui.PanelActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

/**
 * The Tutorial runs the real Panel on made-up samples: the phone's notifications never show,
 * and neither the real last check nor Android is touched. Steps notice what the user tried,
 * the place is kept, and the run ends with the screen and the Panel gone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TutorialTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val part = Tutorial.Part.NOTIFICATIONS

    @Before
    fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        NotifStore.connect(emptyArray(), noRanking())
        // Other test classes run activities that mark screens as shown, such as Search.
        end()
    }

    @After
    fun end() {
        // Tutorial is one object for the app: leave no screen marked as shown for the next test.
        Tutorial.Surface.entries.forEach { Tutorial.shown(it, false) }
        Tutorial.pause()
    }

    private fun noRanking(): RankingMap = ReflectionHelpers.callConstructor(RankingMap::class.java,
        ReflectionHelpers.ClassParameter.from(Array<Ranking>::class.java, emptyArray<Ranking>()))

    @Suppress("DEPRECATION")
    private fun postReal(title: String) = NotifStore.post(StatusBarNotification("example.bank", "example.bank", 7, null,
        Process.myUid(), 0, 0, Notification.Builder(context, "x").setContentTitle(title).build(), Process.myUserHandle(),
        System.currentTimeMillis()), noRanking())

    private fun views(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()

    private fun texts(v: View) = views(v).filterIsInstance<TextView>().map { it.text.toString() }

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun madeUpAppsHaveTheirOwnNamesAndIcons() {
        assertEquals("Murmur", Apps.label(context, Samples.murmur.pkg).toString())
        val e = Samples.entry(context, Samples.parcelly, 1, 1_000) { setContentTitle("x") }
        assertNotNull(Apps.icon(context, e))
    }

    @Test
    fun thePanelShowsOnlyTheSamplesAndChecksOnlyThem() {
        postReal("Real secret")
        Tutorial.start(context, part)
        val source = Tutorial.run!!.source
        val before = source.lastCheck
        val controller = Robolectric.buildActivity(PanelActivity::class.java).setup()
        idle(2_000)
        val shown = texts(controller.get().window.decorView)
        assertFalse("The phone's own notifications are hidden", shown.contains("Real secret"))
        assertTrue(shown.contains(context.getString(R.string.sample_parcelly_title)))
        assertTrue("The guide card shows the step", shown.contains(context.getString(R.string.tutorial_open_title)))
        controller.pause().stop().destroy()
        assertTrue("The samples' own check moved", source.lastCheck > before)
        assertEquals("the real one didn't", 0L, Prefs.lastCheck)
        assertEquals(1, NotifStore.newCount())
    }

    @Test
    fun aSampleSwipedToSnoozeOrToAMarkAsReadItLacksLeavesThePanelAtOnce() {
        Prefs.swipeActions = true
        Prefs.swipeRight = app.chronotif.core.SwipeAction.SNOOZE
        Prefs.swipeLeft = app.chronotif.core.SwipeAction.MARK_READ
        Tutorial.start(context, part)
        val controller = Robolectric.buildActivity(PanelActivity::class.java).setup()
        idle(2_000)
        val root = controller.get().window.decorView
        fun swipe(title: Int, to: Float) {
            val card = views(root).filterIsInstance<app.chronotif.ui.CardView>().first { context.getString(title) in texts(it) }
            card.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            card.layout(0, 0, 1000, card.measuredHeight)
            fun touch(action: Int, x: Float) = card.swipe.onTouch(card, android.view.MotionEvent.obtain(0, 0, action, x, 50f, 0))
            touch(android.view.MotionEvent.ACTION_DOWN, 500f)
            touch(android.view.MotionEvent.ACTION_MOVE, to)
            touch(android.view.MotionEvent.ACTION_UP, to)
            idle(400)
        }
        swipe(R.string.sample_parcelly_title, 1100f)
        assertFalse("Snoozed", texts(root).contains(context.getString(R.string.sample_parcelly_title)))
        // A sample has no Mark as read button, so it's cleared instead.
        swipe(R.string.sample_daybook_title, -100f)
        assertFalse("Cleared", texts(root).contains(context.getString(R.string.sample_daybook_title)))
        controller.pause().stop().destroy()
    }

    @Test
    fun theNextPartIsTheOneLeftPartwayThenTheFirstUnfinished() {
        assertEquals(Tutorial.Part.NOTIFICATIONS, Tutorial.upNext())
        Prefs.tutorialDone = setOf(Tutorial.Part.NOTIFICATIONS.name)
        assertEquals(Tutorial.Part.HANDLE, Tutorial.upNext())
        Tutorial.start(context, Tutorial.Part.ACTIONS)
        assertEquals("Left partway", Tutorial.Part.ACTIONS, Tutorial.upNext())
        Prefs.tutorialPlace = null
        Prefs.tutorialDone = Tutorial.Part.entries.map { it.name }.toSet()
        assertNull(Tutorial.upNext())
    }

    @GoodTest("Android collapsing the double space in the Tutorial's step count")
    @Test
    fun theCardShowsTheStepsPlaceAndChecksItOnceTried() {
        val r = Tutorial.start(context, part)
        val guide = app.chronotif.ui.TutorialGuide(context, inPanel = true) {}
        fun shows(text: String) = texts(guide).contains(text)
        assertTrue(shows("1 of 9"))
        r.source.noticed(Noticed.PANEL_OPENED)
        // Out of a window the card doesn't follow the run, so a fresh one stands in for it.
        val tried = texts(app.chronotif.ui.TutorialGuide(context, inPanel = true) {})
        assertTrue("$tried", tried.contains(context.getString(R.string.tutorial_tried, "1 of 9")))
    }

    @Test
    fun stepsNoticeWhatWasTriedAndThePlaceIsKept() {
        val r = Tutorial.start(context, part)
        Tutorial.shown(Tutorial.Surface.SCREEN, true)
        assertEquals(0, r.step)
        r.source.noticed(Noticed.PANEL_OPENED)
        assertTrue("Opening the Panel is step 1", r.tried)

        Tutorial.next(context)
        assertEquals("NOTIFICATIONS:1", Prefs.tutorialPlace)
        assertFalse(r.tried)
        idle(3_000)
        val maya = r.source.visible().first { it.pkg == Samples.murmur.pkg }
        assertEquals("Maya wrote again", 3, Content.incomingIds(maya.n).size)
        r.source.noticed(Noticed.PANEL_OPENED)
        assertFalse("Reopening without a check isn't it", r.tried)
        r.source.markChecked(maya.alertTime)
        r.source.noticed(Noticed.PANEL_OPENED)
        assertTrue(r.tried)

        Tutorial.next(context)
        r.source.noticed(Noticed.STACK_CLOSED)
        assertFalse(r.tried)
        r.source.noticed(Noticed.STACK_OPENED)
        r.source.noticed(Noticed.STACK_CLOSED)
        assertTrue(r.tried)

        Tutorial.back(context)
        assertEquals(1, r.step)
        Tutorial.next(context)
        Tutorial.next(context)
        r.source.snooze(r.source.visible().first(), Long.MAX_VALUE)
        assertTrue("Snoozing from the Preview", r.tried)

        // Priority apps: a fresh Parcelly card arrives in New, and making Parcelly one lifts it above New.
        Tutorial.next(context)
        assertFalse(r.tried)
        val parcel = r.source.visible().filter { it.pkg == Samples.parcelly.pkg }.maxBy { it.alertTime }
        assertTrue("The fresh card is New", parcel.alertTime > r.source.lastCheck)
        r.source.setAppLevel(parcel.appId, Level.PRIORITY)
        assertTrue(r.tried)
        val lifted = Attention.sections(r.source.visible(), r.source.lastCheck) { r.source.place(it, System.currentTimeMillis()) }
        assertEquals(listOf(parcel.key), lifted.priority.map { it.key })
        assertEquals("Nothing reached the real settings", AppLevel.NORMAL, Prefs.appLevel(parcel.appId))

        // Quiet apps: a fresh Daybook card arrives, and making Daybook one sends it to Earlier.
        Tutorial.next(context)
        val day = r.source.visible().filter { it.pkg == Samples.daybook.pkg }.maxBy { it.alertTime }
        r.source.setAppLevel(day.appId, Level.QUIET)
        assertTrue(r.tried)
        val quiet = Attention.sections(r.source.visible(), r.source.lastCheck) { r.source.place(it, System.currentTimeMillis()) }
        assertTrue(quiet.earlier.any { it.key == day.key })

        // Pin: pinning Maya's chat lifts it into Priority.
        Tutorial.next(context)
        val mayaChat = r.source.visible().first { it.pkg == Samples.murmur.pkg }
        r.source.pin(mayaChat, Prefs.PIN_FOREVER)
        assertTrue(r.tried)
        val pinned = Attention.sections(r.source.visible(), r.source.lastCheck) { r.source.place(it, System.currentTimeMillis()) }
        assertTrue(pinned.priority.any { it.key == mayaChat.key })
        assertEquals("Nothing reached the real pins", 0L, Prefs.pinnedUntil(mayaChat.key))

        Tutorial.next(context)
        r.source.dismissAll(listOf(r.source.visible().first()))
        assertTrue(r.tried)

        Tutorial.next(context)
        Tutorial.next(context)
        assertTrue(r.finished)
        assertTrue(Tutorial.finished(part))
        assertNull(Tutorial.placeOf(part))
        assertEquals("Nothing touched the real check", 0L, Prefs.lastCheck)
    }

    @Test
    fun aReplyToASampleShowsUnderItsMessage() {
        val r = Tutorial.start(context, part)
        val maya = r.source.visible().first { it.pkg == Samples.murmur.pkg }
        r.source.reply(context, maya, maya.n.actions.first { Act.replyInput(it) != null }, "On my way")
        val now = r.source.get(maya.key)!!
        assertEquals("You: On my way", Content.of(context, now, false).messages.last { it.incoming }.replies.single().toString())
        assertEquals("The chat keeps its time", maya.alertTime, now.alertTime)
    }

    @Test
    fun theHandleStepsNameTheGestureThatIsSet() {
        val open = Tutorial.steps(Tutorial.Part.NOTIFICATIONS).first()
        val search = Tutorial.steps(Tutorial.Part.SEARCH)[1]
        // A new install's map (ADR 0024).
        assertTrue(open.body(context).startsWith(context.getString(R.string.handle_do_swipe_down)))

        Prefs.setHandleAction(app.chronotif.core.HandleGesture.TAP, app.chronotif.core.HandleAction.PANEL, null)
        Prefs.setHandleAction(app.chronotif.core.HandleGesture.SWIPE_INWARD, app.chronotif.core.HandleAction.PANEL, null)
        Prefs.setHandleAction(app.chronotif.core.HandleGesture.HOLD, app.chronotif.core.HandleAction.SEARCH, null)
        assertTrue(open.body(context).startsWith(context.getString(R.string.handle_do_tap)))
        assertTrue(search.body(context).contains(context.getString(R.string.handle_do_hold)))

        app.chronotif.core.HandleGesture.entries.forEach { Prefs.setHandleAction(it, app.chronotif.core.HandleAction.NONE, null) }
        assertEquals(context.getString(R.string.tutorial_open_none), open.body(context))
        assertTrue("a way to Gestures", open.extras.any { it.label == R.string.tutorial_gestures && it.available(context) })
    }

    @Test
    fun aStepsSettingsButtonIsNotTheIntentThatStartedSettings() {
        // For the same intent, Android would only bring the task forward and open no page.
        Tutorial.steps(Tutorial.Part.HANDLE).flatMap { it.extras }.first { it.label == R.string.tutorial_gestures }.act(context)
        val page = shadowOf(context as Application).nextStartedActivity
        val settings = android.content.Intent(context, app.chronotif.ui.SetupActivity::class.java)
        assertEquals(settings.component, page.component)
        assertFalse(page.filterEquals(settings))
    }

    @Test
    fun aPartContinuesWhereItWasLeft() {
        Tutorial.start(context, part)
        Tutorial.next(context)
        Tutorial.next(context)
        Tutorial.pause()
        assertNull(Tutorial.source)
        assertEquals(2, Tutorial.placeOf(part))
        assertEquals(2, Tutorial.start(context, part).step)
        Tutorial.pause()
        assertEquals("Start again begins at step one", 0, Tutorial.start(context, part, fromStart = true).step)
    }

    @Test
    fun comingBackToAPartFinishedOnTheScreenShowsItsFinishedCard() {
        val screen = Robolectric.buildActivity(app.chronotif.ui.TutorialActivity::class.java,
            app.chronotif.ui.TutorialActivity.intent(context, part)).setup()
        repeat(Tutorial.steps(part).size) { Tutorial.next(context) }
        val done = context.getString(R.string.tutorial_finished_title)
        fun assertStillFinished(how: String) {
            assertTrue(how, done in texts(screen.get().window.decorView))
            assertNull("$how: not left partway", Tutorial.placeOf(part))
        }
        screen.pause().stop()
        assertNull(Tutorial.run)
        screen.restart().start().resume()
        assertStillFinished("After the screen was off")
        screen.recreate()
        assertStillFinished("After a rotation")
        // Moved on, a rotation stays on the next part.
        Tutorial.start(context, Tutorial.Part.HANDLE)
        screen.recreate()
        assertEquals(Tutorial.Part.HANDLE, Tutorial.run?.part)
        assertEquals(0, Tutorial.placeOf(Tutorial.Part.HANDLE))
        screen.pause().stop().destroy()
    }

    @Test
    fun theRunEndsOnceTheScreenAndThePanelAreBothGone() {
        val r = Tutorial.start(context, part)
        Tutorial.shown(Tutorial.Surface.SCREEN, true)
        r.source.noticed(Noticed.PANEL_OPENED)
        Tutorial.shown(Tutorial.Surface.SCREEN, false)
        assertSame("The Panel is still open over the screen that left", r, Tutorial.run)
        r.source.noticed(Noticed.PANEL_CLOSED)
        assertNull(Tutorial.run)
        assertNull(Tutorial.source)
    }

    @Test
    fun theSearchPartFollowsSearchAndHoldsItsLaunches() {
        assertFalse("Outside the Search part, Search opens things", Tutorial.holdsLaunch(context, "Calculator"))
        val r = Tutorial.start(context, Tutorial.Part.SEARCH)
        Tutorial.shown(Tutorial.Surface.SCREEN, true)
        r.source.noticed(Noticed.SEARCH)
        assertTrue("Pulled down in the Panel", r.tried)
        Tutorial.next(context)
        Tutorial.notice(TutorialSource.Event.SEARCH_ELSEWHERE)
        assertTrue("Opened from the edge handle", r.tried)
        Tutorial.next(context)
        Tutorial.notice(TutorialSource.Event.ANSWER_SHOWN)
        assertTrue(r.tried)
        Tutorial.next(context)
        assertTrue("A timer isn't set", Tutorial.holdsLaunch(context, "Clock", TutorialSource.Event.CLOCK_SET))
        assertTrue(r.tried)
        Tutorial.next(context)
        Tutorial.notice(TutorialSource.Event.DEFINE_SHOWN)
        assertTrue(r.tried)
        Tutorial.next(context)
        Tutorial.notice(TutorialSource.Event.NUMBER_SHOWN)
        assertTrue(r.tried)
        Tutorial.next(context)
        assertTrue("A tapped app doesn't open", Tutorial.holdsLaunch(context, "Calculator"))
        assertTrue(r.tried)
        assertNull(shadowOf(context as Application).nextStartedActivity)

        Tutorial.next(context)
        Tutorial.recheck(context)
        assertFalse("No widget yet", r.tried)
        shadowOf(android.appwidget.AppWidgetManager.getInstance(context)).createWidget(SearchWidget::class.java, R.layout.search_widget)
        Tutorial.recheck(context)
        assertTrue("The widget is on the home screen", r.tried)
    }

    @Test
    fun searchFromTheEdgeHandleKeepsTheRunGoing() {
        val r = Tutorial.start(context, Tutorial.Part.SEARCH)
        Tutorial.shown(Tutorial.Surface.SCREEN, true)
        Tutorial.shown(Tutorial.Surface.SEARCH, true)
        Tutorial.shown(Tutorial.Surface.SCREEN, false)
        assertSame("Search covers the tutorial screen", r, Tutorial.run)
        Tutorial.shown(Tutorial.Surface.SEARCH, false)
        assertNull(Tutorial.run)
    }

    @Test
    fun finishingAPartMovesOnToTheNextWithTheSameSamples() {
        val r = Tutorial.start(context, part)
        repeat(Tutorial.steps(part).size) { Tutorial.next(context) }
        assertTrue(r.finished)
        assertEquals(Tutorial.Part.HANDLE, Tutorial.nextPart(part))
        assertEquals(Tutorial.Part.SEARCH, Tutorial.nextPart(Tutorial.Part.HANDLE))
        val search = Tutorial.start(context, Tutorial.Part.SEARCH)
        assertSame("The Panel still open keeps its samples", r.source, search.source)
        r.source.noticed(Noticed.SEARCH)
        assertTrue("and they report to the new part", search.tried)
    }

    @Test
    fun theEdgeHandlePartOpensThePanelButHoldsEveryOtherGesture() {
        val notes = ArrayList<CharSequence>()
        val note = HandleActions.Note { _, text, _ -> notes += text }
        val hold = app.chronotif.core.HandleGesture.HOLD
        assertFalse("Outside the part, gestures run", Tutorial.holdsGesture(context, hold, note))
        val r = Tutorial.start(context, Tutorial.Part.HANDLE)
        Tutorial.shown(Tutorial.Surface.SCREEN, true)
        assertFalse("The Panel opens", Tutorial.holdsGesture(context, app.chronotif.core.HandleGesture.SWIPE_DOWN, note))
        assertFalse("One gesture isn't enough", r.tried)
        assertTrue("Sleep doesn't run", Tutorial.holdsGesture(context, hold, note))
        assertEquals(context.getString(R.string.tutorial_would_do, context.getString(R.string.handle_action_sleep)), notes.single())
        assertTrue("Two gestures tried", r.tried)

        Tutorial.next(context)
        Tutorial.notice(TutorialSource.Event.HANDLE_MOVED)
        assertTrue("Moved", r.tried)
    }

    @Test
    fun anActionIsMadeBeforeItIsPlaced() {
        val titles = Tutorial.steps(Tutorial.Part.ACTIONS).map { it.title }
        assertTrue(titles.indexOf(R.string.tutorial_own_action_title) < titles.indexOf(R.string.tutorial_place_action_title))
    }

    @Test
    fun oneBackFromSettingsOpenedByAStepLeavesThem() {
        fun backLeaves(fromTutorial: Boolean): Boolean {
            val settings = Robolectric.buildActivity(app.chronotif.ui.SetupActivity::class.java,
                android.content.Intent(context, app.chronotif.ui.SetupActivity::class.java)
                    .putExtra("section", "ACTIONS").putExtra("from_tutorial", fromTutorial)).setup()
            idle()
            for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP))
                settings.get().dispatchKeyEvent(android.view.KeyEvent(action, android.view.KeyEvent.KEYCODE_BACK))
            idle()
            return settings.get().isFinishing.also { settings.pause().stop().destroy() }
        }
        assertFalse("Opened by itself, Back goes to the section list", backLeaves(false))
        // Back as a key ends the Activity itself; Android 13's own Back is tried on the emulator.
        assertTrue(backLeaves(true))
    }

    @Test
    fun aStepWithAButtonSaysToCloseThePanelForIt() {
        Tutorial.start(context, Tutorial.Part.ACTIONS)
        var closed = false
        fun close() = views(app.chronotif.ui.TutorialGuide(context, inPanel = true) { closed = true })
            .filterIsInstance<TextView>().firstOrNull { it.text == context.getString(R.string.tutorial_close_for_button) }
        assertNull("The first step has no button", close())
        repeat(2) { Tutorial.next(context) }
        close()!!.performClick()
        assertTrue(closed)
    }

    @Test
    fun aGestureChangedInSettingsCountsOnceBackFromThere() {
        Tutorial.start(context, Tutorial.Part.HANDLE)
        Tutorial.shown(Tutorial.Surface.SCREEN, true)
        repeat(2) { Tutorial.next(context) }
        // Settings comes in front: the tutorial screen stops and the run ends.
        Tutorial.shown(Tutorial.Surface.SCREEN, false)
        assertNull(Tutorial.run)
        Prefs.setHandleAction(app.chronotif.core.HandleGesture.SWIPE_UP, app.chronotif.core.HandleAction.HOME, null)
        val r = Tutorial.start(context, Tutorial.Part.HANDLE)
        assertEquals(2, r.step)
        Tutorial.recheck(context)
        assertTrue("The change made while away counts", r.tried)
    }

    @Test
    fun theActionsPartOffersSampleActionsAndSendsNothing() {
        assertNull("Outside the part, the library", Tutorial.sampleActions(context))
        val r = Tutorial.start(context, Tutorial.Part.ACTIONS)
        Tutorial.shown(Tutorial.Surface.SCREEN, true)
        val samples = Tutorial.sampleActions(context)!!
        assertTrue("Both wait in Search's Actions row", samples.all { it.favourite && it.complete })
        val transcribe = samples.single { it.keyword == "yt" }
        Tutorial.next(context)
        var answer: CustomActions.Ran? = null
        assertTrue(Tutorial.runSample(context, transcribe, "https://youtu.be/abc123", shared = false) { answer = it })
        assertTrue("The keyword step counts", r.tried)
        assertEquals(context.getString(R.string.tutorial_would_send, "POST", "transcribe.example", "https://youtu.be/abc123"),
            (answer as CustomActions.Ran.Answer).text)
        assertFalse("An action of the user's own isn't a sample", Tutorial.runSample(context,
            transcribe.copy(id = "mine"), "x", shared = false) {})

        Tutorial.next(context)
        val share = Robolectric.buildActivity(app.chronotif.ui.ShareActivity::class.java,
            android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, "https://youtu.be/abc123")).setup()
        idle()
        val row = views(share.get().window.decorView).last { v -> v.hasOnClickListeners() && texts(v).contains(transcribe.name) }
        assertFalse("The Wi-Fi check takes no text, so only Transcribe is offered",
            views(share.get().window.decorView).any { v -> texts(v).contains(context.getString(R.string.tutorial_sample_wifi)) })
        row.performClick()
        idle()
        assertTrue("Sharing to it counts", r.tried)
        assertTrue(texts(share.get().window.decorView).any { it.contains("transcribe.example") })
        share.pause().stop().destroy()
    }

    @Test
    fun anOwnActionMadeInSettingsCountsAgainstTheCountAtTheStepsStart() {
        Tutorial.start(context, Tutorial.Part.ACTIONS)
        repeat(3) { Tutorial.next(context) }
        val r = Tutorial.run!!
        Tutorial.recheck(context)
        assertFalse(r.tried)
        var saved = false
        CustomActions.save(context, listOf(app.chronotif.core.CustomAction(CustomActions.newId(), "Home lights",
            app.chronotif.core.CustomAction.Kind.LINK, target = "https://lights.example"))) { saved = it }
        repeat(100) { if (!saved) { Thread.sleep(10); idle() } }
        Tutorial.recheck(context)
        assertTrue("One more action than at the start", r.tried)
    }

    private fun tapAt(a: android.app.Activity, x: Float, y: Float) {
        val down = android.os.SystemClock.uptimeMillis()
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(down, down, android.view.MotionEvent.ACTION_DOWN, x, y, 0))
        idle(40)
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, x, y, 0))
        idle()
    }

    @Test
    fun theLockScreenStandInKeepsTheTimeAndDateWhenTheyAreHidden() {
        Prefs.lockShowTime = false
        Prefs.lockShowDate = false
        Tutorial.start(context, Tutorial.Part.LOCK_SCREEN)
        val a = Robolectric.buildActivity(app.chronotif.ui.LockActivity::class.java,
            app.chronotif.ui.LockActivity.practice(context)).setup().get()
        idle(1_500)
        val clocks = views(a.window.decorView).filterIsInstance<android.widget.TextClock>().filter { it.isShown }
        assertEquals("Its clock step needs them", 2, clocks.size)
    }

    @Test
    fun theLockScreenStandInRunsUnlockedOnTheSamplesAndUnlocksNothing() {
        postReal("Real secret")
        val r = Tutorial.start(context, Tutorial.Part.LOCK_SCREEN)
        val controller = Robolectric.buildActivity(app.chronotif.ui.LockActivity::class.java,
            app.chronotif.ui.LockActivity.practice(context)).setup()
        idle(1_500)
        val a = controller.get()
        assertFalse("On an unlocked phone the stand-in stays up", a.isFinishing)
        val shown = texts(a.window.decorView)
        assertFalse(shown.contains("Real secret"))
        assertTrue("with the step's card", shown.contains(context.getString(R.string.tutorial_pile_title)))

        val scroll = views(a.window.decorView).filterIsInstance<android.widget.ScrollView>().first { it.isFillViewport }
        scroll.scrollTo(0, 10_000)
        idle()
        a.back()
        assertTrue("Back folded the Pile", r.tried)
        assertFalse(a.isFinishing)
        idle(1_000) // Let the fold finish: a touch during a scroll only stops it.

        repeat(3) { Tutorial.next(context) }
        views(a.window.decorView).filterIsInstance<android.widget.TextClock>().maxBy { it.textSize }.performClick()
        assertTrue("The clock says it opens after an unlock", r.tried)
        assertNull("and asks for none", ReflectionHelpers.getStaticField<Any?>(
            org.robolectric.shadows.ShadowKeyguardManager::class.java, "callback"))

        repeat(2) { Tutorial.next(context) }
        val spot = 4 * context.resources.displayMetrics.density
        tapAt(a, spot, spot)
        idle(100)
        tapAt(a, spot, spot)
        idle(2_000)
        assertTrue("A double tap goes black for a moment", r.tried)
        assertEquals("then comes back, without touching the screen timeout", -1L,
            android.view.WindowManager.LayoutParams::class.java.getField("userActivityTimeout").getLong(a.window.attributes))

        Tutorial.next(context)
        val flashlight = views(a.window.decorView).filterIsInstance<android.widget.ImageView>()
            .first { it.contentDescription == context.getString(R.string.lock_shortcut_flashlight) }
        flashlight.performLongClick()
        assertTrue("Holding a shortcut counts", r.tried)
        assertEquals("and says what it would do", context.getString(R.string.tutorial_shortcut_flashlight),
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast())

        Tutorial.next(context)
        val switcherSpot = context.resources.displayMetrics.heightPixels / 2f
        val down = android.os.SystemClock.uptimeMillis()
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(down, down, android.view.MotionEvent.ACTION_DOWN, spot, switcherSpot, 0))
        idle(android.view.ViewConfiguration.getLongPressTimeout() + 100L)
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, spot, switcherSpot, 0))
        idle()
        assertTrue("Holding empty space opens the Lock setups switcher", r.tried)
        val inUse = views(a.window.decorView).first { it.contentDescription?.toString() == "Setup 1 · In use" }
        inUse.performClick()
        idle(500)
        assertTrue("Tapping the one in use closes it", views(a.window.decorView).none { it is app.chronotif.ui.LockSetupSwitcher })

        Tutorial.next(context)
        Tutorial.recheck(context)
        assertFalse("The clock hasn't moved", r.tried)
        Prefs.lockClockPosition = Prefs.lockClockPosition + 10
        Tutorial.recheck(context)
        assertTrue("Moving the clock counts", r.tried)

        Tutorial.next(context)
        Tutorial.steps(Tutorial.Part.LOCK_SCREEN).last().extras.first { it.label == R.string.lock_new }.act(context)
        assertTrue(r.tried)
        assertEquals(Prefs.LOCK_WHEN_NEW, Prefs.lockMode)

        controller.pause().stop().destroy()
        LockSession.unlocked()
        assertEquals("No real check from the stand-in", 0L, Prefs.lastCheck)
    }
}
