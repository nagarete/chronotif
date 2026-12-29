// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.ViewGroup
import app.chronotif.Prefs
import app.chronotif.idleUntil
import app.chronotif.launcherApp
import app.chronotif.views
import org.junit.Assert.assertEquals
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SearchActivityTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        Prefs.init(context)
    }

    @org.junit.After fun forgetSearch() = app.chronotif.endTutorial()

    /** Opens Search with [query] typed, runs [block], then closes it. */
    private inline fun <T> withSearch(query: String = "", block: (ActivityController<out SearchActivity>, SearchOverlay) -> T): T {
        val locked = context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
        val type = if (locked) LockedSearchActivity::class.java else SearchActivity::class.java
        val controller = Robolectric.buildActivity(type, SearchActivity.intentNow(context, query)).setup()
        try {
            shadowOf(Looper.getMainLooper()).idle()
            return block(controller, views(controller.get().window.decorView).filterIsInstance<SearchOverlay>().single())
        } finally {
            controller.destroy()
        }
    }

    private fun field(search: SearchOverlay) = views(search).filterIsInstance<android.widget.EditText>().single()

    @Test fun opensStraightIntoSearchAndFinishesWhenItCloses() {
        withSearch { controller, search ->
            search.close()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertTrue("Closing Search closes its window", controller.get().isFinishing)
        }
    }

    // ADR 0041: Search lays the Backdrop's dim over the screen, as the Panel does.
    @Test fun theBackgroundIsTheDimSetUnderAppearance() {
        Prefs.blur = 0
        Prefs.dimBlurred = 10
        Prefs.dimPlain = 40
        withSearch { _, search ->
            assertEquals("With Blur at 0%, the dim kept for no blur",
                (0.4f * 255).toInt(), (search.background as android.graphics.drawable.ColorDrawable).color ushr 24)
        }
    }

    // ADR 0070: a layer Android adds under the window blurred seconds late on a Pixel 7 on
    // Android 17, so Search's window draws its blur itself, as the system shade does.
    @Test fun theBlurIsTheWindowsOwnNotALayerUnderIt() {
        WindowBlur.on(context)
        try {
            withSearch { controller, _ ->
                val window = controller.get().window
                assertEquals(Backdrop.radius(context), WindowBlur.radius(window.decorView))
                assertEquals(0, window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                assertEquals(0, window.attributes.blurBehindRadius)
            }
        } finally {
            WindowBlur.off()
        }
    }

    @Test fun backHidesTheKeyboardBeforeItClosesSearch() {
        withSearch { controller, search ->
            val activity = controller.get()
            val ime = android.view.WindowInsets.Type.ime()
            fun keyboard(up: Boolean) = search.dispatchApplyWindowInsets(
                android.view.WindowInsets.Builder().setVisible(ime, up)
                    .setInsets(ime, if (up) android.graphics.Insets.of(0, 0, 0, 800) else android.graphics.Insets.NONE).build()
            )
            keyboard(up = true)
            search.back()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertTrue("With the keyboard up, Back leaves Search open", search.isAttachedToWindow && !activity.isFinishing)
            keyboard(up = false)
            search.back()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertTrue("With the keyboard down, Back closes Search", activity.isFinishing)
        }
    }

    private fun texts(v: android.view.View): List<String> = when (v) {
        is android.widget.EditText -> emptyList()
        is android.widget.TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun typingShowsTheAnswerFirstAndTheWebLast() {
        withSearch { _, search ->
            field(search).setText("12*7.5+3")
            idleUntil { texts(search).any { it.startsWith("Search the web for") } }
            val shown = texts(search).filter { it.isNotBlank() }
            val answer = shown.indexOf("= 93")
            val web = shown.indexOfFirst { it.startsWith("Search the web for") }
            assertTrue("The answer shows: $shown", answer >= 0)
            assertTrue("The web row is last: $shown", web > answer && web == shown.lastIndex)
        }
    }

    /** Types [text], then waits for its results: they're matched on a background thread, ending with the web row. */
    private fun typeInto(search: SearchOverlay, text: String) {
        field(search).setText(text)
        idleUntil { texts(search).any { text.trim() in it } }
    }

    private fun shownLocked(locked: Boolean, hideContent: Boolean): List<String> {
        Prefs.lockHideContent = hideContent
        shadowOf(context.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(locked)
        return withSearch { _, search ->
            typeInto(search, "dentist")
            idleUntil { "Dentist" in texts(search) }
            texts(search).filter { it.isNotBlank() }
        }
    }

    @Test fun eventsShowWhileLocked() {
        oneEvent()
        val shown = shownLocked(locked = true, hideContent = false)
        assertTrue("$shown", "Dentist" in shown)
        assertTrue("Locked, content not hidden: nothing waits for unlock: $shown", "Unlock to see all results" !in shown)
    }

    @Test fun eventsWaitForUnlockWhenTheLockScreenHidesContent() {
        oneEvent()
        val shown = shownLocked(locked = true, hideContent = true)
        assertTrue("Locked, content hidden: $shown", "Dentist" !in shown)
        assertTrue("It asks to unlock, before the web row: $shown",
            shown.indexOf("Unlock to see all results") == shown.lastIndex - 1)
        val unlocked = shownLocked(locked = false, hideContent = true)
        assertTrue("Unlocked, nothing is hidden: $unlocked", "Dentist" in unlocked && "Unlock to see all results" !in unlocked)
    }

    @Test fun startsWithTheQueryCarriedOverFromTheLockScreen() {
        withSearch("12*2") { _, search ->
            idleUntil { "= 24" in texts(search) }
            assertTrue("${texts(search)}", "= 24" in texts(search))
        }
    }

    private fun shownFor(text: String): List<String> = withSearch { _, search ->
        typeInto(search, text)
        texts(search).filter { it.isNotBlank() }
    }

    /**
     * In the Tutorial's Search part: types [query], taps the row showing [row] once it's there,
     * and returns what Search said instead of opening it.
     */
    private fun tapInTutorialSearch(query: String, row: String): CharSequence? {
        val run = app.chronotif.Tutorial.start(context, app.chronotif.Tutorial.Part.SEARCH)
        app.chronotif.Tutorial.shown(app.chronotif.Tutorial.Surface.SCREEN, true)
        return withSearch { _, search ->
            typeInto(search, query)
            fun find() = views(search).lastOrNull { it.hasOnClickListeners() && row in texts(it) }
            // Contacts and events load on a background thread.
            idleUntil { find() != null }
            app.chronotif.Tutorial.next(context)
            find()!!.performClick()
            assertNull("Nothing opens", shadowOf(context as Application).nextStartedActivity)
            assertSame("The run goes on", run, app.chronotif.Tutorial.run)
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast()
        }
    }

    @Test fun inTheTutorialsSearchPartTheWebRowSaysWhatWouldOpenInstead() {
        assertEquals("In the tutorial nothing opens. Otherwise your browser would.",
            tapInTutorialSearch("example.com", "Open example.com"))
    }

    // ADR 0038: Chrome takes no search, so the row copies it, and what's searched in private stays out of copy previews.
    @Config(sdk = [30])
    @Test fun thePrivateRowMarksWhatItCopiesSensitiveBelowAndroid13Too() {
        val pm = shadowOf(context.packageManager)
        fun activity(cls: String, filter: android.content.IntentFilter) {
            pm.addOrUpdateActivity(android.content.pm.ActivityInfo().apply {
                packageName = "com.android.chrome"
                name = cls
                exported = true
                applicationInfo = android.content.pm.ApplicationInfo().also { it.packageName = packageName }
            })
            pm.addIntentFilterForActivity(android.content.ComponentName("com.android.chrome", cls), filter)
        }
        activity("chrome.Main", android.content.IntentFilter(android.content.Intent.ACTION_VIEW).apply {
            addCategory(android.content.Intent.CATEGORY_DEFAULT)
            addCategory(android.content.Intent.CATEGORY_BROWSABLE)
            addDataScheme("https")
        })
        activity("chrome.Incognito", android.content.IntentFilter(app.chronotif.BrowserTabs.CHROMIUM_PRIVATE).apply {
            addCategory(android.content.Intent.CATEGORY_DEFAULT)
        })
        app.chronotif.launcherApp(context, "Chrome", "com.android.chrome")
        withSearch { _, search ->
            typeInto(search, "newjeans")
            fun row() = views(search).lastOrNull { v -> v.hasOnClickListeners() && texts(v).any { "Incognito" in it } }
            idleUntil { row() != null }
            row()!!.performClick()
            val clip = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!
            assertEquals("newjeans", clip.getItemAt(0).text.toString())
            assertTrue(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true)
        }
    }

    /** One event an hour from now, as the calendar provider lists it. */
    class OneEvent : android.content.ContentProvider() {
        override fun onCreate() = true
        override fun query(
            uri: android.net.Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?,
        ): android.database.Cursor {
            val begin = System.currentTimeMillis() + 3_600_000
            return android.database.MatrixCursor(projection).apply { addRow(arrayOf<Any>(1L, "Dentist", begin, begin + 1_800_000, 0)) }
        }
        override fun getType(uri: android.net.Uri): String? = null
        override fun insert(uri: android.net.Uri, values: android.content.ContentValues?): android.net.Uri? = null
        override fun delete(uri: android.net.Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: android.net.Uri, values: android.content.ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    /** Puts [OneEvent] in the phone's calendar, with Search allowed to read it. */
    private fun oneEvent() {
        Prefs.searchCalendar = true
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        Robolectric.setupContentProvider(OneEvent::class.java, android.provider.CalendarContract.AUTHORITY)
    }

    @Test fun inTheTutorialsSearchPartAnEventSaysTheCalendarWouldOpen() {
        oneEvent()
        assertEquals("In the tutorial nothing opens. Otherwise your calendar would.",
            tapInTutorialSearch("dentist", "Dentist"))
    }

    /** What's on screen: the texts of views that are shown, skipping anything under a hidden one. */
    private fun shownTexts(v: android.view.View): List<String> = when {
        v.visibility != android.view.View.VISIBLE -> emptyList()
        v is android.widget.EditText -> emptyList()
        v is android.widget.TextView -> listOf(v.text.toString())
        v is ViewGroup -> (0 until v.childCount).flatMap { shownTexts(v.getChildAt(it)) }
        else -> emptyList()
    }

    /**
     * Opens Search with an app that notified, types its name so the apps have surely loaded, then
     * clears the field and returns what shows with nothing typed.
     */
    private fun shownBeforeTyping(): List<String> {
        launcherApp(context, "Mail")
        Prefs.notified("test.mail|${android.os.Process.myUserHandle().hashCode()}", 1000)
        return withSearch { _, search ->
            typeInto(search, "test")
            // The apps load on a background thread; Search matches again once they're in.
            idleUntil { "test.mail" in shownTexts(search) }
            field(search).setText("")
            shadowOf(Looper.getMainLooper()).idle()
            shownTexts(search)
        }
    }

    // Robolectric names an app by its package.
    @Test fun suggestionsShowTheAppsThatNotifiedBeforeTyping() {
        Prefs.searchSuggestions = true
        val shown = shownBeforeTyping()
        assertTrue("The row and its app show: $shown", "Suggestions" in shown && "test.mail" in shown)
    }

    @Test fun suggestionsTurnedOffLeaveJustTheField() {
        Prefs.searchSuggestions = false
        val shown = shownBeforeTyping()
        assertTrue("Only the field shows: $shown", shown.none { it.isNotBlank() })
    }

    // Robolectric names an app by its package.
    @Test fun manyMatchingAppsShowAFewThenMoreOnRequest() {
        repeat(10) { launcherApp(context, "Alpha $it") }
        withSearch { _, search ->
            typeInto(search, "alpha")
            // The apps load on a background thread too; Search matches again once they're in.
            idleUntil { texts(search).any { it.startsWith("test.alpha") } }
            val shown = texts(search)
            assertEquals("A few apps show: $shown", app.chronotif.core.AppMatch.SHOWN, shown.count { it.startsWith("test.alpha") })
            val more = context.getString(app.chronotif.R.string.search_show_more, 10 - app.chronotif.core.AppMatch.SHOWN)
            assertTrue("The rest are a tap away: $shown", more in shown)
            views(search).filterIsInstance<android.widget.TextView>().first { it.text.toString() == more }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val all = texts(search)
            assertEquals("All of them after Show more: $all", 10, all.count { it.startsWith("test.alpha") })
            assertTrue(all.none { it.startsWith("Show more") })
        }
    }

    @Test fun currencyConvertsWithSavedRates() {
        Prefs.currencyRates = true
        Prefs.exchangeRates = "2026-11-18;USD=1.05,IDR=17325"
        Prefs.exchangeRatesFetchedAt = System.currentTimeMillis()
        val shown = shownFor("100 usd to idr")
        assertTrue("$shown", "1,650,000 IDR" in shown)
        assertTrue("$shown", "100.00 USD =" in shown)
        assertTrue("$shown", shown.any { it.startsWith("European Central Bank rate") })
    }

    @Test fun aCurrencyTheEcbLacksConvertsWholeWithWiderRates() {
        // ADR 0052: RUB isn't in the ECB's file, so the pair takes both rates from Wider rates.
        Prefs.currencyRates = true
        Prefs.exchangeRates = "2026-11-18;USD=1.05,IDR=17325"
        Prefs.exchangeRatesFetchedAt = System.currentTimeMillis()
        Prefs.widerRates = "2026-11-18;USD=1.10,RUB=88.0,BTC=0.00002"
        Prefs.widerRatesFetchedAt = System.currentTimeMillis()
        val shown = shownFor("1000 rub in usd")
        assertTrue("$shown", "12.50 USD" in shown)
        assertTrue("$shown", shown.any { it.startsWith("currency-api rate") })
        val coin = shownFor("1 usd to btc")
        assertTrue("$coin", "0.00001818 BTC" in coin)
    }

    @Test fun aCoinAnswersWithLivePricesAndTheDaysFiatRate() {
        // ADR 0052: Binance's live ETH price in euros, then the ECB's euro to rupiah, both named.
        Prefs.currencyRates = true
        Prefs.exchangeRates = "2026-11-18;USD=1.05,IDR=17000"
        Prefs.exchangeRatesFetchedAt = System.currentTimeMillis()
        Prefs.liveRates = java.time.Instant.now().toString() + ";ETH=0.001,BTC=0.00002"
        Prefs.liveRatesFetchedAt = System.currentTimeMillis()
        val shown = shownFor("1 eth to idr")
        assertTrue("$shown", "17,000,000 IDR" in shown)
        assertTrue("$shown", shown.any { it.startsWith("Binance price, ") && "European Central Bank rate" in it })
        val euros = shownFor("0.01 btc to eur")
        assertTrue("$euros", "500.00 EUR" in euros)
        assertTrue("$euros", euros.any { it.startsWith("Binance price, ") && "rate" !in it })
    }

    @Test fun aCoinFallsBackToTheDaysRateWhenBinanceFails() {
        // A file URL isn't HTTP, so the live fetch fails at once instead of reaching the network.
        app.chronotif.ExchangeRates.liveSource = "file:///nowhere"
        try {
            Prefs.currencyRates = true
            Prefs.liveRates = null
            Prefs.liveRatesFetchedAt = 0L
            Prefs.widerRates = "2026-11-18;USD=1.10,BTC=0.00002"
            Prefs.widerRatesFetchedAt = System.currentTimeMillis()
            withSearch { _, search ->
                typeInto(search, "0.01 btc to usd")
                idleUntil { "550.00 USD" in texts(search) }
                // Past the typing pause: the live fetch runs, fails, and the day's rate stays.
                repeat(100) {
                    shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
                    Thread.sleep(10)
                }
                val shown = texts(search)
                assertTrue("$shown", "550.00 USD" in shown)
                assertTrue("$shown", shown.any { it.startsWith("currency-api rate") })
                assertTrue("$shown", shown.none { it.startsWith("Couldn") || it.startsWith("Binance") })
                assertNull(Prefs.liveRates)
            }
        } finally {
            app.chronotif.ExchangeRates.liveSource = app.chronotif.core.Money.LIVE_URL
        }
    }

    @Test fun aTwoHourOldLivePriceStillAnswersOverAnOlderDaysRate() {
        // ADR 0052: no age limit; the newer of the two answers.
        Prefs.currencyRates = true
        Prefs.liveRates = java.time.Instant.now().minus(java.time.Duration.ofHours(2)).toString() + ";BTC=0.00002"
        Prefs.liveRatesFetchedAt = System.currentTimeMillis()
        Prefs.widerRates = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(2).toString() + ";USD=1.10,BTC=0.00004"
        Prefs.widerRatesFetchedAt = System.currentTimeMillis()
        val shown = shownFor("0.01 btc to eur")
        assertTrue("$shown", "500.00 EUR" in shown)
        assertTrue("$shown", shown.any { it.startsWith("Binance price, ") })
    }

    @Test fun aDaysRateNewerThanTheLivePriceAnswers() {
        Prefs.currencyRates = true
        Prefs.liveRates = java.time.Instant.now().minus(java.time.Duration.ofDays(3)).toString() + ";BTC=0.00004"
        Prefs.liveRatesFetchedAt = System.currentTimeMillis()
        Prefs.widerRates = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(1).toString() + ";USD=1.10,BTC=0.00002"
        Prefs.widerRatesFetchedAt = System.currentTimeMillis()
        val shown = shownFor("0.01 btc to usd")
        assertTrue("$shown", "550.00 USD" in shown)
        assertTrue("$shown", shown.any { it.startsWith("currency-api rate") })
    }

    /** Opens Search, types [query], waits for [ready] to show, and taps the deepest clickable view showing [row]. */
    private fun tapRow(query: String, ready: String, row: String = ready): android.content.Intent? = withSearch { controller, search ->
        typeInto(search, query)
        idleUntil { ready in texts(search) }
        views(search).last { it.hasOnClickListeners() && row in texts(it) }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(controller.get()).nextStartedActivity ?: shadowOf(context as Application).nextStartedActivity
    }

    @Test fun aTypedTimerStartsInTheClockAppWithoutOpeningIt() {
        val started = tapRow("timer 10 min", "Tap to start")!!
        assertEquals(android.provider.AlarmClock.ACTION_SET_TIMER, started.action)
        assertEquals(600, started.getIntExtra(android.provider.AlarmClock.EXTRA_LENGTH, 0))
        assertTrue(started.getBooleanExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false))
    }

    @Test fun aTypedAlarmIsSetForTheMorningUnlessItSaysPm() {
        val started = tapRow("alarm 6:30 pm", "Alarm")!!
        assertEquals(android.provider.AlarmClock.ACTION_SET_ALARM, started.action)
        assertEquals(18, started.getIntExtra(android.provider.AlarmClock.EXTRA_HOUR, -1))
        assertEquals(30, started.getIntExtra(android.provider.AlarmClock.EXTRA_MINUTES, -1))
    }

    @Test fun aNumberNoContactHasCanStillBeCalled() {
        val shown = shownFor("0812 3456 7890")
        assertTrue("$shown", "Not in your contacts" in shown)
        assertTrue("Not a sum: $shown", shown.none { it.startsWith("= ") })
        val started = tapRow("0812 3456 7890", "Not in your contacts")!!
        assertEquals("Call from Search is off: the dialer opens", android.content.Intent.ACTION_DIAL, started.action)
        assertEquals("081234567890", started.data!!.schemeSpecificPart)
    }

    @Test fun anInstalledStoreGetsARowUnderTheWeb() {
        assertTrue(shownFor("chess").none { it.startsWith("Search com.android.vending") })
        launcherApp(context, "Play Store", pkg = "com.android.vending")
        // Robolectric names an app by its package.
        val started = tapRow("chess", "Search com.android.vending")!!
        assertEquals("com.android.vending", started.`package`)
        assertEquals("market://search?q=chess&c=apps", started.dataString)
    }

    @Test fun openedAgainWithAKeywordItGoesInTheFieldOfTheSearchThatIsUp() = withSearch { controller, search ->
        controller.newIntent(SearchActivity.intent(context, "yt "))
        assertEquals("yt ", field(search).text.toString())
    }

    @Test fun withNoAppToOpenTheWebSearchStaysAndSaysSo() = withSearch { controller, search ->
        shadowOf(context as Application).checkActivities(true)
        typeInto(search, "newjeans")
        views(search).last { it.hasOnClickListeners() && "Search the web for “newjeans”" in texts(it) }.performClick()
        assertTrue("Search stays", !controller.get().isFinishing)
        assertEquals(context.getString(app.chronotif.R.string.search_no_app), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun theWhatsAppButtonShowsOnlyForANumberWhatsAppCanReach() {
        launcherApp(context, "WhatsApp", pkg = "com.whatsapp")
        fun offered(number: String) = withSearch { _, search ->
            typeInto(search, "whatsapp")
            idleUntil { "com.whatsapp" in texts(search) } // The apps are in.
            field(search).setText(number)
            idleUntil { context.getString(app.chronotif.R.string.search_number) in texts(search) }
            views(search).any { it.contentDescription?.endsWith("com.whatsapp") == true }
        }
        assertTrue("A whole number", offered("+62 812 3456 7890"))
        assertTrue("One without its area code", !offered("5550123"))
    }

    @Config(qualifiers = "w360dp-h400dp")
    @Test fun lateDataLeavesTheResultsWhereTheyWereScrolled() {
        repeat(10) { launcherApp(context, "Alpha $it") }
        withSearch { _, search ->
            typeInto(search, "alpha")
            idleUntil { texts(search).any { it.startsWith("test.alpha") } }
            shadowOf(Looper.getMainLooper()).idle()
            val scroll = views(search).filterIsInstance<android.widget.ScrollView>().single()
            scroll.scrollTo(0, 60)
            assertEquals("Room to scroll", 60, scroll.scrollY)
            val row = views(scroll).last { it.hasOnClickListeners() }
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(search, "refreshWhenShown")
            idleUntil { !row.isAttachedToWindow }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Laid out again", !row.isAttachedToWindow)
            assertEquals(60, scroll.scrollY)
        }
    }

    // --- Definitions (ADR 0026) ---

    private fun withDictionary() {
        Prefs.definitions = true
        app.chronotif.DictionaryFixture.install(context)
    }

    @Test fun aBareWordsDefinitionShowsBelowTheAppsAndAboveTheWeb() {
        withDictionary()
        // Robolectric names an app by its package.
        launcherApp(context, "Camera", pkg = "camera")
        withSearch { _, search ->
            typeInto(search, "camera")
            // The app and the Definition's own headword both read "camera", and the app list loads on its own thread.
            idleUntil { texts(search).count { it == "camera" } == 2 }
            val shown = texts(search).filter { it.isNotBlank() }
            val app = shown.indexOf("camera")
            val title = shown.indexOf("Definition")
            val sense = shown.indexOf("a device that takes photographs")
            val web = shown.indexOfFirst { it.startsWith("Search the web for") }
            assertTrue("The app first, then the Definition, then the web: $shown", app in 0 until title && title < sense && sense < web)
        }
    }

    // ADR 0061: favourites show before typing; a keyword offers its action with the rest as its text.
    @Test fun favouriteActionsShowBeforeTypingAndAKeywordOffersItsAction() {
        val lights = app.chronotif.core.CustomAction("1", "Lights off", app.chronotif.core.CustomAction.Kind.REQUEST,
            keyword = "lights", favourite = true, target = "https://home.example/off")
        val transcribe = app.chronotif.core.CustomAction("2", "Transcribe", app.chronotif.core.CustomAction.Kind.LINK,
            keyword = "yt", favourite = true, target = "https://t.example/?v={url}")
        app.chronotif.CustomActions.save(context, listOf(lights, transcribe))
        try {
            withSearch { _, search ->
                idleUntil { "Lights off" in texts(search) }
                val cell = views(search).first { it.contentDescription == "Transcribe" }
                assertTrue("The favourite shows before typing", cell.isShown)
                // Transcribe takes text, so a tap with none typed puts its keyword in the field.
                cell.performClick()
                assertEquals("yt ", field(search).text.toString())
                typeInto(search, "yt https://youtu.be/abc")
                idleUntil { "With “https://youtu.be/abc”" in texts(search) }
                val shown = texts(search).filter { it.isNotBlank() }
                assertTrue("$shown", "With “https://youtu.be/abc”" in shown)
                assertTrue("Only the keyword's action: $shown", "Lights off" !in shown.dropWhile { it != "With “https://youtu.be/abc”" })
            }
        } finally {
            app.chronotif.CustomActions.save(context, emptyList())
        }
    }

    // ADR 0066: the Tutorial's Actions part offers its samples in place of the library, and sends nothing.
    @Test fun theTutorialsActionsPartShowsItsSamplesInsteadOfTheLibrary() {
        val lights = app.chronotif.core.CustomAction("1", "Lights off", app.chronotif.core.CustomAction.Kind.REQUEST,
            favourite = true, target = "https://home.example/off")
        app.chronotif.CustomActions.save(context, listOf(lights))
        val run = app.chronotif.Tutorial.start(context, app.chronotif.Tutorial.Part.ACTIONS)
        app.chronotif.Tutorial.shown(app.chronotif.Tutorial.Surface.SCREEN, true)
        app.chronotif.Tutorial.next(context)
        try {
            withSearch { _, search ->
                idleUntil { "Transcribe" in texts(search) }
                val before = texts(search)
                assertTrue("$before", "Wi-Fi address" in before && "Lights off" !in before)
                typeInto(search, "yt https://youtu.be/abc123")
                idleUntil { "With “https://youtu.be/abc123”" in texts(search) }
                views(search).last { it.hasOnClickListeners() && "With “https://youtu.be/abc123”" in texts(it) }.performClick()
                assertTrue("The keyword step counts", run.tried)
                assertTrue("and says what would be sent", texts(search).any { "nothing is sent" in it && "transcribe.example" in it })
            }
        } finally {
            app.chronotif.CustomActions.save(context, emptyList())
        }
    }

    @Test fun defineShowsTheDefinitionFirstWithAFewSensesThenTheRest() {
        withDictionary()
        withSearch { _, search ->
            typeInto(search, "define bank")
            val shown = texts(search).filter { it.isNotBlank() }
            // The favourite actions and suggestions blocks stay laid out, hidden, above the results.
            assertEquals("The word heads the results: $shown", "bank", shown.first { it != "Suggestions" && it != "Actions" })
            assertTrue("$shown", "/bæŋk/" in shown && "noun" in shown)
            assertTrue("$shown", "“they pulled the canoe up on the bank”" in shown)
            assertTrue("Three senses at first: $shown", "a long ridge or pile" in shown && "a supply or stock held in reserve" !in shown)
            assertTrue("No verb yet: $shown", "verb" !in shown)
            views(search).filterIsInstance<android.widget.TextView>().first { it.text.toString() == "Show more (2)" }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val all = texts(search)
            assertTrue("$all", "a supply or stock held in reserve" in all && "verb" in all && "do business with a bank" in all)
        }
    }

    @Test fun aFormOfAWordSaysWhichWord() {
        withDictionary()
        val shown = shownFor("geese")
        assertTrue("$shown", "geese is a form of goose" in shown)
        assertTrue("$shown", "goose" in shown)
    }

    @Test fun defineWithoutTheDictionaryOffersToGetIt() {
        Prefs.definitions = false
        val shown = shownFor("define bank")
        assertTrue("$shown", "Get definitions" in shown)
        assertTrue("A bare word asks nothing without it: $shown", shownFor("bank").none { it == "Get definitions" || it == "Definition" })
    }

    @Test fun defineAWordTheDictionaryLacksSaysSo() {
        withDictionary()
        assertTrue(shownFor("define chronotif").contains("No definition"))
    }

    // --- Japanese and Chinese Definitions (ADR 0112)

    private fun withJapaneseAndChinese() {
        Prefs.definitionsJapanese = true
        Prefs.definitionsChinese = true
        app.chronotif.DictionaryFixture.installJapanese(context)
        app.chronotif.DictionaryFixture.installChinese(context)
    }

    @Test fun aWordInBothLanguagesHasACardForEach() {
        withJapaneseAndChinese()
        val shown = shownFor("大学").filter { it.isNotBlank() }
        val at = listOf("Japanese", "だいがく", "Chinese", "大學 · dà xué").map(shown::indexOf)
        assertTrue("Japanese then Chinese, each with its reading: $shown", -1 !in at && at == at.sorted())
        assertTrue("Kana is only Japanese", "Chinese" !in shownFor("はし"))
    }

    @Test fun wordsThatSoundAlikeShareTheCardAndShowMoreHasTheRest() {
        withJapaneseAndChinese()
        withSearch { _, search ->
            typeInto(search, "はし")
            val shown = texts(search)
            assertTrue("$shown", listOf("橋", "端", "箸", "bridge", "end; tip; edge", "chopsticks").all { it in shown } && "beginning" !in shown)
            views(search).filterIsInstance<android.widget.TextView>().first { it.text.toString() == "Show more (1)" }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("${texts(search)}", "beginning" in texts(search))
        }
    }

    @Test fun pinyinAndRomajiNeedDefineAndComeAfterEnglish() {
        withDictionary()
        withJapaneseAndChinese()
        assertTrue("A bare word is English", shownFor("taberu").none { it == "食べる" })
        assertTrue("食べる" in shownFor("define taberu"))
        assertTrue("你好" in shownFor("define nihao"))
        assertTrue("食べました is a form of 食べる" in shownFor("食べました"))
    }

    @Test fun defineOffersTheDictionariesThatMightHaveTheWord() {
        val kana = shownFor("define 食べる")
        assertEquals("$kana", 1, kana.count { it == "Get definitions" })
        assertTrue("$kana", kana.any { it.startsWith("Tap to download the Japanese dictionary") })
        assertEquals("Either could have it", 2, shownFor("define 猫").count { it == "Get definitions" })
        assertEquals("Latin letters offer English", 1, shownFor("define taberu").count { it == "Get definitions" })
        assertTrue("A bare word offers nothing", "Get definitions" !in shownFor("猫"))
    }
}
