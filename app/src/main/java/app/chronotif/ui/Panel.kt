// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import app.chronotif.CardSource
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.StatusBarSwipe
import app.chronotif.Tutorial
import app.chronotif.UsageData
import app.chronotif.core.Appearance
import app.chronotif.core.Usage
import kotlin.math.roundToInt

/**
 * Opens the panel. It's an overlay window, like the system shade, so the app underneath keeps
 * running (an activity would pause it). Falls back to [PanelActivity] when overlays aren't
 * allowed or the device is locked.
 *
 * The last panel is kept once closed, cards and all, so the next open only updates what changed
 * (ADR 0009). Nothing runs while it's closed. It's let go when memory runs short or its look may
 * be out of date: see [drop].
 */
object Panel {
    // Both are built on the application context, never an activity's.
    @SuppressLint("StaticFieldLeak")
    private var current: OverlayPanel? = null
    @SuppressLint("StaticFieldLeak")
    private var kept: OverlayPanel? = null
    /** When the last overlay panel closed, by uptime. */
    private var closedAt = Long.MIN_VALUE / 2

    /**
     * Launching an activity takes window focus, which closes an open panel; a panel that closed
     * this recently was open when the Open panel entry was used, so [toggle] leaves it closed.
     */
    private const val TOGGLE_WINDOW_MS = 600L

    /**
     * Forgets every panel and when the last one closed. Robolectric keeps this object between
     * tests but starts the clock again, so a [closedAt] from an earlier test reads as just now.
     * For tests only.
     */
    internal fun reset() {
        current?.destroy()
        current = null
        drop()
        closedAt = Long.MIN_VALUE / 2
    }

    fun open(context: Context, focusKey: String? = null, replyIndex: Int = -1, from: Usage.PanelFrom = Usage.PanelFrom.OTHER) {
        UsageData.panelOpened(from)
        val panel = current?.takeIf { !it.closing } ?: overlay(context, pulling = false)
        if (panel == null) {
            openActivity(context, focusKey, replyIndex)
            return
        }
        if (focusKey != null) panel.focusWhenReady(focusKey, replyIndex)
    }

    /**
     * What the Open panel entry does (ADR 0028): closes the panel when it's open, otherwise opens
     * it. Its activity may take window focus before this runs, closing the panel already.
     */
    fun toggle(context: Context, from: Usage.PanelFrom = Usage.PanelFrom.OTHER) {
        val open = current?.takeIf { !it.closing }
        when {
            open != null -> open.close()
            SystemClock.uptimeMillis() - closedAt < TOGGLE_WINDOW_MS -> Unit
            else -> open(context, from = from)
        }
    }

    /**
     * An app came to the front from outside the panel, such as from a heads-up banner. The overlay
     * keeps window focus when an activity starts under it, so nothing else closes it (ADR 0092).
     */
    fun appOpened() {
        current?.remove()
    }

    /** A status-bar pull the panel follows, or null when it can't (the caller then just opens it). */
    interface Pull {
        /** The finger is [dy] px below where it started. */
        fun move(dy: Float)
        /** Let go: opens past a third of the screen or on a flick down, else slides away. True if it opens. */
        fun release(dy: Float, velocityY: Float): Boolean
    }

    fun pull(context: Context): Pull? {
        if (current?.closing == false) return null
        return overlay(context, pulling = true)
    }

    private fun overlay(context: Context, pulling: Boolean): OverlayPanel? {
        val requestedAt = SystemClock.uptimeMillis()
        val app = context.applicationContext
        val locked = app.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        // Opening while it animates out replaces it, rather than losing the request.
        current?.takeIf { it.closing }?.remove()
        if (!Settings.canDrawOverlays(app) || locked) return null
        // A panel kept from before the Tutorial started, or ended, shows the wrong notifications.
        val source = Tutorial.source ?: CardSource.Real
        if (kept?.source !== source) drop()
        // Battery saver, say, turned the phone's blur on or off: the kept panel's dim would be wrong (ADR 0033).
        if (kept?.blurChanged() == true) drop()
        val wasKept = kept != null
        val panel = kept ?: OverlayPanel(app, source)
        kept = null
        if (!panel.show(pulling, PanelView.Timing(requestedAt, wasKept))) return null
        current = panel
        return panel
    }

