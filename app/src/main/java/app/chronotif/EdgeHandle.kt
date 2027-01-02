// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.annotation.SuppressLint
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleCount
import app.chronotif.core.HandleGesture
import app.chronotif.core.Usage
import app.chronotif.ui.Ui
import app.chronotif.ui.dp
import kotlin.math.abs
import kotlin.properties.Delegates

/** A context for windows laid over other apps on the phone's own screen, which a service's context isn't. */
internal fun Context.overlayContext(): Context =
    createDisplayContext(getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY))
        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)

/**
 * An always-available handle on the screen edge, in the shape and style the user picks. Each
 * Handle gesture runs the action the user set for it (ADR 0022): on a new install a tap or a swipe
 * inward opens Search, a swipe down the panel, and a hold only moves it (ADR 0107). Hold it and drag to
 * move it: it snaps to the nearer side at the height it's let go. Held still, the hold's action, if it has one, runs
 * without waiting for the finger to lift (ADR 0106).
 * What's drawn spans the area that takes touches, so it's easy to hit and never catches a touch
 * where nothing shows, except the thin line and the Button, which sit in a wider touch area. It
 * lights up while anything is NEW, in the accent colour unless another (or none) is picked, and
 * while anything is Pending in the Pending colour, if one is picked (ADR 0055).
 * At rest it shows at the opacity the user picks, so it can sit over text that's being read;
 * touched, it shows at full strength, and fades back a moment after it's let go.
 *
 * It steps aside while a fullscreen app hides the status bar (the keyboard can't be followed: Android
 * tells only the app being typed in), and asks Android to keep the Back gesture off it. MIUI/HyperOS keep their own Back strip on the lower
 * part of the edges regardless, which takes inward swipes there; taps and up or down swipes still
 * reach the tab. Idle cost is one small window with no timers.
 */
