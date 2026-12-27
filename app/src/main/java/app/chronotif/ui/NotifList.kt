// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.animation.LayoutTransition
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.SystemClock
import android.service.notification.NotificationListenerService.Ranking
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.chronotif.Act
import app.chronotif.AppButtons
import app.chronotif.CardSource
import app.chronotif.Apps
import app.chronotif.Content
import app.chronotif.NotifStore
import app.chronotif.Prefs
import app.chronotif.Entry
import app.chronotif.ListenerService
import app.chronotif.LockPolicy
import app.chronotif.R
import app.chronotif.SeenChannels
import app.chronotif.UndoClear
import app.chronotif.Viewable
import app.chronotif.core.Attention
import app.chronotif.core.Kind
import app.chronotif.core.Level
import app.chronotif.core.SwipeAction

/**
 * Renders calls, media, PRIORITY / NEW / EARLIER and the collapsed Running group into a [LinearLayout], shared by the panel and the
 * lock-screen view. Rows are keyed and views reused, so live updates animate in place
 * instead of rebuilding the list.
 */
class NotifList(
    private val host: Host,
    private val container: LinearLayout,
    private val onLock: Boolean,
    /** Whose notifications these are, and where what the user does with them goes. */
    val source: CardSource = CardSource.Real,
) : CardCallbacks {

    interface Host {
        /** Starts what the user opens; the panel and lock screen may be windows, not activities. */
        val context: Context
        /** Something was launched; get out of the way. */
        fun launched()
        /** Run [action] now, or after the user unlocks (lock screen). */
        fun guarded(action: () -> Unit)
        /**
         * As [guarded], for an [action] that finishes later, such as a copy before a share sheet:
         * the host stays up until the action says it's finished, and closes if it launched something.
         */
        fun guardedUntil(action: (finished: (launched: Boolean) -> Unit) -> Unit) =
            guarded { action { opened -> if (opened) launched() } }
        /** Still showing once [guarded] has unlocked, so Search can stay open rather than reopen. */
        val keepsSearchAfterUnlock: Boolean get() = false
        /** Lock screen only: a reply the app wants unlocked first continues in the panel. */
        fun replyElsewhere(e: Entry, actionIndex: Int) {}
    }

    /**
     * One row of the list. Most rows are bound again on every render. A card is [drawn] from its
     * look alone, and drawn again only when the look changes, so reopening a kept panel updates
     * just the cards that changed.
     */
    private class Row private constructor(
        val id: String, val make: () -> View, val look: (() -> Any)?, val draw: (View, Any?) -> Unit,
    ) {
        companion object {
            operator fun invoke(id: String, make: () -> View, bind: (View) -> Unit) = Row(id, make, null) { v, _ -> bind(v) }

            /**
             * [draw] gets the look that decided the redraw, and the draw functions sit in the
             * companion, where the list's state (what's expanded, being replied to, dismissed) is
             * out of reach. What a card shows from elsewhere, such as the entry's ranking, still
             * has to be put in its look by hand: see [CardLook].
             */
            fun <L : Any> drawn(id: String, make: () -> View, look: () -> L, draw: (View, L) -> Unit) =
                Row(id, make, look) { v, l ->
                    @Suppress("UNCHECKED_CAST")
                    draw(v, l as L)
                }
        }
    }

    private val ctx = container.context
    private val pal = Palette(ctx)
    private val views = HashMap<String, View>()
    /** The look each card was last drawn with: see [Row.drawn]. */
    private val bound = HashMap<String, Any?>()
    private val expanded = HashSet<String>()
    private val openStacks = HashSet<String>()
    private var replying: Pair<String, Int>? = null
    private var runningRevealed = false
    /** [Prefs.stackChats], read once per [render]. */
    private var stackChats = true

    /**
     * Lock screen only: room between the clock and New. The lock-screen view sizes it so that,
     * scrolled to the top, the cards resting whole and the Pile end at the bottom (ADR 0011, ADR 0091).
     */
    var gap = 0
        set(v) {
            if (field == v) return
            field = v
            views["sp"]?.let { it.layoutParams = LinearLayout.LayoutParams(-1, v) }
        }

    /**
     * Lock screen only: room above the newest Media player for its artwork, shown large while the
     * list rests (ADR 0012). The lock-screen view sizes it; 0 when there is no artwork to show.
     */
    var artRoom = 0
        set(v) {
            if (field == v) return
            field = v
            views["art"]?.let { it.layoutParams = LinearLayout.LayoutParams(-1, v) }
        }

    /** The row [artRoom] sizes. */
    val artRow: View? get() = views["art"]?.takeIf { it.parent === container }

    /** The player whose artwork shows large: the newest one, on the lock screen, with no call going. */
    val featured: MediaPlayerView?
        get() = (featuredId?.let { views[it] } as? MediaPlayerView)?.takeIf { it.parent === container }
    private var featuredId: String? = null

    /**
     * The row [gap] sizes. On the lock screen it comes first; after it the [live] rows rest on the
     * Pile, and the rows after those are the list the Pile unfolds into.
     */
    val spacer: View? get() = views["sp"]?.takeIf { it.parent === container }

    /** Calls, the artwork's room and Media players, in list order: whole at rest, never folded. */
    val live: List<View> get() = liveIds.mapNotNull { id -> views[id]?.takeIf { it.parent === container } }
    private var liveIds: List<String> = emptyList()

    /**
     * One card or stack of Priority or New, as the lock-screen view rests it: whole under the clock, or
     * folded into the Pile. Opened, a stack is several rows (its header and one card per message).
     */
    inner class PileCard(
        /** The notifications it shows, which stay the same as it opens and closes; none for an Undo row on its own. */
        val keys: Set<String>,
        internal val ids: List<String>,
        /** A stack opened in place, or a card expanded. */
        val opened: Boolean,
        /** Null when there's nothing to open. */
        internal val open: (() -> Unit)?,
        internal val close: () -> Unit,
    ) {
        val rows: List<View> get() = ids.mapNotNull { views[it]?.takeIf { v -> v.parent === container } }
    }

    /** Priority's cards and stacks, then New's cards and Conversation stacks, in list order, as last rendered. */
    var pile: List<PileCard> = emptyList()
        private set

    /**
     * Opens [card] in place, as tapping it in the open list would: a Conversation stack
     * opens with its newest message expanded, a card expands. False when there's nothing to open.
     */
    fun openPileCard(card: PileCard): Boolean {
        val open = card.open?.takeIf { !card.opened } ?: return false
        open()
        render()
        return true
    }

    /** Closes [cards] back to how they rest. */
    fun closePileCards(cards: List<PileCard>) {
        cards.forEach { it.close() }
        render()
    }

    /** What closing one notification's card or stack undoes: opened, expanded, being replied to. */
    private fun closeOf(e: Entry, stackId: String?) = {
        stackId?.let { openStacks -= it }
        expanded.removeAll { it == e.key || it.startsWith("${e.key}#") }
        if (replying?.first.let { it == e.key || it?.startsWith("${e.key}#") == true }) replying = null
    }

    /** The cards or stacks in Earlier, as last rendered. */
    var earlierPieces = 0
        private set
    /** An open Preview or image viewer: whose notification it shows, and whether an update still matches it. */
    private class Open(
        val key: String, val overlay: Overlay,
        /** Its content was hidden already when it opened. */
        val hidden: Boolean = false,
        val stillShows: (Entry) -> Boolean = { true },
    )

    private val overlays = ArrayList<Open>()

    /** Newest arrival time the user has had on screen; feeds the last-check watermark. */
    var shownUpTo = 0L
        private set

    private val transition = RowTransition().apply {
        enableTransitionType(LayoutTransition.CHANGING)
        setDuration(Motion.ms(200))
    }

    /**
     * The panel animates cards into place. The lock-screen view doesn't: its Pile measures where
     * cards are to fold them, and a card caught mid-animation would throw it off.
     */
    private val animates = !onLock

    init {
        if (animates) container.layoutTransition = transition
    }

    /**
     * Back to how a newly built list starts: cards collapsed, no reply box and Running folded. A panel kept between opens calls this so each open starts the same.
     */
    fun resetUi() {
        expanded.clear()
        openStacks.clear()
        openAppStackCards.clear()
        held.clear()
        replying = null
        runningRevealed = false
    }

    /** A conversation focuses its latest message card: see [messageCard]. */
    fun focus(key: String, replyIndex: Int) {
        expanded += key
        if (replyIndex >= 0) replying = key to replyIndex
        openStacks += newStackId(key)
        openStacks += priorityStackId(key)
        openStacks += earlierStackId(key)
    }

    /** Access is granted, but Android has taken too long to connect the listener. */
    private var settled = false
    private var settling = false
    private val settle = Runnable {
        settling = false
        settled = true
        render()
    }

    fun render() {
        val today = Ui.Today()
        stackChats = Prefs.stackChats
        val vis = HashMap<String, LockPolicy.Vis>()
        val lock = if (onLock) LockPolicy.Snapshot(ctx) else null
        val all = source.visible().filter { e ->
            if (lock == null) return@filter true
            val v = LockPolicy.visibility(e, lock)
            vis[e.key] = v
            v != LockPolicy.Vis.HIDE
        }
        // An open overlay shows only what its card may: it closes once the notification is gone,
        // or the lock screen starts hiding its content.
        overlays.removeAll { open ->
            val now = all.firstOrNull { it.key == open.key }
            when {
                !(open.overlay as View).isAttachedToWindow -> true
                now == null || (vis[open.key] == LockPolicy.Vis.REDACT && !open.hidden) || !open.stillShows(now) -> {
                    open.overlay.close()
                    true
                }
                else -> false
            }
        }
        // Mostly read as notifications arrive. This is for a swipe setting picked since, and for a read that failed.
        AppButtons.warm(ctx, all)
        val lastCheck = source.lastCheck
        // Pins and the Priority time limit end by the clock: the list is placed afresh each render.
        val now = System.currentTimeMillis()
        val places = all.associateWith { source.place(it, now) }
        // The lock-screen view keeps all Running behind its pill: its buttons need unlocking anyway (ADR 0090).
        val s = Attention.sections(all, lastCheck, runningInNew = !onLock) { places.getValue(it) }
        val running = s.running
        val rows = ArrayList<Row>()
        shownUpTo = 0L

        fun redacted(e: Entry) = vis[e.key] == LockPolicy.Vis.REDACT

        fun card(e: Entry, style: CardView.Style, newSince: Long = Long.MAX_VALUE) {
            shownUpTo = maxOf(shownUpTo, e.alertTime)
            val look = {
                val r = redacted(e)
                CardLook(e, style, open = e.key in expanded && !r,
                    reply = replying?.takeIf { it.first == e.key }?.second ?: -1, newSince, r,
                    ago = Ui.relTime(ctx, e.alertTime, today),
                    name = conversationName(e), icons = Apps.generation).also {
                    it.today = today
                    it.content = contentOf(e, r)
                }
            }
            rows += Row.drawn("c:${e.key}", { CardView(ctx, this).also(::swipesOwnEntry) }, look, ::drawCard)
        }

        fun player(e: Entry) {
            rows += Row("mp:${e.key}", { MediaPlayerView(ctx, this) }) { v ->
                v as MediaPlayerView
                v.bind(e, contentOf(e, redacted(e)))
                v.swipe.reset(v)
                v.layoutParams = gap(8)
            }
        }

        if (source.connected) {
            container.removeCallbacks(settle)
            settling = false
            settled = false
        }
        val off = !Prefs.enabled
        if (!source.connected && !off && !settled && ListenerService.isEnabled(ctx)) {
            // Android is still connecting, or reconnecting: no message yet, as the cards usually follow at once.
            if (!settling) {
                settling = true
                container.postDelayed(settle, ListenerService.SETTLE_MS)
            }
        } else if (!source.connected) {
            rows += message(if (off) "m:off" else "m:access",
                if (off) R.string.off_title else R.string.no_access_title,
                if (off) R.string.off_body else R.string.no_access_body) {
                if (off) Prefs.settingsSection = "GENERAL"
                host.context.startActivity(Intent(ctx, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                host.launched()
            }
        } else if (s.isEmpty && running.isEmpty()) {
            // The Undo row has the place to itself until it goes.
            if (!onLock && source.undo?.offer == null) rows += message("m:empty", R.string.empty_title, R.string.empty_body)
        }

        // On the lock screen, the room under the clock comes first, so calls and players rest down
        // on the Pile, within reach of the thumb, and the clock keeps the top (ADR 0043).
        if (onLock) rows += Row("sp", { View(ctx) }) { v -> v.layoutParams = LinearLayout.LayoutParams(-1, gap) }
        // Live state first, like the system shade: calls, then media players.
        val liveFrom = rows.size
        s.calls.forEach { card(it, CardView.Style.FULL) }
        featuredId = null
        if (onLock && s.calls.isEmpty() && s.media.isNotEmpty() && !redacted(s.media[0])) {
            featuredId = "mp:${s.media[0].key}"
            rows += Row("art", { View(ctx) }) { v -> v.layoutParams = LinearLayout.LayoutParams(-1, artRoom) }
        }
        s.media.forEach { player(it) }
        liveIds = rows.subList(liveFrom, rows.size).map { it.id }

        // A conversation that lists its messages is split by message: those since its split (the
        // check; for a Priority app its last open or the time limit; for a pinned chat, none) stack
        // in Priority or New, the rest in Earlier
        // (ADR 0002, ADR 0031). Each part sorts by its newest message, the time its card shows: apps
        // quietly repost old chats, which moves the notification's own time.
        val priority = ArrayList<Piece>()
        val fresh = ArrayList<Piece>()
        val earlier = ArrayList<Piece>()
        for (e in s.priority + s.fresh + s.earlier) {
            val place = places.getValue(e)
            val since = place.since
            // What arrived since the split goes to Priority for a Priority app or a pinned card, to New otherwise.
            val above = if (place.priority) priority else fresh
            val c = contentOf(e, redacted(e))
            val hidden = source.hiddenMessages(e.key)
            val incoming = c.messages.filter { it.incoming }
            if (incoming.isEmpty()) {
                when (cardPlace(e, c, hidden, since)) {
                    true -> {
                        val canOpen = !c.redacted && (c.expandable || !e.n.actions.isNullOrEmpty())
                        above += Piece(e.alertTime, e, c, null, whole = true, opened = e.key in expanded,
                            open = { expanded += e.key }.takeIf { canOpen }, close = closeOf(e, null)) { style ->
                            card(e, style, newSince = since)
                        }
                    }
                    false -> earlier += Piece(e.alertTime, e, c, null, whole = true) { style -> card(e, style) }
                    null -> {}
                }
                continue
            }
            val split = Attention.split(e, since, incoming, time = { it.time }, hidden = { it.id in hidden })
            val new = split.new
            val old = split.earlier
            if (new.isNotEmpty()) {
                val stackId = if (above === priority) priorityStackId(e.key) else newStackId(e.key)
                val one = new.singleOrNull()?.let { "${e.key}#${it.id}" }
                val replyingHere = replying?.first.let { r -> r == e.key || new.any { r == "${e.key}#${it.id}" } }
                // Priority or New holds the conversation's newest shown message, which also answers to its key (focus).
                val opened = if (one != null) one in expanded || e.key in expanded
                    else stackId in openStacks || replyingHere
                // A stack opens with its newest message expanded, the one woken up for.
                val open = if (one != null) ({ expanded += one }) else ({
                    openStacks += stackId
                    expanded += e.key
                    source.noticed(CardSource.Noticed.STACK_OPENED)
                })
                above += Piece(new.last().time, e, c, new, whole = true, opened, open, closeOf(e, stackId)) { style ->
                    // Clearing this stack clears the notification, its Earlier part with it (ADR 0002).
                    conversation(stackId, e, c, new, style, rows, today, e.clearable) { dismissAll(listOf(e)) }
                }
            }
            if (old.isNotEmpty()) earlier += Piece(old.last().time, e, c, old, whole = new.isEmpty()) { style ->
                conversation(earlierStackId(e.key), e, c, old, style, rows, today, canClear) { clear(listOf(this)) }
            }
        }

        val pileCards = ArrayList<PileCard>()
        /** Everything drawn since [start] is one more [PileCard]. */
        fun piled(start: Int, keys: Set<String>, opened: Boolean, open: (() -> Unit)?, close: () -> Unit) {
            pileCards += PileCard(keys, rows.subList(start, rows.size).map { it.id }, opened, open, close)
        }
        // Priority apps' cards and pinned cards, above New, never receding at a check. One app's neighbouring cards
        // that arrived close together stack, as in Earlier, but show in full.
        if (priority.isNotEmpty()) {
            rows += header("h:priority", ctx.getString(R.string.section_priority) + "  ${priority.size}", null)
            val stacks = holdOrder("priority", priority, stack = true)
            stacks.forEach { stack ->
                val start = rows.size
                if (stack.size == 1) {
                    val p = stack[0]
                    p.show(CardView.Style.FULL)
                    piled(start, setOf(p.e.key), p.opened, p.open, p.close)
                } else {
                    appStack(stack, rows, today, CardView.Style.FULL)
                    val id = appStackId(stack)
                    piled(start, stack.mapTo(HashSet()) { it.e.key }, appStackOpen(stack) || replyingIn(stack), {
                        openStacks += id
                        source.noticed(CardSource.Noticed.STACK_OPENED)
                    }, {
                        openStacks -= id
                        // A reply in one of its cards would keep it open.
                        if (replyingIn(stack)) replying = null
                    })
                }
            }
        }
        if (fresh.isNotEmpty()) {
            rows += header("h:new", ctx.getString(R.string.section_new) + "  ${fresh.size}", null)
            holdOrder("new", fresh, stack = false).map { it.single() }.forEach { p ->
                val start = rows.size
                p.show(CardView.Style.FULL)
                piled(start, setOf(p.e.key), p.opened, p.open, p.close)
            }
        }
        earlierPieces = earlier.size
        if (earlier.isNotEmpty()) {
            // Clear acts on what Earlier shows, the Earlier part of a conversation that is also in New included.
            rows += header("h:earlier", ctx.getString(R.string.section_earlier),
                clear = { clear(earlier) }.takeIf { earlier.any { it.canClear } })
            // One app's neighbouring cards that arrived close together fold into a stack (ADR 0004).
            // A conversation with several messages is already its own stack, so it stands alone.
            val stacks = holdOrder("earlier", earlier, stack = true)
            for (stack in stacks) {
                if (stack.size == 1) stack[0].show(CardView.Style.RECEDED)
                else appStack(stack, rows, today)
            }
        }

        // Always-running services and other background work, Android's own once checked: out of the way unless asked for.
        if (running.isNotEmpty()) {
            if (!runningRevealed) {
                rows += pill("p:running", ctx.getString(R.string.running_count, running.size)) {
                    runningRevealed = true
                    render()
                }
            } else {
                rows += header("h:running", ctx.getString(R.string.section_running),
                    clear = { dismissAll(running) }.takeIf { running.any { it.clearable } })
                running.forEach { card(it, CardView.Style.COMPACT) }
            }
        }

        placeUndo(rows, pileCards)
        pile = pileCards
        parsed.keys.retainAll(all.mapTo(HashSet()) { it.key })
        reconcile(rows)
    }

    // --- Undo (ADR 0099) ----------------------------------------------------------------

    /** The rows as last rendered, the Undo row left out. */
    private var shownIds: List<String> = emptyList()
    /** The clear the Undo row was placed for. */
    private var undoFor: UndoClear.Offer? = null
    /** The rows that came after what was cleared, nearest first: the Undo row goes above the first still there. */
    private var undoAbove: List<String> = emptyList()

    /** The Undo row, which isn't part of the card it sits next to. */
    val undoRow: View? get() = views[UNDO_ROW]?.takeIf { it.parent === container }

    /** Puts the Undo row in [rows] where the cleared cards were, for as long as they can come back. */
    private fun placeUndo(rows: MutableList<Row>, cards: MutableList<PileCard>) {
        val ids = rows.map { it.id }
        val now = ids.toHashSet()
        val offer = source.undo?.offer
        val fresh = offer != null && offer !== undoFor
        if (fresh) {
            val gone = shownIds.indexOfFirst { it !in now }
            undoAbove = if (gone < 0) emptyList() else shownIds.drop(gone + 1)
        }
        undoFor = offer
        shownIds = ids
        if (offer == null) return
        val at = undoAbove.firstOrNull { it in now }?.let(ids::indexOf) ?: rows.size
        rows.add(at, undoRow(offer))
        if (onLock) restUndo(ids, at, cards)
        if (fresh) container.announceForAccessibility(doneLabel(offer) + ". " + ctx.getString(R.string.undo))
    }

    /**
     * Lock screen only: the Pile folds every row but those of its resting cards, so among them the
     * Undo row, going in at [at] of [ids], counts as part of the card above it or, with none, the
     * one below. With no card left it rests on its own.
     */
    private fun restUndo(ids: List<String>, at: Int, cards: MutableList<PileCard>) {
        fun PileCard.with(rows: List<String>) = PileCard(keys, rows, opened, open, close)
        val above = ids.getOrNull(at - 1)
        val before = cards.indexOfLast { above in it.ids }
        val after = cards.indexOfFirst { ids.indexOf(it.ids.first()) >= at }
        when {
            before >= 0 -> cards[before] = cards[before].let { it.with(it.ids + UNDO_ROW) }
            after >= 0 -> cards[after] = cards[after].let { it.with(listOf(UNDO_ROW) + it.ids) }
            cards.isEmpty() && (above == "sp" || above in liveIds) ->
                cards += PileCard(emptySet(), listOf(UNDO_ROW), opened = false, open = null, close = {})
        }
    }

    private fun doneLabel(offer: UndoClear.Offer): String {
        val (one, many) = when (offer.done) {
            SwipeAction.CLEAR -> R.string.cleared_one to R.string.cleared_many
            SwipeAction.MARK_READ -> R.string.read_one to R.string.read_many
            SwipeAction.ARCHIVE -> R.string.archived_one to R.string.archived_many
            SwipeAction.SNOOZE -> R.string.snoozed_one to R.string.snoozed_many
            SwipeAction.NONE, null -> R.string.swiped_one to R.string.swiped_many
        }
        return if (offer.count == 1) ctx.getString(one) else ctx.getString(many, offer.count)
    }

    /** All of it undoes, so a tap that just misses the word doesn't close the Panel or unlock. */
    private fun undoRow(offer: UndoClear.Offer) = Row(UNDO_ROW, {
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = CardScale.unscaledPx(ctx, 48)
            setPadding(dp(6), 0, dp(2), 0)
            addView(Ui.text(ctx, 13f, pal.onScrimSecondary, lines = 1).apply { Ui.shadow(this) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(chip(ctx.getString(R.string.undo)))
            setOnClickListener {
                source.undo?.undo()
                render()
            }
        }
    }) { v ->
        v as LinearLayout
        val label = doneLabel(offer)
        (v.getChildAt(0) as TextView).text = label
        v.contentDescription = label + ". " + ctx.getString(R.string.undo)
        v.layoutParams = gap(8)
    }

    /** How long Undo stays: longer for someone who asked Android for more time to act. */
    private fun undoMs(): Long = ctx.getSystemService(AccessibilityManager::class.java).getRecommendedTimeoutMillis(
        UNDO_MS, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong()

    /** A card or stack as last shown, for the Held order: its notification and the time it sorted by. */
    private data class HeldCard(val key: String, val time: Long)

    /** Each section's cards as last shown, in order, grouped as its stacks were: see [holdOrder]. */
    private val held = HashMap<String, List<List<HeldCard>>>()

    /**
     * A section's [pieces] in order, newest first, each group one App stack when [stack] (ADR 0004).
     * With the Held order on (ADR 0068), cards already shown keep their places and stacks since
     * the last [resetUi], losing only what has gone. A card that wasn't shown, or now sorts by a
     * later time (new activity), is an arrival: arrivals go above them, newest first. A notification
     * shows at most once per section, so its key names its card there.
     */
    private fun holdOrder(section: String, pieces: List<Piece>, stack: Boolean): List<List<Piece>> {
        fun grouped(ps: List<Piece>): List<List<Piece>> {
            val sorted = ps.sortedByDescending { it.time }
            return if (stack) Attention.appStacks(sorted, time = { it.time }, app = ::stackApp) else sorted.map { listOf(it) }
        }
        fun heldOf(groups: List<List<Piece>>) = groups.map { g -> g.map { HeldCard(it.e.key, it.time) } }
        val before = held[section]
        if (!Prefs.keepOrder || before == null) {
            return grouped(pieces).also { held[section] = heldOf(it) }
        }
        val byKey = pieces.associateBy { it.e.key }
        // A card swiped away keeps its place while Android takes it away, so one the app leaves up comes back there.
        val keptHeld = before.map { g -> g.filter { h -> byKey[h.key]?.let { it.time <= h.time } ?: source.isHiding(h.key) } }
            .filter { it.isNotEmpty() }
        val kept = keptHeld.map { g -> g.mapNotNull { byKey[it.key] } }.filter { it.isNotEmpty() }
        val keptKeys = kept.flatten().mapTo(HashSet()) { it.e.key }
        val arrivals = grouped(pieces.filter { it.e.key !in keptKeys })
        held[section] = heldOf(arrivals) + keptHeld
        return arrivals + kept
    }

    /** A card's [Content] as last worked out: see [contentOf]. */
    private class Parsed(val e: Entry, val ranking: Ranking, val redacted: Boolean, val app: CharSequence, val content: Content)

    /** By notification key, for the notifications last rendered. */
    private val parsed = HashMap<String, Parsed>()

    /**
     * [Content.of], kept until what it's made from changes: a repost (a new [Entry]), a ranking
     * update (the conversation's shortcut names it), the app's name loading, or redaction. Every
     * render would otherwise read every card's extras again.
     */
    private fun contentOf(e: Entry, redacted: Boolean): Content {
        val app = Apps.label(ctx, e)
        parsed[e.key]?.let { p ->
            if (p.e === e && p.ranking === e.ranking && p.redacted == redacted && p.app == app) return p.content
        }
        return Content.of(ctx, e, redacted).also { parsed[e.key] = Parsed(e, e.ranking, redacted, app, it) }
    }

    /** A conversation's title can come from its shortcut, which the ranking carries rather than the notification. */
    private fun conversationName(e: Entry): Any? = if (android.os.Build.VERSION.SDK_INT >= 31) {
        e.ranking.conversationShortcutInfo?.let { listOf(it.id, it.longLabel, it.shortLabel) }
    } else {
        null
    }

    private fun newStackId(key: String) = "new|$key"
    private fun priorityStackId(key: String) = "priority|$key"
    private fun appStackId(stack: List<Piece>) = "app|${stack[0].id}"

    /** The cards each open App stack last showed, by its id, so it can be found again once its id changes. */
    private val openAppStackCards = HashMap<String, Set<String>>()

    /**
     * Whether an App stack is open. Its id names its newest card, so clearing that card changes the
     * id: a stack that shares a card with one open at the last render stays open under its new id.
     */
    private fun appStackOpen(stack: List<Piece>): Boolean {
        val id = appStackId(stack)
        val cards = stack.mapTo(HashSet()) { it.id }
        if (id !in openStacks) {
            val was = openAppStackCards.entries.firstOrNull { (k, v) -> k in openStacks && v.any { it in cards } }?.key
                ?: return false
            openStacks -= was
            openStacks += id
        }
        openAppStackCards[id] = cards
        return true
    }

    /** Whether the card being replied to is in [stack]. */
    private fun replyingIn(stack: List<Piece>): Boolean =
        replying?.first?.let { r -> stack.any { r == it.e.key || r.startsWith("${it.e.key}#") } } == true

    /**
     * What a card stacks by in Earlier and Priority (ADR 0004): its app, or null when it stands alone.
     * A Conversation stack with several messages is already its own stack. With Stack chats from
     * different people off, a chat card only stacks with cards from the same chat (ADR 0049).
     */
    private fun stackApp(p: Piece): String? = when {
        p.msgs != null && p.msgs.size > 1 -> null
        stackChats || !Content.isConversation(p.e.n) -> p.e.appId
        else -> "${p.e.appId}|${Content.chatKey(p.e.n)}"
    }
    private fun earlierStackId(key: String) = "earlier|$key"

    /**
     * Where a card without messages of its own goes: Priority or New (true), Earlier (false) or
     * nowhere (null), split at [since] ([Attention.place]). A conversation whose content is hidden on
     * the lock screen is one card, which follows the messages swiped away in the Panel: it isn't New
     * once its New messages are gone.
     */
    private fun cardPlace(e: Entry, c: Content, hidden: Set<String>, since: Long): Boolean? {
        if (!c.redacted || hidden.isEmpty()) return Attention.above(e, since)
        val msgs = Content.incoming(e.n)
        if (msgs.isEmpty()) return Attention.above(e, since)
        val split = Attention.split(e, since, msgs, time = { it.time }, hidden = { it.id in hidden })
        return when {
            split.new.isNotEmpty() -> true
            split.earlier.isNotEmpty() -> false
            else -> null
        }
    }

    /**
     * One card or Conversation stack in Priority, New or Earlier, at the time it shows; [msgs] is null for a plain
     * notification. [whole] is true when it is everything its notification shows: false for the
     * Earlier part of a conversation that also has messages in Priority or New. [draw] adds its rows in the given style.
     */
    private class Piece(
        val time: Long, val e: Entry, val c: Content, val msgs: List<Content.Msg>?, val whole: Boolean,
        /** As the Pile's card: whether it's open, how it opens (null when there's nothing to open), and how it closes. */
        val opened: Boolean = false, val open: (() -> Unit)? = null, val close: () -> Unit = {},
        val draw: Piece.(CardView.Style) -> Unit,
    ) {
        val id get() = msgs?.singleOrNull()?.let { "${e.key}#${it.id}" } ?: e.key
        /** Hiding messages needs nothing from the app; clearing the notification needs it to be clearable. */
        val canClear get() = !whole || e.clearable

        fun show(style: CardView.Style) = draw(this, style)
    }

    /**
     * Clears what [pieces] show. A piece that is all of its notification clears the notification.
     * The Earlier part of a conversation also in New hides just its messages, so clearing Earlier
     * never takes New messages with it (ADR 0019).
     */
    private fun clear(pieces: List<Piece>) {
        val (whole, parts) = pieces.filter { it.canClear }.partition { it.whole }
        val messages = parts.associate { p -> p.e.key to p.msgs.orEmpty().mapTo(HashSet()) { it.id } }
        clear(Clearing(whole.map { it.e }, messages, whole.size + parts.size))
    }

    /**
     * Hides one message card; once that leaves the conversation nothing to show, clears it. It goes
     * by the conversation as it is now, which may have a message that arrived after the card was made.
     */
    private fun hideMessage(e: Entry, messageId: String) {
        clear(Clearing(emptyList(), mapOf(e.key to setOf(messageId)), 1))
    }

    /**
     * Whether every message [e] shows has been hidden once [clearing] are too. Chronotif then shows nothing of it, so it's
     * cleared in Android too: otherwise the chat would stay in the system shade with no card left
     * to clear it from.
     */
    private fun nothingLeft(e: Entry, clearing: Set<String>): Boolean {
        val ids = Content.incomingIds(e.n)
        return ids.isNotEmpty() && (source.hiddenMessages(e.key) + clearing).containsAll(ids)
    }

    /**
     * What one Clear takes: whole notifications, messages by their notification's key, and the cards
     * that is. A swipe set to something else puts what it does in [later], and names it in [done].
     */
    private class Clearing(val entries: List<Entry>, val messages: Map<String, Set<String>>, val cards: Int,
        val later: List<UndoClear.Later> = emptyList(), val done: SwipeAction? = SwipeAction.CLEAR)

    /** What a swipe on a stack does to each of its cards, to go as one. */
    private var gathering: ArrayList<Clearing>? = null

    private fun clear(c: Clearing) {
        gathering?.let {
            it += c
            return
        }
        // A conversation left with nothing to show goes too, as it is now.
        val emptied = c.messages.mapNotNull { (key, ids) -> source.get(key)?.takeIf { nothingLeft(it, ids) } }
        val entries = (c.entries + emptied).distinctBy { it.key }
        val undo = source.undo
        if (undo != null) {
            undo.start(entries, c.messages, c.cards, undoMs(), c.later, c.done, source::dismissAll)
        } else {
            for ((key, ids) in c.messages) ids.forEach { source.hideMessage(key, it) }
            if (entries.isNotEmpty()) source.dismissAll(entries)
        }
        render()
    }

    /** Runs [swipe] and makes what it clears one Clear, so one Undo brings all of it back. */
    private fun together(swipe: () -> Unit) {
        val all = ArrayList<Clearing>()
        gathering = all
        try {
            swipe()
        } finally {
            gathering = null
        }
        if (all.isEmpty()) return
        val messages = HashMap<String, Set<String>>()
        for (c in all) for ((key, ids) in c.messages) messages.merge(key, ids) { a, b -> a + b }
        clear(Clearing(all.flatMap { it.entries }, messages, all.sumOf { it.cards }, all.flatMap { it.later },
            all.map { it.done }.distinct().singleOrNull()))
    }

    /**
     * One app's neighbouring Earlier or Priority cards, collapsed to the newest with the rest peeking out underneath,
     * or opened in place under the app's name. A reply being typed in one keeps it open.
     */
    private fun appStack(stack: List<Piece>, rows: MutableList<Row>, today: Ui.Today, style: CardView.Style = CardView.Style.RECEDED) {
        val top = stack[0]
        val stackId = appStackId(stack)
        val entries = stack.map { it.e }
        val replyingHere = replyingIn(stack)
        if (appStackOpen(stack) || replyingHere) {
            rows += stackHeader("sh:$stackId", Apps.label(ctx, top.e), stack.any { it.canClear },
                close = {
                    openStacks -= stackId
                    if (replyingHere) replying = null
                    render()
                    source.noticed(CardSource.Noticed.STACK_CLOSED)
                }) {
                openStacks -= stackId
                clear(stack)
            }
            stack.forEach { it.show(CardView.Style.FULL) }
            return
        }
        entries.forEach { shownUpTo = maxOf(shownUpTo, it.alertTime) }
        rows += Row("as:$stackId", { StackView(ctx, this) }) { v ->
            v as StackView
            v.bind(stack.size)
            // Cards, not messages: a one-message chat in the stack counts once, as in the "N earlier" pill (ADR 0048).
            v.card.showCount(stack.size)
            v.card.tapOverride = {
                openStacks += stackId
                render()
                source.noticed(CardSource.Noticed.STACK_OPENED)
            }
            v.card.swipeAllowed = { stack.any { it.canClear } }
            v.card.onSwiped = { clear(stack) }
            swipes(v.card, stack.map { p -> Target(p.e, p.canClear) { clear(listOf(p)) } }) { clear(stack) }
            val msg = top.msgs?.single()
            if (msg != null) {
                v.card.bind(top.e, top.c.forMessage(msg), style, false, -1, today, id = "$stackId#top", at = msg.time)
            } else {
                v.card.bind(top.e, top.c, style, false, -1, today, id = "$stackId#top")
            }
            v.card.swipe.reset(v.card)
            v.layoutParams = gap(8)
        }
    }

    /**
     * A Conversation stack of [msgs] (oldest first): one card for a single message; otherwise
     * collapsed to the latest with a count, or opened into one card per message, newest first.
     * Swiping the collapsed stack, or ×, runs [clear] when [canClear].
     */
    private fun conversation(
        stackId: String, e: Entry, c: Content, msgs: List<Content.Msg>, style: CardView.Style,
        rows: MutableList<Row>, today: Ui.Today, canClear: Boolean, clear: () -> Unit,
    ) {
        shownUpTo = maxOf(shownUpTo, e.alertTime)
        val latest = msgs.last()
        // The conversation's newest shown message answers a focus (reply handoff), even if a newer one was hidden.
        val hidden = source.hiddenMessages(e.key)
        val newest = c.messages.lastOrNull { it.incoming && it.id !in hidden }?.id
        // A reply being typed keeps its card on screen when another message turns it into a stack.
        val replyingHere = replying?.first.let { r -> r == e.key || msgs.any { r == "${e.key}#${it.id}" } }
        when {
            msgs.size == 1 -> rows += messageCard(stackId, e, c, latest, latest.id == newest, style, today)
            stackId in openStacks || replyingHere -> {
                val close = {
                    openStacks -= stackId
                    if (replyingHere) replying = null
                    render()
                    source.noticed(CardSource.Noticed.STACK_CLOSED)
                }
                rows += stackHeader("sh:$stackId", c.title, canClear, close) {
                    openStacks -= stackId
                    clear()
                }
                msgs.asReversed().forEach { rows += messageCard(stackId, e, c, it, it.id == newest, CardView.Style.FULL, today) }
            }
            else -> rows += Row("cs:$stackId", { StackView(ctx, this) }) { v ->
                v as StackView
                v.bind(msgs.size)
                v.card.showCount(msgs.size)
                v.card.tapOverride = {
                    openStacks += stackId
                    render()
                    source.noticed(CardSource.Noticed.STACK_OPENED)
                }
                v.card.swipeAllowed = { canClear }
                v.card.onSwiped = clear
                swipes(v.card, listOf(Target(e, canClear, clear)), clear)
                v.card.bind(e, c.forMessage(latest), style, false, -1, today, id = "$stackId#top", at = latest.time)
                // The thumbnail is the latest message's photo; "+n" counts the others inside.
                if (latest.attachment != null) v.card.showMorePhotos(msgs.count { it.attachment != null } - 1)
                v.card.swipe.reset(v.card)
                v.layoutParams = gap(8)
            }
        }
    }

    /** One message's card. The conversation's latest also answers to its key (reply handoff, [focus]). */
    private fun messageCard(
        stackId: String, e: Entry, c: Content, m: Content.Msg, latest: Boolean, style: CardView.Style, today: Ui.Today,
    ): Row {
        val id = "${e.key}#${m.id}"
        val look = {
            MessageLook(e, c.redacted, m.id, m.time, style, open = id in expanded || (latest && e.key in expanded),
                reply = replying?.takeIf { it.first == id || (latest && it.first == e.key) }?.second ?: -1,
                ago = Ui.relTime(ctx, m.time, today), name = conversationName(e), icons = Apps.generation)
                .also {
                    it.today = today
                    it.content = c
                    it.message = m
                }
        }
        // The row's id holds the notification's key and the message's, so the view keeps its message.
        val make = {
            CardView(ctx, this).apply {
                // Android can't drop one message from a notification, so only Chronotif hides it.
                swipeAllowed = { true }
                onSwiped = { hideMessage(e, m.id) }
                // A message's Clear hides only it; its other actions act on the conversation (ADR 0069),
                // as it is when the drag starts: the card outlives the notification it was made from.
                swipePlan = { side -> plan(side, listOf(Target(live(e), true) { hideMessage(e, m.id) })) { hideMessage(e, m.id) } }
            }
        }
        return Row.drawn("m:$stackId#${m.id}", make, look, ::drawMessage)
    }

    // --- Card callbacks ---------------------------------------------------------------

    override fun onTap(e: Entry, c: Content) {
        if (Act.tapIntent(e.n) == null) {
            if (!c.redacted) onToggleExpand(e, e.key)
            return
        }
        // A call screen shows over the lock screen, as from the system shade, so going back to the call needs no unlock.
        if (onLock && e.kind == Kind.CALL) {
            if (source.open(host.context, e)) host.launched()
            return
        }
        host.guarded { if (source.open(host.context, e)) host.launched() }
    }

    override fun onToggleExpand(e: Entry, id: String) {

        // A latest message card can be open under the notification's key (focus); closing closes both.
        val wasOpen = expanded.remove(id) or (id.startsWith("${e.key}#") && expanded.remove(e.key))
        if (!wasOpen) {
            expanded += id
            // Its buttons are about to show: a press tells Gmail's Delete apart by title (ADR 0080).
            AppButtons.warm(ctx, listOf(e), shown = true)
        } else if (replying?.first == id || replying?.first == e.key) replying = null
        render()
    }

    override fun onAction(e: Entry, id: String, index: Int) {
        val a = e.n.actions?.getOrNull(index) ?: return
        if (Act.replyInput(a) != null) {
            if (onLock && Act.needsUnlock(a)) {
                host.guarded { host.replyElsewhere(e, index) }
            } else {
                expanded += id
                replying = id to index
                render()
            }
            return
        }
        runAction(e, a)
    }

    /** On the lock screen, a button that works in the background runs without unlocking. */
    private fun runAction(e: Entry, a: android.app.Notification.Action) {
        if (onLock && !Act.needsUnlock(a)) {
            source.action(host.context, e, a)
            return
        }
        host.guarded { if (source.action(host.context, e, a)) host.launched() }
    }

    override fun onSendReply(e: Entry, id: String, index: Int, text: CharSequence): Boolean {
        val a = e.n.actions?.getOrNull(index) ?: return false
        if (!source.reply(host.context, e, a, text)) return false
        replying = null
        expanded -= id
        expanded -= e.key
        render()
        return true
    }

    override fun onDismiss(e: Entry) {
        if (e.kind != Kind.MEDIA) {
            dismissAll(listOf(e))
            return
        }
        // Recheck the current session before attempting the system dismissal:
        // playback may have resumed after the swipe began.
        if (!source.dismissMedia(ctx, e)) {
            render()
            return
        }
        // The listener must confirm removal. If Android refuses to cancel the
        // notification, restore the card instead of leaving a phantom dismissal.
        hideUntilGone(listOf(e))
    }

    /** The notification as it is now: apps repost with fresh buttons, and an old one may no longer work. */
    private fun live(e: Entry) = source.get(e.key) ?: e

    override fun onViewImages(anchor: View, e: Entry, items: List<Viewable>, start: Int) {
        val viewer = ImageViewer.show(anchor, items, start, object : ImageViewer.Actions {
            override fun share(start: (finished: (launched: Boolean) -> Unit) -> Unit) = host.guardedUntil(start)

            override fun openInApp() = host.guarded { if (source.open(host.context, live(e))) host.launched() }
        }) ?: return
        overlays += Open(e.key, viewer)
    }

    override fun onPreview(anchor: View, e: Entry, c: Content, at: Long) {
        AppButtons.warm(ctx, listOf(e), shown = true)
        // A message's Preview lasts while that message does (new ones may arrive meanwhile);
        // any other notification's, while what it shows is unchanged.
        val message = c.messages.singleOrNull()?.id
        val shown = Content.signature(e.n)
        val card = anchor as? CardView
        val stillShows: (Entry) -> Boolean =
            if (message != null) { now -> message in Content.incomingIds(now.n) }
            else { now -> Content.signature(now.n) == shown }
        val preview = CardPreview.show(anchor, e, c, at, object : CardPreview.Actions {
            override fun open() = onTap(live(e), c)

            override fun action(index: Int) {
                val now = live(e)
                val a = now.n.actions?.getOrNull(index) ?: return
                runAction(now, a)
            }

            override fun canReplyHere(index: Int) = !onLock || live(e).n.actions?.getOrNull(index)?.let(Act::needsUnlock) == false

            override fun replyElsewhere(index: Int) = host.guarded { host.replyElsewhere(live(e), index) }

            override fun sendReply(index: Int, text: CharSequence): Boolean {
                val now = live(e)
                val a = now.n.actions?.getOrNull(index) ?: return false
                return source.reply(host.context, now, a, text)
            }

            override fun viewImages(anchor: View, items: List<Viewable>, start: Int) = onViewImages(anchor, e, items, start)

            // Clear does what swiping the card would: a message card hides that message, a
            // collapsed stack clears what it shows.
            override fun canClear() = card?.swipeAllowed?.invoke() == true

            override fun clear() {
                card?.onSwiped?.invoke()
            }

            override fun canSnooze() = e.kind == Kind.NOTIFICATION && e.clearable

            override fun snooze(until: Long) = source.snooze(live(e), until)

            override fun levels() = if (e.kind != Kind.NOTIFICATION) null else CardPreview.Levels(
                pinned = source.pinnedUntil(e) > System.currentTimeMillis(),
                app = source.appLevel(e.appId),
                channel = source.channelLevel(e.appId, e.channelId),
                // An app can name a channel after the chat, so a hidden card doesn't say it.
                channelName = if (c.redacted) ctx.getString(R.string.level_channel_hidden) else SeenChannels.name(e),
            )

            override fun setAppLevel(level: Level) = host.guarded { source.setAppLevel(e.appId, level) }

            override fun setChannelLevel(level: Level?) = host.guarded { source.setChannelLevel(e.appId, e.channelId, level) }

            override fun pin(until: Long) = host.guarded { source.pin(e, until) }

            override fun unpin() = host.guarded { source.unpin(e) }
        }) ?: return
        overlays += Open(e.key, preview, c.redacted, stillShows)
        source.noticed(CardSource.Noticed.PREVIEW)
    }

    // --- Swipe actions (ADR 0069, ADR 0072) ---------------------------------------------

    /** A card a swipe acts on: its notification, whether it can be cleared, and how it clears on its own. */
    private class Target(val e: Entry, val canClear: Boolean, val clear: () -> Unit)

    /** What a swipe towards [side] is set to, or null while Swipe actions is off: a plain Clear. */
    private fun swipeSetting(side: Int): SwipeAction? = when {
        !Prefs.swipeActions -> null
        side < 0 -> Prefs.swipeLeft
        else -> Prefs.swipeRight
    }

    private fun can(t: Target) = SwipeAction.Can(
        clear = t.canClear,
        // As the Preview offers Snooze: not for calls, Media players or Running.
        snooze = t.e.kind == Kind.NOTIFICATION && t.e.clearable,
        markRead = AppButtons.find(t.e, AppButtons.Button.MARK_READ) != null,
        archive = AppButtons.find(t.e, AppButtons.Button.ARCHIVE) != null,
    )

    /** Gives [card] Swipe actions over [targets]; [clearAll] is their plain Clear together, as a swipe did before. */
    private fun swipes(card: CardView, targets: List<Target>, clearAll: () -> Unit) {
        card.swipePlan = { side -> plan(side, targets, clearAll) }
    }

    /** A single card's Swipe actions, over whichever notification it shows at the time. */
    private fun swipesOwnEntry(card: CardView) {
        card.swipePlan = { side ->
            val e = card.entry
            if (e == null) SwipeDismiss.Plan(band = null) {} else plan(side, listOf(Target(e, e.clearable) { onDismiss(e) })) { onDismiss(e) }
        }
    }

    /**
     * What a swipe towards [side] will do to [targets], settled now. Button titles that load later
     * (ADR 0072) count from the next drag, so the band never says one thing and does another.
     */
    private fun plan(side: Int, targets: List<Target>, clearAll: () -> Unit): SwipeDismiss.Plan {
        val action = swipeSetting(side) ?: return SwipeDismiss.Plan(band = null, run = clearAll)
        val cans = targets.map(::can)
        val shown = SwipeAction.outcome(action, cans)
        val each = cans.map { SwipeAction.outcome(action, it) }
        val buttons = targets.map { t ->
            when (action) {
                SwipeAction.MARK_READ -> AppButtons.find(t.e, AppButtons.Button.MARK_READ)
                SwipeAction.ARCHIVE -> AppButtons.find(t.e, AppButtons.Button.ARCHIVE)
                else -> null
            }
        }
        return SwipeDismiss.Plan(band(shown)) {
            when (shown) {
                SwipeAction.CLEAR -> clearAll()
                SwipeAction.NONE -> render()
                else -> together {
                    targets.forEachIndexed { i, t ->
                        when (each[i]) {
                            SwipeAction.CLEAR -> t.clear()
                            SwipeAction.SNOOZE -> snoozeFromSwipe(t.e)
                            SwipeAction.MARK_READ, SwipeAction.ARCHIVE -> buttons[i]?.let { press(t.e, it, each[i]) }
                            SwipeAction.NONE -> {}
                        }
                    }
                }
            }
        }
    }

    /** Until a time counted from the swipe, whether or not the snooze first waits for Undo. */
    private fun snoozeFromSwipe(e: Entry) {
        val until = SnoozeLength.until(System.currentTimeMillis())
        val snooze = { now: Entry ->
            source.hideUntilGone(now, GONE_WAIT_MS)
            source.snooze(now, until)
        }
        if (source.undo == null) {
            snooze(e)
            render()
        } else {
            clear(Clearing(emptyList(), emptyMap(), 1, listOf(UndoClear.Later(e, snooze)), SwipeAction.SNOOZE))
        }
    }

    /**
     * Whether pressing [a] can wait for Undo (ADR 0105): not when it opens something, which would
     * come up seconds after the swipe, nor when the lock screen has to ask for an unlock first.
     */
    private fun canWait(a: Notification.Action): Boolean =
        source.undo != null && a.actionIntent?.let(Act::launchesActivity) == false && !(onLock && Act.needsUnlock(a))

    /**
     * Presses the app's own [button] for [action], once it can't be undone any more. One that can't
     * wait is pressed now, unlocking first on the lock screen when it needs that, as its card's button would.
     */
    private fun press(e: Entry, button: Notification.Action, action: SwipeAction) {
        val live = live(e)
        val now = AppButtons.same(live, button)
        if (now == null) {
            // The app took the button away during the drag: the card comes straight back.
            render()
            return
        }
        if (canWait(now)) {
            val context = host.context
            val later = UndoClear.Later(e) { left ->
                // The app may have taken the button away meanwhile: the card then comes back.
                AppButtons.same(left, button)?.let {
                    source.hideUntilGone(left, NotifStore.CONFIRMATION_MS)
                    source.action(context, left, it)
                }
            }
            clear(Clearing(emptyList(), emptyMap(), 1, listOf(later), action))
            return
        }
        // Apps take the card away once it's read or archived, WhatsApp a few seconds later. If one
        // doesn't, it comes back once a repost would no longer count as its confirmation (ADR 0080).
        hideUntilGone(listOf(live), NotifStore.CONFIRMATION_MS)
        runAction(live, now)
    }

    /** What the card slides over for [outcome]: the action, or Clear where the cards fall back to it. */
    private fun band(outcome: SwipeAction): SwipeDismiss.Band =
        when (outcome) {
            SwipeAction.CLEAR -> SwipeDismiss.Band(ctx.getString(R.string.swipe_action_clear), R.drawable.ic_close, 0x8E8E93)
            SwipeAction.SNOOZE -> SwipeDismiss.Band(ctx.getString(R.string.swipe_band_snooze, SnoozeLength.onBand(ctx)),
                R.drawable.ic_snooze, 0xFF9F0A)
            SwipeAction.MARK_READ -> SwipeDismiss.Band(ctx.getString(R.string.swipe_action_mark_read), R.drawable.ic_check,
                Ui.accent(ctx) and 0xFFFFFF)
            SwipeAction.ARCHIVE -> SwipeDismiss.Band(ctx.getString(R.string.swipe_action_archive), R.drawable.ic_archive, 0x30D158)
            SwipeAction.NONE -> SwipeDismiss.Band("", 0, 0, springs = true)
        }

    /**
     * Takes [entries]' cards out of the list at once, so it closes up while Android takes them away;
     * any still there after [wait] ms come back ([CardSource.hideUntilGone]).
     */
    private fun hideUntilGone(entries: List<Entry>, wait: Long = GONE_WAIT_MS) {
        entries.forEach { source.hideUntilGone(it, wait) }
        render()
    }

    private fun dismissAll(entries: List<Entry>) {
        val clearable = entries.filter { it.clearable }
        // If the system refuses, the cards come back.
        if (clearable.isNotEmpty()) clear(Clearing(clearable, emptyMap(), clearable.size)) else render()
    }

    // --- Rows -------------------------------------------------------------------------

    /** A section's title, with Clear when there is something to [clear]. */
    private fun header(id: String, label: String, clear: (() -> Unit)?) = Row(id, {
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(14), dp(2), dp(6))
            addView(Ui.text(ctx, 13f, pal.onScrimSecondary, bold = true, lines = 1).apply { Ui.shadow(this) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(chip(ctx.getString(R.string.clear)))
        }
    }) { v ->
        v as LinearLayout
        (v.getChildAt(0) as TextView).text = label.uppercase()
        v.getChildAt(1).apply {
            visibility = if (clear != null) View.VISIBLE else View.GONE
            setOnClickListener { clear?.invoke() }
        }
        v.layoutParams = gap(0)
    }

    /** An open stack's title, with Show less ([close]) and × ([clear]). Tapping the title closes it too. */
    private fun stackHeader(
        id: String, title: CharSequence, clearable: Boolean, close: () -> Unit, clear: () -> Unit,
    ) = Row(id, {
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(2), dp(2))
            addView(Ui.text(ctx, 17f, pal.onScrim, bold = true, lines = 1).apply { Ui.shadow(this) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(chip(ctx.getString(R.string.show_less)))
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_close)
                imageTintList = ColorStateList.valueOf(pal.onScrim)
                background = pal.pressablePill()
                setPadding(dp(7), dp(7), dp(7), dp(7))
                contentDescription = ctx.getString(R.string.clear)
            }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(8) })
            // Show less and × are drawn under 48 dp, more so at a small Card size.
            touchDelegate = MinTouch(this) { listOf(getChildAt(1), getChildAt(2)) }
        }
    }) { v ->
        v as LinearLayout
        (v.getChildAt(0) as TextView).text = title
        v.setOnClickListener { close() }
        v.getChildAt(1).setOnClickListener { close() }
        v.getChildAt(2).apply {
            visibility = if (clearable) View.VISIBLE else View.GONE
            setOnClickListener { clear() }
        }
        v.layoutParams = gap(6)
    }

    private fun pill(id: String, label: String, onClick: () -> Unit) = Row(id, {
        LinearLayout(ctx).apply {
            gravity = Gravity.CENTER
            addView(chip(""))
        }
    }) { v ->
        v as LinearLayout
        (v.getChildAt(0) as TextView).apply {
            text = label
            setOnClickListener { onClick() }
        }
        v.layoutParams = gap(10)
    }

    private fun message(id: String, title: Int, body: Int, action: (() -> Unit)? = null) = Row(id, {
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(48), 0, dp(48))
            addView(Ui.text(ctx, 17f, pal.onScrim, bold = true).apply { setText(title); Ui.shadow(this) })
            addView(Ui.text(ctx, 15f, pal.onScrimSecondary).apply { setText(body); Ui.shadow(this) },
                Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
            if (action != null) {
                addView(chip(ctx.getString(R.string.open_setup)).apply { setOnClickListener { action() } },
                    Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
            }
        }
    }) { v -> v.layoutParams = gap(0) }

    private fun chip(label: String) = Ui.text(ctx, 13f, pal.onScrim, bold = true, lines = 1).apply {
        text = label
        gravity = Gravity.CENTER
        background = pal.pressablePill()
        setPadding(dp(12), dp(7), dp(12), dp(7))
    }

    private fun gap(top: Int) = Ui.lp().apply { topMargin = dp(top) }

    private fun dp(v: Int) = ctx.dp(v)

    /** Rows still to be placed by [place], on a later frame. */
    private var resume: Runnable? = null

    /**
     * Goes up each time rows are placed, so the lock-screen view's Pile works out which rows it
     * folds only when they may have changed, not on every frame.
     */
    var placed = 0
        private set

    /** Keyed diff: reuse views by id, insert/move/remove only what changed. */
    private fun reconcile(rows: List<Row>) {
        resume?.let(container::removeCallbacks)
        resume = null
        val wanted = rows.mapTo(HashSet()) { it.id }
        for (i in container.childCount - 1 downTo 0) {
            val v = container.getChildAt(i)
            val id = v.tag as? String
            if (id !in wanted) {
                container.removeViewAt(i)
                views.remove(id)
                bound.remove(id)
            }
        }
        // A whole list arriving at once doesn't animate in card by card.
        if (views.isEmpty()) container.layoutTransition = null
        place(rows, 0)
    }

    /**
     * Places [rows] from [from] on. A phone with a hundred cards in Earlier would hold the list
     * back for most of a second if they were all made, or even all updated, at once. So once a
     * screenful is up, the rest are made and updated a few per frame; until then, cards further
     * down keep what they showed before.
     */
    private fun place(rows: List<Row>, from: Int) {
        placed++
        val start = SystemClock.uptimeMillis()
        for (i in from until rows.size) {
            val r = rows[i]
            var v = views[r.id]
            if (i >= FIRST_SCREEN_ROWS && i > from && SystemClock.uptimeMillis() - start >= FRAME_BUDGET_MS) {
                resume = Runnable {
                    resume = null
                    place(rows, i)
                }.also(container::postOnAnimation)
                return
            }
            if (v == null) v = r.make().also { it.tag = r.id; views[r.id] = it }
            val look = r.look?.invoke()
            // A card swiped away that is still listed came back: it's drawn again, back in place.
            if (look == null || bound[r.id] != look || (v as? CardView)?.swipe?.swept == true) {
                r.draw(v, look)
                bound[r.id] = look
            }
            if (container.getChildAt(i) !== v) {
                if (v.parent === container) {
                    container.removeView(v)
                    container.endViewTransition(v)
                }
                container.addView(v, i)
            }
        }
        if (animates) container.layoutTransition = transition
    }

    /**
     * Everything a notification's card shows. [e] compares as the same object, and ranking
     * updates change it in place, so anything a card shows from the ranking has to be in the
     * look too, as the conversation's [name] is. [ago] is the time as shown; [today] only feeds
     * it, so it stays out of equality. [content] is what [e] and [redacted] give, so it stays out too.
     */
    private data class CardLook(
        val e: Entry, val style: CardView.Style, val open: Boolean, val reply: Int, val newSince: Long,
        val redacted: Boolean, val ago: String, val name: Any?, val icons: Int,
    ) {
        lateinit var today: Ui.Today
        lateinit var content: Content
    }

    /**
     * Everything a message's card shows: as [CardLook], for message [msg] at [at]. [content] and
     * [message] are what the entry, [redacted] and [msg] give, built once for the whole
     * conversation; like [today], they stay out of equality.
     */
    private data class MessageLook(
        val e: Entry, val redacted: Boolean, val msg: String, val at: Long, val style: CardView.Style,
        val open: Boolean, val reply: Int, val ago: String, val name: Any?, val icons: Int,
    ) {
        lateinit var today: Ui.Today
        lateinit var content: Content
        lateinit var message: Content.Msg
    }

    private companion object {
        const val UNDO_ROW = "undo"
        const val UNDO_MS = 5000

        /** Rows made at once, whatever they cost: enough to fill the screen. */
        const val FIRST_SCREEN_ROWS = 12

        /** How long a cleared card stays hidden while Android takes it away. */
        const val GONE_WAIT_MS = 900L
        /** Time spent making rows per frame after that. */
        const val FRAME_BUDGET_MS = 8L

        fun drawCard(v: View, l: CardLook) {
            v as CardView
            v.bind(l.e, l.content, l.style, l.open, l.reply, l.today, l.newSince)
            v.swipe.reset(v)
            v.layoutParams = cardGap(v)
        }

        fun drawMessage(v: View, l: MessageLook) {
            v as CardView
            v.bind(l.e, l.content.forMessage(l.message), l.style, l.open, l.reply, l.today, id = "${l.e.key}#${l.msg}", at = l.at)
            v.swipe.reset(v)
            v.layoutParams = cardGap(v)
        }

        fun cardGap(v: View) = Ui.lp().apply { topMargin = v.dp(8) }
    }
}
