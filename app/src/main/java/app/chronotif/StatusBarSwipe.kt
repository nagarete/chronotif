// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.InputMethod
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.EditorInfo
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture
import app.chronotif.core.Usage
import app.chronotif.ui.Motion
import app.chronotif.ui.Panel
import kotlin.math.abs

/**
 * Optional status-bar swipe. An invisible accessibility overlay covers the physical left half of
 * the status bar, where HyperOS opens its notification shade; a tap or downward swipe there opens
 * Chronotif. Ordinary overlays can't sit above the status bar, hence the accessibility service.
 * It can't retrieve window content (see xml/status_bar_swipe.xml), and hears events only while the
 * Panel is open, to close it when an app opens under it ([followOpens], ADR 0110).
 * While it's on, the edge handle's Sleep and System actions, and Double-tap to sleep on the
 * lock-screen view, also use its global actions (ADR 0039, 0050, 0051, 0073), and the Edit
 * actions use its input method ([edit], ADR 0077).
 *
 * Android 16, and TCL's Android 15, take a downward swipe on the status bar for the system shade
 * even so, and cancel the strip's touch; Chronotif then closes that shade and opens the panel
 * (ADR 0042).
 *
 * Shown only while Chronotif and this feature are on, overlays are allowed, the screen is on and
 * unlocked, in portrait, and none of Chronotif's own screens are open. Touches pass through while
 * the status bar is hidden (fullscreen apps), including while it is only revealed temporarily.
 */
class StatusBarSwipe : AccessibilityService() {
    companion object {
        private const val TAG = "StatusBarSwipe"

        /** How often, and for at most how long, a taken swipe's system shade is told to close (ADR 0042). */
        private const val DISMISS_EVERY_MS = 100L
        private const val DISMISS_FOR_MS = 1500L

        /** The connected service, or null when accessibility access is off or not yet bound. */
        var instance: StatusBarSwipe? = null
            private set

        private var ownUiShown = 0

        /**
         * How long after the Panel opens the service starts to hear apps open, in ms: turning it on is a
         * call to the system, which would stutter the slide in.
         */
        private const val HEAR_AFTER_MS = 300L

        /** The Panel's window is open: an app that opens now does so under it. */
        private var panelOpen = false

        /** Called as the Panel's window opens and closes. */
        fun panelShown(open: Boolean) {
            panelOpen = open
            val service = instance ?: return
            service.handler.removeCallbacks(service.followOpens)
            if (open) service.handler.postDelayed(service.followOpens, Motion.ms(HEAR_AFTER_MS)) else service.followOpens.run()
        }

        /** Called while the panel or lock-screen view is shown, so the strip never sits on them. */
        fun ownUiVisible(visible: Boolean) {
            ownUiShown = (ownUiShown + if (visible) 1 else -1).coerceAtLeast(0)
            instance?.refresh()
        }

        fun isEnabled(ctx: Context): Boolean {
            val me = ComponentName(ctx, StatusBarSwipe::class.java).flattenToString()
            val on = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            return on?.split(':')?.any { it.equals(me, ignoreCase = true) } == true
        }
    }

    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private var view: SwipeView? = null
    private var probe: View? = null
    private var barVisible = true
    private var receiverRegistered = false
    private val handler = Handler(Looper.getMainLooper())
    private var dismissUntil = 0L
    private var shadeSeen = false