class EdgeHandle(service: Context) {
    private val ctx: Context = service.overlayContext()
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: HandleView? = null
    private val params = WindowManager.LayoutParams(
        0, 0,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { title = "Chronotif handle" }

    /** Reported by the window's insets: a fullscreen app has hidden the status bar. */
    private var barHidden = false

    /** Stepped aside for a Screenshot, so the shot doesn't show the handle (ADR 0051). */
    private var asideForShot = false
    private val back = Runnable {
        asideForShot = false
        update()
    }

    private val onChange: () -> Unit = { view?.let(::count) }

    /** Gives [v] its counts; the Pending count only when its count or colour shows it. */
    private fun count(v: HandleView) {
        val c = NotifStore.handleCounts(withPending = v.showsPending)
        v.newCount = c.new
        v.pendingCount = c.pending
    }

    /** Says beside the handle what an action couldn't do (ADR 0056). */
    private val note = HandleNote(ctx, wm)
    private val showNote = HandleActions.Note { icon, text, onTap ->
        // A note from a gesture made before the handle hid (Play/pause's look-again, the torch) has nowhere to show.
        if (view == null) return@Note
        note.show(icon, text, onTap, Prefs.handleRight, params.x, params.width, params.y + params.height / 2)
    }

    /** Lays the handle out again for a rotation or another screen size, once [ctx] has the new configuration. */
    private val onConfig = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) = update()

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }

    // From Android 12 the window context hears of a rotation itself, after the service does: read
    // in the service's callback, ctx still has the old orientation and screen height. Android 11
    // tells only the application.
    private val configSource: Context =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ctx else service.applicationContext

    companion object {
        /**
         * How long after stepping aside the screenshot is asked for, so the system has drawn a frame
         * without the handle, and how long the handle stays away so the capture is done, in ms.
         */
        private const val ASIDE_SETTLE = 120L
        private const val ASIDE_FOR = 1500L

        /** How long a let-go handle stays at full strength, then how long it takes to fade back, in ms. */
        private const val SETTLE_DELAY = 2000L
        private const val SETTLE_FADE = 500L

        /**
         * How long after the buzz a hold that hasn't moved runs its action (ADR 0111), in ms: time to
         * start a drag. As long as Android's touch-and-hold delay for someone who set a longer one: phones
         * come with 400 or 500.
         */
        internal fun dragTime(touchAndHold: Int = ViewConfiguration.getLongPressTimeout()) =
            if (touchAndHold > 500) touchAndHold.toLong() else 300L

        /** The number a settings preview draws when Count is on, so Count size shows. */
        private const val PREVIEW_COUNT = 12

        /** Width and height of each [Prefs.handleShape] in dp, and the circle's gap from the edge. */
        private val SIZES = mapOf(
            Prefs.SHAPE_TAB to (20 to 120),
            Prefs.SHAPE_HALF_SMALL to (28 to 56),
            Prefs.SHAPE_HALF_LARGE to (36 to 72),
            Prefs.SHAPE_CIRCLE to (44 to 44),
            Prefs.SHAPE_LINE to (24 to 110),
            Prefs.SHAPE_BUTTON to (50 to 50),
        )

        /** How far a shape that sits whole on the screen keeps from the edge, in dp. */
        private fun gap(shape: Int) = when (shape) {
            Prefs.SHAPE_CIRCLE -> 2
            Prefs.SHAPE_BUTTON -> 4
            else -> 0
        }

        /** Width and height in dp of a handle of [shape]. */
        fun size(shape: Int): Pair<Int, Int> = SIZES[shape] ?: SIZES.getValue(Prefs.SHAPE_HALF_SMALL)

        /** What the number sits in for [shape] in [look]: see [HandleCount.Room]. */
        fun countRoom(shape: Int, look: Int): HandleCount.Room = when {
            shape == Prefs.SHAPE_TAB && look == Prefs.LOOK_SOLID -> HandleCount.Room.TAB_SOLID
            shape == Prefs.SHAPE_TAB -> HandleCount.Room.TAB_BADGE
            shape == Prefs.SHAPE_HALF_SMALL -> HandleCount.Room.SMALL_HALF
            shape == Prefs.SHAPE_BUTTON && look == Prefs.LOOK_SOLID -> HandleCount.Room.BUTTON_BOLD
            else -> HandleCount.Room.ROOMY
        }

        /** The handle's usual colour, as RGB: see [Prefs.handleColour]. */
        fun idleColour(colour: Int = Prefs.handleColour): Int = when (colour) {
            Prefs.COLOUR_WHITE -> 0xFFFFFF
            Prefs.COLOUR_BLACK -> 0x1C1C1E
            Prefs.COLOUR_CUSTOM -> Prefs.handleColourRgb
            else -> 0x9A9AA2
        }

        /**
         * The handle's colour for one of the NEW_ constants, as RGB, or null to keep the usual one: the
         * New colour ([Prefs.handleNewColour]) or the Pending colour ([Prefs.handlePendingColour]).
         * [custom] is the RGB that [Prefs.NEW_CUSTOM] stands for.
         */
        fun newColour(context: Context, colour: Int = Prefs.handleNewColour, custom: Int = Prefs.handleNewRgb): Int? = when (colour) {
            Prefs.NEW_UNCHANGED -> null
            Prefs.NEW_CUSTOM -> custom
            Prefs.NEW_BLUE -> 0x0A84FF
            Prefs.NEW_GREEN -> 0x30D158
            Prefs.NEW_ORANGE -> 0xFF9F0A
            Prefs.NEW_RED -> 0xFF453A
            Prefs.NEW_PURPLE -> 0xBF5AF2
            else -> Ui.accent(context) and 0xFFFFFF
        }

        /**
         * A still picture of a right-side handle of [shape] in the current style and colours, against
         * a line standing for the screen edge: drawn by the handle's own code, for settings.
         */
        fun preview(context: Context, shape: Int): View {
            val (w, h) = size(shape)
            val handle = HandleView(context, { _, _ -> }, { _, _ -> }, preview = true).apply {
                this.shape = shape
                look = Prefs.handleLook
                countMode = Prefs.handleCount
                countSize = Prefs.handleCountSize
                idle = idleColour()
                lit = newColour(context)
                pending = newColour(context, Prefs.handlePendingColour, Prefs.handlePendingRgb)
                alpha = Prefs.handleOpacity / 100f
            }
            return FrameLayout(context).apply {
                // The handle draws itself on the physical right, so END has to be right in Arabic too.
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                addView(View(context).apply { setBackgroundColor(0x40808080) },
                    FrameLayout.LayoutParams(context.dp(2), -1, Gravity.END))
                val gap = context.dp(gap(shape))
                addView(handle, FrameLayout.LayoutParams(context.dp(w), context.dp(h), Gravity.END or Gravity.CENTER_VERTICAL).apply {
                    marginEnd = context.dp(2) + gap
                })
            }
        }
    }

    fun show() {
        if (view == null) {
            val v = HandleView(ctx, ::drag, ::drop, ::stepAside, showNote)
            v.setOnApplyWindowInsetsListener { _, insets ->
                val hidden = !insets.isVisible(WindowInsets.Type.statusBars())
                if (hidden != barHidden) {
                    barHidden = hidden
                    update()
                }
                insets
            }
            view = v
            layout()
            try {
                wm.addView(v, params)
            } catch (e: RuntimeException) {
                Log.w("EdgeHandle", "Couldn't add the edge handle", e)
                view = null
                return
            }
            NotifStore.addListener(onChange)
            configSource.registerComponentCallbacks(onConfig)
            UsageData.setupStep(Usage.SetupStep.HANDLE_SHOWN)
        }
        update()
    }

    /**
     * Hides the handle, runs [then] once the system has drawn the screen without it, and brings it
     * back a moment later. A screenshot includes overlays, and the system's capture doesn't offer
     * a way to leave one out.
     */
    private fun stepAside(then: () -> Unit) {
        val v = view ?: return then()
        v.removeCallbacks(back)
        asideForShot = true
        update()
        v.postDelayed({
            then()
            v.postDelayed(back, ASIDE_FOR)
        }, ASIDE_SETTLE)
    }

    fun hide() {
        note.dismiss()
        HandleActions.handleHidden()
        view?.removeCallbacks(back)
        asideForShot = false
        NotifStore.removeListener(onChange)
        configSource.unregisterComponentCallbacks(onConfig)
        view?.animate()?.cancel()
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
    }

    fun update() {
        val v = view ?: return
        val landscape = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val away = (landscape && Prefs.handleHideLandscape) || barHidden || asideForShot
        // Stepped aside, the window stays (so it keeps hearing about the status bar) but draws
        // nothing and takes no touches; at no opacity it doesn't block touches below it.
        params.alpha = if (away) 0f else 1f
        params.flags = if (away) {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        v.right = Prefs.handleRight
        v.idle = idleColour()
        v.lit = newColour(ctx)
        v.pending = newColour(ctx, Prefs.handlePendingColour, Prefs.handlePendingRgb)
        v.shape = Prefs.handleShape
        v.look = Prefs.handleLook
        v.countMode = Prefs.handleCount
        v.countSize = Prefs.handleCountSize
        v.rest = Prefs.handleOpacity / 100f
        count(v)
        layout()
        runCatching { wm.updateViewLayout(v, params) }
    }

    // Physical sides: the setting says left or right, whatever the language's direction.
    @SuppressLint("RtlHardcoded")
    private fun layout() {
        val screenH = wm.currentWindowMetrics.bounds.height()
        val (w, h) = size(Prefs.handleShape)
        params.width = ctx.dp(w)
        params.height = ctx.dp(h)
        params.gravity = Gravity.TOP or if (Prefs.handleRight) Gravity.RIGHT else Gravity.LEFT
        params.x = ctx.dp(gap(Prefs.handleShape))
        params.y = ((screenH - params.height) * Prefs.handleY.coerceIn(0f, 1f)).toInt()
    }

    /** Follows a held handle's drag, centred on the finger; it faces the nearer side as it goes. */
    @SuppressLint("RtlHardcoded")
    private fun drag(x: Float, y: Float) {
        val v = view ?: return
        val bounds = wm.currentWindowMetrics.bounds
        params.gravity = Gravity.TOP or Gravity.LEFT
        params.x = (x - params.width / 2f).toInt().coerceIn(0, bounds.width() - params.width)
        params.y = (y - params.height / 2f).toInt().coerceIn(0, bounds.height() - params.height)
        v.right = x > bounds.width() / 2f
        runCatching { wm.updateViewLayout(v, params) }
    }

    /** Let go: the handle snaps to the nearer side at this height, which settings show too. */
    private fun drop(x: Float, y: Float) {
        val bounds = wm.currentWindowMetrics.bounds
        Prefs.handleRight = x > bounds.width() / 2f
        Prefs.handleY = ((y - params.height / 2f) / (bounds.height() - params.height)).coerceIn(0f, 1f)
        update()
        Tutorial.notice(TutorialSource.Event.HANDLE_MOVED)
    }

    @SuppressLint("ViewConstructor")
    private class HandleView(
        context: Context,
        private val onDrag: (Float, Float) -> Unit,
        private val onDrop: (Float, Float) -> Unit,
        /** Hides the handle while an action runs that shouldn't show it, such as Screenshot. */
        private val onAside: (() -> Unit) -> Unit = { it() },
        /** Shows what an action couldn't do beside the handle. */
        private val onNote: HandleActions.Note = HandleActions.Note { _, _, _ -> },
        /** Only drawn, for settings: no touches, no Back-gesture exclusion. */
        private val preview: Boolean = false,
    ) : View(context) {
        var newCount by redrawing(0)
        /** How many notifications are Pending (ADR 0055); 0 unless [showsPending]. */
        var pendingCount by redrawing(0)
        var right by redrawing(true)
        /** The usual colour, as RGB: see [Prefs.handleColour]. */
        var idle by redrawing(0x9A9AA2)
        /** The colour while anything is New, as RGB, or null to keep [idle]: see [Prefs.handleNewColour]. */
        var lit: Int? by redrawing(0)
        /** The colour while anything is Pending, as RGB, or null to keep [idle]: see [Prefs.handlePendingColour]. */
        var pending: Int? by redrawing(null)
        var shape by redrawing(Prefs.SHAPE_HALF_SMALL, resize = true)
        var look by redrawing(Prefs.LOOK_FROSTED, resize = true)
        /** How big the count is, in percent: see [Prefs.handleCountSize]. */
        var countSize by redrawing(HandleCount.DEFAULT_PERCENT, resize = true)
        /** Which count shows, in either [look]: one of the COUNT_ constants, see [Prefs.handleCount]. */
        var countMode by redrawing(Prefs.COUNT_OFF)
        /** A property that draws the handle again when it changes, with the count sized first for [resize]. */
        private fun <T> redrawing(start: T, resize: Boolean = false) = Delegates.observable(start) { _, old, new ->
            if (old != new) {
                if (resize) sizeCount()
                invalidate()
            }
        }

        /** The opacity at rest, 0 to 1: see [Prefs.handleOpacity]. */
        var rest = 1f
            set(v) {
                field = v
                if (!awake) alpha = v
            }
        /** Touched, or still fading back to [rest] after: shown at full strength until then. */
        private var awake = false

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val count = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = HandleCount.px(HandleCount.BASE_DP, context.resources.displayMetrics.density)
            typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        }
        /** Sets the number's size when its setting, shape or style changes, never per frame. */
        private fun sizeCount() {
            count.textSize = HandleCount.px(HandleCount.sizeDp(countRoom(shape, look), countSize), context.resources.displayMetrics.density)
        }
        private val trigger = context.dp(22).toFloat()
        private val tab = RectF()
        private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        /** Held past the long-press time: dragging moves the handle, lifting or [heldOn] runs the Hold action. */
        private var held = false
        private var dragging = false
        private var downX = 0f
        private var downY = 0f
        private var fired = false

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (preview) return
            // Pixel-style Back gestures leave the tab alone; MIUI's own Back strip ignores this.
            systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
        }

        /** [rgb] at [alpha] (0 to 255). */
        private fun tint(rgb: Int, alpha: Int) = (alpha shl 24) or (rgb and 0xFFFFFF)

        /** The Pending count or colour shows, so [pendingCount] is needed. */
        val showsPending get() = countMode == Prefs.COUNT_ALL || pending != null

        /** Lit while anything is New, unless the New colour is set to stay unchanged. */
        private val newLit get() = newCount > 0 && lit != null
        /** In the Pending colour while anything is Pending and the New colour doesn't apply (ADR 0055). */
        private val pendingLit get() = !newLit && pendingCount > 0 && pending != null
        /** In a colour of its own, drawn at full strength. */
        private val on get() = newLit || pendingLit
        /** The colour to draw in right now, as RGB. */
        private val hue get() = when {
            newLit -> lit!!
            pendingLit -> pending!!
            else -> idle
        }
        /**
         * The number drawn, 0 for none. On All it is the New count while anything is New, else the
         * Pending count, so it goes back to the Pending count after a check (ADR 0055).
         */
        private val shown get() = if (preview && countMode != Prefs.COUNT_OFF) PREVIEW_COUNT else when (countMode) {
            Prefs.COUNT_NEW -> newCount
            Prefs.COUNT_ALL -> if (newCount > 0) newCount else pendingCount
            else -> 0
        }
        private val counting get() = shown > 0
        /** White text on the count badge, black on a light one. */
        private val badgeText get() = if (Color.luminance(tint(hue, 255)) > 0.6f) Color.BLACK else Color.WHITE

        override fun onDraw(canvas: Canvas) {
            when (shape) {
                Prefs.SHAPE_LINE -> drawLine(canvas)
                Prefs.SHAPE_TAB -> drawTab(canvas)
                Prefs.SHAPE_BUTTON -> drawButton(canvas)
                else -> drawRing(canvas)
            }
        }

        private fun drawTab(canvas: Canvas) {
            val solid = look == Prefs.LOOK_SOLID
            fill.color = when {
                solid -> tint(hue, if (on) 255 else 0xC7)
                else -> tint(hue, if (on) 0x4D else 0x52)
            }
            line.color = 0x4DFFFFFF
            line.strokeWidth = 1f
            val w = width.toFloat()
            val h = height.toFloat()
            // Rounded on the inner side only: the outer corners sit past the screen edge.
            val r = context.dp(10).toFloat()
            if (right) tab.set(0f, 0f, w + r, h) else tab.set(-r, 0f, w, h)
            canvas.drawRoundRect(tab, r, r, fill)
            val cx = w / 2
            val cy = h / 2
            if (solid) {
                // The solid tab is its own badge: the number sits straight on it.
                if (counting) drawCount(canvas, cx, cy, badgeText)
                return
            }
            val edge = if (right) 0.5f else w - 0.5f
            canvas.drawLine(edge, r, edge, h - r, line)
            if (counting) {
                fill.color = tint(hue, 255)
                canvas.drawCircle(cx, cy, context.dp(9).toFloat(), fill)
                drawCount(canvas, cx, cy, badgeText)
                return
            }
            // A grip line in the middle.
            fill.color = tint(hue, if (on) 255 else 0xF2)
            val gw = context.dp(if (on) 6 else 5).toFloat()
            val gh = h * 0.5f
            canvas.drawRoundRect(cx - gw / 2, cy - gh / 2, cx + gw / 2, cy + gh / 2, gw / 2, gw / 2, fill)
        }

        /**
         * A ring and a dot in the handle's colour, with nothing drawn around them: the rest of
         * the square takes touches but stays clear, so it hides less of what's under it. Lit while
         * anything is New or Pending, the bold style thicker. With a count on, the number takes the dot's
         * place inside the ring.
         */
        private fun drawButton(canvas: Canvas) {
            val solid = look == Prefs.LOOK_SOLID
            val w = width.toFloat()
            val c = w / 2f
            val stroke = context.dp(if (solid) 3 else 2).toFloat()
            val r = w * 0.3f
            // A faint contrasting edge, so the ring and dot still show on a background of their own colour.
            val edge = if (Color.luminance(tint(hue, 255)) < 0.2f) 0x40FFFFFF else 0x40000000
            line.strokeWidth = stroke + 2f
            line.color = edge
            canvas.drawCircle(c, c, r, line)
            line.strokeWidth = stroke
            line.color = tint(hue, if (on) 255 else 0xD9)
            canvas.drawCircle(c, c, r, line)
            if (counting) {
                drawCount(canvas, c, c, tint(hue, 255))
                return
            }
            val dot = w * 0.17f
            fill.color = edge
            canvas.drawCircle(c, c, dot + 1f, fill)
            fill.color = tint(hue, if (on) 255 else 0xD9)
            canvas.drawCircle(c, c, dot, fill)
        }

        /** A slim line, lit while anything is New or Pending. Too thin for a count or the bold style, it takes neither. */
        private fun drawLine(canvas: Canvas) {
            val w = context.dp(if (on) 5 else 4).toFloat()
            val h = height * 0.62f
            val inset = context.dp(3).toFloat()
            val left = if (right) width - inset - w else inset
            val top = (height - h) / 2
            linePaint.color = tint(hue, if (on) 255 else 0x99)
            canvas.drawRoundRect(left, top, left + w, top + h, w / 2, w / 2, linePaint)
        }

        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            setShadowLayer(context.dp(2).toFloat(), 0f, 0f, 0x55000000)
        }

        /**
         * Circles and half circles are only a border, so what's behind shows through: lit while
         * anything is New or Pending, the bold style thicker. With a count on, the number sits inside.
         * A half circle is a circle centred on the screen edge, its other half off screen.
         */
        private fun drawRing(canvas: Canvas) {
            val solid = look == Prefs.LOOK_SOLID
            val stroke = context.dp(if (solid) 4 else 3).toFloat()
            val half = shape != Prefs.SHAPE_CIRCLE
            val cy = height / 2f
            val c = if (!half) width / 2f else if (right) width.toFloat() else 0f
            val r = (if (half) width.toFloat() else width / 2f) - stroke / 2 - 1f
            // A faint contrasting edge, so the ring still shows on a background of its own colour.
            line.strokeWidth = stroke + 2f
            line.color = if (Color.luminance(tint(hue, 255)) < 0.2f) 0x40FFFFFF else 0x40000000
            canvas.drawCircle(c, cy, r, line)
            line.strokeWidth = stroke
            line.color = tint(hue, if (on) 255 else if (solid) 0xF2 else 0xD9)
            canvas.drawCircle(c, cy, r, line)
            if (counting) {
                val tx = if (!half) c else if (right) width * 0.6f else width * 0.4f
                drawCount(canvas, tx, cy, tint(hue, 255))
            }
        }

        private fun drawCount(canvas: Canvas, x: Float, y: Float, colour: Int) {
            count.color = colour
            val label = if (shown > 99) "99" else shown.toString()
            canvas.drawText(label, x, y - (count.ascent() + count.descent()) / 2, count)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (preview) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wake()
                    downX = e.rawX
                    downY = e.rawY
                    fired = false
                    held = false
                    dragging = false
                    // A tap waiting to see whether a second follows: this touch may be that second one.
                    secondTap = tapPending
                    if (tapPending) {
                        removeCallbacks(singleTap)
                        tapPending = false
                    }
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> when {
                    held -> {
                        if (!dragging && (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop)) {
                            dragging = true
                            removeCallbacks(heldOn)
                        }
                        if (dragging) onDrag(e.rawX, e.rawY)
                    }
                    !fired -> {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (abs(dx) >= trigger || abs(dy) >= trigger) {
                            removeCallbacks(longPress)
                            fired = true
                            HandleGesture.swipe(dx, dy, right, trigger)?.let(::fire)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    stopHold()
                    settle()
                    when {
                        dragging -> onDrop(e.rawX, e.rawY)
                        held -> fire(HandleGesture.HOLD, buzzed = true)
                        !fired -> tap()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    stopHold()
                    settle()
                    if (dragging) onDrop(e.rawX, e.rawY)
                }
            }
            return true
        }

        /** Full strength under the finger, so the touch shows it landed and a drag shows where it goes. */
        private fun wake() {
            awake = true
            animate().cancel()
            alpha = 1f
        }

        /** Let go: back to [rest] after a moment. The fade runs on a hardware layer, so a frame only recomposites it. */
        private fun settle() {
            animate().alpha(rest).setStartDelay(SETTLE_DELAY).setDuration(SETTLE_FADE).withLayer()
                .withEndAction { awake = false }
        }

        /** A tap's [singleTap] is posted, waiting for a second tap. */
        private var tapPending = false
        /** This touch came while a tap waited for a second one. */
        private var secondTap = false

        private val singleTap = Runnable {
            tapPending = false
            fire(HandleGesture.TAP)
        }

        /**
         * A tap acts at once, unless Double-tap has an action: then it waits Android's double-tap
         * timeout to see whether a second tap follows (ADR 0022).
         */
        private fun tap() {
            when {
                secondTap -> fire(HandleGesture.DOUBLE_TAP)
                Prefs.handleAction(HandleGesture.DOUBLE_TAP) == HandleAction.NONE -> fire(HandleGesture.TAP)
                else -> {
                    tapPending = true
                    postDelayed(singleTap, ViewConfiguration.getDoubleTapTimeout().toLong())
                }
            }
            secondTap = false
        }

        /**
         * Held: the buzz says it can be moved now. Drag and the handle follows; let go without
         * moving, or keep holding, and the Hold action runs.
         */
        private val longPress = Runnable {
            if (fired) return@Runnable
            fired = true
            held = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            // With nothing to run, the handle can be dragged however long it's held.
            if (Prefs.handleAction(HandleGesture.HOLD) != HandleAction.NONE) postDelayed(heldOn, dragTime())
        }

        /** Still held in place: the rest of this touch does nothing. Clicks, as it comes a while after the buzz. */
        private val heldOn = Runnable {
            held = false
            fire(HandleGesture.HOLD)
        }

        private fun stopHold() {
            removeCallbacks(longPress)
            removeCallbacks(heldOn)
        }

        /** The handle can be taken away mid-hold, such as when Chronotif is switched off. */
        override fun onDetachedFromWindow() {
            stopHold()
            super.onDetachedFromWindow()
        }

        /** Runs [g]'s action, with a click unless it has none or the hold already buzzed. */
        private fun fire(g: HandleGesture, buzzed: Boolean = false) {
            if (Prefs.handleAction(g) == HandleAction.NONE) return
            if (!buzzed) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            if (Tutorial.holdsGesture(context, g, onNote)) return
            HandleActions.run(context, g, onNote, onAside)
        }
    }
}
