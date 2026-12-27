// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.chronotif.R
import app.chronotif.core.LockClock

/**
 * The lock-screen view at rest, drawn from the list itself rather than in place of it.
 * The whole list is always laid out, and rest is how it looks scrolled to the top: as many of
 * Priority's and New's cards as fit under the clock sit whole at the bottom (ADR 0091), everything
 * after them is folded under the last one as the Pile (ADR 0011), and slivers and a count stand
 * in for what's folded. Scrolling up unfolds the rest under the finger over [UNFOLD_DP], so
 * nothing is rebuilt mid-gesture. The clock stays put until the list reaches it, then is pushed
 * up and fades. It rests where Clock position puts it, or higher when what rests under it needs
 * the room, and at the top while the artwork shows (ADR 0036). Calls and Media players rest whole
 * just above the resting cards, and the room under the clock is above them (ADR 0043).
 *
 * Tapping a resting card opens that card in place, and cards under it fold to make room. An opened
 * card too tall for the room under the clock rests scrolled by the difference ([restAt]), so it
 * pushes the clock up as the unfold does, and scrolling back down shows its top.
 *
 * With a Media player that has artwork, the artwork rests large above the player in the room the
 * resting cards leave (ADR 0012). Scrolling up shrinks it into the player's
 * thumbnail as the list moves, and a blurred copy stands in for the wallpaper behind everything.
 *
 * The resting cards can be put away (ADR 0108, [PutAway]): they slide off the bottom and a line with
 * their number stands there instead. Only their drawing moves, so nothing is laid out again, and the
 * clock, calls and players stay where they are.
 */