    /**
     * Lets go of the kept panel, so the next open builds a new one: memory is short, or the
     * theme, font size, language or Chronotif's settings may have changed how it should look. An
     * open one stays up, and goes once it closes.
     */
    fun drop() {
        current?.stale = true
        kept?.destroy()
        kept = null
    }

    fun openActivity(context: Context, focusKey: String? = null, replyIndex: Int = -1) {
        context.startActivity(
            Intent(context, PanelActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .apply {
                    if (focusKey != null) {
                        putExtra(PanelActivity.EXTRA_FOCUS_KEY, focusKey)
                        putExtra(PanelActivity.EXTRA_REPLY_INDEX, replyIndex)
                    }
                },
        )
    }

    internal fun removed(panel: OverlayPanel) {
        if (current === panel) current = null
        closedAt = SystemClock.uptimeMillis()
        if (kept !== panel) kept?.destroy()
        kept = panel.takeUnless { it.stale }
        // Later: this can run inside the window's own touch or focus callback.
        if (panel.stale) Handler(Looper.getMainLooper()).post(panel::destroy)
    }
}

/** The panel as a focusable, full-screen overlay window. Gone as soon as it loses focus. */
internal class OverlayPanel(app: Context, val source: CardSource = CardSource.Real) : NotifList.Host, Panel.Pull {
    private companion object {
        const val FOCUS_TIMEOUT_MS = 3000L
        /** The pull that brings the panel fully in, as a share of the screen's height. */
        const val PULL_FULL = 0.5f
        /** Letting go past this share of the screen opens it. */
        const val PULL_OPENS = 1 / 3f
        /** The blur fading in after a pull. */
        const val BLUR_IN_MS = 160L
        /** A settled pull's dim moving from the panel to the window, with no blur. */
        const val DIM_HANDOVER_MS = 160L
        /** The handover's length with animations off: still a few steps, as one step blinks. */
        const val DIM_HANDOVER_MIN_MS = 96L
        const val WINDOW_UPDATE_MS = 32L
        /**
         * The hidden panel's blur, 1 px: never seen, as it has no surface. At 0 a Window forgets
         * its blur and asks Android again whether the phone blurs when it next gets one, and the
         * answer comes after the open's first frame. The change from 1 px to the full blur also
         * makes it send the blur to the surface the open makes.
         */
        const val HIDDEN_BLUR = 1
        /** While hidden between opens. */
        const val HIDDEN_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    }

    private val ctx: Context = app.getSystemService(DisplayManager::class.java)
        .getDisplay(Display.DEFAULT_DISPLAY)
        .let { app.createDisplayContext(it) }
        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        .let { ContextThemeWrapper(it, R.style.Theme_Chronotif_Panel) }
    private val wm = ctx.getSystemService(WindowManager::class.java)
    /** Whether this panel's Backdrop blurs, as when it was built. */
    private val blur = Backdrop.blurs(ctx)

    /** The phone's blur turned on or off since this was built, so its dim no longer fits. */
    fun blurChanged() = blur != Backdrop.blurs(ctx)
    // Without a blur the window dims instead of the view: Android then gives the status and
    // navigation bars light icons over it, as for the shade. A view scrim leaves them to the app
    // underneath, so the view dims only while a pull is moving (see dimWindow) and over a blur.
    // A window that asks for a dim counts as dimming even at a dim of nothing (AOSP's
    // WindowState.applyDims), so over a blur the bars keep light icons too.
    private val view = PanelView(ctx, this, blur, windowDims = true, source = source) { remove() }
    /** Dropped while open: it isn't kept for the next open. */
    var stale = false
    /** Open: shown, or brought in by a pull. */
    private var attached = false
    /** The window exists, open or hidden between opens. */
    private var added = false
    private var hadFocus = false
    private var pendingFocus: Pair<String, Int>? = null

