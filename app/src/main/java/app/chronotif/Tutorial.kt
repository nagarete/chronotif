// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Notification
import android.content.Context
import android.os.Handler
import android.os.Looper
import app.chronotif.TutorialSource.Event
import app.chronotif.core.CustomAction
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture
import app.chronotif.core.LockShortcut
import app.chronotif.core.Usage
import app.chronotif.ui.Panel
import app.chronotif.ui.ShortcutPicker

/**
 * A hands-on run through Chronotif in the real Panel, with [Samples] in place of the phone's
 * notifications (see GLOSSARY). A part is a few steps; each asks the user to try one thing,
 * shows when it worked, and moves on with Continue, whether or not they tried.
 *
 * A run lives only in memory: it ends once the tutorial screen, the Panel and Search are all
 * gone, or Android stops Chronotif, and the real Panel is back at once. Only the step reached
 * is saved, so the part continues there next time.
 *
 * A part keeps the user's notifications and Custom actions untouched and sends nothing anywhere;
 * a setting a step asks them to change, such as the handle's place or a Lock setup, changes for
 * real (ADR 0066).
 */
object Tutorial {

    enum class Part(val title: Int, val desc: Int) {
        NOTIFICATIONS(R.string.tutorial_notifications, R.string.tutorial_notifications_desc),
        HANDLE(R.string.tutorial_handle, R.string.tutorial_handle_desc),
        SEARCH(R.string.tutorial_search, R.string.tutorial_search_desc),
        ACTIONS(R.string.tutorial_actions, R.string.tutorial_actions_desc),
        LOCK_SCREEN(R.string.tutorial_lock, R.string.tutorial_lock_desc),
    }

    /**
     * One step: what to try, and the moment it counts as tried, by an [Event] or, for what the
     * user does outside Chronotif (placing a widget, a change in Settings), by how things stand
     * when they're back. [baseline] is how things stood when the step began, handed to [triedNow]
     * so a step can count a change rather than a state.
     */
    class Step(
        val title: Int,
        val body: (Context) -> CharSequence,
        val tried: (Run, Event) -> Boolean = { _, _ -> false },
        val triedNow: ((Context, Any?) -> Boolean)? = null,
        val extras: List<Extra> = emptyList(),
        val baseline: ((Context) -> Any?)? = null,
    )

    /**
     * A button the tutorial screen offers with a step, such as adding a tile. Where Android or the
     * home screen can't do it, [manual] says how to do it by hand instead.
     */
    class Extra(
        val label: Int,
        val manual: Int?,
        val available: (Context) -> Boolean,
        /** A choice among extras: whether this one is the current pick, shown with a check. */
        val picked: ((Context) -> Boolean)? = null,
        /** Offered beside what the step is about, so it never stands out as the thing to do. */
        val aside: Boolean = false,
        val act: (Context) -> Unit,
    )

    class Run internal constructor(val part: Part, val startedAt: Long, val source: TutorialSource) {
        var step = 0
            internal set
        /** The current step was tried. */
        var tried = false
            internal set
        var finished = false
            internal set
        internal var checked = false
        internal var stackOpened = false
        internal var mayaWroteAgain = false
        /** The steps' fresh Parcelly and Daybook cards have arrived. */
        internal var arrived = HashSet<Int>()
        /** The Handle gestures used in the Edge handle part's first step. */
        internal val gestures = HashSet<HandleGesture>()
        val steps get() = steps(part)
    }

    var run: Run? = null
        private set

    /** The Tutorial's samples while a part runs, for the Panel to show instead of the phone's. */
    val source: CardSource? get() = run?.source

    /** Where a run is being followed. Once none of them is up, the run ends. */
    enum class Surface { SCREEN, PANEL, SEARCH, LOCK, SHARE }

    private val shown = HashSet<Surface>()

    /** The tutorial screen, the Panel or Search (from the edge handle) came up, or went. */
    fun isShown(surface: Surface) = surface in shown

    fun shown(surface: Surface, on: Boolean) {
        if (on) shown += surface else shown -= surface
        if (shown.isEmpty()) pause()
    }

    private val listeners = ArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    private fun changed() = listeners.toList().forEach { it() }

