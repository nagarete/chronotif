// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import app.chronotif.BrowserTabs
import app.chronotif.PrivateTab
import app.chronotif.CalendarEvent
import app.chronotif.Contact
import app.chronotif.CustomActions
import app.chronotif.ClockActions
import app.chronotif.Dictionary
import app.chronotif.Tutorial
import app.chronotif.ExchangeRates
import app.chronotif.Files
import app.chronotif.FoundFile
import app.chronotif.Handoff
import app.chronotif.Launchables
import app.chronotif.Launchable
import app.chronotif.PersonalData
import app.chronotif.R
import app.chronotif.Prefs
import app.chronotif.SettingsPages
import app.chronotif.core.ActionMatch
import app.chronotif.core.Answer
import app.chronotif.core.CustomAction
import app.chronotif.core.AppMatch
import app.chronotif.core.ClockCommand
import app.chronotif.core.Definitions
import app.chronotif.core.Money
import app.chronotif.core.Numbers
import app.chronotif.core.PersonalMatch
import app.chronotif.core.TypedNumber
import app.chronotif.core.Usage
import app.chronotif.core.WebQuery

/**
 * Search (ADR 0008, ADR 0023, ADR 0026, ADR 0038, ADR 0061), laid over the panel, the lock-screen view or its own
 * window. Before typing: the favourite Custom actions and the apps that notified most recently. Typing: the
 * Custom actions whose keyword or name it matches, an answer (math, units, time
 * in a place, a timer or alarm, a `define …`), apps, contacts or a typed number, Settings pages,
 * calendar events, Files, a bare word's Definition and, last, the web row, the private row and the hand-off rows. It
 * never searches notifications. Opening anything goes through [NotifList.Host.guarded], so on the
 * lock screen it unlocks first; copying an answer, setting a timer or alarm and reading a
 * Definition don't. Contacts, events and Files show while locked, unless the lock screen hides
 * content; Definitions always show.
 */