    @SuppressLint("RtlHardcoded")
    private val params = WindowManager.LayoutParams(
        0, 0,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        title = "Chronotif status bar swipe"
        // Physical left, also in RTL: the system's notification side doesn't follow our locale.
        gravity = Gravity.TOP or Gravity.LEFT
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    /**
     * Accessibility overlays sit above the status bar and, at least on MIUI 14 / Android 12, are
     * never told that it's visible. An ordinary app overlay below it is, so a 1 px, untouchable,
     * fully transparent one reports the bar's visibility. Transparent and untouchable, it doesn't
     * count as obscuring other apps' touches. Without it the strip isn't shown at all, rather
     * than risk covering fullscreen apps.
     */
    private val probeCtx by lazy { overlayContext() }
    private val probeWm by lazy { probeCtx.getSystemService(WindowManager::class.java) }

    @SuppressLint("RtlHardcoded")
    private val probeParams = WindowManager.LayoutParams(
        1, 1,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        title = "Chronotif status bar probe"
        gravity = Gravity.BOTTOM or Gravity.LEFT
        alpha = 0f
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) hide() else refresh()
        }
    }

    override fun onServiceConnected() {
        instance = this
        refresh()
        followOpens.run()
        SuperpowersTile.serviceChanged()
    }

    // --- The Edit actions (ADR 0077). Android 13 lets an accessibility service act as a second input
    // method beside the keyboard: it is told when a text field starts and ends input and where the
    // selection is, and edits only that field through its connection, without reading the screen.

    /** What an Edit action came to. */
    enum class Edit { DONE, NEEDS_ANDROID_13, NO_FIELD, NO_SELECTION }

    /** The selection in the field being typed in, or -1 when the field doesn't say. */
    private var selStart = -1
    private var selEnd = -1

    @TargetApi(33)
    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            super.onStartInput(attribute, restarting)
            selStart = attribute.initialSelStart
            selEnd = attribute.initialSelEnd
        }

        override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
            super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
            selStart = newSelStart
            selEnd = newSelEnd
        }
    }

    /**
     * The service is the input method only while a Handle gesture is set to an Edit action: as
     * one, Android tells it about every text field and cursor move in every app, which nobody
     * else needs it to hear. Turned on here, it takes the next field that starts input.
     */
    private fun followEditing() {
        if (Build.VERSION.SDK_INT < 33) return
        val want = Prefs.enabled && HandleGesture.entries.any { Prefs.handleAction(it).edit }
        val info = serviceInfo ?: return
        val has = info.flags and AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR != 0
        if (want == has) return
        info.flags = if (want) {
            info.flags or AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR
        } else {
            info.flags and AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR.inv()
        }
        serviceInfo = info
    }

    /**
     * Runs an Edit action on the text field being typed in, the way the field's own Cut, Copy,
     * Paste and Select all do. Cut and Copy with nothing selected would do nothing, so they say so.
     */
    fun edit(action: HandleAction): Edit {
        if (Build.VERSION.SDK_INT < 33) return Edit.NEEDS_ANDROID_13
        followEditing()
        val method = inputMethod ?: return Edit.NO_FIELD
        val field = method.currentInputConnection?.takeIf { method.currentInputStarted } ?: return Edit.NO_FIELD
        val id = when (action) {
            HandleAction.CUT -> android.R.id.cut
            HandleAction.COPY -> android.R.id.copy
            HandleAction.PASTE -> android.R.id.paste
            HandleAction.SELECT_ALL -> android.R.id.selectAll
            else -> return Edit.DONE
        }
        val selection = selStart >= 0 && selEnd >= 0
        if ((action == HandleAction.CUT || action == HandleAction.COPY) && selection && selStart == selEnd) return Edit.NO_SELECTION
        field.performContextMenuAction(id)
        return Edit.DONE
    }

    /**
     * Hears the screen only while the strip is in use: off, the service stays bound so it keeps its
     * accessibility access, but nothing wakes it (ADR 0075).
     */
    private fun followScreen(use: Boolean) {
        if (use == receiverRegistered) return
        if (use) {
            registerReceiver(
                screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_USER_PRESENT)
                },
            )
        } else {
            runCatching { unregisterReceiver(screenReceiver) }
        }
        receiverRegistered = use
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refresh()
    }

    /**
     * Hears windows open in other apps only while the Panel is open (ADR 0110). The rest of the time
     * the service asks for no events, so Android has nothing to wake it for.
     */
    private val followOpens = Runnable {
        val want = if (panelOpen && Prefs.enabled) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0
        val info = serviceInfo ?: return@Runnable
        if (info.eventTypes == want) return@Runnable
        info.eventTypes = want
        serviceInfo = info
    }

    /** Another app's screen came up while the Panel is open. Only its name is looked at, and nothing is kept. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!panelOpen || event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val app = event.packageName?.toString() ?: return
        // Chronotif's own screens, such as the one behind the Open panel shortcut, may be what opened the Panel.
        if (app != packageName && isActivity(app, event.className?.toString() ?: return)) Panel.appOpened()
    }

    /** A dialog, a menu or the keyboard sends the same event under the name of a class that isn't a screen. */
    private fun isActivity(app: String, name: String) = try {
        packageManager.getActivityInfo(ComponentName(app, name), 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * Collapses the system shade, so the Quick Settings tile can open the panel window. MIUI 14
     * may refuse the dedicated action; Back closes an open shade everywhere, and the tile only
     * runs while the shade is open, so it can't reach the app underneath.
     */
    fun dismissShade(): Boolean {
        if (Build.VERSION.SDK_INT >= 31 && performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)) return true
        Log.i(TAG, "Dismiss-shade action refused; collapsing with Back")
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    override fun onInterrupt() {}

    /** Re-evaluates whether the strip should be shown. Called again from setup when settings change. */
    fun refresh() {
        // A pull keeps its strip until the finger lifts, though the panel it brings in is showing.
        if (view?.pulling == true) return
        followEditing()
        followScreen(Prefs.enabled && Prefs.statusSwipeEnabled)
        when {
            !allowed() -> hide()
            // The probe stays, so the strip takes touches again the moment the panel closes:
            // a new probe would leave it untouchable, and a swipe would open the system shade.
            ownUiShown > 0 -> removeStrip()
            else -> show()
        }
    }

    private fun eligible(): Boolean = ownUiShown == 0 && allowed()

    /** Everything but Chronotif's own screens being open. */
    private fun allowed(): Boolean {
        if (!Prefs.enabled || !Prefs.statusSwipeEnabled) return false
        // The probe needs it; see probeParams.
        if (!Settings.canDrawOverlays(this)) return false
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return false
        // The lock screen keeps the system shade.
        return getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    }

    private fun show() {
        val metrics = wm.currentWindowMetrics
        val bar = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        // No status bar to cover (never guess a height over app content), or no way to tell
        // when it's hidden.
        if (bar <= 0 || !showProbe()) {
            hide()
            return
        }
        params.width = metrics.bounds.width() / 2
        params.height = bar
        applyStrip()
    }

    /** Ensures the probe is attached. A new probe starts from "hidden" until it reports. */
    private fun showProbe(): Boolean {
        if (probe != null) return true
        barVisible = false
        val p = View(probeCtx)
        p.setOnApplyWindowInsetsListener { _, insets ->
            val visible = insets.isVisible(WindowInsets.Type.statusBars())
            if (visible != barVisible) {
                barVisible = visible
                applyStrip()
            }
            insets
        }
        return try {
            probeWm.addView(p, probeParams)
            probe = p
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't add the status-bar probe", e)
            false
        }
    }

    /** Adds or updates the strip with the current size and touchability, re-adding it if needed. */
    private fun applyStrip() {
        params.flags = if (barVisible) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (params.height <= 0) return // Not sized yet: show() calls again.
        view?.let { v ->
            try {
                wm.updateViewLayout(v, params)
                return
            } catch (e: RuntimeException) {
                Log.w(TAG, "Overlay update failed; re-adding", e)
                runCatching { wm.removeViewImmediate(v) }
                view = null
            }
        }
        val v = SwipeView(this, ::open, ::pull, ::refresh, ::taken)
        try {
            wm.addView(v, params)
            view = v
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't add the status-bar overlay", e)
        }
    }

    private fun removeStrip() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
    }

    private fun hide() {
        removeStrip()
        probe?.let { runCatching { probeWm.removeViewImmediate(it) } }
        probe = null
    }

    private fun teardown() {
        if (instance === this) instance = null
        SuperpowersTile.serviceChanged()
        handler.removeCallbacks(closeShadeThenOpen)
        hide()
        followScreen(false)
    }

    /** The haptic comes first, so the swipe is felt before the panel has drawn anything. */
    private fun open(v: View) {
        if (!eligible()) {
            refresh()
            return
        }
        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        try {
            Panel.open(this, from = Usage.PanelFrom.STATUS_BAR)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't open the panel", e)
        }
    }

    /**
     * The system cancelled the strip's swipe to open its own shade (ADR 0042): close that shade,
     * then open the panel. A panel opened behind the shade doesn't get the focus back when the
     * shade closes, so it waits. Back isn't used as in [dismissShade]: once the shade has closed,
     * Back would reach the app underneath.
     */
    private fun taken() {
        // allowed(), not eligible(): a pull's own panel is still sliding back. barVisible: a strip
        // turned untouchable for a fullscreen app cancels its touch too.
        if (Build.VERSION.SDK_INT < 31 || !barVisible || !allowed()) return
        Log.i(TAG, "The system took the swipe; closing its shade for the panel")
        shadeSeen = false
        dismissUntil = SystemClock.uptimeMillis() + DISMISS_FOR_MS
        handler.removeCallbacks(closeShadeThenOpen)
        // Posted: the strip is still handling this touch, and opening the panel removes it.
        handler.post(closeShadeThenOpen)
    }

    /**
     * Android 16's SystemUI offers the dismiss action only while its shade is open, so it succeeding
     * means the shade is still there: open, opening, or still under the finger, which can undo
     * a close. Failing after it succeeded means it has closed. A system that always accepts the
     * action, or never does, gets the panel when the time runs out.
     */
    private val closeShadeThenOpen = object : Runnable {
        override fun run() {
            if (Build.VERSION.SDK_INT < 31) return
            val shadeOpen = performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            if (shadeOpen) shadeSeen = true
            if ((shadeSeen && !shadeOpen) || SystemClock.uptimeMillis() >= dismissUntil) {
                if (!allowed()) return
                try {
                    Panel.open(this@StatusBarSwipe, from = Usage.PanelFrom.STATUS_BAR)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Couldn't open the panel", e)
                }
            } else {
                handler.postDelayed(this, DISMISS_EVERY_MS)
            }
        }
    }

    /** Starts a pull the panel follows; null if it can't, and the swipe then just opens it. */
    private fun pull(): Panel.Pull? {
        if (!eligible()) return null
        return try {
            Panel.pull(this)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't start the panel", e)
            null
        }
    }

    /**
     * A tap opens the panel. A mostly downward single-finger swipe pulls it in under the finger,
     * like the system shade; letting go opens it or lets it slide back. Anything else does nothing.
     * The window keeps the whole gesture, even once the panel is over it, unless the system
     * cancels it to open its own shade: then a pull slides back, and [onTaken] runs.
     */
    @SuppressLint("ViewConstructor")
    private class SwipeView(
        context: Context,
        private val onOpen: (View) -> Unit,
        private val onPull: () -> Panel.Pull?,
        private val onPullEnd: () -> Unit,
        private val onTaken: () -> Unit,
    ) : View(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private var downX = 0f
        private var downY = 0f
        private var tracking = false
        private var pull: Panel.Pull? = null
        /** Starting the pull shows the panel, which asks the strip to step aside: not yet. */
        private var starting = false
        private var velocity: VelocityTracker? = null
        private var lastY = 0f
        private var lastTime = 0L

        val pulling get() = pull != null || starting

        private companion object {
            /** A little over the Panel's own slide, at Quick. */
            const val SETTLE_MS = 300L
        }

        @SuppressLint("ClickableViewAccessibility", "Recycle")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            velocity?.addMovement(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    lastY = e.rawY
                    lastTime = e.eventTime
                    tracking = true
                    velocity?.recycle()
                    velocity = VelocityTracker.obtain().also { it.addMovement(e) }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    tracking = false
                    letGo(e, cancelled = true)
                }
                MotionEvent.ACTION_CANCEL -> {
                    val taken = swipeTaken(tracking, pull != null, e.rawX - downX, e.rawY - downY)
                    tracking = false
                    letGo(e, cancelled = true)
                    if (taken) onTaken()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    lastY = e.rawY
                    lastTime = e.eventTime
                    pull?.move(dy)
                    if (tracking && (abs(dx) > slop || abs(dy) > slop)) {
                        tracking = false
                        if (dy > abs(dx)) {
                            starting = true
                            pull = onPull()?.also { it.move(dy) }
                            starting = false
                            if (pull == null) onOpen(this)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (tracking) {
                        tracking = false
                        onOpen(this)
                    }
                    letGo(e, cancelled = false)
                }
            }
            return true
        }

        /** Ends a pull; the haptic marks the panel committing to open. A cancelled pull slides back. */
        private fun letGo(e: MotionEvent, cancelled: Boolean) {
            val p = pull ?: return
            pull = null
            val tracked = velocity?.let {
                it.computeCurrentVelocity(1000)
                it.yVelocity
            } ?: 0f
            // Android reads a finger as stopped when its last move is over 40 ms old, though it may
            // only have been held up while the panel came in. The ground covered since counts too.
            val sinceLast = (e.rawY - lastY) * 1000f / (e.eventTime - lastTime).coerceAtLeast(8L)
            val vy = maxOf(tracked, sinceLast)
            if (p.release(if (cancelled) 0f else e.rawY - downY, if (cancelled) 0f else vy)) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                UsageData.panelOpened(Usage.PanelFrom.STATUS_BAR)
            }
            // Once the panel has settled: stepping aside lays windows out, which would stutter it.
            postDelayed(onPullEnd, Motion.ms(SETTLE_MS))
        }
    }
}

/**
 * Whether a cancelled touch on the strip was a swipe the system took for its own shade
 * (ADR 0042): already a pull, or still short of the touch slop but moving down more than
 * sideways. A sideways start is the back gesture from the left edge taking it, and a touch that
 * never moved is a palm or the screen turning off. Android cancels a window's touch when a system
 * gesture claims it. Android 16 cancels the strip's swipe 70 to 130 px down, often after the pull
 * has started; a TCL 50 Pro (Android 15) does it before the panel starts to follow.
 */
internal fun swipeTaken(tapOrPending: Boolean, pulling: Boolean, dx: Float, dy: Float): Boolean =
    pulling || (tapOrPending && dy > 0f && dy >= abs(dx))
