// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import app.chronotif.core.Appearance
import app.chronotif.ui.Motion
import app.chronotif.ui.Palette
import app.chronotif.ui.Ui
import app.chronotif.ui.dp

/**
 * The Handle note (ADR 0056): a small card that slides out of the edge handle with an icon and a
 * short line, when a Handle action can't run or doesn't do anything. It is Chronotif's own window,
 * so it shows over any app, where a toast from Chronotif in the background may be dropped
 * (Android 13 drops it without the notification permission). It takes the cards' colours and
 * finish and the Accent colour, and its slide follows Animation speed.
 *
 * Nothing exists until a note is shown: the window is added for the note and removed when it has
 * slid back, so the handle's idle cost stays one small window. The slide runs on a hardware layer.
 * A note with [show]'s onTap takes a tap; one without lets every touch through.
 */
internal class HandleNote(private val ctx: Context, private val wm: WindowManager) {
    private var view: View? = null
    private val leave = Runnable { slideBack() }

    /**
     * Shows [text] with [icon] beside a handle [handleWidth] wide whose window sits [handleX] from
     * its edge (the right one when [right]) with its centre [handleCentreY] from the top.
     */
    @SuppressLint("RtlHardcoded", "ClickableViewAccessibility")
    fun show(
        icon: Int, text: CharSequence, onTap: (() -> Unit)?,
        right: Boolean, handleX: Int, handleWidth: Int, handleCentreY: Int,
    ) {
        dismiss()
        val pal = Palette(ctx, overBlur = false)
        val screen = wm.currentWindowMetrics.bounds
        val x = handleX + handleWidth + ctx.dp(6)
        // Room between the handle and the far edge, so a narrow screen, landscape or a large font
        // wraps the line instead of pushing the card off screen and cutting off a "Tap for…".
        val room = (screen.width() - x - ctx.dp(EDGE_DP)).coerceAtLeast(ctx.dp(120))
        val textRoom = minOf(ctx.dp(MAX_TEXT_DP), room - ctx.dp(CHROME_DP))
        val radius = ctx.dp(20).toFloat()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(16), ctx.dp(10))
            // Nothing lies blurred behind it, so a Flat card keeps enough of its colour to read over any app.
            background = if (pal.glass != null) pal.card(radius) else {
                Ui.rounded(Appearance.withAlpha(pal.card, maxOf(pal.card ushr 24, MIN_ALPHA)), radius)
            }
            addView(ImageView(ctx).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(pal.accent)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Appearance.withAlpha(pal.accent, 0x33))
                }
                val pad = ctx.dp(5)
                setPadding(pad, pad, pad, pad)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(ctx.dp(28), ctx.dp(28)).apply { marginEnd = ctx.dp(10) })
            addView(Ui.text(ctx, 14f, pal.text, bold = true, lines = MAX_LINES).apply {
                this.text = text
                maxWidth = textRoom
            })
            // TalkBack reads a window's pane title when the window appears; text set before the
            // window exists wouldn't be announced as a live region.
            accessibilityPaneTitle = text
            if (onTap != null) setOnClickListener {
                // One tap only: the card stays on screen while it slides back.
                setOnClickListener(null)
                isClickable = false
                slideBack()
                onTap()
            }
        }
        row.measure(View.MeasureSpec.makeMeasureSpec(room, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED)
        val screenH = screen.height()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                (if (onTap == null) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0),
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = "Chronotif handle note"
            gravity = Gravity.TOP or if (right) Gravity.RIGHT else Gravity.LEFT
            this.x = x
            y = (handleCentreY - row.measuredHeight / 2).coerceIn(0, (screenH - row.measuredHeight).coerceAtLeast(0))
        }
        try {
            wm.addView(row, params)
        } catch (e: RuntimeException) {
            return
        }
        view = row
        // It grows out of the handle's side: pivot there, start narrow and tucked against the handle.
        row.pivotX = if (right) row.measuredWidth.toFloat() else 0f
        row.pivotY = row.measuredHeight / 2f
        val tuck = ctx.dp(TUCK_DP).toFloat() * if (right) 1 else -1
        row.alpha = 0f
        row.scaleX = 0.5f
        row.scaleY = 0.8f
        row.translationX = tuck
        row.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f)
            .setDuration(Motion.ms(OUT_MS)).setInterpolator(DecelerateInterpolator(2f)).withLayer()
        // Someone who asked Android for more time to read or act gets it.
        val read = ctx.getSystemService(AccessibilityManager::class.java).getRecommendedTimeoutMillis(
            if (onTap != null) READ_TAP_MS.toInt() else READ_MS.toInt(),
            AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_ICONS or
                (if (onTap != null) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0),
        )
        row.postDelayed(leave, read.toLong())
    }

    /** Slides the note back into the handle, then takes its window away. */
    private fun slideBack() {
        val v = view ?: return
        v.removeCallbacks(leave)
        val tuck = ctx.dp(TUCK_DP).toFloat() * if (v.pivotX > 0f) 1 else -1
        v.animate().alpha(0f).scaleX(0.5f).scaleY(0.8f).translationX(tuck)
            .setDuration(Motion.ms(BACK_MS)).setInterpolator(AccelerateInterpolator(2f)).withLayer()
            .withEndAction { remove(v) }
    }

    /** Takes the note away at once, as when the handle hides or another note replaces it. */
    fun dismiss() {
        val v = view ?: return
        v.removeCallbacks(leave)
        v.animate().cancel()
        remove(v)
    }

    private fun remove(v: View) {
        if (view === v) view = null
        runCatching { wm.removeViewImmediate(v) }
    }

    private companion object {
        /** How long the note slides out and back at Quick, in ms; Animation speed stretches both. */
        const val OUT_MS = 220L
        const val BACK_MS = 160L
        /** How long the note stays to be read, in ms, and longer when it offers a tap. */
        const val READ_MS = 2600L
        const val READ_TAP_MS = 4000L
        const val TUCK_DP = 16
        const val MAX_TEXT_DP = 220
        /** Lines the text may take before it's cut; three fit the longest note at a large font. */
        const val MAX_LINES = 3
        /** The card's padding and icon beside the text, and the gap kept from the far screen edge, in dp. */
        const val CHROME_DP = 12 + 16 + 28 + 10
        const val EDGE_DP = 12
        /** The least alpha a Flat note's card keeps, out of 255. */
        const val MIN_ALPHA = 0xE6
    }
}