    fun steps(part: Part): List<Step> = when (part) {
        Part.NOTIFICATIONS -> notificationSteps
        Part.HANDLE -> handleSteps
        Part.SEARCH -> searchSteps
        Part.ACTIONS -> actionSteps
        Part.LOCK_SCREEN -> lockSteps
    }

    /** The part after [part], offered once it's finished. */
    fun nextPart(part: Part): Part? = Part.entries.getOrNull(part.ordinal + 1)

    /** Something the user did outside the Panel's cards: in Search, or back from the home screen. */
    fun notice(e: Event) {
        run?.let { onEvent(it, e) }
    }

    /** Back on the tutorial screen: a step done outside Chronotif, such as placing a widget, counts now. */
    fun recheck(context: Context) {
        val r = run ?: return
        if (r.finished || r.tried) return
        if (r.steps[r.step].triedNow?.invoke(context, baseline?.second) == true) {
            r.tried = true
            changed()
        }
    }

    /**
     * While the Edge handle, Search or Actions part runs, Search says what a tap would open instead
     * of opening it, so the user stays in the tutorial. True when it did. [event] is what the tap
     * counts as: an app tapped, or a timer or alarm set.
     */
    fun holdsLaunch(context: Context, what: CharSequence, event: Event = Event.APP_TAPPED): Boolean {
        val r = run ?: return false
        if (r.part !in HOLDING || r.finished) return false
        android.widget.Toast.makeText(context, context.getString(R.string.tutorial_would_open, what), android.widget.Toast.LENGTH_SHORT).show()
        onEvent(r, event)
        return true
    }

    /** The parts where Search opens nothing; the Lock screen part's stand-in asks to unlock instead. */
    private val HOLDING = setOf(Part.HANDLE, Part.SEARCH, Part.ACTIONS)

    /**
     * An edge-handle gesture while the Edge handle part runs (ADR 0066). It counts as tried; the
     * Panel and Search open as usual, over the samples, and any other action only says on the
     * Handle note what it would have done, so a Hold set to Sleep doesn't end the lesson. True
     * when the action was held.
     */
    fun holdsGesture(context: Context, g: HandleGesture, note: HandleActions.Note): Boolean {
        val r = run ?: return false
        if (r.part != Part.HANDLE || r.finished) return false
        val action = Prefs.handleAction(g)
        r.gestures += g
        onEvent(r, Event.HANDLE_GESTURE)
        if (action == HandleAction.PANEL || action == HandleAction.SEARCH) return false
        note.show(ShortcutPicker.icon(action) ?: R.drawable.ic_bolt,
            context.getString(R.string.tutorial_would_do, context.getString(ShortcutPicker.label(action))), null)
        return true
    }

    // --- Sample actions (ADR 0066): what Search and the Share sheet offer in the Actions part.

    private const val SAMPLE_ACTION = "tutorial:"
    private const val SAMPLE_LINK = "https://youtu.be/abc123"

    /** The Actions part's sample actions, in place of the library, or null outside it. */
    fun sampleActions(context: Context): List<CustomAction>? {
        val r = run ?: return null
        if (r.part != Part.ACTIONS || r.finished) return null
        return listOf(
            // Reads the phone's own address on its network: no request.
            CustomAction(SAMPLE_ACTION + "wifi", context.getString(R.string.tutorial_sample_wifi), CustomAction.Kind.NETWORK,
                favourite = true, check = CustomAction.Check.LOCAL_IP),
            CustomAction(SAMPLE_ACTION + "transcribe", context.getString(R.string.tutorial_sample_transcribe), CustomAction.Kind.REQUEST,
                keyword = "yt", favourite = true, target = "https://transcribe.example/add", method = "POST",
                body = "{\"url\": \"{url}\"}"),
        )
    }

    /**
     * Runs a sample action, or returns false for one of the user's own. The local-IP check runs
     * for real, since it sends nothing; the request only says what it would have sent. [shared]
     * when it came from the Share sheet.
     */
    fun runSample(context: Context, a: CustomAction, input: String, shared: Boolean, done: (CustomActions.Ran) -> Unit): Boolean {
        if (!a.id.startsWith(SAMPLE_ACTION)) return false
        val event = when {
            shared -> Event.SAMPLE_SHARED
            a.kind == CustomAction.Kind.NETWORK -> Event.SAMPLE_CHECKED
            else -> Event.SAMPLE_SENT
        }
        if (a.kind == CustomAction.Kind.NETWORK) {
            CustomActions.run(context, a, input) { ran ->
                done(ran)
                notice(event)
            }
        } else {
            val host = android.net.Uri.parse(a.target).host.orEmpty()
            done(CustomActions.Ran.Answer(a.name, context.getString(R.string.tutorial_would_send, a.method, host,
                app.chronotif.core.Template.firstUrl(input) ?: input), ok = true))
            notice(event)
        }
        return true
    }

