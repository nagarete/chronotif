// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import app.chronotif.LockLook
import app.chronotif.LockSetups
import app.chronotif.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The Lock setups switcher (ADR 0063), over the lock-screen view after a hold on empty space or
 * the clock: each setup as a small lock screen, side by side. Swipe between them, tap the one in
 * the middle to use it, or tap a side one to bring it to the middle. The last page adds a setup,
 * a copy of the one in use, and Customise opens Settings for the one in the middle; both unlock
 * first, since Settings isn't for a locked phone.
 */
@SuppressLint("ViewConstructor")
class LockSetupSwitcher private constructor(
    context: Context,
    private val actions: Actions,
) : FrameLayout(context), Overlay {

    interface Actions {
        /** Puts setup [id] in use on the view; the switcher closes itself. */
        fun use(id: Int)
        /** Adds a setup and opens it in Settings, after the unlock. */
        fun add()
        /** Opens setup [id] in Settings, after the unlock. */
        fun customise(id: Int)
    }

    companion object {
        /** Opens the switcher over [anchor]'s window, unless an overlay is already there. */
        fun show(anchor: View, actions: Actions): LockSetupSwitcher? {
            val root = anchor.rootView as? ViewGroup ?: return null
            if ((0 until root.childCount).any { root.getChildAt(it) is Overlay }) return null
            val v = LockSetupSwitcher(anchor.context, actions)
            root.addView(v, ViewGroup.LayoutParams(-1, -1))
            v.requestFocus()
            return v
        }

        /** A page's share of the screen's width: the pages either side peek in. */
        private const val PAGE_FRACTION = 0.62f
        private const val PAGE_MAX_DP = 280
        /** How small a page beside the middle one is drawn. */
        private const val SIDE_SCALE = 0.88f
    }

    private val setups = LockSetups.all().map(LockLook::of)
    private val wallpaper = SharedWallpaper(context)
    private val pager = Pager(context)
    /** Each setup's name under its page. */
    private val names = ArrayList<TextView>()
    private val customise: TextView = Ui.text(context, 15f, 0xFFFFFFFF.toInt(), bold = true, lines = 1).apply {
        setText(R.string.lock_setups_customise)
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(24), 0, dp(24), 0)
        background = Ui.pressable(0x33FFFFFF, dp(22).toFloat(), 0x33FFFFFF)
        setOnClickListener {
            val setup = setups.getOrNull(pager.middle) ?: return@setOnClickListener
            actions.customise(setup.id)
            // It's in use now, and stays so when the unlock is cancelled.
            showInUse()
        }
    }
    private var closing = false
    private val back = if (Build.VERSION.SDK_INT >= 33) OnBackInvokedCallback { close() } else null

    init {
        // Dark enough that the view behind doesn't compete with the pages.
        setBackgroundColor(0xE6000000.toInt())
        accessibilityPaneTitle = context.getString(R.string.lock_setups)
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
        // A tap on the dim around the pages closes it.
        setOnClickListener { close() }

        val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val screenW = minOf(bounds.width(), bounds.height())
        val pageW = minOf((screenW * PAGE_FRACTION).roundToInt(), dp(PAGE_MAX_DP))
        val pageDp = (pageW / resources.displayMetrics.density).toInt()

        setups.forEachIndexed { i, look ->
            pager.addView(page(i, look, pageDp))
        }
        showInUse()
        if (setups.size < LockSetups.MAX) pager.addView(addPage(pageW))
        pager.pageW = pageW
        pager.at = setups.indexOfFirst { it.id == LockSetups.current }.coerceAtLeast(0).toFloat()

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(Ui.text(context, 22f, 0xFFFFFFFF.toInt(), bold = true, lines = 1).apply {
                setText(R.string.lock_setups)
            }, Ui.lp(-2))
            addView(Ui.text(context, 14f, 0xB3FFFFFF.toInt()).apply {
                setText(R.string.lock_setups_switch_hint)
                gravity = Gravity.CENTER
            }, Ui.lp(-2).apply { topMargin = dp(4); bottomMargin = dp(20) })
            addView(pager, LinearLayout.LayoutParams(-1, -2))
            addView(customise, Ui.lp(-2).apply { topMargin = dp(20) })
        }
        addView(column, LayoutParams(-1, -2, Gravity.CENTER))
        setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        update()
    }

    /** Names each page, and says which setup is in use. */
    private fun showInUse() {
        val current = LockSetups.current
        names.forEachIndexed { i, name ->
            val inUse = setups[i].id == current
            name.text = context.getString(if (inUse) R.string.lock_setup_in_use else R.string.lock_setup_name, i + 1)
            name.typeface = Typeface.create(Typeface.DEFAULT, if (inUse) 600 else 400, false)
            pager.getChildAt(i).contentDescription = name.text
        }
    }

    /** One setup: its small lock screen over its name. */
    private fun page(i: Int, look: LockLook, pageDp: Int): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(LockClockPreview(context, pageDp, wallpaper::get) { look }, Ui.lp(-2))
        addView(Ui.text(context, 14f, 0xFFFFFFFF.toInt(), lines = 1).also { names += it }, Ui.lp(-2).apply { topMargin = dp(10) })
        setOnClickListener { pick(i) }
    }

    /** The last page: a new setup, made as a copy of the one in use. */
    private fun addPage(pageW: Int): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val pageH = (maxOf(bounds.width(), bounds.height()).toLong() * pageW / minOf(bounds.width(), bounds.height())).toInt()
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(0x1AFFFFFF)
                setStroke(dp(2), 0x66FFFFFF, dp(8).toFloat(), dp(6).toFloat())
            }
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_add)
                imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(Ui.text(context, 15f, 0xFFFFFFFF.toInt(), bold = true, lines = 1).apply {
                setText(R.string.lock_setup_add)
            }, Ui.lp(-2).apply { topMargin = dp(8) })
        }, LinearLayout.LayoutParams(pageW, pageH))
        addView(Ui.text(context, 14f, 0x00FFFFFF, lines = 1).apply { text = " " }, Ui.lp(-2).apply { topMargin = dp(10) })
        contentDescription = context.getString(R.string.lock_setup_add)
        setOnClickListener { pick(setups.size) }
    }

    /** A tap on page [i]: the middle one is used (or added), a side one comes to the middle. */
    private fun pick(i: Int) {
        if (closing) return
        if (i != pager.middle) {
            pager.settle(i)
            return
        }
        if (i >= setups.size) {
            actions.add()
            close()
            return
        }
        val id = setups[i].id
        if (id != LockSetups.current) actions.use(id)
        close()
    }

    /** Customise follows the page in the middle; the add page has nothing to customise yet. */
    private fun update() {
        customise.visibility = if (pager.middle < setups.size) View.VISIBLE else View.INVISIBLE
    }

    override fun close() {
        if (closing) return
        closing = true
        animate().alpha(0f).setDuration(Motion.ms(150)).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // TalkBack says what opened and how it works.
        announceForAccessibility(context.getString(R.string.lock_setups) + ". " + context.getString(R.string.lock_setups_switch_hint))
        alpha = 0f
        animate().alpha(1f).setDuration(Motion.ms(150)).start()
        requestApplyInsets()
        if (Build.VERSION.SDK_INT >= 33) {
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, back!!)
        }
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 33) findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(back!!)
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = closing || super.dispatchTouchEvent(ev)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) close()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * The pages in a row, [at] pages along, the middle one full size and its neighbours a little
     * smaller and peeking in. It takes every touch itself: a drag moves the row and settles on a
     * page, a tap goes to the page under it.
     */
    private inner class Pager(context: Context) : FrameLayout(context) {
        var pageW = 0
        /** How far along the row is, in pages; whole at rest. */
        var at = 0f
            set(v) {
                field = v
                place()
            }
        val middle: Int get() = at.roundToInt().coerceIn(0, maxOf(0, childCount - 1))

        private val gap = dp(16)
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downAt = 0f
        private var dragging = false
        private var tracker: VelocityTracker? = null
        private var settling: ValueAnimator? = null

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            var h = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                c.measure(MeasureSpec.makeMeasureSpec(pageW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                h = maxOf(h, c.measuredHeight)
            }
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                val left = (width - c.measuredWidth) / 2
                c.layout(left, 0, left + c.measuredWidth, c.measuredHeight)
            }
            place()
        }

        /** Sets each page's offset and size from [at]. */
        private fun place() {
            val stride = pageW + gap
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                val d = i - at
                c.translationX = d * stride
                val s = 1f - (1f - SIDE_SCALE) * minOf(1f, abs(d))
                c.scaleX = s
                c.scaleY = s
                c.pivotY = c.height / 2f
            }
            update()
        }

        fun settle(to: Int) {
            settling?.cancel()
            val target = to.coerceIn(0, childCount - 1).toFloat()
            settling = ValueAnimator.ofFloat(at, target).apply {
                duration = Motion.ms(220)
                interpolator = DecelerateInterpolator()
                addUpdateListener { at = it.animatedValue as Float }
                start()
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent) = true

        @SuppressLint("ClickableViewAccessibility") // A tap reaches the page's click, which TalkBack also uses.
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            val stride = (pageW + gap).toFloat()
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    settling?.cancel()
                    downX = ev.x
                    downAt = at
                    dragging = false
                    tracker?.recycle()
                    tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(ev)
                    val dx = ev.x - downX
                    if (!dragging && abs(dx) > slop) {
                        dragging = true
                        parent.requestDisallowInterceptTouchEvent(true)
                    }
                    if (dragging) at = (downAt - dx / stride).coerceIn(-0.3f, childCount - 0.7f)
                }
                MotionEvent.ACTION_UP -> {
                    val t = tracker
                    t?.addMovement(ev)
                    t?.computeCurrentVelocity(1000)
                    val vx = t?.xVelocity ?: 0f
                    t?.recycle()
                    tracker = null
                    if (dragging) {
                        // A flick moves one page on even if it didn't cross halfway.
                        val fling = dp(400)
                        val to = when {
                            vx < -fling -> kotlin.math.floor(at).toInt() + 1
                            vx > fling -> kotlin.math.ceil(at).toInt() - 1
                            else -> at.roundToInt()
                        }
                        settle(to)
                    } else {
                        tapAt(ev.x)
                    }
                    dragging = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    tracker?.recycle()
                    tracker = null
                    if (dragging) settle(at.roundToInt())
                    dragging = false
                }
            }
            return true
        }

        /** The page under [x], or a tap beside every page, which closes the switcher. */
        private fun tapAt(x: Float) {
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                val half = c.width * c.scaleX / 2
                val centre = c.left + c.width / 2f + c.translationX
                if (x >= centre - half && x <= centre + half) {
                    c.performClick()
                    return
                }
            }
            close()
        }
    }
}
