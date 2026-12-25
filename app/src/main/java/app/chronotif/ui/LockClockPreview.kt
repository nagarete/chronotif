// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import app.chronotif.Background
import app.chronotif.CustomActions
import app.chronotif.Launchables
import app.chronotif.LockLook
import app.chronotif.LockPicture
import app.chronotif.PreviewWallpaper
import app.chronotif.R
import app.chronotif.core.LockClock
import app.chronotif.core.LockShortcut

/**
 * A small lock-screen view of one Lock setup (ADR 0063), for *Settings → Lock screen* and the
 * lock-screen view's switcher: the Clock face over the setup's wallpaper, resting with nothing
 * New (an "N earlier" line) above Tap to unlock and the Lock-screen shortcuts, so the clock can
 * go as low as the slider takes it. It's placed by the same rule as the real view (ADR 0036)
 * and redrawn as the Clock face (ADR 0046), position, size, style, colour and alignment change.
 * It's laid out at the screen's real size and drawn scaled down, so text and gaps keep the
 * proportions they have when the phone is locked. Behind it is the setup's own picture
 * (ADR 0064); else the user's lock wallpaper, or a picture they picked of it, when there is one
 * (ADR 0054), so the clock can be placed against the real thing; else the stand-in.
 * [look] reads the setup each time it's drawn; [widthDp] caps its width.
 */