class LockPile(
    private val stage: FrameLayout,
    private val scroll: ScrollView,
    private val clockRoom: View,
    private val clockBox: View,
    private val listBox: LinearLayout,
    private val list: NotifList,
    private val backdrop: ImageView,
    /** Clock position, 0 (top) to [LockClock.POSITION_MAX]. */
    clockPosition: Int,
    /** The most cards to rest whole, however many fit. */
    private val most: Int = Int.MAX_VALUE,
    private val open: () -> Unit,
) {
    /** Clock position, 0 (top) to [LockClock.POSITION_MAX]; set again when another Lock setup is put in use. */
    var clockPosition: Int = clockPosition
        set(v) {
            field = v
            applyStale = true
            stage.requestLayout()
        }
    private val ctx = stage.context
    private val pal = Palette(ctx)
    private val unfold = ctx.dp(UNFOLD_DP).toFloat()
    private val sliver1 = sliver(1, 14)
    private val sliver2 = sliver(2, 12)
    /** The large artwork's corners at rest, as a card's, and as the player's thumbnail it shrinks into. */
    private val artRadius = pal.corner()
    private val thumbRadius = pal.corner(MediaPlayerView.ART_RADIUS_DP)
    private val count = Ui.text(ctx, 13f, pal.onScrim, bold = true, lines = 1).apply {
        gravity = Gravity.CENTER
        background = pal.pressablePill()
        setPadding(ctx.dp(12), ctx.dp(7), ctx.dp(12), ctx.dp(7))
        setOnClickListener { open() }
    }
    /** Holds the slivers and the count above the list, following the last resting card as it scrolls. */
    private val deco = FrameLayout(ctx).apply {
        addView(sliver2, FrameLayout.LayoutParams(-1, ctx.dp(7), Gravity.TOP))
        addView(sliver1, FrameLayout.LayoutParams(-1, ctx.dp(7), Gravity.TOP))
        addView(count, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL))
    }

    /** Stands where the resting cards end while they're put away, and brings them back when tapped. */
    private val awayLine = Ui.text(ctx, 13f, pal.onScrim, bold = true, lines = 1).apply {
        gravity = Gravity.CENTER
        background = pal.pressablePill()
        setPadding(ctx.dp(12), ctx.dp(7), ctx.dp(12), ctx.dp(7))
        visibility = View.GONE
        setOnClickListener { settle(away = false) }
    }

    /** The large artwork, drawn over the list's art room and shrunk into the player's thumbnail. */
    private val big = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = View.GONE
        pivotX = 0f
        pivotY = 0f
        elevation = 0f
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(clip, radius)
        }
        clipToOutline = true
    }
    /** The part of [big] that shows, in its own (unscaled) coordinates, and its corner radius. */
    private val clip = Rect()
    private var radius = 0f
    /** How far below the top the clock rests, worked out while the list rests. */
    private var clockRest = 0
    /** The artwork's size at rest, set while fitting the room. */
    private var artW = 0
    private var artH = 0
    private var backdropOf: Drawable? = null

    init {
        // Over the list, under the clock.
        // Placed from the left in every language, as [artwork] and [placeDeco] work it out: without
        // a gravity of its own, a child starts at the right in a right-to-left one.
        stage.addView(big, 1, FrameLayout.LayoutParams(0, 0, Gravity.TOP))
        stage.addView(deco, FrameLayout.LayoutParams(-1, -1))
        stage.addView(awayLine, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = ctx.dp(8)
        })
        // Cards put away slide down over the list's bottom padding.
        listBox.clipToPadding = false
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            // Scrolled some other way, such as by TalkBack: the list can't unfold around missing cards.
            if (away > 0f && !resting) bringBack()
            apply()
            if (refit && (resting || progress >= 1f)) {
                refit = false
                fitStale = true
                stage.postInvalidateOnAnimation()
            }
        }
        // Rows can move or change size only in a layout pass; until the next one, what was
        // worked out for the last frame still holds.
        stage.viewTreeObserver.addOnGlobalLayoutListener {
            fitStale = true
            applyStale = true
        }
        // Size the clock's room and the gap before each frame that follows a change in the list.
        stage.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            var tries = 0

            override fun onPreDraw(): Boolean {
                if (fit() && tries++ < 3) return false
                tries = 0
                apply()
                return true
            }
        })
    }

    /** Set by a layout pass: [fit] and [apply] work everything out again. */
    private var fitStale = true
    private var applyStale = true
    /** What [fit] last saw besides layout: the rows, and the artwork it sized the room for. */
    private var fitPlaced = -1
    private var fitArtwork: Drawable? = null
    /** What [apply] last drew for besides layout: scroll position, resting place and rows. */
    private var appliedScroll = -1
    private var appliedRest = -1
    private var appliedPlaced = -1

    /**
     * The scroll position the view rests at: 0, or how far an opened card overflows the room
     * under the clock, so its bottom still rests where the Pile does.
     */
    var restAt = 0
        private set
    /** Set when [restAt] moves while resting, until the list has scrolled to it. */
    private var settling = false

    /** How far the Pile has unfolded: 0 resting, 1 open. */
    val progress: Float get() = ((scroll.scrollY - restAt) / unfold).coerceIn(0f, 1f)

    val resting: Boolean get() = scroll.scrollY <= restAt

    /** The scroll position at which the list is open with New at the top of the screen. */
    val openAt: Int
        get() = maxOf(restAt + unfold.toInt(), listBox.top + (list.spacer?.bottom ?: 0) - ctx.dp(8))

    /** The resting card [ev] lands on while the Pile isn't open. */
    fun cardAt(ev: MotionEvent): NotifList.PileCard? =
        if (progress >= 1f || away > 0f) null else pieces.take(whole).firstOrNull { c -> c.rows.any { it !== list.undoRow && on(it, ev) } }

    /** Whether [ev] lands on [card]'s Copy code button. */
    fun hitsCopyCode(card: NotifList.PileCard, ev: MotionEvent): Boolean = card.rows.any { row ->
        ((row as? StackView)?.card ?: row as? CardView)?.hitsCopyCode(ev.rawX.toInt(), ev.rawY.toInt()) == true
    }

    /** Opens [card] in place; false when it has nothing to open. */
    fun openCard(card: NotifList.PileCard): Boolean {
        lead = card.keys
        return list.openPileCard(card)
    }

    /** Closes the resting cards that are open; false when none is. */
    fun closeCards(): Boolean {
        val opened = pieces.take(whole).filter { it.opened }
        if (opened.isEmpty()) return false
        list.closePileCards(opened)
        return true
    }

    /** Whether [ev] lands on the count under the Pile while it isn't open. */
    fun hitsCount(ev: MotionEvent): Boolean = progress < 1f && away == 0f && count.visibility == View.VISIBLE && on(count, ev)

    // --- Putting the resting cards away (ADR 0108).

    /** How far the resting cards are put away: 0 in their place, 1 gone, with [awayLine] in their stead. */
    var away = 0f
        private set
    private var settler: ValueAnimator? = null
    /** The rows moved by [away], to put back once it's 0 or they no longer rest whole. */
    private val slid = HashSet<View>()
    /** What was put away: each notification, by key, and when it last alerted. */
    private var putAway: Map<String, Long> = emptyMap()

    private fun resting(): Map<String, Long> =
        pieces.flatMap { it.keys }.associateWith { list.source.get(it)?.alertTime ?: 0L }

    /** Whether the list rests, scrolled to its very top, with a card to put away. */
    val canPutAway: Boolean get() = resting && !scroll.canScrollVertically(-1) && pieces.any { it.keys.isNotEmpty() }

    /** How far the resting cards slide until the first one is off the bottom, in px. */
    val awayDistance: Float
        get() = (stage.height - (listBox.top + (card.firstOrNull()?.top ?: 0) - scroll.scrollY)).coerceAtLeast(1).toFloat()

    /** Whether [ev] lands on the line that stands for the cards put away. */
    fun hitsAwayLine(ev: MotionEvent): Boolean = away > 0f && awayLine.visibility == View.VISIBLE && on(awayLine, ev)

    fun dragTo(to: Float) {
        settler?.cancel()
        settler = null
        if (away == 0f) putAway = resting()
        slideTo(to.coerceIn(0f, 1f))
    }

    /** Slides the cards the rest of the way off, or back to their place. */
    fun settle(away: Boolean) {
        settler?.cancel()
        settler = null
        if (this.away == 0f) {
            if (!away || !canPutAway) return
            putAway = resting()
        }
        val to = if (away) 1f else 0f
        settler = ValueAnimator.ofFloat(this.away, to).apply {
            duration = Motion.ms(220)
            interpolator = DecelerateInterpolator()
            addUpdateListener { slideTo(it.animatedValue as Float) }
            start()
        }
    }

    private fun bringBack() {
        settler?.cancel()
        settler = null
        slideTo(0f)
    }

    /**
     * After each render: a notification that arrived since, or alerted again, brings the cards back,
     * so nothing new waits behind the line. With none left to stand for, the line goes too.
     */
    fun rendered() {
        if (away == 0f) return
        rows()
        val now = resting()
        when {
            now.isEmpty() -> bringBack()
            now.any { (key, time) -> time > (putAway[key] ?: Long.MIN_VALUE) } -> settle(away = false)
            else -> slide()
        }
    }

    private fun slideTo(to: Float) {
        away = to
        slide()
    }

    /** Draws the resting cards, their slivers and count, and [awayLine] for [away]. */
    private fun slide() {
        if (away == 0f && slid.isEmpty()) return
        val by = awayDistance * away
        if (away > 0f) slid += card
        for (v in slid) {
            v.translationY = by
            v.alpha = 1f - away
            // Off the screen, it takes no touches and TalkBack doesn't read it.
            v.visibility = if (away >= 1f) View.INVISIBLE else View.VISIBLE
        }
        if (away == 0f) slid.clear()
        deco.translationY = by
        deco.alpha = (1f - progress) * (1f - away)
        val n = if (away > 0f) pieces.sumOf { it.keys.size } else 0
        awayLine.visibility = if (n > 0) View.VISIBLE else View.GONE
        // Shows over the second half, once the cards have mostly cleared its place.
        awayLine.alpha = (away * 2f - 1f).coerceIn(0f, 1f)
        if (n > 0) {
            val said = if (n == 1) ctx.getString(R.string.lock_away_one) else ctx.getString(R.string.lock_away_many, n)
            if (awayLine.text != said) awayLine.text = said
        }
    }

    private fun on(v: View, ev: MotionEvent): Boolean =
        v.getGlobalVisibleRect(hit) && hit.contains(ev.rawX.toInt(), ev.rawY.toInt())

    private val hit = Rect()

    /** The cards and stacks of Priority and New, and how many of them, from the first, rest whole. */
    private var pieces: List<NotifList.PileCard> = emptyList()
    private var whole = 0
    /** The notifications of the card last opened at rest: while it's open it stays whole, room or not. */
    private var lead: Set<String> = emptySet()
    /** [whole] is due to be worked out again once the list is at rest or fully open. */
    private var refit = false
    /** The list was fully open when the room changed: how far to scroll with it, so nothing on screen moves. */
    private var shift = 0
    private var keepOpen = false

    /**
     * The rows resting whole, a New header between Priority's cards and New's included; the rest fold
     * under the last one. [after] is every row after the clock's room but the [live] ones. With
     * nothing New the card is empty, and everything folds where Earlier's first row is. Worked out
     * by [rows] when the list places rows, and kept between frames.
     */
    private val card = ArrayList<View>()
    private val inCard = HashSet<View>()
    private val after = ArrayList<View>()
    /** Calls and players between the clock's room and the resting cards: they rest whole and don't fold. */
    private val live = ArrayList<View>()
    /** Where the card's last row is in [after], or -1: the rows past it are clipped under it. */
    private var below = -1
    /** The [NotifList.placed] that [card] and [after] were worked out for. */
    private var rowsPlaced = -1

    private fun rows() {
        if (rowsPlaced == list.placed) return
        rowsPlaced = list.placed
        after.clear()
        live.clear()
        val sp = list.spacer
        if (sp != null) {
            live.addAll(list.live)
            for (i in listBox.indexOfChild(sp) + 1 until listBox.childCount) {
                val v = listBox.getChildAt(i)
                if (v !in live) after += v
            }
        }
        pieces = if (sp != null) list.pile else emptyList()
        rest(whole.coerceIn(minOf(1, pieces.size), pieces.size))
        moved.retainAll { it.parent === listBox }
    }

    /** Rests the first [n] of [pieces] whole; [apply] then folds the rest. */
    private fun rest(n: Int) {
        whole = n
        card.clear()
        inCard.clear()
        val from = pieces.firstOrNull()?.rows?.firstOrNull()?.let(after::indexOf) ?: -1
        val last = pieces.take(n).lastOrNull { it.rows.isNotEmpty() }?.rows?.last()
        below = last?.let(after::indexOf) ?: -1
        if (from in 0..below) {
            card.addAll(after.subList(from, below + 1))
            inCard.addAll(card)
        }
        applyStale = true
        allMoved = false
    }

    /**
     * How many of [pieces] rest whole: as many as fit between the clock, [room] tall and where Clock
     * position puts it, and the bottom, with the slivers and the count for the others. The first
     * always does, and the clock rises for it. Folded rows are laid out too, so their heights are known.
     */
    private fun fitting(room: Int): Int {
        if (pieces.isEmpty()) return 0
        val must = pieces.indexOfFirst { it.opened && it.keys.any(lead::contains) }.coerceAtLeast(0) + 1
        val top = (live.firstOrNull { it.height > 0 && it !== list.artRow } ?: card.firstOrNull())?.top ?: return must
        val clear = ctx.dp(LockClock.CLEARANCE_DP)
        val ceiling = if (room == 0) 0 else LockClock.wanted(clockPosition, stage.height, room, clear) + room + clear
        // What the list has to spare above its rows: without it they would run past the bottom.
        val spare = list.gap + list.artRoom - listBox.top
        var n = must
        for (i in must until minOf(pieces.size, maxOf(must, most))) {
            // A row not placed yet comes on a later frame, which fits again.
            val bottom = pieces[i].rows.lastOrNull()?.takeIf { it.height > 0 }?.bottom ?: break
            if (bottom - top > stage.height) break
            val target = stage.height - decoHeight(pieces.size - i - 1) - ctx.dp(8)
            // The last one can fit where the one before didn't: nothing is left to count under it.
            if (target - (bottom - top) >= ceiling && spare + target - bottom >= 0) n = i + 1
        }
        return n
    }

    /**
     * Makes room for the clock above the list, rests as many cards whole as fit under it, ending
     * at the bottom of the screen when scrolled to the top, and keeps enough below for the unfold. Returns true if anything
     * changed, so the frame is laid out again before it's drawn.
     */
    private fun fit(): Boolean {
        if (stage.height == 0) return false
        rows()
        val featured = list.featured?.takeIf { it.height > 0 }
        val artwork = featured?.artwork
        // Nothing it reads has changed since it last found everything in place.
        if (!fitStale && !settling && !keepOpen && fitPlaced == rowsPlaced && fitArtwork === artwork) return false
        fitStale = false
        fitPlaced = rowsPlaced
        fitArtwork = artwork
        var changed = false
        val room = clockBox.height
        if (clockRoom.layoutParams.height != room) {
            clockRoom.layoutParams = clockRoom.layoutParams.apply { height = room }
            changed = true
        }
        // Mid-unfold the cards stay as they are: folding one there would show.
        val fullyOpen = keepOpen || progress >= 1f
        refit = !(resting || settling || fullyOpen)
        if (!refit) fitting(room).let { if (it != whole) rest(it) }
        val top = card.lastOrNull()
        val first = top ?: after.firstOrNull()
        val before = list.gap + list.artRoom
        var gap = list.gap
        var art = 0
        val sp = list.spacer
        // What rests at the bottom: the Pile, or with nothing to unfold the last call or player.
        val lastLive = live.lastOrNull { it.height > 0 }
        val target = if (first == null) stage.height - ctx.dp(24) else stage.height - decoHeight(pieces.size - whole) - ctx.dp(8)
        val at = listBox.top + when {
            top != null -> top.bottom
            first != null -> first.top
            lastLive != null -> lastLive.bottom
            else -> 0
        }
        if (featured != null && artwork != null && sp != null && (first != null || lastLive != null)) {
            // The room left under the clock, above the player. The artwork takes it, up to the width.
            val free = target - at + list.artRoom + list.gap
            val iw = artwork.intrinsicWidth.takeIf { it > 0 } ?: 1
            val ih = artwork.intrinsicHeight.takeIf { it > 0 } ?: 1
            val aspect = (iw.toFloat() / ih).coerceIn(1f, 2f)
            val maxW = listBox.width - listBox.paddingLeft - listBox.paddingRight - 2 * ctx.dp(ART_INSET_DP)
            val h = minOf((maxW / aspect).toInt(), free - ctx.dp(ART_ABOVE_DP + ART_BELOW_DP + 12))
            if (h >= ctx.dp(ART_MIN_DP)) {
                artH = h
                artW = (h * aspect).toInt()
                art = h + ctx.dp(ART_ABOVE_DP + ART_BELOW_DP)
                gap = free - art
            }
        }
        if (art == 0) gap = if (first == null && lastLive == null) 0 else list.gap + list.artRoom + target - at
        // An opened card taller than the room rests scrolled by what doesn't fit.
        val rest = if (top != null && pieces.take(whole).any { it.opened }) maxOf(0, -gap) else 0
        gap = maxOf(0, gap)
        if (rest != restAt) {
            if (resting && !fullyOpen) settling = true
            restAt = rest
            changed = true
        }
        if (art != list.artRoom) { list.artRoom = art; changed = true }
        if (gap != list.gap) { list.gap = gap; changed = true }
        if (fullyOpen) {
            shift += gap + art - before
            if (changed) keepOpen = true
        }
        // Scroll room for the unfold, even when the list is short.
        val bottom = listBox.top + listBox.height - listBox.paddingBottom
        // With artwork, room to scroll it all the way into the player, too.
        val reach = maxOf(if (first == null) 0 else restAt + unfold.toInt(), art)
        val need = maxOf(ctx.dp(16), stage.height + reach - bottom)
        if (listBox.paddingBottom != need) {
            listBox.setPadding(listBox.paddingLeft, listBox.paddingTop, listBox.paddingRight, need)
            changed = true
        }
        // Once laid out, move to the new resting place, once: the user may scroll from there.
        if (settling && !changed) {
            settling = false
            if (scroll.scrollY != restAt) {
                scroll.scrollTo(0, restAt)
                changed = true
            }
        }
        if (keepOpen && !changed) {
            val to = maxOf(scroll.scrollY + shift, restAt + unfold.toInt())
            keepOpen = false
            shift = 0
            if (scroll.scrollY != to) {
                scroll.scrollTo(0, to)
                changed = true
            }
        }
        return changed
    }

    private fun sliversHeight(folded: Int): Int = ctx.dp(7) * minOf(folded, 2)

    /** The slivers and the count with [folded] cards under the last resting one. */
    private fun decoHeight(folded: Int): Int {
        var h = sliversHeight(folded)
        if (folded > 0 || countLabel() != null) {
            if (count.height == 0) count.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            h += ctx.dp(10) + maxOf(count.height, count.measuredHeight)
        }
        return h
    }

    private fun countLabel(): String? {
        val folded = pieces.size - whole
        // Earlier is only counted when nothing in Priority or New rests above it.
        val e = if (pieces.all { it.keys.isEmpty() }) list.earlierPieces else 0
        if (folded != labelFolded || e != labelEarlier) {
            labelFolded = folded
            labelEarlier = e
            label = when {
                folded > 0 -> ctx.getString(R.string.more_in_stack, folded)
                e > 0 -> ctx.getString(R.string.earlier_count, e)
                else -> null
            }
        }
        return label
    }

    /** [countLabel] for the counts it was last made for. */
    private var label: String? = null
    private var labelFolded = -1
    private var labelEarlier = -1

    /** Rows moved or faded by the fold, to put back once the Pile is open. */
    private val moved = HashSet<View>()

    private fun unfoldRow(v: View) {
        v.translationY = 0f
        v.alpha = 1f
        v.clipBounds = null
        v.visibility = View.VISIBLE
    }

    /** Whether every row to fold is in [moved], since [rows] last changed. */
    private var allMoved = false

    /** The part of a folded row that shows past the last resting card; reused, as the row copies it. */
    private val cut = Rect()

    /**
     * Folds and unfolds the list for the current scroll, and moves the clock and the slivers with
     * it. Run before every frame: rows can arrive over several frames, and each must start folded.
     * With nothing scrolled, laid out or placed since the last frame, only the artwork is drawn again.
     *
     * Folded rows sit [unfold] higher than their place, so while the list scrolls through the
     * unfold they hold still on screen and the last resting card slides up off them, uncovering them.
     * Whatever is still under the card is clipped, since the cards are translucent. A folded row
     * off screen is only hidden; it's moved and faded when it comes on screen.
     */
    fun apply() {
        rows()
        // A row that no longer rests whole folds from its own place.
        if (slid.isNotEmpty()) slid.removeAll { v -> (v !in inCard).also { if (it) unfoldRow(v) } }
        val sy = scroll.scrollY
        if (!applyStale && sy == appliedScroll && restAt == appliedRest && rowsPlaced == appliedPlaced) {
            artwork(sy)
            return
        }
        if (rowsPlaced != appliedPlaced) allMoved = false
        applyStale = false
        appliedScroll = sy
        appliedRest = restAt
        appliedPlaced = rowsPlaced
        val p = progress
        val top = card.lastOrNull()
        val first = top ?: after.firstOrNull()
        for (v in card) if (moved.remove(v)) unfoldRow(v)
        // A folded card whose app turned it into a call rests whole now.
        for (v in live) if (moved.remove(v)) unfoldRow(v)
        if (p >= 1f) {
            moved.forEach(::unfoldRow)
            moved.clear()
            allMoved = false
        } else {
            val lift = -unfold * (1f - p)
            val edge = top?.bottom ?: Int.MIN_VALUE
            // What's on screen, in the list's coordinates.
            val shownTop = sy - listBox.top
            val shownBottom = shownTop + scroll.height
            for (i in after.indices) {
                val v = after[i]
                if (v in inCard) continue
                if (!allMoved) moved += v
                val y = v.top + lift.toInt()
                if (y > shownBottom || y + v.height < shownTop) {
                    if (v.visibility != View.INVISIBLE) v.visibility = View.INVISIBLE
                    continue
                }
                v.translationY = lift
                v.alpha = p
                v.visibility = if (p == 0f) View.INVISIBLE else View.VISIBLE
                val hidden = edge - y
                v.clipBounds = if (i > below && hidden > 0) cut.apply { set(0, minOf(hidden, v.height), v.width, v.height) } else null
            }
            allMoved = true
        }

        // Slivers and the count, under the last resting card (or where Earlier folds), fading as it unfolds.
        val label = countLabel()
        // Where the count stands with nothing New: the clock clears it too.
        var countTop = Int.MAX_VALUE
        if (first == null || p >= 1f || label == null) {
            deco.visibility = View.GONE
        } else {
            deco.visibility = View.VISIBLE
            deco.alpha = 1f - p
            val base = listBox.top + (if (top != null) first.bottom else first.top) - sy
            val folded = pieces.size - whole
            placeDeco(sliver1, ctx.dp(14), base, folded > 0)
            placeDeco(sliver2, ctx.dp(30), base + ctx.dp(7), folded > 1)
            val slivers = sliversHeight(folded)
            if (count.text != label) count.text = label
            count.translationY = (base + slivers + ctx.dp(10)).toFloat()
            if (top == null) countTop = base + slivers + ctx.dp(10)
        }

        // The clock stays until the list's top edge reaches it, then is pushed up and fades.
        // Rows still folded don't count: they only fade in where they'll be. Rows that aren't
        // folded aren't moved, so the first one down the list is the top edge.
        val sp = list.spacer
        val artRow = list.artRow
        var listTop = Int.MAX_VALUE
        for (i in 0 until listBox.childCount) {
            val v = listBox.getChildAt(i)
            if (v.top >= listTop) break
            if (v === sp || v === artRow || v.height <= 0) continue
            // Put away or not, the resting cards keep the clock where it was.
            if (v in slid) {
                listTop = minOf(listTop, v.top)
                continue
            }
            if (v in moved || v.visibility != View.VISIBLE) continue
            listTop = minOf(listTop, v.top + v.translationY.toInt())
        }
        val edge = listBox.top - sy + if (listTop == Int.MAX_VALUE) listBox.height else listTop
        val h = clockBox.height
        // At rest, Clock position decides where the clock sits, rising to clear what rests under
        // it. While the artwork shows it stays at the top, so the artwork keeps its room.
        if (sy == restAt && h > 0) {
            val clear = ctx.dp(LockClock.CLEARANCE_DP)
            val wanted = if (list.artRoom > 0) 0 else LockClock.wanted(clockPosition, stage.height, h, clear)
            clockRest = LockClock.rest(wanted, h, minOf(edge, countTop), clear)
        }
        val y = minOf(clockRest, edge - clockBox.bottom)
        clockBox.translationY = y.toFloat()
        clockBox.alpha = (1f + (y - clockRest).toFloat() / maxOf(1, h)).coerceIn(0f, 1f)

        slide()
        artwork(sy)
    }

    /** Puts a sliver or the count [inset] in from the list's sides, at [y] on screen. */
    private fun placeDeco(v: View, inset: Int, y: Int, show: Boolean) {
        v.visibility = if (show) View.VISIBLE else View.GONE
        val left = listBox.left + listBox.paddingLeft + inset
        val width = listBox.width - listBox.paddingLeft - listBox.paddingRight - 2 * inset
        val lp = v.layoutParams as FrameLayout.LayoutParams
        if (lp.leftMargin != left || lp.width != width) {
            lp.leftMargin = left
            lp.width = width
            v.layoutParams = lp
        }
        v.translationY = y.toFloat()
    }

    /**
     * Draws the large artwork for scroll position [sy]: at rest in the art room, shrinking into the
     * player's thumbnail as the room scrolls away, gone once it's there. Keeps the backdrop current.
     */
    private fun artwork(sy: Int) {
        val featured = list.featured
        val drawable = featured?.artwork
        setBackdrop(drawable)
        val row = list.artRow
        val room = list.artRoom
        if (featured == null || drawable == null || row == null || room == 0 || artW == 0) {
            big.visibility = View.GONE
            featured?.feature(0f)
            return
        }
        val a = (sy / room.toFloat()).coerceIn(0f, 1f)
        if (a >= 1f) {
            big.visibility = View.GONE
            featured.feature(0f)
            return
        }
        if (big.drawable !== drawable) big.setImageDrawable(drawable)
        val lp = big.layoutParams
        if (lp.width != artW || lp.height != artH) {
            lp.width = artW
            lp.height = artH
            big.layoutParams = lp
        }
        big.visibility = View.VISIBLE
        featured.feature(1f - a)

        // From the room (moving with the list) to the thumbnail, eased.
        val e = a * a * (3f - 2f * a)
        val x0 = (stage.width - artW) / 2f
        val y0 = (listBox.top + row.top + ctx.dp(ART_ABOVE_DP) - sy).toFloat()
        val here = stageAt
        val at = thumbAt
        stage.getLocationInWindow(here)
        featured.thumb.getLocationInWindow(at)
        val x1 = (at[0] - here[0]).toFloat()
        val y1 = (at[1] - here[1]).toFloat()
        val tw = featured.thumb.width.toFloat().takeIf { it > 0 } ?: ctx.dp(64).toFloat()
        val th = featured.thumb.height.toFloat().takeIf { it > 0 } ?: tw
        val x = x0 + (x1 - x0) * e
        val y = y0 + (y1 - y0) * e
        val w = artW + (tw - artW) * e
        val h = artH + (th - artH) * e
        // Scale evenly and crop to the shape in between, so the picture never stretches.
        val scale = maxOf(w / artW, h / artH)
        val cw = w / scale
        val ch = h / scale
        val cx = (artW - cw) / 2f
        val cy = (artH - ch) / 2f
        // Only touch the outline when it changes: invalidating it asks for another frame.
        val r = (artRadius + (thumbRadius - artRadius) * e) / scale
        val l = cx.toInt()
        val t = cy.toInt()
        val rr = (cx + cw).toInt()
        val b = (cy + ch).toInt()
        if (clip.left != l || clip.top != t || clip.right != rr || clip.bottom != b || r != radius) {
            clip.set(l, t, rr, b)
            radius = r
            big.invalidateOutline()
        }
        big.scaleX = scale
        big.scaleY = scale
        big.translationX = x - cx * scale
        big.translationY = y - cy * scale
    }

    /** Where the stage and the player's thumbnail are, reused each frame. */
    private val stageAt = IntArray(2)
    private val thumbAt = IntArray(2)

    /**
     * A blurred copy of the artwork behind everything, in place of the wallpaper. It's drawn
     * a few pixels across and stretched, which blurs it on any Android; 12+ smooths it further.
     */
    private fun setBackdrop(d: Drawable?) {
        if (d === backdropOf) return
        backdropOf = d
        if (d == null) {
            backdrop.setImageDrawable(null)
            backdrop.visibility = View.GONE
            return
        }
        val small = Bitmap.createBitmap(BACKDROP_PX, BACKDROP_PX, Bitmap.Config.ARGB_8888)
        val iw = d.intrinsicWidth.takeIf { it > 0 } ?: BACKDROP_PX
        val ih = d.intrinsicHeight.takeIf { it > 0 } ?: BACKDROP_PX
        // Cover the square, cropping the longer side.
        val k = maxOf(BACKDROP_PX.toFloat() / iw, BACKDROP_PX.toFloat() / ih)
        val dw = (iw * k).toInt()
        val dh = (ih * k).toInt()
        val old = d.copyBounds()
        d.setBounds((BACKDROP_PX - dw) / 2, (BACKDROP_PX - dh) / 2, (BACKDROP_PX + dw) / 2, (BACKDROP_PX + dh) / 2)
        // A hardware bitmap can't be drawn into a software canvas: no backdrop then.
        val drawn = runCatching { d.draw(Canvas(small)) }.isSuccess
        d.bounds = old
        if (!drawn) {
            backdrop.visibility = View.GONE
            return
        }
        backdrop.setImageBitmap(small)
        backdrop.setColorFilter(BACKDROP_DIM, PorterDuff.Mode.SRC_ATOP)
        if (Build.VERSION.SDK_INT >= 31) {
            val r = ctx.dp(24).toFloat()
            backdrop.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
        }
        backdrop.visibility = View.VISIBLE
    }

    private fun sliver(depth: Int, r: Int) = View(ctx).apply {
        background = pal.sliver(depth, pal.corner(r))
    }

    private companion object {
        /** How far the list scrolls while the Pile unfolds. */
        const val UNFOLD_DP = 140

        /** The large artwork: space above and below it, side inset, smallest worth showing. */
        const val ART_ABOVE_DP = 8
        const val ART_BELOW_DP = 16
        const val ART_INSET_DP = 16
        const val ART_MIN_DP = 120

        const val BACKDROP_PX = 12
        /** Darkens the backdrop so white text stays readable on bright artwork. */
        const val BACKDROP_DIM = 0x66000000
    }
}