    /** The step a part was left at, or null when it hasn't been started or was finished. */
    fun placeOf(part: Part): Int? = Prefs.tutorialPlace?.split(':')
        ?.takeIf { it.size == 2 && it[0] == part.name }?.get(1)?.toIntOrNull()
        ?.takeIf { it in steps(part).indices }

    fun finished(part: Part) = part.name in Prefs.tutorialDone

    /** The part to take next: the one left partway, else the first not finished; null once all are. */
    fun upNext(): Part? = Part.entries.firstOrNull { placeOf(it) != null } ?: Part.entries.firstOrNull { !finished(it) }

    /**
     * Starts [part], at the step it was left at, with fresh samples. The Panel opens with them from
     * now on. [finished] is for a tutorial screen coming back to a part finished on it, which
     * shows where the part ended instead of starting it again.
     */
    fun start(context: Context, part: Part, fromStart: Boolean = false, finished: Boolean = false): Run {
        run?.takeIf { it.part == part && (finished || !it.finished) && !fromStart }?.let { return it }
        main.removeCallbacksAndMessages(null)
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        // Moving on to the next part, perhaps with the Panel still open, keeps the same samples.
        val previous = run?.takeIf { it.part != part && !fromStart }
        lateinit var r: Run
        r = if (previous != null) {
            Run(part, previous.startedAt, previous.source).also { previous.source.onEvent = { e -> onEvent(r, e) } }
        } else {
            Run(part, now, samples(app, part, now) { onEvent(r, it) })
        }
        r.finished = finished
        r.step = if (finished) r.steps.lastIndex else if (fromStart) 0 else placeOf(part) ?: 0
        run = r
        Panel.drop()
        if (!finished) enter(app, r)
        changed()
        return r
    }

    /** Ends the run and brings the real Panel back; the step reached stays saved. */
    fun pause() {
        if (run == null) return
        main.removeCallbacksAndMessages(null)
        run = null
        shown -= Surface.PANEL
        Panel.drop()
        changed()
    }

    fun next(context: Context) {
        val r = run ?: return
        if (r.finished) return
        if (r.step == r.steps.lastIndex) {
            r.finished = true
            Prefs.tutorialDone = Prefs.tutorialDone + r.part.name
            UsageData.count(app.chronotif.core.Usage.Count.TUTORIAL_PART_DONE)
            val part = r.part.name.lowercase()
            UsageData.setupStep(Usage.SetupStep.TUTORIAL_DONE, mapOf("part" to part), once = "tutorial_done_$part")
            Prefs.tutorialPlace = null
        } else {
            r.step++
            enter(context.applicationContext, r)
        }
        changed()
    }

    fun back(context: Context) {
        val r = run ?: return
        if (r.finished || r.step == 0) return
        r.step--
        enter(context.applicationContext, r)
        changed()
    }

    /**
     * How things stood when the current step began, by the step's place. Kept across a pause, so
     * a change made in Settings (which ends the run while it's in front) still counts on return.
     */
    private var baseline: Pair<String, Any?>? = null

    private fun enter(app: Context, r: Run) {
        r.tried = false
        r.checked = false
        r.stackOpened = false
        val place = "${r.part.name}:${r.step}"
        Prefs.tutorialPlace = place
        if (baseline?.first != place) baseline = place to r.steps[r.step].baseline?.invoke(app)
        if (r.part == Part.NOTIFICATIONS && r.step == NEW_AND_EARLIER && !r.mayaWroteAgain) {
            // A new message arrives while the user watches the Panel.
            main.postDelayed({
                if (run !== r) return@postDelayed
                r.mayaWroteAgain = true
                r.source.post(maya(app, r.startedAt, writesAgainAt = System.currentTimeMillis()))
            }, NEW_MESSAGE_DELAY_MS)
        }
        // A fresh card arrives in New to make a Priority app, then one to make a Quiet app.
        if (r.part == Part.NOTIFICATIONS && (r.step == PRIORITY || r.step == QUIET) && r.arrived.add(r.step)) {
            r.source.post(if (r.step == PRIORITY) parcellyAgain(app, System.currentTimeMillis()) else daybookAgain(app, System.currentTimeMillis()))
        }
    }