@SuppressLint("ViewConstructor")
class LockClockPreview(
    context: Context,
    private val widthDp: Int = WIDTH_DP,
    /** Where the phone's wallpaper comes from; previews side by side share one decode (see [SharedWallpaper]). */
    private val phoneWallpaper: (maxPx: Int, done: (android.graphics.Bitmap?) -> Unit) -> Unit =
        { px, done -> PreviewWallpaper.load(context, px, done) },
    private val look: () -> LockLook = LockLook::inUse,
) : FrameLayout(context) {
    private val app = context.applicationContext
    private val pal = Palette(app, overBlur = false)
    private val screenW: Int
    private val screenH: Int

    private val date = TextClock(context).apply {
        format12Hour = Clocks.lockDatePattern()
        format24Hour = format12Hour
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
    }
    private val clock = TextClock(context).apply {
        Clocks.face(this)
        includeFontPadding = false
    }
    private val leftButton = shortcut()
    private val rightButton = shortcut()
    /** The setup [refresh] last drew, so the picture is read again only when it changes. */
    private var drawn: LockLook? = null
    private val clockBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(date, Ui.lp(-2))
        addView(clock, Ui.lp(-2))
    }
    /** The "N earlier" line the view rests with when nothing is New. */
    private val pile = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(Ui.text(context, 13f, pal.onScrim, bold = true, lines = 1).apply {
            text = context.getString(R.string.earlier_count, 3)
            background = pal.pressablePill(dp(15).toFloat())
            setPadding(dp(12), dp(7), dp(12), dp(7))
        }, Ui.lp(-2))
    }
    /** Where the clock and the Pile rest: the room between the status bar and Tap to unlock. */
    private val stage = object : FrameLayout(context) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            place()
        }
    }
    private val screen = LinearLayout(context)
    /** Cropped to the screen's shape, as Android fits a wallpaper to the lock screen. */
    private val wallpaper = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val standIn = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xFF3A4A7A.toInt(), 0xFF7A4E8C.toInt(), 0xFFD08A6A.toInt()))

    init {
        val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        screenW = bounds.width()
        screenH = bounds.height()
        Ui.clipRounded(this, dp(20).toFloat())
        screen.apply {
            orientation = LinearLayout.VERTICAL
            background = standIn
            // The status bar above and the navigation handle below, as most phones have them.
            setPadding(0, dp(36), 0, dp(16))
            stage.addView(pile, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                leftMargin = dp(12); rightMargin = dp(12); bottomMargin = dp(8)
            })
            stage.addView(clockBox, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
            // Tap to unlock between the Lock-screen shortcuts, as the real view's bar.
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(28), dp(6), dp(28), dp(14))
                minimumHeight = dp(LockShortcuts.SIZE_DP) + dp(20)
                addView(leftButton, LinearLayout.LayoutParams(dp(LockShortcuts.SIZE_DP), dp(LockShortcuts.SIZE_DP)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(ImageView(context).apply {
                        setImageResource(R.drawable.ic_fingerprint)
                        imageTintList = ColorStateList.valueOf(pal.onScrimSecondary)
                    }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { bottomMargin = dp(4) })
                    addView(Ui.text(context, 13f, pal.onScrimSecondary).apply { setText(R.string.tap_to_unlock) }, Ui.lp(-2))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(rightButton, LinearLayout.LayoutParams(dp(LockShortcuts.SIZE_DP), dp(LockShortcuts.SIZE_DP)))
            }, Ui.lp())
        }
        addView(wallpaper)
        addView(screen)
        screen.pivotX = 0f
        screen.pivotY = 0f
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        refresh()
    }

    private fun shortcut() = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(LockShortcuts.PADDING_DP)
        setPadding(pad, pad, pad, pad)
        Ui.clipOval(this)
    }

    /**
     * Shows the setup's own picture, else the picked picture or the lock wallpaper, read again:
     * after a pick, or once Chronotif may read it.
     */
    fun loadWallpaper() {
        val l = look()
        // The preview's own size is enough; the stand-in stays until the picture is decoded.
        val maxW = dp(widthDp)
        val maxPx = (screenH.toLong() * maxW / maxOf(1, screenW)).toInt()
        val shown: (android.graphics.Bitmap?) -> Unit = { b ->
            if (drawn?.id == l.id && drawn?.picture == l.picture) {
                wallpaper.setImageBitmap(b)
                screen.background = if (b == null) standIn else null
            }
        }
        if (l.picture) LockPicture.small(app, l.id, maxW, shown) else phoneWallpaper(maxPx, shown)
    }

    /** Draws the setup's Clock face and shortcuts. Cheap enough to run on every slider step. */
    fun refresh() {
        val l = look()
        val was = drawn
        drawn = l
        showClockFace(clockBox, date, clock, l.showDate, l.showTime)
        styleClockFace(clockBox, date, clock, l)
        if (was == null || was.left != l.left || was.leftApp != l.leftApp || was.leftAction != l.leftAction) {
            shortcutIcon(leftButton, l.left, l.leftApp, l.leftAction)
        }
        if (was == null || was.right != l.right || was.rightApp != l.rightApp || was.rightAction != l.rightAction) {
            shortcutIcon(rightButton, l.right, l.rightApp, l.rightAction)
        }
        if (was == null || was.id != l.id || was.picture != l.picture) loadWallpaper()
        // A new size lays the stage out again, which places the clock; a new position only moves it.
        if (!stage.isLayoutRequested) place()
    }

    /** A shortcut's icon as the view shows it at rest; an app's is looked up off the main thread. */
    private fun shortcutIcon(v: ImageView, kind: LockShortcut, appKey: String?, actionId: String?) {
        v.setImageDrawable(null)
        v.imageTintList = null
        v.visibility = if (kind == LockShortcut.NONE) View.INVISIBLE else View.VISIBLE
        v.background = Ui.rounded(LockShortcuts.restingFill, dp(LockShortcuts.SIZE_DP / 2).toFloat())
        // The action's own icon, as on the lock screen, not the bolt its kind has in the picker.
        if (kind == LockShortcut.ACTION) {
            // The action library is read off the main thread the first time.
            CustomActions.find(app, actionId) { a ->
                if (a != null && drawn?.let { if (v === leftButton) it.leftAction else it.rightAction } == actionId) {
                    ActionLook.bind(context, v, a, 0xFFFFFFFF.toInt())
                }
            }
            return
        }
        val res = ShortcutPicker.icon(kind)
        if (res != null) {
            v.setImageResource(res)
            v.imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
        } else if (kind == LockShortcut.APP) {
            Background.run({ runCatching { Launchables.find(app, appKey) }.getOrNull() }) { a ->
                if (a != null && drawn?.let { if (v === leftButton) it.leftApp else it.rightApp } == appKey) {
                    Launchables.icon(context, a) { v.setImageDrawable(it) }
                }
            }
        }
    }

    /** Rests the clock where Clock position puts it, clear of the earlier line, as the real view does. */
    private fun place() {
        val h = clockBox.height
        if (h == 0) return
        val clear = dp(LockClock.CLEARANCE_DP)
        val wanted = LockClock.wanted(drawn?.position ?: 0, stage.height, h, clear)
        clockBox.translationY = LockClock.rest(wanted, h, pile.top, clear).toFloat()
    }

    private val scale: Float get() = if (screenW == 0) 1f else width.toFloat() / screenW

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = minOf(MeasureSpec.getSize(widthMeasureSpec), dp(widthDp))
        screen.measure(MeasureSpec.makeMeasureSpec(screenW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(screenH, MeasureSpec.EXACTLY))
        val h = (screenH.toLong() * w / maxOf(1, screenW)).toInt()
        wallpaper.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // The picture at the preview's own size, so it's decoded small; the screen is drawn scaled over it.
        wallpaper.layout(0, 0, r - l, b - t)
        screen.layout(0, 0, screenW, screenH)
        screen.scaleX = scale
        screen.scaleY = scale
    }

    companion object {
        /** About a third of a phone's width: big enough to read, small enough to keep the sliders in view. */
        const val WIDTH_DP = 150
    }
}