@SuppressLint("ViewConstructor")
class SearchOverlay private constructor(
    context: Context,
    private val host: NotifList.Host,
    initialQuery: String,
    private val onClosed: () -> Unit,
) : FrameLayout(context), Overlay {

    companion object {
        /**
         * Where typed queries are matched: off the main thread, so a phone with thousands of
         * contacts or hundreds of apps still types smoothly. Its own lane, so a slow system call
         * on [app.chronotif.Background] never holds up results.
         */
        private val lane = app.chronotif.Lane("chronotif-search")

        /** Where Android's file index is asked, so a slow answer holds nothing else up (ADR 0103). */
        private val filesLane = app.chronotif.Lane("chronotif-search-files")

        /** How long everything else waits for Files, to show together with them. */
        private const val FILES_WAIT = 100L

        /** The file answers kept while Search is on screen, for a word typed on or deleted from. */
        private const val ANSWERS_KEPT = 24

        /**
         * Lays Search over [anchor]'s window. Nothing happens if something already covers it, except
         * a Search that is closing: a fresh one takes its place, and the old one's onClosed never runs.
         */
        fun show(anchor: View, host: NotifList.Host, query: String = "", onClosed: () -> Unit = {}): SearchOverlay? {
            val root = anchor.rootView as? ViewGroup ?: return null
            val going = closingIn(root)
            if ((0 until root.childCount).any { root.getChildAt(it).let { v -> v is Overlay && v !== going } }) return null
            val v = SearchOverlay(anchor.context, host, query, onClosed)
            if (going != null) {
                // Cancelled, the fade's end action doesn't run.
                going.animate().cancel()
                v.fadeFrom = going.alpha
                root.removeView(going)
            }
            root.addView(v, ViewGroup.LayoutParams(-1, -1))
            return v
        }

        /** Whether [anchor]'s window has a Search still fading out. */
        fun isClosing(anchor: View): Boolean = (anchor.rootView as? ViewGroup)?.let(::closingIn) != null

        private fun closingIn(root: ViewGroup): SearchOverlay? =
            (0 until root.childCount).firstNotNullOfOrNull { (root.getChildAt(it) as? SearchOverlay)?.takeIf { s -> s.closing } }
    }

    private val pal = Palette(context)
    private val column = LinearLayout(context)
    private val suggestionsBlock = LinearLayout(context)
    /** The favourite Custom actions, before typing (ADR 0061). */
    private val favouritesBlock = LinearLayout(context)
    private val favouritesRows = LinearLayout(context)
    /** A Custom action's reply, over the field, until it's tapped away or Search closes. */
    private val actionAnswer = LinearLayout(context)
    private val actionAnswerTitle = Ui.text(context, 13f, pal.textSecondary, lines = 1)
    private val actionAnswerText = Ui.text(context, 17f, pal.text, bold = true, lines = 4)
    /** The Custom actions library, read off the main thread when Search opens. */
    private var actions: List<CustomAction> = emptyList()
    private val suggestionsRow = LinearLayout(context)
    private val resultsScroll = ScrollView(context)
    /** Answer, apps, contacts, Settings pages, events, Files, a Definition and the web rows, each its own card, in that order. */
    private val results = LinearLayout(context)
    private val numbers = Numbers(context.resources.configuration.locales[0])
    private val spacer = View(context)
    private val field = EditText(context)
    private val fieldBox = LinearLayout(context)
    private var apps: List<Launchable> = emptyList()
    /** Search's lists with their names folded once. Only read and written on [lane]. */
    private var appKeys: List<AppKey> = emptyList()
    private var contactKeys: List<ContactKey> = emptyList()
    private var eventKeys: List<EventKey> = emptyList()
    /** The default browser's private tab, under the web row; null when it has none other apps can open. */
    private var privateTab: PrivateTab? = null
    /** The latest query handed to [lane]; a match for an older one is dropped. */
    @Volatile private var asked = 0
    /** What's on screen now, for "Show more" and Go. */
    private var shown: Found? = null
    /** "Show more" was tapped for this query's contacts. */
    private var allContacts = false
    /** "Show more" was tapped for this query's Files. */
    private var allFiles = false
    /** "Show more" was tapped for this query's Definition. */
    private var allSenses = false
    /** The dictionary's state when the results were last laid out; a change lays them out again. */
    private var dictionaryState: Dictionary.State? = null
    /** The download's percentage on a Definition card that's waiting for it. */
    private var progressLabel: TextView? = null
    /** Apps showing for this query; "Show more" adds [AppMatch.MORE]. */
    private var appsShown = AppMatch.SHOWN
    private var shownQuery = ""
    private var closing = false
    /** Where the fade in starts: above 0 when it took the place of one still fading out. */
    private var fadeFrom = 0f
    private var keyboardUp = false
    /** Data arrived while off screen; shown once back on it. */
    private var stale = false
    /** Off screen since being shown, so a late match waits for the return instead of loading thumbnails. */
    private var away = false
    /** Stops the thumbnails still loading for the rows on screen. */
    private var thumbnailLoads = ArrayList<() -> Boolean>()

    private class AppKey(val app: Launchable, val key: AppMatch.Key)
    private class ContactKey(val contact: Contact, val key: AppMatch.Key, val digits: List<String>)
    private class EventKey(val event: CalendarEvent, val key: AppMatch.Key)

    /** One query to Android's file index. [answer] stays null when it was stopped or failed. */
    private class FileSearch(val query: String) {
        val signal = CancellationSignal()
        /** Only touched on [lane]. */
        var started = false
        var ended = false
        var answer: Files.Answer? = null
    }

    /** The file query for what's typed now; stopped once anything else is. */
    private var fileSearch: FileSearch? = null
    /** Earlier answers from the file index, dropped when Search leaves the screen. */
    @Volatile private var fileAnswers: List<Files.Answer> = emptyList()
    /** The Files on screen, their card, and where in [results] it goes. */
    private var files: List<FoundFile> = emptyList()
    private var filesCard: View? = null
    private var filesAt = 0
    /** Matches held back for their Files, and since when results have been: typing on doesn't start the wait again. */
    private var waiting: Found? = null
    private var waitingSince = 0L
    private val stopWaiting = Runnable { waiting?.let(::lay) }
    private var fingerOnResults = false
    private var lastScrollY = -1
    private val joinWhenStill = Runnable(::joinFiles)

    /** What matched one query, found on [lane]. */
    private class Found(
        val query: String,
        val apps: List<Launchable>,
        val people: List<Contact>,
        val pages: List<SettingsPages.Page>,
        val events: List<CalendarEvent>,
        /** Files are on and may show, so [FileSearch] looks for them. */
        val wantsFiles: Boolean,
        val hidePersonal: Boolean,
        /** What the query asks to define, if it's a word at all, and what the dictionary has for it. */
        val ask: Definitions.Ask?,
        val definition: Definitions.Found?,
    )

    private val back = if (Build.VERSION.SDK_INT >= 33) OnBackInvokedCallback { back() } else null

    /** Told when exchange rates arrive; one object, so [ExchangeRates.cancel] can forget it. */
    private val ratesArrived: () -> Unit = ::refreshWhenShown

    /** The answer on screen is a coin's, which wants live prices (ADR 0052). */
    private var liveWanted = false

    init {
        // The Backdrop's dim as set under Appearance (ADR 0041): the one kept for a blur over a
        // blurred window, else the one kept for none, as over the lock-screen view's sharp wallpaper.
        setBackgroundColor((Backdrop.dim(pal.overBlur) * 255).toInt() shl 24)
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
        // Taps on empty space close it.
        setOnClickListener { close() }

        column.orientation = LinearLayout.VERTICAL
        column.setPadding(dp(12), 0, dp(12), 0)

        favouritesBlock.orientation = LinearLayout.VERTICAL
        favouritesBlock.addView(Ui.text(context, 13f, pal.onScrimSecondary, bold = true, lines = 1).apply {
            setText(R.string.actions_heading)
            Ui.shadow(this)
            setPadding(dp(8), 0, dp(8), dp(8))
        })
        favouritesRows.apply {
            orientation = LinearLayout.VERTICAL
            background = pal.card(pal.corner())
            setPadding(dp(6), dp(12), dp(6), dp(10))
            isClickable = true
        }
        favouritesBlock.addView(favouritesRows, Ui.lp())
        favouritesBlock.visibility = GONE
        column.addView(favouritesBlock, Ui.lp().apply { bottomMargin = dp(12) })

        suggestionsBlock.orientation = LinearLayout.VERTICAL
        suggestionsBlock.addView(Ui.text(context, 13f, pal.onScrimSecondary, bold = true, lines = 1).apply {
            setText(R.string.search_suggestions)
            Ui.shadow(this)
            setPadding(dp(8), 0, dp(8), dp(8))
        })
        suggestionsRow.apply {
            orientation = LinearLayout.HORIZONTAL
            background = pal.card(pal.corner())
            setPadding(dp(6), dp(12), dp(6), dp(10))
            isClickable = true // Taps between icons don't fall through and close.
        }
        suggestionsBlock.addView(suggestionsRow, Ui.lp())
        suggestionsBlock.visibility = GONE
        column.addView(suggestionsBlock, Ui.lp())

        results.orientation = LinearLayout.VERTICAL
        resultsScroll.apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = OVER_SCROLL_NEVER
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                // Taps below the results close it, as on the backdrop.
                setOnClickListener { close() }
                addView(results, Ui.lp())
            }, LayoutParams(-1, -2))
            visibility = GONE
        }
        column.addView(resultsScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        // Keeps the field at the bottom while only the suggestions show.
        column.addView(spacer, LinearLayout.LayoutParams(-1, 0, 1f))

        fieldBox.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pal.card(pal.corner(14))
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_search)
                imageTintList = ColorStateList.valueOf(pal.textSecondary)
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
            addView(field, LinearLayout.LayoutParams(0, dp(44), 1f))
            setOnClickListener { focusField() }
        }
        field.apply {
            background = null
            setPadding(0, 0, 0, 0)
            textSize = 17f
            setTextColor(pal.text)
            setHintTextColor(pal.textSecondary)
            setHint(R.string.search_hint)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = refresh()
            })
            // Go sets a typed timer or alarm, else opens the top app, or goes to the web when no app matches.
            setOnEditorActionListener { _, id, _ ->
                if (id != EditorInfo.IME_ACTION_GO) return@setOnEditorActionListener false
                val q = text.toString()
                val clock = (Answer.of(q, numbers) as? Answer.Clock)?.command
                // A typed keyword runs its action, with the rest as its text (ADR 0061).
                val keyword = ActionMatch.search(actions, q).firstOrNull { it.keyword }
                if (keyword != null) {
                    runAction(keyword)
                } else if (clock != null) {
                    setClock(clock)
                } else if (AppMatch.fold(q).isNotEmpty()) {
                    val top = shown?.takeIf { it.query == q }?.apps?.firstOrNull()
                        ?: AppMatch.search(apps, q) { it.label }.firstOrNull()
                    top?.let(::open) ?: openWeb(q)
                }
                true
            }
        }
        actionAnswer.apply {
            orientation = LinearLayout.VERTICAL
            background = pal.pressableCard(pal.corner())
            setPadding(dp(18), dp(12), dp(18), dp(14))
            addView(actionAnswerTitle, Ui.lp())
            addView(actionAnswerText.apply { setTextIsSelectable(false) }, Ui.lp().apply { topMargin = dp(2) })
            visibility = GONE
            // Tapping copies the reply, as an answer's card does, and puts it away.
            setOnClickListener {
                copy(actionAnswerText.text.toString())
                visibility = GONE
            }
        }
        column.addView(actionAnswer, Ui.lp().apply { topMargin = dp(12) })
        column.addView(fieldBox, Ui.lp().apply { topMargin = dp(12); bottomMargin = dp(10) })

        addView(column, LayoutParams(-1, -1))
        setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            keyboardUp = insets.isVisible(WindowInsets.Type.ime())
            column.setPadding(bars.left + dp(12), bars.top + dp(16), bars.right + dp(12), maxOf(bars.bottom, ime.bottom))
            insets
        }

        if (initialQuery.isNotEmpty()) {
            field.setText(initialQuery)
            field.setSelection(initialQuery.length)
        }
        val app = context.applicationContext
        // Settings pages are looked up before the first letter, not on it.
        lane.run { runCatching { SettingsPages.prepare(app) } }
        // The default browser can change between openings, so it's asked once per opening.
        lane.run({ runCatching { BrowserTabs.private(app) }.getOrNull() }) { tab ->
            privateTab = tab
            if (tab != null && shown != null) refreshWhenShown()
        }
        loadApps()
        // The Tutorial's Actions part offers its sample actions in place of the library (ADR 0066).
        val samples = Tutorial.sampleActions(context)
        if (samples != null) actions = samples
        else CustomActions.load(context) { list ->
            actions = list.filter { it.complete }
            if (actions.isNotEmpty()) refreshWhenShown()
        }
        PersonalData.contacts(context) { list ->
            if (list.isEmpty()) return@contacts
            lane.run({
                contactKeys = list.map { c -> ContactKey(c, AppMatch.Key(c.name), c.numbers.map { n -> n.filter(Char::isDigit) }) }
            }) { refreshWhenShown() }
        }
        PersonalData.events(context) { list ->
            if (list.isEmpty()) return@events
            lane.run({ eventKeys = list.map { EventKey(it, AppMatch.Key(it.title)) } }) { refreshWhenShown() }
        }
    }

    private fun locked(c: Context) = c.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked

    private fun locked() = locked(context)

    private fun loadApps() = Launchables.load(context) { list ->
        apps = list
        lane.run({ appKeys = list.map { AppKey(it, AppMatch.Key(it.label)) } }) { refreshWhenShown() }
    }

    /**
     * For data that arrives later: its window may have gone (the lock-screen view finished, the
     * Panel closed) with Search still in it, and rebuilding the results then is wasted work.
     */
    private fun refreshWhenShown() {
        if (isAttachedToWindow) refresh() else stale = true
    }

    private fun refresh() {
        if (closing) return
        val query = field.text.toString()
        val ask = ++asked
        waiting = null
        removeCallbacks(stopWaiting)
        // Stopped before the next one is asked, so the newest never waits behind it.
        if (fileSearch?.let { it.query == query && !(it.ended && it.answer == null) } != true) stopFiles()
        if (away) {
            stale = true
            return
        }
        if (AppMatch.fold(query).isEmpty()) {
            shown = null
            waitingSince = 0
            stopFiles()
            stopThumbnails()
            resultsScroll.visibility = GONE
            spacer.visibility = VISIBLE
            // With Suggestions off the field sits alone at the bottom, as when no app has notified yet.
            val picks = if (Prefs.searchSuggestions) Launchables.suggestions(apps) else emptyList()
            suggestionsBlock.visibility = if (picks.isEmpty()) GONE else VISIBLE
            suggestionsRow.removeAllViews()
            for (a in picks) suggestionsRow.addView(cell(a), LinearLayout.LayoutParams(0, -2, 1f))
            showFavourites()
            ExchangeRates.cancelLive(ratesArrived)
            // Keep four columns, so fewer suggestions don't stretch apart.
            repeat(AppMatch.SUGGESTIONS - picks.size) {
                suggestionsRow.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            }
            return
        }
        val app = context.applicationContext
        // Typing faster than matching: only the latest query is matched, and only its result shows.
        val search = fileSearch ?: FileSearch(query).also { fileSearch = it }
        lane.run({
            val found = if (ask == asked) find(app, query, ask) else null
            if (found?.wantsFiles == true) findFiles(app, search)
            found
        }) { found ->
            if (found == null || ask != asked || closing) return@run
            if (away) stale = true else settle(found)
        }
    }

    /** Asks for [s]'s files on [filesLane]; called on [lane]. */
    private fun findFiles(c: Context, s: FileSearch) {
        if (s.started) return
        s.started = true
        filesLane.run({ if (s.signal.isCanceled) null else Files.search(c, s.query, s.signal, fileAnswers) }) { answer ->
            if (s !== fileSearch) return@run
            s.ended = true
            s.answer = answer
            if (answer != null) fileAnswers = (fileAnswers + answer).takeLast(ANSWERS_KEPT)
            lastScrollY = -1
            waiting?.let(::lay) ?: joinFiles()
        }
    }

    /** Stops the file query; true when it hadn't ended. */
    private fun stopFiles(): Boolean {
        val s = fileSearch ?: return false
        fileSearch = null
        s.signal.cancel()
        return !s.ended
    }

    /** Shows [found] with its Files, or without them once they've kept results waiting for [FILES_WAIT] (ADR 0103). */
    private fun settle(found: Found) {
        if (!found.wantsFiles) stopFiles()
        if (fileSearch?.ended != false) return lay(found)
        val now = SystemClock.uptimeMillis()
        if (waitingSince == 0L) waitingSince = now
        val left = waitingSince + FILES_WAIT - now
        if (left <= 0) return lay(found)
        waiting = found
        postDelayed(stopWaiting, left)
    }

    /** Shows [found] with the Files known so far: the index's answer, else what earlier answers hold for it. */
    private fun lay(found: Found) {
        waiting = null
        waitingSince = 0
        removeCallbacks(stopWaiting)
        files = when {
            !found.wantsFiles -> emptyList()
            else -> fileSearch?.answer?.files
                ?: Files.narrow(fileAnswers, found.query)?.files
                ?: files.takeIf { shown?.query == found.query }.orEmpty()
        }
        show(found)
    }

    /**
     * Puts Files that came after the rest in their place, and touches nothing else. It waits for a
     * finger on the results to lift and for scrolling to stop. Rows under the top of the screen
     * stay where they are when the card goes in above them.
     */
    private fun joinFiles() {
        val query = shown?.takeIf { it.wantsFiles }?.query ?: return
        val found = fileSearch?.takeIf { it.query == query }?.answer?.files ?: return
        if (found == files || fingerOnResults) return
        val y = resultsScroll.scrollY
        if (y != lastScrollY) {
            lastScrollY = y
            removeCallbacks(joinWhenStill)
            postOnAnimation(joinWhenStill)
            return
        }
        files = found
        val oldLoads = thumbnailLoads
        thumbnailLoads = ArrayList()
        val below = results.getChildAt(filesAt + if (filesCard == null) 0 else 1)
        val rows = (filesCard as? ViewGroup)?.let { card -> (0 until card.childCount).map(card::getChildAt) }.orEmpty()
        val focused = rows.firstOrNull { it.isFocused }?.tag
        val spoken = rows.firstOrNull { it.isAccessibilityFocused }?.tag
        filesCard?.let(results::removeView)
        addFilesCard()
        // The keyboard's and TalkBack's focus go to the new row of the file they were on.
        if (focused != null) filesCard?.findViewWithTag<View>(focused)?.requestFocus()
        if (spoken != null) filesCard?.findViewWithTag<View>(spoken)
            ?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        // After the new rows ask, so a file that's still there keeps the load it already had.
        oldLoads.forEach { it() }
        val top = below.top
        // At the very top the card shows instead: it would be hidden above otherwise.
        if (y > 0 && top <= y) below.addOnLayoutChangeListener(object : OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                v.removeOnLayoutChangeListener(this)
                resultsScroll.scrollBy(0, t - top)
            }
        })
    }

    private fun addFilesCard() {
        filesCard = if (files.isEmpty()) null else {
            val visible = if (allFiles) files else files.take(Files.SHOWN)
            val rows = visible.map(::fileRow) +
                listOfNotNull(if (visible.size < files.size) showMoreRow(files.size - visible.size) { allFiles = true }.apply { tag = "more" } else null)
            card(R.string.search_files, rows).also { results.addView(it, filesAt, cardLp()) }
        }
    }

    /** Matches [query] on [lane]; null once a newer query has been typed. */
    private fun find(c: Context, query: String, ask: Int): Found? {
        val folded = AppMatch.fold(query)
        val matched = AppMatch.rank(appKeys, folded) { it.key }.map { it.app }
        if (ask != asked) return null
        // While locked, contacts, events and Files show unless the lock screen hides content.
        val hidePersonal = locked(c) && app.chronotif.LockPolicy.hidesContent(c) &&
            (PersonalData.contactsOn(c) || PersonalData.calendarOn(c) || Files.on(c))
        val people = if (hidePersonal) emptyList()
        else PersonalMatch.rankContacts(contactKeys, query, { it.key }, { it.digits }).map { it.contact }
        if (ask != asked) return null
        val pages = runCatching { SettingsPages.search(c, query) }.getOrDefault(emptyList())
        val upcoming = if (hidePersonal) emptyList()
        else PersonalMatch.rankEvents(eventKeys, query, System.currentTimeMillis(), { it.event.id }, { it.key },
            { it.event.begin }, { it.event.end }).map { it.event }
        if (ask != asked) return null
        // A dictionary entry is nobody's, so it shows while locked whatever the lock screen hides.
        val define = Definitions.ask(query)
        val definition = define?.let { Dictionary.lookup(c, it.word) }
        return Found(query, matched, people, pages, upcoming, !hidePersonal && Files.on(c), hidePersonal, define, definition)
    }

    /** Stops the loading thumbnails of rows that are gone; true when any was still loading. */
    private fun stopThumbnails(): Boolean {
        val stopped = thumbnailLoads.count { it() }
        thumbnailLoads.clear()
        return stopped > 0
    }

    /** Lays out what [find] matched, under the answer and over the web row. */
    private fun show(found: Found) {
        val query = found.query
        shown = found
        suggestionsBlock.visibility = GONE
        favouritesBlock.visibility = GONE
        resultsScroll.visibility = VISIBLE
        spacer.visibility = GONE
        if (query != shownQuery) {
            allContacts = false
            allFiles = false
            allSenses = false
            appsShown = AppMatch.SHOWN
        }
        shownQuery = query
        val oldLoads = thumbnailLoads
        thumbnailLoads = ArrayList()
        results.removeAllViews()
        dictionaryState = Dictionary.state()
        progressLabel = null
        liveWanted = false
        // A keyword typed is asked for by name, so its action comes before everything else.
        val hits = ActionMatch.search(actions, query)
        if (hits.isNotEmpty()) results.addView(card(R.string.actions_heading, hits.map(::actionRow)), cardLp())
        Answer.of(query, numbers)?.let { a ->
            val card = when (a) {
                is Answer.Currency -> currencyCard(a.query)
                is Answer.Clock -> clockCard(a.command)
                is Answer.Define -> defineCard(a.word, found.definition)
                else -> answerCard(a)
            }
            card?.let {
                results.addView(it, cardLp())
                app.chronotif.Tutorial.notice(app.chronotif.TutorialSource.Event.ANSWER_SHOWN)
                if (a is Answer.Define) app.chronotif.Tutorial.notice(app.chronotif.TutorialSource.Event.DEFINE_SHOWN)
            }
        }
        if (!liveWanted) ExchangeRates.cancelLive(ratesArrived)
        // A short query can match hundreds of apps: a few show, and "Show more" adds the next ones.
        val apps = found.apps
        if (apps.isNotEmpty()) {
            val rows = apps.take(appsShown).map(::row) +
                listOfNotNull(if (apps.size > appsShown) showMoreRow(apps.size - appsShown) { appsShown += AppMatch.MORE } else null)
            results.addView(card(R.string.search_apps, rows), cardLp())
        }
        val people = found.people
        if (people.isNotEmpty()) {
            val visible = if (allContacts) people.take(PersonalMatch.CONTACTS_MAX) else people.take(PersonalMatch.CONTACTS_SHOWN)
            val rows = visible.map(::contactRow) +
                listOfNotNull(if (visible.size < people.size && !allContacts) showMoreRow(people.size - visible.size) { allContacts = true } else null)
            results.addView(card(R.string.search_contacts, rows), cardLp())
        }
        // A number no contact has can still be called or messaged.
        val typed = TypedNumber.of(query)
        if (typed != null && people.isEmpty()) {
            results.addView(card(null, listOf(numberRow(typed))), cardLp())
            app.chronotif.Tutorial.notice(app.chronotif.TutorialSource.Event.NUMBER_SHOWN)
        }
        if (found.pages.isNotEmpty()) results.addView(card(R.string.search_settings, found.pages.map(::settingsRow)), cardLp())
        if (found.events.isNotEmpty()) results.addView(card(R.string.search_calendar, found.events.map(::eventRow)), cardLp())
        filesAt = results.childCount
        addFilesCard()
        // A bare word's Definition sits low, so a word that's also an app's name (camera, clock) keeps the app first.
        val bare = found.definition?.takeIf { found.ask?.explicit == false }
        if (bare != null) results.addView(card(R.string.search_definition, listOf(definitionView(bare))), cardLp())
        if (found.hidePersonal) results.addView(card(null, listOf(unlockRow())), cardLp())
        results.addView(card(null, listOf(webRow(query)) + listOfNotNull(privateRow(query)) + handoffRows(query)), cardLp())
        // Last, so a file that's still in the results keeps the load it already had.
        oldLoads.forEach { it() }
        resultsScroll.scrollTo(0, 0)
    }

    private fun cardLp() = Ui.lp().apply { bottomMargin = dp(10) }

    /** The favourite Custom actions, four to a row like the suggestions, before anything is typed. */
    private fun showFavourites() {
        val favourites = actions.filter { it.favourite }
        favouritesBlock.visibility = if (favourites.isEmpty()) GONE else VISIBLE
        favouritesRows.removeAllViews()
        favourites.chunked(AppMatch.SUGGESTIONS).forEachIndexed { i, chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (a in chunk) row.addView(actionCell(a), LinearLayout.LayoutParams(0, -2, 1f))
            repeat(AppMatch.SUGGESTIONS - chunk.size) { row.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f)) }
            favouritesRows.addView(row, Ui.lp().apply { if (i > 0) topMargin = dp(10) })
        }
    }

    /** A favourite: its icon in a round tile, its name under it. */
    private fun actionCell(a: CustomAction): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = Ui.pressable(0, dp(14).toFloat(), pal.ripple)
        setPadding(dp(2), dp(4), dp(2), dp(4))
        val icon = ImageView(context).apply {
            background = Ui.rounded(pal.chip, dp(26).toFloat())
            val pad = if (a.kind == CustomAction.Kind.APP) 0 else dp(14)
            setPadding(pad, pad, pad, pad)
            ActionLook.bind(context, this, a, pal.text)
        }
        addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)))
        addView(Ui.text(context, 12f, pal.text, lines = 1).apply {
            text = a.name
            gravity = Gravity.CENTER_HORIZONTAL
        }, Ui.lp().apply { topMargin = dp(6) })
        contentDescription = a.name
        setOnClickListener { runAction(ActionMatch.Hit(a, "", keyword = false)) }
    }

    /** A matched action: its name, and the text it'll take, or where to type it. */
    private fun actionRow(hit: ActionMatch.Hit): View = LinearLayout(context).apply {
        val a = hit.action
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.pressable(0, 0f, pal.ripple)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        addView(ImageView(context).apply {
            val pad = if (a.kind == CustomAction.Kind.APP) 0 else dp(8)
            setPadding(pad, pad, pad, pad)
            ActionLook.bind(context, this, a, pal.textSecondary)
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        val detail = when {
            hit.input.isNotBlank() -> context.getString(R.string.action_with_text, hit.input)
            a.takesText && a.keyword.isNotBlank() -> context.getString(R.string.action_type_after, a.keyword)
            else -> context.getString(ActionLook.label(a.kind))
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, 16f, pal.text, lines = 1).apply { text = a.name })
            addView(Ui.text(context, 13f, pal.textSecondary, lines = 1).apply {
                text = detail
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { runAction(hit) }
    }

    /**
     * Runs a Custom action from Search (ADR 0061). One that takes text, picked before any was
     * typed, puts its keyword in the field instead, so the text goes after it, or says it needs a
     * keyword when it has none. Anything else runs
     * through [NotifList.Host.guarded], so on the lock screen it unlocks first; nothing goes over
     * the network until this tap. A reply shows over the field; an app or link opening closes Search.
     */
    private fun runAction(hit: ActionMatch.Hit) {
        val a = hit.action
        if (a.takesText && hit.input.isBlank() && a.keyword.isNotBlank()) {
            val typed = a.keyword + " "
            field.setText(typed)
            field.setSelection(typed.length)
            focusField()
            return
        }
        // With no keyword there's no way to type its text here, and an empty {text} isn't sent.
        if (a.takesText && hit.input.isBlank()) {
            showActionAnswer(a.name, context.getString(R.string.action_needs_text_keyword), ok = false)
            return
        }
        hideKeyboard()
        val sample = app.chronotif.Tutorial.runSample(context, a, hit.input, shared = false) { ran ->
            if (ran is CustomActions.Ran.Answer) showActionAnswer(ran.title, ran.text, ran.ok)
        }
        if (sample || app.chronotif.Tutorial.holdsLaunch(context, a.name)) return
        host.guarded {
            app.chronotif.UsageData.count(Usage.Count.CUSTOM_ACTION_SEARCH)
            showActionAnswer(a.name, context.getString(R.string.action_running_short), ok = true)
            CustomActions.run(host.context, a, hit.input) { ran ->
                when (ran) {
                    CustomActions.Ran.Opened -> {
                        actionAnswer.visibility = GONE
                        host.launched()
                    }
                    is CustomActions.Ran.Answer -> showActionAnswer(ran.title, ran.text, ran.ok)
                }
            }
        }
    }

    private fun showActionAnswer(title: String, text: String, ok: Boolean) {
        actionAnswerTitle.text = title
        actionAnswerText.text = text
        actionAnswerText.setTextColor(if (ok) pal.text else 0xFFE5534B.toInt())
        actionAnswer.visibility = VISIBLE
    }

    /** A rounded card with an optional section title over its rows. */
    private fun card(title: Int?, rows: List<View>): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = pal.card(pal.corner())
        Ui.clipRounded(this, pal.corner())
        isClickable = true // Taps between rows don't fall through and close.
        if (title != null) addView(Ui.text(context, 13f, pal.textSecondary, bold = true, lines = 1).apply {
            setText(title)
            setPadding(dp(16), dp(12), dp(16), dp(2))
        })
        rows.forEach { addView(it, Ui.lp()) }
    }

    /** The answer: big result, with what it answers under it. Tapping copies the number. */
    private fun answerCard(a: Answer): View? {
        val (big, small, copy) = when (a) {
            is Answer.Math -> Triple(
                "= " + numbers.format(a.value, Answer.MATH_DIGITS),
                field.text.toString().trim(),
                numbers.plain(a.value, Answer.MATH_DIGITS),
            )
            is Answer.Converted -> a.conversion.let { c ->
                Triple(
                    numbers.format(c.result, Answer.UNIT_DIGITS) + " " + c.to.symbol,
                    numbers.format(c.amount, Answer.UNIT_DIGITS) + " " + c.from.symbol + " =",
                    numbers.plain(c.result, Answer.UNIT_DIGITS),
                )
            }
            is Answer.Time -> {
                val now = java.time.ZonedDateTime.now(a.place.zone)
                val time = Clocks.timeFormat(context).apply {
                    timeZone = java.util.TimeZone.getTimeZone(a.place.zone)
                }.format(java.util.Date())
                val day = now.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, numbers.locale)
                val here = java.time.ZonedDateTime.now().offset.totalSeconds
                Triple(time, listOf(a.place.name, day, timeDifference(Answer.minutesAhead(here, now.offset.totalSeconds))).joinToString(" · "), time)
            }
            is Answer.Currency -> return currencyCard(a.query)
            is Answer.Clock -> return clockCard(a.command)
            is Answer.Define -> return defineCard(a.word, shown?.definition)
        }
        return resultCard(small, big, context.getString(R.string.search_tap_to_copy)) { copy(copy) }
    }

    private fun resultCard(small: String, big: String, note: String, onClick: () -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = pal.pressableCard(pal.corner())
        setPadding(dp(18), dp(14), dp(18), dp(14))
        if (small.isNotEmpty()) addView(Ui.text(context, 13f, pal.textSecondary, lines = 2).apply { text = small })
        addView(Ui.text(context, if (big.length > 24) 20f else 30f, pal.text, bold = true, lines = 3).apply {
            text = big
            setTextIsSelectable(false)
        }, Ui.lp().apply { topMargin = dp(4) })
        addView(Ui.text(context, 12f, pal.textSecondary, lines = 2).apply { text = note },
            Ui.lp().apply { topMargin = dp(6) })
        setOnClickListener { onClick() }
    }

    /**
     * Currency (ADR 0008, ADR 0052). Off, the card offers to turn on the daily rates; on, it
     * converts with the saved rates of the one source the pair needs, and fetches newer ones in the
     * background once that source should have them. The note names the source and its date. A pair
     * with a coin answers from live prices, the fiat side from the day's rates, and falls back to
     * the day's Wider rates when those are newer than the saved live prices (ADR 0052).
     */
    private fun currencyCard(q: Money.Query): View? {
        val to = Money.target(q, ExchangeRates.localCurrency(context))
        if (q.from == to) return null
        val (fewest, most) = Money.decimals(q.from, q.amount)
        val amount = numbers.money(q.amount, most, fewest) + " " + q.from + " ="
        if (!Prefs.currencyRates) {
            return resultCard(amount, context.getString(R.string.search_currency_off_title),
                context.getString(R.string.search_currency_off_desc)) { turnOnRates() }
        }
        if (q.from in Money.CRYPTO || to in Money.CRYPTO) liveCurrencyCard(q, to, amount)?.let { return it }
        val source = ExchangeRates.source(q.from, to)
        ExchangeRates.refreshIfStale(source, ratesArrived)
        val rates = ExchangeRates.rates(source)
        if (rates == null) {
            val state = when {
                ExchangeRates.liveFetching -> R.string.search_currency_loading_live
                ExchangeRates.failed(source) -> R.string.search_currency_failed
                source == Money.Source.ECB -> R.string.search_currency_loading
                else -> R.string.search_currency_loading_wider
            }
            return resultCard(amount, "… $to", context.getString(state)) {}
        }
        val result = rates.convert(q.amount, q.from, to) ?: return null
        val (toFewest, toMost) = Money.decimals(to, result)
        val date = rates.date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(numbers.locale))
        val note = if (source == Money.Source.ECB) R.string.search_currency_note else R.string.search_currency_note_wider
        return resultCard(amount, numbers.money(result, toMost, toFewest) + " " + to,
            context.getString(note, date)) { copy(numbers.plainMoney(result, toMost, toFewest)) }
    }

    /** The day's rate as a card's note says it: "European Central Bank rate, 10 Dec 2026". */
    private fun dailyNote(source: Money.Source, rates: Money.Rates): String {
        val date = rates.date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(numbers.locale))
        return context.getString(if (source == Money.Source.ECB) R.string.search_rate_ecb else R.string.search_rate_wider, date)
    }

    /**
     * A coin priced live (ADR 0052), or null for the day's rates to answer: no saved live prices,
     * a day's Wider rate newer than them, or no day's rate for the fiat side. Asks for new prices
     * once typing pauses.
     */
    private fun liveCurrencyCard(q: Money.Query, to: String, amount: String): View? {
        liveWanted = true
        ExchangeRates.refreshLive(ratesArrived)
        val live = ExchangeRates.liveRates() ?: return null
        val daily = ExchangeRates.rates(Money.Source.WIDER)?.takeIf { it.has(q.from) && it.has(to) }
        if (!Money.liveIsNewer(live, daily)) return null
        val fiatCode = Money.fiatSide(q.from, to)
        val fiatSource = fiatCode?.let { ExchangeRates.source(it, it) }
        val fiat = fiatSource?.let {
            ExchangeRates.refreshIfStale(it, ratesArrived)
            ExchangeRates.rates(it) ?: return null
        }
        val result = Money.convertLive(q.amount, q.from, to, live, fiat) ?: return null
        val (toFewest, toMost) = Money.decimals(to, result)
        val time = Clocks.timeFormat(context).format(java.util.Date(live.at!!.toEpochMilli()))
        val note = if (fiatSource == null || fiat == null) context.getString(R.string.search_currency_note_live, time)
        else context.getString(R.string.search_currency_note_live_with, time, dailyNote(fiatSource, fiat))
        return resultCard(amount, numbers.money(result, toMost, toFewest) + " " + to, note) {
            copy(numbers.plainMoney(result, toMost, toFewest))
        }
    }

    /**
     * Turning on Currency rates changes a setting and starts downloads, so on the lock screen it
     * waits for an unlock, like Settings. Search then shows the rate: in its own window right
     * away, or reopened when the lock-screen view closes on unlock.
     */
    private fun turnOnRates() {
        if (!locked()) {
            Prefs.currencyRates = true
            refresh()
            return
        }
        val query = field.text.toString()
        hideKeyboard()
        host.guarded {
            Prefs.currencyRates = true
            if (host.keepsSearchAfterUnlock) refresh() else SearchActivity.open(host.context, query)
        }
    }

    /**
     * An explicit `define …` (ADR 0026): the Definition when the dictionary has the word. Without
     * the dictionary, the card offers to get it; while it downloads, it shows how far along it is.
     */
    private fun defineCard(word: String, found: Definitions.Found?): View {
        if (found != null) return card(null, listOf(definitionView(found)))
        val size = android.text.format.Formatter.formatShortFileSize(context, Dictionary.DOWNLOAD_BYTES)
        return when (dictionaryState) {
            Dictionary.State.OFF -> resultCard(word, context.getString(R.string.search_definitions_off_title),
                context.getString(R.string.search_definitions_off_desc, size)) { turnOnDefinitions() }
            Dictionary.State.DOWNLOADING -> resultCard(word, progressText(),
                context.getString(R.string.search_definitions_loading_desc, size)) {}.also { card ->
                progressLabel = (card as ViewGroup).getChildAt(1) as TextView
            }
            Dictionary.State.FAILED -> resultCard(word, context.getString(R.string.search_definitions_failed),
                context.getString(R.string.search_definitions_failed_desc)) {}
            else -> resultCard(word, context.getString(R.string.search_definition_none),
                context.getString(R.string.search_definition_none_desc)) {}
        }
    }

    private fun progressText() = context.getString(R.string.search_definitions_loading, Dictionary.progress)

    /**
     * A word's Definition: the word and its pronunciation, then each part of speech with its senses
     * numbered and an example under each. The first [Definitions.SHOWN] senses show; "Show more"
     * opens the rest in place. A form of another word says which (geese → goose).
     */
    private fun definitionView(f: Definitions.Found): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(12))
        }
        if (f.inflected) inner.addView(Ui.text(context, 13f, pal.textSecondary, lines = 2).apply {
            text = context.getString(R.string.search_definition_form, f.typed.trim(), f.word)
        })
        inner.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            addView(Ui.text(context, 26f, pal.text, bold = true, lines = 2).apply { text = f.word }, LinearLayout.LayoutParams(-2, -2))
            f.entries.firstNotNullOfOrNull { it.ipa }?.let { ipa ->
                addView(Ui.text(context, 15f, pal.textSecondary, lines = 1).apply {
                    text = context.getString(R.string.search_definition_ipa, ipa)
                    setPadding(dp(10), 0, 0, dp(3))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }, Ui.lp().apply { if (f.inflected) topMargin = dp(2) })
        var left = if (allSenses) Int.MAX_VALUE else Definitions.SHOWN
        for (e in f.entries) {
            if (left <= 0) break
            inner.addView(Ui.text(context, 14f, pal.accent, lines = 1).apply {
                setText(when (e.pos) {
                    Definitions.Pos.NOUN -> R.string.definition_noun
                    Definitions.Pos.VERB -> R.string.definition_verb
                    Definitions.Pos.ADJECTIVE -> R.string.definition_adjective
                    Definitions.Pos.ADVERB -> R.string.definition_adverb
                })
                setTypeface(typeface, android.graphics.Typeface.ITALIC)
            }, Ui.lp().apply { topMargin = dp(10) })
            e.senses.take(left).forEachIndexed { i, s ->
                inner.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(Ui.text(context, 15f, pal.textSecondary, lines = 1).apply { text = context.getString(R.string.search_definition_number, i + 1) },
                        LinearLayout.LayoutParams(dp(26), -2))
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(Ui.text(context, 15f, pal.text, lines = 8).apply { text = s.definition })
                        s.example?.let { ex ->
                            addView(Ui.text(context, 14f, pal.textSecondary, lines = 4).apply {
                                text = context.getString(R.string.search_definition_example, ex)
                                setTypeface(typeface, android.graphics.Typeface.ITALIC)
                            }, Ui.lp().apply { topMargin = dp(2) })
                        }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }, Ui.lp().apply { topMargin = dp(6) })
            }
            left -= e.senses.size
        }
        addView(inner, Ui.lp())
        val hidden = Definitions.total(f.entries) - Definitions.SHOWN
        if (!allSenses && hidden > 0) addView(showMoreRow(hidden) { allSenses = true }, Ui.lp())
    }

    /**
     * Turning on Definitions starts a download, so on the lock screen it waits for an unlock, as
     * Currency rates and Settings do. Search then shows how far along it is.
     */
    private fun turnOnDefinitions() {
        if (!locked()) {
            Dictionary.turnOn(context)
            refresh()
            return
        }
        val query = field.text.toString()
        hideKeyboard()
        host.guarded {
            Dictionary.turnOn(host.context)
            if (host.keepsSearchAfterUnlock) refresh() else SearchActivity.open(host.context, query)
        }
    }

    /** Progress moves the card's percentage; anything else (done, failed) lays the results out again. */
    private val onDictionary: () -> Unit = {
        if (Dictionary.state() != dictionaryState) {
            if (shown?.ask != null) refreshWhenShown()
        } else {
            progressLabel?.text = progressText()
        }
    }

    /**
     * A typed timer or alarm (ADR 0023): what it will set, which only a tap or Go does. Setting it
     * opens nothing, so it works on the lock screen without unlocking.
     */
    private fun clockCard(command: ClockCommand): View = when (command) {
        is ClockCommand.Timer -> resultCard(context.getString(R.string.search_timer), duration(command.seconds),
            context.getString(R.string.search_timer_note)) { setClock(command) }
        is ClockCommand.Alarm -> resultCard(context.getString(R.string.search_alarm), alarmTime(command),
            context.getString(if (ClockActions.isToday(command.hour, command.minute)) R.string.search_alarm_today else R.string.search_alarm_tomorrow)) {
            setClock(command)
        }
    }

    private fun alarmTime(a: ClockCommand.Alarm): String {
        val at = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, a.hour)
            set(java.util.Calendar.MINUTE, a.minute)
        }
        return Clocks.timeFormat(context).format(at.time)
    }

    private fun duration(seconds: Int): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        return listOfNotNull(
            if (h > 0) context.getString(R.string.search_hours, h) else null,
            if (m > 0) context.getString(R.string.search_minutes, m) else null,
            if (s > 0) context.getString(R.string.search_seconds, s) else null,
        ).joinToString(" ")
    }

    /** Sets [command] in the clock app and closes Search, saying what was set; the Tutorial only says what would be. */
    private fun setClock(command: ClockCommand) {
        hideKeyboard()
        if (app.chronotif.Tutorial.holdsLaunch(context, context.getString(R.string.tutorial_clock), app.chronotif.TutorialSource.Event.CLOCK_SET)) return
        if (!ClockActions.set(host.context, command)) {
            android.widget.Toast.makeText(context, R.string.search_clock_none, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val said = when (command) {
            is ClockCommand.Timer -> context.getString(R.string.search_timer_started, duration(command.seconds))
            is ClockCommand.Alarm -> context.getString(R.string.search_alarm_set, alarmTime(command))
        }
        android.widget.Toast.makeText(context, said, android.widget.Toast.LENGTH_SHORT).show()
        app.chronotif.UsageData.count(Usage.Count.SEARCH_CLOCK)
        close()
    }

    private fun timeDifference(minutes: Int): String {
        if (minutes == 0) return context.getString(R.string.search_time_same)
        val m = Math.abs(minutes)
        val amount = when {
            m % 60 == 0 -> context.getString(R.string.search_hours, m / 60)
            m < 60 -> context.getString(R.string.search_minutes, m)
            else -> context.getString(R.string.search_hours_minutes, m / 60, m % 60)
        }
        return context.getString(if (minutes > 0) R.string.search_time_ahead else R.string.search_time_behind, amount)
    }

    /** Copying a result reveals nothing, so it works on the lock screen too. */
    private fun copy(text: String) {
        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
        cm.setPrimaryClip(android.content.ClipData.newPlainText(text, text))
        // Android 13 shows its own confirmation.
        if (Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, R.string.search_copied, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun copyPrivately(text: String) {
        val clip = android.content.ClipData.newPlainText(text, text)
        if (Build.VERSION.SDK_INT >= 33) clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
        context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
    }

    private fun settingsRow(p: SettingsPages.Page): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.pressable(0, 0f, pal.ripple)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_settings)
            imageTintList = ColorStateList.valueOf(pal.textSecondary)
            scaleType = ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        addView(Ui.text(context, 16f, pal.text, lines = 1).apply { setText(p.label) }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { launch(Usage.Count.SEARCH_SETTING, context.getString(p.label)) { SettingsPages.open(host.context, p) } }
    }

    /** A row with [icon] in the leading 40dp slot, the way every result row lines up, and an optional second line. */
    private fun iconRow(icon: Int, title: CharSequence, detail: String? = null, onClick: () -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.pressable(0, 0f, pal.ripple)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(pal.textSecondary)
            scaleType = ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, 16f, pal.text, lines = 2).apply { text = title })
            if (detail != null) addView(Ui.text(context, 13f, pal.textSecondary, lines = 1).apply { text = detail })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { onClick() }
    }

    /** Photo (or initial), name and the number the buttons use; tapping opens the contact. */
    private fun contactRow(c: Contact): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.pressable(0, 0f, pal.ripple)
        setPadding(dp(14), dp(8), dp(6), dp(8))
        val avatar = FrameLayout(context).apply {
            background = Ui.rounded(pal.chip, dp(20).toFloat())
            addView(Ui.text(context, 17f, pal.textSecondary, bold = true, lines = 1).apply {
                text = c.name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#"
                gravity = Gravity.CENTER
            }, LayoutParams(-1, -1))
            val photo = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            addView(photo, LayoutParams(-1, -1))
            PersonalData.photo(context, c) { photo.setImageDrawable(it) }
            Ui.clipOval(this)
        }
        addView(avatar, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, 16f, pal.text, lines = 1).apply { text = c.name })
            val detail = listOfNotNull(c.callNumber, if (c.whatsapp != null) context.getString(R.string.search_whatsapp) else null)
            if (detail.isNotEmpty()) addView(Ui.text(context, 13f, pal.textSecondary, lines = 1).apply { text = detail.joinToString(" · ") })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (c.callNumber != null || c.whatsapp?.chat != null) {
            addView(actionButton(R.drawable.ic_message, context.getString(R.string.search_message, c.name)) {
                PersonalData.message(host.context, c)
            })
        }
        if (PersonalData.canVideoCall(context, c)) {
            addView(actionButton(R.drawable.ic_video, context.getString(R.string.search_video_call, c.name)) {
                PersonalData.videoCall(host.context, c)
            })
        }
        if (c.callNumber != null || c.whatsapp?.call != null) {
            addView(actionButton(R.drawable.ic_call, context.getString(R.string.search_call, c.name)) {
                PersonalData.call(host.context, c)
            })
        }
        setOnClickListener { launch(Usage.Count.SEARCH_CONTACT, contactApp) { PersonalData.openContact(host.context, c) } }
    }

    private fun actionButton(icon: Int, label: String, action: () -> Unit): View = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(pal.accent)
        scaleType = ImageView.ScaleType.CENTER
        background = Ui.pressable(0, dp(22).toFloat(), pal.ripple)
        contentDescription = label
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { launch(Usage.Count.SEARCH_CONTACT, contactApp, action) }
    }

    /** "Show more" under a card: [more] is how many aren't showing; [expand] lets more show. */
    private fun showMoreRow(more: Int, expand: () -> Unit): View = Ui.text(context, 15f, pal.accent, lines = 1).apply {
        text = context.getString(R.string.search_show_more, more)
        background = Ui.pressable(0, 0f, pal.ripple)
        setPadding(dp(68), dp(12), dp(14), dp(14))
        setOnClickListener {
            expand()
            val y = resultsScroll.scrollY
            shown?.let(::show)
            resultsScroll.post { resultsScroll.scrollTo(0, y) }
        }
    }

    /** A typed number that no contact has: call, message, and WhatsApp when it's installed. */
    private fun numberRow(number: String): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.pressable(0, 0f, pal.ripple)
        setPadding(dp(14), dp(8), dp(6), dp(8))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_call)
            imageTintList = ColorStateList.valueOf(pal.textSecondary)
            scaleType = ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        val shown = android.telephony.PhoneNumberUtils.formatNumber(number, numbers.locale.country.ifEmpty { "US" }) ?: number
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, 16f, pal.text, lines = 1).apply { text = shown })
            addView(Ui.text(context, 13f, pal.textSecondary, lines = 1).apply { setText(R.string.search_number) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val whatsApp = PersonalData.whatsAppPackages.firstNotNullOfOrNull { pkg -> apps.firstOrNull { it.mine && it.component.packageName == pkg } }
        if (whatsApp != null) {
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(11), dp(11), dp(11), dp(11))
                background = Ui.pressable(0, dp(22).toFloat(), pal.ripple)
                contentDescription = context.getString(R.string.search_message_on, shown, whatsApp.label)
                Launchables.icon(context, whatsApp) { setImageDrawable(RoundedIcon(it)) }
                setOnClickListener {
                    launchIf(Usage.Count.SEARCH_NUMBER, whatsApp.label) {
                        PersonalData.whatsAppNumber(host.context, number, whatsApp.component.packageName)
                    }
                }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        addView(numberButton(R.drawable.ic_message, context.getString(R.string.search_message, shown)) {
            PersonalData.messageNumber(host.context, number)
        })
        addView(numberButton(R.drawable.ic_call, context.getString(R.string.search_call, shown)) {
            PersonalData.callNumber(host.context, number)
        })
        setOnClickListener { launchIf(Usage.Count.SEARCH_NUMBER, contactApp) { PersonalData.callNumber(host.context, number) } }
    }

    private fun numberButton(icon: Int, label: String, action: () -> Boolean): View = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(pal.accent)
        scaleType = ImageView.ScaleType.CENTER
        background = Ui.pressable(0, dp(22).toFloat(), pal.ripple)
        contentDescription = label
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { launchIf(Usage.Count.SEARCH_NUMBER, contactApp, action) }
    }

    /**
     * A file: a thumbnail for photos, videos and songs, filled in once loaded, else its kind's icon;
     * a song's artist and album, or the folder, and when it last changed.
     */
    private fun fileRow(f: FoundFile): View = LinearLayout(context).apply {
        tag = f.uri
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.pressable(0, 0f, pal.ripple)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        val icon = ImageView(context).apply {
            setImageResource(when (f.kind) {
                FoundFile.Kind.IMAGE -> R.drawable.ic_image
                FoundFile.Kind.VIDEO -> R.drawable.ic_movie
                FoundFile.Kind.AUDIO -> R.drawable.ic_music
                FoundFile.Kind.DOCUMENT -> R.drawable.ic_file
            })
            imageTintList = ColorStateList.valueOf(pal.textSecondary)
            scaleType = ImageView.ScaleType.CENTER
            background = Ui.rounded(pal.chip, dp(10).toFloat())
            Ui.clipRounded(this, dp(10).toFloat())
        }
        Files.thumbnail(context, f, dp(40)) {
            icon.imageTintList = null
            icon.scaleType = ImageView.ScaleType.CENTER_CROP
            icon.setImageDrawable(it)
        }?.let { thumbnailLoads += it }
        addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        val music = if (f.kind == FoundFile.Kind.AUDIO) listOfNotNull(f.artist, f.album).joinToString(" · ").ifEmpty { null } else null
        val changed = android.text.format.DateUtils.formatDateTime(context, f.modified * 1000,
            android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_ALL or
                (if (sameYear(f.modified * 1000)) 0 else android.text.format.DateUtils.FORMAT_SHOW_YEAR))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, 16f, pal.text, lines = 1).apply {
                text = if (f.kind == FoundFile.Kind.AUDIO) f.title ?: f.name else f.name
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            })
            addView(Ui.text(context, 13f, pal.textSecondary, lines = 1).apply {
                text = listOfNotNull(music ?: f.folder, changed).joinToString(" · ")
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener {
            launchIf(Usage.Count.SEARCH_FILE, f.name) {
                Files.open(host.context, f).also { opened ->
                    if (!opened) android.widget.Toast.makeText(context, R.string.search_file_no_app, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** Under the web row: the same query in the Play Store, Maps, YouTube, Spotify and YouTube Music, for those installed. */
    private fun handoffRows(query: String): List<View> = Handoff.entries.mapNotNull { h ->
        val app = apps.firstOrNull { it.mine && it.component.packageName == h.pkg } ?: return@mapNotNull null
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.pressable(0, 0f, pal.ripple)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            val icon = ImageView(context)
            Launchables.icon(context, app) { icon.setImageDrawable(RoundedIcon(it)) }
            addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
            addView(Ui.text(context, 16f, pal.text, lines = 1).apply { text = context.getString(R.string.search_in_app, app.label) },
                LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { launchIf(Usage.Count.SEARCH_HANDOFF, app.label) { h.open(host.context, query) } }
        }
    }

    /**
     * Under the web row, the same search or address in the default browser's private tab (ADR 0038).
     * A browser that takes no address opens an empty private tab, and the row says so. It copies
     * what was typed first, so the browser offers it when its address bar is tapped.
     */
    private fun privateRow(query: String): View? {
        val tab = privateTab ?: return null
        val browser = apps.firstOrNull { it.mine && it.component.packageName == tab.pkg } ?: return null
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.pressable(0, 0f, pal.ripple)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            val icon = ImageView(context)
            Launchables.icon(context, browser) { icon.setImageDrawable(RoundedIcon(it)) }
            addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
            val q = query.trim()
            val label = when {
                !tab.carriesQuery && tab.incognito -> context.getString(R.string.search_new_incognito_tab, browser.label, q)
                !tab.carriesQuery -> context.getString(R.string.search_new_private_tab, browser.label, q)
                WebQuery.isAddress(query) -> context.getString(R.string.search_open_address_private, q)
                else -> context.getString(R.string.search_web_private, q)
            }
            addView(Ui.text(context, 16f, pal.text, lines = 2).apply { text = label }, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener {
                launchIf(Usage.Count.SEARCH_WEB, context.getString(R.string.tutorial_browser)) {
                    // Copied only once unlocked, and marked sensitive so Android 13's copy preview doesn't show it.
                    if (!tab.carriesQuery) copyPrivately(q)
                    tab.open(host.context, webUrl(query))
                }
            }
        }
    }

    private fun eventRow(e: CalendarEvent): View {
        val flags = android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or
            android.text.format.DateUtils.FORMAT_ABBREV_ALL or
            (if (e.allDay) 0 else android.text.format.DateUtils.FORMAT_SHOW_TIME) or
            // Stated, not left to Android's setting, so an event's time reads like the clocks (ADR 0057).
            (if (Clocks.is24(context)) android.text.format.DateUtils.FORMAT_24HOUR else android.text.format.DateUtils.FORMAT_12HOUR) or
            (if (sameYear(e.begin)) 0 else android.text.format.DateUtils.FORMAT_SHOW_YEAR)
        // All-day events are stored at midnight UTC.
        val time = android.text.format.DateUtils.formatDateRange(
            context, java.util.Formatter(StringBuilder(), numbers.locale), e.begin, e.end, flags,
            if (e.allDay) "UTC" else null,
        ).toString()
        return iconRow(R.drawable.ic_event, e.title, time) {
            launch(Usage.Count.SEARCH_CALENDAR, context.getString(R.string.tutorial_calendar)) { PersonalData.openEvent(host.context, e) }
        }
    }

    private fun sameYear(t: Long): Boolean {
        val zone = java.time.ZoneId.systemDefault()
        return java.time.Instant.ofEpochMilli(t).atZone(zone).year == java.time.LocalDate.now(zone).year
    }

    /**
     * Shown instead of contacts, events and Files while the lock screen hides content. After unlocking, Search shows everything:
     * in its own window right away, or reopened when the lock-screen view closes on unlock.
     */
    private fun unlockRow(): View = iconRow(R.drawable.ic_lock, context.getString(R.string.search_unlock_for_more)) {
        val query = field.text.toString()
        hideKeyboard()
        host.guarded {
            if (host.keepsSearchAfterUnlock) {
                refresh()
                focusField()
            } else {
                SearchActivity.open(host.context, query)
            }
        }
    }

    private val contactApp get() = context.getString(R.string.tutorial_contacts_app)

    /**
     * Everything Search opens goes through here. In the Edge handle, Search and Actions parts of the Tutorial nothing opens:
     * Search says what would have ([what]) instead. [kind] is what Usage data counts: which sort of
     * result was opened, never which one.
     */
    private fun launch(kind: Usage.Count, what: CharSequence, action: () -> Unit) = launchIf(kind, what) { action(); true }

    /** As [launch], for an [action] that may find nothing to open; then nothing is counted and Search doesn't close for it. */
    private fun launchIf(kind: Usage.Count, what: CharSequence, action: () -> Boolean) {
        hideKeyboard()
        if (app.chronotif.Tutorial.holdsLaunch(context, what)) return
        host.guarded {
            if (!action()) return@guarded
            app.chronotif.UsageData.count(kind)
            host.launched()
        }
    }

    /** The web row, over the hand-off rows: an address opens directly, anything else is searched with the chosen engine. */
    private fun webRow(query: String): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.pressable(0, 0f, pal.ripple)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_search)
            imageTintList = ColorStateList.valueOf(pal.textSecondary)
            scaleType = ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        val label = if (WebQuery.isAddress(query)) context.getString(R.string.search_open_address, query.trim())
        else context.getString(R.string.search_web, query.trim())
        addView(Ui.text(context, 16f, pal.text, lines = 2).apply { text = label }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { openWeb(query) }
    }

    /** An address as typed, anything else searched with the chosen engine. */
    private fun webUrl(query: String): String {
        val engine = WebQuery.Engine.entries.getOrElse(Prefs.searchEngine) { WebQuery.Engine.GOOGLE }
        return if (WebQuery.isAddress(query)) WebQuery.address(query) else WebQuery.search(engine, query)
    }

    private fun openWeb(query: String) {
        val url = webUrl(query)
        launch(Usage.Count.SEARCH_WEB, context.getString(R.string.tutorial_browser)) {
            runCatching {
                host.context.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                        .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    /** An icon with its name under it, for the suggestion row. */
    private fun cell(a: Launchable): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = Ui.pressable(0, dp(14).toFloat(), pal.ripple)
        setPadding(dp(2), dp(4), dp(2), dp(4))
        val icon = ImageView(context)
        Launchables.icon(context, a) { icon.setImageDrawable(RoundedIcon(it)) }
        addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)))
        addView(Ui.text(context, 12f, pal.text, lines = 1).apply {
            text = a.label
            gravity = Gravity.CENTER_HORIZONTAL
        }, Ui.lp().apply { topMargin = dp(6) })
        contentDescription = a.label
        setOnClickListener { open(a) }
    }

    private fun row(a: Launchable): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.pressable(0, 0f, pal.ripple)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        val icon = ImageView(context)
        Launchables.icon(context, a) { icon.setImageDrawable(RoundedIcon(it)) }
        addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        addView(Ui.text(context, 16f, pal.text, lines = 1).apply { text = a.label }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { open(a) }
    }

    private fun open(a: Launchable) = launchIf(Usage.Count.SEARCH_APP, a.label) {
        Launchables.launch(host.context, a).also { opened ->
            if (!opened) {
                android.widget.Toast.makeText(context, R.string.search_app_gone, android.widget.Toast.LENGTH_SHORT).show()
                loadApps()
            }
        }
    }

    private fun focusField() {
        field.requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
    }

    private fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    }

    /**
     * Back hides the keyboard first, so the results under it can be scrolled, and closes Search
     * once it's down. Search takes Back at PRIORITY_OVERLAY, ahead of the keyboard's own
     * callback, so hiding the keyboard is left to it.
     */
    override fun back() {
        if (keyboardUp) hideKeyboard() else close()
    }

    override fun close() {
        if (closing) return
        closing = true
        stopFiles()
        stopThumbnails()
        ExchangeRates.cancel(ratesArrived)
        hideKeyboard()
        animate().alpha(0f).setDuration(Motion.ms(150)).withEndAction {
            (parent as? ViewGroup)?.removeView(this)
            onClosed()
        }.start()
    }

    /** What sits behind in the same window, blurred while Search is up. */
    private val blurred = ArrayList<View>()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val parent = parent as? ViewGroup
        if (Build.VERSION.SDK_INT >= 31 && parent != null) {
            val blur = android.graphics.RenderEffect.createBlurEffect(
                dp(24).toFloat(), dp(24).toFloat(), android.graphics.Shader.TileMode.CLAMP,
            )
            for (i in 0 until parent.childCount) {
                val v = parent.getChildAt(i)
                if (v === this || v is Overlay) continue
                v.setRenderEffect(blur)
                blurred += v
            }
        }
        alpha = fadeFrom
        animate().alpha(1f).setDuration(Motion.ms(150)).start()
        requestApplyInsets()
        if (Build.VERSION.SDK_INT >= 33) {
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, back!!)
        }
        // The keyboard only comes up once the field is in a focused window.
        post(::focusField)
        Dictionary.watch(onDictionary)
        comeBack()
    }

    /**
     * Follows its window, which can also be hidden with Search still in it. Off screen, nothing is
     * asked or loaded; what was cut short is asked again on the return.
     */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) comeBack() else leave()
    }

    private fun comeBack() {
        away = false
        if (stale) {
            stale = false
            refresh()
        }
    }

    private fun leave() {
        away = true
        fingerOnResults = false
        if (waiting != null) stale = true
        waiting = null
        waitingSince = 0
        removeCallbacks(stopWaiting)
        // Files that were still waiting to join would be dropped with their answer.
        if (fileSearch?.answer?.files.let { it != null && it != files }) stale = true
        if (stopFiles()) stale = true
        // Thumbnails still on their way would keep this view alive.
        if (stopThumbnails()) stale = true
        fileAnswers = emptyList()
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 31) blurred.forEach { it.setRenderEffect(null) }
        blurred.clear()
        if (Build.VERSION.SDK_INT >= 33) findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(back!!)
        Dictionary.unwatch(onDictionary)
        // Rates still on their way would keep this view alive; redraw on return instead.
        if (ExchangeRates.cancel(ratesArrived)) stale = true
        leave()
        super.onDetachedFromWindow()
    }

    // --- Swipe up (once the results can't scroll further) closes it.

    private var downY = 0f
    private var atBottomOnDown = false
    private var tracker: VelocityTracker? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Let through to the panel, where a touch that starts now can still pull Search open again.
        if (closing) return ev.actionMasked != MotionEvent.ACTION_DOWN
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = ev.rawY
                fingerOnResults = resultsScroll.visibility == VISIBLE &&
                    ev.y >= column.top + resultsScroll.top && ev.y < column.top + resultsScroll.bottom
                atBottomOnDown = resultsScroll.visibility != VISIBLE || !resultsScroll.canScrollVertically(1)
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> tracker?.addMovement(ev)
            MotionEvent.ACTION_UP -> {
                val t = tracker
                t?.addMovement(ev)
                t?.computeCurrentVelocity(1000)
                val vy = t?.yVelocity ?: 0f
                t?.recycle()
                tracker = null
                if (atBottomOnDown && downY - ev.rawY > dp(90) && vy < -dp(500)) {
                    MotionEvent.obtain(ev).also {
                        it.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(it)
                        it.recycle()
                    }
                    close()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev).also {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                fingerOnResults = false
                lastScrollY = -1
                joinFiles()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) back()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