    private fun onEvent(r: Run, e: Event) {
        when (e) {
            Event.PANEL_OPENED -> shown += Surface.PANEL
            Event.PANEL_CLOSED -> shown -= Surface.PANEL
            Event.CHECKED -> r.checked = true
            Event.STACK_OPENED -> r.stackOpened = true
            else -> {}
        }
        if (run !== r) return
        if (!r.finished && !r.tried && r.steps[r.step].tried(r, e)) r.tried = true
        changed()
        if (e == Event.PANEL_CLOSED && shown.isEmpty()) pause()
    }

    // --- Notifications

    private const val NEW_AND_EARLIER = 1
    private const val PRIORITY = 4
    private const val QUIET = 5
    private const val NEW_MESSAGE_DELAY_MS = 2500L

    /** Asking Android to add a tile needs Android 13 and Chronotif in front. */
    private val canAddTile: (Context) -> Boolean = { android.os.Build.VERSION.SDK_INT >= 33 }

    private val panelTile = Extra(R.string.tutorial_add_tile, R.string.tutorial_add_tile_manual, canAddTile, aside = true) { ctx ->
        if (android.os.Build.VERSION.SDK_INT < 33) return@Extra
        ctx.getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
            android.content.ComponentName(ctx, PanelTile::class.java),
            ctx.getString(R.string.tile_label),
            android.graphics.drawable.Icon.createWithResource(ctx, R.drawable.ic_tile),
            ctx.mainExecutor,
        ) {}
    }

    /** The first edge-handle gesture set to [action], which a step names, or null when none is. */
    private fun handleGesture(action: HandleAction): HandleGesture? =
        HandleGesture.entries.firstOrNull { Prefs.handleAction(it) == action }

    /** "Tap the edge handle" and the like, for a step's text. */
    private fun doing(g: HandleGesture) = when (g) {
        HandleGesture.TAP -> R.string.handle_do_tap
        HandleGesture.DOUBLE_TAP -> R.string.handle_do_double_tap
        HandleGesture.HOLD -> R.string.handle_do_hold
        HandleGesture.SWIPE_DOWN -> R.string.handle_do_swipe_down
        HandleGesture.SWIPE_UP -> R.string.handle_do_swipe_up
        HandleGesture.SWIPE_INWARD -> R.string.handle_do_swipe_inward
    }

    /** "Tap", as Settings → Edge handle names it, for a list of what each does. */
    private fun gestureName(g: HandleGesture) = when (g) {
        HandleGesture.TAP -> R.string.handle_gesture_tap
        HandleGesture.DOUBLE_TAP -> R.string.handle_gesture_double_tap
        HandleGesture.HOLD -> R.string.handle_gesture_hold
        HandleGesture.SWIPE_DOWN -> R.string.handle_gesture_swipe_down
        HandleGesture.SWIPE_UP -> R.string.handle_gesture_swipe_up
        HandleGesture.SWIPE_INWARD -> R.string.handle_gesture_swipe_inward
    }

    /**
     * Sets a Settings page opened from the Tutorial apart from Settings itself. The two share a task,
     * and for the same intent that started a task Android only brings it forward, opening no page.
     */
    const val SETTINGS_ACTION = "app.chronotif.TUTORIAL_SETTINGS"

    /** Opens Settings at [section], on its Tab [tab] (a Tab's string name) when it has Tabs. */
    private fun openSettings(ctx: Context, section: String, tab: String? = null) {
        if (tab != null) Prefs.setSettingsTab(section, tab)
        ctx.startActivity(android.content.Intent(ctx, app.chronotif.ui.SetupActivity::class.java)
            .setAction(SETTINGS_ACTION)
            .putExtra(app.chronotif.ui.SETTINGS_SECTION, section)
            .putExtra(app.chronotif.ui.SETTINGS_FROM_TUTORIAL, true)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** A button to a Settings page, offered whenever [available] says. */
    private fun settings(label: Int, section: String, tab: String? = null, available: (Context) -> Boolean = { true }) =
        Extra(label, null, available) { openSettings(it, section, tab) }

    /** Settings → Edge handle, offered by a step while no gesture does its [action]. */
    private fun gestures(action: HandleAction) =
        settings(R.string.tutorial_gestures, "HANDLE", "handle_gestures") { handleGesture(action) == null }

    private val notificationSteps = listOf(
        Step(R.string.tutorial_open_title, { ctx ->
            val swipe = Prefs.statusSwipeEnabled && StatusBarSwipe.isEnabled(ctx)
            val gesture = handleGesture(HandleAction.PANEL)
            when {
                gesture == null -> ctx.getString(if (swipe) R.string.tutorial_open_none_swipe else R.string.tutorial_open_none)
                else -> ctx.getString(if (swipe) R.string.tutorial_open_body_swipe else R.string.tutorial_open_body, ctx.getString(doing(gesture)))
            }
        }, { _, e -> e == Event.PANEL_OPENED }, extras = listOf(panelTile, gestures(HandleAction.PANEL))),
        Step(R.string.tutorial_check_title, { it.getString(R.string.tutorial_check_body) },
            { r, e -> e == Event.PANEL_OPENED && r.checked }),
        Step(R.string.tutorial_stack_title, { it.getString(R.string.tutorial_stack_body) },
            { r, e -> e == Event.STACK_CLOSED && r.stackOpened }),
        Step(R.string.tutorial_preview_title, { it.getString(R.string.tutorial_preview_body) },
            { _, e -> e == Event.REPLIED || e == Event.SNOOZED }),
        Step(R.string.tutorial_priority_title, { it.getString(R.string.tutorial_priority_body) },
            { _, e -> e == Event.PRIORITY_SET }),
        Step(R.string.tutorial_quiet_title, { it.getString(R.string.tutorial_quiet_body) },
            { _, e -> e == Event.QUIET_SET }),
        Step(R.string.tutorial_pin_title, { it.getString(R.string.tutorial_pin_body) },
            { _, e -> e == Event.PINNED }),
        Step(R.string.tutorial_clear_title, { it.getString(R.string.tutorial_clear_body) },
            { _, e -> e == Event.CLEARED }),
        Step(R.string.tutorial_close_title, { it.getString(R.string.tutorial_close_body) },
            { _, e -> e == Event.PANEL_CLOSED }),
    )

    // --- Edge handle

    /** Whether the edge handle is on screen: Chronotif on, the handle on, and drawing over apps allowed. */
    private fun handleShown(ctx: Context) =
        Prefs.enabled && Prefs.handleEnabled && android.provider.Settings.canDrawOverlays(ctx)

    /** Every gesture's action, and the app or Custom action it keeps, to tell when one changed. */
    private fun gestureMap(): List<Any?> = HandleGesture.entries.flatMap { g ->
        listOf(Prefs.handleAction(g), Prefs.handleActionApp(g), Prefs.handleActionId(g))
    }

    /** What the Look and Colours Tabs change. */
    private fun handleLook(): List<Any?> = listOf(Prefs.handleShape, Prefs.handleLook, Prefs.handleCount, Prefs.handleCountSize, Prefs.handleOpacity,
        Prefs.handleColour, Prefs.handleNewColour, Prefs.handlePendingColour,
        Prefs.handleColourRgb, Prefs.handleNewRgb, Prefs.handlePendingRgb)

    private val handleSteps = listOf(
        // A gesture other than the Panel's or Search's is held while this part runs (ADR 0066).
        Step(R.string.tutorial_handle_try_title, { ctx ->
            if (!handleShown(ctx)) return@Step ctx.getString(R.string.tutorial_handle_off)
            val lines = HandleGesture.entries.filter { Prefs.handleAction(it) != HandleAction.NONE }.joinToString("\n") {
                ctx.getString(R.string.tutorial_handle_line, ctx.getString(gestureName(it)), ctx.getString(ShortcutPicker.label(Prefs.handleAction(it))))
            }
            ctx.getString(R.string.tutorial_handle_try_body) + "\n\n" + lines
        }, { r, e -> e == Event.HANDLE_GESTURE && r.gestures.size >= 2 },
            extras = listOf(settings(R.string.tutorial_handle_settings, "HANDLE", "handle_gestures") { !handleShown(it) })),
        Step(R.string.tutorial_handle_move_title, { it.getString(R.string.tutorial_handle_move_body) },
            { _, e -> e == Event.HANDLE_MOVED }),
        Step(R.string.tutorial_handle_gestures_title, { it.getString(R.string.tutorial_handle_gestures_body) },
            triedNow = { _, before -> gestureMap() != before }, baseline = { gestureMap() },
            extras = listOf(settings(R.string.tutorial_gestures, "HANDLE", "handle_gestures"))),
        Step(R.string.tutorial_handle_look_title, { it.getString(R.string.tutorial_handle_look_body) },
            triedNow = { _, before -> handleLook() != before }, baseline = { handleLook() },
            extras = listOf(
                settings(R.string.handle_look, "HANDLE", "handle_look"),
                settings(R.string.handle_colours, "HANDLE", "handle_colours"),
            )),
    )

    // --- Actions, with sample actions in place of the library (ADR 0066).

    private val shareSample = Extra(R.string.tutorial_share_sample, null, { true }) { ctx ->
        ctx.startActivity(android.content.Intent(ctx, app.chronotif.ui.ShareActivity::class.java)
            .setAction(android.content.Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, SAMPLE_LINK)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** A gesture or a Lock-screen corner runs a Custom action. */
    private fun actionPlaced(): Boolean =
        HandleGesture.entries.any { Prefs.handleAction(it) == HandleAction.ACTION } ||
            Prefs.lockShortcutLeft == LockShortcut.ACTION || Prefs.lockShortcutRight == LockShortcut.ACTION

    private val actionSteps = listOf(
        Step(R.string.tutorial_favourites_title, { it.getString(R.string.tutorial_favourites_body) },
            { _, e -> e == Event.SAMPLE_CHECKED }),
        Step(R.string.tutorial_keyword_title, { it.getString(R.string.tutorial_keyword_body, SAMPLE_LINK) },
            { _, e -> e == Event.SAMPLE_SENT }),
        Step(R.string.tutorial_share_title, { it.getString(R.string.tutorial_share_body) },
            { _, e -> e == Event.SAMPLE_SHARED }, extras = listOf(shareSample)),
        // Made before it's placed: the pickers offer the user's own actions, and someone new has none.
        Step(R.string.tutorial_own_action_title, { it.getString(R.string.tutorial_own_action_body) },
            triedNow = { ctx, before -> CustomActions.count(ctx) > (before as? Int ?: Int.MAX_VALUE) },
            baseline = { CustomActions.count(it) },
            extras = listOf(settings(R.string.setup_actions, "ACTIONS"))),
        Step(R.string.tutorial_place_action_title, { it.getString(R.string.tutorial_place_action_body) },
            triedNow = { _, _ -> actionPlaced() },
            extras = listOf(
                settings(R.string.tutorial_gestures, "HANDLE", "handle_gestures"),
                settings(R.string.lock_shortcuts, "LOCK", "lock_shortcuts"),
            )),
    )

    // --- Search

    private val searchSteps = listOf(
        Step(R.string.tutorial_pull_title, { it.getString(R.string.tutorial_pull_body) }, { _, e -> e == Event.SEARCH }),
        Step(R.string.tutorial_hold_title, { ctx ->
            handleGesture(HandleAction.SEARCH)?.let { ctx.getString(R.string.tutorial_hold_body, ctx.getString(doing(it))) }
                ?: ctx.getString(R.string.tutorial_hold_none)
        }, { _, e -> e == Event.SEARCH_ELSEWHERE }, extras = listOf(gestures(HandleAction.SEARCH))),
        Step(R.string.tutorial_answer_title, { it.getString(R.string.tutorial_answer_body) }, { _, e -> e == Event.ANSWER_SHOWN }),
        Step(R.string.tutorial_timer_title, { it.getString(R.string.tutorial_timer_body) }, { _, e -> e == Event.CLOCK_SET }),
        Step(R.string.tutorial_define_title, { it.getString(R.string.tutorial_define_body) }, { _, e -> e == Event.DEFINE_SHOWN }),
        Step(R.string.tutorial_number_title, { it.getString(R.string.tutorial_number_body) }, { _, e -> e == Event.NUMBER_SHOWN }),
        Step(R.string.tutorial_app_title, { it.getString(R.string.tutorial_app_body) }, { _, e -> e == Event.APP_TAPPED }),
        Step(R.string.tutorial_home_title, { it.getString(R.string.tutorial_home_body) },
            triedNow = { ctx, _ -> SearchSetup.widgetPlaced(ctx) },
            extras = listOf(
                Extra(R.string.search_setup_widget, R.string.search_setup_widget_manual, SearchSetup::canPinWidget, act = SearchSetup::pinWidget),
                Extra(R.string.search_setup_tile, R.string.search_setup_tile_manual, canAddTile, aside = true) { SearchSetup.addTile(it) },
            )),
        // Search's checklist in Settings shows what each is and does the asking.
        Step(R.string.tutorial_more_title, { it.getString(R.string.tutorial_more_body) }, triedNow = { ctx, _ -> SearchSetup.left(ctx) == 0 },
            extras = listOf(settings(R.string.tutorial_more_open, "SEARCH", "settings_tab_general"))),
    )

    // --- Lock screen, on a stand-in of the lock-screen view while the phone is unlocked.

    private val showLock = Extra(R.string.tutorial_show_lock, null, { !isShown(Surface.LOCK) }) { ctx ->
        ctx.startActivity(app.chronotif.ui.LockActivity.practice(ctx))
    }

    private fun lockMode(label: Int, mode: Int) = Extra(label, null, { true }, picked = { Prefs.lockMode == mode }) {
        Prefs.lockMode = mode
        notice(Event.LOCK_MODE_PICKED)
    }

    private val lockSteps = listOf(
        Step(R.string.tutorial_pile_title, { it.getString(R.string.tutorial_pile_body) },
            { _, e -> e == Event.PILE_FOLDED }, extras = listOf(showLock)),
        Step(R.string.tutorial_pile_tap_title, { it.getString(R.string.tutorial_pile_tap_body) },
            { _, e -> e == Event.PILE_TAPPED }, extras = listOf(showLock)),
        Step(R.string.tutorial_lock_reply_title, { it.getString(R.string.tutorial_lock_reply_body) },
            { _, e -> e == Event.REPLIED }, extras = listOf(showLock)),
        Step(R.string.tutorial_lock_clock_title, { it.getString(R.string.tutorial_lock_clock_body) },
            { _, e -> e == Event.UNLOCK_ASKED }, extras = listOf(showLock)),
        Step(R.string.tutorial_lock_search_title, { it.getString(R.string.tutorial_lock_search_body) },
            { _, e -> e == Event.SEARCH }, extras = listOf(showLock)),
        Step(R.string.tutorial_sleep_title, { ctx ->
            ctx.getString(R.string.tutorial_sleep_body) +
                (if (Prefs.lockDoubleTapSleep) "" else "\n\n" + ctx.getString(R.string.tutorial_sleep_off))
        }, { _, e -> e == Event.SLEPT }, extras = listOf(showLock)),
        Step(R.string.tutorial_shortcut_title, { ctx ->
            ctx.getString(R.string.tutorial_shortcut_body) +
                (if (Prefs.lockShortcutLeft != app.chronotif.core.LockShortcut.NONE ||
                    Prefs.lockShortcutRight != app.chronotif.core.LockShortcut.NONE) "" else "\n\n" + ctx.getString(R.string.tutorial_shortcut_none)) +
                (if (Haptics.on(ctx)) "" else "\n\n" + ctx.getString(R.string.lock_shortcut_haptics_off_desc))
        }, { _, e -> e == Event.SHORTCUT_HELD }, extras = listOf(showLock)),
        // The stand-in opens the real switcher, with the user's own setups (ADR 0066).
        Step(R.string.tutorial_setups_title, { it.getString(R.string.tutorial_setups_body) },
            { _, e -> e == Event.SWITCHER_OPENED }, extras = listOf(showLock)),
        Step(R.string.tutorial_clock_place_title, { it.getString(R.string.tutorial_clock_place_body) },
            triedNow = { _, before -> listOf(Prefs.lockClockPosition, Prefs.lockClockSize) != before },
            baseline = { listOf(Prefs.lockClockPosition, Prefs.lockClockSize) },
            extras = listOf(settings(R.string.lock_clock, "LOCK", "lock_clock"))),
        Step(R.string.tutorial_lock_mode_title, { it.getString(R.string.tutorial_lock_mode_body) },
            { _, e -> e == Event.LOCK_MODE_PICKED },
            extras = listOf(
                lockMode(R.string.lock_off, Prefs.LOCK_OFF),
                lockMode(R.string.lock_new, Prefs.LOCK_WHEN_NEW),
                lockMode(R.string.lock_any, Prefs.LOCK_ALWAYS),
            )),
    )

    private const val MINUTE = 60_000L

    /**
     * The same samples with no part running, for First run's See it (ADR 0083): what the user does
     * to them changes only these samples, and nothing waits on it.
     */
    fun sampleSource(context: Context): TutorialSource =
        samples(context.applicationContext, Part.NOTIFICATIONS, System.currentTimeMillis()) {}

    /** Every part shows the same samples: Search opens over them, and the lock-screen stand-in rests them as its Pile. */
    private fun samples(app: Context, part: Part, now: Long, onEvent: (Event) -> Unit): TutorialSource {
        return when (part) {
            Part.NOTIFICATIONS, Part.HANDLE, Part.SEARCH, Part.ACTIONS, Part.LOCK_SCREEN -> TutorialSource(listOf(
                // Checked already: Earlier.
                Samples.entry(app, Samples.stride, 1, now - 180 * MINUTE) {
                    setContentTitle(app.getString(R.string.sample_stride_title)).setContentText(app.getString(R.string.sample_stride_text))
                },
                Samples.entry(app, Samples.fernbank, 2, now - 120 * MINUTE) {
                    setContentTitle(app.getString(R.string.sample_fernbank_title)).setContentText(app.getString(R.string.sample_fernbank_text))
                },
                // Since the last check: New.
                Samples.entry(app, Samples.daybook, 3, now - 40 * MINUTE) {
                    setContentTitle(app.getString(R.string.sample_daybook_title)).setContentText(app.getString(R.string.sample_daybook_text))
                },
                Samples.entry(app, Samples.parcelly, 4, now - 25 * MINUTE) {
                    setContentTitle(app.getString(R.string.sample_parcelly_title)).setContentText(app.getString(R.string.sample_parcelly_text))
                },
                maya(app, now),
            ), lastCheck = now - 90 * MINUTE, onEvent = onEvent)
        }
    }

    /** Parcelly writes again, for the step that makes it a Priority app. */
    private fun parcellyAgain(app: Context, at: Long) = Samples.entry(app, Samples.parcelly, 6, at) {
        setContentTitle(app.getString(R.string.sample_parcelly_2_title)).setContentText(app.getString(R.string.sample_parcelly_2_text))
    }

    /** Daybook reminds again, for the step that makes it a Quiet app. */
    private fun daybookAgain(app: Context, at: Long) = Samples.entry(app, Samples.daybook, 7, at) {
        setContentTitle(app.getString(R.string.sample_daybook_2_title)).setContentText(app.getString(R.string.sample_daybook_2_text))
    }

    /**
     * Maya Chen's chat on Murmur: two messages from before the part started, and a third at
     * [writesAgainAt] once she writes again. The first two keep their times, so a check still covers them.
     */
    private fun maya(app: Context, startedAt: Long, writesAgainAt: Long? = null): Entry {
        val maya = Samples.person(app.getString(R.string.sample_maya), 0xFFD9435E.toInt())
        return Samples.entry(app, Samples.murmur, 5, writesAgainAt ?: (startedAt - 10 * MINUTE)) {
            val style = Notification.MessagingStyle(Samples.me)
                .addMessage(app.getString(R.string.sample_maya_1), startedAt - 12 * MINUTE, maya)
                .addMessage(app.getString(R.string.sample_maya_2), startedAt - 10 * MINUTE, maya)
            if (writesAgainAt != null) style.addMessage(app.getString(R.string.sample_maya_3), writesAgainAt, maya)
            setStyle(style)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .addAction(Samples.replyButton(app.getString(R.string.sample_reply)))
        }
    }
}