/**
 * The phone's wallpaper read once for a row of previews (the switcher's pages, the Setups Tab),
 * rather than once per preview, at the size the first one asks for; they're all the same size.
 */
internal class SharedWallpaper(private val context: Context) {
    private var loaded = false
    private var started = false
    private var picture: android.graphics.Bitmap? = null
    private val waiting = ArrayList<(android.graphics.Bitmap?) -> Unit>()

    fun get(maxPx: Int, done: (android.graphics.Bitmap?) -> Unit) {
        if (loaded) return done(picture)
        waiting += done
        if (started) return
        started = true
        PreviewWallpaper.load(context, maxPx) { b ->
            picture = b
            loaded = true
            waiting.forEach { it(b) }
            waiting.clear()
        }
    }
}

/**
 * Gives the Clock face a setup's look (ADR 0063), in the real view and the previews alike: the
 * time's size and typeface, the colour of both, and the side they line up on.
 */
internal fun styleClockFace(box: LinearLayout, date: TextView, clock: TextView, look: LockLook) {
    clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, look.size.toFloat())
    val family = look.style.family?.let { android.graphics.Typeface.create(it, android.graphics.Typeface.NORMAL) }
        ?: android.graphics.Typeface.DEFAULT
    clock.typeface = android.graphics.Typeface.create(family, look.style.weight, false)
    date.setTextColor(look.colour)
    clock.setTextColor(look.colour)
    // A dark clock stands off a light wallpaper with a light glow instead of a shadow.
    val glow = if (LockClock.dark(look.colour)) 0x40FFFFFF else 0x40000000
    date.setShadowLayer(box.dp(6).toFloat(), 0f, 0f, glow)
    clock.setShadowLayer(box.dp(8).toFloat(), 0f, 0f, glow)
    val side = when (look.align) {
        LockClock.Align.START -> Gravity.START
        LockClock.Align.CENTRE -> Gravity.CENTER_HORIZONTAL
        LockClock.Align.END -> Gravity.END
    }
    box.gravity = side
    // Off centre, the face keeps the margin the list's cards have.
    val inset = if (look.align == LockClock.Align.CENTRE) 0 else box.dp(CLOCK_FACE_SIDE_DP)
    box.setPadding(inset, box.paddingTop, inset, box.paddingBottom)
}

/** How far in from the screen's side a Clock face lined up on one side sits. */
private const val CLOCK_FACE_SIDE_DP = 28

/**
 * Shows the parts of the Clock face that are on (ADR 0046), in the real view and the preview
 * alike. Whichever part is on top keeps the gap under the status bar; with both off the box is
 * gone, so it takes no room above the list and no taps.
 */
internal fun showClockFace(box: LinearLayout, date: View, clock: View, showDate: Boolean, showTime: Boolean) {
    date.visibility = if (showDate) View.VISIBLE else View.GONE
    clock.visibility = if (showTime) View.VISIBLE else View.GONE
    box.visibility = if (showDate || showTime) View.VISIBLE else View.GONE
    box.setPadding(0, box.dp(CLOCK_FACE_TOP_DP), 0, 0)
}

/** The gap between the status bar and the top of the Clock face. */
private const val CLOCK_FACE_TOP_DP = 28