    val closing get() = view.isClosing

    /** A window that never gets focus (e.g. overlays suppressed) would otherwise never close. */
    private val focusTimeout = Runnable { if (!hadFocus) remove() }

    private val back = if (Build.VERSION.SDK_INT >= 33) OnBackInvokedCallback { view.close() } else null

    /**
     * The panel's window. It's a real [Window], which a view added to the window manager isn't,
     * because only a Window can blur its own surface (ADR 0074). A Dialog is Android's public way
     * to make one outside an activity. It's never shown as a dialog: this class adds and hides
     * [root] itself, as the kept panel needs (ADR 0009), so none of a dialog's own closing runs.
     */
    private val window: Window = object : Dialog(ctx, R.style.Theme_Chronotif_Panel) {
        override fun onAttachedToWindow() {
            // Android 16 (and 13+ with predictive back) routes Back to callbacks, not key events.
            if (Build.VERSION.SDK_INT >= 33) {
                root.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, back!!,
                )
            }
        }

        override fun onDetachedFromWindow() {
            if (Build.VERSION.SDK_INT >= 33) root.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(back!!)
        }

        // For Android 12 and older, and a hardware Back key; the callback above takes the rest.
        @SuppressLint("GestureBackNavigation")
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled && !Overlay.dismissTop(root)) view.close()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            // Like the shade: home, recents or the system shade taking over closes it. The
            // keyboard doesn't take window focus, and neither does an app opened under the
            // panel: see Panel.appOpened.
            if (hasFocus) {
                if (!hadFocus) {
                    hadFocus = true
                    // The keyboard for a reply handoff only shows once the window has focus.
                    pendingFocus?.let { (key, index) -> view.focus(key, index) }
                    pendingFocus = null
                }
            } else if (hadFocus) {
                remove()
            }
        }
    }.window!!

    /** The window's decor. Search, a Preview and What's new lie over the panel in it. */
    private val root: ViewGroup

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = remove()
    }

    private val params: WindowManager.LayoutParams

    init {
        Ui.edgeToEdge(window)
        window.setContentView(view)
        root = window.decorView as ViewGroup
        root.accessibilityPaneTitle = ctx.getString(R.string.tile_label)
        // After the decor exists: making it fills in the theme's own.
        window.attributes = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                // Without it a decor paints the system bars' areas black.
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                // How much it dims is set per open.
                WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = "Chronotif panel"
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            dimAmount = 0f
        }
        params = window.attributes
        // Waiting in the window before it's attached, the blur is in its first frame.
        blurWindow(HIDDEN_BLUR)
    }

    private val blurRadius = Backdrop.radius(ctx)
    /** Faster than this, a pull let go short of a third of the screen still opens: a flick. */
    private val flingVelocity = ctx.dp(1000).toFloat()
    private var settling: ValueAnimator? = null
    /** This pull's window has had its full blur since it showed (Instant blur, ADR 0053). */
    private var blurredAtStart = false
    /** An open over a blur: the panel's own dim fades in as it slides. */
    private var slideDims = false

    /** Slides it away, as Back does. */
    fun close() = view.close()

    fun focusWhenReady(key: String, replyIndex: Int) {
        if (hadFocus) view.focus(key, replyIndex) else pendingFocus = key to replyIndex
    }

    /**
     * Returns false if the window couldn't be added; the caller falls back to the activity. A
     * [pulling] panel starts out of sight and follows [move] until [release].
     */
    fun show(pulling: Boolean, timing: PanelView.Timing? = null): Boolean {
        view.reset()
        hadFocus = false
        pendingFocus = null
        // It starts out of sight. A pull is dimmed by the panel itself until it settles (see
        // settle()). Any other open has its blur before the panel slides in (a blur that comes
        // in late reads as lag), and its dim at once without a blur.
        view.pull(0f)
        // Instant blur (ADR 0053) gives a pull its blur in the frame that shows the window.
        blurredAtStart = pulling && blur && Prefs.instantBlur
        slideDims = blur && !pulling
        // Drawn with the window's first frame, so the panel never shows over a sharp screen.
        if (blur) blurWindow(if (!pulling || blurredAtStart) blurRadius else 0)
        params.dimAmount = if (blur || pulling) 0f else Backdrop.dim(false)
        params.flags = params.flags and HIDDEN_FLAGS.inv()
        root.visibility = View.VISIBLE
        try {
            if (added) wm.updateViewLayout(root, params) else wm.addView(root, params)
        } catch (e: RuntimeException) {
            Log.w("Panel", "Couldn't show the panel window", e)
            destroy()
            return false
        }
        added = true
        attached = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            @Suppress("DEPRECATION") // Still sent by the system for home and recents.
            addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
        }
        // Both come from the system, which reaches non-exported receivers.
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @SuppressLint("UnspecifiedRegisterReceiverFlag") // The flags only exist from API 33.
            ctx.registerReceiver(receiver, filter)
        }
        StatusBarSwipe.ownUiVisible(true)
        view.shown(pulling, timing)
        // Opened without a pull, it slides in the way a full pull ends.
        if (!pulling) settle(opens = true, from = 0f, duration = PanelView.OPEN_MS, pulled = false)
        root.postDelayed(focusTimeout, FOCUS_TIMEOUT_MS)
        return true
    }

    // --- Following a status-bar pull ---

    private val screenHeight get() = root.height.takeIf { it > 0 } ?: wm.currentWindowMetrics.bounds.height()

    override fun move(dy: Float) {
        if (attached && settling == null) progress(dy / (screenHeight * PULL_FULL))
    }

    private fun progress(p: Float) {
        val v = p.coerceIn(0f, 1f)
        view.pull(v)
        view.dim(v)
    }

    override fun release(dy: Float, velocityY: Float): Boolean {
        if (!attached) return false
        val opens = velocityY > flingVelocity || (dy >= screenHeight * PULL_OPENS && velocityY > -flingVelocity)
        settle(opens, view.pullProgress, if (opens) 220L else 180L, pulled = true)
        return opens
    }

    /**
     * Slides the panel the rest of the way in from [from], or back out. A [pulled] panel dims as
     * it goes, and once in, it counts as open and [dimWindow] finishes its Backdrop. Any other
     * open already has the window's blur, or its dim without one; with a blur the panel's own
     * dim comes in as it slides ([slideDims]).
     */
    private fun settle(opens: Boolean, from: Float, duration: Long, pulled: Boolean) {
        settling = ValueAnimator.ofFloat(from, if (opens) 1f else 0f).apply {
            this.duration = Motion.ms(duration)
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener {
                // Closing mid-way (Back, a tap outside) takes over the panel's motion from here.
                if (view.isClosing) {
                    settling = null
                    it.cancel()
                    return@addUpdateListener
                }
                val v = it.animatedValue as Float
                if (pulled || slideDims) progress(v) else view.pull(v)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (settling !== animation) return
                    settling = null
                    if (!opens) {
                        remove()
                        return
                    }
                    if (!pulled) return
                    view.settle()
                    dimWindow()
                }
            })
            start()
        }
    }

    /**
     * Finishes a settled pull's Backdrop. With a blur, the panel's own dim stays (it's the same
     * light tint) and the blur fades in, unless Instant blur already gave it the blur. Without
     * one, the window's dim takes over so the status bar gets light icons over it, in steps 32 ms
     * apart: 5 at Quick, 8 at Normal, 10 at Relaxed. Changing the window's dim lays it out again,
     * which costs a slow phone most of a frame, so it waits until nothing else moves. The
     * window's dim and the panel's own change on different frames, so swapping them in one step
     * blinks the app behind, bright or doubly dark. Each step sends the window a dim and sets the
     * panel's to keep the two as dark as before, and the steps are even in brightness, so a step
     * that lands a frame late only shifts it by one small, even ratio. A [TimeAnimator] keeps its
     * time when animations are off, so the handover still takes at least 3 steps: it isn't motion.
     */
    private fun dimWindow() {
        if (!blur) {
            val full = Backdrop.dim(false)
            val length = maxOf(Motion.ms(DIM_HANDOVER_MS) * animatorScale(), DIM_HANDOVER_MIN_MS.toFloat())
            val steps = maxOf((length / WINDOW_UPDATE_MS).roundToInt(), 1)
            var sent = 0
            settling = TimeAnimator().apply {
                setTimeListener { animator, total, _ ->
                    // Closing takes the panel's dim with it from here.
                    if (view.isClosing) {
                        if (settling === animator) settling = null
                        animator.cancel()
                        return@setTimeListener
                    }
                    val step = minOf((total * steps / length).toInt(), steps)
                    if (step <= sent) return@setTimeListener
                    sent = step
                    params.dimAmount = full * Appearance.handoverStep(full, step.toFloat() / steps)
                    if (attached) runCatching { wm.updateViewLayout(root, params) }
                    view.dim(Appearance.dimAbove(full, params.dimAmount))
                    if (step == steps) {
                        if (settling === animator) settling = null
                        animator.cancel()
                    }
                }
                start()
            }
            return
        }
        if (blurredAtStart) return
        settling = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.ms(BLUR_IN_MS)
            addUpdateListener { if (attached) blurWindow((blurRadius * it.animatedValue as Float).toInt()) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (settling === animation) settling = null
                }
            })
            start()
        }
    }

    /** Android's animator duration scale from Developer options, which a [TimeAnimator] ignores. */
    private fun animatorScale(): Float = if (Build.VERSION.SDK_INT >= 33) {
        ValueAnimator.getDurationScale()
    } else {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    /**
     * The blur the window draws behind itself, drawn with its own next frame: no layout, and no
     * layer shared with other windows' dims (ADR 0074). Android drops it and brings it back with
     * the phone's blur.
     */
    private fun blurWindow(radius: Int) {
        if (blur && Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(radius)
    }

    fun remove() {
        if (!attached) return
        attached = false
        // Cleared first: a cancelled animation still ends, and its end mustn't act on a closed panel.
        val s = settling
        settling = null
        s?.cancel()
        root.removeCallbacks(focusTimeout)
        view.dismissed()
        runCatching { ctx.unregisterReceiver(receiver) }
        // Hidden rather than removed: removing it would drop every card's drawing, and a list
        // of a hundred cards takes a noticeable moment to attach and draw again. Hidden, it isn't
        // shown, takes no touches and can't be focused.
        root.visibility = View.INVISIBLE
        params.flags = params.flags or HIDDEN_FLAGS
        params.dimAmount = 0f
        blurWindow(HIDDEN_BLUR)
        try {
            wm.updateViewLayout(root, params)
        } catch (e: RuntimeException) {
            destroy()
        }
        // A Preview, image viewer or Search left open doesn't come back with the next open.
        for (i in root.childCount - 1 downTo 0) if (root.getChildAt(i) is Overlay) root.removeViewAt(i)
        StatusBarSwipe.ownUiVisible(false)
        Panel.removed(this)
    }

    /** Removes the window for good, open or hidden. */
    fun destroy() {
        if (attached) remove()
        if (!added) return
        added = false
        runCatching { wm.removeViewImmediate(root) }
    }

    // --- Host ---

    override val context: Context get() = ctx

    override fun launched() = remove()

    override fun guarded(action: () -> Unit) = action()
}
